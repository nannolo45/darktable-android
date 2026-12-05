# P9g: the R21 place, end to end

1. LPL (branch `p9g-place-e2e`): `cd web && npm ci && npm run build && cd .. && python web/tests/place-e2e-check.py python3 /tmp/e2e`
   drives the real web UI (phone 412x915 touch and desktop 1400x900, headless Chrome) against a throwaway server with a
   fake phone that heartbeats with the app's caps, sends strip 02 of Grecia › Athens › Bnw (lane menu, resend, selection
   bar), a NAS folder selection, the photo page and the desktop lane menu to "Phone", and writes every job and hand-off
   link to `/tmp/e2e/jobs.json`. Log of the run: `p9g-place-e2e-lpl.log` (23 checks pass).
2. App: those exact payloads are in `app/lpl/src/test/resources/p9g/lpl-jobs.json`; `gradle :lpl:test --tests '*P9gPlaceE2eTest*'`
   serves them again through the stub to the real LplClient / LplAgent / KeptJob / HandOff code and follows the place to
   state.json and to the folder the lighttable shows.

Where it was lost: every job and link carried the place (server_caps lists `place`, the app announces it). After a batch
job copied its photos, the app opened them through `LplVm.onOpenRequest` -> `startHandOff(HandOff(origin, ids, start), r)`,
a hand-off with no place, and `startHandOff` called `agent.notePlace(ids, null)`; since P9e that dropped the place. So the
job set the place and the app's own opening erased it about a second later (and `openLplPhoto` of a photo not yet
copied did the same). Not proven, a likely reading of the owner's "02 was right once": its photos arrived while the darkroom was open (then
`onOpenRequest` does not call `startHandOff`).
