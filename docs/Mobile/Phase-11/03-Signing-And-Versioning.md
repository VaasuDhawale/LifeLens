# 03 — Signing & Versioning

- **Application ID:** `com.vaasudhawale.lifelens` | **Version:** `1.0.0` (`versionCode 2`).
- **Signing Config:** `build.gradle` reads `LIFELENS_KEYSTORE_*` environment variables or `frontend/android/keystore.properties` (excluded in `.gitignore`).
- **Status:** **BLOCKED** — No authorized production keystore exists in the workspace, and no unauthorized key was generated. `assembleRelease` produced `LifeLens-AI-1.0.0-release-unsigned.apk` without using the debug key.
