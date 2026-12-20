# P13c: the setup checks the phone, and a guided walk after it

Owner's ask (20 Dec 2026): "Update and refine the tutorial and first setup flow, have it check for phone capabilities
and optimal settings etc and guide the user after the setup to show them around the app."

Builds on P13a (setup + tours, `docs/briefs/P13a-first-run-tutorial.md`) and P13b (pictures, groups side, tone
samples, `docs/briefs/P13b-tutorial-visuals.md`). Read both first. Every rule from them still holds, above all the
owner's: **every choice needs a plain sentence plus a picture of what it does, and pictures are the real app drawn
small, not abstract blocks**; lists say whether they are a choice or information; everything follows every theme and
variant; English and Italian strings (`python3 -I tools/l10n/check-strings.py`).

Two packages, two branches, built in parallel. Both touch `ui/Setup.kt`; keep edits to it local (new composables in new
files where possible) so the second to merge has a small conflict.

---

## P13c-1 `p13c-1-phone-check`: "your phone" step

### What the person sees
A new setup page **"your phone"**, step 4 (after welcome, theme, layout; before photos), so the GPU test it can start
runs in the background while the person goes on with the next pages. It reads the phone and says, row by row, in plain
words: what was found, what it means for editing, what the app recommends, and what is set now.

| row | found from | recommendation (the app's setting it changes) |
|---|---|---|
| memory | `ActivityManager.MemoryInfo.totalMem`, `ProcessingResources.ramClass` | processing memory (`ProcessingResources.Choice`): default for every class; "small" below 3.5 GiB reported. Show "darktable may use about N GB of M" from `ProcessingResources.plan(...)` (picture: a bar of the phone's memory with darktable's share) |
| processor | `Runtime.availableProcessors()`, `Build.SUPPORTED_ABIS[0]`, `Build.SOC_MODEL` (API 31+) | information only (say it is information) |
| GPU | `OpenClLibraries.probe()` (no engine needed): any OpenCL library loadable? | driver found: a "test the GPU" button that runs `Processing.setGpu(true, …)` (the same check as settings, test photo fetch included); progress line while it runs, result when done (on / off with reason / slower with "use anyway" left to settings). No driver: **"not available on this phone"** (the `SetupGpu.UNAVAILABLE` state P13a never passed) |
| storage | free bytes of the app's files dir (`StatFs`) | thumbnail cache size (`thumbnailCacheMb`): ≥ 32 GB free 1024, 8 to 32 GB 512 (default), 2 to 8 GB 256, below 2 GB 128 |
| screen | smallest width dp | information: phone or tablet layout is used (the tablet darkroom is automatic) |
| battery saver | `PowerManager.isPowerSaveMode` | information: "renders are slower while battery saver is on" (only when on) |
| photo access | all-files access granted? (already in `SetupUi.allFilesAccess`) | the existing all-files button, or "granted" |
| performance preferences | check `docs/inventory/preferences-mapping.md` for desktop preferences the phone already carries that trade quality for speed (for example "prefer performance over quality", "demosaicing for zoomed-out darkroom mode") | on phones in the smallest memory class recommend the faster choice; otherwise desktop's default. Only preferences that exist in the app today; do not add new engine settings |

Below the rows: **"use the recommended settings"** (applies every recommendation at once; rows already at the
recommendation show "recommended ✓"), and each row with a choice opens its list as the other pages do. The GPU section
moves out of the extras page into this page (extras keeps AI, export defaults, colour space).

The ready page's summary gets a "phone" row (memory choice · GPU state · cache size) that goes back to this page.

### Model (plain Kotlin, testable)
- `PhoneProfile` (data class: totalRam, cores, abi, soc, freeBytes, smallestWidthDp, powerSave, gpuDriver) in
  app/darkroom; the app fills it from Android (app-engine), tests give fakes.
- `PhoneAdvice.recommend(profile, prefs, processing): List<Advice>`: each Advice has the setting, the recommended value,
  whether the current value matches, and its text resources. Unit-test every threshold.
- `SetupActions` gets `onMemory`, `onGpuTest`; `SetupUi` gets `phone: PhoneProfile?` and the processing state
  (busy text, note, gpu). The memory choice applies at the next start, as in settings: say so on the row.

### Tests
Unit tests for `PhoneAdvice` (every class and boundary). Screenshot tests of the page for: a 12 GB phone with a GPU
driver, a 4 GB phone without, the GPU test running, the GPU test finished (on, and off with reason), battery saver on;
in darktable, modern and sumi; one Italian cut-off test. Existing setup tests updated for 10 steps.

---

## P13c-2 `p13c-2-walkthrough`: a guided walk right after the setup

Today "show me around" marks the two tours due; the lighttable tour starts, then the person must find the darkroom on
their own and its tour starts there. Make it one connected walk that **waits for the person to do things**:

1. **No photos yet**: the walk's first stop points at the way to add a folder and waits until photos show. It also
   offers **"try it with a sample photo"**: fetches the CC0 raw already credited in `docs/credits/tone-samples.md`
   (raw.pixls.us file 3570, check its SHA-256) into the app's own folder and adds it to the library, so a person
   without raws on the phone can still follow the walk. Credit line stays in settings › about.
2. Lighttable tour as today, ending with an **action stop**: "your turn: double tap a photo to open it" (text from the
   gestures as set), finger cue on the first photo, no "next" button; it advances when the darkroom opens. "skip" stays.
3. Darkroom tour as today, then action stops: **"try it: move a slider"** (pointing at exposure in modules mode, the
   exposure slider in simplified mode; advances on the first edit), then **undo** (points at undo, advances when used or
   on "next"), then **export** (its own stop in every theme: the known P13a gap for darktable/sumi), then **back to the
   lighttable** (advances when the lighttable shows).
4. A closing card: "you're set", where the tour lives again (settings › about › tutorial), and the first-steps card.

**First steps card** on the lighttable, shown after the setup until dismissed or done: a short list ticked
automatically as the person does each thing: open a photo, make an edit, see the original (⋮ › show original), export
a photo, apply a style. Each item tells where it is. Stored in `TutorialStore` (new part keys; the file format stays
JSON with unknown keys kept). Dismiss = "hide"; settings › about › tutorial can show it again.

Model: action stops are `TourStop`s with a `waitFor` condition (an enum of events the app reports: DARKROOM_OPENED,
EDITED, UNDONE, EXPORTED, LIGHTTABLE_SHOWN, PHOTOS_PRESENT) instead of a next button; the app's state feeds the events
to the tour host. A walk left in the middle resumes at its last unfinished stop (today a tour restarts from its first
stop).

Also fix the known P13a gap: a stop body longer than two lines must not be cut (measure in the Italian tests).

### Tests
Unit tests for the walk order per layout and for `waitFor` advancing; screenshot tests of each action stop in
darktable, modern, sumi (and simplified mode for the slider stop); first-steps card with 0, 2 and 5 items done;
Italian cut-off tests.

---

## For both
- CI only (see CLAUDE.md and the repo's CI notes): push the branch, dispatch `p2a-app`, then `apk-only` a few minutes
  later. Report "TOTAL tests N failed M" from the job log, and the screenshot release tag.
- PR description in the repo's format; open questions go there.
