package com.vaasudhawale.lifelens.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sources",
    indices = [
        Index(value = ["category", "uri_string"], unique = true),
        Index(value = ["permission_status"]),
    ],
)
data class SourceEntity(
    @PrimaryKey
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    val category: String,
    @ColumnInfo(name = "uri_string")
    val uriString: String,
    @ColumnInfo(name = "granted_flags")
    val grantedFlags: Int,
    @ColumnInfo(name = "permission_status")
    val permissionStatus: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "last_successful_scan_at")
    val lastSuccessfulScanAt: Long?,
    @ColumnInfo(name = "last_attempted_scan_at")
    val lastAttemptedScanAt: Long?,
    @ColumnInfo(name = "scan_status")
    val scanStatus: String,
    val available: Boolean,
    @ColumnInfo(name = "file_count")
    val fileCount: Int,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    @ColumnInfo(name = "last_reconciled_at", defaultValue = "0")
    val lastReconciledAt: Long = 0L,
)

@Entity(
    tableName = "contents",
    indices = [Index(value = ["sha256"], unique = true)],
)
data class ContentEntity(
    @PrimaryKey
    @ColumnInfo(name = "content_id")
    val contentId: String,
    val sha256: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "processing_state")
    val processingState: String,
    @ColumnInfo(name = "extraction_version")
    val extractionVersion: Int,
    @ColumnInfo(name = "metadata_json")
    val metadataJson: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "files",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["source_id"],
            childColumns = ["source_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ContentEntity::class,
            parentColumns = ["content_id"],
            childColumns = ["content_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["source_id"]),
        Index(value = ["content_id"]),
        Index(value = ["content_hash"]),
        Index(value = ["indexing_status"]),
        Index(value = ["source_id", "uri_string"], unique = true),
    ],
)
data class FileEntity(
    @PrimaryKey
    @ColumnInfo(name = "file_id")
    val fileId: String,
    @ColumnInfo(name = "source_id")
    val sourceId: String,
    @ColumnInfo(name = "native_document_id")
    val nativeDocumentId: String?,
    @ColumnInfo(name = "uri_string")
    val uriString: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    val extension: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    val category: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "modified_at")
    val modifiedAt: Long,
    @ColumnInfo(name = "first_discovered_at")
    val firstDiscoveredAt: Long,
    @ColumnInfo(name = "last_observed_at")
    val lastObservedAt: Long,
    @ColumnInfo(name = "content_hash")
    val contentHash: String?,
    @ColumnInfo(name = "content_id")
    val contentId: String?,
    @ColumnInfo(name = "access_status")
    val accessStatus: String,
    @ColumnInfo(name = "indexing_status")
    val indexingStatus: String,
    @ColumnInfo(name = "processing_version")
    val processingVersion: Int,
    @ColumnInfo(name = "extraction_status")
    val extractionStatus: String,
    @ColumnInfo(name = "error_status")
    val errorStatus: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val orientation: Int? = null,
    @ColumnInfo(name = "album_name")
    val albumName: String? = null,
    @ColumnInfo(name = "is_cloud_only")
    val isCloudOnly: Boolean = false,
)

@Entity(
    tableName = "document_chunks",
    foreignKeys = [
        ForeignKey(
            entity = ContentEntity::class,
            parentColumns = ["content_id"],
            childColumns = ["content_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["content_id", "chunk_sequence"], unique = true)],
)
data class DocumentChunkEntity(
    @PrimaryKey
    @ColumnInfo(name = "chunk_id")
    val chunkId: String,
    @ColumnInfo(name = "content_id")
    val contentId: String,
    @ColumnInfo(name = "chunk_sequence")
    val chunkSequence: Int,
    @ColumnInfo(name = "page_number")
    val pageNumber: Int?,
    @ColumnInfo(name = "unicode_text")
    val unicodeText: String,
    @ColumnInfo(name = "start_offset")
    val startOffset: Int,
    @ColumnInfo(name = "end_offset")
    val endOffset: Int,
    @ColumnInfo(name = "language_metadata")
    val languageMetadata: String?,
    @ColumnInfo(name = "chunking_version")
    val chunkingVersion: Int,
    @ColumnInfo(name = "extracted_at")
    val extractedAt: Long,
)

@Entity(
    tableName = "embeddings",
    foreignKeys = [
        ForeignKey(
            entity = ContentEntity::class,
            parentColumns = ["content_id"],
            childColumns = ["content_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["content_id"]),
        Index(value = ["model_id", "model_revision", "modality"]),
    ],
)
data class EmbeddingEntity(
    @PrimaryKey
    @ColumnInfo(name = "embedding_id")
    val embeddingId: String,
    @ColumnInfo(name = "content_id")
    val contentId: String,
    @ColumnInfo(name = "chunk_id")
    val chunkId: String?,
    val modality: String,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "model_revision")
    val modelRevision: String,
    val dimension: Int,
    @ColumnInfo(name = "storage_format")
    val storageFormat: String,
    val normalization: String,
    @ColumnInfo(name = "vector_blob")
    val vectorBlob: ByteArray,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "processing_status")
    val processingStatus: String,
)

@Entity(tableName = "model_registry")
data class ModelRegistryEntity(
    @PrimaryKey
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "model_name")
    val modelName: String,
    @ColumnInfo(name = "model_revision")
    val modelRevision: String,
    val modality: String,
    val dimension: Int,
    @ColumnInfo(name = "quantization_format")
    val quantizationFormat: String,
    @ColumnInfo(name = "asset_checksum")
    val assetChecksum: String?,
    @ColumnInfo(name = "compatibility_status")
    val compatibilityStatus: String,
    @ColumnInfo(name = "installation_status")
    val installationStatus: String,
)

@Entity(
    tableName = "indexing_jobs",
    foreignKeys = [
        ForeignKey(
            entity = SourceEntity::class,
            parentColumns = ["source_id"],
            childColumns = ["source_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["source_id"]), Index(value = ["job_state"])],
)
data class IndexingJobEntity(
    @PrimaryKey
    @ColumnInfo(name = "job_id")
    val jobId: String,
    @ColumnInfo(name = "source_id")
    val sourceId: String?,
    @ColumnInfo(name = "job_type")
    val jobType: String,
    @ColumnInfo(name = "job_state")
    val jobState: String,
    val progress: Int,
    @ColumnInfo(name = "files_discovered")
    val filesDiscovered: Int,
    @ColumnInfo(name = "files_processed")
    val filesProcessed: Int,
    @ColumnInfo(name = "files_skipped")
    val filesSkipped: Int,
    @ColumnInfo(name = "files_failed")
    val filesFailed: Int,
    @ColumnInfo(name = "retry_count")
    val retryCount: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "started_at")
    val startedAt: Long?,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long?,
    val cancelled: Boolean,
)

@Entity(
    tableName = "indexing_errors",
    indices = [Index(value = ["job_id"]), Index(value = ["source_id"]), Index(value = ["file_id"])],
)
data class IndexingErrorEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "error_id")
    val errorId: Long = 0,
    @ColumnInfo(name = "job_id")
    val jobId: String?,
    @ColumnInfo(name = "source_id")
    val sourceId: String?,
    @ColumnInfo(name = "file_id")
    val fileId: String?,
    @ColumnInfo(name = "error_code")
    val errorCode: String,
    @ColumnInfo(name = "safe_message")
    val safeMessage: String,
    val retryable: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

@Entity(
    tableName = "lexical_postings",
    primaryKeys = ["term", "file_id"],
    foreignKeys = [
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["term"]),
        Index(value = ["file_id"]),
    ],
)
data class LexicalPostingEntity(
    val term: String,
    @ColumnInfo(name = "file_id")
    val fileId: String,
    @ColumnInfo(name = "filename_tf")
    val filenameTf: Int,
    @ColumnInfo(name = "content_tf")
    val contentTf: Int,
    @ColumnInfo(name = "total_tf")
    val totalTf: Int,
)

@Entity(
    tableName = "lexical_doc_stats",
    foreignKeys = [
        ForeignKey(
            entity = FileEntity::class,
            parentColumns = ["file_id"],
            childColumns = ["file_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class LexicalDocStatEntity(
    @PrimaryKey
    @ColumnInfo(name = "file_id")
    val fileId: String,
    @ColumnInfo(name = "filename_length")
    val filenameLength: Int,
    @ColumnInfo(name = "content_length")
    val contentLength: Int,
    @ColumnInfo(name = "total_length")
    val totalLength: Int,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

@Entity(
    tableName = "offline_cached_files",
    indices = [
        Index(value = ["laptop_id"]),
        Index(value = ["laptop_device_id", "remote_file_id"], unique = true),
        Index(value = ["local_file_id"]),
        Index(value = ["content_hash"]),
    ],
)
data class OfflineCachedFileEntity(
    @PrimaryKey
    @ColumnInfo(name = "cache_id")
    val cacheId: String,
    @ColumnInfo(name = "laptop_id")
    val laptopId: String,
    @ColumnInfo(name = "laptop_device_id")
    val laptopDeviceId: String,
    @ColumnInfo(name = "laptop_name")
    val laptopName: String,
    @ColumnInfo(name = "remote_file_id")
    val remoteFileId: String,
    @ColumnInfo(name = "remote_source_id")
    val remoteSourceId: String?,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "file_type")
    val fileType: String,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "content_hash")
    val contentHash: String,
    @ColumnInfo(name = "file_size")
    val fileSize: Long,
    @ColumnInfo(name = "remote_modified_at")
    val remoteModifiedAt: Long,
    @ColumnInfo(name = "downloaded_at")
    val downloadedAt: Long,
    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long,
    @ColumnInfo(name = "local_source_id")
    val localSourceId: String,
    @ColumnInfo(name = "local_file_id")
    val localFileId: String,
    @ColumnInfo(name = "local_content_id")
    val localContentId: String?,
    @ColumnInfo(name = "storage_path")
    val storagePath: String,
    @ColumnInfo(name = "cache_state")
    val cacheState: String,
    @ColumnInfo(name = "authorization_state")
    val authorizationState: String,
    @ColumnInfo(name = "error_message")
    val errorMessage: String?,
)
