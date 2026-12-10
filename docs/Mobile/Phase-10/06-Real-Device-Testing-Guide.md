# 06 — Real-Device Testing Guide (`NOT TESTED` on Host)

`adb.exe devices` reported **0 attached devices/emulators** on this host, so physical-device testing is **NOT TESTED** and remains a mandatory release gate before production release.

## Manual Verification Steps Once Device Is Attached
1. Install APK: `adb install -r "P:\New project 2\frontend\android\app\build\outputs\apk\debug\app-debug.apk"`
2. **Offline Phone Scenario:** Import text & visual ONNX model zips in `Settings`, disable Wi-Fi/mobile data, authorize Documents & Photos, index, and verify Exact, Keyword, Semantic, Hybrid, Visual, Similar Image, OCR, and Marathi/Hindi queries across app restart.
3. **Cross-Device Scenario:** Start Windows FastAPI backend over private HTTPS (e.g., Tailscale Serve), enable Mobile Access, share a test folder, pair Android via Challenge ID + 6-digit code, approve on Windows, run `Laptop` & `All Files` search, save a file `Keep Available Offline`, disconnect laptop, verify encrypted `.enc` offline search/preview, reconnect & sync modified file, revoke device, and confirm access denial & revocation cleanup.
