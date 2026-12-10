# 06 — Mobile UI & Kotlin Bridge

- **Kotlin Bridge (`LifeLensNativePlugin.kt`):** Added `searchPhone`, `searchAllFiles`, `cancelFederatedSearch`, `getProviderCapabilities`, `getProviderStatus`, `getFederatedSearchStatistics`, `saveFileOffline`, `cancelOfflineDownload`, `listOfflineFiles`, `refreshOfflineFile`, `removeOfflineFile`, `getOfflineCacheStatus`, `setOfflineCacheQuota`, `getSyncStatus`, `updateSyncSettings`, `syncSelectedFiles`, and `getOfflinePreview`.
- **TypeScript (`platform.ts`):** Added `FederatedSearchRequest`, `FederatedSearchResult`, `FederatedProviderStatus`, `FederatedSearchResponse`, `DuplicateCopyInfo`, `OfflineCacheRecord`, `OfflineCacheStatus`, `OfflineSyncStatus`, `OfflineSyncSummary`.
- **Mobile UI (`MobileShell.tsx`):**
  - **Search Tab:** `Phone` / `Laptop` / `All Files` scopes, `Offline only` filter, search cancellation, pagination (`Load more`), `Partial results` / disconnected banners, source badges (`On this phone`, `On laptop`, `Available offline`, `Cached copy`, `Stale copy`), duplicate copy pills, `Keep Available Offline`, `Remove Offline Copy`, `Find Similar`, and `Preview`.
  - **Library Tab:** `Offline Laptop Files` section with `Refresh`, `Sync All`, and `Remove Offline Copy`.
  - **Devices Tab:** Paired laptop state, shared folders, and offline file counts per device.
  - **Settings Tab:** `Offline Cache & Synchronization` controls (quota selector, manual sync, auto-sync toggle, Wi-Fi-only toggle, charging-only toggle).
