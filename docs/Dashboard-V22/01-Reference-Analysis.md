# Dashboard V22 reference measurements

FFprobe confirmed 1000256295.mp4, 9,238,865 bytes, HEVC 1080 × 1920 at 30 fps, container 9.802708 s. OpenCV decoded 290 frames (9.667 s). The 65 samples in reference-comparison/reference are 150 ms apart, rounded to a video frame. Numeric names give requested milliseconds. The crop excludes the title and code, retaining x 0–1079, y 666–1253. Social outro starts around 5.8 s. All footage stays local.

## Geometry

Measured at 2.70 s in the 1080 × 588 crop. Allow roughly 2 px for compression. The rounded workspace spans (41,10) to (1039,578). Its inset is 18 px, corner radius about 24 px. Card corners are 14–16 px. Interior padding is 13–16 px with diffuse gray-green shadows below the surfaces.

| Part | Left, top | Width × height |
|---|---|---|
| Rail | 59, 29 | 44 × 531 |
| Banner | 128, 29 | 586 × 97 |
| Library | 128, 143 | 249 × 153 |
| Activity | 393, 143 | 191 × 153 |
| Coverage | 600, 143 | 114 × 153 |
| Statistics | 128, 313 | 319 × 247 |
| Status | 463, 313 | 251 × 72 |
| Plan | 463, 398 | 251 × 162 |
| Calendar | 739, 29 | 282 × 83 |
| Carousel | 739, 159 | 110 × 137 each, gap 9, third clipped |
| Notifications | 739, 313 | 282 × 247, rows 52 high, 8 gap |

The rail uses 4.4% of the workspace, with a 38 px mint disc and a small dark outer marker. Within the main column the three cards take 42.5%, 32.6%, 19.5% separated by 2.7% gutters. Coverage bars are about 25 wide, heights 38/92/68 at rest. Headline ~23 px, card titles ~14, values ~31, metadata ~8–10. The banner has one italic accent. At 5.40 s the saved grid starts at (128,99) with four 161 × 147 cards per line, 11–12 px gaps and 149 × 74 thumbnail wells. Collections panel (822,99) is 198 × 228.

## Samples and motion

Median 5 × 5 patches in decoded RGB give #041615 opening edges, #0d3029 near the logo, #0f2f2c to #051716 on the rail, #98e9d5 active, #0d332c to #041f1e banner, #bde1d5 upper left, #e4dcd1 right, #cddddd low center, #fcfbfe card, #eceeeb inset, #ffe2d1 secondary bars, #289075 and #8cdfc6 central bar. Compression and subpixel rendering affect tiny text.

The mark builds at center through 0.47 s then travels up and left at 0.60–1.0 s. Circle edge fits center near (81,56), 7.5% / 9.5% of the crop. Measured radii ~19 at .90, 92 at 1.067, ~296 at 1.20 from right edge, 772 at 1.333, ~1040 at 1.50 and full ~1132 at 1.67. Rail extends down while cards appear from below around 1.20–1.8. Heading reveals left to right. Notifications trail by ~0.1 s per row. Progress and bars fill around 1.65–2.25, digits roll from zero around 1.9, through partial values at 2.27 to 2.55, settled by 2.70. At 3.00 and 4.20 content fades upward, rail remains and indicator slides. Profile panels enter top first at 3.15–3.6, chart follows at 3.75–4.05. Saved heading and tiles enter left to right at 4.50–4.95, panel bars complete near 5.25. No reel graphics belong to the app.
