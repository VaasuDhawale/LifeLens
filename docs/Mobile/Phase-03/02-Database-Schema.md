# 02 — Database Schema

Defined in `frontend/android/app/src/main/java/com/vaasudhawale/lifelens/database/Entities.kt` and `Daos.kt`:

1. **`sources` (`SourceEntity`):** `source_id` (PK), `display_name`, `category`, `uri_string` (unique index `(category, uri_string)`), `granted_flags`, `permission_status`, `created_at`, `last_successful_scan_at`, `last_attempted_scan_at`, `scan_status`, `available`, `file_count`, `last_error`, `last_reconciled_at` (added in v2).
2. **`contents` (`ContentEntity`):** `content_id` (PK), `sha256` (unique index), `size_bytes`, `processing_state`, `extraction_version`, `metadata_json`, `created_at`, `updated_at`.
3. **`files` (`FileEntity`):** `file_id` (PK), `source_id` (FK CASCADE), `native_document_id`, `uri_string`, `display_name`, `extension`, `mime_type`, `category`, `size_bytes`, `modified_at`, `first_discovered_at`, `last_observed_at`, `content_hash`, `content_id` (FK SET_NULL), `access_status`, `indexing_status` (indexed), `processing_version`, `extraction_status`, `error_status`, `width`, `height`, `orientation`, `album_name`, `is_cloud_only`.
4. **`document_chunks` (`DocumentChunkEntity`):** `chunk_id` (PK), `content_id` (FK CASCADE), `chunk_sequence` (unique `(content_id, chunk_sequence)`), `page_number`, `unicode_text`, `start_offset`, `end_offset`, `language_metadata`, `chunking_version`, `extracted_at`.
5. **`embeddings` (`EmbeddingEntity`):** `embedding_id` (PK), `content_id` (FK CASCADE), `chunk_id`, `modality`, `model_id`, `model_revision`, `dimension`, `storage_format`, `normalization`, `vector_blob` (IEEE-754 little-endian float32), `created_at`, `processing_status`.
6. **`model_registry` (`ModelRegistryEntity`):** `model_id` (PK), `model_name`, `model_revision`, `modality`, `dimension`, `quantization_format`, `asset_checksum`, `compatibility_status`, `installation_status`.
7. **`indexing_jobs` (`IndexingJobEntity`):** `job_id` (PK), `source_id` (FK CASCADE), `job_type`, `job_state`, `progress`, `files_discovered`, `files_processed`, `files_skipped`, `files_failed`, `retry_count`, `created_at`, `started_at`, `completed_at`, `cancelled`.
8. **`indexing_errors` (`IndexingErrorEntity`):** `error_id` (PK autoGenerate), `job_id`, `source_id`, `file_id`, `error_code`, `safe_message`, `retryable`, `created_at`.
