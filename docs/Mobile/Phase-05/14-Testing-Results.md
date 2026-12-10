# Phase 05 — Testing, Benchmarks & Regression Results

## 1. Android Unit & Integration Tests (`:app:testDebugUnitTest`)
- **Total:** `20` tests run, `0` failures, `0` errors, `0` skipped.
- **Suites (from JUnit XMLs in `frontend/android/app/build/test-results/testDebugUnitTest/`):**
  - `Phase05SemanticAndHybridTest`: `3` passed (`7.381s`)
  - `Phase04SearchEngineTest`: `6` passed (`2.181s`)
  - `Phase03DatabaseAndIndexingTest`: `6` passed (`0.684s`)
  - `StorageAndModelsTest`: `4` passed (`0.032s`)
  - `ExampleUnitTest`: `1` passed (`0.0s`)

## 2. Observed Phase 05 Parity & Evaluation Metrics
- **PyTorch vs ONNX + Kotlin Tokenizer Parity:**
  - `INIT_MS = 798 ms`
  - `MIN_COSINE_VS_PYTORCH = 0.99369981712606`
- **Embedding & Search Evaluation (`Phase05SemanticAndHybridTest`):**
  - `EMBED_7DOCS_MS = 905 ms` (8 unique contents embedded, 1 duplicate reused; second run: `0` processed, `9` reused)
  - `SEM_MRR = 0.9375`
  - `HYB_MRR = 0.9375`
  - `SEM_P50_MS = 12 ms`
  - `HYB_P50_MS = 13 ms`
- **Phase 04 & Phase 03 Regression Benchmarks (same run):**
  - `BENCHMARK_1000_INSERT_MS = 359 ms`, `QUERY_100_MS = 4 ms`, `HASH_1MB_MS = 2 ms`
  - `PHASE04_BENCHMARK INDEX_200_MS = 915 ms`, `EXACT_P50_MS = 4 ms`, `EXACT_P95_MS = 6 ms`, `KEYWORD_P50_MS = 61 ms`, `KEYWORD_P95_MS = 72 ms`

## 3. Frontend & Desktop Regression
- **TypeScript (`npx.cmd tsc --noEmit`):** 0 errors
- **Frontend Tests (`node --test tests/dashboard.test.mjs`):** 4/4 passed
- **Vite Build (`npm.cmd run build`):** `6.76s` (`407.16 kB` JS, `40.35 kB` CSS)
- **Capacitor Sync (`npx.cmd cap sync android`):** `0.213s`
- **Desktop Backend (`pytest -v`):** `43 passed, 3 warnings in 24.63s`

## 4. Physical Device / Emulator Status
- `adb.exe devices`: 0 connected devices / 0 AVDs -> **Physical device instrumentation / UI smoke test: NOT TESTED**.
