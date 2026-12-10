# 05 — Controlled Synchronization

- **Components:** `OfflineSyncManager.kt` and `OfflineSyncWorker.kt` (WorkManager).
- **Policy:**
  - **Manual sync by default** (`autoSyncEnabled = false`).
  - Optional user-enabled periodic sync (12h WorkManager interval) respects `wifiOnly` (`NetworkType.UNMETERED`), `chargingOnly` (`setRequiresCharging`), and `setRequiresBatteryNotLow(true)`.
  - Never automatically uploads phone files or modifies remote laptop files.
  - Compares remote `sha256` and `modified_at` via `/api/v1/remote/files/{id}/metadata`:
    - `200` unchanged: updates `lastSyncedAt`, keeps `AVAILABLE`.
    - `200` modified: marks `STALE`, preserves previous valid cache until replacement download + SHA-256 check succeeds.
    - `404`: marks `REMOTE_DELETED`.
    - `401` / `403`: marks `ACCESS_REVOKED` (`authorizationState = "REVOKED"`), blocks preview/search, and purges revoked copy when `purgeRevokedOnSync` is enabled.
