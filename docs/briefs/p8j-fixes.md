# Brief P8j: fixes after the owner's phone test of the P8i build

Owner's report (phone, P8i build, Android 13, 3 columns) and one decision taken after it. Lighttable (darkroom module's
`Lighttable.kt`, `LighttableSelection.kt`), the LightPhotoLibrary client (`lpl` module: `LplAgent.kt`, `Transfers.kt`)
and their wiring in app-engine (`AppHost.kt`, `LighttablePage.kt`).

## Items

1. **Drag to select does nothing on the phone.** A long press selects the photo and starts multi-select, but dragging
   over other photos selects nothing; P8i's screenshot test passed. Find what the real touch pipeline does that the
   test did not, make the gesture robust (one handler for the long press and the drag on the same pointer, consuming
   the moves so the grid does not scroll, hit-testing through the grid's layout info, auto-scroll near the edges), and
   test it with touch sequences as a phone sends them (down, the finger held past the long-press time without lifting,
   moves, up) on the real screen composable. The test must fail on P8i's code first; the failing log is committed
   under `docs/experiments/p8j-results/`.
2. *(Replaced by item 4.)* "all" in the multi-select header becomes "none" when everything shown is selected.
3. **Batches stopped and dismissed earlier came back.** After updating the app, it began downloading a batch from
   LightPhotoLibrary that had been stopped on the phone and dismissed. Find why, and make sure a job stopped or
   dismissed on the phone is never run again (it is reported stopped when LightPhotoLibrary hands it out again), also
   across an update or restart. The LightPhotoLibrary module gets a clear way to stop everything incoming and to
   dismiss what ended. A test reproduces the case. A needed server change is described, not made.
4. **The selection's actions at the bottom** (the owner's decision, as LightPhotoLibrary's phone selection):
   - the multi-select header has only ✕ (leave multi-select) and "n selected";
   - while photos are selected, the bottom tab bar is replaced by an action bar with full-height equal buttons:
     "rating & tags" (the quick sheet), "delete…" (destructive colour token, trash icon), "open" (only with exactly one
     photo selected: the darkroom), "more";
   - "more" opens a sheet: select all, select none, invert, actions on selection… (the right drawer on that module) and
     the other bulk actions that fit;
   - taking out the last selected photo (or "select none") leaves multi-select; the tab bar returns.

## Acceptance

- Unit tests of the touched modules pass (`:darkroom:testDebugUnitTest`, `:lpl:test`), the app compiles.
- Item 1: the new touch-sequence tests pass, and fail on P8i's code (log committed).
- Item 3: a test where a job stopped on the phone is handed out again to a new app process: it is reported
  `stopped` and nothing is downloaded; fails on P8i's code (log committed).
- Item 4: screenshot tests of the header, the action bar (one and several photos), the "more" sheet and "select none".
