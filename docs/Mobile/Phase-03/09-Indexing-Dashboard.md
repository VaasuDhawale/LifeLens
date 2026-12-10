# 09 — Indexing Dashboard & Kotlin Bridge

- **Kotlin Bridge (`LifeLensNativePlugin.kt` & `platform.ts`):**
  Added `startIndexing`, `cancelIndexing`, `refreshIndex`, `retryFailedFiles`, `getIndexingStatus`, `getLibraryStatistics`, `getIndexedFiles`, `getIndexingJobs`, `getIndexingErrors`, `getStorageUsage`, `getDatabaseHealth`.
- **Mobile UI (`MobileShell.tsx`):**
  Settings tab now renders the live **Indexing Dashboard** backed by `getLibraryStatistics()` and `getIndexingErrors()` showing discovered/indexed counts, documents/images, duplicate groups, pending/failed/unavailable counts, DB & preview cache sizes, `Refresh Index`, and `Retry Failed`.
