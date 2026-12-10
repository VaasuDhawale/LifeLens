# 08 — Testing Results

All checks below were executed after the final source-code edits in `P:\New project 2`.

| Suite / Command | Scope | Result |
| --- | --- | --- |
| `.venv\Scripts\python.exe -m pytest -v` | Full backend suite (`test_backend.py`, `test_multilingual.py`, `test_search_index_recovery.py`, `test_cross_device_security.py`) | **43 passed, 0 failed** in 21.54s |
| `node --test tests/dashboard.test.mjs` (in `frontend/`) | Dashboard rendering, Unicode query encoding, preview/download URLs, HTML misroute error handling | **4 passed, 0 failed** in 2.40s |
| `npx.cmd tsc --noEmit` (in `frontend/`) | Full TypeScript typecheck including `src/services/searchProviders.ts` | **Passed (0 errors)** |
| `npm.cmd run build` (in `frontend/`) | Production Vite bundle (`dist/`) | **Built in 6.72s** (1,985 modules) |
| Live FastAPI server probe (`127.0.0.1:8019`) | `/api/v1/health`, `/api/v1/index/status`, `/api/v1/remote/status`, `/api/v1/search?q=DMV&mode=exact` | **Passed** (`indexed_files: 19`, `enabled: false`, `exact_count: 3`) |

## Notable Gaps / Host Environment Limits
- **Tesseract OCR Engine:** `tesseract.exe` is not installed on this Windows host, so scanned PDF / image OCR cannot run live recognition until Tesseract + language packs (`eng`, `mar`, `hin`) are installed.
- **Live Retrieval Script (`tests/live_retrieval.py`):** Timed out / cancelled during full CPU model load; core real-model retrieval paths remain covered by `test_backend.py` and `test_multilingual.py` (all passing).
