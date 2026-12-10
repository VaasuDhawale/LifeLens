# 08 — Accuracy & Performance

- **Accuracy Verification (Controlled JVM/Robolectric + Desktop Fixtures):**
  - **Exact & Keyword (`Phase09FederatedAndOfflineTest`):** `DAX formulas`, `गोव्याची सहल` (Marathi Unicode), `Goa trip`, and `Machine learning` retrieved expected target files (`1/1` top-1 match in controlled fixtures); `EXACT` mode rejected semantic-only candidates (`isEligibleForMode == false`).
  - **Duplicate Grouping:** Identical SHA-256 content across Phone + Laptop with different filenames grouped cleanly (`duplicateCopies.size == 2`); identical filename (`copy_a.txt`) with different SHA-256 bytes remained ungrouped (`duplicateGroupId == null`).
  - **Full Live End-to-End Accuracy Metrics (Precision@5 / Recall@10 / MRR / nDCG@10 on Physical Device):** `NOT TESTED` (0 attached physical devices on `adb devices`).
- **Observed Test Execution Timings:**
  - Full Python backend suite (`45` tests): `13.65s`.
  - Full Android Robolectric unit test suite + `assembleDebug` (`32` tests across 9 suites): `55s`.
  - Frontend `tsc --noEmit` + `dashboard.test.mjs` (`4` tests) + `vite build` + `cap sync`: `26s` total (`vite build` in `6.42s`, `cap sync` in `0.143s`).
