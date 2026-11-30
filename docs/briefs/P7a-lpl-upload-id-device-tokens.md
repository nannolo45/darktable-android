# Brief P7a: repeat-safe export upload and per-device tokens (PLAN 6.1 item 7, R18 follow-up + R7)

Owner said "go ahead with item 7" (30 Nov 2026). One agent, two repositories, two branches named `p7a-upload-id-device-tokens`:
LPL (`nannolo45/LPL`, server + web + PC agent) first, then darktable-android (app). Read `docs/PLAN.md` 4.3 (R7, R14, R18)
and LPL's `docs/exports-r18.md` before starting. The reviewer has approved the contract additions below; write them into
PLAN 4.3 (new row R20, R7 row filled in) on the app branch.

## Part A: repeat-safe export upload (R20)
Today a retried `POST /api/photos/{id}/exports` whose first answer was lost stores a second file `name (2).ext`. The app
works around it (`LplClient` lists exports and guesses which one is "its" upload by agent, version, name, size). Make it exact.

- **LPL:** optional query parameter `upload_id` (1..64 chars `[A-Za-z0-9_-]`). New nullable column `photo_exports.upload_id`,
  unique per (`agent`, `upload_id`); `db.migrate` adds it. A POST with an (agent, upload_id) already stored for that photo
  whose file still exists and whose size equals the request's `size` (or the bytes received) answers `200` with the
  **same** `export_id` and `path` and `"repeat": true`, storing nothing new (drain or reject the body, don't write it).
  Same pair but different size or another photo: `409 {"error": "upload_id_conflict"}`. Pair stored but file deleted
  (export deleted in the web UI): store it again as new. No `upload_id`: unchanged behaviour.
  Two parallel POSTs with the same pair must not both store a file (lock or unique index + cleanup); test it.
- **Cap:** add `"upload_id"` to `server_caps` in the heartbeat answer.
- **App:** each queued export gets a random `upload_id` when it is queued, saved with it on disk, reused for every retry and
  after a restart. When the server has the cap, send it and drop the list-and-guess step for that export (keep the old path
  for servers without the cap). Unit tests against `StubLpl` (teach the stub the parameter): lost answer then retry gives
  one export; restart mid-upload then retry gives one export.

## Part B: per-device tokens (R7)
Today every device sends the shared password in `x-lpl-token`. Goal: each device holds its own token that can be revoked
from the Devices page without changing the password for everyone.

- **LPL server:**
  - `POST /api/agents/pair` body `{"agent": <install id>, "name": <device name>}`, authorised by the shared password
    (header) or the web login cookie. Answer `{"token": <32 random bytes, url-safe>, "token_id": n}`; the token is shown
    once. Store only its SHA-256 in a new table `device_tokens(id, agent, name, hash, created, last_used, revoked)`.
    Pairing again for the same agent revokes that agent's older tokens.
  - Auth middleware: `x-lpl-token` is accepted if it is the shared password, the web token, or the hash of a
    non-revoked device token (constant-time compare; update `last_used` at most once a minute). A device token used
    with an `agent=` parameter or heartbeat body naming a different agent: 403.
  - `GET /api/auth/token` also answers `"kind": "password" | "device"`.
  - `GET /api/agents/tokens` and `DELETE /api/agents/tokens/{id}` (revoke): web login or shared password only, not a
    device token.
  - With no `LPL_PASSWORD` set nothing changes (no auth; pair answers 400 `"no_password"`).
  - Cap `"device_tokens"` in `server_caps`.
  - Shared password keeps working for every caller (no "require tokens" switch in this package).
- **Web UI:** Devices page: per device, "Access: own key since <date>, last used <time>" or "Access: shared password",
  and "Revoke key" with confirmation. Settings stay as they are. Desktop and phone layouts. Device names as R8.
- **PC agent (`agent/lpl_agent.py`):** on start, if it has a password and the server has the cap, pair, save the token in its
  config and delete the password from the config file. On 401 with a token: log it and fall back to asking for the
  password the way setup does today (service: stop with a clear message in the log and on the Devices page via the last
  heartbeat). Windows exe and Linux install script unchanged apart from that.
- **App:** when a server is added or its password checked, and the server has `device_tokens`, pair and store the token in
  the same encrypted store the password uses now, then forget the password. 401 with a token: mark the server
  "key revoked" on the server list and ask for the password again (which pairs again). Older server: unchanged.
  Unit tests with `StubLpl`; one emulator tap test (add server with password, then a revoked key asks again) if it fits
  in p2b without adding more than ~3 minutes.

## Not in this package
Resumable uploads; HTTPS; a "require device tokens" switch; renaming agents from LPL.

## Acceptance
- LPL: `cd server && python -m pytest -q` all green with new tests for every bullet above (repeat, conflict, parallel,
  deleted-then-again, no id; pair, revoke, wrong agent 403, no password, old password still works, list needs login).
  `cd web && npm ci && npm test && npm run build` green. Docker and Windows agent workflows green on the branch.
- App: p2a and p2b green on the branch; no engine change, so no g0.
- No secrets in either repository; tokens never logged (log the token id).
- Report: LPL `docs/device-tokens-upload-id.md`; app `docs/experiments/P7a-REPORT.md` (format in CLAUDE.md).

## Order and check-ins
LPL part A, then part B, push after each with tests green; then the app. Push often; the reviewer checks about hourly.
Save tokens: no full-suite runs locally when CI runs them; read only the files you touch.
