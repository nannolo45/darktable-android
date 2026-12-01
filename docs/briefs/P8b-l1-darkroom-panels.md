# Brief P8b: lightcraft-style darkroom, less scrolling (divider, tabs, views)

Owner's request (30 Nov 2026), from phone use of the lightcraft-style (L1) darkroom: let the strip between photo and
panel be dragged; give history its own tab; let the user choose the bottom tabs; separate "more" better and give its
items icons; offer grid or other non-list views for modules and styles. Mockups approved with "build from the mockups".
Scope: **the L1 skin** (`app/darkroom/.../ui/l1/*` and what it calls). Shared components (`ModuleList`, `StylesPanel`,
`HistoryView`) may gain the new views as parameters; the darktable and modern skins keep their current behaviour
unless a change is free and harmless (say so in the PR).

Branch `p8b-l1-darkroom-panels` from `main`. One PR. Another agent works in parallel on P8a (lighttable, library,
settings page library entries): **do not edit** the lighttable/library code; in the settings page add only your own group
or entries inside "interface" and keep the diff there small.

## 1. Draggable divider between photo and panel
- The panel's top (grabber + panel title + the photo's sync/status line, today "edited here, not synced yet" above the
  panel) becomes one handle row. Dragging it changes the panel height live; on release it snaps to the nearest of
  five stops:
  1. **full photo**: panel, filmstrip, top bar and tab bar hidden; the photo fills the screen (zoom/pan still work). A
     tap on the photo (not a pan) or system back returns to the previous stop. Reached by dragging below the
     "photo" stop.
  2. **photo**: only the handle row above the tab bar.
  3. **split** (today's height, the default).
  4. **tools**: about 60 % of the space between top bar and tab bar.
  5. **full tools**: the photo shrinks to a strip of about 96 dp.
- The filmstrip hides itself while the photo area is shorter than it needs (~360 dp) and comes back when there is room.
- Double tap on the handle toggles split ↔ tools. A short label of the stop's name may show while snapping.
- The handle must not fight the panel's own vertical scrolling (drag only from the handle row) nor Android's gestures.
- While dragging, the photo is re-fitted, not re-rendered at full quality until release (use the existing drag/preview
  path).
- Remembered: one height for every tab (default) or per tab, per the setting below.

## 2. Bottom tabs: history tab, choosable tabs, new "more"
- New tab **history** (icon: clock): snapshots row at the top (existing snapshots: take, show split view, delete),
  a **scrubber** slider over the whole history (0 = original … n), drag = `history_goto` live (navigation only, as the
  engine contract says), and the list below with two modes: **steps** (today's list, compact rows ~40 dp) and **by
  module** (consecutive and repeated items of the same module instance folded into one row with ×n; tap goes to the
  latest step of it). Undo/redo and "compress history stack" stay available (top bar / row actions).
- **Choosable tabs** in settings › interface › "darkroom bottom bar" (L1 only): up to 5 slots, "more" always last and
  always present; candidates: styles, modules, masks, history, snapshots, quick access, copy & paste, export, versions,
  module layout. Add / remove / reorder (up/down buttons are enough; drag optional). Live preview of the bar on the page.
  Options: labels under icons (always / selected tab only / never); panel height (same for every tab / remembered per
  tab). Default bar: styles · modules · masks · history · more.
- **"more"** shows everything that is not on the bar, in three sections with headers: **this photo** (snapshots,
  versions, export, image information), **copy & paste** (copy, selective copy, paste, selective paste, paste onto
  photos; disabled when not possible), **workspace** (module layout with the current name, quick access, settings).
  Every item gets an icon from `ui-icons` (add icons there, stroke style matching the existing set). Default
  presentation: **icon grid** (4 per row, label under the icon); setting "more as list" gives a sectioned list with the
  same icons. Items on the bar don't repeat in "more".

## 3. Modules tab: module layout in the header, three views
- Header row of the modules tab: **module layout** name with ▾ (opens the existing layouts menu, the same as "more ›
  module layout") and a **view switch**: list · grid · rail. The choice is remembered.
- **list**: today's view.
- **grid**: the groups (active, quick access, the layout's groups) as chips that **wrap** onto several lines (no
  sideways scrolling, owner's rule), then the chosen group's modules as tiles, 3 per row: power state (on = accent
  fill/outline), name (instance name if renamed), instance count ×n, mask mark. Tap a tile = the module opens in the
  panel with a back row "‹ <group>"; long press = power toggle. Quick access opens its panel as today.
- **rail**: a vertical rail of the groups (icon + short name) at the left, ~84 dp, and the chosen group's modules as
  rows beside it; tap opens the module as in grid.
- Search (if the layout shows it) stays above the content in every view.

## 4. Styles tab: preview grid and folders
- Header: filter field and view switch list · grid (remembered).
- **grid**: 3 per row; each style tile shows **the current photo rendered with that style** (small thumbnail, made in
  the background through the engine without touching the photo's history: render on a scratch copy / temporary apply
  and revert, whatever the bridge allows cleanly; cache by style + photo + history hash; show a placeholder until
  ready; never block the UI). Style folders (darktable's `|`-separated names, e.g. "darktable" with 534) are folder tiles
  with a count; tap opens the folder with a "‹ folder" back row. Favourites (existing star) come first.
- Tap a style (both views) = **preview on the photo** with a bar: cancel · append · apply (darktable's style modes); the
  history is not changed until append/apply. Create style… and import… stay at the end.
- If live preview of a style on the photo is too slow on the phone (> 1.5 s on the reference measurement in CI on
  x86, report the number), keep the tap = apply behaviour with undo and say so.

## 5. The ⋮ menu becomes the file menu, "more" the edit menu (addendum, 30 Nov 2026)
Approved by the owner (mockup "B · split by meaning"); reviewer's addendum to this package.
- The darkroom ⋮ menu (Overlay.HostMenu in ui/Sheets.kt, plus the host actions from app-engine MainActivity) becomes
  the **file** menu; "more" becomes the **edit** menu. L1 skin; other skins may share the new HostMenu if harmless.
- ⋮ opens a sheet that drops down from the top bar (title: file name, right-aligned hint "the file"), sectioned lists
  with icons from ui-icons:
  - **LightPhotoLibrary** (only for LPL photos): sync now (with the photo's sync state as the row's value, e.g. "not
    synced yet" / "synced"), open in LightPhotoLibrary.
  - **share & save**: export… (value: current export summary, e.g. "JPEG · 2048"), share… (Android share sheet with
    an exported JPEG; reuse export to a temp file), JPEG to a file…, save XMP….
  - **this file**: versions (value: count; opens the existing versions/duplicate sheet), image information.
  - "styles…" is removed from this menu (styles is a tab).
- "more" (section 2) changes accordingly: **copy & paste** (copy, selective copy, paste, selective paste, paste onto
  photos) and **workspace** (snapshots, module layout, quick access, settings). Versions, export and image info are no
  longer in "more" (they are in ⋮). The "choosable tabs" candidates stay as in section 2.
- Tests: screenshot of the ⋮ sheet (LPL photo and local photo) and the new "more"; the emulator scenario opens ⋮ →
  versions and ⋮ → export.

## Look
Tokens and icons only (CLAUDE.md rule 5); accent and surfaces from the L1 token file; new tokens for tiles, rail,
handle go into all three token files.

## Not in this package
Gestures on the photo for switching photos; a culling view; moving these features to the other skins.

## Acceptance
- Unit tests: snap logic (every stop, hysteresis, full-photo return), tab configuration (limits, "more" last, persistence,
  items not duplicated in "more"), history folding by module, style folder tree, style-preview cache keys.
- Screenshot tests (L1): each of the 5 stops; history tab both modes; settings bottom-bar page; "more" grid and list;
  modules list/grid/rail incl. an open module from grid; styles list/grid incl. a folder and the preview bar.
- Emulator scenario (p2b): open a photo → drag the handle to "tools" and to "full photo" and back → history tab, scrub
  to step 1 and back to the end (photo changes, history unchanged after) → modules grid, open exposure from a tile,
  change it → styles grid, preview a style, cancel (history unchanged), apply (history +n) → settings: put "snapshots"
  on the bar, check it shows and is gone from "more".
- All workflows green (p2a, p2b, p2c, apk-only; engine/g0 only if the bridge changes).
- No personal data in committed files.
