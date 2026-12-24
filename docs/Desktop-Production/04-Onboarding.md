# First-time onboarding experience

## Design language
Built inside `frontend/src/components/WindowsPanel.tsx` and `windows.css` using the approved Dashboard V22 tokens (`--pine`, `--mint`, `--paper`, `--ink`, `--quiet`, `--well`, `--sea`, `--line`, `--cast`), `Aperture` logo, Framer Motion step transitions, staggered cards, rounded surfaces, and reduced-motion support. Enabled only in Vite `--mode windows`, keeping browser dev mode and Capacitor Android unchanged.

## Six screens
1. **Welcome** — `Welcome to LifeLens AI` / `Find your files, photos and documents in seconds.` Actions: `Get Started`, `Learn About Privacy`.
2. **Privacy** — Plain-language statements matching actual desktop behavior: files stay on the computer, user chooses folders, access can be removed anytime, basic search works offline, optional AI downloads require internet (or verified offline folder import), local AI runs offline after install, and remote device access is disabled in this build.
3. **Choose your folders** — Dynamically discovered Windows Known Folders (`Desktop`, `Documents`, `Downloads`, `Pictures`, `Videos`) and removable drives, plus native `Add Folder` picker, `Remove Folder`, `Review Selection`, `Continue`, and `Skip for Now`.
4. **Choose AI features** — Lists `Semantic AI Search · MiniLM`, `Multilingual Search · E5 Small`, `Visual AI Search · OpenCLIP`, `English OCR`, `Marathi OCR`, and `Hindi OCR` with exact byte sizes, disk requirement (`2×` listed size + free space), version prefix, CPU execution note, progress bar, `Install` / `Import folder` / `Pause` / `Resume` / `Cancel` / `Retry` / `Repair` / `Update` / `Uninstall`. Users can skip straight to Basic Search.
5. **Indexing** — Live counters (`discovered`, `processed`, `documents`, `photos`, `ocr`, `skipped`, `failed`, `unchanged`) with `Pause`, `Resume`, `Cancel`, and `Continue` / `Continue in Background`.
6. **Ready** — Displays live available file count, active capabilities, remaining model operations, and `Open Dashboard` (persists `complete='yes'` in SQLite).

## Revisiting setup & fixes (2026-12-23)
- Users can reopen setup anytime via **Settings → Revisit setup** (dispatches `lifelens-setup` event to `DesktopGate`).
- Fixed `WindowsPanel.tsx`:
  - Treat `Cancelling` and `Verifying` as active model states (hides `Retry`/`Import folder` buttons until transition completes).
  - Do not reload to step 1 when removing an already-authorized folder during onboarding.
  - Added `Return to Dashboard` button when revisiting setup after onboarding is already complete.
- Verified in real WebView2 (`LifeLens.exe --smoke-test`): walked all 6 screens, opened Dashboard, navigated to Settings, clicked `Revisit setup`, returned to Welcome, clicked `Return to Dashboard` (`onboarding_all_6_and_revisit_ok`, `EXIT=0`).
