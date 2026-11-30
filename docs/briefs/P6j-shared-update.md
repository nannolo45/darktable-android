# Brief P6j: shared updates review — compact list, progress, background, resume

Branch `p6j-shared-update` from `main` (this brief is its first commit). Owner's phone feedback (30 Nov 2026, screenshot of 216 pending updates from Desktop and Laptop): the review sheet is too long, there is no progress, and it is unclear whether the update survives leaving the app or a dropped connection. Read CLAUDE.md, PLAN.md 4.5 (shared styles/presets/layouts; do not change the LPL contract), `docs/briefs/P3l-shared-styles-presets.md`, and the code: `app/darkroom/.../ui/SharedScreens.kt` (`SharedReviewSheet`), `AppViewModel.runSharedUpdate`, `app/lpl/.../SharedSync.kt` (`update`), `SyncService.kt` (P3k background sync). Small-to-medium package; commit per item.

Today: `update()` runs in `AppEngine.scope` (survives closing the sheet, not the process), fetches each chosen item with one `sharedGet` call in sequence, and saves the book only at the end or on an error. A killed process loses the record of what was applied; the items are offered again.

## 1. Compact review sheet
- One line per item: name, then "new · Desktop · 26 Nov" in small text on the same row where width allows (two lines only when it does not fit). Shorter row height (use an existing compact token; add one to `ui-theme` if none, no literal sizes).
- Each group (Styles, Presets, Module layouts, Deleted elsewhere) is collapsible with its count and a group tick (all / none / some). Groups start collapsed when the sheet has more than ~20 rows, expanded otherwise. Conflicts and deletions still open their dialogs; a group holding conflicts or deletions that need a decision says so in its header ("3 need a choice").
- The "Update n" button stays visible (sheet footer pinned, list scrolls).

## 2. Progress
`update()` reports progress (done / total, current item name) through a flow; the sheet shows "Updating 37 of 216" with a determinate bar (`ui-theme` component; add one if none exists), and the list screen's LightPhotoLibrary banner shows the same while the sheet is closed. Ends with the existing summary line.

## 3. Runs as a background job, resumable
- Run the update in the same kind of foreground work P3k's `SyncService` uses (with its notification showing the progress), so it continues when the app goes to the background.
- Save the book after every item (or every few items, if every item is measurably slow: report numbers), so a killed process or a dropped connection resumes from where it stopped: on the next start or reconnection, the not-yet-done chosen items continue without asking again (the choices are stored with the pending job). Applying an item twice must stay harmless (check `port.apply` with the same body twice: no duplicate style/preset/layout).
- A dropped connection: retry with the same backoff the photo sync uses; the banner says "waiting for LightPhotoLibrary" instead of failing.

## 4. Faster fetching
If the LPL server already has a call to get several shared items at once (check the LPL contract in PLAN.md 4.5 and the client), use it. If not, do not change the contract: fetch with a small fixed parallelism (e.g. 4 requests), applying in the original order. Report workspace timings (x86_64, 2 cores, against the test server) for 200 items before and after.

## 5. Tests
- JVM: resume after a simulated kill at item k (only items > k applied after restart, none twice); dropped connection then reconnect; progress values; group tick states.
- Screenshots (p2a): the compact sheet collapsed and expanded with 200+ rows, progress state, in the three skins.
- Emulator (p2b): one tap test for updating a group of many items with progress shown, and one with the app sent to the background mid-update. Run p2b at least twice on the final commit; both green.

## Economy and report
One agent, no sub-agents; save tokens. Report in `docs/experiments/P6j-shared-update-REPORT.md` as CLAUDE.md says, with CI run ids, and open the pull request with the REST API (`gh api repos/nannolo45/darktable-android/pulls -f title=... -f head=p6j-shared-update -f base=main -f body=...`; GraphQL is blocked). Do not merge it.
