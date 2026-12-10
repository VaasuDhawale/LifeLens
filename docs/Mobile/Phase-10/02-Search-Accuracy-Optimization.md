# 02 — Search Accuracy Optimization

- **Exact Search:** Verified in `Phase10SecurityAndAccuracyTest` that `threshold = 0.0` produces **0 false positives** on unrelated documents while accurately matching `DAX`, `C++20`, `COVID-19`, and Marathi Unicode phrase `गोव्याची सहल`.
- **Keyword Search:** BM25 (`k1 = 1.2`, `b = 0.75`, `FILENAME_WEIGHT = 2.5`) + Unicode NFC normalization + Devanagari-aware tokenization preserves Marathi (`महाराष्ट्र`) and technical terms cleanly.
- **Semantic, Hybrid & Visual:** `HybridSearchEngine` (`RRF_K = 20.0`) and `FederatedRankingService` (`RRF_K = 60.0`) fuse eligible streams without ever summing incompatible raw scores.
- **UI Controls (P2-01 Fixed):** `MobileShell.tsx` now exposes relevance threshold and sort controls for `keyword`, `semantic`, `hybrid`, and `visual` modes (`mode !== "exact"`).
