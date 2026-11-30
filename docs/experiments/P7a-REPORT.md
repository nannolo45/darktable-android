# P7a: repeat-safe export upload (R20) and per-device keys (R7) (pull request description)

Branches `p7a-upload-id-device-tokens` in this repository and in LPL (`nannolo45/LPL`). Brief:
`docs/briefs/P7a-lpl-upload-id-device-tokens.md`. LPL side: `docs/device-tokens-upload-id.md` on the LPL branch.
PLAN 4.3: new row R20, R7 row filled in (as the reviewer approved in the brief).

Measurements: **CI** = GitHub runners, x86_64; **emulator** = CI's x86_64 Android emulator. None is a phone.

## 1. Failures, limits and shortfalls (read first)
1. **No emulator tap test for "revoked key asks again".** The flow is covered by JVM tests against `StubLpl`
   (`P7aTest.aRevokedKeyAsksForThePasswordAndPairsAgain`); the tap test was optional in the brief and was not written,
   because nothing can be built on the build workspace (below) and each try costs a full p2b run.
2. **Nothing built locally.** Gradle cannot configure the project on the build workspace (the agent proxy answers 404
   for several Maven POMs, and there is no Android SDK); all app results are from CI.
3. **p2b flake on the first run** (46418121012): `P3mScenarioTest.m1_healCircleTapAndSourceDrag` failed with
   `CANCELLED: render cancelled`, the same flake the P6j report names; 151 of 152 emulator tests passed, all 994 JVM
   tests passed. The re-run passed (section 3).
4. **Pairing happens at the first heartbeat after the server is added** (or after the password is typed again), not
   inside "check and add": `device_tokens` is only known from a heartbeat answer's `server_caps`. A server added before
   this version pairs the same way at its next heartbeat.
5. **"key revoked" is shown from the first 401 to the key.** Only status 401 counts (a 403 is not a revoked key).

## 2. Brief items (app side; LPL side in its own report)
| Item | Status |
|---|---|
| Each queued export gets a random `upload_id` when queued, kept on disk with it, reused for every attempt and after a restart | **done** (`ExportBook.queue`, `QueuedExport.uploadId`, entry key `upload_id`) |
| Server with cap `upload_id`: send it, no list-and-guess for that export; older server: old path | **done** (`LplAgent.sendExport`/`sendQueued`, `LplClient.postExport(uploadId=)`, `ExportAnswer.repeat`). An entry first tried the old way (it has `known`) stays on the old way. |
| StubLpl knows `upload_id` (`r20`), repeat answer and 409 conflict | **done** |
| Tests: lost answer then retry = one export; restart mid-upload then retry = one export | **done** (`P7aTest`, plus "kept on disk" and "older server") |
| Pair when the server has `device_tokens`, key in the same sealed store, password forgotten | **done** (`LplAgent.pairIfDue`, `ServerStore.setKey`; `servers.json` marks `"secret": "key"`) |
| 401 with a key: server marked "key revoked" on the list, password asked again (which pairs again) | **done** (`ServerStore.keyRefused`; list line `LinkWords.KEY_REVOKED` with action "enter password"; server screen says the key was revoked) |
| Older server: unchanged | **done** (tested) |
| StubLpl knows pairing (`r7`, `keys`, `revokeKeys`) | **done** |
| Emulator tap test | **not done** (see 1.1) |
| PLAN 4.3 R20 row, R7 row | **done** |

## 3. How to reproduce, results
- JVM: `cd app && gradle :lpl:test --tests app.dtandroid.lpl.P7aTest` (CI: p2b "Rule check and JVM tests").
  CI run 46418121012 (commit 35ad1ed): `P7aTest` 8 tests, 0 failed; all JVM tests 994, 0 failed, 1 skipped.
- p2a run 46418125508 (35ad1ed): success.
- p2b: run 46418121012 failure (flake, 1.3); run 46424720523 on 972d7fb (code as 35ad1ed + this report and PLAN):
  **success** (its first attempt failed on Ubuntu package mirrors in the `linux` job; failed jobs re-run, all green,
  emulator included). Later commits change this report only.
- LPL: `cd server && python -m pytest -q` 342 passed, 2 skipped; `cd web && npm ci && npm test && npm run build`
  98 passed, build ok; LPL Docker 46417248797 and Windows agent 46417252636: success (commit 2b55a0b).

## 4. Upstream
Nothing in upstream darktable was touched or looked at; no engine change.

## 5. Open questions for the reviewer
1. `device_tokens` is listed in `server_caps` also when LPL has no password (pairing then answers 400 `no_password`;
   clients only pair when they hold a password). Should it be listed only with a password?
2. A device key is bound to the agent id it was paired for; if LPL merges an old id into a new one (identity.py), the
   new id pairs again. Fine?
3. The PC agent as a service cannot send a heartbeat with a revoked key, so the Devices page shows the state from the
   server's own note (`refused`: the revoked key was still tried) instead of a last heartbeat message.
