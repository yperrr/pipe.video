<#
.SYNOPSIS
    Builds the signed release APK and installs it on a connected phone.

.DESCRIPTION
    Installs over the existing app rather than beside it, so settings and the
    stored sessions survive and no second icon appears in the launcher.

    That works because the APK is signed with the real release key: Android
    replaces an app in place only when the signature matches. An APK falling back
    to the debug key would be refused here rather than quietly turning into a
    second install.

    Any leftover .debug package - the deliberate clone -Tests uses - is removed on
    the way, since that is what shows up as a duplicate "pipe.video" icon.

.PARAMETER Tests
    Also run the on-device assembly tests. Those need a debuggable build, which
    cannot replace the release one, so a .debug clone is installed for the run and
    uninstalled again afterwards - including when the tests fail.

.PARAMETER SkipBuild
    Install the APK already in app/build/outputs instead of rebuilding.

.PARAMETER Serial
    Target device, when more than one is connected (adb -s).

.PARAMETER JdkHome
    JDK to build with. Autodetected when omitted.

.EXAMPLE
    .\scripts\deploy.ps1

.EXAMPLE
    .\scripts\deploy.ps1 -Tests
#>
[CmdletBinding()]
param(
    [switch]$Tests,
    [switch]$SkipBuild,
    [string]$Serial,
    [string]$JdkHome
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot
. "$PSScriptRoot\common.ps1"

$appId = 'pipe.video.app'
$debugId = "$appId.debug"
$testId = "$debugId.test"

# --- Device ------------------------------------------------------------------
$adb = Get-Adb
$adbArgs = if ($Serial) { @('-s', $Serial) } else { @() }

# @(): a single matching line would otherwise collapse to a bare string, and
# $devices[0] would index its first character.
$devices = @(Invoke-Native $adb @('devices') | Select-Object -Skip 1 |
    Where-Object { $_ -match '\S' -and $_ -notmatch 'offline|unauthorized' })
if (-not $devices) {
    Fail "No device. Plug the phone in, unlock it, and allow USB debugging."
}
if ($Serial) {
    # Checked here, not left to the first `adb -s`: a mistyped serial would
    # otherwise only surface after a full release build.
    $serialLine = $devices | Where-Object { ($_ -split '\s+')[0] -eq $Serial }
    if (-not $serialLine) {
        Fail "Device '$Serial' is not connected. Connected:`n$($devices -join "`n")"
    }
    Ok "Device $Serial"
} else {
    if ($devices.Count -gt 1) {
        Fail "Several devices connected; pick one with -Serial:`n$($devices -join "`n")"
    }
    Ok "Device $(($devices[0] -split '\s+')[0])"
}

function Adb { Invoke-Native $adb ($adbArgs + $args) }

# Same, with stderr folded in: adb reports install failures there.
function AdbAll { Invoke-Native $adb ($adbArgs + $args) -CaptureStderr }

<#
    Removes a package if present. Used for the .debug clone that -Tests installs.
#>
function Remove-Package([string]$id) {
    $installed = Adb shell pm list packages $id
    if ($installed -match [regex]::Escape("package:$id")) {
        Adb uninstall $id | Out-Null
        Ok "Removed $id"
    }
}

<#
    Drops copies of the app sitting in app-clone profiles (Samsung's DUAL_APP,
    Android's Clone profile).

    Only those: `pm uninstall --user N` erases that user's app data, so a copy in
    a work profile, Secure Folder or another person's account is someone's real
    install and is left alone, with a note. Profiles are matched by name rather
    than hardcoded to user 95, because the id is a Samsung implementation detail.
#>
function Remove-ProfileClones([string]$id) {
    $profiles = (Adb shell pm list users) -join "`n" |
        Select-String -Pattern 'UserInfo\{(\d+):([^:}]*)' -AllMatches |
        ForEach-Object { $_.Matches } |
        ForEach-Object { [pscustomobject]@{ Id = [int]$_.Groups[1].Value; Name = $_.Groups[2].Value } } |
        Where-Object { $_.Id -ne 0 }

    foreach ($userProfile in $profiles) {
        $present = Adb shell pm list packages --user $userProfile.Id $id
        if ($present -notmatch [regex]::Escape("package:$id")) { continue }
        if ($userProfile.Name -match '^(DUAL_APP|Clone)') {
            Adb shell pm uninstall --user $userProfile.Id $id | Out-Null
            Ok "Removed the clone in profile $($userProfile.Id) ($($userProfile.Name))"
        } else {
            Warn "Left the copy in profile $($userProfile.Id) ($($userProfile.Name)) alone; it has its own data"
        }
    }
}

# --- Build -------------------------------------------------------------------
$apk = Join-Path $repoRoot 'app/build/outputs/apk/release/app-release.apk'
# -Tests runs Gradle even with -SkipBuild, so it needs the JDK too.
if (-not $SkipBuild -or $Tests) { Use-Jdk $JdkHome }
if ($SkipBuild) {
    if (-not (Test-Path $apk)) { Fail "-SkipBuild set but no APK at $apk" }
    Ok "Reusing existing APK"
} else {
    Unlock-SigningPassword | Out-Null
    Info "Building release APK"
    Invoke-Native (Join-Path $repoRoot 'gradlew.bat') @('assembleRelease')
    $buildFailed = $LASTEXITCODE -ne 0
    Clear-SigningPassword   # Gradle is done with it; do not leave it in the env.
    if ($buildFailed) { Fail "Gradle build failed." }
    if (-not (Test-Path $apk)) { Fail "APK not found at $apk" }
    Ok "APK built ($([math]::Round((Get-Item $apk).Length / 1MB, 1)) MB)"
}

Assert-ReleaseSigned $apk

# --- Install -----------------------------------------------------------------
Info "Installing on the device"
# --user 0: without it `pm install` targets every user profile that exists, and a
# Samsung phone carries a hidden DUAL_APP profile (user 95). Installing there put
# a second, identically named icon in the launcher - the "clone" - which nobody
# asked for and which no amount of uninstalling the .debug variant would remove.
$out = AdbAll install -r --user 0 $apk
if ($LASTEXITCODE -ne 0) {
    if ($out -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match') {
        Fail @"
The installed copy was signed with a different key, and Android will not replace
an app whose signature changes.

Uninstalling first would work, but it ERASES the app's data - settings and the
saved Instagram/YouTube sessions. So decide, rather than have this script decide
for you:
    adb uninstall $appId
then run this script again.
"@
    }
    Fail "adb install failed:`n$out"
}

$info = Adb shell "dumpsys package $appId | grep -E 'versionName|versionCode'"
Ok "Installed: $(($info -join ' ').Trim())"

# Belt and braces: --user 0 above stops new copies appearing, this clears any
# left by an earlier install.
Remove-ProfileClones $appId

# The .debug clone only ever exists for a test run; never leave one behind.
Remove-Package $testId
Remove-Package $debugId

# --- Optional on-device tests ------------------------------------------------
if ($Tests) {
    Info "Assembly tests (installs a .debug clone, removed afterwards)"
    try {
        Invoke-Native (Join-Path $repoRoot 'gradlew.bat') @(
            ':app:assembleDebug', ':app:assembleDebugAndroidTest')
        if ($LASTEXITCODE -ne 0) { Fail "Could not build the test APKs." }

        foreach ($testApk in @(
            'app/build/outputs/apk/debug/app-debug.apk',
            'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
        )) {
            $installOut = AdbAll install -r -t --user 0 (Join-Path $repoRoot $testApk)
            if ($LASTEXITCODE -ne 0) { Fail "Could not install $testApk`:`n$($installOut -join "`n")" }
        }

        # Not `gradlew connectedAndroidTest`: its test platform downloads extra
        # artifacts, which a TLS-intercepting proxy blocks.
        $result = Adb shell am instrument -w -e class pipe.video.app.ta.CutExactnessAssemblyTest `
            "$testId/androidx.test.runner.AndroidJUnitRunner"
        $result | Select-String -Pattern '^(OK|Tests run|FAILURES|Time:)' | ForEach-Object { Ok $_.ToString().Trim() }
        # Pass only on an explicit "OK (n tests)": a crash, INSTRUMENTATION_FAILED
        # or a missing runner prints neither OK nor FAILURES!!!.
        if (-not ($result | Select-String -Pattern '^OK \(' -Quiet)) {
            $result | Select-String -Pattern 'AssertionError|^\d+\)|INSTRUMENTATION_FAILED|INSTRUMENTATION_RESULT: shortMsg|Process crashed|Unable to find instrumentation' |
                ForEach-Object { Warn $_.ToString().Trim() }
            Fail "Assembly tests did not pass."
        }
    } finally {
        # finally: a failing test must not leave the clone on the phone either.
        Remove-Package $testId
        Remove-Package $debugId
    }
}

Write-Host ""
Ok "Done - only $appId is installed"
