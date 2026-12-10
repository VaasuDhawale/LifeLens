# 01 — Release Configuration

- `frontend/android/app/build.gradle`: `debuggable false`, `buildConfig = true`, `versionCode 2`, `versionName "1.0.0"`, `minSdkVersion 24`, `targetSdkVersion 35`, `compileSdkVersion 36`.
- `MainActivity.kt`: `WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)` disables WebView remote debugging in release builds.
- `CredentialStore.kt` & `OfflineCacheManager.kt`: Robolectric `jvmFallbackKey` is strictly gated on `Build.FINGERPRINT == "robolectric" || Build.HARDWARE == "robolectric"`; production builds fail closed with `IllegalStateException` if `AndroidKeyStore` is unavailable.
- `ModelManager.kt`, `EmbeddingEngine.kt`, `VisualEmbeddingEngine.kt`: Shared `OnnxSessionLifecycleLock.lock` (`ReentrantLock`) synchronizes inference and mutual session unloading.
