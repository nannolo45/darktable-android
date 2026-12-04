# Brief P9b: darktable independent of LightPhotoLibrary, LightPhotoLibrary as an optional add-on in the same codebase

Owner's decision (4 Dec 2026, replaces the "separate add-on app" plan of P9a-2): "I don't need another separate app at all
costs; what I need is for darktable to be independent of LPL and just have it as some sort of add-on, so that I, who use
LPL, can have that link on, but other users can just find their own darktable-only Android version." No separate add-on
app; the LightPhotoLibrary shell app stays what it was before P9a (an LPL web viewer and link handler).

1. **Two builds (Gradle product flavors) of app-engine from the same code:**
   - `plain` ("darktable"): no LPL code at all: no `:lpl`, no `:lpl-ui`, no LPL screens, settings, intent filters, sync
     service or JobScheduler job, no network permission if nothing else needs it. `Lpl.host` is a no-op; Settings has no
     LightPhotoLibrary entry, or one line "not included in this build".
   - `lpl` ("darktable + LightPhotoLibrary"): today's app with the in-process bridge and its runtime switch (P8h).
   - The same application id, so a phone can switch builds without losing photos or edits; the owner's phone upgrades in
     place to the lpl build. The `lpldt://` link only in the lpl build.
   - The boundary (`Lpl.host`, tools/app/check-lpl-boundary.py) is the seam; the check also covers the plain build.
2. **Remove the add-on-app IPC** (merged in #46/#47): `:lpl-api`, `DarktableBridgeService`, `LplFilesProvider` with its
   provider and signature permission, `AddonHost`, the `lpl_addon` setting and its Settings states, the old-link forwarding,
   the shell's `DarktableConnection`, its permission and package-visibility entries, the p2c workflow allow-list entry.
   Update PLAN.md 4.7 and docs/design/lpl-addon.md.
3. **CI/releases:** both APKs per merge: `dt-android-arm64-v8a.apk` stays the lpl build, plus `darktable-arm64-v8a.apk`
   (plain) in the same release. README names the plain build.
4. **Tests:** the plain build compiles and its screens are screenshot-tested without LPL (settings, lighttable); the lpl
   build keeps its tests green. Short checks only.
