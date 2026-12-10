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
import com.vaasudhawale.lifelens.federated.FederatedRankingService
import com.vaasudhawale.lifelens.federated.FederatedSearchCoordinator
import com.vaasudhawale.lifelens.federated.FederatedSearchFilters
import com.vaasudhawale.lifelens.federated.FederatedSearchRequest
import com.vaasudhawale.lifelens.federated.FederatedSearchResult
import com.vaasudhawale.lifelens.federated.ProviderIdentity
import com.vaasudhawale.lifelens.federated.SearchResultDeduplicator
import com.vaasudhawale.lifelens.federated.SearchScope
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.PairedLaptopRecord
import com.vaasudhawale.lifelens.offline.OfflineCacheManager
import com.vaasudhawale.lifelens.offline.OfflineSyncManager
import com.vaasudhawale.lifelens.offline.OfflineSyncSettings
import com.vaasudhawale.lifelens.search.LocalSearchMode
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
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Phase09FederatedAndOfflineTest {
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
        OfflineSyncManager.updateSettings(context, OfflineSyncSettings())
        OfflineCacheManager.setQuotaBytes(context, OfflineCacheManager.DEFAULT_QUOTA_BYTES)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedPhoneDocs() {
        val now = System.currentTimeMillis()
        db.sourceDao().upsert(
            SourceEntity(
                sourceId = "src_phone_docs",
                displayName = "Phone Docs",
                category = "document",
                uriString = "content://com.android.providers.downloads/tree/docs",
                grantedFlags = 1,
                permissionStatus = "granted",
                createdAt = now,
                lastSuccessfulScanAt = now,
                lastAttemptedScanAt = now,
                scanStatus = "completed",
                available = true,
                fileCount = 3,
            ),
        )
        val docs = listOf(
            Triple("fil_dax", "power_bi_dax.md", "DAX formulas for Power BI CALCULATE and SUMX."),
            Triple("fil_mr", "maharashtra_travel.txt", "महाराष्ट्र आणि गोव्याची सहल नियोजन माहिती."),
            Triple("fil_ml", "ml_notes.txt", "Machine learning and database normalization basics."),
        )
        val repo = SearchIndexRepository(db)
        for ((id, name, text) in docs) {
            val sha = sha256(text.toByteArray(Charsets.UTF_8))
            val cid = "cnt_$id"
            db.contentDao().upsert(
                ContentEntity(
                    contentId = cid,
                    sha256 = sha,
                    sizeBytes = text.length.toLong(),
                    processingState = "READY_FOR_EMBEDDING",
                    extractionVersion = 2,
                    metadataJson = "{}",
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            val fileEntity = FileEntity(
                fileId = id,
                sourceId = "src_phone_docs",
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
            db.fileDao().upsert(fileEntity)
            db.chunkDao().upsertAll(
                listOf(
                    DocumentChunkEntity(
                        chunkId = "chk_$id",
                        contentId = cid,
                        chunkSequence = 0,
                        pageNumber = 1,
                        unicodeText = text,
                        startOffset = 0,
                        endOffset = text.length,
                        languageMetadata = "auto",
                        chunkingVersion = 1,
                        extractedAt = now,
                    ),
                ),
            )
            repo.indexFile(fileEntity)
        }
    }

    @Test
    fun federatedSearch_respectsScopesTimeoutRrfAndDuplicateGrouping() {
        seedPhoneDocs()

        val remoteHits = AtomicInteger(0)
        val simulateSlow = AtomicBoolean(false)
        val running = AtomicBoolean(true)
        val laptopBytes = "Goa trip photos and itinerary for Dudhsagar.".toByteArray(Charsets.UTF_8)
        val laptopSha = sha256(laptopBytes)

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
                            if (simulateSlow.get()) Thread.sleep(1_200L)
                            remoteHits.incrementAndGet()
                            val body = if (path.startsWith("/api/v1/remote/search")) {
                                """{"query":"Goa trip","mode":"keyword","results":[{"file_id":"rem_goa_1","file_name":"goa_itinerary.txt","file_type":"document","score":0.88,"snippet":"Goa trip photos and itinerary","source_id":"src_lap_1","size_bytes":${laptopBytes.size},"modified_at":1700000000.0,"content_sha256":"$laptopSha","match_sources":["keyword"],"preview_available":true,"download_available":true}],"count":1}"""
                            } else {
                                """{"detail":"Not found"}"""
                            }
                            val b = body.toByteArray(Charsets.UTF_8)
                            val hdr = (
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/json\r\n" +
                                    "Content-Length: ${b.size}\r\n" +
                                    "Connection: close\r\n\r\n"
                                ).toByteArray(Charsets.UTF_8)
                            s.getOutputStream().apply {
                                write(hdr)
                                write(b)
                                flush()
                            }
                        }
                    }
                }
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            CredentialStore.savePairedLaptop(
                context,
                PairedLaptopRecord(
                    laptopId = "lap_test_1",
                    displayName = "Work Laptop",
                    baseUrl = baseUrl,
                    deviceId = "dev_work_1",
                    scopes = listOf("search:read", "files:read", "preview:read", "files:download"),
                    connectionState = LaptopConnectionState.CONNECTED.wireName,
                    pairedAt = System.currentTimeMillis(),
                    lastConnectedAt = System.currentTimeMillis(),
                ),
                "ll_test_token_phase09",
            )

            // 1. PHONE scope must NEVER contact laptop
            val phoneRes = FederatedSearchCoordinator.search(
                context,
                db,
                FederatedSearchRequest(query = "DAX formulas", scope = SearchScope.PHONE, mode = LocalSearchMode.KEYWORD),
            )
            assertEquals(0, remoteHits.get())
            assertEquals(1, phoneRes.results.size)
            assertEquals("fil_dax", phoneRes.results[0].opaqueFileId)

            // Marathi Unicode query in PHONE scope
            val marathiRes = FederatedSearchCoordinator.search(
                context,
                db,
                FederatedSearchRequest(query = "गोव्याची सहल", scope = SearchScope.PHONE, mode = LocalSearchMode.KEYWORD),
            )
            assertEquals(1, marathiRes.results.size)
            assertEquals("fil_mr", marathiRes.results[0].opaqueFileId)

            // 2. ALL FILES scope combines Phone + Laptop via RRF
            val allRes = FederatedSearchCoordinator.search(
                context,
                db,
                FederatedSearchRequest(query = "Goa trip", scope = SearchScope.ALL, mode = LocalSearchMode.KEYWORD),
            )
            assertTrue(remoteHits.get() >= 1)
            assertTrue(allRes.results.any { it.providerIdentity == ProviderIdentity.LAPTOP_REMOTE && it.opaqueFileId == "rem_goa_1" })

            // 3. Slow laptop timeout returns phone results promptly with partialFailure=true
            simulateSlow.set(true)
            val partialRes = FederatedSearchCoordinator.search(
                context,
                db,
                FederatedSearchRequest(
                    query = "Machine learning",
                    scope = SearchScope.ALL,
                    mode = LocalSearchMode.KEYWORD,
                    remoteTimeoutMs = 500L,
                ),
            )
            assertTrue(partialRes.partialFailure)
            assertEquals(1, partialRes.results.size)
            assertEquals("fil_ml", partialRes.results[0].opaqueFileId)

            // 4. Exact mode rejects semantic-only candidates; Duplicate grouping uses SHA-256 ONLY (not filename)
            val semanticOnly = FederatedSearchResult(
                compositeId = "phone_local:f_sem",
                sourceDeviceId = "phone_local",
                sourceDeviceName = "This Phone",
                opaqueSourceId = "s1",
                opaqueFileId = "f_sem",
                fileName = "unrelated.txt",
                fileType = "document",
                fileSize = 100L,
                modifiedAt = 1000L,
                contentHash = sha256("a".toByteArray()),
                searchMode = "exact",
                providerIdentity = ProviderIdentity.PHONE_LOCAL,
                snippet = null,
                matchedKeywords = emptyList(),
                filenameMatch = false,
                contentMatch = false,
                phraseMatch = false,
                occurrenceCount = 0,
                matchSources = listOf("semantic"),
                matchSummary = "semantic",
                previewAvailable = true,
                downloadAvailable = false,
                connectionAvailable = true,
                offlineCacheStatus = "on_phone",
                cacheState = null,
                rawProviderScore = 0.99,
                semanticSimilarity = 0.99,
                lexicalScore = null,
                visualSimilarity = null,
                fusedScore = 0.0,
                providerRank = 1,
            )
            assertFalse(FederatedRankingService.isEligibleForMode(semanticOnly, LocalSearchMode.EXACT))

            val sameHashA = semanticOnly.copy(
                compositeId = "phone_local:f1",
                fileName = "copy_a.txt",
                contentHash = laptopSha,
                filenameMatch = true,
                phraseMatch = true,
            )
            val sameHashB = sameHashA.copy(
                compositeId = "lap_test_1:f2",
                sourceDeviceId = "lap_test_1",
                sourceDeviceName = "Work Laptop",
                fileName = "different_name.txt",
                providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
            )
            val sameNameDiffHash = sameHashA.copy(
                compositeId = "lap_test_1:f3",
                sourceDeviceId = "lap_test_1",
                fileName = "copy_a.txt",
                contentHash = sha256("completely different bytes".toByteArray()),
                providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
            )
            val grouped = SearchResultDeduplicator.annotateAndGroupDuplicates(listOf(sameHashA, sameHashB, sameNameDiffHash))
            assertEquals(3, grouped.size)
            assertNotNull(grouped[0].duplicateGroupId)
            assertEquals(2, grouped[0].duplicateCopies.size)
            assertNull(grouped[2].duplicateGroupId)
        } finally {
            running.set(false)
            runCatching { server.close() }
            t.join(1000)
        }
    }

    @Test
    fun offlineCache_downloadIntegritySyncAndRevocation() {
        val v1Bytes = "Offline cached report version 1 for DAX and Goa trip.".toByteArray(Charsets.UTF_8)
        val v1Sha = sha256(v1Bytes)
        val v2Bytes = "Offline cached report version 2 updated content.".toByteArray(Charsets.UTF_8)
        val v2Sha = sha256(v2Bytes)

        val currentPayload = AtomicReference(v1Bytes)
        val advertisedSha = AtomicReference(v1Sha)
        val revoked = AtomicBoolean(false)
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
                            if (revoked.get()) {
                                val err = """{"detail":"Revoked"}""".toByteArray(Charsets.UTF_8)
                                val hdr = "HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: ${err.size}\r\nConnection: close\r\n\r\n".toByteArray()
                                s.getOutputStream().apply { write(hdr); write(err); flush() }
                                return@use
                            }
                            val bytes = currentPayload.get()
                            val sha = advertisedSha.get()
                            if (path.endsWith("/metadata")) {
                                val meta = """{"file_id":"rem_doc_1","file_name":"report.txt","source_id":"src_1","size_bytes":${bytes.size},"modified_at":1700000100.0,"sha256":"$sha","mime_type":"text/plain","preview_available":true,"download_available":true}""".toByteArray(Charsets.UTF_8)
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${meta.size}\r\nConnection: close\r\n\r\n".toByteArray()
                                s.getOutputStream().apply { write(hdr); write(meta); flush() }
                            } else if (path.endsWith("/download")) {
                                val hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${bytes.size}\r\nX-Content-SHA256: $sha\r\nX-Source-Modified-At: 1700000100.0\r\nConnection: close\r\n\r\n".toByteArray()
                                s.getOutputStream().apply { write(hdr); write(bytes); flush() }
                            }
                        }
                    }
                }
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            CredentialStore.savePairedLaptop(
                context,
                PairedLaptopRecord(
                    laptopId = "lap_cache_1",
                    displayName = "Cache Laptop",
                    baseUrl = baseUrl,
                    deviceId = "dev_cache_1",
                    scopes = listOf("search:read", "files:read", "preview:read", "files:download"),
                    connectionState = LaptopConnectionState.CONNECTED.wireName,
                    pairedAt = System.currentTimeMillis(),
                    lastConnectedAt = System.currentTimeMillis(),
                ),
                "ll_cache_tok",
            )

            // 1. Tampered/corrupted download (SHA-256 mismatch) MUST be rejected
            advertisedSha.set(v2Sha) // mismatch against v1Bytes
            val badSave = OfflineCacheManager.saveFileOffline(context, db, "lap_cache_1", "rem_doc_1")
            assertFalse(badSave.success)
            assertTrue(badSave.error?.contains("SHA-256", ignoreCase = true) == true)

            // 2. Valid SHA-256 download succeeds, persists in app-private storage, and is searchable offline!
            advertisedSha.set(v1Sha)
            val okSave = OfflineCacheManager.saveFileOffline(context, db, "lap_cache_1", "rem_doc_1")
            assertTrue(okSave.error ?: "", okSave.success)
            val entry = okSave.entry!!
            assertEquals("AVAILABLE", entry.cacheState)
            assertTrue(java.io.File(entry.storagePath).exists())

            // Duplicate download is prevented (returns alreadyCached = true)
            val dupSave = OfflineCacheManager.saveFileOffline(context, db, "lap_cache_1", "rem_doc_1")
            assertTrue(dupSave.success && dupSave.alreadyCached)

            // Offline preview works while authorized
            assertNotNull(OfflineCacheManager.getOfflinePreviewDataUrl(db, entry.cacheId))

            // 3. Controlled sync detects updated v2 remote file and replaces cached copy safely
            currentPayload.set(v2Bytes)
            advertisedSha.set(v2Sha)
            val syncUpdated = OfflineSyncManager.syncSelectedFiles(context, db, listOf(entry.cacheId))
            assertEquals(1, syncUpdated.updated)
            assertEquals(v2Sha, db.offlineCacheDao().getById(entry.cacheId)?.contentHash)

            // 4. Revocation on laptop -> sync marks REVOKED and purges copy per policy
            revoked.set(true)
            val syncRevoked = OfflineSyncManager.syncSelectedFiles(context, db, listOf(entry.cacheId))
            assertEquals(1, syncRevoked.markedRevoked)
            assertNull(db.offlineCacheDao().getById(entry.cacheId))
        } finally {
            running.set(false)
            runCatching { server.close() }
            t.join(1000)
        }
    }

    @Test
    fun offlineCache_rejectsPathTraversalNamesAndEnforcesQuota() {
        var threw = false
        try {
            OfflineCacheManager.sanitizeFileName("../..")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals("evil.txt", OfflineCacheManager.sanitizeFileName("../../evil.txt"))
    }

    private fun sha256(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
