# 05 — Mobile UI/UX

- **Component:** `frontend/src/components/MobileShell.tsx` (rendered when `isAndroidNative()` is true; `Home.tsx` remains intact for `DESKTOP_WEB`).
- **Navigation Tabs:** `Search`, `Library`, `Photos`, `Devices`, `Settings` in a fixed bottom navigation bar with `44px+` / `56px` touch targets and `safe-area-bottom` inset padding.
- **Search Controls:**
  - Keyboard-aware search input (`windowSoftInputMode="adjustResize"` in `AndroidManifest.xml`).
  - Source selector: `Phone`, `Laptop`, `All Files`.
  - Search modes: `Exact`, `Keyword`, `Semantic`, `Hybrid`, `Visual`.
- **Honest Phase-01 States:** Unavailable local AI indexing/search and unpaired laptop remote search display clear informational states without fabricating results or polling `localhost:8000`.
- **Theming & Accessibility:** Dark/light theme toggle persisted in `localStorage`, `viewport-fit=cover`, `safe-area-top`/`safe-area-bottom` CSS utilities, and `prefers-reduced-motion` support from `styles.css`.
