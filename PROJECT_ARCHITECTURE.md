# LifeLens AI Project Architecture

LifeLens AI is organized as a local-first search system with a FastAPI backend, a persistent FAISS vector store, reusable embedding and indexing services, and a React/Vite frontend.

## Frontend

The frontend lives in `frontend/` and is built with React, TypeScript, Vite, Tailwind CSS, and Framer Motion.

Important paths:

```text
frontend/
|-- src/
|   |-- components/
|   |   `-- PreviewPanel.tsx
|   |-- hooks/
|   |   |-- useBackendStatus.ts
|   |   |-- useDialogFocus.ts
|   |   `-- useSearch.ts
|   |-- pages/
|   |   |-- Home.tsx
|   |   `-- dashboard.css
|   |-- services/
|   |   `-- api.ts
|   |-- App.tsx
|   |-- main.tsx
|   `-- styles.css
|-- package.json
|-- tailwind.config.js
`-- vite.config.js
```

Frontend responsibilities:

- Render the dashboard through `main.tsx`, `App.tsx`, and `Home.tsx`.
- Manage query, threshold, search mode, loading state, and results through `useSearch`.
- Call the backend search endpoint through `frontend/src/services/api.ts`.
- Display result cards with match explanations, highlighted keywords, file previews, and scores.
- Show a right-side preview panel with document/image preview, metadata, file path, and open-file action.
- Browse, upload, and index files from the dashboard.

## Backend

The backend is a FastAPI application rooted at `app/main.py`.

Important paths:

```text
app/
|-- config.py
|-- dependencies.py
|-- http_policy.py
|-- local_files.py
|-- main.py
`-- uploads.py
models/
|-- clusters.py
|-- file.py
|-- health.py
|-- indexing.py
`-- search.py
routes/
|-- clusters.py
|-- files.py
|-- health.py
|-- indexing.py
`-- search.py
services/
|-- clustering.py
|-- file_watcher_service.py
|-- image_embedding.py
|-- indexing.py
|-- multilingual.py
|-- ocr.py
|-- search_service.py
|-- text_embedding.py
`-- vector_db.py
```

Backend responsibilities:

- Expose REST APIs for search, health, file preview, indexing status, and clusters.
- Load configuration through Pydantic Settings.
- Coordinate embedding generation, OCR, file extraction, indexing, and FAISS search.
- Run optional file watching for real-time indexing.
- Serve file previews for supported image, text, and PDF formats.

Primary API endpoints:

```text
GET    /api/v1/health
POST   /api/v1/search
GET    /api/v1/search/visual
POST   /api/v1/search/visual/image
GET    /api/v1/index/status
POST   /api/v1/index/path
GET    /api/v1/files
POST   /api/v1/files/upload
GET    /api/v1/files/preview
DELETE /api/v1/files
GET    /api/v1/clusters
```

## FAISS

FAISS is used as the local vector database. Generated indexes are stored under:

```text
database/faiss/
|-- text/
|   `-- vectors.snapshot.npz
`-- images/
    `-- vectors.snapshot.npz
```

The `FAISSVectorDB` in `services/vector_db.py` saves each index and its metadata together in an
atomic snapshot. It can still read older `vectors.faiss` and `vectors_metadata.json` pairs.
Generated indexes are ignored by Git.

Metadata stored with each vector includes:

- File path
- File name
- File type
- Extracted text where available
- OCR text where available
- Match/ranking metadata used by the search API

Text and image vectors are stored separately because they are produced by different embedding models and can have different vector dimensions.

## Search Pipeline

The search pipeline is designed to prioritize accurate results over broad semantic guesses.

1. User submits a query from the frontend.
2. Frontend sends `query`, `threshold`, `mode`, and `limit` to `POST /api/v1/search`.
3. Backend normalizes the query and routes it through the configured search mode.
4. Exact keyword evidence is checked against:
   - File name
   - Extracted file content
   - OCR text included in metadata
5. Semantic similarity is computed with Sentence-BERT for text search.
6. FAISS returns nearest vector candidates.
7. Ranking combines keyword evidence and semantic similarity depending on mode:
   - Exact mode matches literal phrases.
   - Keyword mode ranks lexical matches.
   - Hybrid mode combines available lexical, text, and image rankings.
   - Semantic mode uses embedding similarity.
8. Threshold filtering removes weak matches in Hybrid and Semantic modes.
9. Response metadata includes match explanations, matched keywords, scores, and file metadata.
10. Frontend renders result cards and preview panel details.

## Indexing Workflow

Indexing can be run manually through `index_files.py` or continuously through the Watchdog-based file watcher.

Manual indexing:

```bash
python index_files.py
python index_files.py "path/to/folder"
```

Indexing steps:

1. Scan the target folder recursively.
2. Detect file type from extension and metadata.
3. For image files:
   - Load image.
   - Generate CLIP embedding.
   - Extract OCR text when enabled.
   - Store image vector and metadata in FAISS.
4. For text-like files:
   - Extract full text from TXT, Markdown, PDF, or DOCX.
   - Generate Sentence-BERT embedding.
   - Store text vector and metadata in FAISS.
5. Persist the FAISS index and metadata under `database/faiss/`.
6. Search API loads the same persisted FAISS files so indexed results are available after restart.

Real-time indexing:

1. Watch configured directories from application settings.
2. Detect newly created or changed files.
3. Wait briefly for file writes to settle.
4. Run the same indexing pipeline for the affected file.
5. Persist updated FAISS indexes and metadata.

## Local-First Privacy Model

LifeLens AI is designed to run locally:

- Source files remain on the user's machine.
- FAISS indexes are written locally.
- Extracted metadata is stored locally.
- Backend and frontend communicate over localhost by default.

If the project is deployed beyond local development, review CORS, authentication, file serving, and metadata storage policies before exposing it publicly.
