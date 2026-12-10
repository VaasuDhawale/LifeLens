# Phase 05 — Mobile UI: Semantic, Hybrid & Model Settings

## Implementation
- Component: [MobileShell.tsx](file:///P:/New%20project%202/frontend/src/components/MobileShell.tsx)
- Platform Service: [platform.ts](file:///P:/New%20project%202/frontend/src/services/platform.ts)

## UI Capabilities
- Search mode selector dynamically enables `Semantic` and `Hybrid` modes when `modelStatus.installed` is true, and guides the user cleanly when no model is installed.
- Settings tab includes an **On-Device AI Model** management section displaying installed model status, verification state, vector index statistics, model import/remove actions, and embedding indexing controls.
- Verified TypeScript build (`npx.cmd tsc --noEmit`), frontend tests (`4/4`), Vite production bundle (`407.16 kB` JS, `40.35 kB` CSS), and `npx.cmd cap sync android`.
