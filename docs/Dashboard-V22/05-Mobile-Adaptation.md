# Responsive layouts and Android

## Browser checks

Chrome exercised all nine pages at 320, 360, 390, 430, 768, 844, 1024, 1440 and 1920 px wide. The extra landscape case was 844 × 390. The 81 checks reported zero document-level horizontal overflows and no sampled mobile controls below the 42 px test cutoff. The carousel and compact collections selector scroll horizontally within their own bounds. The [raw measurements](reference-comparison/responsive.json) distinguish these internal scroll areas from document width.

The compact layout stacks the hero, library and statistics, with side-by-side index and coverage cards where space allows. Touch controls use a 44 px baseline, text inputs use 16 px on small screens and the floating bar leaves extra content padding beneath the last row. Dashboard, Search, Library and Photos stay on the bar. More exposes Collections, Devices, Indexing, AI Models and Settings. A backdrop and Escape dismiss the menu. Short landscape screens limit the menu height.

The production preview at 390 × 844 scrolled to 609 px while the bar bottom stayed at 834 px. Keyboard activation opened a search and a file. Escape dismissed the preview and restored focus to its originating file control. The [390 px view](reference-comparison/checked-Dashboard-390.png) was captured in a browser.

## Native integration

- Capacitor still chooses `MobileShell` on Android. The Android manifest retains `adjustResize`. The page uses `viewport-fit=cover`, dynamic viewport heights and safe-area insets for the top, sides, bottom controls and Skip intro.
- Phone is the default search scope and calls `LifeLensNative.searchPhone`. Laptop and All call `searchAllFiles` with the selected scope. A phone search has no added desktop service dependency. Existing offline, permission, pairing and native model checks remain in place.
- Query execution is debounced by 220 ms. Request identifiers discard stale responses. A separate preview identifier prevents a delayed file from replacing a newer selection. Similar-photo searches use the native image search API.
- The bridge reads source metadata in pages of 200. Photos initially render 36 items and add 36 at a time. Library cards display 40 at a time. Thumbnail state updates are grouped in batches of four. Scan events are coalesced through animation frames. Previously loaded metadata and thumbnails can still accumulate during extended browsing.
- Android unit coverage includes Room, indexing, offline and federated search, model handling, OCR processing, pairing and security. Recognition doubles and JVM tests cannot establish camera, gallery, picker or hardware inference performance. No Kotlin, manifest, Gradle, signing or permission changes were needed.

## Physical Android verification — NOT TESTED

ADB listed no device and the emulator listed no configured AVD. The signed APK was checked against the original APK on disk. No installation, upgrade or uninstall was performed.

On a device, verify the installed package and signing certificate before an in-place test. Check preservation of the existing local library and settings, permission grant and revocation, document picker, photo access, real OCR, model installation, offline phone search with laptop disconnected, similar photos, preview and back behavior. Then check authenticated pairing, synchronization and disconnected behavior. Inspect keyboard resizing, cutouts, gesture navigation, rotation, scroll latency and memory while browsing a large gallery.
