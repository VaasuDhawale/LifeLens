# Opening and navigation timing

The dark theme colour and an empty-root background paint before React loads. The dashboard mounts behind the mask, so loading the library and handling input can proceed during the opening. The initial cold-browser capture showed gaps of roughly 632, 604 and 576 ms in early attempts. Starting the motion clock after only one paint left startup work inside the reveal.

## How startup is paced

`Launch` holds a static illuminated aperture and the closed circle while waiting for five consecutive frame gaps below 42 ms and at least 95 ms elapsed. A 1100 ms deadline is checked on each animation frame. At release, the existing CSS animations are reset once and counters use that same opening clock. This moves most first-composite cost into a stationary frame. Background-tab throttling can still delay callbacks.

Skip intro, Escape, pointer interaction with the dashboard or focus entering it end the introduction. Counters then display actual values immediately. Reduced motion bypasses the sequence and removes page travel. The launch surface stays mounted during navigation, so the introduction runs once per app mount.

## Timeline after preparation

| Seconds | Visible change |
|---|---|
| 0.00–0.65 | Aperture resolves over the glow. The supporting name fades by 0.82 s. |
| 0.62–1.09 | Logo travels toward the upper-left rail. |
| 0.81–1.72 | Circular mask expands from 7.5% viewport width and 9.5% viewport height. |
| 0.94–1.80 | Rail mark enters, rail extends from 1.00 s, buttons rise at 1.38 s. The compact bar rises from below. |
| 1.06 onward | Panels rise for 0.55 s with individual offsets up to 0.28 s. |
| 1.21–1.96 | Heading reveals, then detail groups enter from 1.36 s. |
| 1.48 onward | Recent files enter in 80 ms steps and activity rows in 100 ms steps, each capped after four increments. |
| 1.61–2.52 | Meters fill and coverage bars grow from 1.72 s over 0.8 s. |
| 1.85–2.65 | Available counters animate to their real values. Late data can update afterward. |
| 2.90 | Launch state is removed. |

The clip radius keys are 1.8vw at 0.900 s, 9.3vw at 1.066 s, 27.4vmax at 1.204 s, 71.5vmax at 1.333 s, 96vmax at 1.496 s, 106vmax at 1.686 s and 150vmax at the end. The oversized endpoint clears the far corner in portrait layouts.

## Page changes

Framer Motion shares the active disk across the nine buttons with a spring of stiffness 420 and damping 33. The outgoing page fades 12 px upward over 190 ms and stops receiving pointer input. The incoming page moves 12 px upward into place over 380 ms with a cubic Bézier curve of (0.2, 0.76, 0.23, 1). File cards use a 48 ms stagger capped at eight increments. The persistent rail had a measured 0 px vertical displacement across the nine production pages.

## Measured cold Chrome results

| Capture | Static preparation | Callbacks during opening | 95th percentile gap | Largest gap |
|---|---:|---:|---:|---:|
| Fresh process, no screen capture | ~514 ms | 360 | 7.3 ms | 90.3 ms |
| Development build with recording | 409.7 ms | 346 | 7.2 ms | 83.8 ms |
| Final production build with recording | 444.4 ms | 358 | 7.1 ms | 83.3 ms |

The final production capture had 358 callbacks and 357 intervals in 2888.9 ms. The 95th percentile was 7.1 ms. Four gaps exceeded 35 ms at 41.5, 41.6, 62.5 and 83.3 ms. The clock started at 1032.5 ms after the page time origin, following the preparation marker at 588.1 ms. This gives 444.4 ms of static preparation. These are animation callbacks from headless Chrome. They do not establish the display refresh rate, sustained 60 fps or device performance. Short hitches remain possible.

A final review found that child rows could finish animating while their parent panels were still hidden. A launch-only offset of 1.36 s aligns them. Production animation events put the carousel at 1480 ms, the first three files at 1481, 1556 and 1658 ms and the first activity event at 1494 ms. Regular page transitions keep their shorter delays.

The [local recording](reference-comparison/LifeLens-V22.mp4) was encoded from 727 timestamped viewport captures at 1440 × 784, H.264, 60 fps output and 11.00 s duration. [Timing data](reference-comparison/motion-final.json) and the [contact sheet](reference-comparison/recording-sheet.png) remain private to this checkout.
