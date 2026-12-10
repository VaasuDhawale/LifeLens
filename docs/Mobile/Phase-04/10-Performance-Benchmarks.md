# 10 — Performance Benchmarks (JVM / Robolectric Host Environment)

> Measured in `Phase04SearchEngineTest.evaluationAndBenchmark_500DocsLatencyAndRetrievalMetrics` on Windows JVM (`Robolectric sdk=34`, in-memory SQLite, 209 indexed documents). Physical Android device benchmarks are **NOT TESTED**.

| Benchmark | Observed Latency |
| --- | --- |
| Lexical Indexing (`SearchIndexRepository.indexFile`, 200 synthetic docs) | **1,092 ms** (~5.5 ms/doc) |
| Exact Search P50 / P95 (`10` runs) | **5 ms** / **8 ms** |
| Keyword BM25 Search P50 / P95 (`10` runs) | **64 ms** / **99 ms** |
