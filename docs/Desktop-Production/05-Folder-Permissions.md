# Folder access and permissions

## Design
- **Dynamic discovery**: `desktop/server.py` (`choices()`) resolves Windows Known Folders (`Desktop`, `Documents`, `Downloads`, `Pictures`, `Videos`) via `SHGetKnownFolderPath(..., KF_FLAG_DONT_VERIFY)` so redirected and OneDrive-moved user folders are detected automatically, and appends removable volumes (`GetDriveTypeW == 2`).
- **Native folder picker**: `desktop/LifeLens.cs` opens Windows `FolderBrowserDialog` (`ShowNewFolderButton = false`) and returns the selected path over the same-origin WebView2 message bridge (`folder|<path>`). Users never need to edit `.env` files or type paths.
- **No broad auto-scanning**: No folders are authorized by default. Fixed drive roots (e.g. `C:\`) are rejected; only specific folders inside fixed drives or removable drives can be authorized.
- **Persistence**: Authorized roots and their Windows volume serial numbers (`GetVolumeInformationW`) are stored per user in `%LOCALAPPDATA%\LifeLens\Database\library.sqlite` (`roots` table).

## Safety checks (`desktop/library.py` — `safe()` and `allowed()`)
- Rejects relative paths, UNC paths (`\\server\share`), `..` traversal, NTFS alternate data streams (`:` in path names), and non-fixed/non-removable drive types (e.g. network drives).
- Rejects blocked system and sensitive directories by default: `.git`, `.ssh`, `.aws`, `.env*`, `.gnupg`, `.codex`, `.venv`, `.gradle`, `.android`, `.vscode`, `.idea`, `node_modules`, `__pycache__`, `venv`, `$recycle.bin`, `appdata`, `windows`, `program files`, `program files (x86)`, `programdata`, `system volume information`, `lifelens-recovery`, `lifelens-build`, `test_data`, `storage`, `database`, plus the active LifeLens profile directory and application code directory.
- Rejects symlinks, junctions, and reparse points/cloud placeholders by inspecting `lstat()` and Windows file attributes:
  - `FILE_ATTRIBUTE_REPARSE_POINT` (`0x400`)
  - `FILE_ATTRIBUTE_OFFLINE` (`0x1000`)
  - `FILE_ATTRIBUTE_RECALL_ON_OPEN` (`0x40000`)
  - `FILE_ATTRIBUTE_RECALL_ON_DATA_ACCESS` (`0x400000`)
- Rejects overlapping roots (parent/child or case-insensitive duplicates).
- `desktop/app.manifest` declares `longPathAware=true`.
- Revocation (`remove`): deletes the root row, cascading to `files` (`PRAGMA foreign_keys=ON`, `PRAGMA secure_delete=ON`), immediately blocks previews (`404`) and search results, and **never deletes original user files**. Desktop previews stream from source rather than persisting thumbnails on disk.

## Verified results (2026-12-23)
| Check | Result |
|---|---|
| Known folder discovery (`SHGetKnownFolderPath`) | PASS — `Desktop`, `Documents`, `Downloads`, `Pictures`, `Videos` |
| OneDrive env folder inspection | PASS — root attributes `0x100031`, `safe() == True`; cloud-only placeholders with `0x400`/`0x1000`/`0x40000`/`0x400000` are skipped without recalling/downloading |
| Fixed drive root rejection (`P:\`) | PASS — `ValueError` |
| Blocked dirs (`.git`, `.ssh`, `.env`, `.env.local`, `node_modules`, `test_data`, `storage`, `database`, `Windows`, `AppData`, UNC, `..`) | PASS — rejected |
| NTFS junction rejection (`C:` — attrs `0x410`) | PASS — rejected by `safe()` |
| Overlapping & case-insensitive duplicate roots | PASS — `ValueError` |
| Unicode, spaces, `# &`, nested folder (`Docs Ω #1\nested folder\मराठी हिंदी notes # & 100%.txt`) | PASS — indexed and looked up |
| Long path (305 chars on FAT32 `P:\`) | PASS — indexed and retrieved |
| Revocation cleanup | PASS — root and DB rows deleted, `lookup()` returns `None`, original file preserved |

## Known limitations
- `FolderBrowserDialog` on .NET Framework 4.x uses the classic folder browser tree rather than the modern `IFileOpenDialog` picker.
- Hydrated OneDrive folders/files that carry a cloud-filter reparse point (`0x400`) are conservatively skipped unless the filter tag is explicitly inspected.
- NTFS symbolic-link creation on standard non-admin accounts requires Developer Mode; NTFS junction (`mklink /J`) was tested directly on `C:`.
