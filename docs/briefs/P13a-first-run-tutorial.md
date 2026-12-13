# P13a: first-run tutorial (setup + guided tour)

Owner, 13 Dec 2026: "plan a full tutorial when one first installs the app (or if a user has never gone through it
before) that helps the user set up the main options (default tone mapper, folder to pick up photos, folder for
storage, theme, … every main base covered) and explains the ropes of it (depending also on the layout chosen)."

This brief is the plan. It is built in two work packages, each one branch and one pull request:

- **P13a-1 `p13a-1-setup`**: the setup (part A), the tutorial store, the settings entries.
- **P13a-2 `p13a-2-tour`**: the guided tour over the real screens (part B).

## 0. What exists today (read these first)

- `app/darkroom/.../ui/FirstRun.kt` (`FirstRunScreen`, 4 steps: what the app is, folders + all files access + LPL
  server, skin, ready), `app/app-engine/.../FirstRunHost.kt` (`FirstRun.due/markDone/reset`, marker file
  `settings/first-run-done`), `AppViewModel.startFirstRun/endFirstRun/firstRunStep`, `Screens.kt FirstRunPage`,
  `MainActivity` (starts it when due; system back steps back), settings › library › "show the first run again"
  (`SettingsActions.onFirstRun`). Tests: `P8a2FirstRunScreenshotTest`, `P9bPlainScreenshotTest.firstRunWithoutLpl`,
  `P8a2ScenarioTest`, `HangGuard` (marks it done so instrumented tests never meet it).
- Settings model: `AppSettings.kt` (`AppPrefs`: skin, theme variant, language, gestures, `workflow`, `longPress`,
  `writeXmpNextToPhoto`, `includeSubfolders`, `ignoreNonRaw`, …), `L1Settings.kt` (`L1Prefs`: `groupsPlacement`
  TABS/STRIP for the darktable and sumi themes, `modulesView` LIST/GRID/RAIL and the bottom `bar` for modern and soft,
  `simplified`), `Exports.kt` (`ExportSettings.folder`: "this device" folder, picked with `exports.pickFolder`, null =
  Pictures/darktable), `engine-api PixelWorkflow` (sigmoid default, filmic, AgX, spektrafilm, display-referred, none).
- Settings UI building blocks (use them, no new row styles): `ui/SettingsRows.kt` (`DtSection`, `DtSettingRow`,
  `DtSwitchRow`, `DtSectionBody`), `SkinChooser` (ui/Common.kt), `ThemeChooser`, `LanguageChooser`, `DtChoice`.
  Every new settings row needs an entry in `settingsIndex()` (SettingsScreen.kt).
- Layouts: `DtTheme.l1.layout` is true for the modern and soft themes (phone darkroom with a bottom bar of tabs, a
  divider with stops, "more"); false for darktable and sumi (desktop-like panels: view switch "lighttable | darkroom",
  bottom tabs modules / masks / history / versions, module groups as tabs or as a strip, `PhoneWorkspace` in
  ModuleList.kt). "simplified" (ui/SimplePanel.kt) replaces the module list by Lightroom-style sliders in either.
- Gestures: `Gestures.kt` (`NavView`, `NavGesture`, `NavAction`, `Gestures.action(view, gesture)`, `PanelClose`).
- Strings: every text is a string resource with an Italian twin (`values-it/`); new file `p13a_strings.xml` in both.
  `python3 -I tools/l10n/check-strings.py` must pass.

## 1. When it shows

One store, `settings/tutorial.json` (new class `TutorialStore` in `app/darkroom`, pure Kotlin, file may be null in
tests; same atomic write as `AppSettings`):

```json
{"version": 1, "setup": "done|skipped", "tour_lighttable": "done|skipped", "tour_darkroom": "done|skipped"}
```

A missing key means "never gone through".

- **Setup is due** when `setup` is missing. This replaces `FirstRun.due`: the old rule ("no folder and no server") and
  the old marker file `settings/first-run-done` are no longer consulted, so **people who already use the app see the
  new setup once too**, with their present values filled in (their folders, theme, tone mapper). It is still not
  started on a launch that comes from a LightPhotoLibrary hand-off link (it shows on the next plain launch).
- Leaving the app half way does not finish it: `setup` is written only by "finish" or by "skip setup". On the next
  launch it starts again at the first step (choices already made are kept, they were saved as they were made).
- **The lighttable tour is due** when `setup` is present, `tour_lighttable` is missing, and the lighttable is shown.
  **The darkroom tour is due** when `tour_darkroom` is missing and the darkroom is shown with a photo loaded. The two
  are separate so the darkroom's explanations come when the person first opens a photo, not before.
- "skip setup" also skips both tours unless the person later asks for them in settings. "skip the tour" on the last
  setup step skips both tours.
- Instrumented tests: `HangGuard` writes all three keys as done.

## 2. Part A: the setup (P13a-1)

> **Superseded in part by brief P13b (`P13b-tutorial-visuals.md`, work package P13b-2).** The step list is now nine
> steps and "ready": welcome, theme, darkroom layout, photos, storage, tone mapper, touch: holding a photo, touch: side
> panels and swipes, extras. Every picture is the real app drawn small (`ui/SetupPictures.kt`); the drawings of 2.5
> (`LayoutDiagram`) are gone. The tours' gesture stops show the gesture on the real screen (`TourStop.cue`).

A full-screen flow in place of the present four steps. Header: "step n of N", "skip setup" (one tap, then a short
line on the lighttable: "setup skipped · settings › about › tutorial runs it again"). Footer: back, next (last step:
see 2.9). System back = back one step; on the first step it leaves the app as today. Every choice is **saved the
moment it is made** through the normal settings paths (`AppSettings.update`, `L1Store`, `exports`, `workflowSet`), so
the setup is only another face of the settings and nothing has to be "applied" at the end. Each step shows, in one
muted line at the bottom, where the same choice lives in settings ("later: settings › look").

**Order changed by the owner, 13 Dec 2026 (theme early):** welcome and language, theme (2.4), darkroom layout (2.5),
photos (2.2), storage (2.3), tone mapper, gestures, extras. The sections below keep their first numbering.

Steps (N = 8; step 2's LPL part and nothing else depends on the build):

### 2.1 Welcome and language
Title "darktable on this phone", the two present paragraphs (what the app is; lighttable and darkroom), then the
language choice (`LanguageChooser`: the phone's language, English, italiano). Changing it re-draws the setup in that
language at once.

### 2.2 Where your photos are ("folder to pick up photos")
As today's step 2, laid out with section cards:
- "all files access" explained, its button while not granted, the fallback line.
- The folders already added (path + photo count), "add a folder…" (Android's folder picker; more than one folder can
  be added), each with "remove".
- Two switches: "include the folders below" (`includeSubfolders`), "raw files only" (`ignoreNonRaw`).
- Only in the build with the add-on: "I also use LightPhotoLibrary…" (opens the server form, returns to this step).
- "next" is always allowed; with no folder the last step says how to add one later (as today).

### 2.3 Where things are kept ("folder for storage")
One card per thing the app writes, each a plain sentence plus its control:
- **Edits**: "next to each photo, as darktable does (`photo.raw.xmp`)". Switch `writeXmpNextToPhoto` (default on); off:
  "inside the app only".
- **Exported pictures**: `ExportSettings.folder`: "Pictures/darktable" (default) or "choose a folder…" (the existing
  export folder picker; `exports.pickFolder` must be wired while the setup is shown, as MainActivity does for the
  darkroom). Shows the chosen folder as the export screen does.
- **Photos copied in** (opened from another app, or "copy & import"): today they go to the app's own copy folder and
  that place cannot be chosen. Show it as information only: where they are and that settings › about › storage shows
  their size. **Do not build a "choose the copy folder" setting in this brief**; list it under open questions in the
  pull request with what it would take (where the copy root is defined, what moving it means for photos already
  copied).
- **Thumbnail cache size** (`thumbnailCacheMb`), as a choice row.

### 2.4 Theme
`SkinChooser` (darktable, modern, sumi, soft; the cards already draw themselves in the variant) and, apart from it,
`ThemeChooser` (dark, mid grey, light, follow system). The whole setup re-draws in the chosen theme at once. One
sentence under the cards says what the choice changes beyond colours: "darktable and sumi: the desktop's panels.
modern and soft: a phone darkroom with tabs at the bottom." (this is the "layout chosen" the later steps follow).

### 2.5 Darkroom layout (depends on 2.4)
- darktable or sumi chosen: "module groups": **tabs above the list** / **a strip beside the list**
  (`L1Prefs.groupsPlacement`).
- modern or soft chosen: "modules as": **list / grid / rail** (`L1Prefs.modulesView`); and one row "bottom bar…" that
  says which tabs are on the bar now and that settings › look changes them (no editor here).
- Both: "how you edit": **darktable's modules** (every module, as on the desktop) / **simplified sliders**
  (Lightroom-style sliders that drive the same modules; edits stay darktable edits) → `L1Prefs.simplified`. Say that
  the module layouts menu in the darkroom switches between them at any time.
- Each choice has a small drawn diagram of where things sit (photo, groups, list or bar), made from theme tokens and
  existing icons only (rule 5: no literal colours or sizes). If a diagram cannot be done within the rules, a
  two-line description per choice is enough; say so in the pull request.

### 2.6 New edits: the default tone mapper
"What a photo you have not edited yet starts with" → `AppPrefs.workflow` + `workflowSet`, exactly the setting in
settings › darkroom & processing › new edits. One choice per `PixelWorkflow` value, darktable's order, each with one
line (wording to be checked against the darktable manual, rule 8):
- scene-referred (sigmoid): darktable's default; natural contrast, the easiest start.
- scene-referred (filmic): more control over highlights and shadows, more to learn.
- scene-referred (AgX): smooth highlights and colours near white.
- scene-referred (spektrafilm): film simulation as the base (only if the engine offers it, as settings does).
- display-referred (legacy): the old base curve workflow.
- none: nothing applied; you add the modules yourself.
A muted line: "this changes only photos not edited yet; edits you have stay as they are."

### 2.7 Touch and gestures
Not the whole gestures page: the few that decide how the app feels, each a choice row on the real setting:
- lighttable: "long press on a photo" (`longPress`: select, quick sheet, actions panel, full-screen preview).
- "a panel opened by a swipe closes with": `Gestures.close`.
- A read-only short list "your gestures now", built from `Gestures.action(...)` so it is true whatever is set: how
  the side panels open in the lighttable, how to reach the darkroom, next/previous photo, back to the lighttable,
  undo. One row "all gestures…" is NOT a link out of the setup; it is the sentence "settings › gestures changes each
  one".

### 2.8 Extras (short, all optional, all off or default unless changed)
- "AI features" switch (`aiEnabled`) with its one-line note from settings (only where settings shows the AI group).
- Export defaults in one row each: file format and size (`ExportSettings`), reusing the settings rows.
- GPU: show only the present state in one line ("GPU processing: on / off / not available on this phone"), no
  control (the control and its warnings stay in settings › darkroom & processing).

### 2.9 Ready
A summary card of what was chosen (folders count, storage, theme + variant, layout, editing mode, tone mapper), each
row tappable to go back to its step. Two buttons:
- **"show me around"** (default): writes `setup = done`, opens the lighttable, the lighttable tour starts.
- **"skip the tour"**: writes `setup = done` and both tours `skipped`, opens the lighttable.

### 2.10 Settings entries
New section **"tutorial"** at the top of settings › about (and remove "show the first run again" from settings ›
library):
- "run the setup again" → clears `setup`, starts the setup (present values filled in).
- "show the lighttable tour" → clears `tour_lighttable`, opens the lighttable.
- "show the darkroom tour" → clears `tour_darkroom`; it starts the next time the darkroom is open with a photo (a
  line says so).
All three in `settingsIndex()` with keywords "tutorial guide help onboarding first run" (Italian twins too).

### 2.11 Code shape (guidance, not law)
- `TutorialStore` + a pure `SetupUi` data class + `SetupActions` in `app/darkroom` so every step is a Robolectric
  screenshot test with no engine; the host (`FirstRunHost.kt`, `Screens.kt`, `AppViewModel`) only maps app state to
  it. Keep the names `FirstRun*` or rename to `Setup*`; if renamed, update the existing tests rather than deleting
  them (rule: do not delete a test to make it pass; the old 4-step expectations are replaced by the new steps').
- The step list is data (`enum SetupStep`), so a step that does not apply is left out and "n of N" stays right.

### 2.12 Tests for P13a-1 (short tests, `p2a-app` workflow + `apk-only`)
- Unit: `TutorialStore` (missing file = all due; skip setup = tours skipped; reset of one key; unreadable file = due;
  old marker file ignored). Step list with and without the LPL add-on and AI group.
- Unit: each setup action changes the right setting (in-memory `AppSettings`/`L1Store`).
- Screenshot (Robolectric, one `setContent` per test): every step in darktable-dark and modern-dark; step 2.5 in all
  four themes (it differs by layout); the whole flow in Italian on a narrow phone with the existing cut-off check
  (no clipped label).
- A test that walks next/back through all steps and ends with `setup = done`; one that skips.
- `check-strings.py` passes.

## 3. Part B: the guided tour (P13a-2)

Coach marks over the **real** lighttable and darkroom: a dimmed screen, the thing being explained left clear with an
outline, and a small card with a title, two lines at most, "n of N", **back / next / skip the tour**. Tapping outside
the card does nothing (no accidental actions under the tour); system back = back one stop, on the first stop = skip.
The card sits above or below the highlighted thing, whichever has room, and never covers it. If a stop's target is
not on screen (not laid out), the stop is left out, never shown pointing at nothing.

### 3.1 Model
```kotlin
enum class TourView { LIGHTTABLE, DARKROOM }
data class TourContext(val l1Layout: Boolean, val groups: GroupsPlacement, val modulesView: L1ModulesView,
                       val simplified: Boolean, val bar: List<L1Tab>, val gestures: Gestures, val longPress: LongPressAction,
                       val tablet: Boolean, val lplBridge: Boolean, val hasPhotos: Boolean)
data class TourStop(val id: String, val anchor: String, val title: Int, val body: (TourContext) -> TourText)
fun tourStops(view: TourView, ctx: TourContext): List<TourStop>   // pure, unit tested
```
- Anchors: `Modifier.tourAnchor("id")` records the element's bounds in a `TourAnchors` holder given through a
  CompositionLocal; it costs nothing when no tour runs. The overlay (`TourOverlay`) is drawn by the host over the
  screen (`MainActivity`'s content box), reads the bounds, draws scrim + outline + card with theme tokens.
- Gesture sentences are **generated from the settings** (`ctx.gestures.action(view, gesture)`): the tour says "swipe
  right" only if that is what opens the panel now; if no gesture is set for a thing, it names the button instead.
- Finishing or skipping writes `tour_<view>`; a tour interrupted by leaving the app starts again from its first stop.

### 3.2 Lighttable stops (both layouts; text differs where the screen differs)
1. The view switch "lighttable | darkroom": two views, as on the desktop.
2. The grid: tap selects, a second tap deselects, **double tap opens the photo in the darkroom**; long press does
   `<longPress as set>`.
3. Left panel (collections, import, folders): how it opens `<gesture as set>`; "import" adds photos or folders.
4. Right panel (image information, actions on selection, styles, tags, export).
5. The header's filter and sort controls (rating, colour labels, text) and grid/list.
6. The selection bar that appears with a selection (shown as a card without highlight when nothing is selected), and
   that settings › look chooses its buttons.
7. Settings: where it is; "settings › about › tutorial" shows this again.
With no photo in the library, stop 2 becomes "no photos yet" pointing at import (left panel), and stops 5–6 are left out.

### 3.3 Darkroom stops
Common: the photo (pinch to zoom, double tap fit/100% as implemented, `<gesture>` for next/previous photo, `<gesture>`
undo), the ⋮ photo menu ("show original", snapshots for compare), leaving (tap "lighttable" in the view switch or
`<gesture>`), export.

**darktable and sumi** (`l1Layout == false`):
- bottom tabs: modules / masks / history / versions.
- module groups: as **tabs** above the list or the **strip** beside it (`ctx.groups` picks the sentence and anchor),
  the module layout name ▾ (module layouts menu, where "simplified" also is), the search line.
- a module: tap the header to open, the power switch, the ⋮ of the module (presets, reset, instances), long press and
  drag to reorder.
- the photo/modules split: drag the info line or group tabs up or down to resize the photo.

**modern and soft** (`l1Layout == true`):
- the bottom bar with its tabs as set (`ctx.bar`) and "more"; settings › look changes the bar.
- the divider between photo and panel and its stops (full photo … full tools); tap the photo for full photo.
- modules as list / grid / rail (`ctx.modulesView` picks the sentence), the groups rail.
- styles tab, history tab with the stepped slider.

**simplified on** (either layout; replaces the "a module" stop):
- the sliders drive darktable's modules; group tabs/strip with an icon per group; a slider's state mark (exact /
  tuned / custom / locked) in one sentence; double tap a slider resets it; "save as style…"; the layouts menu
  ("simplified ▾") goes back to the full modules.

Read the real screens before writing stops: a stop may only describe behaviour that exists in the code today. Check
names against `DarkroomScreen.kt`, `ModuleList.kt`, `ui/l1/*`, `SimplePanel.kt`, `Lighttable.kt`, and project rules
(no "before" or "done" button in the darkroom; a tap on the selected photo deselects, double tap opens).

### 3.4 Tests for P13a-2
- Unit: `tourStops` for the 8 combinations (l1 or not × simplified or not × tabs/strip or list/rail samples): right
  stops, right order, no stop of the other layout; gesture sentences follow a changed gesture and a gesture set to
  "nothing"; empty library variant.
- Unit: every `anchor` id used by `tourStops` is attached somewhere (a test that renders the lighttable and the
  darkroom in each layout with the fake engine and asserts each stop of that context found its bounds).
- Screenshot: first and one layout-specific stop in each of the four themes; Italian cut-off check on the card; a
  narrow phone and a tablet.
- The overlay swallows touches outside the card (test: a tap on the grid under the tour selects nothing).
- Existing screenshot tests must not change (no tour = no overlay, pixel-identical).

## 4. Rules for both packages
- Follow CLAUDE.md. Nothing under `upstream/`, no bridge change is needed (if one seems needed, stop and report).
- Build route: push the branch, dispatch `p2a-app` AND `apk-only` on it (the app cannot be compiled locally in a
  cloud container). Judge `p2a-app` by its job log ("BUILD SUCCESSFUL", no "e: " errors, "N tests completed, M
  failed"), not by the run's conclusion (its last publish step fails on main too).
- The pull request lists, item by item against this brief, done / partly / not done, and attaches the new screenshots.
- Out of scope: a chooser for the copy folder (2.3), a gestures editor inside the setup, videos or animated demos,
  any change to defaults.
