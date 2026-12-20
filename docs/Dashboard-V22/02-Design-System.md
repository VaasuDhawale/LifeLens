# LifeLens AI design system

The dashboard uses the geometry and motion measured in [the recording](01-Reference-Analysis.md). The aperture, search actions, coverage displays, file previews and model information describe LifeLens. The runtime uses React, Lucide icons, CSS and Framer Motion. It has no reference media dependency.

## Colour and hierarchy

| Use | CSS values | Purpose |
|---|---|---|
| Launch | `#041615` to `#0d362e` | A quiet light behind the aperture, with matching HTML prepaint |
| Workspace | `#acded0`, `#e8d5c3`, `#c5d7dd` over `#dee7e4` | Mint upper left, warm right edge and cool lower wash |
| Rail and banner | `#0d332c` to `#041f1e` | Stable navigation and primary action area |
| Active and accent | `#a5eedb`, `#21836d`, `#ffae7b` | Selected destination, coverage, search |
| Cards | `#fff` over the canvas, `#edf0ee` for wells | White cards and inset statistics |
| Text | `#152924` and `#586c66` | Primary and secondary labels |
| Dark theme | `#163731`, `#21463f`, `#effbf6` | Card, inset and foreground overrides |

The font stack is Inter, Segoe UI, Arial and the system sans serif. Georgia italic accents one word in the main heading. No remote font request is required. Large numerals distinguish totals from category counts. Labels and numeric values accompany the charts, so colour alone does not carry the meaning.

## Layout rules

- `v22.css` defines shared tokens, focus styles, theme, spacing and geometry. The desktop board uses 92.4% of the viewport width up to 1730 px. At the reference scale its width is about 998 px. Container units scale internal spacing with that board.
- The rail takes 4.4 container-width units with a 2.5-unit gutter. The main column takes 58.6 units. Within it, the upper row uses proportions 24.9 / 19.1 / 11.4 and the lower row 31.9 / 25.1. The right column holds date selection, recent files and activity.
- Desktop card radii use the larger of 16 px and 1.5 container-width units. Two low-opacity green shadows sit below each raised surface. Rounded wells group secondary information without another floating layer.
- `workspace.css` owns the rail and launch sequence. `overview.css` owns statistics, calendar and file previews. `library.css` owns file tiles, collections and list mode. `dashboard.css` integrates search, actions and dialogs. `mobile.css` handles compact widths and native views.
- At 1000 px and below the rail becomes a floating bottom bar with four direct actions and More. Cards reflow, touch controls enlarge and the calendar, carousel and secondary functions remain reachable. See [mobile adaptation](05-Mobile-Adaptation.md).
