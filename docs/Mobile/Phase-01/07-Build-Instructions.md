# 07 — Build Instructions

## Automated Build Script
Run from `P:\New project 2`:
```powershell
.\scripts\build-android.ps1
```

## Manual Step-by-Step Commands
```powershell
Set-Location -LiteralPath 'P:\New project 2\frontend'
npx.cmd tsc --noEmit
npm.cmd run build
npx.cmd cap sync android
Set-Location -LiteralPath 'P:\New project 2\frontend\android'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleDebug --no-daemon
```

## Expected Output
- `P:\New project 2\frontend\android\app\build\outputs\apk\debug\app-debug.apk`
