# Performance optimization

**Fixed and tested.** PyTorch, Sentence Transformers and OpenCLIP imports now wait for an embedding request. Importing the FastAPI app took 1.82 seconds in a fresh process. Health and Exact returned HTTP 200 without those heavy modules loaded. The first embedding call still pays for model initialization.

**Fixed and tested.** The legacy lookup no longer rereads unchanged FAISS files. Hash-based reuse avoids re-embedding unchanged files and identical content. Text chunks are encoded in batches, and search candidates are merged at file level. Index tests cover unchanged content, edits, concurrent writers and restart.

The whole backend failed import at the original baseline. Before lazy imports, a repaired live run took 14.12 seconds to first health. Competing runs and model cache state varied. The timings indicate where work moved, and the comparison is approximate. Warm in-process medians on the original index were 1.57 ms for health, 14.28 ms for the 19-file library and 7.60 ms for Exact DAX. The initial real-model live run measured a warm semantic request at 15 ms on five documents.

The production bundle was 367.94 kB JavaScript and 57.57 kB CSS, 117.01 kB and 12.09 kB gzip. Baseline JavaScript was 365.22 kB or 116.11 kB gzip. The browser had no horizontal overflow at observed viewport widths of 670 and 1,280 CSS pixels. GPU acceleration was unavailable on the inspected machine. Large-corpus load and peak memory remain unmeasured.

The final default-profile cold loopback smoke reached health in 2.00 seconds. The normal launcher with the original library used 124 MiB of working set after startup and 1,218 MiB after loading both models. Its first semantic request took 7.56 seconds. Loading the visual model and answering the next request took 1.30 seconds. The two requests consumed 14.52 aggregate CPU seconds. Those working-set readings are point-in-time measurements.
