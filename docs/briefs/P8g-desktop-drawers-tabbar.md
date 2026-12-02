# P8g · desktop-order drawers + icon tab bar (2 Dec 2026, owner's phone test of 587234e)

Branch `p8g-desktop-drawers-tabbar` from `main`. One PR. CLAUDE.md rules (tokens/icons only). Owner approved mockups (Design canvas, boards "Left drawer", "Right drawer", "Bars C"; not in the repo, described here).

**Tests: bare minimum.** Owner asked to ship fast: keep existing tests compiling/green (update ones that break because of the moved UI), add at most one small screenshot or unit test per item where cheap. Merge rule: p2a, p2c, apk-only green.

1. **Every drawer module collapsible, desktop header.** Each module in both drawers has darktable's header band: name (accent + accent left bar when open) · reset icon · presets ⋮ icon · chevron (right = closed, down = open); tapping the header toggles. Nothing in a drawer sits outside a module. Open/closed state remembered. Reset/presets: wire where an action exists (reset = clear that module's state, e.g. collection rules/filters); otherwise the icon is hidden, not dead.
2. **Left drawer = desktop's left panel**, in this order:
   - **import**: two buttons side by side "add to library…" (today's add folder: reads in place) and "copy & import…" (today's "open photos": copies), a one-line muted note, the "ignore non-raw files" checkbox, "rescan folders".
   - **LightPhotoLibrary** (only when set up): small "app" chip in the header (not on desktop); status line with a coloured dot, "sync now" + "settings…" (opens the LPL section of settings).
   - **collections**, **collection filters** (move the P8f filter rules here as a module too, same widgets; the bottom-bar sheet shows the same rules), **recently used collections**, **image information**.
3. **Right drawer = desktop's right panel**, in order: selected images (select all / none / invert / film roll / untouched where available), actions on selection (tabs "images" | "metadata"; existing actions as a 3-column button grid), history stack (copy, selective copy, paste, selective paste, compress, discard — whatever already exists), styles, metadata editor, tagging, LightPhotoLibrary (app chip; sync now / open in LPL), export. Keep the "acting on n selected" line at the top. Don't invent features that don't exist; omit buttons with no backing action.
4. **Bottom bar = icon tab bar (option C).** Replace the P8e/P8f bar with: one muted summary line (e.g. "17 of 17 · ★+ · raw · name ↑") and four equal tab buttons, icon above a short label: **layout** (grid/list icon of the current mode; tap toggles grid ↔ list, label "grid"/"list"), **filter** (funnel; badge with number of active rules; opens the filter sheet), **sort** (opens the sort sheet), **per row** (label "n / row"; tap opens a small popup with − n +). Accent colour on the layout tab. Add funnel, sort and size icons in `ui-icons`. Summary text never clipped mid-word (ellipsis). Fits 360 dp.

Short PR description, owner-facing items first.
