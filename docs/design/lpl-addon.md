# The LightPhotoLibrary bridge as an add-on (brief P8h item 6)

Status: **option 2 built (a runtime switch in one app)**; option 3 chosen by the owner (4 Dec 2026) with one change: the add-on
is not a new APK but goes into the LightPhotoLibrary shell app (`app/lpl-shell`). Brief P9a. **P9a-1 (order of work steps 1
and 2) is built**; see "After P9a-1" below. P9a-2 (steps 3 and 4) is not built yet.

## What the switch does today

Settings › add-ons › "LightPhotoLibrary bridge" (`AppPrefs.lplBridge`, stored as `lpl_bridge` in `settings/app.json`).

| | bridge on | bridge off |
|---|---|---|
| lighttable | left module "LightPhotoLibrary" (badge "add-on"), activity strip (own setting), arrival banner, arriving tiles, sync dots | none of these |
| settings | "LightPhotoLibrary" group (servers, sync automatically, lighttable progress) and "bridge settings…" | group hidden |
| network | heartbeat every 2 s in the foreground, export heartbeats, shared styles / LUT polls | nothing |
| background | sync service (`SyncService`), background job (`SyncJob`, JobScheduler) | `SyncService.start` refuses, `SyncJob.schedule` refuses, `SyncJob.onStartJob` ends at once, `AppHost.syncWork()` is empty so a running service stops at its next pass, `SyncJob.cancelAll` on switching off |
| `lpldt://edit` link | opens as before | hand-off screen "the LightPhotoLibrary bridge is off" with "turn it on" / "not now" |
| photos already on the phone | open, edit, sync | stay in the library (source `lpl:<server>`), open and edit locally; the darkroom never downloads (a photo not on the phone says so) |

Migration: `LplBridge.init()` (from `AppHost.init`) writes the value once when it is missing: **on** when a server is set up
(an install from before P8h keeps working), **off** otherwise (a fresh install). `AppPrefs.lplBridgeOn(hasServer)` is the
rule; `P8hLplAddonTest.bridgeSettingMigratesOlderInstallsAndIsKept` covers it.

## The boundary now

```
:lpl            pure Kotlin: protocol client, agent, work store, transfers, shared sync, LUT sync   (no Android)
app-engine
  LplBridge     the host interface: on/off, migration, arrivals → index, what the lighttable shows of LPL
  AppHost       the agent's ports (EditorPort, ThumbnailStore, PhotoSource), heartbeat loop, jobs  (gated by LplBridge.on)
  SyncService / SyncJob                                                                         (gated by LplBridge.on)
  LplScreens, Screens (server form, hand-off, shared review)                                    (reached only when on)
:darkroom       UI types for LPL (LplLine, LplIncoming, SharedScreens, LUT files screen) and VersionFiles naming
:library        VersionFiles (darktable's version sidecar names, which happen to live in :lpl)
```

Every runtime decision "is LPL on?" goes through `LplBridge.on` / `LplBridge.enabled`. The remaining direct uses of the
agent outside `LplBridge`, `AppHost`, `SyncService`, `SyncJob` and the LPL screens are listed below; they are the work list
for option 3 (each must become a call through the host interface):

- `AppViewModel`: hand-off (`handOffLink`, `startHandOff`), server form, `syncNow`, `syncAll`, `setAutoSync`, `agent.photos`
  for the darkroom's LPL photo menu (versions, cover), shared styles review.
- `LighttablePage`: the module's status line and counts (`vm.agent.photos`, `lastError`, `retrying`, `batches`, `progress`,
  `steps`), the shared styles banner.
- `AppLibrary`: `AppHost.lplPhotoOf` and `agent.remove` in delete; `AppHost.syncLater` after a metadata change.
- `AppExportDelivery`: "export to LightPhotoLibrary".
- `MainActivity`: open requests from LPL jobs (`AppHost.openRequests`), "open in LPL".
- `:darkroom` and `:library` compile against `:lpl` for shared types (`VersionFiles`, `VersionFolder`, `LutFolder`,
  `SharedSync` views). `VersionFiles` / `VersionFolder` are darktable's naming, not LPL's: they should move to `:library`
  (or a small `:sidecars` module) before a split.

## After P9a-1

```
:sidecars       pure Kotlin: VersionFiles / VersionFolder / XmpMeta, LutFolder / LutPaths / LutSyncState, AtomicFiles
:lpl            the agent (depends on :sidecars)
:lpl-ui         LightPhotoLibrary's own screens (shared styles review), on :darkroom's UI parts
:darkroom       depends on :sidecars and :library, not on :lpl
:library        depends on :sidecars, not on :lpl
app-engine
  LplHost       the interface the darktable side uses (Lpl.host); no agent type crosses it
  LplBridge     LplHost in this process (P9a-2: replaced by the AIDL client of the add-on)
  LplLocal      what AppHost held of LPL: agent, servers, work store, Editor / SharedItems ports, Versions, Source,
                heartbeat, jobs, sync service questions
  SyncService / SyncJob / LplScreens / KeystoreSecretBox     the bridge's own files
  AppViewModel  hand-off, server form, shared review in `// region lpl-addon` blocks (they move with P9a-2)
```

`tools/app/check-lpl-boundary.py` (app-engine's `preBuild`) fails the build when any other file of app-engine names the
agent (`app.dtandroid.lpl.`, `LplLocal`, `LplBridge`) outside a `region lpl-addon`, or when `:darkroom` / `:library` depend
on `:lpl`.

## Option 3: a separate add-on app

Goal: the darktable app ships without any LPL code; a second APK ("LightPhotoLibrary bridge") adds it.

### What moves where

- Add-on APK: all of `:lpl`, `SyncService`, `SyncJob`, the heartbeat loop, the server form, the hand-off screen and the
  `lpldt://` intent filter, the LPL settings group. It owns the network, the server passwords (its own Keystore key) and
  the work folder of LPL photos.
- darktable app: the library, the darkroom, the engine. It knows LPL only as "an add-on that provides photos and wants to
  hear about edits".

### IPC choice

**A bound service with a small AIDL interface, plus a `ContentProvider` for files.** Reasons:

- The add-on must call back into the engine (render a preview, read whether an XMP is read-only, write an open photo's edit,
  reload metadata) — `EditorPort` today. Those are request/response calls with results: AIDL fits; broadcasts do not.
- Photos and sidecars are large files that both apps read and write: share them as `content://` URIs from the add-on's
  `FileProvider`-like provider with per-URI grants, never as paths into another app's private storage.
- Both APKs signed with the same key; the service is protected by a `signature` permission, so no other app can bind.
- WorkManager / JobScheduler stay inside the add-on: the darktable app schedules nothing for LPL.

Messenger was considered (simpler, one thread) but the engine calls are concurrent with the darkroom's; AIDL with explicit
one-way calls for events is clearer. A plain shared folder (no IPC) cannot carry "is this photo open in the darkroom".

### What crosses the boundary

From the add-on to darktable (events and data):
- `photoArrived(source, id, rawUri, xmpUri)` — today `LplAgent.arrivals`; the app indexes it (`AppLibrary.arrived`).
- `photoRemoved(source, id)` — a `release` job, or a delete confirmed by the add-on.
- `status()` → the module's model: status line, dot state, incoming (n of N, file, bytes, ETA), outgoing (name, step,
  fraction), not-synced count — exactly `LplLine` / `LplIncoming` / `LplOutgoing` today, as a Parcelable.
- `openRequest(ids, edit)` — an `edit`/`open` job asking the darkroom to open photos.
- shared styles / presets / layouts and LUT files: offered as files (styles `.dtstyle`, LUTs) the app imports; the review
  UI stays in the add-on.

From darktable to the add-on (requests):
- `editorPort`: `isOpen(raw)`, `openVersion(raw)`, `xmpReadOnly(xmp)`, `writeIfOpen`, `reloadIfOpen`, `renderPreview(raw,
  xmp, out)` — the add-on calls these on a callback interface the app registers when it binds.
- `opened(id)`, `left(id)`, `edited(id)` — the darkroom's events (`PhotoSource.opened/left`, `syncLater`).
- `remove(id, evenUnsynced)` → `Removed | Unsynced | OpenInDarkroom` — the lighttable's delete.
- `syncNow(ids)`, `openInLpl(id)`, `stopIncoming()`, `showSettings()`.

### Order of work (when option 3 is chosen)

1. Move `VersionFiles` / `VersionFolder` out of `:lpl`; make `:darkroom` and `:library` independent of `:lpl`.
2. Route every item in the work list above through `LplBridge` (the only place that touches the agent).
3. Turn `LplBridge` into an interface with two implementations: in-process (today) and AIDL client.
4. Build the add-on APK from `:lpl` + the moved Android parts; move the `lpldt://` filter; migrate the work folder and the
   server store once (export from the app, import in the add-on, with the user's consent).

None of this is built in P8h.
