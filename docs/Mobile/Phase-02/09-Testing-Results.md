# 09 — Phase 02 Testing Results

| Check / Suite | Scope | Status | Observed Result |
| --- | --- | --- | --- |
| **Android Kotlin & Unit Tests** (`.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --no-daemon`) | `StorageAndModelsTest.kt` (file support classification, source deduplication, opaque IDs, URI ref counting, decompression-bomb bounds) + full Kotlin compilation | **PASS** | `BUILD SUCCESSFUL in 17s` |
| **Frontend TypeScript** (`npx.cmd tsc --noEmit`) | `platform.ts`, `MobileShell.tsx`, `Home.tsx`, `searchProviders.ts` | **PASS** | 0 errors |
| **Frontend Unit Tests** (`node --test tests/dashboard.test.mjs`) | Desktop dashboard rendering, Unicode queries, preview/download URLs, HTML misroute error | **PASS** | 4 passed, 0 failed |
| **Frontend Production Build** (`npm.cmd run build`) | Vite 7.3.8 production bundle | **PASS** | Built in `5.91s` (`399.00 kB` JS, `39.60 kB` CSS) |
| **Backend Regression** (`.venv\Scripts\python.exe -m pytest -v`) | `test_backend.py`, `test_multilingual.py`, `test_search_index_recovery.py`, `test_cross_device_security.py` | **PASS** | **43 passed, 0 failed** in `23.16s` |
| **Updated Android APK Build** (`.\gradlew.bat assembleDebug --no-daemon`) | Full Phase 02 APK packaging | **PASS** | `BUILD SUCCESSFUL in 16s` (`6,636,678` bytes) |
| **Physical Device / Emulator Runtime** (`adb devices`) | Live SAF pickers, Photo Picker, MediaStore scan, airplane-mode UI test | **NOT TESTED** | 0 ADB devices attached; 0 AVDs configured |
