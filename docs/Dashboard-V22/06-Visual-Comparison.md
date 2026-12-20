# Visual and motion review

The [reference measurements](01-Reference-Analysis.md) use the 1080 × 588 app crop of the user's video. Chrome measurements use the 1440 × 784 viewport scaled by 0.75. The figures below compare approximate reference edges with final browser bounding boxes, in normalized pixels. Compression introduces about 2 px of uncertainty. The table compares geometry only.

| Element | Reference x, y · width × height | LifeLens x, y · width × height |
|---|---|---|
| Rail | 59, 29 · 44 × 531 | 59.5, 29 · 43.9 × 529.9 |
| Banner | 128, 29 · 586 × 97 | 128.3, 29 · 584.8 × 96.8 |
| Categories | 128, 143 · 249 × 153 | 128.3, 142.8 · 248.5 × 152.7 |
| Indexed files | 393, 143 · 191 × 153 | 392.8, 142.8 · 190.6 × 152.7 |
| Coverage | 600, 143 · 114 × 153 | 599.3, 142.8 · 113.8 × 152.7 |
| Statistics | 128, 313 · 319 × 247 | 128.3, 312.4 · 318.3 × 246.5 |
| Service | 463, 313 · 251 × 72 | 462.6, 312.4 · 250.5 × 71.8 |
| Model management | 463, 398 · 251 × 162 | 462.6, 397.2 · 250.5 × 161.7 |
| First recent file | 739, 159 · 110 × 137 | 738, 159 · 109.8 × 136.7 |
| First activity row | 739, 376 · 282 × 52 | 738, 375.8 · 282.5 × 51.9 |
| First library card | 128, 99 · 161 × 147 | 128.3, 99 · 160.7 × 146.8 |
| Thumbnail well | 149 × 74 | 149.1 × 75.3 |
| Collections panel | 822, 99 · 198 × 228 | 820.9, 99 · 199.6 × 156.8 |

## Changes after watching the recordings

The first recent file moved down about 5 px to y 159. Library tiles originally started around y 103 with height 167. Reducing the header gap and correcting tile spacing brought them to y 99 and height 147. Further adjustments made all six category labels visible, kept the desktop rail still when the page grew taller and gave narrow controls more space.

The emerald opening, travelling aperture and expanding circle lead into the mint and cream board. The circular edge is close to the reference at the sampled stages. The mark and early mask appear slightly later in some frames. The rail extends faster in the middle of the reveal. Browser frame scheduling and the camera recording's 30 fps sampling limit precision. The approach preserves a brief stationary opening on cold starts. The recorded sequence showed no white intermediate screen or launch replay during navigation.

After reviewing the panel entrances, the final pass moved individual file and activity animations into the visible part of the reveal. The first recent file now begins with the carousel. The two following cards visibly trail it. The index totals count up, coverage grows and the rail indicator moves while the page changes to AI Models, Library and Search. The [measured timeline](04-Animation-Timelines.md) includes remaining frame gaps.

## Intentional differences

LifeLens uses its own aperture, file categories, search call to action, italic heading accent, live dates, data-driven charts and model status. Font metrics vary by host. The recording used a real ten-file test index. The coverage bars show 70%, 40% and 10%. The calendar has a variable number of events and the collection selector fits the available groups. The test collection panel is therefore about 71 px shorter. Narrow screens use the bottom bar and a vertically scrolling layout.

## Private evidence on this machine

| View | Before | After |
|---|---|---|
| Desktop | [Original 1440 × 940](reference-comparison/before-desktop.png) | [Production 1440 × 784](reference-comparison/production.png) |
| Narrow web | [Original web](reference-comparison/before-mobile-web.png) | [390 px](reference-comparison/checked-Dashboard-390.png) |
| Library | [First pass](reference-comparison/initial-library.png) | [Final layout](reference-comparison/final-library.png) |
| Collections and retrieval | [Saved selection](reference-comparison/saved-collection.png) | [Search](reference-comparison/search-results.png) · [Similar image](reference-comparison/similar-results.png) |

Open the [recording](reference-comparison/LifeLens-V22.mp4), [production frame sequence](reference-comparison/recording-sheet.png) or [local comparison sheet](reference-comparison/comparison-final.png) for motion review. Reference frames are rounded to the nearest 150 ms sample. The comparison sheet pairs the source and LifeLens for each time. All visual evidence stays local and will be absent from a fresh Git checkout.
