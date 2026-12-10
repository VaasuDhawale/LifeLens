package com.vaasudhawale.lifelens

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vaasudhawale.lifelens.database.ContentEntity
import com.vaasudhawale.lifelens.database.DatabaseMigrations
import com.vaasudhawale.lifelens.database.DocumentChunkEntity
import com.vaasudhawale.lifelens.database.FileEntity
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.SourceEntity
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.PairedLaptopRecord
import com.vaasudhawale.lifelens.offline.OfflineCacheManager
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.SearchIndexRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Phase10SecurityAndAccuracyTest {
    private lateinit var context: Context
    private lateinit var db: LifeLensDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LifeLensDatabase::class.java)
            .addMigrations(*DatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        CredentialStore.listPairedLaptops(context).forEach {
            CredentialStore.forgetLaptop(context, it.laptopId)
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun exactSearch_zeroThresholdNeverAdmitsUnrelatedDocuments_andHandlesTechnicalIdentifiers() {
        val now = System.currentTimeMillis()
        db.sourceDao().upsert(
            SourceEntity(
                sourceId = "src_p10",
                displayName = "P10 Docs",
                category = "document",
                uriString = "content://docs",
                grantedFlags = 1,
                permissionStatus = "granted",
                createdAt = now,
                lastSuccessfulScanAt = now,
                lastAttemptedScanAt = now,
                scanStatus = "completed",
                available = true,
                fileCount = 4,
            ),
        )
        val corpus = listOf(
            Triple("f_dax", "powerbi.md", "Use DAX CALCULATE and SUMX formulas for revenue."),
            Triple("f_cpp", "compiler.txt", "Modern C++20 templates and COVID-19 dataset analysis."),
            Triple("f_mr", "travel_mr.txt", "महाराष्ट्र आणि गोव्याची सहल नियोजन मार्गदर्शक."),
            Triple("f_unrel", "grocery.txt", "Buy milk, bread, eggs, and coffee beans."),
        )
        val repo = SearchIndexRepository(db)
        for ((id, name, text) in corpus) {
            val sha = sha256(text.toByteArray(Charsets.UTF_8))
            val cid = "cnt_$id"
            db.contentDao().upsert(
                ContentEntity(cid, sha, text.length.toLong(), "READY_FOR_EMBEDDING", 2, "{}", now, now),
            )
            val f = FileEntity(
                fileId = id,
                sourceId = "src_p10",
                nativeDocumentId = id,
                uriString = "content://docs/$id",
                displayName = name,
                extension = name.substringAfterLast('.'),
                mimeType = "text/plain",
                category = "document",
                sizeBytes = text.length.toLong(),
                modifiedAt = now,
                firstDiscoveredAt = now,
                lastObservedAt = now,
                contentHash = sha,
                contentId = cid,
                accessStatus = "accessible",
                indexingStatus = "READY_FOR_EMBEDDING",
                processingVersion = 2,
                extractionStatus = "completed",
            )
            db.fileDao().upsert(f)
            db.chunkDao().upsertAll(
                listOf(DocumentChunkEntity("chk_$id", cid, 0, 1, text, 0, text.length, "auto", 1, now)),
            )
            repo.indexFile(f)
        }

        // threshold = 0.0 must NEVER admit unrelated grocery.txt
        val dax = LocalSearchEngine.search(db, LocalSearchRequest(query = "DAX", mode = LocalSearchMode.EXACT, threshold = 0.0))
        assertEquals(listOf("f_dax"), dax.results.map { it.file.fileId })

        val cpp = LocalSearchEngine.search(db, LocalSearchRequest(query = "C++20", mode = LocalSearchMode.EXACT, threshold = 0.0))
        assertEquals(listOf("f_cpp"), cpp.results.map { it.file.fileId })

        val covid = LocalSearchEngine.search(db, LocalSearchRequest(query = "COVID-19", mode = LocalSearchMode.EXACT, threshold = 0.0))
        assertEquals(listOf("f_cpp"), covid.results.map { it.file.fileId })

        val mr = LocalSearchEngine.search(db, LocalSearchRequest(query = "गोव्याची सहल", mode = LocalSearchMode.EXACT, threshold = 0.0))
        assertEquals(listOf("f_mr"), mr.results.map { it.file.fileId })

        val neg = LocalSearchEngine.search(db, LocalSearchRequest(query = "zzzz_nonexistent_999", mode = LocalSearchMode.EXACT, threshold = 0.0))
        assertTrue(neg.results.isEmpty())

        // Targeted UPDATE preserves lexical postings (Phase 07 cascade fix regression)
        db.fileDao().updateFileMetadataAndContent(
            fileId = "f_mr",
            uriString = "content://docs/f_mr",
            displayName = "travel_mr.txt",
            extension = "txt",
            mimeType = "text/plain",
            category = "document",
            sizeBytes = 100L,
            modifiedAt = now + 1000L,
            lastObservedAt = now + 1000L,
            contentHash = sha256("x".toByteArray()),
            contentId = "cnt_f_mr",
            accessStatus = "accessible",
            indexingStatus = "READY_FOR_EMBEDDING",
            processingVersion = 2,
            extractionStatus = "completed",
            errorStatus = null,
        )
        val mrAfterUpdate = LocalSearchEngine.search(db, LocalSearchRequest(query = "महाराष्ट्र", mode = LocalSearchMode.KEYWORD))
        assertEquals(listOf("f_mr"), mrAfterUpdate.results.map { it.file.fileId })
    }

    @Test
    fun offlineCache_encryptsFileAtRestWithAesGcm_andDecryptionWorksOnlyWhenAuthorized() {
        val secretText = "Confidential financial projection Q4 2026: reduce monthly expenses."
        val secretBytes = secretText.toByteArray(Charsets.UTF_8)
        val sha = sha256(secretBytes)
        val running = AtomicBoolean(true)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val t = thread(isDaemon = true) {
            while (running.get()) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        sock.use { s ->
                            val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))
                            val reqLine = reader.readLine() ?: return@use
                            val path = reqLine.split(" ").getOrNull(1).orEmpty()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            if (path.endsWith("/metadata")) {
                                val meta = """{"file_id":"rem_sec_1","file_name":"budget.txt","source_id":"s1","size_bytes":${secretBytes.size},"modified_at":1700000200.0,"sha256":"$sha","mime_type":"text/plain","preview_available":true,"download_available":true}""".toByteArray()
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${meta.size}\r\nConnection: close\r\n\r\n".toByteArray()
                                s.getOutputStream().apply { write(hdr); write(meta); flush() }
                            } else if (path.endsWith("/download")) {
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${secretBytes.size}\r\nX-Content-SHA256: $sha\r\nConnection: close\r\n\r\n".toByteArray()
                                s.getOutputStream().apply { write(hdr); write(secretBytes); flush() }
                            }
                        }
                    }
                }
            }
        }

        try {
            CredentialStore.savePairedLaptop(
                context,
                PairedLaptopRecord(
                    laptopId = "lap_p10",
                    displayName = "P10 Laptop",
                    baseUrl = "http://127.0.0.1:${server.localPort}",
                    deviceId = "dev_p10",
                    scopes = listOf("search:read", "files:read", "preview:read", "files:download"),
                    connectionState = LaptopConnectionState.CONNECTED.wireName,
                    pairedAt = System.currentTimeMillis(),
                    lastConnectedAt = System.currentTimeMillis(),
                ),
                "ll_p10_token",
            )

            val saved = OfflineCacheManager.saveFileOffline(context, db, "lap_p10", "rem_sec_1")
            assertTrue(saved.error ?: "", saved.success)
            val entry = saved.entry!!
            val encFile = File(entry.storagePath)
            assertTrue(encFile.exists())
            assertTrue(encFile.name.endsWith(".enc"))

            // Raw disk bytes MUST NOT contain plaintext
            val rawOnDisk = String(encFile.readBytes(), Charsets.ISO_8859_1)
            assertFalse(rawOnDisk.contains("Confidential financial projection"))

            // Authorized decryption recovers exact bytes & preview works
            val decrypted = OfflineCacheManager.decryptFileBytes(encFile)
            assertNotNull(decrypted)
            assertEquals(secretText, String(decrypted!!, Charsets.UTF_8))
            assertNotNull(OfflineCacheManager.getOfflinePreviewDataUrl(db, entry.cacheId))

            // Revocation blocks preview immediately
            db.offlineCacheDao().updateAuthorizationForLaptop("lap_p10", "ACCESS_REVOKED", "REVOKED", "Revoked")
            assertNull(OfflineCacheManager.getOfflinePreviewDataUrl(db, entry.cacheId))
        } finally {
            running.set(false)
            runCatching { server.close() }
            t.join(1000)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
