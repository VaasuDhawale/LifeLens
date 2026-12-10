# 08 — Security Review

| Control | Implementation | Status |
| --- | --- | --- |
| **Minimal Permissions** | `INTERNET`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, `READ_EXTERNAL_STORAGE` (`maxSdkVersion=32`). No `MANAGE_EXTERNAL_STORAGE`, camera, mic, or location. | ✅ Verified |
| **Opaque Identifiers** | `SourceRegistry` and `LifeLensNativePlugin` only expose `src_*` and `fil_*` SHA-256 IDs; raw `content://` URIs are omitted from `toPublicJson()`. | ✅ Verified |
| **Decompression Bombs** | `ImageDecoderCompat.isSafeDimensions` caps images at `8192px` per side and `32 MP` total pixels before decoding. | ✅ Verified |
| **No WebView File Access** | `WebViewSecurityConfig` disables `allowFileAccess`, `allowContentAccess`, `mixedContentMode`, and `webContentsDebuggingEnabled`. | ✅ Verified |
| **No Active Content Execution** | Text previews are returned as plain UTF-8 strings rendered inside `<pre>`; HTML/SVG are not executed. | ✅ Verified |
| **No EXIF GPS Collection** | `PhotoLibraryScanner` omits `MediaStore.Images.Media.LATITUDE` and `LONGITUDE` from its projection. | ✅ Verified |
| **No Original File Deletion** | `removeSource` only removes registry metadata and releases unused persistable URI grants. | ✅ Verified |
