package com.vaasudhawale.lifelens.federated

import android.content.Context
import android.net.Uri
import com.vaasudhawale.lifelens.database.LifeLensDatabase
import com.vaasudhawale.lifelens.database.OfflineCachedFileEntity
import com.vaasudhawale.lifelens.embeddings.ModelManager
import com.vaasudhawale.lifelens.networking.CredentialStore
import com.vaasudhawale.lifelens.networking.LaptopConnectionState
import com.vaasudhawale.lifelens.networking.PairedLaptopRecord
import com.vaasudhawale.lifelens.networking.SecureLaptopClient
import com.vaasudhawale.lifelens.search.LocalSearchCandidate
import com.vaasudhawale.lifelens.search.LocalSearchEngine
import com.vaasudhawale.lifelens.search.LocalSearchFilters
import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.LocalSearchRequest
import com.vaasudhawale.lifelens.search.VisualSearchEngine
import com.vaasudhawale.lifelens.storage.AccessStatus
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Unified cross-device search coordinator managing independent Phone Local,
 * Offline Cache, and Laptop Remote providers with bounded concurrent execution,
 * stale-response prevention, mode-aware RRF fusion, and SHA-256 duplicate grouping.
 */
object FederatedSearchCoordinator {
    const val PHONE_DEVICE_ID = "phone_local"
    const val PHONE_DEVICE_NAME = "This Phone"

    private val executor = Executors.newFixedThreadPool(2)
    private val requestSequence = AtomicLong(0L)
    private val activeCancellation = AtomicBoolean(false)

    @Volatile
    private var totalQueriesCount: Long = 0L
    @Volatile
    private var lastPhoneLatencyMs: Long = 0L
    @Volatile
    private var lastLaptopLatencyMs: Long = 0L
    @Volatile
    private var lastFusionLatencyMs: Long = 0L
    @Volatile
    private var lastTotalLatencyMs: Long = 0L
    @Volatile
    private var lastPartialFailureCount: Long = 0L

    fun cancelActiveSearch() {
        requestSequence.incrementAndGet()
        activeCancellation.set(true)
    }

    fun getStatistics(): FederatedSearchStatistics = FederatedSearchStatistics(
        totalQueries = totalQueriesCount,
        lastPhoneLatencyMs = lastPhoneLatencyMs,
        lastLaptopLatencyMs = lastLaptopLatencyMs,
        lastFusionLatencyMs = lastFusionLatencyMs,
        lastTotalLatencyMs = lastTotalLatencyMs,
        lastPartialFailureCount = lastPartialFailureCount,
    )

    fun getProviderCapabilities(context: Context, db: LifeLensDatabase): FederatedProviderCapabilities {
        val phoneFiles = db.fileDao().countAll()
        val paired = CredentialStore.listPairedLaptops(context)
        val connected = paired.count { it.connectionState == LaptopConnectionState.CONNECTED.wireName }
        val cachedCount = db.offlineCacheDao().listAll().count { it.authorizationState == "AUTHORIZED" }
        val textModelReady = runCatching { ModelManager.getInstalledState(context).let { it.installed && it.compatible } }.getOrDefault(false)
        val visualModelReady = runCatching { ModelManager.getVisualInstalledState(context).let { it.installed && it.compatible } }.getOrDefault(false)
        return FederatedProviderCapabilities(
            phoneAvailable = true,
            phoneIndexedFiles = phoneFiles,
            laptopPairedCount = paired.size,
            laptopConnectedCount = connected,
            offlineCachedCount = cachedCount,
            supportsExact = true,
            supportsKeyword = true,
            supportsSemantic = textModelReady || connected > 0,
            supportsHybrid = true,
            supportsVisualText = visualModelReady || connected > 0,
            supportsVisualImage = visualModelReady || connected > 0,
        )
    }

    fun getProviderStatus(context: Context, db: LifeLensDatabase): List<FederatedProviderStatus> {
        val statuses = mutableListOf(
            FederatedProviderStatus(
                providerIdentity = ProviderIdentity.PHONE_LOCAL,
                deviceId = PHONE_DEVICE_ID,
                deviceName = PHONE_DEVICE_NAME,
                available = true,
                connectionState = "online",
                latencyMs = lastPhoneLatencyMs,
                resultCount = db.fileDao().countAll(),
            ),
        )
        val cached = db.offlineCacheDao().listAll().count { it.authorizationState == "AUTHORIZED" }
        statuses.add(
            FederatedProviderStatus(
                providerIdentity = ProviderIdentity.OFFLINE_CACHE,
                deviceId = "offline_cache",
                deviceName = "Offline Cache",
                available = cached > 0,
                connectionState = if (cached > 0) "available" else "empty",
                latencyMs = 0L,
                resultCount = cached,
            ),
        )
        for (lap in CredentialStore.listPairedLaptops(context)) {
            statuses.add(
                FederatedProviderStatus(
                    providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
                    deviceId = lap.laptopId,
                    deviceName = lap.displayName,
                    available = lap.connectionState == LaptopConnectionState.CONNECTED.wireName,
                    connectionState = lap.connectionState,
                    latencyMs = lastLaptopLatencyMs,
                    resultCount = db.offlineCacheDao().countForLaptop(lap.laptopId),
                ),
            )
        }
        return statuses
    }

    fun search(
        context: Context,
        db: LifeLensDatabase,
        request: FederatedSearchRequest,
        cancellation: AtomicBoolean = AtomicBoolean(false),
    ): FederatedSearchResponse {
        val startNs = System.nanoTime()
        val reqId = requestSequence.incrementAndGet()
        activeCancellation.set(false)
        totalQueriesCount++

        val combinedCancel = AtomicBoolean(false)
        fun isCancelled(): Boolean = cancellation.get() || activeCancellation.get() || requestSequence.get() != reqId

        val safeLimit = request.limit.coerceIn(1, 100)
        val safeOffset = request.offset.coerceAtLeast(0)
        val cachedByLocalFileId = db.offlineCacheDao().listAll().associateBy { it.localFileId }
        val cachedByRemoteId = db.offlineCacheDao().listAll().associateBy { "${it.laptopId}:${it.remoteFileId}" }

        val targetLaptop = resolveTargetLaptop(context, request.laptopId)
        val providerStatuses = mutableListOf<FederatedProviderStatus>()
        val candidatesByProvider = LinkedHashMap<ProviderIdentity, List<FederatedSearchResult>>()

        val runPhone = (request.scope == SearchScope.PHONE || request.scope == SearchScope.ALL) &&
            (request.filters.deviceIds.isEmpty() || PHONE_DEVICE_ID in request.filters.deviceIds)
        val runLaptop = (request.scope == SearchScope.LAPTOP || request.scope == SearchScope.ALL) &&
            !request.filters.offlineOnly &&
            (request.filters.deviceIds.isEmpty() || (targetLaptop != null && targetLaptop.laptopId in request.filters.deviceIds))

        val phoneFuture = if (runPhone) {
            executor.submit(
                Callable {
                    val t0 = System.nanoTime()
                    val list = queryLocalProvider(context, db, request, cachedByLocalFileId, combinedCancel)
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    lastPhoneLatencyMs = ms
                    list to ms
                },
            )
        } else {
            null
        }

        val laptopFuture = if (runLaptop) {
            executor.submit(
                Callable {
                    val t0 = System.nanoTime()
                    val res = queryLaptopProvider(context, db, targetLaptop, request, cachedByRemoteId, combinedCancel)
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    lastLaptopLatencyMs = ms
                    res to ms
                },
            )
        } else {
            null
        }

        var partialFailure = false
        var laptopFailed = false
        var laptopError: String? = null

        if (phoneFuture != null) {
            try {
                val (phoneItems, phoneMs) = phoneFuture.get(8_000L, TimeUnit.MILLISECONDS)
                val purePhone = phoneItems.filter { it.providerIdentity == ProviderIdentity.PHONE_LOCAL }
                val offlineCached = phoneItems.filter { it.providerIdentity == ProviderIdentity.OFFLINE_CACHE }
                if (purePhone.isNotEmpty()) {
                    candidatesByProvider[ProviderIdentity.PHONE_LOCAL] = purePhone
                }
                if (offlineCached.isNotEmpty()) {
                    candidatesByProvider[ProviderIdentity.OFFLINE_CACHE] = offlineCached
                }
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.PHONE_LOCAL,
                        deviceId = PHONE_DEVICE_ID,
                        deviceName = PHONE_DEVICE_NAME,
                        available = true,
                        connectionState = "online",
                        latencyMs = phoneMs,
                        resultCount = purePhone.size,
                    ),
                )
            } catch (exc: Exception) {
                partialFailure = true
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.PHONE_LOCAL,
                        deviceId = PHONE_DEVICE_ID,
                        deviceName = PHONE_DEVICE_NAME,
                        available = false,
                        connectionState = "error",
                        latencyMs = 0L,
                        resultCount = 0,
                        error = exc.message ?: "Phone search failed",
                    ),
                )
            }
        }

        if (laptopFuture != null) {
            try {
                val (laptopRes, laptopMs) = laptopFuture.get(request.remoteTimeoutMs.coerceIn(500L, 15_000L), TimeUnit.MILLISECONDS)
                val (items, err, state) = laptopRes
                if (err != null) {
                    partialFailure = true
                    laptopFailed = true
                    laptopError = err
                } else if (items.isNotEmpty()) {
                    candidatesByProvider[ProviderIdentity.LAPTOP_REMOTE] = items
                }
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
                        deviceId = targetLaptop?.laptopId ?: "laptop",
                        deviceName = targetLaptop?.displayName ?: "Laptop",
                        available = err == null,
                        connectionState = state,
                        latencyMs = laptopMs,
                        resultCount = items.size,
                        error = err,
                    ),
                )
            } catch (_: TimeoutException) {
                laptopFuture.cancel(true)
                combinedCancel.set(true)
                partialFailure = true
                laptopFailed = true
                laptopError = "Laptop search timed out after ${request.remoteTimeoutMs}ms."
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
                        deviceId = targetLaptop?.laptopId ?: "laptop",
                        deviceName = targetLaptop?.displayName ?: "Laptop",
                        available = false,
                        connectionState = LaptopConnectionState.SERVER_UNAVAILABLE.wireName,
                        latencyMs = request.remoteTimeoutMs,
                        resultCount = 0,
                        error = laptopError,
                    ),
                )
            } catch (exc: Exception) {
                partialFailure = true
                laptopFailed = true
                laptopError = exc.message ?: "Laptop search error."
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
                        deviceId = targetLaptop?.laptopId ?: "laptop",
                        deviceName = targetLaptop?.displayName ?: "Laptop",
                        available = false,
                        connectionState = LaptopConnectionState.SERVER_UNAVAILABLE.wireName,
                        latencyMs = 0L,
                        resultCount = 0,
                        error = laptopError,
                    ),
                )
            }
        } else if (request.scope == SearchScope.LAPTOP && request.filters.offlineOnly) {
            // Explicit offline-only filter on Laptop scope -> query cached laptop copies only
            val cachedItems = queryOfflineCacheOnly(context, db, request, cachedByLocalFileId, combinedCancel)
            if (cachedItems.isNotEmpty()) {
                candidatesByProvider[ProviderIdentity.OFFLINE_CACHE] = cachedItems
            }
            providerStatuses.add(
                FederatedProviderStatus(
                    providerIdentity = ProviderIdentity.OFFLINE_CACHE,
                    deviceId = "offline_cache",
                    deviceName = "Offline Cached Copies",
                    available = true,
                    connectionState = "offline_cache",
                    latencyMs = 0L,
                    resultCount = cachedItems.size,
                ),
            )
        }

        // If Laptop scope failed/disconnected and offline cache fallback is allowed, surface cached copies labeled clearly
        if (request.scope == SearchScope.LAPTOP && laptopFailed && request.includeCachedOnLaptopOffline) {
            val cachedItems = queryOfflineCacheOnly(context, db, request, cachedByLocalFileId, combinedCancel)
            if (cachedItems.isNotEmpty()) {
                candidatesByProvider[ProviderIdentity.OFFLINE_CACHE] = cachedItems
                providerStatuses.add(
                    FederatedProviderStatus(
                        providerIdentity = ProviderIdentity.OFFLINE_CACHE,
                        deviceId = "offline_cache",
                        deviceName = "Offline Cached Copies",
                        available = true,
                        connectionState = "offline_fallback",
                        latencyMs = 0L,
                        resultCount = cachedItems.size,
                    ),
                )
            }
        }

        if (isCancelled()) {
            return FederatedSearchResponse(
                requestId = reqId,
                query = request.query,
                scope = request.scope,
                mode = request.mode,
                results = emptyList(),
                total = 0,
                offset = safeOffset,
                limit = safeLimit,
                partialFailure = partialFailure,
                providerStatuses = providerStatuses,
                cancelled = cancellation.get() || activeCancellation.get(),
                stale = requestSequence.get() != reqId,
                elapsedMs = (System.nanoTime() - startNs) / 1_000_000L,
            )
        }

        val fusionStart = System.nanoTime()
        val filteredByProvider = candidatesByProvider.mapValues { (_, list) ->
            applyFederatedFilters(list, request.filters)
        }
        val fused = FederatedRankingService.fuseAndRank(filteredByProvider, request.mode, request.sort)
        val deduplicated = SearchResultDeduplicator.annotateAndGroupDuplicates(fused)
        lastFusionLatencyMs = (System.nanoTime() - fusionStart) / 1_000_000L

        if (partialFailure) lastPartialFailureCount++
        val total = deduplicated.size
        val paged = if (safeOffset < total) {
            deduplicated.subList(safeOffset, minOf(safeOffset + safeLimit, total))
        } else {
            emptyList()
        }
        val totalMs = (System.nanoTime() - startNs) / 1_000_000L
        lastTotalLatencyMs = totalMs

        val notice = when {
            request.scope == SearchScope.LAPTOP && laptopError != null ->
                "Laptop unavailable: $laptopError"
            request.scope == SearchScope.ALL && laptopError != null ->
                "Showing Phone results only ($laptopError)"
            else -> null
        }

        return FederatedSearchResponse(
            requestId = reqId,
            query = request.query,
            scope = request.scope,
            mode = request.mode,
            results = paged,
            total = total,
            offset = safeOffset,
            limit = safeLimit,
            partialFailure = partialFailure,
            providerStatuses = providerStatuses,
            cancelled = false,
            stale = requestSequence.get() != reqId,
            elapsedMs = totalMs,
            notice = notice,
        )
    }

    private fun resolveTargetLaptop(context: Context, laptopId: String?): PairedLaptopRecord? {
        val paired = CredentialStore.listPairedLaptops(context)
        if (paired.isEmpty()) return null
        if (!laptopId.isNullOrBlank()) {
            return paired.firstOrNull { it.laptopId == laptopId }
        }
        return paired.firstOrNull { it.connectionState == LaptopConnectionState.CONNECTED.wireName }
            ?: paired.first()
    }

    private fun queryLocalProvider(
        context: Context,
        db: LifeLensDatabase,
        request: FederatedSearchRequest,
        cachedByLocalFileId: Map<String, OfflineCachedFileEntity>,
        cancellation: AtomicBoolean,
    ): List<FederatedSearchResult> {
        val candidates: List<LocalSearchCandidate> = if (!request.referenceImageFileId.isNullOrBlank()) {
            val res = VisualSearchEngine.searchSimilarByIndexedFile(
                context = context,
                db = db,
                fileId = request.referenceImageFileId,
                threshold = request.threshold,
                topK = 50,
                cancellation = cancellation,
            )
            res.candidates
        } else {
            val localReq = LocalSearchRequest(
                query = request.query,
                mode = request.mode,
                threshold = request.threshold,
                limit = 100,
                offset = 0,
                sort = request.sort,
                caseSensitive = request.caseSensitive,
                filters = LocalSearchFilters(
                    fileTypes = request.filters.fileTypes,
                    sourceId = request.filters.sourceIds.firstOrNull(),
                    modifiedAfter = request.filters.modifiedAfter,
                    modifiedBefore = request.filters.modifiedBefore,
                ),
            )
            LocalSearchEngine.search(db, localReq, cancellation, context).results
        }

        return candidates.mapNotNull { candidate ->
            val file = candidate.file
            val cachedEntry = cachedByLocalFileId[file.fileId]
            val isOfflineCache = cachedEntry != null || file.sourceId.startsWith("offline_cache:")
            if (isOfflineCache && cachedEntry?.authorizationState == "REVOKED") {
                return@mapNotNull null
            }
            if (request.filters.offlineOnly && !isOfflineCache) {
                return@mapNotNull null
            }
            if (request.scope == SearchScope.PHONE && isOfflineCache) {
                // Keep pure Phone Local separate from Laptop cached copies unless ALL or offlineOnly
                return@mapNotNull null
            }
            val providerId = if (isOfflineCache) ProviderIdentity.OFFLINE_CACHE else ProviderIdentity.PHONE_LOCAL
            val deviceId = if (isOfflineCache) (cachedEntry?.laptopId ?: "offline_cache") else PHONE_DEVICE_ID
            val deviceName = if (isOfflineCache) {
                "${cachedEntry?.laptopName ?: "Laptop"} (Offline Copy)"
            } else {
                PHONE_DEVICE_NAME
            }
            val matchSources = buildList {
                if (candidate.filenameMatch) add("filename")
                if (candidate.phraseMatch) add("exact")
                if (candidate.lexicalScore != null) add("keyword")
                if (candidate.semanticSimilarity != null) add("semantic")
                if (candidate.visualSimilarity != null) add("visual")
            }
            FederatedSearchResult(
                compositeId = "$deviceId:${file.fileId}",
                sourceDeviceId = deviceId,
                sourceDeviceName = deviceName,
                opaqueSourceId = file.sourceId,
                opaqueFileId = file.fileId,
                fileName = file.displayName,
                fileType = inferCategory(file.mimeType, file.extension),
                fileSize = file.sizeBytes,
                modifiedAt = file.modifiedAt,
                contentHash = file.contentHash,
                searchMode = request.mode.wireName,
                providerIdentity = providerId,
                snippet = candidate.snippet,
                matchedKeywords = candidate.matchedKeywords,
                filenameMatch = candidate.filenameMatch,
                contentMatch = candidate.contentMatch,
                phraseMatch = candidate.phraseMatch,
                occurrenceCount = candidate.occurrenceCount,
                matchSources = matchSources,
                matchSummary = candidate.snippet ?: "${request.mode.wireName} match on $deviceName",
                previewAvailable = true,
                downloadAvailable = false,
                connectionAvailable = true,
                offlineCacheStatus = if (isOfflineCache) {
                    if (cachedEntry?.cacheState == "STALE") "stale_copy" else "cached_copy"
                } else {
                    "on_phone"
                },
                cacheState = cachedEntry?.cacheState,
                rawProviderScore = candidate.score,
                semanticSimilarity = candidate.semanticSimilarity,
                lexicalScore = candidate.lexicalScore,
                visualSimilarity = candidate.visualSimilarity,
                fusedScore = candidate.score,
                providerRank = 0,
            )
        }
    }

    private fun queryOfflineCacheOnly(
        context: Context,
        db: LifeLensDatabase,
        request: FederatedSearchRequest,
        cachedByLocalFileId: Map<String, OfflineCachedFileEntity>,
        cancellation: AtomicBoolean,
    ): List<FederatedSearchResult> {
        return queryLocalProvider(
            context,
            db,
            request.copy(filters = request.filters.copy(offlineOnly = true)),
            cachedByLocalFileId,
            cancellation,
        ).filter { it.providerIdentity == ProviderIdentity.OFFLINE_CACHE }
    }

    private fun queryLaptopProvider(
        context: Context,
        db: LifeLensDatabase,
        laptop: PairedLaptopRecord?,
        request: FederatedSearchRequest,
        cachedByRemoteId: Map<String, OfflineCachedFileEntity>,
        cancellation: AtomicBoolean,
    ): Triple<List<FederatedSearchResult>, String?, String> {
        if (laptop == null) {
            return Triple(emptyList(), "No paired laptop configured.", "unpaired")
        }
        val res = if (!request.referenceImageFileId.isNullOrBlank()) {
            if (!request.allowRemoteImageUpload) {
                return Triple(
                    emptyList(),
                    "Explicit consent is required before sending a reference image to the laptop.",
                    laptop.connectionState,
                )
            }
            val refFile = db.fileDao().getById(request.referenceImageFileId)
                ?: return Triple(emptyList(), "Reference image not found.", laptop.connectionState)
            val uri = runCatching { Uri.parse(refFile.uriString) }.getOrNull()
                ?: return Triple(emptyList(), "Invalid reference image URI.", laptop.connectionState)
            val imgBytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8 * 1024)
                    var total = 0
                    while (!cancellation.get()) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        total += r
                        if (total > 10 * 1024 * 1024) break
                        out.write(buf, 0, r)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
            if (imgBytes == null || imgBytes.isEmpty()) {
                return Triple(emptyList(), "Unable to read reference image.", laptop.connectionState)
            }
            SecureLaptopClient.searchLaptopSimilarImage(
                context = context,
                laptopId = laptop.laptopId,
                imageBytes = imgBytes,
                fileName = refFile.displayName,
                limit = 50,
                threshold = request.threshold,
                cancellation = cancellation,
                readTimeoutMs = request.remoteTimeoutMs.toInt().coerceIn(500, 15_000),
            )
        } else {
            SecureLaptopClient.searchLaptop(
                context = context,
                laptopId = laptop.laptopId,
                query = request.query,
                mode = request.mode.wireName,
                limit = 50,
                offset = 0,
                threshold = request.threshold,
                sourceId = request.filters.sourceIds.firstOrNull(),
                cancellation = cancellation,
                readTimeoutMs = request.remoteTimeoutMs.toInt().coerceIn(500, 15_000),
            )
        }

        if (res.statusCode == 401 || res.statusCode == 403) {
            db.offlineCacheDao().updateAuthorizationForLaptop(
                laptopId = laptop.laptopId,
                state = "ACCESS_REVOKED",
                authState = "REVOKED",
                error = "Laptop access revoked (HTTP ${res.statusCode})",
            )
            return Triple(
                emptyList(),
                "Laptop access revoked or disabled (HTTP ${res.statusCode}).",
                LaptopConnectionState.ACCESS_REVOKED.wireName,
            )
        }
        if (res.statusCode !in 200..299) {
            return Triple(
                emptyList(),
                res.error ?: "Laptop returned HTTP ${res.statusCode}.",
                LaptopConnectionState.SERVER_UNAVAILABLE.wireName,
            )
        }

        val json = res.asJson()
            ?: return Triple(emptyList(), "Invalid JSON from laptop.", LaptopConnectionState.SERVER_UNAVAILABLE.wireName)
        val arr = json.optJSONArray("results")
            ?: return Triple(emptyList(), null, LaptopConnectionState.CONNECTED.wireName)

        val out = ArrayList<FederatedSearchResult>(arr.length())
        val queryNorm = request.query.trim().lowercase()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val remoteFileId = obj.optString("file_id")
            if (remoteFileId.isBlank()) continue
            val fileName = obj.optString("file_name")
            val snippet = obj.optString("snippet").takeIf { it.isNotBlank() && it != "null" }
            val matchSourcesArr = obj.optJSONArray("match_sources")
            val matchSources = buildList {
                if (matchSourcesArr != null) {
                    for (j in 0 until matchSourcesArr.length()) {
                        val s = matchSourcesArr.optString(j)
                        if (s.isNotBlank()) add(s)
                    }
                }
            }
            val cached = cachedByRemoteId["${laptop.laptopId}:$remoteFileId"]
            val modifiedSec = if (obj.has("modified_at") && !obj.isNull("modified_at")) obj.optDouble("modified_at", 0.0) else 0.0
            val modifiedMs = if (modifiedSec > 0.0) (modifiedSec * 1000.0).toLong() else null
            val fileSize = if (obj.has("size_bytes") && !obj.isNull("size_bytes")) obj.optLong("size_bytes", -1L).takeIf { it >= 0L } else null
            val contentSha = obj.optString("content_sha256").takeIf { it.isNotBlank() && it != "null" }
            val sourceId = obj.optString("source_id").takeIf { it.isNotBlank() && it != "null" }
            val filenameMatch = fileName.lowercase().contains(queryNorm)
            val phraseMatch = (snippet?.lowercase()?.contains(queryNorm) == true) || filenameMatch || "exact" in matchSources
            val score = obj.optDouble("score", 0.0)

            out.add(
                FederatedSearchResult(
                    compositeId = "${laptop.laptopId}:$remoteFileId",
                    sourceDeviceId = laptop.laptopId,
                    sourceDeviceName = laptop.displayName,
                    opaqueSourceId = sourceId,
                    opaqueFileId = remoteFileId,
                    fileName = fileName,
                    fileType = obj.optString("file_type", "file"),
                    fileSize = fileSize,
                    modifiedAt = modifiedMs,
                    contentHash = contentSha,
                    searchMode = request.mode.wireName,
                    providerIdentity = ProviderIdentity.LAPTOP_REMOTE,
                    snippet = snippet,
                    matchedKeywords = emptyList(),
                    filenameMatch = filenameMatch,
                    contentMatch = snippet != null,
                    phraseMatch = phraseMatch,
                    occurrenceCount = if (phraseMatch || "keyword" in matchSources || "exact" in matchSources) 1 else 0,
                    matchSources = matchSources,
                    matchSummary = snippet ?: "${request.mode.wireName} match on ${laptop.displayName}",
                    previewAvailable = obj.optBoolean("preview_available", obj.has("preview_path") && !obj.isNull("preview_path")),
                    downloadAvailable = obj.optBoolean("download_available", true),
                    connectionAvailable = true,
                    offlineCacheStatus = when {
                        cached == null -> "remote_only"
                        cached.cacheState == "STALE" -> "stale_copy"
                        else -> "available_offline"
                    },
                    cacheState = cached?.cacheState,
                    rawProviderScore = score,
                    semanticSimilarity = if ("semantic" in matchSources) score else null,
                    lexicalScore = if ("keyword" in matchSources || "exact" in matchSources) score else null,
                    visualSimilarity = if ("visual" in matchSources) score else null,
                    fusedScore = score,
                    providerRank = i + 1,
                ),
            )
        }
        return Triple(out, null, LaptopConnectionState.CONNECTED.wireName)
    }

    private fun applyFederatedFilters(
        items: List<FederatedSearchResult>,
        filters: FederatedSearchFilters,
    ): List<FederatedSearchResult> {
        return items.filter { item ->
            if (filters.deviceIds.isNotEmpty() && item.sourceDeviceId !in filters.deviceIds) return@filter false
            if (filters.sourceIds.isNotEmpty() && item.opaqueSourceId != null && item.opaqueSourceId !in filters.sourceIds) return@filter false
            if (filters.fileTypes.isNotEmpty() && "all" !in filters.fileTypes) {
                val ft = item.fileType.lowercase()
                val ext = item.fileName.substringAfterLast('.', "").lowercase()
                val matches = filters.fileTypes.any { f ->
                    val fl = f.lowercase()
                    fl == ft || fl == ext ||
                        (fl in setOf("photo", "photos", "image", "images") && ft == "image") ||
                        (fl in setOf("document", "documents") && ft in setOf("pdf", "text", "document", "docx"))
                }
                if (!matches) return@filter false
            }
            if (filters.offlineOnly && item.providerIdentity == ProviderIdentity.LAPTOP_REMOTE) return@filter false
            if (filters.modifiedAfter != null && (item.modifiedAt ?: 0L) < filters.modifiedAfter) return@filter false
            if (filters.modifiedBefore != null && (item.modifiedAt ?: Long.MAX_VALUE) > filters.modifiedBefore) return@filter false
            true
        }
    }

    private fun inferCategory(mime: String, ext: String): String {
        val m = mime.lowercase()
        val e = ext.lowercase()
        return when {
            m.startsWith("image/") || e in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif") -> "image"
            e == "pdf" || m == "application/pdf" -> "pdf"
            e in setOf("txt", "md", "markdown", "csv", "json", "log", "docx", "pptx", "xlsx") || m.startsWith("text/") -> "document"
            else -> "file"
        }
    }
}
