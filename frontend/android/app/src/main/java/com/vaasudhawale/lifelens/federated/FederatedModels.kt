package com.vaasudhawale.lifelens.federated

import com.vaasudhawale.lifelens.search.LocalSearchMode
import com.vaasudhawale.lifelens.search.SearchSortOrder

enum class SearchScope(val wireName: String) {
    PHONE("phone"),
    LAPTOP("laptop"),
    ALL("all"),
    ;

    companion object {
        fun fromWire(raw: String?): SearchScope = when (raw?.trim()?.lowercase()) {
            "laptop" -> LAPTOP
            "all", "all_files" -> ALL
            else -> PHONE
        }
    }
}

enum class ProviderIdentity(val wireName: String) {
    PHONE_LOCAL("phone_local"),
    OFFLINE_CACHE("offline_cache"),
    LAPTOP_REMOTE("laptop_remote"),
}

data class FederatedSearchFilters(
    val deviceIds: Set<String> = emptySet(),
    val fileTypes: Set<String> = emptySet(),
    val sourceIds: Set<String> = emptySet(),
    val offlineOnly: Boolean = false,
    val modifiedAfter: Long? = null,
    val modifiedBefore: Long? = null,
)

data class FederatedSearchRequest(
    val query: String,
    val scope: SearchScope = SearchScope.PHONE,
    val mode: LocalSearchMode = LocalSearchMode.HYBRID,
    val limit: Int = 24,
    val offset: Int = 0,
    val threshold: Double = 0.25,
    val sort: SearchSortOrder = SearchSortOrder.RELEVANCE,
    val caseSensitive: Boolean = false,
    val laptopId: String? = null,
    val includeCachedOnLaptopOffline: Boolean = true,
    val remoteTimeoutMs: Long = 4_500L,
    val allowRemoteImageUpload: Boolean = false,
    val referenceImageFileId: String? = null,
    val filters: FederatedSearchFilters = FederatedSearchFilters(),
)

data class DuplicateCopyInfo(
    val compositeId: String,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val opaqueFileId: String,
    val fileName: String,
    val providerIdentity: ProviderIdentity,
    val offlineCacheStatus: String,
    val authorized: Boolean,
)

data class FederatedSearchResult(
    val compositeId: String,
    val sourceDeviceId: String,
    val sourceDeviceName: String,
    val opaqueSourceId: String?,
    val opaqueFileId: String,
    val fileName: String,
    val fileType: String,
    val fileSize: Long?,
    val modifiedAt: Long?,
    val contentHash: String?,
    val searchMode: String,
    val providerIdentity: ProviderIdentity,
    val snippet: String?,
    val matchedKeywords: List<String>,
    val filenameMatch: Boolean,
    val contentMatch: Boolean,
    val phraseMatch: Boolean,
    val occurrenceCount: Int,
    val matchSources: List<String>,
    val matchSummary: String,
    val previewAvailable: Boolean,
    val downloadAvailable: Boolean,
    val connectionAvailable: Boolean,
    val offlineCacheStatus: String,
    val cacheState: String?,
    val rawProviderScore: Double,
    val semanticSimilarity: Double?,
    val lexicalScore: Double?,
    val visualSimilarity: Double?,
    val fusedScore: Double,
    val providerRank: Int,
    val duplicateGroupId: String? = null,
    val duplicateCopies: List<DuplicateCopyInfo> = emptyList(),
)

data class FederatedProviderStatus(
    val providerIdentity: ProviderIdentity,
    val deviceId: String,
    val deviceName: String,
    val available: Boolean,
    val connectionState: String,
    val latencyMs: Long,
    val resultCount: Int,
    val error: String? = null,
)

data class FederatedProviderCapabilities(
    val phoneAvailable: Boolean,
    val phoneIndexedFiles: Int,
    val laptopPairedCount: Int,
    val laptopConnectedCount: Int,
    val offlineCachedCount: Int,
    val supportsExact: Boolean = true,
    val supportsKeyword: Boolean = true,
    val supportsSemantic: Boolean,
    val supportsHybrid: Boolean,
    val supportsVisualText: Boolean,
    val supportsVisualImage: Boolean,
)

data class FederatedSearchResponse(
    val requestId: Long,
    val query: String,
    val scope: SearchScope,
    val mode: LocalSearchMode,
    val results: List<FederatedSearchResult>,
    val total: Int,
    val offset: Int,
    val limit: Int,
    val partialFailure: Boolean,
    val providerStatuses: List<FederatedProviderStatus>,
    val cancelled: Boolean = false,
    val stale: Boolean = false,
    val elapsedMs: Long = 0L,
    val notice: String? = null,
)

data class FederatedSearchStatistics(
    val totalQueries: Long,
    val lastPhoneLatencyMs: Long,
    val lastLaptopLatencyMs: Long,
    val lastFusionLatencyMs: Long,
    val lastTotalLatencyMs: Long,
    val lastPartialFailureCount: Long,
)
