# P13c-2 `p13c-2-walkthrough`: one guided walk after the setup — pull request description

Brief: `docs/briefs/P13c-phone-check-and-walkthrough.md`, section P13c-2. Code commits on the branch: e8d3f1b81,
957575af8, 9443ab8ed (the last only renames screenshot files). `ui/Setup.kt` is **not touched** (the "show me around"
button already calls `TutorialStore.finishSetup(true)`; the walk starts from there), so merging after P13c-1 should not
conflict in that file.

## 1. What the brief asked, item by item

| item | state | notes |
|---|---|---|
| Action stops are `TourStop`s with `waitFor` (DARKROOM_OPENED, EDITED, UNDONE, EXPORTED, LIGHTTABLE_SHOWN, PHOTOS_PRESENT) in place of "next" | done | `Walk.kt` (`TourEvent`, `WalkStops`), `TourStop.waitFor` / `optional`. The enum has two more values, ORIGINAL_SHOWN and STYLE_APPLIED, used only by the first steps card. |
| The app's state feeds the events to the tour host | done, not tried on a phone | `TourLayer.WalkEvents` (app-engine): the screen shown, `AppLibrary` photos, the darkroom's history / undo state / "show original" (`EditMark.eventsSince`, unit tested), the export job (`exportEnded`), styles (`StylesPresetsState.applied`, new counter) and lighttable style jobs (`styleJobEnded`). The running tour advances (`TourState.report`); a tour that is not running has its saved stop moved on by the store (`Tutorial.after`). |
| 1. No photos: first stop points at adding a folder, waits for photos, offers "try it with a sample photo" | done; the download itself not tried | `lt.add` (anchor: the left panel button). Sample: `TestRaw.sample` (TestRaw generalised with a `Spec`: name, size, SHA-256), raw.pixls.us file 3570, 24 745 392 bytes, SHA-256 `05309c54…7803272`, stored in `files/work/sample/` (the copied-photos folder) and added with `AppLibrary.rescan(ownOnly = true)` (`WalkHost.kt`). The credit line in settings › about stays. **This container cannot reach raw.pixls.us**, so a real download was not run; the unit test checks the constants against `docs/credits/tone-samples.md` and the size/hash checks on fake streams. |
| 2. Lighttable tour as today, ending with "your turn: double tap a photo to open it", finger cue on the first photo, no next, advances when the darkroom opens; skip stays | done, one difference | The double tap is not a setting of settings › gestures (it always opens), so the text does not change with the gestures; naming a navigation gesture there would also break the rule "the cue shows the gesture the sentence names". The title is "open a photo" and the card shows "your turn" where "next" would be. |
| 3. Darkroom tour, then "move a slider" (exposure in modules mode, exposure slider in simplified mode; advances on the first edit) | done | New anchor `DR_EXPOSURE` (exposure's module in the list / tile / rail, the simplified exposure slider). The element is scrolled into view (`BringIntoViewRequester` in `tourAnchor`, only for the action stop shown). |
| … undo (points at undo, advances when used or on next) | done | Phone darkroom and tablet: the top bar's undo button (new anchor `DR_UNDO`). Panels layout: the undo gesture on the photo as set (default two-finger tap), else the history tab. |
| … export, its own stop in every theme | done | Phone darkroom: the export button; darktable/sumi and the tablet: the ⋮ photo menu ("export…"). It waits for EXPORTED **and** shows "next" (the brief did not say; forcing an export felt too much). The phone darkroom's informational "export" stop is left out of the walk (the action stop replaces it), and so is the tour's "leave" stop (replaced by "back to the lighttable"). |
| … back to the lighttable (advances when the lighttable shows) | done | Anchor `DR_LEAVE`; the text and cue follow the gesture set for leaving. |
| 4. Closing card: "you're set", where the tour lives again, the first steps card | done | `ui/Walk.kt` `WalkClosing`, drawn by `TourLayer` over the lighttable when both tours ended during the walk. |
| First steps card (open a photo, make an edit, see the original, export, apply a style), ticked automatically, each says where it is, hide, re-show from settings › about › tutorial, stored in TutorialStore with unknown keys kept | done | `FirstStepsCard` in the lighttable's banner slot (`LighttablePage`). The "where" lines differ for the modern/soft phone darkroom (compare button, export button, styles tab). Foldable header "first steps · n of 5". Not shown while the walk is under way (it appears after the closing card). Settings › about › tutorial › "show the first steps card" (in `settingsIndex()` too); if all five were done it starts again with none ticked. |
| A walk left in the middle resumes at its last unfinished stop | done | `TourState.at` (the stop id) + `TutorialStore` key `stop_at`; applies to every tour, not only the walk (P13a 3.1 said "starts again from its first stop"). The id also keeps the person in place when the list of stops changes under them (photos arrive). |
| TutorialStore: new keys, JSON, unknown keys kept | done | `walk`, `stop_at`, `first_steps`, `first_steps_card`; keys it does not know are written back unchanged (test `unknownKeysAreKept`). `markAllDone` (instrumented tests' HangGuard) also ends the walk and hides the card. |
| Fix: a stop body longer than two lines must not be cut | done | The body's lines have no line limit any more (was 6 per line) and the card scrolls when taller than the room. Italian cut-off checks on every walk stop. |
| Tests listed by the brief | done | see section 3 |

Other behaviour worth knowing:
- An action stop does **not** dim the screen or take its touches: the person has to do the thing on the real screen.
  Only the card takes touches. While something is open over the screen (a panel, a menu, the export screen) the action
  stop hides itself ("paused") and the system back key does what it does without a tour.
- "skip the tour" during the walk ends the whole walk (both tours marked skipped, no closing card).
- The action stops show also when their element is not on screen (a card without a highlight), so a person who
  scrolled the element away is not left without a card.

## 2. How to reproduce

```
python3 -I tools/l10n/check-strings.py                  # 1967 strings checked, 0 problem(s)
python3 -I tools/app/check-screen-rules.py              # 213 files, 0 violations
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=p13c-2-walkthrough
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=p13c-2-walkthrough
```

New tests: `app/darkroom/src/test/.../P13cWalkTest.kt` (21 unit tests) and
`app/darkroom/src/screenshotTest/.../P13cWalkScreenshotTest.kt` (32 Robolectric tests: `P13cLighttableWalkTest` 11,
`P13cDarkroomWalkTest` 8, `P13cDarkroomWalkItalianTest` 3, `P13cLighttableWalkItalianTest` 1, `P13cCardsTest` 8,
`P13cCardsItalianTest` 1). `P13aLighttableTourTest.everyTextOfEveryStopIsAString` now also checks every walk context.

## 3. Results

CI on GitHub runners (x86_64), not a phone.

| commit | run | result |
|---|---|---|
| e8d3f1b81 | p2a-app 50655975705 | BUILD SUCCESSFUL, `TOTAL tests 1517 failed 0 errors 0 skipped 0`; publish step failed (1000-file release limit) |
| e8d3f1b81 | apk-only 50656400948 | BUILD SUCCESSFUL (assembleArm64LplDebug, assembleArm64PlainDebug) |
| 957575af8 | p2a-app 50659069454 | `TOTAL tests 1517 failed 0`; publish step failed (HTTP 403 rate limit, no release) |
| 957575af8 | apk-only 50659504143 | BUILD SUCCESSFUL |
| **9443ab8ed** (final code) | **p2a-app 50662045993** | BUILD SUCCESSFUL, **`TOTAL tests 1517 failed 0 errors 0 skipped 0`**; publish step failed (422, 1000-file limit) after uploading the walk's screenshots |
| **9443ab8ed** | **apk-only 50662500087** | **BUILD SUCCESSFUL in 3m 34s** |

The 1517 total did not grow between runs because the tests in this branch were already there in the first run; all 53
new tests ran and passed in each run (per-class lines in the job log).

Screenshots: release `app-preview-9443ab8ed655`, 48 files starting with `a-p13c2-`. Looked at by eye:
`a-p13c2-phone-modern-p13c-walk-dr-try` (exposure row in view and outlined, after the fix — before it, run 50655975705
showed it as a sliver at the bottom of the list), `a-p13c2-phone-sumi-p13c-walk-dr-strip-try`,
`a-p13c2-phone-it-sumi-p13c-walk-dr-simplified-09-try`, `a-p13c2-phone-sumi-p13c-walk-dr-strip-back`,
`a-p13c2-phone-sumi-p13c-walk-lt-add`, `a-p13c2-phone-modern-p13c-walk-dr-try-export`, and from the first run the
darktable try/undo/export/open/add stops, the first steps card with none done and the closing card. No text is cut,
the card does not cover its element (also checked by the tests for every stop).

Not verified: anything on a real phone (the event wiring in `TourLayer`, the edit detection on the real engine, the
sample photo download from raw.pixls.us, the scroll into view on a real module list).

## 4. Upstream surprises

None; nothing under `upstream/` or the bridge was needed.

## 5. Open questions for the reviewer

1. A tap cue rests beside its element (the P13b rule that a cue never hides the element's centre). On the action stops
   that means the resting finger can sit on the neighbouring button (modern's export stop: on "compare"). Should action
   stops rest the finger on the element itself?
2. "skip the tour" anywhere in the walk ends the whole walk. Alternative: skip only the part shown.
3. The export stop accepts "next". Should it insist on an export?
4. Resuming at the stop left applies to every tour, not only the walk. Fine?
5. The sample photo lives with the copied photos (`files/work/sample/`), so it counts in settings › storage's copied
   photos and can be removed like them. Fine, or a folder of its own?
6. The first steps card is hidden while the walk is under way and shows after the closing card. Fine?
7. Release files: the preview release keeps hitting GitHub's 1000-file limit; this branch prefixes its screenshot names
   with `a-p13c2-` so they are uploaded first. The workflow may want to upload only new or changed screenshots.

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKp63BgnCqey9J8xo3a
