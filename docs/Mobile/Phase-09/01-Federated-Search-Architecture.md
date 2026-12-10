# 01 — Federated Search Architecture

- **Coordinator:** `FederatedSearchCoordinator` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/federated/FederatedSearchCoordinator.kt`)
- **Providers:**
  - `PHONE_LOCAL`: Queries Room + `LocalSearchEngine` (`VisualSearchEngine.searchSimilarByIndexedFile` for similar-image queries). Zero network calls; never transmits Phone-scope queries to the laptop.
  - `OFFLINE_CACHE`: Queries explicitly downloaded laptop copies stored in app-private storage (`offline_cached_files` Room table) and indexed locally.
  - `LAPTOP_REMOTE`: Queries paired laptop over `SecureLaptopClient` (`/api/v1/remote/search` or `/api/v1/remote/search/similar` only with explicit `allowRemoteImageUpload` consent).
- **Scopes:**
  - `PHONE`: Phone-local sources only (excludes `offline_cache:*`).
  - `LAPTOP`: Selected paired laptop only; surfaces clear error notice on disconnect and optional `offline_cache` fallback.
  - `ALL`: Executes Phone + Laptop concurrently via bounded 2-thread executor with `remoteTimeoutMs` (`4500ms` default), monotonic `requestSequence` stale-response rejection, `AtomicBoolean` cancellation, and `partialFailure` reporting.
