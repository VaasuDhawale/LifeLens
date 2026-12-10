# 09 — Testing Results

| Suite | Result | Details |
| :--- | :--- | :--- |
| Backend `pytest` (`.\.venv\Scripts\python.exe -m pytest -v`) | **PASS** | `45 passed, 3 warnings in 13.65s` (0 failed, 0 skipped), including `test_phase09_remote_metadata_and_download.py` (`1/1`), `test_phase08_remote_security.py` (`1/1`), `test_cross_device_security.py` (`7/7`) |
| Android Unit Tests (`.\gradlew.bat :app:testDebugUnitTest`) | **PASS** | `32/32 passed` (`failures=0, errors=0, skipped=0`) across 9 suites, including `Phase09FederatedAndOfflineTest` (`3/3`) & `Phase08NetworkingAndPairingTest` (`3/3`) |
| Frontend TypeScript + Tests + Vite Build + `cap sync` | **PASS** | `tsc --noEmit` (0 errors), `node --test tests/dashboard.test.mjs` (`4/4 passed`), Vite (`431.60 kB` JS, `40.70 kB` CSS), `cap sync android` (`0.143s`) |
| Physical Device Cross-Device TLS / Streaming / Live Sync | **NOT TESTED** | `adb.exe devices` reported 0 attached devices/emulators |
