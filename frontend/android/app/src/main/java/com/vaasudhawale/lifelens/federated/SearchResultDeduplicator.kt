package com.vaasudhawale.lifelens.federated

/**
 * Groups identical content across Phone, Laptop, and Offline Cache using ONLY verified
 * SHA-256 content hashes (never filenames alone), while preserving independent identities
 * and authorization boundaries.
 */
object SearchResultDeduplicator {

    fun annotateAndGroupDuplicates(rankedResults: List<FederatedSearchResult>): List<FederatedSearchResult> {
        if (rankedResults.isEmpty()) return emptyList()

        val hashGroups = LinkedHashMap<String, MutableList<FederatedSearchResult>>()
        for (item in rankedResults) {
            val hash = item.contentHash?.trim()?.lowercase()
            if (!hash.isNullOrBlank() && hash.length >= 32) {
                hashGroups.getOrPut(hash) { mutableListOf() }.add(item)
            }
        }

        // Collapse only when the exact same compositeId appears, or keep distinct copies
        // while annotating duplicateCopies across devices/cache without hiding authorization.
        val seenCompositeIds = HashSet<String>()
        val output = ArrayList<FederatedSearchResult>(rankedResults.size)

        for (item in rankedResults) {
            if (!seenCompositeIds.add(item.compositeId)) continue
            val cleanHash = item.contentHash?.trim()?.lowercase()?.takeIf { it.length >= 32 }
            val group = if (cleanHash != null) hashGroups[cleanHash] else null
            if (cleanHash != null && group != null && group.size > 1) {
                val copies = group
                    .distinctBy { it.compositeId }
                    .map { copy ->
                        DuplicateCopyInfo(
                            compositeId = copy.compositeId,
                            sourceDeviceId = copy.sourceDeviceId,
                            sourceDeviceName = copy.sourceDeviceName,
                            opaqueFileId = copy.opaqueFileId,
                            fileName = copy.fileName,
                            providerIdentity = copy.providerIdentity,
                            offlineCacheStatus = copy.offlineCacheStatus,
                            authorized = copy.connectionAvailable || copy.providerIdentity != ProviderIdentity.LAPTOP_REMOTE,
                        )
                    }
                output.add(
                    item.copy(
                        duplicateGroupId = "sha256:${cleanHash.take(16)}",
                        duplicateCopies = copies,
                    ),
                )
            } else {
                output.add(item)
            }
        }

        return output
    }
}
