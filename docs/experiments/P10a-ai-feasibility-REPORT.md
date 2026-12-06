# P10a: darktable's AI features on Android, feasibility (report and pull request description)

## Status

| stage | state | evidence |
|---|---|---|
| 1. upstream read, plan, unknowns | done | this file, "Plan" |
| 2. Linux x86_64 build with `USE_AI=ON`, inference through new bridge calls, test C62 | done locally (x86_64, 2 cores); CI not yet | `P10a-results/linux-x86_64-2cores-C62.log` |
| 3. Android arm64-v8a / x86_64 engine with ONNX Runtime | scripts and workflows written (engine workflow input `ai`, workflow `p10a-ai`); CI not yet run | |
| 4. benchmark action in the app | not yet | |
| 5. numbers from a phone, go / no-go | not yet | |

## Plan (stage 1)

Upstream at the pinned commit (`04477d32`): `src/ai/` is a static library on ONNX Runtime's C API (`backend_onnx.c`),
`src/common/ai/` holds segmentation (SAM 2.1 / SegNext) and restore (denoise, raw denoise, upscale), `src/common/ai_models.c`
the model registry, installer and downloader. On every Unix but Apple (`src/ai/CMakeLists.txt`, `ORT_LAZY_LOAD`), ONNX
Runtime is not linked: it is opened at run time with `g_module_open("libonnxruntime.so")`, falling back to
`<plugindir>/libonnxruntime.so` (`backend_onnx.c`, the `#ifdef ORT_LAZY_LOAD` branch of the ORT loader). That fits the
Android engine, which loads its libraries by absolute path: the library sits in `lib/darktable/` next to libdarktable
and is opened only when the first model loads.

What the port does (no file in `patches/`, nothing under `upstream/` touched):

- **ONNX Runtime**: the official prebuilt packages from Maven Central, version 1.24.3, MIT licence:
  `onnxruntime-android-1.24.3.aar` for both Android ABIs, and the Java package `onnxruntime-1.24.3.jar` for its
  `linux-x64` library (the Linux test build). `tools/fetch-onnxruntime.sh` downloads them and checks pinned SHA-256s.
  darktable's own `FindONNXRuntime.cmake` (default 1.24.4) downloads from GitHub releases with a checksum read from
  the GitHub API, and has no Android package at all (`Unsupported OS for ONNX Runtime auto-download: Android`); the
  build scripts therefore set the cache variables `_ORT_HEADER` and `_ORT_LIBRARY`, which the module keeps when they
  exist on disk, plus `ONNXRUNTIME_OFFLINE=ON`. 1.24.4 has no Android package; 1.24.3 has the same C API version (24).
- **Switch**: `DTA_AI=1` in the environment of `tools/build-engine-linux.sh` / `tools/build-engine-android.sh` turns on
  `USE_AI` (and `USE_AI_DOWNLOAD`, see question 2). Off by default; see "Build flag" below.
- **Bridge** (`engine/src/p10a_ai.c`, section 13 of `dtbridge.h`): `dtb_ai_info`, `dtb_ai_model_install`,
  `dtb_ai_run` (tasks `mask`, `denoise`, `upscale`, `rawdenoise`, through darktable's own functions, as desktop's
  `develop/masks/object.c` and `libs/neural_restore.c` call them), `dtb_ai_ort_bench` (one model file straight on ONNX
  Runtime with the CPU, XNNPACK or NNAPI execution provider: darktable's provider list has none of the two mobile
  ones). Present in every engine; without `USE_AI` they answer "not built".
- **Start-up**: with `HAVE_AI` the bridge starts darktable with `plugins/ai/enabled=TRUE` and
  `plugins/ai/models_path=<configdir>/ai-models` (or `DTB_AI_MODELS_DIR`).

Unknowns at the start, and what became of them:

1. Does darktable's AI code compile with the NDK (clang, bionic)? Linux: yes. Android: stage 3.
2. Does the prebuilt ORT load next to darktable's libraries? It has no NEEDED entries beyond bionic (`libdl`, `liblog`,
   `libandroid`, `libm`, `libc`: it carries its own C++ runtime) and 16 KB-aligned segments (0x4000), so it should.
3. Can darktable download the models on Android? No, as built today: the sysroot's libcurl has no TLS
   (`deps/recipes/curl.sh`, `--without-ssl`). See question 2.
4. Which execution providers does the Android ORT have? CPU, XNNPACK and NNAPI (symbols
   `OrtSessionOptionsAppendExecutionProvider_Nnapi`, `XnnpackExecutionProvider` in the arm64 library); darktable can
   use only CPU of these.
5. Memory: see question 4; the first Linux numbers already show a peak of 1.9 GB for one 768 x 768 denoise tile.

## Answers (filled in as stages land)

### 1. Build
- Linux x86_64, `USE_AI=ON`: builds (darktable and bridge), local build workspace. `darktable-cli --version`:
  `04477d3-dirty` (see "Surprises").
- Android: stage 3.
- ONNX Runtime 1.24.3 `libonnxruntime.so` sizes as shipped by Microsoft (already stripped): arm64-v8a 25 831 632 B,
  x86_64 31 316 520 B; linux-x64 (test build) 22 146 944 B.

### 2. Models
Source: release files of https://github.com/darktable-org/darktable-ai (GPL-3.0 repository of conversion scripts), as
`<id>.dtmodel` (a zip: `<id>/config.json` and `.onnx` files). darktable picks the release through
`releases-index.json` in that repository (darktable version -> release tag); the models below are in `nightly-5.7.0`
and `release-5.6.0`. Sizes and licences from that release's `versions.json` (committed as
`P10a-results/darktable-ai-versions-nightly-5.7.0.json`):

| id | default | download (B) | unpacked .onnx | licence (weights) |
|---|---|---|---|---|
| mask-object-sam21-small | yes | 169 639 526 | encoder 162.7 MB + decoder 20.6 MB | Apache-2.0 (SAM 2.1; its SA-1B training data has a research-only licence, model card) |
| mask-object-segnext-b2hq | no | 422 711 159 | | MIT |
| denoise-nind | yes | 55 008 210 | 59.1 MB (fixed 768 x 768 tile) | GPL-3.0 |
| rawdenoise-nind | yes | 57 700 134 | bayer 31.1 MB + linear 31.1 MB (512 x 512 packed tile) | GPL-3.0 |
| upscale-realplksr | yes | 54 935 127 | x2 29.6 MB + x4 29.7 MB (512 x 512 tile) | MIT |

The four default models are 337 MB to download, 364 MB installed.

### 3. It runs (Linux x86_64, build workspace, 2 cores: not phone numbers)
Test C62 (`engine/tests/dtb_test_p10a.c`), log `P10a-results/linux-x86_64-2cores-C62.log`:
- object mask, synthetic picture with a known disc, point in the disc: IoU 0.997 against the disc;
  on the test raw (`mire1.cr2`), point in the middle: a mask is produced (coverage 0.16 %).
- RGB denoise of a 1224 x 814 render: PSNR 32.6 dB against its input (changed, same picture).
- 2x upscale 512 x 340 -> 1024 x 680.
- raw denoise of a sensor crop of the CR2 through `dt_restore_raw_bayer`: PSNR 37.3 dB against the input.
- not compared with desktop darktable's GUI output: desktop's object mask and neural restore are GUI code
  (`develop/masks/object.c`, `libs/neural_restore.c`) and there is no display on the build workspace. The bridge
  calls the same functions those files call, with the same inputs where that was possible (object mask: the same
  `dt_masks_pixel_render` at the same 1536-pixel size); see "Differences from desktop".

### 4. Speed and memory on a phone
Stage 4/5.

### 5. Risks
Stage 5.

## Surprises in upstream
- `FindONNXRuntime.cmake` cannot find or fetch an Android ONNX Runtime and refuses to download without a checksum
  from api.github.com (unreachable from some build machines); cache variables get around both without a patch.
- darktable's version is `04477d3-dirty` in these builds (shallow clone, and the P4e patch applied), so the model
  downloader's `releases-index.json` lookup (darktable version -> release) cannot find a release: another reason the
  app downloads the models itself.
- The registry, installer and `dt_ai_models_get_active_for_task` work without the GUI; nothing in
  `src/common/ai/` needed GTK at run time.

## Build flag
`DTA_AI=1` (engine scripts) and the engine workflow's `ai` input; off in the default build (see question 5).

## How to reproduce (Linux)
```
DTA_WORK=$PWD/_work NO_APT=1 DTA_AI=1 tools/build-engine-linux.sh <darktable src> <prefix>
# models: <id>.dtmodel from https://github.com/darktable-org/darktable-ai/releases/download/nightly-5.7.0/
DTB_TEST_AI_MODELS=<folder of .dtmodel> engine/tests/run_tests.sh <prefix>/bridge-build <prefix> <darktable-tests> <out> C62
```

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKpzpRmWWMtGdgjh5EL
