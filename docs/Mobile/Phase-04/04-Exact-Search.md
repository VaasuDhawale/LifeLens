# 04 — Exact Search (`ExactSearchEngine.kt`)

- **Literal Matching:** Builds a Unicode-normalized regex (`buildLiteralPattern`) with word-boundary assertions (`(?<![\p{L}\p{M}\p{N}])` / `(?![\p{L}\p{M}\p{N}])`) for spaced scripts.
- **Zero False Positives:** Uses `lexical_postings` for candidate narrowing, then runs mandatory literal verification against `displayName` and `DocumentChunkEntity.unicodeText`.
- **Threshold Behavior:** Exact mode ignores similarity thresholds (threshold slider is hidden in Exact mode in `MobileShell.tsx`), guaranteeing unrelated files never appear even at `threshold = 0.0`.
- **Ranking:** Exact whole-filename match (`1.0`) > filename + content (`0.96`) > filename (`0.92`) > content (`0.82–0.90` bounded occurrence bonus) with deterministic tie-breaking.
