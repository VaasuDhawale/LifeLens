# 11 — Performance Benchmarks (JVM / Robolectric Host Environment)

> **Environment Note:** Measured on Windows JVM (`Robolectric sdk=34`, in-memory SQLite) in `Phase03DatabaseAndIndexingTest.syntheticBenchmark_1000FilesBatchInsertAndHashing`. Physical Android device flash I/O and thermal throttling are **NOT TESTED** on this host.

| Benchmark | Dataset | Observed Latency |
| --- | --- | --- |
| Room Batch File Upsert (`FileDao.upsertAll`) | `1,000` synthetic `FileEntity` rows | **366 ms** |
| Paginated File Query (`FileDao.listBySource`) | `100` rows from `1,000`-row table | **11 ms** |
| Streaming SHA-256 (`ContentHasher.hashStream`) | `1 MB` synthetic byte stream (`8 KB` buffer) | **3 ms** (~333 MB/s) |
