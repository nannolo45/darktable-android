# Brief P8i: drag to select, the long-press setting, clearer delete

Owner's feedback after testing the P8h build (4 Dec 2026). Small package: lighttable only (darkroom module's
`Lighttable.kt`, `LighttableSelection.kt`, `SettingsScreen.kt`, `AppSettings.kt`, and the delete wiring in app-engine's
`LighttablePage.kt`). LightPhotoLibrary's web app gets the same drag to select in its own pull request.

## Items

1. **Drag to select, as Android's Gallery / Google Photos**, in the lighttable grid (and the list view). Long press on a
   photo: it is selected and multi-select starts. Without lifting the finger, dragging over other photos selects the
   range from the first photo to the one under the finger (in the order shown); dragging back shrinks the range. A drag
   that starts on a photo that is already selected (in multi-select) deselects the range instead. Near the top or
   bottom edge the grid scrolls by itself. Lifting ends the drag; multi-select stays on, and taps toggle photos. A swipe
   without the long press still scrolls; a second finger (pinch) still changes the columns. The range logic is a pure
   function with a unit test.
2. **Setting "long press on a photo"** (settings › interface › lighttable): `select (drag to select more)` (new
   default), `quick sheet` (the rating / labels / tags sheet of P8f item 5), `open the actions panel` (selects the photo
   and opens the right drawer on "actions on selection"). With `select`, the quick sheet is reached from the ⋮ of the
   "n selected" header.
3. **Wording.** The long-press sheet's "select" becomes "select more" (the bottom bar's tab stays "select"). The
   multi-select header says "1 selected" / "n selected".
4. **Delete made clearer.**
   - The multi-select header's "delete…" gets a trash icon and the destructive style; the right drawer's
     "actions on selection › delete…" also uses the destructive style. The colour is a theme token
     (`color.destructive`), not a literal.
   - When some photos were not deleted (unsynced edits, open in the darkroom): a sheet, not a message line:
     "Deleted 5 photos. 2 were not deleted:", each photo with its thumbnail and the reason, and the buttons
     "sync them first" (starts the sync, then offers the delete again when it is done), "delete anyway" (destructive,
     asks once more) and "keep them".
   - When everything was deleted: a short snackbar "Deleted 5 photos", with "undo" only if undo is really possible.

## Acceptance

- Unit tests: the range selection (`LtDrag`), the edge-scroll speed, the setting's default and storage, the delete
  result's words.
- Screenshot tests: a drag over the grid selects the range and shrinks it, a swipe selects nothing, the actions-panel
  long press, the header's trash and ⋮ menu, the delete result sheet and its confirmation, the snackbar, the setting.
- The existing tests that long-press for the quick sheet set the long press to `quick sheet`.
