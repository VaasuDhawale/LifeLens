package com.vaasudhawale.lifelens

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DatabaseMigrations
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.IndexingJobEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.indexing.ContentHasher
import com.vaasudhawale.lifelens.indexing.HashResult
import com.vaasudhawale.lifelens.indexing.IndexingRepository
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.storage.AppPrivateStorage
import com.vaasudhawale.lifelens.storage.PermissionStatus
import com.vaasudhawale.lifelens.storage.SourceCategory
import com.vaasudhawale.lifelens.storage.SourceRegistry
import com.vaasudhawale.lifelens.vectorsearch.ModelProfile
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import com.vaasudhawale.lifelens.vectorsearch.VectorRecord
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase03DatabaseAndIndexingTest {

    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roomDatabase_foreignKeysDeduplicationAndPaginationWork() {
        val now = 1_700_000_000_000L
        db.sourceDao().upsert(
            SourceEntity(
                sourceId = "src_test1",
                displayName = "Docs",
                category = "folder",
                uriString = "content://docs",
                grantedFlags = 1,
                permissionStatus = "granted",
                createdAt = now,
                lastSuccessfulScanAt = now,
                lastAttemptedScanAt = now,
                scanStatus = "completed",
                available = true,
                fileCount = 2,
            ),
        )
        val sha = ContentHasher.hashBytes("identical-content".toByteArray())
        val content = ContentEntity(
            contentId = "cnt_shared",
            sha256 = sha,
            sizeBytes = 17,
            processingState = IndexingState.METADATA_INDEXED,
            extractionVersion = 1,
            metadataJson = "{}",
            createdAt = now,
            updatedAt = now,
        )
        assertTrue(db.contentDao().insertIfAbsent(content) > 0)
        assertEquals(-1L, db.contentDao().insertIfAbsent(content))

        val files = listOf("a.pdf", "b.pdf").mapIndexed { idx, name ->
            FileEntity(
                fileId = "fil_$idx",
                sourceId = "src_test1",
                nativeDocumentId = null,
                uriString = "content://docs/$name",
                displayName = name,
                extension = "pdf",
                mimeType = "application/pdf",
                category = "folder",
                sizeBytes = 17,
                modifiedAt = now,
                firstDiscoveredAt = now,
                lastObservedAt = now,
                contentHash = sha,
                contentId = "cnt_shared",
                accessStatus = "accessible",
                indexingStatus = IndexingState.METADATA_INDEXED,
                processingVersion = 1,
                extractionStatus = "METADATA_ONLY",
            )
        }
        db.fileDao().upsertAll(files)
        assertEquals(1, db.fileDao().countDuplicateHashGroups())

        val page1 = db.fileDao().listBySource("src_test1", limit = 1, offset = 0)
        val page2 = db.fileDao().listBySource("src_test1", limit = 1, offset = 1)
        assertEquals("a.pdf", page1.single().displayName)
        assertEquals("b.pdf", page2.single().displayName)

        // Deleting source cascades to files
        db.sourceDao().deleteById("src_test1")
        assertEquals(0, db.fileDao().countAll())
    }

    @Test
    fun databaseMigration_1to2_preservesDataAndAddsColumns() {
        val dbName = "migration_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE sources (source_id TEXT NOT NULL PRIMARY KEY, display_name TEXT NOT NULL, category TEXT NOT NULL, uri_string TEXT NOT NULL, granted_flags INTEGER NOT NULL, permission_status TEXT NOT NULL, created_at INTEGER NOT NULL, last_successful_scan_at INTEGER, last_attempted_scan_at INTEGER, scan_status TEXT NOT NULL, available INTEGER NOT NULL, file_count INTEGER NOT NULL, last_error TEXT)",
                        )
                        db.execSQL(
                            "CREATE TABLE files (file_id TEXT NOT NULL PRIMARY KEY, source_id TEXT NOT NULL, native_document_id TEXT, uri_string TEXT NOT NULL, display_name TEXT NOT NULL, extension TEXT NOT NULL, mime_type TEXT NOT NULL, category TEXT NOT NULL, size_bytes INTEGER NOT NULL, modified_at INTEGER NOT NULL, first_discovered_at INTEGER NOT NULL, last_observed_at INTEGER NOT NULL, content_hash TEXT, content_id TEXT, access_status TEXT NOT NULL, indexing_status TEXT NOT NULL, processing_version INTEGER NOT NULL, extraction_status TEXT NOT NULL, error_status TEXT, width INTEGER, height INTEGER, orientation INTEGER, album_name TEXT, is_cloud_only INTEGER NOT NULL DEFAULT 0)",
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        val v1Db = helper.writableDatabase
        v1Db.execSQL("INSERT INTO sources VALUES ('src_1','Docs','folder','content://d',1,'granted',1,1,1,'idle',1,0,NULL)")
        DatabaseMigrations.MIGRATION_1_2.migrate(v1Db)
        v1Db.query("SELECT last_reconciled_at FROM sources WHERE source_id = 'src_1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0L, c.getLong(0))
        }
        v1Db.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun contentHasher_supportsStreamingCancellationAndSizeGuards() {
        val payload = "LifeLens AI offline SHA-256 test".toByteArray()
        val ok = ContentHasher.hashStream(ByteArrayInputStream(payload), expectedSizeBytes = payload.size.toLong())
        assertTrue(ok is HashResult.Success)
        assertEquals(ContentHasher.hashBytes(payload), (ok as HashResult.Success).sha256)

        val cancelled = AtomicBoolean(true)
        val cancelRes = ContentHasher.hashStream(ByteArrayInputStream(payload), cancellation = cancelled)
        assertTrue(cancelRes is HashResult.Failure && cancelRes.code == "CANCELLED")

        val tooBig = ContentHasher.hashStream(ByteArrayInputStream(payload), maxFileBytes = 5L)
        assertTrue(tooBig is HashResult.Failure && tooBig.code == "FILE_TOO_LARGE")

        val changed = ContentHasher.hashStream(ByteArrayInputStream(payload), expectedSizeBytes = 999L)
        assertTrue(changed is HashResult.Failure && changed.code == "FILE_CHANGED")
    }

    @Test
    fun vectorStore_validatesModelCompatibilityAndPerformsExactCosineSearch() {
        val profile = ModelProfile(
            modelId = "synthetic-minilm",
            modelName = "MiniLM-Test",
            modelRevision = "rev1",
            modality = "text",
            dimension = 4,
        )
        val store = SqliteEmbeddingStore(db)
        val now = System.currentTimeMillis()
        db.contentDao().upsert(
            ContentEntity("cnt_1", "h1", 10, IndexingState.METADATA_INDEXED, 1, "{}", now, now),
        )
        db.contentDao().upsert(
            ContentEntity("cnt_2", "h2", 10, IndexingState.METADATA_INDEXED, 1, "{}", now, now),
        )

        store.upsertBatch(
            listOf(
                VectorRecord("emb_1", "cnt_1", null, floatArrayOf(1f, 0f, 0f, 0f), profile),
                VectorRecord("emb_2", "cnt_2", null, floatArrayOf(0f, 1f, 0f, 0f), profile),
            ),
        )
        val matches = store.search(floatArrayOf(0.9f, 0.1f, 0f, 0f), profile, topK = 2)
        assertEquals(2, matches.size)
        assertEquals("cnt_1", matches.first().contentId)

        var rejected = false
        try {
            store.upsertVector(
                VectorRecord(
                    "emb_bad",
                    "cnt_1",
                    null,
                    floatArrayOf(1f, 0f),
                    profile.copy(dimension = 2),
                ),
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun indexingRepository_recoversInterruptedJobsAndMigratesLegacyRegistry() {
        val legacyFile = AppPrivateStorage.sourceRegistryFile(context)
        legacyFile.delete()
        val legacy = SourceRegistry(legacyFile)
        val (src, _) = legacy.addOrUpdateSource(
            "LegacyFolder",
            SourceCategory.FOLDER,
            "content://legacy/folder",
            1,
            PermissionStatus.GRANTED,
        )

        val repo = IndexingRepository(context, db)
        repo.ensureInitialized()
        assertNotNull(repo.getSource(src.sourceId))

        db.indexingJobDao().upsert(
            IndexingJobEntity(
                jobId = "job_crashed",
                sourceId = src.sourceId,
                jobType = "INCREMENTAL",
                jobState = "RUNNING",
                progress = 40,
                filesDiscovered = 10,
                filesProcessed = 4,
                filesSkipped = 0,
                filesFailed = 0,
                retryCount = 0,
                createdAt = 1L,
                startedAt = 1L,
                completedAt = null,
                cancelled = false,
            ),
        )
        assertEquals(1, repo.recoverInterruptedJobs())
        val recovered = db.indexingJobDao().getById("job_crashed")
        assertEquals("CANCELLED", recovered?.jobState)
        legacyFile.delete()
    }

    @Test
    fun syntheticBenchmark_1000FilesBatchInsertAndHashing() {
        val now = System.currentTimeMillis()
        db.sourceDao().upsert(
            SourceEntity(
                "src_bench", "Bench", "folder", "content://bench", 1, "granted",
                now, now, now, "completed", true, 1000,
            ),
        )
        val batch = (0 until 1000).map { i ->
            FileEntity(
                fileId = "fil_bench_$i",
                sourceId = "src_bench",
                nativeDocumentId = null,
                uriString = "content://bench/$i",
                displayName = "file_$i.txt",
                extension = "txt",
                mimeType = "text/plain",
                category = "folder",
                sizeBytes = 1024L,
                modifiedAt = now,
                firstDiscoveredAt = now,
                lastObservedAt = now,
                contentHash = "hash_${i % 200}",
                contentId = null,
                accessStatus = "accessible",
                indexingStatus = IndexingState.METADATA_INDEXED,
                processingVersion = 1,
                extractionStatus = "METADATA_ONLY",
            )
        }
        val insertMs = measureTimeMillis { db.fileDao().upsertAll(batch) }
        val queryMs = measureTimeMillis { db.fileDao().listBySource("src_bench", 100, 0) }
        val sampleBytes = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val hashMs = measureTimeMillis { ContentHasher.hashStream(ByteArrayInputStream(sampleBytes)) }
        println("BENCHMARK_1000_INSERT_MS=$insertMs QUERY_100_MS=$queryMs HASH_1MB_MS=$hashMs")
        assertEquals(1000, db.fileDao().countBySource("src_bench"))
    }
}
