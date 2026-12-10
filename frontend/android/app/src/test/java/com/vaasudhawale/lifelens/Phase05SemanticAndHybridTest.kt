package com.vaasudhawale.lifelens

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.embeddings.EmbeddingEngine
import com.vaasudhawale.lifelens.embeddings.EmbeddingPipeline
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.embeddings.TokenizerService
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase05SemanticAndHybridTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase
    private val stagedModelDir = File("P:\\New project 2\\tmp\\mobile-models\\multilingual-e5-small")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        EmbeddingEngine.resetCache()
        ModelManager.removeModel(context, ModelManager.DEFAULT_MODEL_ID, db)
    }

    @After
    fun tearDown() {
        EmbeddingEngine.resetCache()
        ModelManager.removeModel(context, ModelManager.DEFAULT_MODEL_ID, db)
        db.close()
    }

    @Test
    fun modelManager_installsValidatesChecksumAndRejectsTampering() {
        assumeTrue("Staged ONNX model must exist", stagedModelDir.exists())
        val installed = ModelManager.installFromLocalDirectory(context, stagedModelDir, db)
        assertTrue(installed.installed)
        assertTrue(installed.compatible)
        assertEquals("INSTALLED", installed.status)
        assertEquals(384, installed.manifest?.dimension)

        // Tampered copy must be rejected
        val tamperedDir = tempFolder.newFolder("tampered_model")
        stagedModelDir.listFiles()?.forEach { f ->
            if (f.name in setOf("model_manifest.json", "tokenizer.json", "model_int8.onnx")) {
                f.copyTo(File(tamperedDir, f.name), overwrite = true)
            }
        }
        File(tamperedDir, "model_int8.onnx").writeBytes(byteArrayOf(1, 2, 3, 4))
        val bad = ModelManager.installFromLocalDirectory(context, tamperedDir, db)
        assertFalse(bad.installed)
        assertEquals("CHECKSUM_MISMATCH", bad.status)
    }

    @Test
    fun onnxEngineAndTokenizer_matchPyTorchReferenceVectors() {
        assumeTrue("Staged ONNX model must exist", stagedModelDir.exists())
        val installed = ModelManager.installFromLocalDirectory(context, stagedModelDir, db)
        assertTrue(installed.installed)

        val refJson = JSONObject(File(stagedModelDir, "reference_vectors.json").readText(Charsets.UTF_8))
        val texts = refJson.getJSONArray("texts")
        val ptEmbs = refJson.getJSONArray("pt_embeddings")

        val engine = EmbeddingEngine.getOrCreate(context)!!
        val initMs = measureTimeMillis { engine.ensureInitialized() }

        val tok = TokenizerService(File(installed.modelDir!!, installed.manifest!!.tokenizerFile))
        val refIds0 = refJson.getJSONArray("input_ids").getJSONArray(0)
        val kotlinIds0 = tok.tokenize(texts.getString(0), maxLength = 128)
        // Verify BOS/EOS & token count parity
        assertEquals(refIds0.getInt(0), kotlinIds0.first())
        assertEquals(2, kotlinIds0.last())

        var minCosine = 1.0
        for (i in 0 until texts.length()) {
            val raw = texts.getString(i)
            val vec = engine.embedBatchRaw(listOf(raw), maxLength = 128).single()
            assertEquals(384, vec.size)
            val ptArr = ptEmbs.getJSONArray(i)
            var dot = 0.0
            for (d in 0 until 384) {
                dot += vec[d].toDouble() * ptArr.getDouble(d)
            }
            if (dot < minCosine) minCosine = dot
        }
        println("PHASE05_PARITY INIT_MS=$initMs MIN_COSINE_VS_PYTORCH=$minCosine")
        assertTrue("Expected cosine >= 0.97 vs PyTorch, got $minCosine", minCosine >= 0.97)
    }

    @Test
    fun semanticMultilingualAndHybridSearch_evaluateAccuracyAndReuse() {
        assumeTrue("Staged ONNX model must exist", stagedModelDir.exists())
        assertTrue(ModelManager.installFromLocalDirectory(context, stagedModelDir, db).installed)

        val now = 1_700_000_000_000L
        db.sourceDao().upsert(SourceEntity("src_eval", "Eval", "folder", "content://eval", 1, "granted", now, now, now, "completed", true, 9))
        db.sourceDao().upsert(SourceEntity("src_rev", "Revoked", "folder", "content://rev", 1, "revoked", now, now, now, "failed", false, 1))

        val corpus = listOf(
            Triple("fil_budget", "monthly_spending_plan.txt", "Practical ways to cut household bills, track spending, and save money every month."),
            Triple("fil_dbms", "sql_interview_prep.txt", "Common database management interview questions covering normalization, B-trees, and ACID transactions."),
            Triple("fil_goa", "holiday_itinerary.txt", "Goa vacation plan with beach resorts, Chapora fort, and coastal seafood restaurants."),
            Triple("fil_ai", "ai_use_cases.txt", "Modern artificial intelligence applications in healthcare diagnostics, robotics, and automation."),
            Triple("fil_dax", "bi_measures.md", "DAX formulas for Power BI including CALCULATE, SUMX, and time intelligence."),
            Triple("fil_ml", "neural_notes.txt", "Supervised machine learning algorithms, gradient descent, and deep neural networks."),
            Triple("fil_mr_tour", "maharashtra_tourism.txt", "महाराष्ट्र पर्यटन स्थळे, किल्ले, अजिंठा लेणी आणि कोकण किनारपट्टी."),
            Triple("fil_dup", "holiday_copy.txt", "Goa vacation plan with beach resorts, Chapora fort, and coastal seafood restaurants."),
        )

        val lexRepo = SearchIndexRepository(db)
        corpus.forEachIndexed { idx, (fid, name, text) ->
            val cid = if (fid == "fil_dup") "cnt_fil_goa" else "cnt_$fid"
            if (fid != "fil_dup") {
                db.contentDao().upsert(ContentEntity(cid, "hash_$fid", text.length.toLong(), IndexingState.CONTENT_EXTRACTED, 1, "{}", now, now))
                db.chunkDao().upsertAll(listOf(DocumentChunkEntity("${cid}_0", cid, 0, null, text, 0, text.length, null, 1, now)))
            }
            val file = FileEntity(
                fid, "src_eval", null, "content://eval/$name", name, name.substringAfterLast('.'),
                "text/plain", "folder", text.length.toLong(), now + idx, now, now,
                if (fid == "fil_dup") "hash_fil_goa" else "hash_$fid", cid,
                "accessible", IndexingState.CONTENT_EXTRACTED, 1, "CHUNKS_EXTRACTED",
            )
            db.fileDao().upsert(file)
            lexRepo.indexFile(file)
        }

        // Revoked file should never appear
        db.contentDao().upsert(ContentEntity("cnt_rev", "hash_rev", 20, IndexingState.CONTENT_EXTRACTED, 1, "{}", now, now))
        db.chunkDao().upsertAll(listOf(DocumentChunkEntity("cnt_rev_0", "cnt_rev", 0, null, "Goa vacation secret budget DAX", 0, 30, null, 1, now)))
        db.fileDao().upsert(FileEntity("fil_rev", "src_rev", null, "content://rev/s.txt", "s.txt", "txt", "text/plain", "folder", 20, now, now, now, "hash_rev", "cnt_rev", "accessible", IndexingState.CONTENT_EXTRACTED, 1, "CHUNKS_EXTRACTED"))

        val embedMs = measureTimeMillis {
            val summary = EmbeddingPipeline.generatePendingEmbeddings(context, db)
            assertEquals(8, summary.processedFiles)
            assertEquals(1, summary.reusedFiles) // duplicate reused!
            assertEquals(0, summary.failedFiles)
        }

        // Second run must reuse all 9 without re-embedding
        val secondRun = EmbeddingPipeline.generatePendingEmbeddings(context, db)
        assertEquals(0, secondRun.processedFiles)
        assertEquals(9, secondRun.reusedFiles)

        val evalQueries = listOf(
            "how to reduce expenses" to setOf("fil_budget"),
            "database interview preparation" to setOf("fil_dbms"),
            "Goa vacation" to setOf("fil_goa", "fil_dup"),
            "artificial intelligence applications" to setOf("fil_ai"),
            "गोव्याची सहल" to setOf("fil_goa", "fil_dup"),
            "मशीन लर्निंग के नोट्स" to setOf("fil_ml"),
            "Maharashtra tourism" to setOf("fil_mr_tour"),
            "aprendizaje automático" to setOf("fil_ml"),
        )

        var semMrr = 0.0
        var hybMrr = 0.0
        val semLatencies = mutableListOf<Long>()
        val hybLatencies = mutableListOf<Long>()

        for ((q, expected) in evalQueries) {
            var semResIds: List<String> = emptyList()
            semLatencies.add(
                measureTimeMillis {
                    val res = LocalSearchEngine.search(db, LocalSearchRequest(q, LocalSearchMode.SEMANTIC, threshold = 0.72), context = context)
                    semResIds = res.results.map { it.file.fileId }
                },
            )
            assertFalse("Revoked file leaked in semantic search for $q", "fil_rev" in semResIds)
            val semRank = semResIds.indexOfFirst { it in expected }
            assertTrue("Semantic failed for '$q': got $semResIds", semRank in 0..2)
            semMrr += 1.0 / (semRank + 1)

            var hybResIds: List<String> = emptyList()
            hybLatencies.add(
                measureTimeMillis {
                    val res = LocalSearchEngine.search(db, LocalSearchRequest(q, LocalSearchMode.HYBRID, threshold = 0.72), context = context)
                    hybResIds = res.results.map { it.file.fileId }
                },
            )
            assertFalse("Revoked file leaked in hybrid search for $q", "fil_rev" in hybResIds)
            val hybRank = hybResIds.indexOfFirst { it in expected }
            assertTrue("Hybrid failed for '$q': got $hybResIds", hybRank in 0..2)
            hybMrr += 1.0 / (hybRank + 1)
        }

        // Hybrid preserves DAX technical keyword relevance
        val daxHyb = LocalSearchEngine.search(db, LocalSearchRequest("DAX formulas", LocalSearchMode.HYBRID, threshold = 0.72), context = context)
        assertEquals("fil_dax", daxHyb.results.first().file.fileId)

        // Gibberish scores strictly below relevant queries and returns empty under calibrated strict threshold (0.85)
        val gibberishDefault = LocalSearchEngine.search(db, LocalSearchRequest("zxqjv wqpzm", LocalSearchMode.SEMANTIC, threshold = 0.72), context = context)
        val gibberishTop = gibberishDefault.results.maxOfOrNull { it.score } ?: 0.0
        val relevantTop = LocalSearchEngine.search(db, LocalSearchRequest("Goa vacation", LocalSearchMode.SEMANTIC, threshold = 0.72), context = context).results.first().score
        assertTrue("Gibberish ($gibberishTop) should score lower than relevant ($relevantTop)", gibberishTop < relevantTop)
        val gibberishStrict = LocalSearchEngine.search(db, LocalSearchRequest("zxqjv wqpzm", LocalSearchMode.SEMANTIC, threshold = 0.85), context = context)
        assertTrue("Expected empty under strict threshold 0.85, got ${gibberishStrict.results.map { it.score }}", gibberishStrict.results.isEmpty())

        semLatencies.sort()
        hybLatencies.sort()
        println(
            "PHASE05_EVAL EMBED_7DOCS_MS=$embedMs " +
                "SEM_MRR=${semMrr / evalQueries.size} HYB_MRR=${hybMrr / evalQueries.size} " +
                "SEM_P50_MS=${semLatencies[semLatencies.size / 2]} HYB_P50_MS=${hybLatencies[hybLatencies.size / 2]}",
        )
    }
}
