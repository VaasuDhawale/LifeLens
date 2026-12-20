# Dashboard implementation

The working application remains the Vite frontend in `P:\New project 2\frontend`. `App.tsx` wraps the desktop and Capacitor Android entry points in one launch surface and a motion configuration that follows the user's preference. The native platform check still selects `MobileShell`. A narrow web window uses `Home`.

## Components and responsibilities

| File | Responsibility |
|---|---|
| `index.html` | Emerald prepaint, theme colour and viewport insets |
| `components/Workspace.tsx` | Launch timing, nine destinations, shared active disk, narrow menu and page animation |
| `components/Overview.tsx` | File types, recent files, count animation, index mix, coverage, model panel, week/month activity and calendar |
| `components/Library.tsx` | File tiles, list mode, previews, bookmarks, collection selection, filters and incremental display |
| `pages/Home.tsx` | Backend capabilities, status, file listing, upload/indexing, search state, preview selection, settings and activity |
| `components/DesktopMobileAccessCard.tsx` | Existing device access actions and availability-aware controls |
| `components/MobileShell.tsx` | Shared navigation and overview backed by the native providers, search, file sources, model and device actions |

## Data and interaction

The dashboard offers Dashboard, Search, Library, Photos, Collections, Devices, Indexing, AI Models and Settings. Navigation stays mounted while page content changes. The selected destination has an accessible name and current-page state. A search action opens Search. Changing a query or opening a result does not redirect the user to Library. Search and browsing retain separate state. File previews use the existing preview service and preserve keyboard focus on dismissal.

The existing text search hook handles exact, keyword, semantic and hybrid retrieval with query debouncing, filters and threshold controls. Text-to-image and similar-image requests use their respective service methods. Superseded visual and listing requests are aborted. A new query cannot be replaced by an older response. Mode availability follows the service capabilities. No retrieval thresholds, ranking functions, model weights or embeddings were changed.

The desktop reads the file list in pages of up to 500. The dashboard derives categories from those entries and orders recent files by modification time. A missing first listing or unavailable metric can show a dash. Coverage uses unique indexed files as the denominator. A scan may contribute to more than one channel. In the controlled set, 7 text, 4 visual and 1 OCR matches among 10 files produced 70%, 40% and 10%.

The verification scan exposed a listing defect. A visual record could hide its companion OCR text record. `routes/files.py` now combines three boolean flags, `text_indexed`, `visual_indexed` and `ocr_indexed`, only when listing files. The original primary record, public metadata allowlist and stored index remain intact. `tests/test_backend.py` verifies a single public entry for duplicate OCR chunks, omission of private text and no mutation of the underlying records.

The desktop Models panel labels index evidence as Indexed or Unknown. The desktop service does not expose live model installation state or a package installer. Native model status and package actions still come from the Android bridge. Activity uses actual timestamped events. Weekly and monthly summaries are limited to the available session events. Calendar arrows, expanded month view and day selection filter those events.

Bookmarks store file identifiers locally on this device. If storage is unavailable they remain session-only. Desktop collection membership can also come from the backend's clusters. The controls preserve existing file access checks. Pairing stays disabled when remote access is disabled.

## Performance boundaries

File cards render in groups of 40. Listings and derived groups are memoized where useful. Count animation updates numeric text without rerendering the entire dashboard on every frame. The opening does not await a model load or an indexing job. A desktop listing still accumulates metadata for the full library in memory. Very large libraries and low-memory WebViews require additional profiling.
