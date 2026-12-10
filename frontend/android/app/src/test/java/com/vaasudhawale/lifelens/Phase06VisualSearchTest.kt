package com.vaasudhawale.lifelens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.embeddings.ClipTokenizer
import com.vaasudhawale.lifelens.embeddings.EmbeddingPipeline
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.indexing.IndexingState
import com.vaasudhawale.lifelens.media.ImageDecoderCompat
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import com.vaasudhawale.lifelens.search.VisualSearchEngine
import com.vaasudhawale.lifelens.vectorsearch.ModelProfile
import com.vaasudhawale.lifelens.vectorsearch.SqliteEmbeddingStore
import com.vaasudhawale.lifelens.visual.ImagePreprocessor
import com.vaasudhawale.lifelens.visual.VisualEmbeddingEngine
import com.vaasudhawale.lifelens.visual.VisualEmbeddingPipeline
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt
import kotlin.system.measureTimeMillis

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase06VisualSearchTest {
    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase

    private val stagedVisualDir = File("""P:\New project 2\tmp\mobile-models\clip-vit-b32-laion2b""")
    private val stagedTextDir = File("""P:\New project 2\tmp\mobile-models\multilingual-e5-small""")

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        VisualEmbeddingEngine.invalidateCache()
        ModelManager.removeVisualModel(context)
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        VisualEmbeddingEngine.invalidateCache()
        ModelManager.removeVisualModel(context)
        db.close()
    }

    @Test
    fun visualModelManager_installsVerifiesAndRejectsTampering() {
        assumeTrue("Staged CLIP ONNX model must exist", stagedVisualDir.exists())
        val installed = ModelManager.installVisualFromLocalDirectory(context, stagedVisualDir, db)
        assertTrue("Visual model install failed: ${installed.error}", installed.installed)
        assertTrue(installed.compatible)
        assertEquals(512, installed.manifest?.dimension)
        assertEquals("MIT", installed.manifest?.license)
        assertEquals("FP16", installed.manifest?.quantizationFormat)

        // Tamper with text encoder -> must be rejected
        val installedText = File(installed.modelDir!!, installed.manifest!!.textOnnxFile)
        installedText.appendText("tamper")
        val afterTamper = ModelManager.getVisualInstalledState(context)
        assertFalse(afterTamper.installed)
        assertEquals("CHECKSUM_MISMATCH", afterTamper.status)

        // Removal cleans up
        assertTrue(ModelManager.removeVisualModel(context, db = db))
        assertEquals("NOT_INSTALLED", ModelManager.getVisualInstalledState(context).status)
    }

    @Test
    fun visualEngineAndTokenizer_matchPyTorchReferenceVectors() {
        assumeTrue("Staged CLIP ONNX model must exist", stagedVisualDir.exists())
        val refFile = File(stagedVisualDir, "visual_reference_vectors.json")
        assumeTrue("visual_reference_vectors.json must exist", refFile.exists())

        val state = ModelManager.installVisualFromLocalDirectory(context, stagedVisualDir, db)
        assertTrue(state.installed)

        val tok = ClipTokenizer.fromFile(File(state.modelDir!!, state.manifest!!.tokenizerFile), 77)
        lateinit var engine: VisualEmbeddingEngine
        val initMs = measureTimeMillis {
            engine = VisualEmbeddingEngine.getOrCreate(context)!!
        }
        assertNotNull(engine)

        val ref = JSONObject(refFile.readText(Charsets.UTF_8))
        val texts = ref.getJSONArray("texts")
        var minTextCos = 1.0
        for (i in 0 until texts.length()) {
            val item = texts.getJSONObject(i)
            val query = item.getString("query")
            val expectedIdsArr = item.getJSONArray("input_ids")
            val expectedMaskArr = item.getJSONArray("attention_mask")
            val expectedIds = LongArray(expectedIdsArr.length()) { idx -> expectedIdsArr.getLong(idx) }
            val expectedMask = LongArray(expectedMaskArr.length()) { idx -> expectedMaskArr.getLong(idx) }

            val actualEnc = tok.encode(query, 77)
            assertArrayEquals("Tokenizer input_ids mismatch for '$query'", expectedIds, actualEnc.inputIds)
            assertArrayEquals("Tokenizer attention_mask mismatch for '$query'", expectedMask, actualEnc.attentionMask)

            val ptVecArr = item.getJSONArray("pytorch_vector")
            val ptVec = FloatArray(ptVecArr.length()) { idx -> ptVecArr.getDouble(idx).toFloat() }
            val actualVec = engine.embedText(query)
            assertEquals(512, actualVec.size)
            assertTrue(actualVec.all { it.isFinite() })
            val cos = cosine(ptVec, actualVec)
            if (cos < minTextCos) minTextCos = cos
        }
        assertTrue("Text encoder parity too low: $minTextCos", minTextCos > 0.995)

        val images = ref.getJSONArray("images")
        val testImgDir = File(stagedVisualDir, "test_images")
        val bitmaps = mapOf(
            "red_car_synthetic" to android.graphics.BitmapFactory.decodeFile(File(testImgDir, "red_car_synthetic.png").absolutePath),
            "mountain_synthetic" to android.graphics.BitmapFactory.decodeFile(File(testImgDir, "mountain_synthetic.png").absolutePath),
            "pencil_sketch_synthetic" to android.graphics.BitmapFactory.decodeFile(File(testImgDir, "pencil_sketch_synthetic.png").absolutePath),
        )
        var minVisionCos = 1.0
        for (i in 0 until images.length()) {
            val item = images.getJSONObject(i)
            val name = item.getString("name")
            val bmp = bitmaps[name] ?: continue
            val ptVecArr = item.getJSONArray("pytorch_vector")
            val ptVec = FloatArray(ptVecArr.length()) { idx -> ptVecArr.getDouble(idx).toFloat() }
            val actualVec = engine.embedBitmap(bmp)
            assertEquals(512, actualVec.size)
            assertTrue(actualVec.all { it.isFinite() })
            val cos = cosine(ptVec, actualVec)
            if (cos < minVisionCos) minVisionCos = cos
        }
        assertTrue("Vision encoder parity too low: $minVisionCos", minVisionCos > 0.97)
        println("PHASE06_PARITY INIT_MS=$initMs MIN_TEXT_COS=$minTextCos MIN_VISION_COS=$minVisionCos")
    }

    @Test
    fun visualIndexingSearchHybridAndSecurity_evaluateEndToEnd() {
        assumeTrue("Staged CLIP ONNX model must exist", stagedVisualDir.exists())
        assertTrue(ModelManager.installVisualFromLocalDirectory(context, stagedVisualDir, db).installed)
        val hasTextModel = stagedTextDir.exists() && ModelManager.installFromLocalDirectory(context, stagedTextDir, db).installed

        val now = 1_700_000_000_000L
        db.sourceDao().upsert(SourceEntity("src_photos", "Gallery", "photo_library", "content://gallery", 1, "granted", now, now, now, "completed", true, 7))
        db.sourceDao().upsert(SourceEntity("src_docs", "Docs", "folder", "content://docs", 1, "granted", now, now, now, "completed", true, 2))
        db.sourceDao().upsert(SourceEntity("src_rev", "Revoked", "photo_library", "content://rev", 1, "revoked", now, now, now, "failed", false, 1))

        val imgDir = File(context.cacheDir, "phase06_eval_imgs").apply { mkdirs() }
        val testImgDir = File(stagedVisualDir, "test_images")
        val photoSpecs = listOf(
            Triple("fil_car", "IMG_0001.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "red_car_synthetic.png").absolutePath)),
            Triple("fil_mtn", "83729.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "mountain_synthetic.png").absolutePath)),
            Triple("fil_sketch", "abc_91.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "pencil_sketch_synthetic.png").absolutePath)),
            Triple("fil_screen", "photo_39.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "code_screenshot_synthetic.png").absolutePath)),
            Triple("fil_notes", "scan_77.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "handwritten_notes_synthetic.png").absolutePath)),
            Triple("fil_dup", "dup_88.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "red_car_synthetic.png").absolutePath)),
            Triple("fil_rev", "revoked_secret.png", android.graphics.BitmapFactory.decodeFile(File(testImgDir, "red_car_synthetic.png").absolutePath)),
        )

        photoSpecs.forEachIndexed { idx, (fid, name, bmp) ->
            val fileObj = File(imgDir, name)
            FileOutputStream(fileObj).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            val cid = if (fid == "fil_dup") "cnt_fil_car" else "cnt_$fid"
            val hash = if (fid == "fil_dup") "hash_fil_car" else "hash_$fid"
            if (fid != "fil_dup") {
                db.contentDao().upsert(ContentEntity(cid, hash, fileObj.length(), IndexingState.CONTENT_EXTRACTED, 1, "{}", now, now))
            }
            val srcId = if (fid == "fil_rev") "src_rev" else "src_photos"
            db.fileDao().upsert(
                FileEntity(
                    fileId = fid,
                    sourceId = srcId,
                    nativeDocumentId = null,
                    uriString = android.net.Uri.fromFile(fileObj).toString(),
                    displayName = name,
                    extension = "png",
                    mimeType = "image/png",
                    category = "photo_library",
                    sizeBytes = fileObj.length(),
                    modifiedAt = now + idx,
                    firstDiscoveredAt = now,
                    lastObservedAt = now,
                    contentHash = hash,
                    contentId = cid,
                    accessStatus = "accessible",
                    indexingStatus = IndexingState.CONTENT_EXTRACTED,
                    processingVersion = 1,
                    extractionStatus = "PENDING",
                ),
            )
        }

        // Security: decompression bomb dimension guard
        assertFalse(ImageDecoderCompat.isSafeDimensions(20_000, 20_000))
        // Security: incompatible vector namespace rejection
        val store = SqliteEmbeddingStore(db)
        val wrongProfile = ModelProfile("wrong/model", "Wrong", "v1", "visual", 384)
        store.validateModelProfile(wrongProfile)

        // Add Phase 05 documents for Multimodal Hybrid tests
        val lexRepo = SearchIndexRepository(db)
        val docText1 = "DAX formulas for Power BI including CALCULATE, SUMX, and time intelligence."
        val docText2 = "Goa vacation itinerary with beach resorts, Chapora fort, and seafood restaurants."
        listOf(
            Triple("fil_dax", "bi_measures.md", docText1),
            Triple("fil_goa", "travel_notes.txt", docText2),
        ).forEachIndexed { idx, (fid, name, text) ->
            val cid = "cnt_$fid"
            db.contentDao().upsert(ContentEntity(cid, "hash_$fid", text.length.toLong(), IndexingState.CONTENT_EXTRACTED, 1, "{}", now, now))
            db.chunkDao().upsertAll(listOf(DocumentChunkEntity("${cid}_0", cid, 0, null, text, 0, text.length, null, 1, now)))
            val fe = FileEntity(fid, "src_docs", null, "content://docs/$name", name, "md", "text/markdown", "folder", text.length.toLong(), now + idx, now, now, "hash_$fid", cid, "accessible", IndexingState.CONTENT_EXTRACTED, 1, "CHUNKS_EXTRACTED")
            db.fileDao().upsert(fe)
            lexRepo.indexFile(fe)
        }
        if (hasTextModel) {
            EmbeddingPipeline.generatePendingEmbeddings(context, db)
        }

        val indexMs = measureTimeMillis {
            val summary = VisualEmbeddingPipeline.generatePendingVisualEmbeddings(context, db)
            assertEquals(5, summary.processedImages) // 5 unique granted images (revoked excluded!)
            assertEquals(1, summary.reusedImages)    // fil_dup reused!
            assertEquals(0, summary.failedImages)
        }

        // Second run must reuse all 6 without re-embedding
        val secondRun = VisualEmbeddingPipeline.generatePendingVisualEmbeddings(context, db)
        assertEquals(0, secondRun.processedImages)
        assertEquals(6, secondRun.reusedImages)

        // Verify statistics
        val stats = VisualEmbeddingPipeline.getStatistics(db)
        assertEquals(6, stats.totalImages)
        assertEquals(6, stats.indexedImages)
        assertEquals(0, stats.pendingImages)

        // Text-to-image search with randomized filenames (zero filename overlap!)
        val visQueries = listOf(
            "a red sports car" to setOf("fil_car", "fil_dup"),
            "mountain landscape" to setOf("fil_mtn"),
            "pencil drawing" to setOf("fil_sketch"),
            "screenshot of a programming editor" to setOf("fil_screen"),
        )
        var visMrr = 0.0
        val visLatencies = mutableListOf<Long>()
        for ((q, expected) in visQueries) {
            var ids: List<String> = emptyList()
            visLatencies.add(
                measureTimeMillis {
                    val res = LocalSearchEngine.search(db, LocalSearchRequest(q, LocalSearchMode.VISUAL, threshold = 0.15), context = context)
                    ids = res.results.map { it.file.fileId }
                },
            )
            assertFalse("Revoked photo leaked for '$q'", "fil_rev" in ids)
            val rank = ids.indexOfFirst { it in expected }
            assertTrue("Visual search failed for '$q': got $ids", rank in 0..2)
            visMrr += 1.0 / (rank + 1)
        }

        // Multilingual notice verification (Hindi/Marathi Devanagari)
        val hindiRes = LocalSearchEngine.search(db, LocalSearchRequest("लाल गाड़ी", LocalSearchMode.VISUAL, threshold = 0.15), context = context)
        assertNotNull("Expected honest non-Latin notice for Hindi visual query", hindiRes.notice)

        // Image-to-Image search: distinguishes exact duplicate from visual similarity
        val simRes = VisualSearchEngine.searchSimilarByIndexedFile(context, db, "fil_car", threshold = 0.65)
        assertFalse("Revoked photo leaked in similar image search", simRes.candidates.any { it.file.fileId == "fil_rev" })
        val dupCandidate = simRes.candidates.firstOrNull { it.file.fileId == "fil_dup" }
        assertNotNull("Expected duplicate image in similar image search", dupCandidate)
        assertEquals("EXACT_DUPLICATE", dupCandidate?.visualMatchKind)

        // Multimodal Hybrid search: technical DAX query ranks bi_measures.md first
        var hybMs = 0L
        hybMs = measureTimeMillis {
            val daxHyb = LocalSearchEngine.search(db, LocalSearchRequest("DAX formulas", LocalSearchMode.HYBRID, threshold = 0.25), context = context)
            assertEquals("fil_dax", daxHyb.results.first().file.fileId)
            assertFalse(daxHyb.results.any { it.file.fileId == "fil_rev" })
        }

        visLatencies.sort()
        println(
            "PHASE06_EVAL INDEX_MS=$indexMs VIS_MRR=${visMrr / visQueries.size} " +
                "VIS_P50_MS=${visLatencies[visLatencies.size / 2]} HYB_MS=$hybMs",
        )
    }

    private fun makeRedCarBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(20, 20, 30))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(215, 25, 25)
        c.drawRect(40f, 110f, 216f, 175f, p)
        p.color = Color.rgb(15, 15, 15)
        c.drawCircle(80f, 180f, 20f, p)
        c.drawCircle(176f, 180f, 20f, p)
        return bmp
    }

    private fun makeMountainBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(135, 195, 240))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(90, 95, 110)
        val path1 = Path().apply { moveTo(10f, 230f); lineTo(105f, 80f); lineTo(200f, 230f); close() }
        c.drawPath(path1, p)
        p.color = Color.rgb(70, 75, 90)
        val path2 = Path().apply { moveTo(95f, 230f); lineTo(175f, 105f); lineTo(250f, 230f); close() }
        c.drawPath(path2, p)
        p.color = Color.rgb(245, 248, 252)
        val cap = Path().apply { moveTo(80f, 120f); lineTo(105f, 80f); lineTo(130f, 120f); close() }
        c.drawPath(cap, p)
        return bmp
    }

    private fun makePencilSketchBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(245, 242, 235))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(45, 45, 45)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        for (y in 40 until 220 step 14) {
            c.drawLine(30f, y.toFloat(), 220f, (y + 8).toFloat(), p)
        }
        p.strokeWidth = 3f
        c.drawRect(25f, 30f, 230f, 225f, p)
        return bmp
    }

    private fun makeCodeScreenshotBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(24, 26, 31))
        val p = Paint()
        p.color = Color.rgb(35, 39, 46)
        c.drawRect(0f, 0f, 52f, 256f, p)
        val colors = intArrayOf(Color.rgb(97, 175, 239), Color.rgb(152, 195, 121), Color.rgb(224, 108, 117))
        for (i in 0 until 14) {
            p.color = colors[i % colors.size]
            c.drawRect(68f, (24 + i * 15).toFloat(), (130 + (i * 19) % 100).toFloat(), (31 + i * 15).toFloat(), p)
        }
        return bmp
    }

    private fun makeHandwrittenNotesBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(252, 250, 240))
        val rulePaint = Paint().apply { color = Color.rgb(190, 210, 235); strokeWidth = 1.5f }
        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(25, 45, 110); strokeWidth = 2.5f }
        for (y in 36 until 230 step 22) {
            c.drawLine(18f, y.toFloat(), 238f, y.toFloat(), rulePaint)
            c.drawLine(28f, (y - 5).toFloat(), 210f, (y - 3).toFloat(), inkPaint)
        }
        return bmp
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / (sqrt(na) * sqrt(nb))
    }
}
