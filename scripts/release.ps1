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

. "$PSScriptRoot\common.ps1"

# The signing key sits in the working tree; make sure git still hides it.
Assert-SigningIgnored

# --- Prerequisites -----------------------------------------------------------
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) {
    Fail "GitHub CLI not found. Install it (winget install GitHub.cli) then run 'gh auth login'."
}
gh auth status 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "Not authenticated. Run 'gh auth login'." }

# --- JDK ---------------------------------------------------------------------
Use-Jdk $JdkHome

# --- Version handling --------------------------------------------------------
$gradleFile = Join-Path $repoRoot 'app/build.gradle.kts'
# Read as UTF-8 explicitly: PowerShell 5.1's Get-Content decodes a BOM-less file
# with the ANSI code page, so every release re-encoded the non-ASCII characters
# in the file's comments into mojibake when it wrote the file back.
$gradleText = [System.IO.File]::ReadAllText($gradleFile, [System.Text.Encoding]::UTF8)

if ($Version) {
    if ($Version -notmatch '^\d+\.\d+\.\d+$') { Fail "Version must look like 1.2.3 (got '$Version')." }
    if ($gradleText -notmatch 'versionCode\s*=\s*(\d+)') { Fail "versionCode not found in app/build.gradle.kts." }
    $newCode = [int]$Matches[1] + 1
    $gradleText = $gradleText -replace 'versionCode\s*=\s*\d+', "versionCode = $newCode"
    $gradleText = $gradleText -replace 'versionName\s*=\s*"[^"]*"', "versionName = `"$Version`""
    # Not Set-Content -Encoding utf8: PowerShell 5.1 prepends a BOM, which would
    # end up at the top of a Kotlin source file.
    [System.IO.File]::WriteAllText($gradleFile, $gradleText, [System.Text.UTF8Encoding]::new($false))
    Ok "app/build.gradle.kts -> versionName $Version, versionCode $newCode"
} else {
    if ($gradleText -notmatch 'versionName\s*=\s*"([^"]+)"') { Fail "versionName not found in app/build.gradle.kts." }
    $Version = $Matches[1]
    Ok "Using existing version $Version"
}
$tag = "v$Version"

if (git tag --list $tag) { Fail "Tag $tag already exists locally." }

# --- Signing password + build -----------------------------------------------
$builtApk = Join-Path $repoRoot 'app/build/outputs/apk/release/app-release.apk'
if ($SkipBuild) {
    if (-not (Test-Path $builtApk)) { Fail "-SkipBuild set but no APK at $builtApk" }
    Ok "Reusing existing APK"
} else {
    # try/finally: Fail exits, and a script run from a console shares its
    # process, so without this a failed build would leave the plaintext password
    # in the caller's environment.
    try {
        Unlock-SigningPassword | Out-Null
        Info "Building release APK (gradlew assembleRelease)"
        Invoke-Native (Join-Path $repoRoot 'gradlew.bat') @('assembleRelease')
        if ($LASTEXITCODE -ne 0) { Fail "Gradle build failed." }
    } finally {
        Clear-SigningPassword
    }
    if (-not (Test-Path $builtApk)) { Fail "APK not found at $builtApk" }
    $sizeMb = [math]::Round((Get-Item $builtApk).Length / 1MB, 1)
    Ok "APK built ($sizeMb MB)"
}
# Also on -SkipBuild: a password already in the caller's environment must not be
# inherited by the git and gh processes below.
Clear-SigningPassword

# --- Signature check ---------------------------------------------------------
# Before the tag is pushed, not after: a debug-signed APK must never be
# published, and the failure has to happen while it is still cheap.
Assert-ReleaseSigned $builtApk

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
[System.IO.File]::WriteAllText($notesFile, $Notes, [System.Text.UTF8Encoding]::new($false))

# --- Publish -----------------------------------------------------------------
Info "Creating GitHub release $tag"
$ghArgs = @('release', 'create', $tag, $asset, '--title', $tag, '--notes-file', $notesFile)
if ($Draft) { $ghArgs += '--draft' }
Invoke-Native 'gh' $ghArgs
if ($LASTEXITCODE -ne 0) { Fail "gh release create failed." }

Remove-Item $notesFile, $asset -ErrorAction SilentlyContinue
Write-Host ""
Ok "Release published"
& gh release view $tag --web
