# P10a: darktable's AI features on Android, feasibility (report and pull request description)

## Status (first, plainly)

| | state | evidence |
|---|---|---|
| Engine builds with `USE_AI=ON`: Linux x86_64, Android arm64-v8a, Android x86_64 | **proven** (CI) | `P10a-results/engine-*-ai-report.txt`; p10a-ai runs below |
| One object mask, one RGB denoise, one raw denoise, one 2x upscale through new bridge calls, Linux | **proven** (test C62, CI and build workspace) | `P10a-results/ci-47665506812-linux-C62-summary.txt`, `linux-x86_64-2cores-C62.log` |
| The same four in the x86_64 emulator, through the engine | **proven** (CI) | `P10a-results/ci-47673501664-emulator-bench.log` |
| Emulator outputs compared with Linux outputs (IoU, PSNR) | **proven**: masks identical (IoU 1.0000), pictures 47-97 dB, raw 136 dB | `P10a-results/ci-47676324675-linux-vs-emulator.md` |
| Compared with desktop darktable's GUI output | **not done** (no display on the build machines; question 3) | |
| Benchmark action in the app (settings > about) | **built, not yet run on a phone** | `app/app-engine/.../AiBench.kt` |
| Phone numbers (speed, memory, providers on a real SoC) | **missing**: they need the owner to run the benchmark | |
| Model download inside the engine (`USE_AI_DOWNLOAD`) on Android | **does not work** (libcurl without TLS; a version string the model index does not know); the app downloads instead | question 2 |

Build flag: **off in the default build**. `DTA_AI=1` (engine scripts), input `ai` of the `engine` and `apk-only`
workflows; an AI engine has its own release tag (`...-ai`). Reason: not everything is green (no phone numbers,
memory risks, no interface), and the AI engine makes the APK 9.6 MB larger for a feature nobody can use yet.

## What the brief asked, item by item

| brief item | delivered |
|---|---|
| 1. Build for arm64-v8a and x86_64 with `USE_AI=ON`; ONNX Runtime package, version, licence, size; `FindONNXRuntime.cmake`; patches; APK size | **done**; no patch needed |
| 2. Models: source, sizes, licences, `USE_AI_DOWNLOAD` on Android, storage | **done**; engine download does not work, the app downloads |
| 3. It runs on Linux and in the emulator through new bridge calls with test ids; compare with desktop | **partly**: runs on both (C62, `dtb_ai_bench`); Linux vs emulator compared; **not** compared with desktop darktable's GUI |
| 4. Speed and memory on a phone: benchmark action, per task, per provider, copyable text | **partly**: action built (settings > about, plain build too); Linux and emulator numbers; **no phone numbers yet** |
| 5. Risks | **done** |
| Changes behind a build flag, off by default | **done** |
| Report, go / no-go, package list | **done**; go / no-go provisional until phone numbers |
| CI: engine, p2a-app, apk-only green | engine, p10a-ai and apk-only (default and ai) green; p2a-app green except its last step "Publish the APK and the screenshots" (GitHub rate limit, known) |

## How it was done

Upstream at the pinned commit (`04477d32`): `src/ai/` is a static library on ONNX Runtime's C API (`backend_onnx.c`),
`src/common/ai/` holds segmentation (SAM 2.1 / SegNext) and restore (denoise, raw denoise, upscale), `src/common/ai_models.c`
the model registry, installer and downloader. On every Unix but Apple (`src/ai/CMakeLists.txt`, `ORT_LAZY_LOAD`), ONNX
Runtime is not linked: it is opened at run time with `g_module_open("libonnxruntime.so")`, then
`<plugindir>/libonnxruntime.so` (`backend_onnx.c`). That fits the Android engine: the library sits in `lib/darktable/`
next to the plugins, is not in `load-order.txt`, and is opened only when the first model loads.

- **ONNX Runtime**: Microsoft's prebuilt packages from Maven Central, **1.24.3, MIT licence**:
  `onnxruntime-android-1.24.3.aar` for both Android ABIs, the Java package's `linux-x64` library for Linux.
  `tools/fetch-onnxruntime.sh` downloads them, checks pinned SHA-256s, retries two Maven hosts (429s happened in CI).
  darktable's default is 1.24.4, which has no Android package; 1.24.3 has the same C API version (24).
- **`FindONNXRuntime.cmake`**: no Android package (`Unsupported OS for ONNX Runtime auto-download`), and it refuses to
  download without a checksum from api.github.com. The build scripts set its cache variables `_ORT_HEADER` and
  `_ORT_LIBRARY` (kept when they exist on disk) and `ONNXRUNTIME_OFFLINE=ON`. **No file in `patches/`**, nothing in the
  darktable tree changed; darktable's install rule puts the library in `lib/darktable/`.
- **Bridge** (`engine/src/p10a_ai.c`, section 13 of `dtbridge.h`), in every engine; without `USE_AI`, `dtb_ai_info`
  answers `{"built": false}` and the others DTB_E_STATE:
  - `dtb_ai_info`; `dtb_ai_model_install` (darktable's installer, `dt_ai_models_install_local`);
  - `dtb_ai_run`: `mask` (as `develop/masks/object.c`: `dt_masks_pixel_render` at 1536 px, `dt_seg_encode_image`,
    `dt_seg_compute_mask` from one point), `denoise` / `upscale` (`dt_restore_process_tiled`, as `libs/neural_restore.c`),
    `rawdenoise` (`dt_restore_raw_bayer` on a sensor crop); on the open image or a synthetic picture;
  - `dtb_ai_ort_bench`: one model file straight on ONNX Runtime with CPU, XNNPACK or NNAPI (darktable's provider list
    in `ai/backend.h` has neither mobile provider), each in a forked child process so a provider that crashes is a
    result, not a dead app;
  - `dtb_ai_benchmark`: all of the above, a JSON result with a plain-text summary; each result also goes to stderr.
- **Start-up**: with `HAVE_AI` the bridge starts darktable with `plugins/ai/enabled=TRUE` and
  `plugins/ai/models_path=<configdir>/ai-models` (or `DTB_AI_MODELS_DIR`): models live in the app's files, not the APK.
- **Tests**: C62 (`engine/tests/dtb_test_p10a.c`; runs only when named, with a folder of `.dtmodel` files).
  `dtb_ai_bench` (`engine/tests/dtb_ai_bench.c`, in `bin/` of AI engines) runs the same steps from a shell on Linux and
  in the emulator; `tools/p10a-compare.py` compares their outputs; workflow `p10a-ai` runs it all.
- **App**: settings > about > "AI benchmark (experimental)" with "run AI benchmark" and "copy result". `AiBench.kt` gets
  the four default models (with the network permission, from darktable-ai's release; the plain build has none, brief
  P9b, so it reads them from the phone's Download folder), checks SHA-256, installs them through the bridge and runs
  `dtb_ai_benchmark` on the engine's scope. An engine without AI says so.

## Answers

### 1. Build

| | default engine | AI engine | difference |
|---|---|---|---|
| arm64-v8a engine tree (stripped) | 64 218 967 B | 90 404 343 B | +26.2 MB (ONNX Runtime 25 831 632 B) |
| x86_64 engine tree | 66 611 735 B | 98 313 935 B | +31.7 MB (ONNX Runtime 31 316 520 B) |
| arm64 engine archive (.tar.gz) | 22 343 647 B | 31 970 761 B | +9.6 MB |
| APK, plain build (darktable-arm64-v8a.apk), commit 822fb6d | 41 004 778 B | 50 624 298 B | **+9.62 MB (+23 %)** |
| APK, LightPhotoLibrary build (dt-android-arm64-v8a.apk), 822fb6d | 41 465 646 B | 51 085 166 B | +9.62 MB |

The AI engine passes the engine script's checks: every ELF segment 16 KB aligned (ONNX Runtime ships 0x4000-aligned),
no unresolved NEEDED entry (it needs only `libdl`, `liblog`, `libandroid`, `libm`, `libc`; its C++ runtime is static).
darktable's `src/ai` and `src/common/ai` compiled with the NDK (clang, API 29, `-Werror`) unchanged.

### 2. Models

Source: release files of https://github.com/darktable-org/darktable-ai, `<id>.dtmodel` (a zip: `<id>/config.json` and
`.onnx` files). darktable picks the release through `releases-index.json` (darktable version -> release tag); the models
are in `nightly-5.7.0` and `release-5.6.0`. From `versions.json` of `nightly-5.7.0`
(`P10a-results/darktable-ai-versions-nightly-5.7.0.json`):

| id | default | download (B) | unpacked | licence (weights) |
|---|---|---|---|---|
| mask-object-sam21-small | yes | 169 639 526 | encoder 162.7 MB + decoder 20.6 MB | Apache-2.0 (model card: SA-1B training data has a research-only licence) |
| mask-object-segnext-b2hq | no | 422 711 159 | | MIT |
| denoise-nind | yes | 55 008 210 | 59.1 MB, fixed 768 x 768 tile | GPL-3.0 |
| rawdenoise-nind | yes | 57 700 134 | bayer 31.1 MB + linear 31.1 MB, 512 x 512 packed tile | GPL-3.0 |
| upscale-realplksr | yes | 54 935 127 | x2 29.6 MB + x4 29.7 MB, 512 x 512 tile | MIT |

Default set: 337 MB to download, 364 MB installed.

**`USE_AI_DOWNLOAD` on Android does not work as built.** (a) The sysroot's libcurl has no TLS
(`deps/recipes/curl.sh`, `--without-ssl`) and every model URL is https. (b) darktable's version in these builds is
`04477d3-dirty` (shallow clone plus the P4e patch), so `releases-index.json` (version -> release) finds no release even
with TLS. curl with TLS and a CA bundle at `share/curl/curl-ca-bundle.crt` (read by `common/curl_tools.c`) would fix (a)
only. So **the app downloads** and installs with darktable's installer. Storage: `<configdir>/ai-models/<id>/` in the
app's files; downloads go to the app's cache and are deleted after installing.

### 3. It runs

Linux x86_64 (CI run 47665506812, test C62 PASS; also on the build workspace):
- object mask, synthetic picture with a known disc, point in the disc: **IoU 0.997** against the disc;
- object mask on the test raw (`mire1.cr2`, a test chart), point in the middle: a mask (0.16 % of the picture);
- RGB denoise of a 1224 x 814 render: PSNR 32.6 dB against its input (changed; the same picture);
- 2x upscale 512 x 340 -> 1024 x 680;
- raw denoise of a 1024 x 1024 sensor crop through `dt_restore_raw_bayer`: PSNR 38.8 dB against its input.

x86_64 emulator (API 33, 4 cores, 6 GB; run 47673501664): all four ran through the engine (`dtb_ai_bench` exit 0):
the same mask coverage on the test raw (0.00159), denoise PSNR vs input 32.77 dB (Linux 32.63), raw denoise 38.78 dB
(Linux 38.78). The output files compared directly: "Linux vs emulator" at the end.

**Not compared with desktop darktable**: object mask and neural restore are GUI code on desktop
(`develop/masks/object.c`, `libs/neural_restore.c`) and the build machines have no display. The bridge calls the same
functions; known input differences from desktop: denoise / upscale take the 8-bit render (`dt_masks_pixel_render`)
converted to linear Rec.709, where desktop feeds the export pipe's float output in linear Rec.2020 with
`dt_restore_set_profile`; raw denoise runs on a crop, not the whole sensor, and writes no DNG.

### 4. Speed and memory

**No phone numbers yet.** The owner runs settings > about > "run AI benchmark" in the AI APK (`apk-only` with `ai`,
release `dt-android-<commit>-ai`) and pastes the copied text. What exists:

| | Linux CI runner, x86_64, 4 vCPU | x86_64 emulator, 4 cores (not a phone) |
|---|---|---|
| object mask: model load | 427 ms | 1098 ms |
| object mask: encode (1536 x 1024 render) | 2356 ms | 6004 ms |
| object mask: decode one point (again) | 118 (81) ms | 166 (233) ms |
| object mask: peak memory | 1044 MB | 1070 MB |
| RGB denoise: per megapixel | 11.2 s | 22.5 s |
| RGB denoise: peak memory (768 x 768 tiles) | 1920 MB | 1942 MB |
| 2x upscale: per input megapixel | 191 s | 280 s |
| 2x upscale: peak memory | 1800 MB | 1822 MB |
| raw denoise, model alone, one 512 x 512 packed tile (1 sensor MP) | 0.51 s, 531 MB | 0.67 s, 506 MB |
| raw denoise through darktable, 1 MP crop | 2.0 s, 574 MB | 2.6 s, 595 MB |

Execution providers, the same model files straight on ONNX Runtime, emulator (Linux's ORT has no mobile provider):

| model | CPU | XNNPACK | NNAPI |
|---|---|---|---|
| SAM encoder 1024 | 3.3 s, 1171 MB | works, 6.3 s, 2076 MB | **process died, SIGFPE** |
| denoise 768 tile | 4.2 s, 1845 MB | works, 4.0 s, 1709 MB | fails (`ANEURALNETWORKS_OP_FAILED`) |
| raw denoise 512 tile | 0.67 s | works, 0.75 s | works, 7.0 s |
| upscale 512 tile | 30.2 s, 1737 MB | **exhausted the 6 GB emulator: kernel OOM panic, reboot** (run 47668611791); skipped by default since | fails (`ANEURALNETWORKS_OP_FAILED`) |

In the emulator NNAPI is Google's CPU reference driver and XNNPACK runs x86 code: neither says anything about a
phone's NPU/GPU, which is why the benchmark tries all three on the phone (in child processes).

### 5. Risks

- **Time**: a 24 MP photo is ~24 x the per-MP numbers: RGB denoise minutes (4.5 min on the CI runner); upscale 76 min on
  the CI runner for a 24 MP input; raw denoise ~1 min. Long runs need a foreground service, progress and cancel
  (`dt_restore_process_tiled` takes a control job for both) and heat the phone, which throttles after a minute or two
  of all cores.
- **Memory**: ONNX Runtime's memory is outside darktable's accounting. Peaks: 1.0 GB (mask), 1.9 GB (denoise; its tile is
  fixed in the model, smaller tiles need another export), 1.8 GB (upscale), 0.5 GB (raw denoise). The app gives darktable
  1.4-1.9 GB on a 6-8 GB phone (`ProcessingResources`): denoise next to an open photo risks the low-memory killer.
  XNNPACK needed more than CPU on the encoder and ran the emulator out of memory on upscale.
- **Engine thread**: every call blocks the bridge's one engine thread for its whole run (the benchmark: minutes). An
  interface needs the AI work on a thread of its own; the bridge's one-thread rule does not allow that today
  (darktable runs this code on job threads on desktop).
- **OpenCL**: no interaction: ONNX Runtime runs on the CPU (or XNNPACK/NNAPI); both compete for cores and memory if
  they run at once.
- **Providers**: NNAPI killed the process (SIGFPE in libonnxruntime) on one model and is deprecated since Android 15.
  darktable itself uses only CPU here; XNNPACK or NNAPI in darktable would need code in `ai/backend_onnx.c`
  (`_enable_acceleration`), i.e. a patch, unless upstream adds them.
- **Licences**: SAM 2.1 Apache-2.0 (research-only training data per the model card), NIND GPL-3.0, RealPLKSR MIT,
  ONNX Runtime MIT. No model is in the APK.
- **Interface**: object mask belongs in the existing masks screens (darktable keeps the result as a path mask, so XMPs
  stay desktop-compatible); neural restore is a lighttable / export action that writes a new file (DNG or TIFF) next to
  the photo and imports it, as on desktop.

### 4b. Phone numbers (added by brief P10b)

The owner ran the benchmark on 6 Dec 2026 on the owner's phone (Snapdragon 865 class, 8 cores, 11.2 GB as reported,
Android 13; APK `dt-android-822fb6df9fd9-ai`). Labelled **phone**:

| | phone |
|---|---|
| models installed (darktable's installer) | sam21-small 897 ms, denoise-nind 279 ms, rawdenoise-nind 301 ms, upscale 293 ms |
| object mask 1536 x 1024: load / encode / decode first / again | 545 / 4833 / 122 / 256 ms; peak 910 MB |
| RGB denoise 1224 x 816 | 23.8 s = 23.8 s per input MP; peak 1769 MB |
| 2x upscale 612 x 408 -> 1224 x 816 | 103.3 s = 414 s per input MP; peak 1998 MB |
| ONNX Runtime alone, CPU: SAM encoder 1024², first / next | 3778 / 3599 ms (2028 MB) |
| ONNX Runtime alone, CPU: denoise 768² | 5095 / 5069 ms (1509 MB) |
| ONNX Runtime alone, CPU: raw Bayer 4 x 512² | 888 / 886 ms (453 MB) |
| ONNX Runtime alone, CPU: upscale 512² | 51.8 s (1786 MB) |
| XNNPACK | slower than CPU on every model (SAM encoder 10.8 s) |
| NNAPI | fails on every model (the child process ends with status 1) |
| whole benchmark | 298 s |

Verdicts from these (brief P10b): object mask **go** (encode about 4.8 s); raw denoise **go** (about 0.9 s per sensor MP:
a 24 MP raw about 25 s); RGB denoise **go only as background work** (about 24 s per MP: a 24 MP photo about 10 min);
upscale **no-go**. CPU provider only.

## Go / no-go (provisional: x86_64 numbers; phone numbers pending)

| feature | verdict | why |
|---|---|---|
| raw denoise (lighttable action, DNG next to the RAW) | **go** | ~0.5-0.7 s per sensor MP for the model, 0.5 GB; a 24 MP raw in about a minute |
| object mask (masks screens) | **go if a phone encodes in under ~10 s** | one encode per photo (2.4 s CI, 6 s emulator), then 0.1-0.2 s per tap; 1 GB peak |
| RGB denoise (lighttable / export action) | **conditional**: in the background, with progress, cancel and a memory check | 11-22 s per MP, 1.9 GB peak |
| upscale 2x | **no-go** on phone CPUs | 190-280 s per input MP; XNNPACK ran out of memory |

## Proposed packages

- **P10b, AI engine and models**: AI engine in the default build (+9.6 MB); settings > AI (on/off; models: download,
  delete, sizes, licences); decision on network for the plain build; AI work on a bridge thread of its own, with cancel.
- **P10c, object mask** in the masks screens: encode when the tool opens, taps add or remove; darktable's own mask.
- **P10d, raw denoise** as a lighttable action: DNG written and imported, grouped with the source (desktop's
  `neural_restore` flow); foreground service, progress, cancel.
- **P10e, RGB denoise** as P10d with TIFF, gated on the phone's memory class.
- Upscale: not planned unless a phone's numbers or a smaller model change the picture.

## Surprises in upstream

- `cmake/modules/FindONNXRuntime.cmake`: no Android package; refuses downloads without a checksum from api.github.com.
- `src/common/ai_models.c` `_find_latest_compatible_release`: keys the model release on darktable's version string; a
  shallow or patched build (`04477d3-dirty`) finds none.
- `src/ai/backend.h` `dt_ai_providers[]`: no XNNPACK or NNAPI; on Android darktable can use only the CPU provider.
- `src/common/ai/restore_raw_bayer.c` `dt_restore_raw_bayer` takes the visible area from the image's `p_width` /
  `p_height` / `crop_x` / `crop_y`, not from its width / height arguments: a crop needs those set, or it writes out of
  bounds (the first crop run here corrupted the heap).
- The registry, installer, segmentation and restore work without the GUI; nothing in `src/common/ai/` needed GTK.

## Open questions for the reviewer and the owner

1. Network for the plain build: give it the INTERNET permission for model downloads (against P9b's "no network"), or
   keep "save the four files from the browser into Download"?
2. Should the default build carry the AI engine (+9.6 MB) before any AI interface exists? This branch says no.
3. Please run the benchmark on the phone (AI APK from `apk-only` with `ai`): the go / no-go waits for it.

## How to reproduce

```
# Linux (darktable, bridge, dtb_test, dtb_ai_bench)
DTA_WORK=$PWD/_work NO_APT=1 DTA_AI=1 tools/build-engine-linux.sh <darktable src> <prefix>
tools/p10a-fetch-models.sh <models>
DTB_TEST_AI_MODELS=<models> engine/tests/run_tests.sh <prefix>/bridge-build <prefix> <darktable-tests> <out> C62
<prefix>/bridge-build/dtb_ai_bench <prefix> <work> <models> <out> <raw> <xmp>
# Android AI engines, Linux, emulator and comparison: workflow p10a-ai (push to this branch, or dispatch from main)
# AI APK: gh workflow run apk-only -f ai=true      AI engine alone: gh workflow run engine -f ai=true
```

CI runs: p10a-ai 47665506812 (Linux C62 pass; emulator SIGFPE before the fork), 47668611791 (emulator OOM panic on
XNNPACK upscale), 47673501664 (emulator complete, exit 0; comparison broken by pip), 47676324675 (last: below);
engine (default) 47674452453; apk-only ai 47674449644, default 47675444475; p2a-app 47674455375 (all but the publish
step).

## Linux vs emulator

p10a-ai run 47676324675 (all jobs green), the files `dtb_ai_bench` wrote on the Linux CI runner and in the x86_64
emulator from the same inputs (`P10a-results/ci-47676324675-linux-vs-emulator.md`):

| file | Linux vs emulator |
|---|---|
| object mask, synthetic | IoU 1.0000, coverage 0.1253 / 0.1253 |
| object mask, test raw | IoU 1.0000, coverage 0.0016 / 0.0016 |
| RGB denoise, synthetic | PSNR 97.2 dB, max difference 1 of 255 |
| RGB denoise, test raw render | PSNR 47.5 dB, max difference 53 of 255 (the input render itself differs slightly between the two engines; the synthetic case, same input, is 97 dB) |
| 2x upscale, synthetic | PSNR 95.0 dB, max difference 1 of 255 |
| 2x upscale, test raw render | PSNR 80.1 dB, max difference 2 of 255 |
| raw denoise, sensor crop | PSNR 136.3 dB, max difference 1 of 65535 |

The port computes the same results as the Linux build. Emulator timings vary between runs on the shared CI machines
(this run: mask encode 12.1 s, denoise 41 s/MP, against 6.0 s and 22.5 s in run 47673501664); the table in question 4
uses the faster run, and neither is a phone.

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKpzpRmWWMtGdgjh5EL
