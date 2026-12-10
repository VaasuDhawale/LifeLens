[CmdletBinding()]
param(
    [string]$KeystorePath = (Join-Path (Join-Path $env:USERPROFILE ".lifelens-signing") "lifelens-release.jks"),
    [string]$KeyAlias = "lifelens-release"
)

$ErrorActionPreference = "Stop"

$projectRoot = Split-Path -Parent $PSScriptRoot
$releaseDir = Join-Path $projectRoot "release\android"
$unsignedApk = Join-Path $releaseDir "LifeLens-AI-1.0.0-release-unsigned.apk"
$alignedApk = Join-Path $releaseDir "LifeLens-AI-1.0.0-release-aligned.apk"
$signedApk = Join-Path $releaseDir "LifeLens-AI-1.0.0-release.apk"

if (-not (Test-Path -LiteralPath $unsignedApk -PathType Leaf)) {
    throw "Unsigned release APK not found at $unsignedApk"
}

$buildToolsDir = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" -Directory |
    Sort-Object Name -Descending |
    Select-Object -First 1
if (-not $buildToolsDir) {
    throw "Android SDK build-tools not found under $env:LOCALAPPDATA\Android\Sdk\build-tools"
}
$zipalign = Join-Path $buildToolsDir.FullName "zipalign.exe"
$apksigner = Join-Path $buildToolsDir.FullName "apksigner.bat"
$keytool = (Get-Command "keytool.exe" -ErrorAction Stop).Source

$ksDir = Split-Path -Parent $KeystorePath
if (-not (Test-Path -LiteralPath $ksDir)) {
    New-Item -ItemType Directory -Path $ksDir -Force | Out-Null
}

function Convert-FromSecureString([System.Security.SecureString]$sec) {
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try {
        return [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    } finally {
        [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

try {
    $secPass = Read-Host "Enter LifeLens release keystore password (input hidden)" -AsSecureString
    $env:LIFELENS_KS_PASS = Convert-FromSecureString $secPass

    if (-not (Test-Path -LiteralPath $KeystorePath -PathType Leaf)) {
        $secConfirm = Read-Host "Confirm new keystore password (input hidden)" -AsSecureString
        $confirmPlain = Convert-FromSecureString $secConfirm
        if ($env:LIFELENS_KS_PASS -ne $confirmPlain) {
            throw "Passwords did not match. Keystore creation aborted."
        }
        $confirmPlain = $null
        Write-Host "Generating permanent RSA-2048 release keystore at $KeystorePath..."
        & $keytool -genkeypair `
            -v `
            -keystore $KeystorePath `
            -storetype PKCS12 `
            -alias $KeyAlias `
            -keyalg RSA `
            -keysize 2048 `
            -validity 10000 `
            -storepass:env LIFELENS_KS_PASS `
            -keypass:env LIFELENS_KS_PASS `
            -dname "CN=Vaasu Dhawale, O=LifeLens AI, L=Pune, ST=MH, C=IN"
        if ($LASTEXITCODE -ne 0) { throw "keytool failed with exit code $LASTEXITCODE" }
        Write-Host "Keystore created. Back up $KeystorePath to secure offline storage!"
    } else {
        Write-Host "Using existing release keystore at $KeystorePath"
    }

    Write-Host "Aligning APK with zipalign..."
    & $zipalign -p -f 4 $unsignedApk $alignedApk
    if ($LASTEXITCODE -ne 0) { throw "zipalign failed with exit code $LASTEXITCODE" }

    Write-Host "Signing release APK with apksigner..."
    & $apksigner sign `
        --ks $KeystorePath `
        --ks-key-alias $KeyAlias `
        --ks-pass env:LIFELENS_KS_PASS `
        --key-pass env:LIFELENS_KS_PASS `
        --v1-signing-enabled true `
        --v2-signing-enabled true `
        --v3-signing-enabled true `
        --out $signedApk `
        $alignedApk
    if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed with exit code $LASTEXITCODE" }

    Write-Host "Verifying APK signature and certificate..."
    & $apksigner verify --verbose --print-certs $signedApk
    if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed with exit code $LASTEXITCODE" }

    if (Test-Path -LiteralPath $alignedApk) {
        Remove-Item -LiteralPath $alignedApk -Force
    }

    $files = Get-ChildItem (Join-Path $releaseDir "*") -Include "*.apk", "*.zip"
    $sums = foreach ($f in $files) {
        $h = (Get-FileHash $f.FullName -Algorithm SHA256).Hash
        Write-Output ("{0}  {1}" -f $h, $f.Name)
    }
    $sums | Set-Content (Join-Path $releaseDir "SHA256SUMS.txt") -Encoding UTF8
    Write-Host "Signed APK ready: $signedApk"
    Write-Host "Updated SHA256SUMS.txt"
} finally {
    Remove-Item Env:LIFELENS_KS_PASS -ErrorAction SilentlyContinue
}
