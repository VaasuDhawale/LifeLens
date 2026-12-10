# 02 — Full-Text Index & Consistency

- **Tables (`MIGRATION_2_3`):**
  - `lexical_postings`: composite PK `(term, file_id)`, FK `file_id -> files(file_id) ON DELETE CASCADE`, indexes on `term` and `file_id`.
  - `lexical_doc_stats`: PK `file_id`, FK `file_id -> files(file_id) ON DELETE CASCADE`, `filename_length`, `content_length`, `total_length`, `updated_at`.
- **Incremental Integration (`IndexingRepository.kt`):**
  - New/modified files (including `.txt`, `.md`, `.markdown`, `.csv`, `.json`, `.log`, `.tsv` up to `256 KB`) extract normalized Unicode chunks and update `lexical_postings` atomically.
  - Renamed files update `lexical_postings` via `indexFile`.
  - Deleted files cascade automatically via Room FK `ON DELETE CASCADE`.
  - On startup, `SearchIndexRepository.reconcileMissingFiles()` indexes any `files` missing from `lexical_doc_stats` without re-hashing storage.
- **Format Honesty:** PDFs, DOCX, PPTX, XLSX, and images are searchable by filename/extension/metadata only until Phase 07 adds full PDF/DOCX extraction and OCR.
