<#
.SYNOPSIS
    Shared toolchain helpers for the scripts in this folder.

.DESCRIPTION
    Dot-source it:  . "$PSScriptRoot\common.ps1"

    Everything here was duplicated between release.ps1 and deploy.ps1 - JDK
    discovery and the DPAPI unlock especially, both of which are subtle enough
    that two copies would drift.
#>

function Info($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok($msg)   { Write-Host "  ok $msg" -ForegroundColor Green }
function Warn($msg) { Write-Host "  .. $msg" -ForegroundColor Yellow }
function Fail($msg) { Write-Host "  !! $msg" -ForegroundColor Red; exit 1 }

<#
    Runs a native executable without letting its stderr kill the script.

    PowerShell 5.1 wraps every stderr line from a native command in an ErrorRecord,
    and $ErrorActionPreference = 'Stop' promotes that to terminating. Gradle, adb
    and gh all write warnings there routinely, so a warning would otherwise abort a
    build that succeeded. The exit code is what actually decides success, and it is
    left in $LASTEXITCODE for the caller.

    -CaptureStderr folds stderr into the returned lines, as plain strings. Use it
    when the caller has to inspect an error message: adb, for one, reports
    INSTALL_FAILED_* on stderr, not stdout.
#>
function Invoke-Native {
    param(
        [Parameter(Mandatory)][string]$Exe,
        [string[]]$Arguments = @(),
        [switch]$CaptureStderr
    )
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        if ($CaptureStderr) {
            & $Exe @Arguments 2>&1 | ForEach-Object { "$_" }
        } else {
            & $Exe @Arguments
        }
    } finally { $ErrorActionPreference = $previous }
}

# Captured while this file is being dot-sourced: inside a function body
# $PSScriptRoot would resolve against the *calling* script instead.
$PipeScriptsDir = $PSScriptRoot

function Get-RepoRoot  { Split-Path -Parent $PipeScriptsDir }
function Get-SigningDir { Join-Path (Get-RepoRoot) 'signing' }

<#
    Refuses to run unless git really ignores the signing directory.

    The key lives inside the working tree, so the only thing standing between it
    and a public commit is one .gitignore line. Asking git directly - rather than
    trusting that the line is still there and still matches - is the difference
    between a rule and a hope. `git check-ignore` exits 1 when a path is NOT
    ignored, which is exactly the case worth stopping for.
#>
function Assert-SigningIgnored {
    # The configured keystore may live anywhere -keystore.properties says, not
    # only under signing\: check it and its password file wherever they are.
    foreach ($path in Get-ConfiguredSigningFiles) { Assert-IgnoredIfInRepo $path }

    $dir = Get-SigningDir
    if (-not (Test-Path $dir)) { return }
    foreach ($file in Get-ChildItem $dir -File -ErrorAction SilentlyContinue) {
        Invoke-Native 'git' @('check-ignore', '-q', $file.FullName) | Out-Null
        if ($LASTEXITCODE -ne 0) {
            Fail @"
$($file.Name) in signing\ is NOT ignored by git - refusing to continue.

The release key and its password live there. Add this to .gitignore before doing
anything else, then try again:
    /signing/
"@
        }
    }
}
<#
    Fails when $Path is inside the working tree and git would not ignore it.

    Works for files that do not exist yet (check-ignore matches the path, not the
    file), so it can guard a key before it is written. --no-index also catches a
    file that is ignored on paper but already tracked.
#>
function Assert-IgnoredIfInRepo([string]$Path) {
    if (-not $Path) { return }
    $root = [IO.Path]::GetFullPath((Get-RepoRoot)).TrimEnd('') + ''
    $full = [IO.Path]::GetFullPath($Path)
    if (-not $full.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) { return }
    Invoke-Native 'git' @('-C', $root, 'check-ignore', '-q', '--no-index', $full) | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Fail @"
$full is inside the repository and NOT ignored by git - refusing to continue.

It is signing material: a release commit would publish it. Move it under
signing\ (ignored) or outside the repository, or add it to .gitignore.
"@
    }
}

<#
    The keystore named in keystore.properties and its DPAPI password file next to
    it, as full paths ("~/" expanded, relative paths taken from the repo root).
#>
function Get-ConfiguredSigningFiles {
    $props = Join-Path (Get-RepoRoot) 'keystore.properties'
    if (-not (Test-Path $props)) { return @() }
    $line = Select-String -Path $props -Pattern '^\s*storeFile\s*=\s*(.+?)\s*$' | Select-Object -First 1
    if (-not $line) { return @() }
    $store = $line.Matches[0].Groups[1].Value
    if ($store.StartsWith('~')) { $store = $env:USERPROFILE + $store.Substring(1) }
    if (-not [IO.Path]::IsPathRooted($store)) { $store = Join-Path (Get-RepoRoot) $store }
    $store = [IO.Path]::GetFullPath($store)
    $pw = Join-Path (Split-Path -Parent $store) ([IO.Path]::GetFileNameWithoutExtension($store) + '.pw')
    return @($store, $pw)
}

<#
    Major Java version of an installed runtime, or 0 if it is unusable.
    Read from the JDK's own `release` file: running `javac -version` would trip
    PowerShell 5.1's NativeCommandError handling on some builds.
#>
function Get-JdkMajor([string]$Path) {
    if (-not $Path) { return 0 }
    if (-not (Test-Path (Join-Path $Path 'bin\javac.exe'))) { return 0 }  # JRE, not JDK
    $releaseFile = Join-Path $Path 'release'
    if (-not (Test-Path $releaseFile)) { return 0 }
    $match = Select-String -Path $releaseFile -Pattern '^JAVA_VERSION="?(\d+)' | Select-Object -First 1
    if (-not $match) { return 0 }
    return [int]$match.Matches[0].Groups[1].Value
}

<#
    Points JAVA_HOME at a real JDK 17+ for this process only.

    Android Studio's "Gradle JDK" setting applies inside the IDE alone; from a
    shell Gradle follows JAVA_HOME, and a machine-wide JAVA_HOME often names a JRE
    with no javac - which dies at :app:compileReleaseJavaWithJavac.
#>
function Use-Jdk([string]$JdkHome) {
    if (-not $JdkHome) {
        # Android Studio's bundled JBR first: a full JDK, and the one the IDE
        # builds with, so a command-line build matches what was tested there.
        $candidates = @(
            "$env:LOCALAPPDATA\Programs\Android Studio\jbr"
            "$env:ProgramFiles\Android\Android Studio\jbr"
            "${env:ProgramFiles(x86)}\Android\Android Studio\jbr"
            $env:STUDIO_JDK
            $env:JAVA_HOME
            $env:JDK_HOME
        )
        foreach ($vendorDir in @(
            "$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java",
            "$env:ProgramFiles\Microsoft", "$env:ProgramFiles\Zulu",
            "$env:ProgramFiles\Amazon Corretto", "$env:ProgramFiles\JetBrains\jbr"
        )) {
            if (Test-Path $vendorDir) {
                $candidates += (Get-ChildItem $vendorDir -Directory -ErrorAction SilentlyContinue).FullName
            }
        }
        # AGP needs 17+; among the valid ones take the newest.
        $JdkHome = $candidates |
            Where-Object { $_ } |
            Select-Object -Unique |
            ForEach-Object { [pscustomobject]@{ Path = $_; Major = Get-JdkMajor $_ } } |
            Where-Object { $_.Major -ge 17 } |
            Sort-Object Major -Descending |
            Select-Object -First 1 -ExpandProperty Path
    }

    if (-not $JdkHome) {
        Fail @"
No JDK 17+ found (JAVA_HOME is '$env:JAVA_HOME').
Install Android Studio, or pass one explicitly with -JdkHome 'C:\path\to\jdk'.
"@
    }
    $major = Get-JdkMajor $JdkHome
    if ($major -lt 17) { Fail "'$JdkHome' is not a JDK 17+ (needs bin\javac.exe and JAVA_VERSION >= 17)." }

    $env:JAVA_HOME = $JdkHome
    Ok "JDK $major -> $JdkHome"
}

<#
    Decrypts the release signing password into this process's environment.

    Never onto disk, and never onto a command line - a -P property would show up
    in the process list. Returns $true when a password was made available.
#>
function Unlock-SigningPassword {
    # In the project (gitignored) since the key was moved there; the old
    # per-user location still works so an existing setup does not break.
    $pwFile = Join-Path (Get-SigningDir) 'pipe.video-release.pw'
    if (-not (Test-Path $pwFile)) {
        $legacy = Join-Path $env:USERPROFILE '.android-keys\pipe.video-release.pw'
        if (Test-Path $legacy) { $pwFile = $legacy }
    }
    if (-not (Test-Path $pwFile)) {
        Warn "no encrypted password at $pwFile"
        Warn "the build will fall back to the debug key; run scripts\set-signing-password.ps1"
        return $false
    }
    try {
        # .Trim(): Set-Content leaves a trailing newline that ConvertTo-SecureString
        # rejects outright as a malformed blob.
        $secure = (Get-Content $pwFile -Raw).Trim() | ConvertTo-SecureString
    } catch {
        Fail @"
Could not decrypt $pwFile.
DPAPI ties it to the Windows account that created it, so this fails if the file
was copied from another machine or another user. Re-run:
    .\scripts\set-signing-password.ps1
"@
    }
    # The unmanaged copy is zeroed and freed straight away rather than left in
    # the process heap, where a memory or crash dump would expose it.
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure)
    try {
        $env:PIPE_KEYSTORE_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringUni($ptr)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeGlobalAllocUnicode($ptr)
    }
    Ok "Signing password unlocked for this build"
    return $true
}

function Clear-SigningPassword { $env:PIPE_KEYSTORE_PASSWORD = $null }

function Get-AndroidSdk {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    return "$env:LOCALAPPDATA\Android\Sdk"
}

function Get-Adb {
    $adb = Join-Path (Get-AndroidSdk) 'platform-tools\adb.exe'
    if (-not (Test-Path $adb)) { Fail "adb not found at $adb. Install the Android SDK platform-tools." }
    return $adb
}

function Get-ApkSigner {
    $buildTools = Get-ChildItem (Join-Path (Get-AndroidSdk) 'build-tools') -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if (-not $buildTools) { return $null }
    $exe = Join-Path $buildTools.FullName 'apksigner.bat'
    return $(if (Test-Path $exe) { $exe } else { $null })
}

<#
    Refuses an APK signed with the Android debug key.

    That key is identical on every machine, so anyone could forge an update; and
    a signature cannot be changed afterwards, so one debug-signed release strands
    every install on it forever.

    Fails, rather than warns, when apksigner is missing: an unverified APK is
    exactly how a debug-signed build would slip through.
#>
function Assert-ReleaseSigned([string]$Apk) {
    $apksigner = Get-ApkSigner
    if (-not $apksigner) {
        Fail @"
apksigner not found under $(Get-AndroidSdk)\build-tools, so the APK signature
cannot be verified. Install the SDK Build-Tools (Android Studio > SDK Manager).
"@
    }
    $certs = Invoke-Native $apksigner @('verify', '--print-certs', $Apk)
    if ($LASTEXITCODE -ne 0) { Fail "APK is not signed at all." }
    if ($certs -match 'CN=Android Debug') {
        Fail @"
This APK is signed with the Android DEBUG key - refusing to ship it.
Fix: run .\scripts\set-signing-password.ps1, then try again.
"@
    }
    $signer = ($certs | Select-String 'certificate DN:' | Select-Object -First 1).ToString().Trim()
    Ok "Signed by $signer"
}
