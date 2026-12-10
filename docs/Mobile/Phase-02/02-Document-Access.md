# 02 — Document Access

- **Selection:** `LifeLensNativePlugin.pickDocuments` launches `Intent.ACTION_OPEN_DOCUMENT` with `CATEGORY_OPENABLE`, `EXTRA_ALLOW_MULTIPLE` (single or multi-select), and `FLAG_GRANT_READ_URI_PERMISSION | FLAG_GRANT_PERSISTABLE_URI_PERMISSION`.
- **Metadata Extraction (`DocumentScanner.inspectDocumentUri`):** Reads `OpenableColumns.DISPLAY_NAME`, `SIZE`, `MIME_TYPE`, `LAST_MODIFIED`, and `FLAG_VIRTUAL_DOCUMENT` (detecting cloud-only items).
- **Format Classification (`FileSupportClassifier.classify`):**
  - **Previewable:** Images (`jpg`, `jpeg`, `png`, `webp`, `gif`, `bmp`, `heic`, `heif`), plain text (`txt`, `md`, `markdown`, `csv`, `json`, `log`, `tsv`), and `pdf`.
  - **Extraction-Supported (for Phase 03/07):** `pdf`, `docx`, `txt`, `md`, `markdown`, `csv`, `json`, `log`, `tsv`.
  - **Metadata-only / Unsupported for extraction:** `pptx`, `xlsx`, and binary files are accessible as metadata without claiming semantic extraction.
- **Stream Reading (`SecureStreamReader`):** Reads bytes exclusively via `ContentResolver.openInputStream(uri)` using opaque `fileId`s, bounded 8 KB buffers, 50 MB max file limit, and `AtomicBoolean` cancellation.
