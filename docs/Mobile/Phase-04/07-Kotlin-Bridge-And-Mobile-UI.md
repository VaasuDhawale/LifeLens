# 07 — Kotlin Bridge & Mobile Search UI

- **Kotlin Bridge (`LifeLensNativePlugin.kt` & `platform.ts`):**
  Added `searchLocal`, `searchExact`, `searchKeyword`, `cancelSearch`, `getSearchCapabilities`, `getSearchIndexStatus`, `getSearchIndexStatistics`. New search calls automatically cancel any in-flight search via `activeSearchToken`.
- **Mobile Search Tab (`MobileShell.tsx`):**
  - Connects search input (220ms debounce) to `LifeLensNative.searchLocal`.
  - Enables **Exact** and **Keyword** modes; marks **Semantic**, **Hybrid**, and **Visual** as unavailable (`Phase 5+`).
  - Displays type filters, Keyword relevance slider & sort selector, result cards with scores, snippets, match explanations, and tap-to-preview.
  - Operates 100% offline with zero FastAPI or laptop dependency.
