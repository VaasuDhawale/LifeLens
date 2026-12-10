# Phase 07 — Search Integration

## Behavior
- **Exact & Keyword Search:** Extracted PDF, DOCX, PPTX, XLSX, HTML, and OCR image chunks are indexed into `lexical_postings` via `SearchIndexRepository.indexFile`, supporting literal Marathi (`"गोव्याची सहल"`), English (`"monthly expenses"`), and technical (`"DAX"`) retrieval.
- **Semantic & Hybrid Search:** Newly extracted chunks enter `CONTENT_EXTRACTED` for `EmbeddingPipeline` (`multilingual-e5-small`) and fuse with lexical + Phase 06 visual results in `HybridSearchEngine`.
- **Visual Search:** Preserved independently for textless artwork/photos (`Phase06VisualSearchTest` passing).
- **Authorization:** Revoked sources (`src_rev`) are excluded from extraction, statistics, and all search modes.
