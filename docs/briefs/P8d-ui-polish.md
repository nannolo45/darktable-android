# P8d · UI polish round after the owner's phone test (1 Dec 2026)

Branch `p8d-ui-polish` from `main` (160a0f2 or later). One pull request. Read `CLAUDE.md`, PLAN.md 3.6 (tokens/icons) and the P8a/P8b briefs for context. Darkroom skin names below: `darktable`, `modern`, `l1` (shown to the user as "lightcraft-style" today).

The owner tested main 160a0f2 on the phone. His points, with the reviewer's decisions. Do all of them; if one is not possible, say so first in the PR with the reason.

## 1. Remove the old photo list screen
The screen with "dt-… | open photos | lighttable | settings | ⋮", the LightPhotoLibrary status card with "sync now" and the list of files "edited here, not synced yet" goes away. Lighttable is the start screen.
- Move what only lived there: "open photos" (import) goes into lighttable's left drawer (top of the collections/import panel). The LightPhotoLibrary status line + "sync now" goes into the left drawer as its own LightPhotoLibrary section, shown only when LPL is set up. Per-photo actions of that list that lighttable does not have yet go to the right drawer ("selected image[s]"). "Not synced yet" shows as a small badge on the lighttable thumbnail (like "edited"), only with LPL set up.
- Back from the darkroom returns to lighttable. Nothing else may still navigate to the removed screen; delete its code and its screenshot tests (replace with lighttable ones where they covered behaviour).

## 2. Settings icon
Everywhere settings is a text button, use the normal cog icon from `ui-icons` (add a cog there if missing). Lighttable header: the cog that is there now stays the only settings entry.

## 3. Lighttable filter/sort bar like LPL's phone toolbar
Replace the row "all ● ● ● ● ● sort: filename ↑" with LPL's phone toolbar pattern (LPL PR #22): one row of pills with the current state in words — a **filter pill** ("all", "★3+ · red, blue", …) that opens a sheet with rating and colour-label filters, a **sort pill** ("filename ↑") that opens the existing 3-level sort sheet, and on the right a **grid/list switch** plus "− n/row +" (the existing column control, moved here). Pills use the same height, radius and spacing tokens as the rest of the app; the active filter pill gets the accent.

## 4. Lighttable drawers
- Give the two drawers different icons: left = library/collections (folder-stack style icon), right = selected image(s)/info (an "image info" or tune icon). Both drawn in `ui-icons`.
- Use the space: drawer width ~85% of the screen on phone, full-width rows inside, one consistent horizontal padding for every row and section header (today metadata fields "title/description/creator…" sit outside the left margin and rows are inset differently). Rating buttons 0–5 and reject spread across the full row width; colour labels evenly spread.
- The right drawer shows the current values of the selection: rating, colour labels (and any other toggles) of the selected photo are selected and highlighted with the accent by default. With several photos selected: a value shared by all is highlighted; a value only some have is shown "mixed" (accent outline, no fill).
- Styles in the right drawer: show them grouped by folder like darktable (style names split on "|"), collapsed folders, not one flat list. Localised segments: darktable's built-in names carry `_l10n_` prefixes (e.g. `_l10n_darktable|_l10n_camera styles|Canon|EOS R6`); show them without the prefix, as darktable does (`dt_util_localize_segmented_name`, translate if a translation exists, otherwise strip the prefix). Reuse the darkroom's styles grouping if it already does this; the darkroom styles tab must do the same (the owner reports styles "open the full list without folder grouping" — check both places).

## 5. Selection in lighttable
- Selected photos get an accent rim (border token, accent colour) around the whole tile.
- The owner did not find how to select more than one photo. Today: long press selects, then taps toggle. Make it discoverable: while a selection exists, the header shows "n selected" with **select all**, **select none** and **invert**; the first long press shows a one-time hint "tap more photos to add them". Keep long press as the way in.

## 6. Darkroom modules list (l1 skin, check the others too)
- Tapping the power icon of a module row toggles that module on/off (history item as on desktop) and does **not** open the module. Tapping the rest of the row opens it. Generous touch target for the power icon (≥ 48 dp) so the two do not get confused.
- The mask icon on a module row (circle, the "display mask" control as on desktop darktable): tapping it must do something. Make it toggle darktable's "display mask" for that module on the photo (yellow overlay as on desktop) and show that state with the accent; if the module is not the focused one, open the masks tab on that module's mask instead. The owner says "show mask" currently does nothing — find where that control is and fix it.

## 7. Masks tab = list of masks
Replace the current masks tab (module picker + off/uniform/drawn/… + opacity + blend + "no shapes yet") with:
- A list of the masks present in the current edit: one row per module instance that has a drawn, parametric or drawn & parametric mask, showing the module name, mask type, number of shapes and an eye toggle (display mask). Under each, its shapes (expandable).
- Tapping a row selects that mask: its shapes show on the photo for editing, and a detail view opens with the existing controls (mask type, opacity, blend mode, refinement, parametric sliders, shapes). Back returns to the list.
- A clear "+ new mask" button at the top: pick the module (default: the focused module), then shape (brush, circle, ellipse, path, gradient) or parametric; then draw.
- Empty state: "no masks in this edit yet" plus the + button.
Follow darktable's mask logic (manual: darkroom › masks); data and XMP output unchanged.

## 8. Two skins only: "darktable" and "modern" (owner, 1 Dec, replaces the first version of this item)
- Keep two darkroom layouts: **darktable** (as now) and **modern** = today's `l1` ("lightcraft-style"). Remove today's `modern` (M1) skin from the choice and delete its code where nothing else uses it.
- Migration: a stored `modern` (M1) or `l1` value both open the new "modern"; keep reading the old stored values. No "lightcraft" left in user-facing text.
- Add **light and dark mode** for each skin: a theme setting (dark / light / follow system, default dark) in settings. Light colours come from new token sets in `ui-theme`, no literals; photo areas stay neutral grey. Screenshot tests for both skins in both modes.

## 9. Layout controls into settings
The grid/list (and similar) layout switches for modules and styles in the darkroom move to Settings › darkroom (or the touch skin's section). Remove them from the darkroom panels and "more".

## 10. Active tab = accent
Every tab-like control shows which one is open with the accent (fill or underline as the token set says): settings sections/tabs, lighttable | darkroom header (the current view in accent, not only bold), drawer section headers that are expanded, darkroom bottom tabs (already), module group rail (already), skin choice in settings. One shared composable for it, not per screen.

## 11. Margins
Audit margins and paddings across the app: every screen and sheet uses the same horizontal page padding token, same gap between rows, same inset for section headers and their content; nothing touches the screen edge unless it is a full-bleed photo/grid. Add a token if one is missing instead of a literal. Fix what you find; list the screens touched in the PR.

## Tests and merge
- Update/add screenshot tests for: lighttable start screen with the new toolbar, selection rim + "n selected" header, both drawers (single and mixed selection), styles grouped, modules list power tap (toggles, does not open), mask icon, masks list (empty, two masks, detail), settings with cog/tabs. Emulator tap tests where an existing scenario covers it (power tap, masks list, select all).
- Merge rule (owner, 1 Dec): p2a, p2c, apk-only green (plus engine+g0 if `engine/` changes); p2b not needed.
- PR description per CLAUDE.md, with before/after screenshots paths. Save tokens: no long logs in the PR, no full-suite reruns unless something you touched failed.
