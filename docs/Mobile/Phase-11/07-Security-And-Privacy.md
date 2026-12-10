# 07 — Security & Privacy Summary

See [docs/PRIVACY.md](../../../docs/PRIVACY.md) and [Phase-10 Security Audit](../Phase-10/04-Security-Audit-Backend-And-Android.md).
- Production builds fail closed if `AndroidKeyStore` is unavailable (Robolectric fallback disabled outside test environments).
- `.gitignore` excludes `*.keystore`, `*.jks`, `keystore.properties`, `release/`, `*.pem`, `*.key`, `.env`, `storage/`, and `database/faiss/`.
