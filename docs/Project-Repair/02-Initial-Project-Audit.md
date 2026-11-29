# Initial project audit

| Severity | Affected source | Finding and initial evidence |
| --- | --- | --- |
| Critical | services/multilingual.py, app/main.py | An invalid Unicode script property made importing the FastAPI app fail. pytest reported `regex._regex_core.error: unknown property value at position 190` from the runtime import path. |
| High | frontend/src/pages/Home.tsx, frontend/vite.config.js, backend/start.ps1 | The C: and P: folders were different repositories, the committed P: screen differed from its redesigned working copy, and the launcher could treat another LifeLens checkout on port 8000 as the intended backend. |
| High | routes/files.py, routes/indexing.py | The original backend lacked library/upload/removal routes. Preview accepted files based on broad local directory checks and indexing accepted unchecked local paths. |
| High | app/main.py, routes/search.py | Permissive CORS methods and headers and credentialed requests increased browser exposure. External-facing errors could carry internal details. |
| High | services/search_service.py, services/multilingual.py | Exact matched substrings and words out of phrase order. Keyword could match DAX in DAXON. At the default threshold, penalties for absent lexical overlap could exclude even strong semantic hits. |
| High | services/vector_db.py, services/indexing.py | Vector and metadata updates were separate and repeated loads were on the search path. Index records lacked a content hash and explicit embedding identity. |
| High | frontend/package-lock.json, requirements.txt | Public advisory scans flagged Vite, PostCSS and Python API/parser/ML dependencies. The P: virtualenv was created with system site packages and inherited software beyond this application's dependencies. |
| Medium | services/image_embedding.py, services/ocr.py | Model initialization could trigger downloads or load heavyweight imports on the ordinary app path. OCR had no installed Tesseract executable on the inspected host paths. |
| Medium | services/indexing.py, services/file_watcher_service.py | Indexing lacked coverage for changed content, different paths with identical bytes, removal and restart persistence. |
| Medium | frontend/src/hooks/useSearch.ts, frontend/src/hooks/useBackendStatus.ts, frontend/src/components/PreviewPanel.tsx | Stale requests could outlive query changes, status was combined with health, file controls became unavailable when the API advertised no route, and preview lacked reliable download/redirection behavior. |
| Medium | tests/, scratch/, pytest.ini | Unrestricted pytest discovery collected the local scratch scripts and the new ignored recovery copy. The intended suite also failed import. |
| Low | README.md, database/vector_store.py, services/indexing_service.py | Startup directions could lead to a wrong checkout or interpreter. The unused legacy storage and indexing interfaces were partial. The current application wires the concrete services instead. |

The audit included the active React and FastAPI entry points, Vite, TypeScript, Tailwind, routes, dependencies, embeddings, OCR, FAISS and metadata, watcher and CLI, tests, environment examples, Git history and startup documentation. The P: repository had no tracked SQLite database, Docker deployment or CI workflow. The Windows virtualenv uses Python 3.12.10. The system Python resolved to 3.14.5 and the frontend used Node 24.15.0 and npm 11.12.1.
