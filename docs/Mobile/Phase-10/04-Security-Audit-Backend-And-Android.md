# 04 — Backend & Android Security Audit

- **Backend Security (`45/45` pytest):**
  - `enable_remote_access = False` by default; reverse-proxy headers (`_has_proxy_headers`) rejected on loopback admin routes; `files:download` scope + 50 MiB limit enforced; `SharedSourceRegistry` + `check_no_links` guard all remote reads.
- **Android Security (`34/34` unit tests):**
  - `AndroidManifest.xml`: `allowBackup="false"`, `usesCleartextTraffic="false"`, `FileProvider` `exported="false"`, no `MANAGE_EXTERNAL_STORAGE`.
  - `network_security_config.xml`: `cleartextTrafficPermitted="false"`, system trust anchors only.
  - `WebViewSecurityConfig.kt`: Applied in `MainActivity.onCreate`; disables file/content/universal URL access and mixed content.
  - **Offline Cache Encryption at Rest (P1-01 Fixed):** `OfflineCacheManager.kt` now encrypts downloaded laptop files at rest using Android Keystore AES-256-GCM (`lifelens_offline_cache_key_v1`, with JVM AES-GCM fallback for Robolectric) in `.enc` format, decrypting in memory only when `authorizationState == "AUTHORIZED"`.
