# Verification results · 20 December 2026

Work ran in `P:\New project 2` on `main` at `0273a9841bdeadf038e6b0a34a262042fbb1ac16`. All generated data, test indexes, browser evidence and build products stayed outside Git staging.

## Regression summary

| Check | Result | Evidence and scope |
|---|---|---|
| TypeScript | PASS | `npm.cmd run typecheck` from `frontend` |
| Frontend regression | 6/6 passed | Nine destinations, grouping, file grid and previews, Unicode query and filters, encoded file paths, invalid HTML responses |
| Backend regression | 46 passed | Three SWIG dependency deprecation warnings. Includes listing coverage, search, persistence, multilingual input, access controls, remote metadata and download checks. |
| Retrieval API | 18/18 expected outcomes | 15 correct first results, 3 empty controls. Small controlled corpus only. |
| Browser integration | PASS for exercised flows | FastAPI on loopback with isolated storage, actual Vite UI and Chrome. Production build separately served on port 4173. |
| Responsive layout | 81 page and width combinations | Zero document overflows. No sampled compact touch control below 42 px. See [mobile checks](05-Mobile-Adaptation.md). |
| Production and Capacitor | PASS | Vite 7.3.8 transformed 1998 modules in 3.76 s in the final build. Required styles found. All three files matched in dist, Capacitor and the APK. |
| Android | 34 passed, 0 skipped | Full offline build took 2m 49s with 83 tasks executed. After the final web stagger change the build and unit tests passed again in 39 s, 23 tasks executed and 60 up to date. |
| APK identity | PASS against local original | One matching Android Debug certificate, v2 signature, package, version and SDK levels. |
| Installed-app upgrade and hardware | **NOT TESTED** | No physical device or configured AVD. See [device checklist](05-Mobile-Adaptation.md). |

The original frontend baseline passed four existing tests. The backend baseline passed 45 tests. The additional backend test covers unique file counting for an image with OCR and duplicate text records. The private searchable text stays out of the response.

## Retrieval diagnosis

The earlier misses were reproduced against an isolated copy of the existing 19-file index. There were 16 text and 3 image candidates. A filename-style PDF title reached only 0.26735 text similarity and 0.19254 visual similarity. The highest visual score for “dark forest” was 0.22034. These were below the existing 0.45 text and 0.25 visual-text thresholds. There was no evidence that changing rank order or dropping thresholds would correct this. Cached models produced usable embeddings for appropriate examples. No AI query was redirected to keyword search.

The controlled run used an independent ten-file corpus with plain text, a PDF, three distinct illustrations and one rasterized English OCR target. Requests went to the engine through the local API. Text requests used 0.45, visual text used the default 0.25 and image-to-image used the desktop default 0.60. Higher scores indicate stronger matches within each mode.

| Probe | Intended result | Observed |
|---|---|---|
| Exact `DAX` | Revenue.txt only, excluding DAXON | First, 1.0000 |
| Keyword `Power BI revenue` | Revenue.txt | First, 0.8067 |
| Semantic `Goa trip` | Field notes.txt | First, 0.7881 |
| Semantic `weekend vacation at a coastal hotel in Goa` | Field notes.txt | First, 0.8679 |
| Hybrid `DAX measures` | Revenue.txt | First of two, 0.7625 |
| Marathi exact `माझी गोव्याची सहल` and keyword `गोव्याची सहल` | Workshop.txt | First in both |
| Hindi exact `विज्ञान की किताबें` and keyword `पुस्तकालय विज्ञान` | Reading list.txt | First in both |
| English OCR exact `ORCHID LANTERN` and keyword `7429` | Scan.png | First in both |
| Visual `mountain landscape` | Frame 1.png | First, 0.3107 |
| Visual `drawing of a cat` | Frame 2.png | First, 0.3132 |
| Visual `red sports car` | Frame 3.png | First, 0.2998 |
| Same image supplied as a new upload | Frame 2.png | First, 1.0000 |
| Exact `unicorn meadow 80314`, absent PDF-title semantic probe, visual `dark forest` | No match | Empty for all three |

English OCR used a portable Tesseract 5.4.0 executable and English trained data in the ignored verification directory. There was no system-wide installation. Marathi and Hindi were verified as Unicode text with exact and keyword search. This run establishes neither Indic OCR nor cross-language semantic accuracy. A same-image match also does not measure near-duplicate robustness.

The controlled test was repeated after a process restart with saved vectors. Ranks persisted and index hashes held before the separate browser upload. The four original FAISS vector and metadata files were compared with the pre-test SHA-256 manifest and had zero differences. Watchers, model downloads and remote access were disabled for isolated testing. No user index was rebuilt.

## Interactive checks

- Dashboard showed ten unique files, six documents and four images. Coverage read 70% text, 40% visual and 10% OCR. The weekly and monthly controls, month navigation, full calendar, Today and carousel movement worked.
- The PDF preview opened in its embedded viewer and a photo loaded into its image preview. Saving both files produced two entries in Collections. Filtering and source controls, score adjustment from 0.45 to 0.50, query retention on preview dismissal and direct Search results worked. Similar-image search from Photos selected Search.
- A held old response could not replace the newer query. Loading, empty results and an intentionally aborted network request exercised the waiting, empty and alert states. The model panel linked to visual search. Device refresh worked and pairing remained disabled under the isolated configuration. Live device pairing was not attempted.
- A temporary browser upload was indexed and found by its text. Removal was limited to that test index entry. The API reported `source_deleted=false`. The browser retained the same page time origin across navigation and did not replay the opening.
- Production HTML loaded the new JS and CSS with HTTP 200. All nine pages held the rail at the same vertical position. Keyboard activation and Escape restored focus to Preview Scan.png. Skip, Escape and reduced motion each showed the real count of ten. The [recording review](06-Visual-Comparison.md) covers the launch and page changes.
- After restarting FastAPI, the first production capture exceeded a 10 s locator timeout during initial semantic model loading. A direct call returned Field notes.txt at 0.7881. The subsequent production recording with a longer wait succeeded. First-query latency remains model and machine dependent.

## Build integrity

Tailwind's content paths are relative to the frontend working directory. Invoking tooling from the repository root had produced a warning. Running from `frontend` resolved it without any configuration changes. The generated stylesheet contained the grid, rounded, native, safe-area, rail, overview, category and file-grid selectors and the uncover keyframes.

An initial Capacitor sync encountered a busy generated directory while the Vite watcher was active on the P: volume. Closing that owned process released it. Both subsequent synchronizations passed. The final files below were built at 21:55:08 local time and compared byte for byte through the APK's `assets/public` directory.

| Asset | Bytes | SHA-256 |
|---|---:|---|
| `index.html` | 774 | `433D52E162D8C78E892D2B20D57E6208B563A960005FD2951808E9F9172BC2DF` |
| `assets/index-BcrhbVCn.js` | 456830 | `DDB29BBD7324F4144DC054747480033E359D37357CAC4598B0D865157FD2ED7B` |
| `assets/index-mjWaDQc5.css` | 53571 | `A888BD2C90C5094F32BAC2A9BDE0DBA5DE76618A5257690FABF128718A8F6BC6` |

The Android run covered migrations, Room, indexing recovery, hashing, cancellation, tokenization, exact and semantic search, model integrity, embedding compatibility, visual retrieval, OCR/extraction, secure pairing, offline behavior and revoked access. It included one existing example test. Build warnings involved existing Kotlin deprecations, unused variables and annotation-processor options. There were no failing or skipped tests.

## Test APK

| Item | Verified value |
|---|---|
| Test copy | `P:\New project 2\release\android\LifeLens-AI-V22-test.apk` |
| Build output | `frontend\android\app\build\outputs\apk\debug\app-debug.apk` |
| Size | 136,464,168 bytes |
| SHA-256 | `4A65ED8C08CF155FC3FDBCFEA2A3DB6AA16ADB565F6C4639C08B91867FD6AD55` |
| Package and version | `com.vaasudhawale.lifelens` · 1.0.0 · code 2 |
| Android levels | Minimum 24, target 35, compile 36 |
| Signing | APK Signature Scheme v2, one Android Debug signer |
| Certificate SHA-256 | `1a4035aa69a9ca09429857bac65457d58b2b2bf75525b6477e0bb015ee379e42` |
| Preserved root `LifeLens-AI.apk` SHA-256 | `3BF82118993898C0F68B5FB283881AED18192876FC3F042C036FCCFAF21FBD83` |

The original root APK and this test APK match on package identity, version, minimum and target SDK and certificate. The test APK remains debuggable with the existing signing identity and unchanged version code. No new key was created. Compatibility with the installed copy and data retention on upgrade still require a device.

## Commands for repeatable checks

Use a separate PowerShell session for isolated backend tests. The following sets process-local paths and leaves the user's normal environment alone.

```powershell
Set-Location -LiteralPath 'P:\New project 2'
$testRoot = Join-Path $PWD ('tmp\v22-regression-' + [guid]::NewGuid())
$env:STORAGE_DIR = Join-Path $testRoot 'storage'
$env:INDEX_DIR = Join-Path $testRoot 'index'
$env:ENABLE_FILE_WATCHER = 'false'
$env:ENABLE_REMOTE_ACCESS = 'false'
$env:CLIP_ALLOW_DOWNLOAD = 'false'
$env:SBERT_ALLOW_DOWNLOAD = 'false'
$env:HF_HUB_OFFLINE = '1'
.\.venv\Scripts\python.exe -m pytest -q tests
```

The following uses the existing frontend dependencies, cached Gradle components and Android SDK. Close this project's Vite watcher before synchronization on this drive.

```powershell
Set-Location -LiteralPath 'P:\New project 2\frontend'
npm.cmd run typecheck
node.exe --test tests/dashboard.test.mjs
npm.cmd run build
.\node_modules\.bin\cap.cmd sync android
Set-Location -LiteralPath 'P:\New project 2\frontend\android'
.\gradlew.bat --offline --no-watch-fs --max-workers=2 --console=plain :app:assembleDebug :app:testDebugUnitTest --rerun-tasks
$tools = Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools\35.0.0'
$apk = (Resolve-Path 'app\build\outputs\apk\debug\app-debug.apk').Path
& "$tools\apksigner.bat" verify --verbose --print-certs $apk
& "$tools\aapt.exe" dump badging $apk
Get-FileHash -LiteralPath $apk -Algorithm SHA256
```

The private probe script and its JSON results live in `tmp\Dashboard-V22-before-0273a98\final`. That script uploads fixtures to the active loopback API. Use it only with a separately isolated service. The normal startup commands are in the [final report](FINAL-DASHBOARD-V22-REPORT.md).
