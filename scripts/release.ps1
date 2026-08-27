<#
.SYNOPSIS
    Builds the release APK, tags the commit, and publishes a GitHub release with
    the APK attached.

.DESCRIPTION
    Uses the GitHub CLI (`gh`). Authenticate once with `gh auth login`.

.PARAMETER Version
    Version to release, e.g. "1.1.0". Updates versionName in app/build.gradle.kts
    and bumps versionCode. Omit to release the version already in the build file.

.PARAMETER Notes
    Release notes body. Defaults to the commit log since the previous tag.

.PARAMETER Draft
    Create the release as a draft.

.PARAMETER SkipBuild
    Reuse an already-built APK instead of running Gradle again.

.PARAMETER JdkHome
    JDK to build with. Autodetected when omitted; pass this only to override the
    choice (e.g. "C:\Program Files\Eclipse Adoptium\jdk-21").

.EXAMPLE
    .\scripts\release.ps1 -Version 1.1.0

.EXAMPLE
    .\scripts\release.ps1 -Version 1.2.0 -Notes "Ajout du GIF + sous-titres" -Draft
#>
[CmdletBinding()]
param(
    [string]$Version,
    [string]$Notes,
    [switch]$Draft,
    [switch]$SkipBuild,
    [string]$JdkHome
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

function Info($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok($msg) { Write-Host "  ok $msg" -ForegroundColor Green }
function Fail($msg) { Write-Host "  !! $msg" -ForegroundColor Red; exit 1 }

# --- Prerequisites -----------------------------------------------------------
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    Fail "GitHub CLI not found. Install it (winget install GitHub.cli) then run 'gh auth login'."
}
gh auth status 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "Not authenticated. Run 'gh auth login'." }

# --- JDK ---------------------------------------------------------------------
# Android Studio's "Gradle JDK" setting applies inside the IDE only; from a shell
# Gradle follows JAVA_HOME. A machine-wide JAVA_HOME often points at a JRE, which
# has no javac and dies at :app:compileReleaseJavaWithJavac. So pick a real JDK
# here rather than trusting the ambient environment.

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

if (-not $JdkHome) {
    # Android Studio's bundled JBR first: it is a full JDK and it is what the IDE
    # builds with, so a command-line release matches what was tested there.
    $candidates = @(
        "$env:LOCALAPPDATA\Programs\Android Studio\jbr"
        "$env:ProgramFiles\Android\Android Studio\jbr"
        "${env:ProgramFiles(x86)}\Android\Android Studio\jbr"
        $env:STUDIO_JDK
        $env:JAVA_HOME
        $env:JDK_HOME
    )
    # Then anything a vendor installer dropped in the usual places.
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
Install Android Studio, or pass one explicitly:
    .\scripts\release.ps1 -Version $Version -JdkHome 'C:\path\to\jdk'
"@
}
$jdkMajor = Get-JdkMajor $JdkHome
if ($jdkMajor -lt 17) { Fail "'$JdkHome' is not a JDK 17+ (needs bin\javac.exe and JAVA_VERSION >= 17)." }

# Scoped to this process, so the machine-wide JAVA_HOME is left alone.
$env:JAVA_HOME = $JdkHome
Ok "JDK $jdkMajor -> $JdkHome"

# --- Version handling --------------------------------------------------------
$gradleFile = Join-Path $repoRoot 'app/build.gradle.kts'
$gradleText = Get-Content $gradleFile -Raw

if ($Version) {
    if ($Version -notmatch '^\d+\.\d+\.\d+$') { Fail "Version must look like 1.2.3 (got '$Version')." }
    if ($gradleText -notmatch 'versionCode\s*=\s*(\d+)') { Fail "versionCode not found in app/build.gradle.kts." }
    $newCode = [int]$Matches[1] + 1
    $gradleText = $gradleText -replace 'versionCode\s*=\s*\d+', "versionCode = $newCode"
    $gradleText = $gradleText -replace 'versionName\s*=\s*"[^"]*"', "versionName = `"$Version`""
    Set-Content $gradleFile $gradleText -Encoding utf8 -NoNewline
    Ok "app/build.gradle.kts -> versionName $Version, versionCode $newCode"
} else {
    if ($gradleText -notmatch 'versionName\s*=\s*"([^"]+)"') { Fail "versionName not found in app/build.gradle.kts." }
    $Version = $Matches[1]
    Ok "Using existing version $Version"
}
$tag = "v$Version"

if (git tag --list $tag) { Fail "Tag $tag already exists locally." }

# --- Signing password --------------------------------------------------------
# Decrypted only into this process's environment, never onto disk and never onto
# a command line (a -P property would show up in the process list).
$pwFile = Join-Path $env:USERPROFILE '.android-keys\pipe.video-release.pw'
if (Test-Path $pwFile) {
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
    $env:PIPE_KEYSTORE_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringUni(
        [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure))
    Ok "Signing password unlocked for this build"
} else {
    Write-Host "  .. no encrypted password at $pwFile" -ForegroundColor Yellow
    Write-Host "     the build would fall back to the debug key; run scripts\set-signing-password.ps1" -ForegroundColor Yellow
}

# --- Build -------------------------------------------------------------------
$builtApk = Join-Path $repoRoot 'app/build/outputs/apk/release/app-release.apk'
if ($SkipBuild) {
    if (-not (Test-Path $builtApk)) { Fail "-SkipBuild set but no APK at $builtApk" }
    Ok "Reusing existing APK"
} else {
    Info "Building release APK (gradlew assembleRelease)"
    & (Join-Path $repoRoot 'gradlew.bat') assembleRelease
    if ($LASTEXITCODE -ne 0) { Fail "Gradle build failed." }
    if (-not (Test-Path $builtApk)) { Fail "APK not found at $builtApk" }
    $sizeMb = [math]::Round((Get-Item $builtApk).Length / 1MB, 1)
    Ok "APK built ($sizeMb MB)"
}

# The password is only needed by Gradle; drop it as soon as the build is over.
$env:PIPE_KEYSTORE_PASSWORD = $null

# --- Signature check ---------------------------------------------------------
# The debug key is a fallback that fires silently, and its certificate is public:
# anyone could forge an update. Worse, a signature cannot be changed after the
# fact - shipping one debug-signed APK strands every install on it forever. So
# refuse to publish before the tag is pushed, not after.
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$buildTools = Get-ChildItem "$sdk\build-tools" -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | Select-Object -First 1
$apksigner = if ($buildTools) { Join-Path $buildTools.FullName 'apksigner.bat' } else { $null }

if ($apksigner -and (Test-Path $apksigner)) {
    $certs = & $apksigner verify --print-certs $builtApk
    if ($LASTEXITCODE -ne 0) { Fail "APK is not signed at all." }
    $signer = ($certs | Select-String 'certificate DN:' | Select-Object -First 1).ToString().Trim()
    if ($certs -match 'CN=Android Debug') {
        Fail @"
This APK is signed with the Android DEBUG key - refusing to publish it.
That key is identical on every machine, so anyone could ship a forged update,
and installs could never migrate to a real key without uninstalling first.
Fix: run .\scripts\set-signing-password.ps1, then release again.
"@
    }
    Ok "Signed by $signer"
} else {
    Write-Host "  .. apksigner not found; signature NOT verified" -ForegroundColor Yellow
}

# Ship the APK under a versioned name.
$asset = Join-Path $env:TEMP "pipe.video-$Version.apk"
Copy-Item $builtApk $asset -Force

# --- Commit + tag + push -----------------------------------------------------
if (git status --porcelain) {
    Info "Committing version bump"
    git add -A
    git commit -m "Release $tag"
    if ($LASTEXITCODE -ne 0) { Fail "git commit failed." }
}

Info "Tagging $tag"
git tag -a $tag -m "Release $tag"
if ($LASTEXITCODE -ne 0) { Fail "git tag failed." }

$branch = (git branch --show-current).Trim()
Info "Pushing $branch and $tag"
git push origin $branch
if ($LASTEXITCODE -ne 0) { Fail "git push failed." }
git push origin $tag
if ($LASTEXITCODE -ne 0) { Fail "tag push failed." }
Ok "Pushed"

# --- Release notes -----------------------------------------------------------
if (-not $Notes) {
    # `git describe` exits non-zero and writes to stderr when no earlier tag exists
    # (i.e. the first release). PowerShell 5.1 turns a redirected native stderr into
    # a NativeCommandError, which $ErrorActionPreference = 'Stop' promotes to
    # terminating - killing the script after the tag has already been pushed.
    # `git tag --merged` answers the same question quietly: it exits 0 and returns
    # nothing when there is no predecessor.
    $prevTag = git tag --list --merged $tag --sort=-v:refname |
        Where-Object { $_ -ne $tag } |
        Select-Object -First 1
    $range = if ($prevTag) { "$prevTag..$tag" } else { $tag }
    $log = (git log $range --pretty=format:"- %s" --no-merges) -join "`n"
    $Notes = if ($log) { "## Changes`n`n$log" } else { "Release $tag" }
}
$notesFile = Join-Path $env:TEMP "pipe-release-notes-$Version.md"
Set-Content $notesFile $Notes -Encoding utf8

# --- Publish -----------------------------------------------------------------
Info "Creating GitHub release $tag"
$ghArgs = @('release', 'create', $tag, $asset, '--title', $tag, '--notes-file', $notesFile)
if ($Draft) { $ghArgs += '--draft' }
& gh @ghArgs
if ($LASTEXITCODE -ne 0) { Fail "gh release create failed." }

Remove-Item $notesFile, $asset -ErrorAction SilentlyContinue
Write-Host ""
Ok "Release published"
& gh release view $tag --web
