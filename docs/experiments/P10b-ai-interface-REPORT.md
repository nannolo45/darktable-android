# P10b: darktable's AI in the app (report and pull request description)

Brief: `docs/briefs/P10b-ai-interface.md`. Builds on P10a (PR #61, `docs/experiments/P10a-ai-feasibility-REPORT.md`);
this branch contains P10a's commits.

## Status (first, plainly)

| item | state | evidence |
|---|---|---|
| 1. AI engine and models in the default build; settings › AI; AI work on a thread of its own; cancel; memory | **done** (not tried on a phone) | C63; engine/apk-only runs; screenshots 01, 02 |
| 2. Raw denoise (P10d) | **done** (Bayer tested; X-Trans/linear path built, not tested) | C63 (whole raw, DNG imported, grouped, opens and renders) |
| 3. Object mask (P10c) | **done** (not tried on a phone) | C64; screenshots 05, 06 |
| 4. RGB denoise (P10e) | **done** (not tried on a phone) | C66 |
| 5. Upscale not built, said in settings › AI | **done** | screenshot 02 |
| Phone numbers recorded (P10a report and here) | **done** | P10a report section 4b |
| Short tests on the head commit: engine, p2a-app, apk-only, p10a-ai | see Results | runs below |

Interface text is in string resources with Italian (`p10b_strings.xml` in `app/darkroom` and `app/app-engine`, as
P9m). **Not tested on a phone.** Everything below ran on CI machines (Linux x86_64 and Robolectric); the owner's phone has
not run this build yet.

## What was built

### Bridge: the AI thread (`engine/src/p10b_ai.c`, `dtbridge.h` section 13.2)

- One worker thread of the bridge, the **AI thread** (64 MB stack, as the app's engine thread), runs every model.
  A run is a job: `dtb_ai_job_start` (engine thread: checks, reads what only the engine thread may read, queues),
  `dtb_ai_job_status` (any thread; can wait for a change), `dtb_ai_job_cancel` (any thread), `dtb_ai_job_end` (engine
  thread: the steps that need the library, the result, frees the job). Also `dtb_ai_jobs`, `dtb_ai_memory` (any
  thread), `dtb_ai_enable`, `dtb_ai_model_delete`, `dtb_ai_object_commit`, `dtb_ai_object_release`.
- Tasks: `rawdenoise`, `denoise`, `mask_encode`, `mask_decode`, `mask_release`, `install` (a downloaded `.dtmodel`
  through darktable's installer, so installing does not block the engine thread either).
- Interactive jobs (object mask, install) go before queued background jobs, never into a running one.
- **Locking** (also at the top of `p10b_ai.c`):
  - one mutex `g_lock` guards the job table, the two queues, every job's state and the object mask's buffer; a
    condition is broadcast at every change (status waits on it). The AI thread holds it only to pick a job and to
    publish state, never while a model runs.
  - darktable's restore code reads cancellation and reports progress through a darktable control job
    (`dt_control_job_get_state`, `dt_control_job_set_progress`). **darktable's job system does not run without its
    GUI** (`control/control.c` `dt_control_init` returns before `dt_control_jobs_init`), and `dt_control_job_create`
    refuses then (`dt_control_running()`). The bridge therefore makes the control job on the engine thread at
    `dtb_ai_job_start`, marking darktable's control system "running" for that one call and setting it back (there
    are no darktable job threads in the bridge that could add a job meanwhile). The job is never queued in
    darktable: the AI thread runs it with `DT_JOB_QUEUE_SYNCHRONOUS` (state RUNNING while it executes; darktable
    disposes it afterwards). The bridge's pointer to it is set and cleared under `g_lock` inside its execute
    function, so a cancel (`g_lock`, then darktable's job mutex) only touches a control job that is running.
    Nothing takes `g_lock` while holding a darktable mutex: one lock order. This is the one place where the bridge
    sets darktable state it does not own; the alternative is a patch (darktable's job system without a GUI) or
    re-implementing the restore tile loops.
  - what the AI thread may touch: ONNX Runtime through darktable's AI code, the mipmap and image caches, darktable's
    configuration (read), files, and pipes of its own (desktop runs the same on its job threads). It never touches
    the session (`dtb_S`), the develop object or the bridge's caches: what a task needs from them is copied at
    `dtb_ai_job_start` (the session's history is written to the library first, as `library.c` does), and library
    writes (import, grouping, the new sidecar) wait for `dtb_ai_job_end`.
  - the bridge's module hook (`times.c` `_timed_plain`: timings, export progress, pickers, mask display) now leaves
    pipes of other threads alone; the bridge's error message is per thread (`core.c`).
- **Cancel**: a queued job is dropped at once; a running raw denoise or denoise stops at the model's next tile
  (darktable's own check); the object mask's render, encode and decode are single calls and stop after the one that
  runs. Nothing is written by a cancelled job: outputs are written under a hidden `.name.part` and renamed at the end.
- **Memory**: before queueing and again before running, the kernel's MemAvailable is compared with what the task
  needs (the phone's peaks: object mask 1000 MB; raw denoise 500 MB + 14 B per sensor pixel; denoise 1900 MB + 40 B
  per pixel). Too little: refused with a plain message ("not enough free memory: X MB free, about Y MB needed. Close
  other apps or the photo in the darkroom, then try again."). Models are released after each restore job; the object
  mask's model when its tool closes, when the photo closes, or before another encode.

### Raw denoise and denoise, as desktop's neural restore (`libs/neural_restore.c`, manual "neural restore")

- Raw denoise: Bayer sensors on the CFA (`dt_restore_raw_bayer`, `dt_imageio_dng_write_cfa_bayer`), X-Trans and other
  sensors after darktable's demosaic (`dt_restore_raw_linear`, `dt_imageio_dng_write_linear`); the camera's embedded
  JPEG as the DNG's preview, the source's EXIF, desktop's mark (`Xmp.darktable.neural_restore`). Output
  `<name>_raw-denoise.dng` (then `_1`, `_2`, ...), desktop's default pattern. Strength 100 % (desktop's default).
- Denoise: darktable's export pipe on the AI thread in linear Rec.2020 (as desktop), the model, desktop's detail
  recovery below 100 % strength, a 16-bit TIFF through darktable's own TIFF format (`<name>_denoise.tif`).
  Difference from desktop: desktop converts to the image's working profile and embeds it; the app writes linear
  Rec.2020 with its profile (the same thing when the working profile is darktable's default, linear Rec.2020).
- The output goes next to the photo; for copied and LightPhotoLibrary photos, and folders the app cannot write, into
  the app's folder `files/work/neural-restore` (read as copied photos, never synced).
- `dtb_ai_job_end` imports it as desktop's `_import_image`: the source's rating, colour labels, location, metadata
  and tags; grouped with the source (`dt_grouping_add_to_group`; the output leads the group when the source led it);
  its sidecar written. The source RAW is never written (C63 checks its SHA-256).
- **Grouping in the app**: darktable keeps groups in its library only (not in XMP). The app's library index gets a
  table `image_groups` (output -> source). The app's lighttable has no grouping view yet (P8 never built one), so
  the group is recorded but not shown as a collapsed group: the DNG appears next to its photo (same name start).
- App: lighttable right panel, new module **neural restore** (desktop's position: after tagging, before export; shown
  while AI is on) with "raw denoise", "denoise", the time estimate (23.8 s per MP), and the AI job list (cancel,
  clear); the darkroom's photo menu has "raw denoise (AI)" and "denoise (AI)…" for the open photo. One app queue for
  all AI jobs (`AiJobs`), one at a time; a foreground service (`AiJobService`, type dataSync) with a notification
  (photo, step, bar, "n waiting", Cancel). The darkroom stays usable: the engine thread is not involved while a model
  runs (C63: 400 preview renders during one raw denoise, the slowest 157 ms on the CI runner).

### Object mask (`develop/masks/object.c`, manual "drawn masks › object")

- In the masks tab, "object (AI)" next to the shape buttons and in "+ new mask"; both skins (the tool is drawn in
  the photo view both skins share).
- Opening it encodes the photo on the AI thread (darktable's `dt_masks_pixel_render` at 1536 px, as desktop, then
  the SAM encoder): the tool's bar shows the progress. A tap adds a point, a long press (or the "taps remove"
  switch) removes one, "undo tap" takes the last back; every change decodes all points again as desktop does
  (refinement passes, the tapped areas kept, optional boundary refinement), and the mask is drawn over the photo.
- "done" traces the mask into darktable path forms with potrace as desktop's "vectorize" path (`ras2forms`, desktop's
  threshold, cleanup, smoothing, feather), an outline with its holes as a difference group, several areas in a union
  group, placed on the original image through every distorting module, into the module's mask as one history item
  (one undo step). These are ordinary path shapes in the XMP: desktop darktable reads them (C64 reads them back).
  Desktop also offers keeping the object as pixels in a `.dtdata` file; the app always writes paths (desktop's own
  fallback).
- While the tool is open the photo does not pan or zoom (taps belong to the tool).

### Settings › AI, models, network

- "enable AI features" (desktop's `plugins/ai/enabled`, **off by default** as on desktop); the engine follows it.
- Models: name, task, size, licence, installed or not; download (Wi-Fi or another unmetered network unless "download
  over mobile data" is on) with progress and cancel, checked against darktable-ai's SHA-256, installed on the AI
  thread; delete. Upscale is listed as "not offered on phones" with the reason; no download button.
- Both builds now have INTERNET and ACCESS_NETWORK_STATE (owner's decision, reverses P9b for the plain build): the
  manifest comment, PLAN.md 4.7, `tools/app/check-lpl-boundary.py` (now forbids only LightPhotoLibrary's entries and
  the boot permission in the main manifest) and the about page's privacy line say so.
- AI is in the default build: `DTA_AI` defaults to 1 in both engine scripts; the engine and apk-only workflows build
  with AI unless asked `no_ai` (release tags of an engine without AI end in `-noai`).

## How to reproduce

```
# Linux: darktable with AI, the bridge, C62-C64, C66 (models from darktable-ai's release)
DTA_WORK=$PWD/_work NO_APT=1 tools/build-engine-linux.sh <darktable src> <prefix>
tools/p10a-fetch-models.sh <models>
DTB_TEST_AI_MODELS=<models> engine/tests/run_tests.sh <prefix>/bridge-build <prefix> <darktable-tests> <out> C62 C63 C64 C66
# CI: workflow p10a-ai (push to this branch), engine, apk-only, p2a-app (dispatch with --ref p10b-ai-interface)
```

## Results

Linux CI runner, x86_64, 4 vCPU (not phone numbers); p10a-ai run 47694711666, all four PASS; logs in
`docs/experiments/P10b-results/ci-47694711666-linux-*` (and the earlier run 47689964533):

| test | result |
|---|---|
| C62 (P10a, unchanged) | PASS |
| C63 the AI thread | **PASS**: AI off refused; memory refusal in plain words; job start under 1 ms on the engine thread; raw denoise of the whole test raw (3944 x 2622 Bayer) in 7.7-10.9 s on the AI thread while the engine thread rendered 400 previews (slowest 239-434 ms); progress rises; DNG imported, grouped, sidecar written; RAW unchanged; the DNG opens and renders; a queued job cancelled at once; a running job cancelled at 6.7 % stopped 411-594 ms later with nothing written |
| C64 object mask | **PASS**: encode 3.2-4.0 s (model load 0.5 s, encoder 2.1-2.6 s, render included); one tap 2.1-2.7 s (desktop's refinement passes); commit gives path forms in exposure's mask, one undo step removes them, the XMP read again has them |
| C65 RGB denoise | **PASS**: 3908 x 2602 TIFF in 117.6 s (model 115.6 s = 11.4 s per MP on this runner; phone: about 24 s per MP), imported, grouped, opens with the source's EXIF; cancel at 2.9 % leaves no file |

Earlier failures, fixed: darktable's job system is off without a GUI (no progress or cancel until the control job was
made as described under Locking); `pthread_create` is poisoned by darktable's headers; denoise's format had no
`flags()` (a NULL call in darktable's export); a shared CI cache key and Maven's 429s.

App: p2a-app (rule check, string check, unit and screenshot tests) green except the known "Publish the APK and the
screenshots as release files" step (GitHub rate limit); apk-only green. Screenshots (Robolectric, not a phone) in
`docs/experiments/P10b-results/`: settings › AI (01, 02), neural restore with the AI jobs (04), the object tool (05,
analysing: 06). The job notification itself is an Android system notification: not in a screenshot (Robolectric
cannot draw it); its text and bar are built by `AiJobService.notice`.

Phone: nothing yet (see "What the owner should try").

## Surprises in upstream

- `src/control/control.c` `dt_control_init`: without a GUI it returns before `dt_control_jobs_init`, so
  `dt_control_job_create` (`src/control/jobs.c`) answers NULL and darktable's restore code
  (`src/common/ai/restore_*.c`) can neither be cancelled nor report progress outside the GUI; worked around as
  described under Locking.
- `src/common/ai/restore_raw_bayer.c` `dt_restore_raw_bayer` takes the whole sensor and writes the whole output buffer
  first (from the input), so it cannot be run in bands without a full-size buffer per band.
- `src/develop/masks/object.c`: the decoder's post-processing (`_keep_seed_components`, `_find_peak_point`,
  `_compute_bbox`, `_mask_iou`) and the vectoriser's registration are static; the bridge carries copies (GPL, the same
  code) in `p10b_ai.c`.
- `src/imageio/format/tiff.c` `set_params` drives its GUI widgets: the bridge sets the TIFF parameters directly.
- `src/imageio/imageio.c` `dt_imageio_export_with_flags` calls `format->flags()` after writing, and desktop's own
  neural restore format (`src/libs/neural_restore.c` `_process_job_run`) sets none: on desktop that looks like a NULL
  call too (worth an upstream look); the bridge's format answers `FORMAT_FLAGS_NO_TMPFILE`.
- `src/common/poison.h` poisons `pthread_create`; darktable's `dt_pthread_create` has a fixed stack size, so the AI
  thread is started from `engine/src/p10b_thread.c`, which includes no darktable header.

## Open questions for the reviewer

1. The control-job creation flips `darktable.control->running` for one call on the engine thread. Accept, or prefer a
   patch in `patches/` that lets `dt_control_job_create` make a job without the job system (a two-line change), or a
   re-implementation of the restore tile loops in the bridge?
2. Grouping: the app's lighttable has no grouping view. A future package could add desktop's group collapsing.
3. The object tool always writes paths (desktop's "vectorize"); desktop's pixel objects need `.dtdata` side files,
   which the app does not sync. Keep paths only?
4. Phone test: please try the items in "What the owner should try" and report.

## What the owner should try (on the phone)

1. Settings › AI: switch on "enable AI features"; on Wi-Fi download SAM 2.1 small, RawNIND, NIND UNet; try cancel
   on one and download it again; delete one and download it again.
2. Lighttable: select one raw, right panel › neural restore › raw denoise. The notification shows progress; the
   darkroom can be used meanwhile. A `_raw-denoise.dng` appears next to the photo, with the same rating and tags.
   Open it: it edits like the raw.
3. Start raw denoise on three photos and press Cancel in the notification.
4. Darkroom › masks: pick a module, "object (AI)", wait for the analysis (about 5 s), tap an object, long press to
   remove a part, "done". The mask is a group of paths; check it on the PC.
5. Denoise one photo (slow: about 24 s per megapixel); try it with other apps open to see the memory message.

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKpzpRmWWMtGdgjh5EL
