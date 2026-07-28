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
    [switch]$SkipBuild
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
    $prevTag = (git describe --tags --abbrev=0 "$tag^" 2>$null)
    $range = if ($prevTag) { "$prevTag..$tag" } else { $tag }
    $log = (git log $range --pretty=format:"- %s" --no-merges) -join "`n"
    $Notes = if ($log) { "## Changements`n`n$log" } else { "Release $tag" }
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
