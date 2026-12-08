<#
.SYNOPSIS
    Creates the release signing key and points the build at it.

.DESCRIPTION
    Prompts for the keystore password, so it is never passed on a command line
    (where it would land in the shell history) nor echoed to the screen.

    The keystore is written outside the repository - losing it means never being
    able to ship an update to an already-installed app, and a key sitting in a
    working tree is one `git add -f` away from being published.

    Writes keystore.properties at the repo root; app/build.gradle.kts reads it and
    signs release builds with this key instead of the Android debug key.

.PARAMETER KeystorePath
    Where to create the keystore. Defaults to signing\pipe.video-release.jks in
    the project (gitignored). A path inside the repository must be gitignored.

.PARAMETER Alias
    Key alias inside the keystore. Defaults to "pipe".

.PARAMETER Name
    Common Name on the certificate. Defaults to the git user.name.

.EXAMPLE
    .\scripts\make-signing-key.ps1
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path (Split-Path -Parent $PSScriptRoot) 'signing\pipe.video-release.jks'),
    [string]$Alias = 'pipe',
    [string]$Name
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

function Info($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok($msg) { Write-Host "  ok $msg" -ForegroundColor Green }
function Fail($msg) { Write-Host "  !! $msg" -ForegroundColor Red; exit 1 }

# --- keytool -----------------------------------------------------------------
# Ships with any JDK; the Android Studio JBR is the one guaranteed to be present
# on a machine that can build this project.
$keytool = @(
    "$env:LOCALAPPDATA\Programs\Android Studio\jbr\bin\keytool.exe"
    "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"
    "$env:JAVA_HOME\bin\keytool.exe"
) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1

if (-not $keytool) { Fail "keytool not found. Install Android Studio or set JAVA_HOME to a JDK." }


# Before the key moved into the project it lived in the user profile. An
# existing setup must keep signing with that key - a new one would make every
# installed copy refuse the update - so without an explicit -KeystorePath, use
# it when it is the only one there.
$legacyKeystore = Join-Path $env:USERPROFILE '.android-keys\pipe.video-release.jks'
if (-not $PSBoundParameters.ContainsKey('KeystorePath') -and
    -not (Test-Path $KeystorePath) -and (Test-Path $legacyKeystore)) {
    Fail @"
A release key already exists at $legacyKeystore.
Keep using it: run .\scripts\set-signing-password.ps1 (it finds it there), or move
it and its .pw file into signing\. This script will not create a second key.
"@
}

# A key written inside the working tree must be one git ignores: release.ps1
# commits with `git add -A`.
. "$PSScriptRoot\common.ps1"
Assert-IgnoredIfInRepo $KeystorePath
Assert-IgnoredIfInRepo (Join-Path (Split-Path -Parent $KeystorePath) `
    ([IO.Path]::GetFileNameWithoutExtension($KeystorePath) + '.pw'))

# --- Refuse to clobber an existing key ---------------------------------------
# Overwriting the keystore of a published app is unrecoverable: every installed
# copy would be stranded on the old signature.
if (Test-Path $KeystorePath) {
    Fail @"
$KeystorePath already exists.
Reuse it (put its password in keystore.properties) or pick another path with
-KeystorePath. This script will not overwrite a signing key.
"@
}

if (-not $Name) {
    $Name = (git -C $repoRoot config user.name)
    if (-not $Name) { $Name = $env:USERNAME }
}

# --- Password ----------------------------------------------------------------
$pw1 = Read-Host "Keystore password (min 6 characters)" -AsSecureString
$pw2 = Read-Host "Confirm password" -AsSecureString

$plain1 = [Runtime.InteropServices.Marshal]::PtrToStringUni(
    [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($pw1))
$plain2 = [Runtime.InteropServices.Marshal]::PtrToStringUni(
    [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($pw2))

if ($plain1 -ne $plain2) { Fail "Passwords do not match." }
if ($plain1.Length -lt 6) { Fail "keytool requires at least 6 characters." }

# --- Generate ----------------------------------------------------------------
$keyDir = Split-Path -Parent $KeystorePath
if (-not (Test-Path $keyDir)) { New-Item -ItemType Directory $keyDir | Out-Null }

Info "Creating 4096-bit RSA key, valid ~27 years"
# PKCS12 is the standard keystore format; JKS is legacy and makes keytool warn.
& $keytool -genkeypair -keystore $KeystorePath -storetype PKCS12 `
    -alias $Alias -keyalg RSA -keysize 4096 -validity 10000 `
    -storepass $plain1 -keypass $plain1 `
    -dname "CN=$Name, OU=pipe.video, O=pipe.video, C=FR"
if ($LASTEXITCODE -ne 0) { Fail "keytool failed." }
Ok "Keystore -> $KeystorePath"

# --- Wire it into the build --------------------------------------------------
# "~/" keeps the file portable between machines; build.gradle.kts expands it.
$storeRef = if ($KeystorePath.StartsWith($env:USERPROFILE)) {
    '~' + ($KeystorePath.Substring($env:USERPROFILE.Length) -replace '\\', '/')
} else {
    $KeystorePath -replace '\\', '/'
}

$propsFile = Join-Path $repoRoot 'keystore.properties'
# Names the key, holds no secret: the password lives DPAPI-encrypted next to the
# keystore and reaches Gradle through the environment (see set-signing-password.ps1).
$propsText = @(
    "storeFile=$storeRef"
    "keyAlias=$Alias"
) -join "`n"

# Not Set-Content -Encoding utf8: Windows PowerShell 5.1 prepends a BOM, and
# java.util.Properties.load() folds it into the first key name - the build then
# reads a null storeFile and dies with an unexplained NullPointerException.
[System.IO.File]::WriteAllText($propsFile, "$propsText`n", [System.Text.UTF8Encoding]::new($false))
Ok "keystore.properties written (gitignored, no secret)"

# ConvertFrom-SecureString with no -Key uses DPAPI, scoped to this Windows account.
$pwFile = Join-Path (Split-Path -Parent $KeystorePath) `
    ([IO.Path]::GetFileNameWithoutExtension($KeystorePath) + '.pw')
ConvertFrom-SecureString -SecureString $pw1 | Set-Content $pwFile -Encoding ascii
Ok "Encrypted password -> $pwFile"

Write-Host ""
Write-Host "Back up now, before publishing anything:" -ForegroundColor Yellow
Write-Host "  * $KeystorePath"
Write-Host "  * the password you just chose"
Write-Host "Lose either and you can never update an installed pipe.video again." -ForegroundColor Yellow
