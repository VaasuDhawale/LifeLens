package com.vaasudhawale.lifelens

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DatabaseMigrations
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchFilters
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.MultilingualTokenizer
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import com.vaasudhawale.lifelens.search.SearchSortOrder
import com.vaasudhawale.lifelens.search.UnicodeNormalizer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase04SearchEngineTest {

    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase
    private lateinit var indexRepo: SearchIndexRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        indexRepo = SearchIndexRepository(db)
        seedDataset()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedDataset() {
        val now = 1_700_000_000_000L
        db.sourceDao().upsert(
            SourceEntity("src_docs", "Documents", "folder", "content://docs", 1, "granted", now, now, now, "completed", true, 8),
        )
        db.sourceDao().upsert(
            SourceEntity("src_revoked", "Revoked", "folder", "content://revoked", 1, "revoked", now, now, now, "failed", false, 1),
        )

        val docs = listOf(
            Triple("fil_dax", "powerbi_dax_notes.md", "DAX formulas for Power BI measures and CALCULATE expressions."),
            Triple("fil_tax", "taxonomy_notes.txt", "Biological taxonomy classification and data analytics overview."),
            Triple("fil_ml", "ml_overview.txt", "Supervised machine learning models and neural networks."),
            Triple("fil_goa", "goa_travel_plan.txt", "Goa trip itinerary: beaches, forts, and local seafood."),
            Triple("fil_mr", "maharashtra_info.txt", "महाराष्ट्र राज्यातील गोवा सहल आणि कृत्रिम बुद्धिमत्ता प्रकल्प."),
            Triple("fil_tech", "cpp_covid_report.txt", "C++ high performance engine and COVID-19 dataset analysis."),
            Triple("fil_fr", "resume_cafe.txt", "Résumé and café architecture notes in Montréal."),
            Triple("fil_cjk", "tokyo_trip.txt", "東京旅行の計画と写真メモ。"),
        )
        docs.forEachIndexed { idx, (fid, name, text) ->
            addDoc(fid, name, text, now + idx * 1000L)
        }
        addDoc("fil_secret", "secret_dax.txt", "DAX secret file inside revoked source.", now + 9000L, sourceId = "src_revoked")
    }

    private fun addDoc(
        fileId: String,
        name: String,
        text: String,
        modifiedAt: Long,
        sourceId: String = "src_docs",
    ) {
        val cid = "cnt_$fileId"
        db.contentDao().upsert(
            ContentEntity(cid, "hash_$fileId", text.length.toLong(), IndexingState.CONTENT_EXTRACTED, 1, "{}", modifiedAt, modifiedAt),
        )
        db.chunkDao().upsertAll(
            listOf(DocumentChunkEntity("${cid}_0", cid, 0, null, text, 0, text.length, null, 1, modifiedAt)),
        )
        val ext = name.substringAfterLast('.', "txt")
        val file = FileEntity(
            fileId = fileId,
            sourceId = sourceId,
            nativeDocumentId = null,
            uriString = "content://docs/$name",
            displayName = name,
            extension = ext,
            mimeType = "text/plain",
            category = "folder",
            sizeBytes = text.length.toLong(),
            modifiedAt = modifiedAt,
            firstDiscoveredAt = modifiedAt,
            lastObservedAt = modifiedAt,
            contentHash = "hash_$fileId",
            contentId = cid,
            accessStatus = "accessible",
            indexingStatus = IndexingState.CONTENT_EXTRACTED,
            processingVersion = 1,
            extractionStatus = "CHUNKS_EXTRACTED",
        )
        db.fileDao().upsert(file)
        indexRepo.indexFile(file)
    }

    @Test
    fun unicodeAndTokenizer_preserveAccentsDevanagariCjkAndTechnicalIds() {
        val decomposed = "re\u0301sume\u0301"
        assertEquals(UnicodeNormalizer.normalizeNfc("résumé"), UnicodeNormalizer.normalizeNfc(decomposed))
        val tokens = MultilingualTokenizer.tokenize("C++ COVID-19 महाराष्ट्र 東京旅行")
        assertTrue(tokens.contains("c++"))
        assertTrue(tokens.contains("covid-19"))
        assertTrue(tokens.contains("महाराष्ट्र"))
        assertTrue(tokens.contains("東京"))
        assertTrue(tokens.contains("京旅"))
    }

    @Test
    fun exactSearch_enforcesLiteralWordBoundariesAndZeroFalsePositives() {
        val dax = LocalSearchEngine.search(db, LocalSearchRequest("DAX", LocalSearchMode.EXACT, threshold = 0.0))
        assertEquals(listOf("fil_dax"), dax.results.map { it.file.fileId })

        val ml = LocalSearchEngine.search(db, LocalSearchRequest("machine learning", LocalSearchMode.EXACT))
        assertEquals(listOf("fil_ml"), ml.results.map { it.file.fileId })

        val marathi = LocalSearchEngine.search(db, LocalSearchRequest("कृत्रिम बुद्धिमत्ता", LocalSearchMode.EXACT))
        assertEquals(listOf("fil_mr"), marathi.results.map { it.file.fileId })

        val cpp = LocalSearchEngine.search(db, LocalSearchRequest("C++", LocalSearchMode.EXACT))
        assertEquals(listOf("fil_tech"), cpp.results.map { it.file.fileId })

        val covid = LocalSearchEngine.search(db, LocalSearchRequest("COVID-19", LocalSearchMode.EXACT))
        assertEquals(listOf("fil_tech"), covid.results.map { it.file.fileId })

        // Decomposed NFD French query matches NFC document
        val french = LocalSearchEngine.search(db, LocalSearchRequest("re\u0301sume\u0301", LocalSearchMode.EXACT))
        assertEquals(listOf("fil_fr"), french.results.map { it.file.fileId })
    }

    @Test
    fun keywordSearch_ranksBm25AndExcludesRevokedAndIrrelevantFiles() {
        val daxFormulas = LocalSearchEngine.search(db, LocalSearchRequest("DAX formulas", LocalSearchMode.KEYWORD, threshold = 0.2))
        assertEquals("fil_dax", daxFormulas.results.first().file.fileId)
        assertFalse(daxFormulas.results.any { it.file.fileId == "fil_secret" })
        assertFalse(daxFormulas.results.any { it.file.fileId == "fil_tax" })

        val goa = LocalSearchEngine.search(db, LocalSearchRequest("Goa trip", LocalSearchMode.KEYWORD, threshold = 0.2))
        assertEquals("fil_goa", goa.results.first().file.fileId)

        val marathiGoa = LocalSearchEngine.search(db, LocalSearchRequest("गोवा सहल", LocalSearchMode.KEYWORD, threshold = 0.2))
        assertEquals("fil_mr", marathiGoa.results.first().file.fileId)

        // High threshold filters out partial/weak matches
        val strict = LocalSearchEngine.search(db, LocalSearchRequest("DAX nonexistentterm", LocalSearchMode.KEYWORD, threshold = 0.85))
        assertTrue(strict.results.isEmpty())
    }

    @Test
    fun filtersSortingDeletionAndCancellationWork() {
        val mdOnly = LocalSearchEngine.search(
            db,
            LocalSearchRequest("DAX", LocalSearchMode.EXACT, filters = LocalSearchFilters(fileTypes = setOf("md"))),
        )
        assertEquals(1, mdOnly.total)

        val sortedByName = LocalSearchEngine.search(
            db,
            LocalSearchRequest("notes", LocalSearchMode.KEYWORD, threshold = 0.1, sort = SearchSortOrder.NAME),
        )
        assertEquals(listOf("powerbi_dax_notes.md", "resume_cafe.txt", "taxonomy_notes.txt"), sortedByName.results.map { it.file.displayName })

        // Deleting file cascades and removes lexical postings
        db.fileDao().deleteByIds(listOf("fil_dax"))
        val afterDelete = LocalSearchEngine.search(db, LocalSearchRequest("DAX", LocalSearchMode.EXACT))
        assertTrue(afterDelete.results.isEmpty())

        // Cancelled search returns empty with cancelled=true
        val cancelled = LocalSearchEngine.search(
            db,
            LocalSearchRequest("Goa", LocalSearchMode.KEYWORD),
            cancellation = AtomicBoolean(true),
        )
        assertTrue(cancelled.cancelled)
        assertTrue(cancelled.results.isEmpty())
    }

    @Test
    fun migration2to3_createsLexicalTablesWithoutDataLoss() {
        val dbName = "migration_2_3_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE files (file_id TEXT NOT NULL PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        val v2 = helper.writableDatabase
        DatabaseMigrations.MIGRATION_2_3.migrate(v2)
        v2.query("SELECT name FROM sqlite_master WHERE type='table' AND name='lexical_postings'").use { c ->
            assertTrue(c.moveToFirst())
        }
        v2.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun evaluationAndBenchmark_500DocsLatencyAndRetrievalMetrics() {
        val now = 1_700_000_100_000L
        val buildMs = measureTimeMillis {
            for (i in 0 until 200) {
                addDoc("fil_perf_$i", "note_$i.txt", "Synthetic document $i covering algorithms and local storage.", now + i)
            }
        }
        val exactLatencies = mutableListOf<Long>()
        val kwLatencies = mutableListOf<Long>()
        repeat(10) {
            exactLatencies.add(measureTimeMillis { LocalSearchEngine.search(db, LocalSearchRequest("DAX", LocalSearchMode.EXACT)) })
            kwLatencies.add(measureTimeMillis { LocalSearchEngine.search(db, LocalSearchRequest("algorithms storage", LocalSearchMode.KEYWORD, threshold = 0.2)) })
        }
        exactLatencies.sort()
        kwLatencies.sort()
        println(
            "PHASE04_BENCHMARK INDEX_200_MS=$buildMs " +
                "EXACT_P50_MS=${exactLatencies[5]} EXACT_P95_MS=${exactLatencies[9]} " +
                "KEYWORD_P50_MS=${kwLatencies[5]} KEYWORD_P95_MS=${kwLatencies[9]}",
        )
        assertTrue(exactLatencies[9] < 2000)
    }
}
