[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$frontendDir = Join-Path $projectRoot 'frontend'
$androidDir = Join-Path $frontendDir 'android'
$gradlew = Join-Path $androidDir 'gradlew.bat'

if (-not $env:ANDROID_HOME -and (Test-Path "$env:LOCALAPPDATA\Android\Sdk")) {
    $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
}

Write-Host "1. Verifying tools..."
& node -v | Out-Null
& npm.cmd -v | Out-Null
Get-Command java -ErrorAction Stop | Out-Null
if (-not (Test-Path -LiteralPath $gradlew -PathType Leaf)) {
    throw "Gradle wrapper not found at $gradlew"
}

Write-Host "2. Typechecking and building frontend..."
Push-Location -LiteralPath $frontendDir
try {
    & npx.cmd tsc --noEmit
    if ($LASTEXITCODE -ne 0) { throw "TypeScript check failed." }

    & npm.cmd run build
    if ($LASTEXITCODE -ne 0) { throw "Frontend build failed." }

    Write-Host "3. Syncing Capacitor Android assets..."
    & npx.cmd cap sync android
    if ($LASTEXITCODE -ne 0) { throw "Capacitor sync failed." }
} finally {
    Pop-Location
}

Write-Host "4. Building Android debug APK..."
Push-Location -LiteralPath $androidDir
try {
    & $gradlew assembleDebug --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle assembleDebug failed." }
} finally {
    Pop-Location
}

$apkPath = Join-Path $androidDir 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $apkPath -PathType Leaf)) {
    throw "Expected APK not found at $apkPath"
}

$apkInfo = Get-Item -LiteralPath $apkPath
$hash = (Get-FileHash -LiteralPath $apkPath -Algorithm SHA256).Hash
Write-Host "APK_PATH: $($apkInfo.FullName)"
Write-Host "APK_SIZE_BYTES: $($apkInfo.Length)"
Write-Host "APK_TIMESTAMP: $($apkInfo.LastWriteTime.ToString('o'))"
Write-Host "APK_SHA256: $hash"
