# Security and privacy verification

## Defensive controls reviewed
| Control | Implementation | Result |
|---|---|---|
| Per-user data isolation | `%LOCALAPPDATA%\LifeLens\` via `Environment.SpecialFolder.LocalApplicationData`; separate `Database`, `VectorIndexes`, `Models`, `Thumbnails`, `Cache`, `Logs`, `Configuration`, `Temporary`, `Backups` | PASS — verified by cross-profile canary test |
| No hardcoded developer paths | Regex scan of `desktop/*.py`, `desktop/*.cs`, `frontend/src/components/WindowsPanel.tsx` for username, workspace path, repo owner, `0.0.0.0` | PASS — 0 hits |
| Localhost-only binding | `127.0.0.1:0` with `SO_EXCLUSIVEADDRUSE`; never binds `0.0.0.0` | PASS |
| Per-session authentication | 256-bit CSPRNG token passed over anonymous stdin pipe (not CLI args, not disk, not logs); verified with `secrets.compare_digest` | PASS — missing/wrong token returns `403` |
| Origin / Host / Fetch-Site checks | Exact `Host` and `Origin` match; `Sec-Fetch-Site` restricted to `none`/`same-origin` | PASS — foreign `Origin`, `Host`, and `cross-site` return `403` |
| Request limits & headers | `64 KiB` JSON / `25 MiB + 64 KiB` upload limit; `transfer-encoding` rejected (`413`); `Cache-Control: no-store`, `Referrer-Policy: no-referrer`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, strict CSP (`object-src 'none'`, `base-uri 'none'`, `form-action 'none'`) | PASS |
| Safe previews (XSS & TOCTOU) | Verifies `lookup(path)` before and after reading exact byte count; SVG and non-allowlisted MIME types forced to `application/octet-stream` with `Content-Disposition: attachment` | PASS — SVG XSS attachment test verified |
| SQLite hardening | `PRAGMA secure_delete=ON`, `foreign_keys=ON`, `trusted_schema=OFF`, `quick_check`; parameterized queries | PASS |
| Path authorization & traversal | Rejects `..`, UNC, ADS, symlinks/junctions, cloud-placeholder flags, fixed-drive roots, blocked dev/OS folders | PASS — `..` returns `400`; junction rejected |
| WebView2 shell hardening | `IsInPrivateModeEnabled=true`, `AllowExternalDrop=false`, DevTools/host objects/context menus/autofill/password save/browser accelerator keys disabled; all permissions denied; new windows blocked; navigation locked to `origin + "/"`; external subresources return `403`; `WebMessageReceived` checks exact source and fixed command names | PASS (code inspection) |
| Model download integrity | HTTPS-only redirect handler, `certifi` CA bundle, pinned commit SHAs + byte counts + SHA-256, `use_safetensors=True`, `trust_remote_code=False`, no archive extraction, atomic pointer swap | PASS (verified live + corrupt test) |
| Credential protection | Desktop build stores zero persistent credentials or pairing tokens; remote device access is disabled by default; ephemeral session key stays in memory | PASS (future desktop pairing must wrap persisted keys with Windows DPAPI / Credential Manager) |
| Destructive action confirmation | `reset`, `remove`, `Uninstall`, `clear`, `thumbnails` require `confirm: true` | PASS — unconfirmed `reset` returns `409` |
| Sensitive logging & diagnostics | Backend disables request/access logging (`access_log=False`, `logging.disable(CRITICAL)`); shell `startup.log` records only timestamps, timings and event codes; diagnostics export contains only counts, byte sizes, installed model IDs and scan state | PASS |
| Installer hygiene | `RequestExecutionLevel user`, per-user install, `CRCCheck force`, allowlist + denylist blocking docs/media/databases/keys/venvs/git/test_data; JS bundle checked for `test_data` filenames | PASS — 12,054 files SHA-256 verified |

## Cross-profile synthetic canary isolation test (2026-12-23)
Run against the packaged candidate sidecar:
- **Profile A** authorized `dev_docs`, indexed `CANARY_DOC_8F3A9C.txt` containing `LIFELENS_ISOLATION_CANARY_8F3A9C92E1`, bookmarked it, completed onboarding, verified exact search hit (`count == 1`).
- **Profile B** (clean profile) returned:
  - `complete == False`, `count == 0`, `folders == []`, `saved == []`
  - `/api/v1/files`: `count == 0`; `/api/v1/clusters`: `count == 0`
  - Exact & keyword search for canary token, filename, and content: `count == 0`
  - `/api/v1/files/preview?path=<Profile A canary>`: HTTP `404`
  - Raw byte scan of every file under Profile B (SQLite DB, logs, cache): **0 occurrences** of canary token or filename.

## Known limitations / residual risks
- **Unsigned installer**: `LifeLens-Setup.exe` is not Authenticode-signed (no signing certificate available); Windows SmartScreen will warn users until signed.
- **Git history exposure**: Historical `test_data/` files remain retrievable from prior Git commits until the owner approves and executes the separate history-cleanup plan (see `01-Privacy-Audit.md` and `FINAL-DESKTOP-PRODUCTION-REPORT.md`).
- **Android pairing / desktop future**: Remote device access is disabled in the Windows desktop build. When enabled later, persisted keys must use Windows DPAPI / Credential Manager.
- **Clean-machine physical/VM test**: Not yet run on a separate clean Windows user/VM without Python or Node.js.
