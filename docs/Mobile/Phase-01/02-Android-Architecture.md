# 02 — Android Architecture

## Platform Modes
1. **`DESKTOP_WEB`**: Existing React + Vite dashboard (`frontend/src/pages/Home.tsx`) communicating with the local FastAPI backend on `127.0.0.1:8000`.
2. **`ANDROID_NATIVE`**: Capacitor 6 Android shell (`frontend/src/components/MobileShell.tsx`) communicating with native Kotlin plugins via `frontend/src/services/platform.ts`.
   - `useBackendStatus` short-circuits when `isAndroidNative()` is true so Android **never** polls `localhost:8000`.

## Native Kotlin Package Structure (`com.vaasudhawale.lifelens`)
- **`MainActivity.kt`**: Extends `BridgeActivity`, registers `LifeLensNativePlugin`, applies `#050505` status/navigation bars, and applies `WebViewSecurityConfig`.
- **`bridge/LifeLensNativePlugin.kt`**: Capacitor plugin (`LifeLensNative`) exposing `getPlatformCapabilities()`.
- **`storage/AppPrivateStorage.kt`**: App-private `filesDir/lifelens_index` storage helper.
- **`security/WebViewSecurityConfig.kt`**: Hardens WebView settings (no file/content/mixed-content access, no geolocation).

Future Phase 02+ packages (`database`, `indexing`, `extraction`, `embeddings`, `vectorsearch`, `search`, `ocr`, `networking`) are deferred until their implementation phases to avoid empty placeholder classes.
