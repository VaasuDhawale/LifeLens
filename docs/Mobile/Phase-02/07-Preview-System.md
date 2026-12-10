# 07 — Preview System (`PreviewManager`)

- **Cache Location:** App-private `cacheDir/lifelens_previews` (never exposed directly to WebView).
- **Bounds & Eviction:** Max `60` entries, max `10 MB` (`10 * 1024 * 1024` bytes), `24h` TTL, LRU eviction by `lastModified`, atomic temp-file writes, and cache key `<fileId>_<kind>_<modifiedAt>_<sizeBytes>.jpg` for automatic invalidation on file modification.
- **Supported Previews:**
  - **Images:** Subsampled JPEG thumbnails (`256px`) and previews (`1080px`) via `ImageDecoderCompat.decodeSubsampledBitmap` (capped at `32 MP` / `8192px` to prevent decompression bombs).
  - **PDF:** First-page rendering via `android.graphics.pdf.PdfRenderer` on read-only `ParcelFileDescriptor` (capped at `900px` width).
  - **Plain Text:** Bounded `32 KB` UTF-8 read via `SecureStreamReader`, rendered in `<pre>` (never HTML).
  - **Unsupported / Cloud-Only:** Returns structured `Unavailable` payload without downloading cloud files.
