# Brief P9a: the LightPhotoLibrary bridge as an add-on inside the LightPhotoLibrary shell app

Design: `docs/design/lpl-addon.md`, option 3, with one change decided by the owner: the add-on is **not a new APK**. It
goes into the existing LightPhotoLibrary shell app (module `app/lpl-shell`, brief P2c). One LightPhotoLibrary app on the
phone = browse LightPhotoLibrary full screen + the bridge to darktable. The darktable app ships with **zero LPL code**
(no dependency on `:lpl`).

## Items (the design's "Order of work")

1. **Sidecar naming out of `:lpl`.** `VersionFiles`, `VersionFolder` (darktable's version sidecar names) and the LUT
   folder (`LutFolder`, darktable's `lut3d/def_path`) move to a small pure-Kotlin module `:sidecars`. `:darkroom` and
   `:library` no longer depend on `:lpl`. LPL-only screens that lived in `:darkroom` (shared styles review) move out.
2. **One host interface.** Every remaining direct LPL use in the darktable app (AppViewModel, LighttablePage,
   AppLibrary, AppExportDelivery, MainActivity, the darkroom's LPL version/cover menu, shared styles review, LUT files)
   goes through one interface. P8h leftovers: with no bridge, "export to LightPhotoLibrary" and the darkroom's LPL
   version/cover actions do not show.
3. **AIDL contract module** `app/lpl-api` (AIDL + Parcelables, no logic), shared by both APKs: events add-on → darktable
   (photoArrived, photoRemoved, status model, openRequest, shared styles / LUT files offered as files), requests
   darktable → add-on (remove → Removed / Unsynced / OpenInDarkroom, syncNow, openInLpl, stopIncoming, showSettings,
   opened / left / edited), the editor callback (isOpen, openVersion, xmpReadOnly, writeIfOpen, reloadIfOpen,
   renderPreview). Files cross as `content://` URIs with per-URI grants from a provider in the add-on. Bound service
   protected by a `signature` permission; both APKs signed with the same key. An int API version both check.
4. **The shell app hosts the bridge**: `:lpl`, its sync service and job, heartbeat, server form + password / Keystore,
   hand-off screen, the `lpldt://` intent filter, LPL settings, shared styles review, LUT sync. Engine work (preview,
   thumbnails) stays in darktable and is asked for over the callback. darktable not running: the add-on still syncs XMPs;
   previews wait (decide and document).
5. **darktable app detects the add-on** (package query + bind). Present and bound: LightPhotoLibrary module (badge
   "add-on"), lighttable strip (setting kept), arrival banner, "open in LPL", export to LPL, darkroom LPL menu. Absent:
   nothing LPL anywhere; Settings › add-ons shows "LightPhotoLibrary: not installed" with a short note. The P8h switch
   becomes "use the LightPhotoLibrary add-on" (on by default when installed).
6. **Migration of an existing install**: on first run with both apps, darktable offers (consent screen) to hand its LPL
   work folder and server store to the add-on, moves them over the provider / IPC, verifies, then deletes its copies.
   Nothing with an unsynced edit may be lost; a test covers it.
7. **LPL web link**: LPL's "Edit on this phone" (`web/src/devices.ts`, `phoneEditLink`) targets `package=app.dtandroid`;
   it must target the shell app's package. Change in the LPL repository (branch `p9a-link-to-addon`, own PR); the shell
   app keeps accepting the old link shape.
8. **PLAN.md section 4**: the intent package change and the add-on IPC are written in (agreed in advance by the
   reviewer).

## Process

Small commits; short checks only (JVM tests of touched modules, compile of both APKs; no long emulator runs). If too large
for one pull request: P9a-1 = items 1–2 (no behaviour change, mergeable alone), P9a-2 = items 3–8.
