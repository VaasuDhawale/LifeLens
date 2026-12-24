# Windows desktop architecture

## Shell choice
Retained the lightweight native **C# / WinForms + Microsoft Edge WebView2** shell (`desktop/LifeLens.cs`) compiled with the built-in .NET Framework 4.x x64 compiler (`csc.exe`) rather than introducing a Rust/Tauri toolchain dependency.

| Layer | Technology | Role |
|---|---|---|
| Native shell | C# WinForms + `WebView2` (`LifeLens.exe`) | Single-instance lock, sidecar lifecycle, private WebView2 host, native folder picker, optional tray & sign-in launch |
| Frontend | React 19 + TypeScript + Vite (`--mode windows`) + Tailwind + Framer Motion | Approved Dashboard V22 UI + Windows onboarding/settings (`WindowsPanel.tsx`), served statically by the local sidecar |
| Local backend | Python 3.12 isolated CPython runtime (`desktop/server.py`) + FastAPI + Uvicorn | Authenticated localhost API, static frontend serving, previews, search, model management |
| Storage & index | SQLite (`library.sqlite`) + in-memory FAISS (`IndexFlatIP`) | Per-user independent DB, folder permissions, saved items, extracted text, hashes, float32 embeddings |
| AI / OCR (optional) | Sentence Transformers (`MiniLM`, `E5-small`), OpenCLIP (`ViT-B-32`), private Tesseract OCR | Installed on demand via pinned, SHA-256 verified manifest (`desktop/catalog.json`); CPU-only runtime (no CUDA) |

## Packaging layout (`%LOCALAPPDATA%\Programs\LifeLens\app\`)
- `LifeLens.exe`, `Microsoft.Web.WebView2.Core.dll`, `Microsoft.Web.WebView2.WinForms.dll`, `WebView2Loader.dll`
- `web\` — compiled Vite production bundle (`--mode windows`)
- `runtime\` — isolated CPython 3.12 embed-style runtime (`python312._pth`) with pinned distributions (no `.venv`, no `node_modules`, no CUDA/NVIDIA packages) and `runtime\code\` containing only allowlisted `desktop/`, `services/`, and `models/` modules
- `ocr\` — private `tesseract.exe` and required DLLs (language `.traineddata` packs downloaded/imported per user into `%LOCALAPPDATA%\LifeLens\Models\`)
- `dependencies.json`, `LifeLens-License.txt`, `WebView2-License.txt`

## Preserved modes
- Browser development mode (`vite dev` + FastAPI) remains untouched (`windowsApp` is `false` outside `--mode windows`).
- Capacitor Android app and Kotlin code remain untouched (34/34 unit tests passed prior to final desktop-only edits).
