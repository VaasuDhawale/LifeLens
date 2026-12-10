# 03 — Folder Access

- **Authorization:** `LifeLensNativePlugin.pickFolder` launches `Intent.ACTION_OPEN_DOCUMENT_TREE` with read + persistable + prefix URI flags.
- **Recursive Scanning (`DocumentScanner.scanTreeUri`):**
  - Uses `DocumentsContract.buildChildDocumentsUriUsingTree` and `buildDocumentUriUsingTree` cursor queries for low-memory traversal.
  - Supports nested directories up to `DEFAULT_MAX_DEPTH = 16` and `DEFAULT_MAX_FILES = 5,000`, with a `visitedDirs` set preventing directory cycles.
  - Emits batched `scanProgress` events every `DEFAULT_BATCH_SIZE = 50` files.
  - Supports cancellation via `AtomicBoolean` (`cancelScan`).
  - Stays strictly within the authorized tree URI and counts inaccessible/revoked subdirectories without crashing.
