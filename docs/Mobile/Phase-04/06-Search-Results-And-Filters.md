# 06 — Search Results, Filters & Snippets

- **Result Contract (`LocalSearchResultItem`):** `fileId`, `sourceId`, `sourceDevice ("android")`, `displayName`, `extension`, `mimeType`, `fileType`, `sizeBytes`, `modifiedAt`, `searchMode`, `score`, `matchedKeywords`, `filenameMatch`, `contentMatch`, `phraseMatch`, `occurrenceCount`, `snippet`, `snippetHighlights`, `previewAvailable`, `extractionSupported`, `accessStatus`.
- **Filters & Sorting (`LocalSearchEngine`):** Type filters (`all`, `document`, `photo`, `pdf`, `text`, `other`), `sourceId`, date/size bounds, and sorting (`relevance`, `name`, `recent`, `oldest`, `size`) with pagination (`offset`, `limit`).
- **Snippets (`SnippetGenerator`):** Extracts bounded `220`-char Unicode context windows around matched terms with safe highlight offset metadata (rendered as plain React text, never raw HTML).
