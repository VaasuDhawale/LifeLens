# 08 — Final Testing Results

| Check | Result | Details |
| :--- | :--- | :--- |
| Backend `pytest` (`.\.venv\Scripts\python.exe -m pytest -v`) | **PASS** | `45 passed, 3 warnings in 29.08s` (`0` failed, `0` skipped) |
| Android Unit Tests (`.\gradlew.bat :app:testDebugUnitTest`) | **PASS** | `34/34 passed` (`failures=0, errors=0, skipped=0`) across 10 suites |
| Android Release Build (`.\gradlew.bat assembleRelease`) | **PASS** | `BUILD SUCCESSFUL in 3m 6s` (`lintVitalRelease` passed; unsigned release APK) |
| Frontend (`tsc --noEmit`, `tests/dashboard.test.mjs`) | **PASS** | `0` TS errors, `4/4` tests passed |
| Physical Device Verification (`adb devices -l`) | **NOT TESTED** | `0` attached devices/emulators |
