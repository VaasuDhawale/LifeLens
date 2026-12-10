# 04 — Native Bridge (`LifeLensNativePlugin`)

**Plugin Name:** `LifeLensNative` (`frontend/android/app/src/main/java/com/vaasudhawale/lifelens/bridge/LifeLensNativePlugin.kt`)  
**TypeScript Wrapper:** `frontend/src/services/platform.ts` (`fetchNativeCapabilities()`)

## Exposed Method: `getPlatformCapabilities(options)`
- **Input validation:** Reads optional boolean `includeStorageCheck` (defaults to `true`).
- **Returned payload:**
  - `platform`: `"ANDROID_NATIVE"`
  - `androidVersion`: `Build.VERSION.RELEASE`
  - `sdkInt`: `Build.VERSION.SDK_INT`
  - `appVersion`: `PackageInfo.versionName`
  - `nativeEngineAvailable`: `false` (honest Phase-01 state)
  - `localStorageAvailable`: `AppPrivateStorage.isWritable(context)` (`true` when `filesDir/lifelens_index` is writable)
  - `supportedFeatures`: `{ exactSearch: false, keywordSearch: false, semanticSearch: false, hybridSearch: false, visualSearch: false, remoteLaptop: false, localIndexing: false }`

No sensitive device identifiers (IMEI, SSAID, MAC) or unrestricted filesystem paths are exposed.
