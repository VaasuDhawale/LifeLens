# 01 — Environment Audit

**Workspace Verified:** `P:\New project 2` (`main` at `d22d397`, single worktree)

## Detected Tools & Versions
| Component | Detected Version / Path | Notes |
| --- | --- | --- |
| **Node.js** | `v24.15.0` | Verified in shell |
| **npm** | `11.12.1` | Used for Capacitor 6 installation & Vite builds |
| **Java / JDK** | OpenJDK `17.0.18` (`C:\Program Files\Eclipse Adoptium\jdk-17.0.18.8-hotspot`) | Compatible with Capacitor 6 + AGP 8.2.1 + Kotlin 1.9.24 |
| **Android Studio** | Installed at `C:\Program Files\Android\Android Studio` | — |
| **Android SDK** | `C:\Users\prana\AppData\Local\Android\Sdk` | `platforms: android-36, android-36.1`; `build-tools: 35.0.0, 36.1.0, 37.0.0`; `platform-tools`, `cmdline-tools`, `emulator`, `ndk`, `cmake` |
| **ADB / Devices** | `adb.exe` available in `platform-tools` | `0` physical devices attached; `0` AVDs configured (`emulator -list-avds` empty) |

## Configuration Notes
- `ANDROID_HOME` was unset in the default shell environment, so `frontend/android/local.properties` (`sdk.dir=C\:\\Users\\prana\\AppData\\Local\\Android\\Sdk`) and `scripts/build-android.ps1` set it automatically.
- Because `android-36` is installed (and `compileSdkVersion = 36`, `targetSdkVersion = 35`), `android.suppressUnsupportedCompileSdk=36` was added to `frontend/android/gradle.properties` for AGP 8.2.1 compatibility.
