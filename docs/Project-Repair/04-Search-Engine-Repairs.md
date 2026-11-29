# Search engine repairs

- **Fixed and tested.** Exact uses literal, Unicode-normalized phrase matching with word boundaries where appropriate. It tests filename and content, retains accents, and assigns a matching score of 1. DAX matched the labeled DAX document and excluded DAXON. An exact match meets any valid threshold on the 0–1 slider.
- **Fixed and tested.** Keyword applies script-aware segmentation and BM25-style lexical ranking with filename and content evidence. The threshold narrows lexical evidence by matched query terms. The tests cover combining marks, CJK including a one-character query, accents, and unrelated results.
- **Fixed and tested.** Semantic uses normalized FAISS inner products and separately identifies text and CLIP visual signals. It aggregates chunks by file. The labeled Goa travel document placed first for “Goa trip”.
- **Fixed and tested.** Hybrid uses weighted reciprocal rank fusion. Lexical evidence receives a modest weight advantage. Threshold filtering uses mode-specific relevance, with raw text and visual similarity shown separately from ranking. Semantic hits can qualify without token overlap.
- **Fixed and tested.** Combined search uses the two separate vector spaces and deduplicates files. Dedicated visual search uses the raw CLIP similarity cutoff. Cosine and the displayed relevance values are ranking evidence.

The primary changes are in services/search_service.py, services/multilingual.py, models/search.py, routes/search.py, and the search hook. The representative labeled corpus and metrics are in the testing report.
