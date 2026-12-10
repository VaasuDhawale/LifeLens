# 06 — Mobile Security Foundation

## Controls Implemented
1. **Minimal Permissions (`AndroidManifest.xml`):** Only `android.permission.INTERNET` is declared. No `MANAGE_EXTERNAL_STORAGE`, camera, microphone, contacts, or location permissions are requested.
2. **Cleartext & Backup Restrictions (`AndroidManifest.xml`, `network_security_config.xml`):**
   - `android:allowBackup="false"`
   - `android:usesCleartextTraffic="false"`
   - `network_security_config.xml` enforces `cleartextTrafficPermitted="false"` with system trust anchors.
3. **Component Exposure:** Only `MainActivity` is `exported="true"` (as `MAIN`/`LAUNCHER`); `FileProvider` is `exported="false"`.
4. **Hardened WebView (`WebViewSecurityConfig.kt`, `capacitor.config.ts`):**
   - `allowFileAccess = false`, `allowContentAccess = false`
   - `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`
   - `mixedContentMode = MIXED_CONTENT_NEVER_ALLOW`
   - `setGeolocationEnabled(false)`
   - `webContentsDebuggingEnabled: false`
5. **Backend Isolation:** `app/http_policy.py` and `enable_remote_access = False` remain unchanged; no FastAPI endpoints are exposed to the network.
