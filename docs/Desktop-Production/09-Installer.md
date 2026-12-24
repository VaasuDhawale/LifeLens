# Windows installer

## Build pipeline
- Compiler: NSIS (`makensis.exe`, archive SHA-512 verified in `desktop/package.ps1`).
- Manifest/allowlist generator: `desktop/bundle.py` walks the staged candidate, enforces strict allowlist/denylist rules, checks that the JS bundle contains no `test_data/` filenames, verifies staged Python/JSON sources match the repository byte-for-byte, and emits `install.nsh`, `remove.nsh`, and `payload.json` (SHA-256 for every installed file).
- Script: `desktop/setup.nsi` (Unicode, `RequestExecutionLevel user`, `SetCompressor /FINAL zlib`, `CRCCheck force`, `ManifestDPIAware true`, x64 check, 1.3 GB free-space check).
- WebView2 bootstrapper: Microsoft-signed `MicrosoftEdgeWebview2Setup.exe` (Authenticode status verified before packaging) runs only if WebView2 Runtime is missing.

## Installation & upgrade behavior
- Installs per-user to `%LOCALAPPDATA%\Programs\LifeLens` (no admin rights required).
- Supports `/ISOLATED` flag for automated testing into `%LOCALAPPDATA%\LifeLens-Build\install-test` without touching Start Menu, Desktop shortcuts, Registry uninstall keys, or user profiles.
- Stages new files into `pending\`, checks whether `app\LifeLens.exe` is locked, atomically swaps `app\` → `previous\` → `pending\` → `app\` with rollback on rename failure, then deletes `previous\`.
- Never touches `%LOCALAPPDATA%\LifeLens\` (user database, models, settings, or original documents).
- Uninstaller removes only allowlisted payload files, Start Menu/Desktop shortcuts, uninstall key, and `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\LifeLens`; never deletes user data or original files.

## Exclusions enforced by `bundle.py`
Blocks `.pdf`, `.docx`, `.mp4`, `.apk`, `.npz`, `.safetensors`, `.traineddata`, `.pkl`, `.key`, `.keystore`, `.db`, `.jks`, `.faiss`, `.log`, `.sqlite`, `.env`, `.zip`, `.pyc`, `.bak`, `.jpg`, `.png`, `.xlsx`, and directories `.git`, `node_modules`, `uploads`, `storage`, `test_data`, `.venv`, `__pycache__`, `tests`, `database`, `tmp`.

## Distribution profiles & signing
- **Standard Installer**: `release/windows/LifeLens-Setup.exe` (includes app, frontend, Python runtime, native libs, Tesseract binary; optional AI/OCR models installed from inside LifeLens).
- **Offline Model Bundle**: Separate folder import supported via **AI Models → Import folder** (not bundled into the standard installer).
- **Code signing**: **NOT SIGNED** — no authorized Authenticode certificate is available. Windows SmartScreen will display an "Unknown publisher" warning. Do not bypass or disable SmartScreen.
