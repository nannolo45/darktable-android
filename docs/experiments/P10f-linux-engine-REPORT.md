# P10f: a Linux engine for servers (the NAS worker of LightPhotoLibrary)

Brief: LPL `docs/nas-worker-brief.md`, Part A (owner's request of 6 Dec 2026: heavy work from the phone to the NAS).
Branch `p10f-linux-engine`, from `main`; it first merged `p10a-ai-feasibility` (PR #61) for the AI code
(`engine/src/p10a_ai.c`, bridge section 13, `tools/fetch-onnxruntime.sh`, `DTA_AI=1`), and `main` after #61 was merged
(no conflict, the engine tag unchanged). My
changes are additive: new files, a new bridge section 14, one new case in `fetch-onnxruntime.sh`, one line in
`build-engine-linux.sh`, two lines in `engine/CMakeLists.txt`, a new block in `run_tests.sh`.

## Status

| brief item | state | evidence |
|---|---|---|
| A1 workflow: bridge + darktable + ONNX Runtime for Linux amd64 and arm64, relocatable tarball, release `engine-linux-<pin>-<hash>` | **done** | workflow `p10f-linux-engine`, runs 47686851411 and 47689312484 (both architectures green); release `engine-linux-04477d32-e55a4114e5c1` (pinned by LPL PR #52; the earlier `...-fc2b2cf8a17b` has "darktable" as its version string) |
| A2 `dtb_worker`: JSON in/out, render RAW+XMP to JPEG/TIFF at a size and quality, AI raw denoise -> DNG, AI RGB denoise -> TIFF, AI upscale 2x, model install, progress lines, cancel by signal | **done** | test C65 on 3 test raws, both architectures |
| A2 "same output as the phone's export and as darktable-cli where comparable" | **done** for the export: the worker calls `dtb_export_ex` (the phone's export); full-size PNG identical to darktable-cli of the same build on all 3 raws (max difference 0) | C65 "export vs darktable-cli" |
| A2 AI files "as desktop's neural restore writes it" | **partly**: the same darktable calls, order and defaults as `libs/neural_restore.c`'s batch path, file names as desktop's default patterns; the DNGs open again in the engine and in darktable-cli. **Not compared with a file made by desktop darktable** (no display on the build machines, as in P10a) | C65 "DNG opens in ..."; `engine/src/p10f_restore.c` |
| A3 rules (`CLAUDE.md`), PR not merged by me | done | nothing under `upstream/`, no patch |

## What was built

- **Bridge section 14** (`engine/include/dtbridge.h`, `engine/src/p10f_restore.c`): `dtb_ai_restore(task, out_path,
  options_json, progress, user, &json)` and `dtb_ai_restore_cancel()`, on the open image:
  - `rawdenoise`: by sensor class, as desktop: Bayer -> `dt_restore_raw_bayer` + `dt_imageio_dng_write_cfa_bayer`;
    X-Trans -> `dt_restore_load_rawdenoise_xtrans` + `dt_restore_raw_linear` + `dt_imageio_dng_write_linear`; linear raws
    the same with the linear model. Source Exif (`dt_exif_read_blob`, DNG mode), the camera's embedded JPEG as the DNG's
    preview, then `dt_exif_xmp_write_neural_restore(path, "raw-denoise")` (desktop's default "mark output").
  - `denoise` / `upscale` (2x, or 4x): the edit exported with `dt_imageio_export_with_flags` in linear Rec.2020 (high
    quality, full size, Exif) into a format module that takes the pixels, `dt_restore_process_tiled`, written as TIFF
    (16-bit default, deflate + predictor, the working profile (or a chosen one) converted with LCMS and embedded),
    detail recovery (`dt_restore_apply_detail_recovery`) below strength 100, as `_ai_write_image`.
  - written under a temporary name in the target folder and renamed on success (as `dtb_export_ex`).
  - progress: phases `load`, `render`, `model` (tiles done), `write`; cancel between tiles.
- **`engine/tests/dtb_worker.c`**: `dtb-worker --work <dir> [--models <dir>] [--threads n] [request|-]` (the tarball's
  `bin/dtb-worker` adds `--root`). Request `{"task": info|export|rawdenoise|denoise|upscale|install|bench, "options",
  "items": [{"id", "raw", "xmp", "out" | "out_dir"}], "files"}`; one JSON event per line (`start`, `item`, `progress`,
  `done`, `failed`, `cancelled`, `bench`, `models`, `end`); exit 0 / 1 (some failed) / 2 (bad request) / 3 (stopped) /
  4 (engine did not start). `out_dir` names as desktop (`<name>_raw-denoise.dng`, `_denoise.tif`, `_upscale.tif`,
  then `_1`, `_2`). SIGTERM / SIGINT stop the item in hand. darktable's own prints go to stderr (it prints to stdout).
- **Tarball** (`tools/pack-engine-linux.sh`): `bin/dtb-worker`, `lib/libdtbridge.so`, `lib/darktable/` (with
  `libonnxruntime.so`), `lib/deps/` (every library `ldd` finds outside the tree except glibc), `share/darktable`,
  `share/lensfun` (darktable reads `<datadir>/../lensfun` when the system has none, `iop/lens.cc`), `VERSION.json`,
  `LICENSES/`. Needs glibc >= 2.39 (Ubuntu 24.04 build); tested inside `python:3.12-slim` (Debian 13, glibc 2.41).
- **Tag** (`tools/ci/linux-engine-tag.sh`): `engine-linux-<darktable 8>-<12 hex>` over the pin, the bridge sources and
  the Linux build / pack scripts.
- **aarch64**: GCC stops at `src/common/bilateral.c:441` ("GCC does not currently support mixed size types for 'simd'
  functions"), a warning without an option (`-Wno-openmp-simd` does not silence it, run 47683803247) that darktable's
  `-Werror` (`src/CMakeLists.txt`, git checkouts only) makes fatal. The arm64 job builds with **clang + libomp**.
  ONNX Runtime for linux-aarch64 comes from the same Maven Java package as linux-x64 (same pinned SHA-256).

## Upstream surprises

- **Headless darktable has no job system**: `control/control.c` `dt_control_init(FALSE)` returns before starting
  anything (`running` stays DISABLED, the progress mutex is never initialised), so `dt_control_job_create` returns NULL
  and `common/ai/restore_*.c` get no job: no progress inside the model and no cancel until it ends (C65 stop: the
  worker's 20 s watchdog every time, run 47685333527). The bridge initialises that mutex once and marks the control
  system running only around `dt_control_job_create`; the job then runs on the synchronous queue (`control/jobs.c`
  `dt_control_add_job`, which runs SYNCHRONOUS jobs in place whatever the state). After that: stop in 0.1-0.25 s.
- `dt_print` writes to stdout (`[xmp_import] creating tag: ...` while importing a sidecar): a program that talks
  JSON on stdout must move darktable's stdout away.
- `restore_rgb.c` tiles at the model's size (768 px denoise, 512 px upscale): a picture smaller than a tile costs a
  whole tile (a 256 x 170 upscale takes as long as a 512 x 512 one, 30 s). Benchmarks must use whole tiles.

## How to reproduce

```
gh workflow run p10f-linux-engine.yml --repo nannolo45/darktable-android --ref p10f-linux-engine
# locally, with a build of tools/build-engine-linux.sh (DTA_AI=1) in <prefix> and the test images:
tools/p10a-fetch-models.sh /tmp/models-all && mkdir /tmp/models && for m in denoise-nind rawdenoise-nind upscale-realplksr; do ln -s /tmp/models-all/$m.dtmodel /tmp/models/; done
DTB_TEST_AI_MODELS=/tmp/models engine/tests/run_tests.sh <prefix>/bridge-build <prefix> <darktable-tests> /tmp/c65 C65
tools/pack-engine-linux.sh <prefix> /tmp/pack <tag>
echo '{"task":"export","options":{"format":"jpeg","max_width":1920,"max_height":1920},"items":[{"id":1,"raw":"a.cr2","out":"a.jpg"}]}' | /tmp/pack/stage/engine-linux-x86_64/bin/dtb-worker --work /tmp/w
```

## Results (CI run 47686851411; GitHub runners, 4 cores each: x86_64 `ubuntu-24.04`, aarch64 `ubuntu-24.04-arm`; not phone or NAS numbers)

C65: 13 checks per raw, all PASS on both architectures (3 raws x 2).

| | x86_64 | aarch64 |
|---|---|---|
| tarball (.tar.gz) | 92 866 471 B | 72 517 756 B |
| unpacked | 238.6 MB (libs 98.5 MB, darktable + ORT 123.3 MB, data 11.4 MB, lensfun 4.2 MB) | 199.9 MB |
| export full-size PNG vs darktable-cli (3 raws) | identical (max 0) | identical (max 0) |
| export mire1.cr2 (10.3 MP) full-size PNG, whole process | 3.4 s | 2.2 s |
| raw denoise Bayer, mire1.cr2 10.3 MP (model run) | 9.2 s (0.89 s/MP) | 8.7 s (0.84 s/MP) |
| raw denoise Bayer, hlrecovery.arw 20.2 MP | 21.3 s (1.05 s/MP) | 20.0 s |
| raw denoise X-Trans (linear path, demosaic included), xtransIV.raf 26.0 MP | 84.7 s (3.25 s/MP) | 79.8 s |
| RGB denoise, one 768 px tile (input 512 x 340) | 3.6 s | 3.3 s |
| 2x upscale, one 512 px tile (input 256 x 170) | 30 s | 31 s |
| stop (SIGTERM during the model -> engine gives up) | 0.09-0.25 s | 0.24-0.25 s |
| peak memory, export of the 26 MP raf / raw denoise of mire1 | 1.30 GB / 0.53 GB | 1.30 GB / 0.53 GB |

Inside `python:3.12-slim` (Debian 13): `info`, a 1920 px export and a raw denoise -> DNG of mire1.cr2 through
`bin/dtb-worker` on both architectures (rc 0).

## Questions for the reviewer

1. `dtb_worker.c` lives in `engine/tests/` beside `dtb_ai_bench.c` (PLAN.md 5 lists `engine/` as include, src,
   tests). It is a shipped program; a folder `engine/tools/` would be a layout change: yours to decide.
2. The bridge flips darktable's `control->running` around `dt_control_job_create` (see "surprises"). The alternative
   is a patch that lets headless darktable create jobs; I preferred no patch. The phone (P10b/P10d) can use the same
   call and gets progress and cancel inside the model too.
3. `dtb_ai_restore` takes an `input_max` option (feed the model a smaller export) only for tests and estimates;
   desktop always runs full size, and so do the LPL jobs.
4. PR #61 is merged; this branch contains main.
5. LPL contract: the phone's API for NAS jobs (R22) is proposed in LPL's `docs/nas-worker.md`; PLAN.md 4.3 is not
   edited here.

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKpzpRmWWMtGdgjh5EL
