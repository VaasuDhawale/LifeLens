# Phase 07 — Extraction Storage, Caching & Incremental Processing

## Implementation
- [DocumentExtractionPipeline.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/extraction/DocumentExtractionPipeline.kt)
- [Daos.kt](file:///P:/New%20project%202/frontend/android/app/src/main/java/com/vaasudhawale/lifelens/database/Daos.kt)

## Persistence & Critical Cascade Fix
- Extracted text is chunked (`900` chars, `120` overlap) with `pageNumber` and `languageMetadata` into `document_chunks` and cached in `contents` at `processingVersion = 2`.
- Unchanged files reuse cached chunks without re-parsing PDFs or re-running OCR (`REUSE_3FILES_MS = 15 ms`, `0` OCR calls on second run).
- **Root-Cause Fix (Marathi Keyword Search Defect):** `FileDao.upsert` (`OnConflictStrategy.REPLACE`) previously triggered SQLite `DELETE` + `INSERT`, firing `ON DELETE CASCADE` on `lexical_postings` and `lexical_doc_stats` whenever `EmbeddingPipeline` / `VisualEmbeddingPipeline` / `DocumentExtractionPipeline` updated `files.indexing_status`. Replaced those status updates with targeted `UPDATE` queries (`updateIndexingStatus`, `updateIndexingAndExtractionStatus`, `updateExtractionMetadata`) so lexical postings persist across AI embedding runs.
