# Brief P8a: lighttable, standalone library and release shell (before 5.8)

Owner's decision (30 Nov 2026): before moving to darktable 5.8, make the app complete for someone who does **not** run
LightPhotoLibrary, add a lighttable, and take the test-only additions out of the product. Of four layout directions the
owner chose **B: darktable's own panels**: a header with `lighttable | darkroom`, darktable's left panel and right panel
as drawers, and darktable's top filter bar and bottom toolbar. Behaviour follows the darktable user manual
(lighttable, collections, collection filters, selected image[s], history stack, styles, tagging, metadata editor,
export). Where the phone must differ, say so in the PR.

One agent, **two pull requests in order**, each from `main`:

- **P8a-1** branch `p8a-lab-and-library`: lab branch, cleanup, settings page, standalone library (no lighttable UI yet
  beyond a plain grid used by the tests).
- **P8a-2** branch `p8a-lighttable`: the lighttable in direction B, first run, tablet layout. Start it after P8a-1 is
  merged (the reviewer merges quickly once CI is green).

The darkroom (all three skins) is **unchanged** in this package except for the header switch back to the lighttable.

## P8a-1 · lab branch and cleanup

1. Create branch **`lab`** from `main` at the start (before any cleanup commit) and push it. It keeps every diagnostic
   page and is never merged back. Note in PLAN.md 5 that `lab` exists and what it is for.
2. On `main`, remove from the product app (`app-engine`) every screen and menu entry that exists only for testing or
   measuring: the timings page, the processing page with the speed benchmark and the bundled test RAW, the "about"
   buttons that lead to them. Delete the Kotlin code that only those screens use (`speed/SpeedBenchmark`, `TestRaw`,
   `Timings`, `PerfLog` if nothing else uses it, …) and the test RAW asset from the APK.
   **Keep** what users need: GPU on/off and processing memory move into settings (below); the crash log stays as
   "problem report" (share the last crash and the app's log, nothing else).
3. **Keep test infrastructure on `main`**: the `g0` module and its workflow, the interface-preview `:app` module with the
   fake engine, screenshot and emulator tests are CI tools, not product. Only remove one if no workflow and no test uses
   it, and say so in the PR. Nothing a workflow needs may move to `lab` only.
4. The product APK must not contain a page that is not reachable from the normal UI. List in the PR every screen of the
   product and how a user reaches it.

### Settings page (one page, replaces the "…" menu of the photo list)
Groups, collapsible, darktable wording, lowercase labels:
- **interface:** look (darktable · modern · lightcraft, with a visible selected state), module layout (existing editor),
  quick access panel, lighttable start view (last collection).
- **library:** folders (add, remove, rescan), "write .xmp next to the photo" (default on), "check folders for new
  photos when the app opens" (default on), thumbnails cache.
- **LightPhotoLibrary:** servers (existing server form), sync automatically, only on wifi if the app already has it
  (else leave it out), styles/presets/layouts/LUTs sync (existing switches).
- **darkroom & processing:** use the GPU, memory for processing (moved from the processing page), picture while dragging
  (existing setting if any).
- **export:** defaults for format, quality slider, size, profile, file-name pattern, destination (existing export
  options, stored as defaults).
- **styles, presets & LUTs:** existing styles/presets import and the LUT files page.
- **storage:** cache size with "clear", space used by copied photos.
- **about:** versions (app, darktable engine), licences, problem report.
- Paste mode (append / overwrite) moves to the paste step itself, not settings.
Lab builds (the `lab` branch) may add a "lab" group; `main` has none.

### Standalone library (no LPL needed)
Today a photo from the phone's files is **copied** into the app. Add folders read **in place**:

- Ask for Android's "all files access" (`MANAGE_EXTERNAL_STORAGE`) with a plain explanation (the app is not published on
  Google Play, PLAN.md 1). With it: folders are real paths, the engine opens the RAW where it is, and the XMP is written
  next to it as darktable does (`<file>.<ext>.xmp`, duplicates `<file>_NN.<ext>.xmp`). Without it: fall back to today's
  copy mode and say so in settings. Update the p2c-style permission check in CI if one exists for this APK.
- **Library index** in the app (SQLite; Room only if it is already a dependency, else plain `SQLiteOpenHelper`): one row
  per image and version: path, folder, file name, format, size, file mtime, xmp mtime, date taken, camera, lens,
  focal length, aperture, exposure time, ISO, width/height, rating (−1 = rejected, 0..5), colour labels, tags
  (darktable's hierarchical tags), title/description, edited (history not empty), version number, source
  (`folder` / `lpl:<server>` / `copied`).
  - EXIF from the file (androidx ExifInterface handles RAF, NEF, CR2, ARW, DNG, ORF, RW2, PEF, SRW; anything it cannot
    read gets the engine's `imageInfo` when the photo is first opened).
  - Rating, labels, tags, title, description, history presence: parsed from the XMP with a read-only Kotlin parser
    (`xmp:Rating`, `darktable:colorlabels`, `darktable:history` count/`history_end`, `lr:hierarchicalSubject`,
    `dc:subject`, `dc:title`, `dc:description`). Unit tests with XMPs written by desktop darktable (5.x) **and** by
    this app.
  - Scan: on folder add, on app open (if enabled) and on "rescan"; compare mtimes, never re-read unchanged files.
    Must handle 10 000 photos: measure a scan of 10 000 synthetic rows on the workspace and report it (x86 numbers).
  - Photos from LPL and copied photos join the same index with their source, so one lighttable shows everything.
- **Writing metadata from the lighttable** (rating, colour labels, tags, title, description, rejected): through the
  engine and darktable's own XMP writer, never by hand-editing XML (rule 4). If the bridge has no call that sets image
  metadata and writes the sidecar **without** running the pixelpipe, add one (`dtb_metadata_set(xmp, raw, json)` or
  similar) with a bridge test that desktop darktable's own reader (the engine re-reading the XMP) sees the values, and
  measure its time per photo. An LPL photo whose metadata changed is marked dirty and syncs like an edit.
- **Thumbnails:** embedded JPEG preview for photos without history (fast); for edited photos the existing engine
  thumbnail path, made in the background, cached on disk keyed by path + xmp mtime; size limit from settings.
- A plain grid screen is enough in P8a-1 for tests; the real UI is P8a-2.

## P8a-2 · lighttable in direction B

### Header (all screens of the lighttable)
`[left panel] · lighttable | darkroom · [settings gear] · [right panel]`. `darkroom` opens the last photo (disabled with
no photo). In the darkroom (any skin) the header or the skin's own back control offers `lighttable`; going back returns
to the same collection, scroll position and selection.

### Top filter bar (darktable's top panel)
One row, no sideways scrolling: rating filter (all, rejected only, ★1+ … ★5, unstarred only: the manual's options),
colour labels (toggle each, any/all switch on long press or in the drawer), sort button showing the active sort.
Sort sheet: darktable's sort keys (filename, capture time, import time (= added to the library), last modification,
rating, colour label, camera, lens, aperture, exposure, focal length, ISO, aspect ratio, group, tag), **up to three
levels**, each ascending or descending, and "group duplicates" (versions shown under their original with a badge).

### Grid (file manager)
- Columns 1..8 from the bottom toolbar (− n +) and with pinch; default 4 on a phone.
- Each cell: thumbnail, stars, colour label dots, "edited" mark, version badge, LPL sync state dot for LPL photos,
  rejected shown dimmed with ✕. Overlays follow darktable's "overlays on mouse hover" off by default: show stars and
  labels always (phone has no hover); a setting can hide them.
- **Tap opens the photo in the darkroom. Long press starts selection**; while something is selected, a tap toggles.
  Select all / none / invert in the right drawer's "selected image[s]". The bottom toolbar shows "n selected".
- Quick rating without opening: in selection, the right drawer; one photo: long press → selection of one.
- Scroll position kept per collection.

### Left drawer (darktable's left panel), edge swipe or the left icon
Collapsible modules, state remembered:
- **import:** add folder…, rescan, copy from another app (today's "open photos", kept).
- **collections:** the manual's collection module reduced for the phone: one rule (folder tree with counts · date taken ·
  camera · lens · tag · rating · colour label · format · LightPhotoLibrary (per server, plus "sent to this phone"))
  and up to two "narrow down" rules combined with and. Folder tree like darktable's (expand, counts, tap selects).
- **recently used collections:** the last 10, tap restores rules and sort.
- **image information:** of the last tapped or the single selected photo (the manual's default fields).

### Right drawer (darktable's right panel)
Acts on the selection (or the photo under the last tap when nothing is selected, as darktable's "act on").
- **selected image[s]:** select all/none/invert, remove from library (index only, file untouched), delete (file to
  Android's trash where available, else confirm and delete; never for LPL originals: those are "remove from this
  phone"), duplicate (new version, existing Versions code), reset rotation is out (no flip in v1: say so).
- **history stack:** copy (from exactly one photo), selective copy…, paste, selective paste…, discard history (with
  confirm), compress history. Reuse `CopyPaste` and its batch job; append/overwrite chosen in the paste step.
- **styles:** list with apply to selection (batch job, mode append/overwrite as darktable), create from one photo,
  import. Reuse `StylesPresets`.
- **tagging:** attached tags of the selection, attach/detach, create, hierarchical names `a|b|c`, recent tags first.
- **metadata editor:** title, description, creator, publisher, rights, notes (darktable's default visible fields);
  mixed values shown as `<leave unchanged>` as in darktable.
- **export:** the existing export screen for the selection (destination this device / share / LightPhotoLibrary).
  Add **share** (Android share sheet with the exported files) if it is not there yet.
- Batch jobs show the existing progress line at the bottom with stop.

### First run (no library and no server yet)
Four steps: what the app is; where your photos are (pick folders, with the all-files permission and the fallback
explained; "I also use LightPhotoLibrary" opens the existing server form or can be skipped); choose a look (three
skins, selected state visible); ready → lighttable. Skippable; reachable again from settings → library.
Hand-off links from LPL still work on a fresh install (first run is skipped, the server form appears as today).

### Tablet / wide screen (≥ 840 dp width)
Both panels pinned beside the grid, as on desktop; drawers on phones. Emulator screenshot only (no tablet to test on).

### Gestures
Android's back gesture owns the screen edges: the drawer edge swipe must use `ModalNavigationDrawer`'s own handling or
start ≥ 24 dp from the edge, and system back closes an open drawer first. Say in the PR what you chose and why.

## Look
Tokens and icons only (rule 5). The lighttable follows the active skin's tokens; new tokens (stars, label colours,
thumbnail gaps, overlay scrim) go into all three token files. darktable's colour-label colours: red, yellow, green,
blue, purple.

## Not in this package
Culling/full-screen preview with swipe (next package if wanted), map, geotagging, print, slideshow, grouping beyond
duplicates, flip/rotate from the lighttable, browsing the whole LPL library from the app (LPL stays the place for that),
Google Play.

## Acceptance
- Both PRs: all existing workflows green (p2a, p2b, p2c, apk-only; g0 only if the engine changed).
- P8a-1: unit tests for the XMP reader, the index (scan, rescan by mtime, versions), metadata write through the bridge
  (new C test id registered), settings persistence; an emulator test: add a folder with two public test RAWs, rate one
  from the plain grid, the XMP next to it has the rating and the engine re-reads it.
- P8a-2: unit tests for sort (3 levels, every key, stable), filters (each kind, and/any), collection rules and narrowing,
  recent collections; screenshot tests for the lighttable (grid, both drawers, sort sheet, filter states, selection,
  first-run steps, wide layout) in each skin; emulator scenario: first run → add folder → filter ★2+ → sort by rating
  → open in darkroom → change exposure → back to lighttable at the same place → the cell shows "edited" → select two →
  apply a style → export both to this device.
- Scan time for 10 000 rows and metadata-write time per photo reported (workspace numbers, labelled x86).
- PR description: the screen list (P8a-1 item 4), every place the phone differs from the manual, open questions.
- No personal data in any committed file (no names, device models, private links, personal module layouts).
