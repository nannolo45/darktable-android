# Brief P8h: LightPhotoLibrary in one place, live arrivals, delete fix, easier multi-select, LPL as an add-on

Owner's feedback from the phone test of `ea67ca6` (4 Dec 2026). Design: mockup option A, plus option B's lighttable
progress strip as a setting.

## Items

1. **One place for LightPhotoLibrary.** Remove the LPL section from the RIGHT drawer. The LEFT drawer's
   "LightPhotoLibrary" module (collapsible, desktop-style header, badge "add-on" instead of "app") becomes the only one
   and contains: a status line with a dot (device name, connected/offline, auto-sync); INCOMING (from LPL):
   "↓ n of N photos", a progress bar, the current file name and MB done/total, ETA if easy, buttons "show them" (sets the
   collection to the arrived photos / the LPL roll) and "stop" (the existing stopBatches); OUTGOING (to LPL): edits being
   sent with their step (sending edit / rendering preview / sending preview) and a bar, "N edits not synced yet";
   buttons "sync now", "settings…"; and when photos are selected, a "selected · n" part with "sync selected" and
   "open in LPL" (what the right-drawer section did). The data already exists: LplAgent.batches / transfers views,
   agent.steps, photo records, isDirty.
2. **Lighttable activity strip (setting, default on).** While transfers run: a thin progress bar under the lighttable
   header plus one short line ("↓ 3 of 12 from LPL · ↑ 1 edit sending"); tapping it opens the left drawer on the LPL
   module. Setting: "show LightPhotoLibrary progress in the lighttable" (on/off). Thumbnails of photos still arriving
   show a small progress bar / "waiting".
3. **Arrivals appear without restarting.** LPL photos entered the lighttable only through AppLibrary.rescan() (app
   start, manual rescan, paste). When a photo arrives (batch job ARRIVED in LplAgent.runEditJob, take() completing,
   hand-off downloads) it is indexed at once (scan of that photo's work folder, or a debounced rescan of the LPL roots)
   so the grid updates live. Arrived photos outside the current collection: a banner "N photos arrived from
   LightPhotoLibrary · they aren't in the current collection" with "show them" / "not now".
4. **Delete bug.** Photos deleted with multi-select → delete… stayed in the lighttable, could still be opened in the
   darkroom, and were still there after closing and reopening the app. AppLibrary.delete returned on the first LPL photo
   that was Unsynced or OpenInDarkroom (the rest of the list silently skipped); the photo last opened in the darkroom
   may count as open; the index rows and thumbnails of a removed photo must really go; the darkroom/filmstrip must not
   re-download or keep showing a removed photo. Fix: process every photo, collect problems, show one clear result
   ("deleted 5 · 2 not deleted: edits not synced yet — sync first / delete anyway"), close the darkroom session of a
   photo being deleted when not on the darkroom screen, removed photos vanish from grid, filmstrip and darkroom, and
   do not come back after a restart. Unit tests reproduce the bug first.
5. **Easier multi-select.** A "select" button in the lighttable bottom icon bar (after per-row): tapping enters
   multi-select (LtSelection.enterMulti / multi mode); the multi-select header shows the count, "all", "delete…" and ⋮
   (other actions on the selection), ✕ = done. Long-press stays. Selected thumbnails get a check circle.
6. **LPL bridge as an optional add-on** (runtime switch now; a separate add-on app later). Settings gets an "add-ons"
   section with a "LightPhotoLibrary bridge" switch. Off: no LPL module, strip, banners, "open in LPL", no
   heartbeats / network / background sync / WorkManager jobs, LPL settings hidden ("bridge settings…" only when on).
   Fresh install: off. Existing installs with a server configured: on (migration). An `lpldt://edit` link while off
   offers to turn it on. Photos already on the phone stay. All LPL code stays behind one boundary (the `:lpl` module
   plus one small host interface in app-engine); `docs/design/lpl-addon.md` describes that boundary and what a
   separate add-on app would need (IPC choice, what crosses it), without building it.

## Process
- Short checks only: unit tests of the touched modules and compile; no long emulator tests.
- Update screenshot tests that change.
