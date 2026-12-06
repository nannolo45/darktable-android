# P10b · darktable's AI in the app: engine, settings, object mask, raw denoise, denoise

Follows P10a (read `docs/experiments/P10a-ai-feasibility-REPORT.md`; its "Proposed packages" P10b–P10e are this brief's items). This branch starts from `p10a-ai-feasibility` (PR #61, not merged yet); merge `origin/main` into it before each CI round.

## Phone numbers (owner's phone, 6 Dec 2026: Snapdragon 865 class, 8 cores, 11.2 GB as reported, Android 13; run of the P10a benchmark, APK dt-android-822fb6df9fd9-ai)
Record them in the P10a report's results (labelled "phone") and in this package's report:
- models installed: sam21-small 897 ms, denoise-nind 279 ms, rawdenoise-nind 301 ms, upscale 293 ms
- mask 1536x1024: load 545 ms, encode 4833 ms, decode 122 ms / 256 ms, peak 910 MB
- denoise 1224x816: run 23.8 s = 23.8 s per input MP, peak 1769 MB
- upscale 612x408 → 1224x816: 103.3 s = 414 s per input MP, peak 1998 MB
- ORT alone, CPU: sam encoder 1024² first 3778 / next 3599 ms (2028 MB); denoise 768² 5095 / 5069 ms (1509 MB); raw bayer 4x512² 888 / 886 ms (453 MB); upscale 512² 51.8 s (1786 MB)
- XNNPACK slower than CPU on every model (sam encoder 10.8 s); NNAPI fails on every model (process ends with status 1)
- whole benchmark 298 s

Verdicts from these: object mask **go** (encode ≈ 4.8 s); raw denoise **go** (≈ 0.9 s per sensor MP: a 24 MP raw ≈ 25 s); RGB denoise **go only as background work** (≈ 24 s per MP: a 24 MP photo ≈ 10 min); upscale **no-go** (not built). CPU provider only; XNNPACK / NNAPI not offered.

## Owner's decisions
- The plain build (`arm64Plain`) gets the INTERNET permission too, only for model downloads (this reverses P9b's "no network" for the plain build: update the manifest comment, the P9b note in PLAN.md or the briefs, and the about page's privacy line; still no analytics, no crash upload, nothing sent but the download requests).
- AI goes into the default build once this package's interface exists (P10a kept it off for lack of an interface).

## Items, in this order (open the PR when item 1+2 are green; add the rest as commits)
1. **P10b · AI engine and models in the default build**: default engine and apk-only build with `DTA_AI=1`; settings › AI: "enable AI features" (desktop's `plugins/ai/enabled`, default off as on desktop), models list (name, task, size, licence, installed or not; download with progress and cancel over Wi-Fi by default with a "use mobile data" switch; delete), all through the app's downloader from P10a with SHA-256 checks. **AI work on its own thread**: every `dtb_ai_*` call must stop blocking the engine thread (P10a risk 3). Design this in the bridge (a second worker with its own darktable state access rules, or chunked work with yield points) without editing `upstream/`; describe the locking in the report; add bridge tests (ids from `engine/tests/TEST-IDS.md`). Cancel must work mid-run. Memory: check free memory before a run and refuse with a plain message when it is too low; release the model after use.
2. **P10d · raw denoise** as desktop's neural restore does it (`src/libs/neural_restore.c`, read it and the manual page): lighttable action on the selection (and in the darkroom's ⋮ menu for the open photo): writes a DNG next to the RAW (or in the app's folder for copies / LPL photos), imports it into the library grouped as a version of the source as desktop groups it, keeps the source untouched. Foreground service with notification progress, cancel, one queue for all AI jobs; the darkroom stays usable.
3. **P10c · object mask** in the masks screens, as desktop's object mask (`src/develop/masks/object.c`, manual page "drawn masks › object"): pick "object" as a new shape; encode when the tool opens (progress shown, ~5 s), taps add (and long press or a toggle removes) points, the mask preview updates per tap; the result is darktable's own mask written to the XMP so the PC reads it. Works in both skins.
4. **P10e · RGB denoise**: as item 2 with desktop's output (TIFF or whatever desktop writes for the RGB path), background only, with the time estimate from the phone numbers shown before starting, and a memory gate.
5. Upscale: not built; say so in settings › AI next to the model (do not offer its download by default).

## Rules and acceptance
- CLAUDE.md rules; `upstream/` untouched; tokens only; nothing personal.
- Short tests green on the head commit: engine (default build now with AI), p2a-app (rule check + unit/screenshot), apk-only, p10a-ai. Do not wait for p2b.
- Screenshots of settings › AI, the object mask tool, the job notification/progress.
- Report `docs/experiments/P10b-ai-interface-REPORT.md` as CLAUDE.md asks; plain statement of what was not done.
- Do not merge: the reviewer merges.
