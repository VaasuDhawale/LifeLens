# Testing results and measurements

## Test host hardware
- OS: Microsoft Windows 11 Home Single Language (Build `26300`)
- CPU: AMD Ryzen 7 5800H with Radeon Graphics (`8` cores / `16` logical processors)
- RAM: `15.4` GB
- Drives tested: `P:\` (FAT32), `C:\` (NTFS)
- Windows Sandbox / Hyper-V: **Unavailable** (`WindowsSandbox.exe`: False, `vmconnect.exe`: False)

## Automated test suites
| Suite | Result | Notes |
|---|---|---|
| Backend + desktop pytest (`pytest -q`) | **50/50 passed** (`28.62 s`) | 3 SWIG deprecation warnings; includes new `test_incremental_modify_move_interrupt_and_clusters` |
| Frontend TypeScript (`tsc --noEmit`) | **PASS** | 0 errors |
| Frontend dashboard (`node --test tests/dashboard.test.mjs`) | **6/6 passed** (`2.76 s`) | |
| Android unit tests (`gradlew testDebugUnitTest --offline`) | **34/34 passed** (`0` failures, `0` skipped, `10` suites) | Passed prior to desktop-only fixes; Android/Kotlin files untouched |

## Final installed-app end-to-end verification (2026-12-23)
Installer: `release/windows/LifeLens-Setup.exe` (`308,068,466` bytes, SHA-256 `AE6D5A9CAC403AF348D7B83BC15D6AAA1CE5DC7300E61EB03970E3736007041D`).

| Check | Result | Measurement |
|---|---|---|
| Isolated silent install (`/S /ISOLATED`) | PASS (exit `0`) | `23,974 ms` |
| Installed payload integrity (strict SHA-256) | PASS | **`12,054 / 12,054`** exact matches |
| WebView2 launch + all 6 onboarding screens + Settings → Revisit setup → Return | PASS (exit `0`) | `6,484 ms` total (`service_ready_ms=2121`, `onboarding_ms=3395`) |
| Packaged sidecar `first_ready_ms` | PASS | `2,353 ms` |
| Exact search latency (mean of 10 queries) | PASS | `18 ms` |
| Basic preview, duplicate grouping (`2` locations), Marathi/Hindi Unicode | PASS | `0` failed, `0` skipped |
| English OCR (`eng`) import + index + search | PASS (`english_ocr: True`) | `925 ms` |
| Semantic & hybrid (`text` MiniLM) import + index + search | PASS (`semantic: True`, `hybrid: True`) | `14,536 ms` |
| Visual AI (`visual` OpenCLIP) import + index + query | PASS (`visual_matches: 1`) | `3,597 ms` |
| Sidecar restart (no re-embedding) | PASS | `2,267 ms`, `unchanged: 4`, `documents: 0`, `photos: 0`, `ocr: 0`, SQLite `57,344` bytes |
| Clean second profile isolation | PASS | `2,326 ms`, `0` files, `0` folders, `0` `DAX` matches |
| Reinstall (`/S /ISOLATED`) | PASS (exit `0`) | `29,130 ms`, profile DB hash unchanged |
| Uninstall (`Uninstall.exe /S`) | PASS (exit `0`) | `3,016 ms`, `app\` removed, profile DB hash unchanged |

## Additional targeted tests
- **Folder permissions**: Known Folders (`5`), OneDrive root attrs (`0x100031`), fixed-drive root & blocked-dir rejection, NTFS junction rejection on `C:` (`0x410`), overlap/case rejection, Unicode+spaces+`# &`, 305-char long path, revocation cleanup preserving originals — **ALL PASS**.
- **Model manager**: Corrupt import rejection, offline `hin`/`mar` install, live HTTPS `eng` download (`2,105 ms`), tampered active recovery (`Repair needed`) + repair old-dir cleanup, pause/resume/cancel (`Cancelled`), uninstall (`eng`/`visual`), `eng` OCR exact, `mar` OCR exact, `hin` OCR partial on unshaped Pillow PNG, `multilingual-e5-small` catalog HEAD `9/9` HTTP 200 — **PASS**.
- **Backend lifecycle**: Port `8000` held → sidecar bound `61927` (`8000` untouched), graceful shutdown `311 ms`, abrupt parent kill → orphan auto-exit `802 ms`, `Run\LifeLens` unset by default — **ALL PASS**.
- **Security & canary isolation**: 0 hardcoded dev paths/usernames/`0.0.0.0`, security headers, `403`s on bad token/origin/host/cross-site, `409` unconfirmed reset, `400` traversal, SVG attachment-only preview, cross-profile canary isolation (0 bytes leaked into clean profile) — **ALL PASS**.

## NOT TESTED (honest gaps)
- Clean Windows VM / separate user account without Python or Node.js (Sandbox & Hyper-V unavailable on Windows 11 Home).
- Low-memory machine constraint testing.
- Fully offline physical machine with complete offline model bundle.
- Full `470 MiB` `multilingual-e5-small` live download & retrieval run (only pinned URL HEAD `9/9` verified).
- Shaped Devanagari PDF/image OCR accuracy for Hindi (`hin`).
- Interactive GUI verification of tray minimize/restore, double-instance `MessageBox`, and live crash-restart reconnect inside WebView2.
- Authenticode signing and SmartScreen reputation.
