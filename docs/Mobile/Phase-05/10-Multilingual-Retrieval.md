# Phase 05 — Multilingual Retrieval

## Verified Multilingual Queries (`Phase05SemanticAndHybridTest`)
All tested offline on-device via `intfloat/multilingual-e5-small` INT8 ONNX + pure-Kotlin `TokenizerService`:
- **English Semantic Paraphrase:**
  - `"how to reduce expenses"` -> `fil_budget` (`monthly_spending_plan.txt`)
  - `"database interview preparation"` -> `fil_dbms` (`sql_interview_prep.txt`)
  - `"artificial intelligence applications"` -> `fil_ai` (`ai_use_cases.txt`)
- **Marathi Cross-Lingual & Native:**
  - `"गोव्याची सहल"` -> `fil_goa` / `fil_dup` (`holiday_itinerary.txt` / `holiday_copy.txt`)
  - `"Maharashtra tourism"` -> `fil_mr_tour` (`maharashtra_tourism.txt` in Devanagari Marathi)
- **Hindi Cross-Lingual:**
  - `"मशीन लर्निंग के नोट्स"` -> `fil_ml` (`neural_notes.txt`)
- **Spanish Cross-Lingual:**
  - `"aprendizaje automático"` -> `fil_ml` (`neural_notes.txt`)
- **Observed MRR (8-query multilingual suite):** `SEM_MRR = 0.9375`, `HYB_MRR = 0.9375`.
