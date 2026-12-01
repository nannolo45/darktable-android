# P8e · lighttable bottom bar and fixes (1 Dec 2026, owner's phone test of 52c5c29)

Branch `p8e-lighttable-bottom-bar` from `main`. One PR. Same rules as P8d (tokens/icons only, CLAUDE.md).

Owner's screenshot shows the P8d toolbar row overflowing: the filter pill ("all + rejected") takes half the width, the sort pill is cut off ("filer…"), then grid/list and "− 3/row +" squeezed in.

1. **Bottom bar.** Remove the toolbar row under the header. Put a bottom bar on the lighttable (inside the safe area, above the gesture bar), in this order: on the **left** the grid/list switch; then the **filter** pill and the **sort** pill (short text, ellipsised, never cut mid-word, a fixed max width each); on the **right** "− n/row +". The "14 of 14 images in the collection" line becomes a small count inside or just above the bar (one line, muted). Everything fits on a 360 dp wide phone without clipping; test at 360 and 411 dp. The bar uses the same height, radius and padding tokens as the darkroom bottom tabs.
2. **Settings icon.** The header still shows the old sun-like icon. Use a real cog (gear with teeth and a hole) in `ui-icons` and use it in every place that opens settings. Check by screenshot that it reads as a cog, not a sun/brightness icon.
3. **Image open in the darkroom.** The photo currently loaded in the darkroom must be highlighted in lighttable, as darktable does: when coming back from the darkroom that photo is the selection (accent rim) and scrolled into view, so the right drawer acts on it. If the user then changes the selection, the darkroom photo keeps a lighter tile background so it stays recognisable.
4. **Tile tidy-up** (same screenshot): portrait photos are not centred and the image overlaps the star row (last row, second tile); every photo fits inside the tile's image area, centred, letterboxed. The badges "edited · v1 · not synced" crowd the top row: make them compact chips on one line inside the tile padding, "not synced" as a small sync-off icon instead of words.

Tests: screenshot tests for the bottom bar at 360 and 411 dp (grid and list), the cog, the returning-from-darkroom highlight, a portrait tile. Merge rule: p2a, p2c, apk-only green. Short PR description.
