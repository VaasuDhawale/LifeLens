# 01 — Current Project Audit

**Workspace Verified:** `P:\New project 2`  
**Git Branch & HEAD:** `main` at `d22d397` (`chore: remove legacy UI and refresh LifeLens screenshots`)  
**Git Worktrees:** Single primary worktree at `P:/New project 2`  
**Untracked Local Files Preserved:** `docs/assets/linkedin_banner.png`, `test_data/CAR_T_Cell_Therapy_Review_Article.docx`

## 1. Existing Implementation & Prior Repair Verification
Prior repairs documented in `docs/Project-Repair/FINAL-PROJECT-REPAIR-REPORT.md` were verified against the live codebase:
- **Backend (`app/main.py`, `app/config.py`, `app/http_policy.py`, `app/local_files.py`, `app/uploads.py`):**
  - FastAPI application loads cleanly from `P:\New project 2\.venv\Scripts\python.exe`.
  - `LocalHTTPPolicy` enforces loopback-only peer/host checks, strict CORS allowlists, `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`, and upload size bounds.
  - `app/local_files.py` validates paths without resolving caller-controlled symlinks/reparse points (`check_no_links`).
  - `app/uploads.py` validates filenames, MIME/magic headers, DOCX zip expansion limits, and image pixel limits (32M px).
- **Retrieval & Storage (`services/search_service.py`, `services/vector_db.py`, `services/indexing.py`):**
  - `FAISSVectorDB` persists atomic `.snapshot.npz` archives with `FileLock` and model ID validation.
  - Existing `database/faiss/text/` (35 vectors, 384-dim, `sbert:sentence-transformers/all-MiniLM-L6-v2`, 15 files) and `database/faiss/images/` (7 vectors, 512-dim, `openclip:ViT-B-32:laion2b_s34b_b79k`, 3 files) remain intact and compatible.
- **Frontend (`frontend/src/pages/Home.tsx`, `useSearch.ts`, `useBackendStatus.ts`, `PreviewPanel.tsx`, `api.ts`):**
  - Vite 7.3.8 + React 19 + TypeScript 5.6 + Tailwind CSS 3.4 dashboard builds cleanly (`tsc --noEmit` and `vite build` pass).

## 2. Gaps Identified Prior to Mobile Integration
1. **HTTP Request Smuggling & Framing Hardening:** `LocalHTTPPolicy` did not explicitly reject `Transfer-Encoding` on `POST`/`PUT`/`PATCH` requests or set `X-Frame-Options: SAMEORIGIN`.
2. **Cross-Device Access Layer Missing:** `LocalHTTPPolicy` blocked all non-loopback requests with no authenticated, read-only, private-network pairing/token layer for laptop-to-phone communication.
3. **Mobile Search Provider Abstraction Missing:** `frontend/src/services/api.ts` coupled UI search calls directly to localhost URLs without shared provider contracts (`DesktopLocalSearchProvider`, `AndroidLocalSearchProvider`, `LaptopRemoteSearchProvider`).
4. **Tesseract OCR Engine:** Not installed in Windows `PATH` or `C:\Program Files\Tesseract-OCR\`, leaving scanned PDF/image OCR gracefully degraded (`OCRExtractionError` handled safely).
