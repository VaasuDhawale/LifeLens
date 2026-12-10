# 05 — Keyword Ranking (`KeywordSearchEngine.kt`)

- **BM25 Formula:** Uses `k1 = 1.2`, `b = 0.75`, `FILENAME_WEIGHT = 2.5`, and `IDF = ln(1 + (N - df + 0.5) / (df + 0.5))`.
- **Normalized Lexical Relevance (`0.0..1.0`):** Combines query-term coverage (`0.55 * coverage`), saturating BM25 (`0.30 * bm25 / (bm25 + 2.2)`), filename match bonus (`0.08`), and exact-phrase bonus (`0.07`).
- **Threshold Behavior:** Files below `request.threshold` (default `0.25`) or with zero matched query terms are excluded.
- **Sorting:** Phrase match > matched term count > raw BM25 > filename > `fileId`.
