# Phase 06 — Multilingual Visual Retrieval Evaluation

## Evaluated Languages
- **English:** **Verified (`PASS`)** — `laion/CLIP-ViT-B-32-laion2B-s34B-b79K` is trained on English/LAION-2B captions and achieved `VIS_MRR = 1.0` on English visual queries.
- **Hindi & Marathi (Devanagari, e.g. `"लाल गाड़ी"`, `"लाल गाडी"`):** **Unsupported (`NOT SUPPORTED` by English CLIP BPE)** — CLIP's byte-level BPE was trained predominantly on English text and does not reliably map Devanagari queries to visual concepts.
- **User-Facing Fallback:** `VisualSearchEngine.hasUnsupportedNonLatinScript` detects Devanagari/Arabic/CJK/Tamil/Bengali scripts and attaches an explicit `notice` in `LocalSearchResponse` informing the user rather than silently translating or returning misleading matches.
