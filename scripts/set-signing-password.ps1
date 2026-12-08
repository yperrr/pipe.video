<#
.SYNOPSIS
    Stores the release keystore password encrypted for this Windows account.

.DESCRIPTION
    Signing needs the password in clear text, so it cannot be hashed - whatever
    signs the APK has to be able to decrypt the private key. What can be changed
    is *who* is able to read it.

    DPAPI (via ConvertFrom-SecureString) derives its key from the current Windows
    account, so the file it writes is useless anywhere else: copied to another
    machine, read from another account, or picked up by a cloud-sync folder or a
    disk backup, it yields nothing. It does not defend against code already
    running as you - nothing stored locally can.

    scripts/release.ps1 decrypts this file and hands the password to Gradle through
    an environment variable, so keystore.properties keeps no secret at all.

    Run this after creating the key, and again after every password change.

.PARAMETER KeystorePath
    Keystore the password belongs to. Defaults to signing\pipe.video-release.jks
    in the project, or the former %USERPROFILE%\.android-keys location when only
    that one exists.

.PARAMETER Alias
    Key alias to verify against. Defaults to "pipe".

.EXAMPLE
    .\scripts\set-signing-password.ps1
#>
[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path (Split-Path -Parent $PSScriptRoot) 'signing\pipe.video-release.jks'),
    [string]$Alias = 'pipe'
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

function Info($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok($msg) { Write-Host "  ok $msg" -ForegroundColor Green }
function Fail($msg) { Write-Host "  !! $msg" -ForegroundColor Red; exit 1 }


# Before the key moved into the project it lived in the user profile. An
# existing setup must keep signing with that key - a new one would make every
# installed copy refuse the update - so without an explicit -KeystorePath, use
# it when it is the only one there.
$legacyKeystore = Join-Path $env:USERPROFILE '.android-keys\pipe.video-release.jks'
if (-not $PSBoundParameters.ContainsKey('KeystorePath') -and
    -not (Test-Path $KeystorePath) -and (Test-Path $legacyKeystore)) {
    $KeystorePath = $legacyKeystore
    Ok "Using the existing key at $KeystorePath"
}

if (-not (Test-Path $KeystorePath)) {
    Fail "No keystore at $KeystorePath. Create one first: .\scripts\make-signing-key.ps1"
}

$keytool = @(
    "$env:LOCALAPPDATA\Programs\Android Studio\jbr\bin\keytool.exe"
    "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"
    "$env:JAVA_HOME\bin\keytool.exe"
) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $keytool) { Fail "keytool not found. Install Android Studio or set JAVA_HOME to a JDK." }

# --- Ask ---------------------------------------------------------------------
$secure = Read-Host "Keystore password for $(Split-Path -Leaf $KeystorePath)" -AsSecureString
$plain = [Runtime.InteropServices.Marshal]::PtrToStringUni(
    [Runtime.InteropServices.Marshal]::SecureStringToGlobalAllocUnicode($secure))
if (-not $plain) { Fail "Empty password." }

# --- Verify before storing ---------------------------------------------------
# A typo here would only surface at the next release, after the version bump and
# the tag have already been pushed. Piped to stdin rather than passed as
# -storepass, which would expose it in the process list.
Info "Checking the password against the keystore"
$plain | & $keytool -list -keystore $KeystorePath -storetype PKCS12 -alias $Alias | Out-Null
if ($LASTEXITCODE -ne 0) { Fail "keytool rejected that password (or alias '$Alias' is missing)." }
Ok "Password accepted by keytool"

# --- Store -------------------------------------------------------------------
# ConvertFrom-SecureString with no -Key uses DPAPI, CurrentUser scope.
$pwFile = Join-Path (Split-Path -Parent $KeystorePath) `
    ([IO.Path]::GetFileNameWithoutExtension($KeystorePath) + '.pw')
ConvertFrom-SecureString -SecureString $secure | Set-Content $pwFile -Encoding ascii
Ok "Encrypted password -> $pwFile"

# --- Strip the plaintext from keystore.properties ----------------------------
# Rewritten in place: the file keeps naming the key, it just stops holding the
# secret. Only storeFile/keyAlias survive.
$propsFile = Join-Path $repoRoot 'keystore.properties'
if (Test-Path $propsFile) {
    $kept = Get-Content $propsFile | Where-Object { $_ -notmatch '^\s*(storePassword|keyPassword)\s*=' }
    if ((Get-Content $propsFile) -match '^\s*(storePassword|keyPassword)\s*=') {
        [System.IO.File]::WriteAllText(
            $propsFile, (($kept -join "`n") + "`n"), [System.Text.UTF8Encoding]::new($false))
        Ok "Removed storePassword/keyPassword from keystore.properties"
    }
}

Write-Host ""
Write-Host "Release builds now take the password from the environment." -ForegroundColor Yellow
Write-Host "  .\scripts\release.ps1     decrypts it for you"
Write-Host "  Android Studio            has no access, so its release builds fall"
Write-Host "                            back to the debug key on purpose"
