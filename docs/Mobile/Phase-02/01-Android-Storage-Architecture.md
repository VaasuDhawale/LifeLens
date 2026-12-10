# 01 — Android Storage Architecture

**Workspace:** `P:\New project 2` (`main` at `d22d397`)

## Modular Kotlin Package Structure (`com.vaasudhawale.lifelens`)
- **`storage/`**:
  - `AppPrivateStorage.kt`: App-private `filesDir/lifelens_index` and `cacheDir/lifelens_previews` management.
  - `SourceModels.kt`: `SourceCategory`, `PermissionStatus`, `ScanStatus`, `AccessStatus`, `FileSupportClassifier`, `SourceRecord`, `DiscoveredFileRecord`.
  - `SourceRegistry.kt`: Thread-safe atomic JSON persistence (`sources_registry.json`) with duplicate source detection, opaque `src_`/`fil_` IDs, and paginated file listing.
  - `SecureStreamReader.kt`: Authorized `ContentResolver` streaming reader with 50 MB size cap, cancellation, and structured error handling.
- **`permissions/`**: `PermissionManager.kt` (`takePersistableUriPermission`, revocation checks, reference-counted release, API-level photo permissions).
- **`documents/`**: `DocumentScanner.kt` (SAF metadata inspection + bounded recursive `DocumentsContract` tree scanner).
- **`media/`**: `ImageDecoderCompat.kt` (decompression-bomb-safe `BitmapFactory` subsampling) & `PhotoLibraryScanner.kt` (Photo Picker + MediaStore paginated scanner without EXIF GPS).
- **`previews/`**: `PreviewManager.kt` (LRU/TTL app-private preview cache for thumbnails, images, text, and PDF first-page rendering).
- **`bridge/`**: `LifeLensNativePlugin.kt` (Capacitor bridge with input validation and lifecycle-safe activity/permission callbacks).
