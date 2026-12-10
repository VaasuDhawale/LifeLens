# 08 — Security & Privacy Review

- **SQL / FTS Injection Defense:** All Room `@Query` operations use bound parameters (`:terms`, `:fileId`); no raw SQL string concatenation or FTS expression parser is exposed to user queries.
- **Authorization Enforcement:** `LocalSearchEngine` filters out any file whose `accessStatus != "accessible"` or whose parent `SourceEntity` is unavailable or `revoked`/`denied`.
- **Query & Resource Bounds:** `QueryProcessor` caps queries at `500` chars and `32` tokens; `LocalSearchEngine` caps `limit` at `100` and supports `AtomicBoolean` cancellation.
- **XSS & Data Leakage Prevention:** Snippets are plain text (never `innerHTML` / `dangerouslySetInnerHTML`); search results are never persisted to `localStorage` or transmitted externally.
