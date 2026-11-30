# P6j: shared updates review — compact list, progress, background, resume (pull request description)

Branch `p6j-shared-update` from main 831bea7. Brief: `docs/briefs/P6j-shared-update.md`. Last code commit **0fb92fa**
(later commits change this report only).

Measurements: **CI** = GitHub runners, x86_64; **emulator** = CI's x86_64 Android emulator. None is a phone.

## 1. Failures, limits and shortfalls (read first)

1. **No timings from the build workspace.** Gradle cannot configure the project there: the agent proxy answers 404 for
   parent POMs on Maven Central (`jaxb-runtime-parent 2.3.2`, `oss-parent 7`) and refuses `repo1.maven.org`, so nothing
   was built or tested locally. The 200-item timings (item 4) come from `P6jSharedTimingTest` on the **CI runner**
   (x86_64, core count printed in the line), against the **stub** server (`StubLpl`), not a real LPL server.
2. **Items 2 and 3 are one commit** (372b876): the progress is the job's state; they cannot be separated cleanly.
3. **Progress bar component**: no new `ui-theme` component. The existing `BatchProgress` (sheet footer) and `ProgressLine`
   (banner), both in `darkroom/ui` and built only from `ui-theme` tokens, are reused.
4. **Compact row height** uses the existing `size.touch` (44 dp) instead of `size.listRow` (72 dp); no new token.
5. **A conflict resolved just before a kill**: if the process dies after `POST /resolve` reached the server but before the
   book was saved, the resumed job gets 4xx for that resolve; it is then skipped ("theirs" still takes the item in;
   a "keep both" copy is then offered again in the next review instead of being taken in automatically).
6. **Choices made while a job is pending** (sheet opened from the banner): Update is disabled while it runs; if called
   anyway, new choices are added at the end of the pending job.
7. **p2b flake seen once**: `P3mScenarioTest.m1_healCircleTapAndSourceDrag` failed with `CANCELLED: render cancelled`
   on 08b1184 (run 46388670449); P6jTapTest passed in that run, and m1 passed in both runs on the final commit.

## 2. Brief items

| # | Item | Status |
|---|---|---|
| 1 | Compact sheet | **done** (0db4606): one line per item, name then "new · Desktop · 26 Nov" on the same row when it fits, else under it (custom `Layout`, detail width from `maxIntrinsicWidth`); rows `size.touch`; groups Styles / Presets / Module layouts / Deleted elsewhere collapsible with count, group tick (all / none / some; `SharedUi.tick`, `toggleGroup` ticks new and changed lines only), "n need a choice" for undecided conflicts and deletions; closed when more than 20 lines; `Sheet` gained a pinned `footer`, the list is a `LazyColumn` |
| 2 | Progress | **done**: `SharedView.progress` (`SharedProgress` done / total / current / waiting); sheet footer "Updating 37 of 216" with determinate bar and the current item, "Hide" closes the sheet and the update goes on; the list banner shows "Updating styles, presets and layouts · 37 of 216" with a bar, or "waiting for LightPhotoLibrary · n of N done"; ends with the existing summary line |
| 3 | Background, resumable | **done**: the choices are stored as a job inside the server's book (`shared/<origin>.json`) and the book is saved after every item (one atomic write). The sync service (P3k) runs while a job is pending (`SyncWork.sharedUpdate`), its notification says "Updating styles and presets · n of N"; when the server is unreachable it hands over to `SyncJob` like the photo sync. Any later `pass` (app start, the foreground poll — every 10 s while a job is pending instead of 60 s —, the service, the background job) carries the job on without asking. Taken-in items carry the server's hash until the job ends, then the engine snapshot gives the phone's own hash; uploads are held while a job is pending (no ping-pong). Failures that can pass (no answer, timeout, 502–504, password, certificate: the photo sync's rule) leave the job waiting; others drop it as before. The client's own retries (500 ms, 2 s) apply to every call |
| 4 | Faster fetching | **done**: PLAN.md 4.5 has no call for several bodies (`GET /api/shared` lists metadata only); contract unchanged. Up to 4 bodies fetched together (`SharedSync.PARALLEL`), applied one by one in the user's order |
| 5 | Tests | **done**: JVM `P6jSharedUpdateTest` (progress values; kill at item k: only items after k applied after restart, none twice, no uploads afterwards; an item applied twice stays one; dropped connection then reconnect), `P6jSharedReviewTest` (group ticks, need-a-choice, detail line), `P6jSharedTimingTest`; screenshots `P6jSharedScreenshotTest` (216 lines collapsed and expanded, progress in sheet and banner, waiting, 3 skins); emulator `P6jTapTest` t1 group of 40 by taps with progress shown, t2 app to the background mid-update, t3 the same preset, style and layout body applied twice through the real engine and layout store: one each |

## 3. How to reproduce, and results

```
gh workflow run p2a-app.yml --ref p6j-shared-update          # darkroom JVM + screenshots
gh workflow run p2b-real-engine.yml --ref p6j-shared-update  # :lpl:test (P6jShared*Test) + emulator (P6jTapTest)
```
Timing lines: `grep P6J_TIMING` in the p2b `apk` job log (printed by `app/lpl/build.gradle.kts`).

| Run | Commit | Result |
|---|---|---|
| p2a 46381932455 | ed12048 | failure: `P3lSharedScreenshotTest` did not compile (trailing lambda bound to the new `progress` parameter); fixed in dc85b26 |
| p2a 46383320845, p2b 46383324993 | dc85b26 | failure: compact line measured the detail twice (Compose `IllegalStateException`); P3l JVM tests used the now nullable summary; fixed in 08b1184 |
| p2a 46388666656 | 08b1184 | **success**: 786 tests, 0 failed |
| p2b 46388670449 | 08b1184 | failure: 152 emulator tests, 1 failed: `P3mScenarioTest.m1_healCircleTapAndSourceDrag` `CANCELLED: render cancelled` (not P6j code; P6jTapTest t1–t3 passed) |
| p2a 46402081417 | 0fb92fa | **success** |
| p2b 46395230399 attempt 1 | 0fb92fa | **success**: JVM 986 tests 0 failed (P6jSharedUpdateTest 4, P6jSharedTimingTest 1, P6jSharedReviewTest 4, P6jSharedScreenshotTest 3); emulator OK (152 tests), P6jTapTest t1, t2, t3 passed |
| p2b 46395230399 attempt 2 | 0fb92fa | **success**: emulator OK (152 tests), P6jTapTest t1, t2, t3 passed |

g0 was not run: nothing under `engine/` changed.

**Timings, 200 items, CI runner against the stub** (book saved after every item unless "memory"):

| Bodies fetched | Latency per answer | Book | Total | Per item |
|---|---|---|---|---|
| one after the other (before) | 0 ms | saved every item | 1354 ms | 6.77 ms |
| 4 together (after) | 0 ms | saved every item | 768 ms | 3.84 ms |
| 4 together | 0 ms | memory only | 212 ms | 1.06 ms |
| one after the other (before) | 20 ms | saved every item | 4690 ms | 23.45 ms |
| 4 together (after) | 20 ms | saved every item | 1236 ms | 6.18 ms |
| 4 together | 20 ms | memory only | 1067 ms | 5.34 ms |

Speed-up 1.76x without latency, 3.79x with 20 ms per answer (runner: 4 cores, amd64; p2b 46395230399, `apk` job).
Saving the book (96 KB for 200 items) after every item costs about 2.8 ms per item on the runner without latency and
under 1 ms per item when it overlaps a network wait; it stays per item (a phone's flash may be slower: worth a look in
the owner's check). Engine apply time is not in these numbers (the stub port stores a map).

## 4. Upstream

Nothing in upstream was touched or needed.

## 5. Open questions for the reviewer

1. The owner may want the timings against the real LPL server (`-Pdta.r11Url=...`) from a machine that can build.
2. Should a pending update block a new Review entirely (now: Update disabled while it runs)?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKp8VmDiTZaMS4bkHS9
