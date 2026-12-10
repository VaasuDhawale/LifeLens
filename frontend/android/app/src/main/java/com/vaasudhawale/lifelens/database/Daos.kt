package com.vaasudhawale.lifelens.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface SourceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(source: SourceEntity)

    @Query("SELECT * FROM sources ORDER BY created_at DESC")
    fun listAll(): List<SourceEntity>

    @Query("SELECT * FROM sources WHERE source_id = :sourceId LIMIT 1")
    fun getById(sourceId: String): SourceEntity?

    @Query("SELECT * FROM sources WHERE category = :category AND uri_string = :uriString LIMIT 1")
    fun findByCategoryAndUri(category: String, uriString: String): SourceEntity?

    @Query("SELECT COUNT(*) FROM sources WHERE uri_string = :uriString AND source_id != :excludingSourceId")
    fun countOtherSourcesForUri(uriString: String, excludingSourceId: String): Int

    @Query("DELETE FROM sources WHERE source_id = :sourceId")
    fun deleteById(sourceId: String): Int
}

@Dao
interface ContentDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIfAbsent(content: ContentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(content: ContentEntity)

    @Query("SELECT * FROM contents WHERE sha256 = :sha256 LIMIT 1")
    fun findByHash(sha256: String): ContentEntity?

    @Query("SELECT * FROM contents WHERE content_id = :contentId LIMIT 1")
    fun getById(contentId: String): ContentEntity?

    @Query("DELETE FROM contents WHERE content_id NOT IN (SELECT DISTINCT content_id FROM files WHERE content_id IS NOT NULL)")
    fun deleteOrphanedContents(): Int

    @Query("SELECT COUNT(*) FROM contents")
    fun countAll(): Int
}

@Dao
interface FileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(file: FileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(files: List<FileEntity>)

    @Query("SELECT * FROM files WHERE file_id = :fileId LIMIT 1")
    fun getById(fileId: String): FileEntity?

    @Query("SELECT * FROM files WHERE source_id = :sourceId ORDER BY display_name ASC LIMIT :limit OFFSET :offset")
    fun listBySource(sourceId: String, limit: Int, offset: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE source_id = :sourceId")
    fun listAllForSource(sourceId: String): List<FileEntity>

    @Query("SELECT * FROM files ORDER BY last_observed_at DESC LIMIT :limit OFFSET :offset")
    fun listAll(limit: Int, offset: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE source_id = :sourceId AND indexing_status = :status")
    fun listBySourceAndStatus(sourceId: String, status: String): List<FileEntity>

    @Query("SELECT * FROM files WHERE indexing_status = 'FAILED'")
    fun listFailed(): List<FileEntity>

    @Query("UPDATE files SET indexing_status = :status, access_status = :accessStatus WHERE source_id = :sourceId")
    fun markSourceFilesStatus(sourceId: String, status: String, accessStatus: String)

    @Query("UPDATE files SET indexing_status = :indexingStatus WHERE file_id = :fileId")
    fun updateIndexingStatus(fileId: String, indexingStatus: String)

    @Query("UPDATE files SET indexing_status = :indexingStatus, extraction_status = :extractionStatus WHERE file_id = :fileId")
    fun updateIndexingAndExtractionStatus(fileId: String, indexingStatus: String, extractionStatus: String)

    @Query("UPDATE files SET content_id = :contentId, indexing_status = :indexingStatus, extraction_status = :extractionStatus, processing_version = :processingVersion WHERE file_id = :fileId")
    fun updateExtractionMetadata(
        fileId: String,
        contentId: String?,
        indexingStatus: String,
        extractionStatus: String,
        processingVersion: Int,
    )

    @Query(
        "UPDATE files SET uri_string = :uriString, display_name = :displayName, extension = :extension, " +
            "mime_type = :mimeType, category = :category, size_bytes = :sizeBytes, " +
            "modified_at = :modifiedAt, last_observed_at = :lastObservedAt, content_hash = :contentHash, " +
            "content_id = :contentId, access_status = :accessStatus, indexing_status = :indexingStatus, " +
            "processing_version = :processingVersion, extraction_status = :extractionStatus, error_status = :errorStatus " +
            "WHERE file_id = :fileId",
    )
    fun updateFileMetadataAndContent(
        fileId: String,
        uriString: String,
        displayName: String,
        extension: String,
        mimeType: String,
        category: String,
        sizeBytes: Long,
        modifiedAt: Long,
        lastObservedAt: Long,
        contentHash: String?,
        contentId: String?,
        accessStatus: String,
        indexingStatus: String,
        processingVersion: Int,
        extractionStatus: String,
        errorStatus: String?,
    )

    @Query("DELETE FROM files WHERE file_id IN (:fileIds)")
    fun deleteByIds(fileIds: List<String>)

    @Query("SELECT COUNT(*) FROM files")
    fun countAll(): Int

    @Query("SELECT COUNT(*) FROM files WHERE source_id = :sourceId")
    fun countBySource(sourceId: String): Int

    @Query("SELECT COUNT(*) FROM files WHERE category IN ('document', 'folder') AND mime_type NOT LIKE 'image/%'")
    fun countDocuments(): Int

    @Query("SELECT COUNT(*) FROM files WHERE mime_type LIKE 'image/%' OR category IN ('photo_selection', 'photo_library')")
    fun countImages(): Int

    @Query("SELECT COUNT(*) FROM files WHERE indexing_status = :status")
    fun countByIndexingStatus(status: String): Int

    @Query("SELECT COUNT(*) FROM (SELECT content_hash FROM files WHERE content_hash IS NOT NULL GROUP BY content_hash HAVING COUNT(*) > 1)")
    fun countDuplicateHashGroups(): Int
}

@Dao
interface ChunkDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(chunks: List<DocumentChunkEntity>)

    @Query("SELECT * FROM document_chunks WHERE content_id = :contentId ORDER BY chunk_sequence ASC")
    fun listByContentId(contentId: String): List<DocumentChunkEntity>

    @Query("DELETE FROM document_chunks WHERE content_id = :contentId")
    fun deleteByContentId(contentId: String)
}

@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(embedding: EmbeddingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertAll(embeddings: List<EmbeddingEntity>)

    @Query("SELECT * FROM embeddings WHERE content_id = :contentId AND model_id = :modelId AND model_revision = :modelRevision")
    fun listForContentAndModel(contentId: String, modelId: String, modelRevision: String): List<EmbeddingEntity>

    @Query("SELECT * FROM embeddings WHERE model_id = :modelId AND model_revision = :modelRevision AND modality = :modality")
    fun listByModelAndModality(modelId: String, modelRevision: String, modality: String): List<EmbeddingEntity>

    @Query("DELETE FROM embeddings WHERE content_id = :contentId")
    fun deleteByContentId(contentId: String)

    @Query("DELETE FROM embeddings WHERE model_id = :modelId AND model_revision = :modelRevision")
    fun deleteByModel(modelId: String, modelRevision: String)
}

@Dao
interface ModelRegistryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(model: ModelRegistryEntity)

    @Query("SELECT * FROM model_registry WHERE model_id = :modelId LIMIT 1")
    fun getById(modelId: String): ModelRegistryEntity?

    @Query("SELECT * FROM model_registry")
    fun listAll(): List<ModelRegistryEntity>
}

@Dao
interface IndexingJobDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(job: IndexingJobEntity)

    @Update
    fun update(job: IndexingJobEntity)

    @Query("SELECT * FROM indexing_jobs WHERE job_id = :jobId LIMIT 1")
    fun getById(jobId: String): IndexingJobEntity?

    @Query("SELECT * FROM indexing_jobs ORDER BY created_at DESC LIMIT :limit")
    fun listRecent(limit: Int = 20): List<IndexingJobEntity>

    @Query("SELECT * FROM indexing_jobs WHERE job_state IN ('QUEUED', 'RUNNING')")
    fun listActiveOrInterrupted(): List<IndexingJobEntity>
}

@Dao
interface IndexingErrorDao {
    @Insert
    fun insert(error: IndexingErrorEntity): Long

    @Query("SELECT * FROM indexing_errors ORDER BY created_at DESC LIMIT :limit")
    fun listRecent(limit: Int = 50): List<IndexingErrorEntity>

    @Query("DELETE FROM indexing_errors WHERE source_id = :sourceId")
    fun deleteBySource(sourceId: String)

    @Query("DELETE FROM indexing_errors")
    fun clearAll()
}

data class TermDocFreq(
    val term: String,
    val df: Int,
)

@Dao
interface LexicalDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertPostings(postings: List<LexicalPostingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertDocStat(stat: LexicalDocStatEntity)

    @Query("DELETE FROM lexical_postings WHERE file_id = :fileId")
    fun deletePostingsForFile(fileId: String)

    @Query("DELETE FROM lexical_doc_stats WHERE file_id = :fileId")
    fun deleteDocStatForFile(fileId: String)

    @Query("SELECT * FROM lexical_postings WHERE term IN (:terms)")
    fun getPostingsForTerms(terms: List<String>): List<LexicalPostingEntity>

    @Query("SELECT term, COUNT(*) AS df FROM lexical_postings WHERE term IN (:terms) GROUP BY term")
    fun getDocFrequencies(terms: List<String>): List<TermDocFreq>

    @Query("SELECT * FROM lexical_doc_stats")
    fun listAllDocStats(): List<LexicalDocStatEntity>

    @Query("SELECT COUNT(*) FROM lexical_doc_stats")
    fun countIndexedDocs(): Int

    @Query("SELECT COUNT(*) FROM lexical_postings")
    fun countPostings(): Int

    @Query("SELECT AVG(total_length) FROM lexical_doc_stats")
    fun averageDocLength(): Double?
}

@Dao
interface OfflineCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(entry: OfflineCachedFileEntity)

    @Query("SELECT * FROM offline_cached_files ORDER BY downloaded_at DESC")
    fun listAll(): List<OfflineCachedFileEntity>

    @Query("SELECT * FROM offline_cached_files WHERE laptop_id = :laptopId ORDER BY downloaded_at DESC")
    fun listByLaptopId(laptopId: String): List<OfflineCachedFileEntity>

    @Query("SELECT * FROM offline_cached_files WHERE cache_id = :cacheId LIMIT 1")
    fun getById(cacheId: String): OfflineCachedFileEntity?

    @Query("SELECT * FROM offline_cached_files WHERE local_file_id = :localFileId LIMIT 1")
    fun getByLocalFileId(localFileId: String): OfflineCachedFileEntity?

    @Query("SELECT * FROM offline_cached_files WHERE laptop_device_id = :deviceId AND remote_file_id = :remoteFileId LIMIT 1")
    fun getByRemoteKey(deviceId: String, remoteFileId: String): OfflineCachedFileEntity?

    @Query("DELETE FROM offline_cached_files WHERE cache_id = :cacheId")
    fun deleteById(cacheId: String)

    @Query("SELECT COALESCE(SUM(file_size), 0) FROM offline_cached_files WHERE cache_state != 'DOWNLOADING'")
    fun totalCachedBytes(): Long

    @Query("SELECT COUNT(*) FROM offline_cached_files WHERE laptop_id = :laptopId")
    fun countForLaptop(laptopId: String): Int

    @Query("UPDATE offline_cached_files SET cache_state = :state, authorization_state = :authState, error_message = :error WHERE laptop_id = :laptopId")
    fun updateAuthorizationForLaptop(laptopId: String, state: String, authState: String, error: String?)
}
