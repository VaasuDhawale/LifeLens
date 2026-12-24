# Incremental indexing
One worker reconciles selected roots every minute while running. A changed identity, size, timestamp or capability profile schedules processing. On non-NTFS/ReFS volumes (such as FAT32/exFAT), `matches()` also verifies the SHA-256 digest so same-size rewrites within coarse timestamps are detected. SHA-256 enables content reuse, including moves. One SQLite commit per file stores extracted text and model-specific chunks together. Restart retries an interrupted file. Disconnected volumes are suppressed without purging their rows. Missing files under available roots are reconciled. Unchanged files skip model execution. Vector search builds an in-memory FAISS flat index for each request, so large corpora need performance testing.

## Fixes & verified results (2026-12-23)
- Fixed `desktop/library.py`:
  - Preserved `uid` and `saved` bookmarks for in-place edits at the same path.
  - Preserved `uid` and `saved` bookmarks across cross-folder moves on FAT32/exFAT (where `st_ino` can change) via same-root `hash + kind` fallback when the old path no longer exists.
- Added `test_incremental_modify_move_interrupt_and_clusters` in `tests/test_windows_desktop.py`; `pytest tests/test_windows_desktop.py -v`: **4/4 passed** (1.71 s), covering:
  - Same-size rewrite detection on FAT32 (`P:`), preserving `uid`/`saved`.
  - Rename & cross-subfolder move preserving `uid`/`saved` and deleting old path row.
  - Duplicate content grouping (`1` result with `metadata.locations` listing both live paths) and `/api/v1/clusters` (`source: "SHA-256"`).
  - Stale duplicate deletion immediately excluded from search before next scan and reconciled on scan.
  - Drive/folder disconnect & reconnect retaining SQLite rows while hiding offline files from `available()`.
  - Cancelled/interrupted scan retaining unvisited rows; resumed scan skips unchanged (`unchanged=2`) and indexes only the new file (`documents=1`).
- Packaged `desktop/proof.py` restart test previously confirmed `unchanged: 4, documents: 0, photos: 0, ocr: 0` across sidecar restart.
