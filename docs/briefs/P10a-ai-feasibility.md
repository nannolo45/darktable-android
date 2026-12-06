# P10a · darktable's AI features on Android: feasibility

The owner asked for darktable's AI features in the app. PLAN.md lists `USE_AI` as "not a goal for v1"; this brief is the first step of lifting that, and builds **no interface** beyond a benchmark action.

Upstream at the pinned commit has: AI object masks (`src/common/ai/segmentation.c`; models `mask-object-sam21-small`, `mask-object-segnext-b2hq`), neural restore (`src/common/ai/restore*.c`, `src/libs/neural_restore.c`; models `denoise-nind`, `rawdenoise-nind`, `upscale-realplksr`), a model registry and downloader (`src/common/ai_models.c`, `data/ai_models.json`), all on ONNX Runtime (`src/ai/`). Read `upstream/darktable/dev-doc/AI.md` and `AI_Tasks.md` first.

## Questions to answer, with numbers
1. **Build**: does the engine build for Android arm64-v8a (and the x86_64 emulator) with `-DUSE_AI=ON`? Which ONNX Runtime (official `onnxruntime-android` prebuilt, version, licence, size of the `.so` per ABI)? What had to be done for `FindONNXRuntime.cmake`, and does anything need a file in `patches/` (never edit `upstream/`; stop and describe if a patch is needed)? APK size before / after.
2. **Models**: where they come from (`ai_models.json` URLs), their sizes and licences, whether `USE_AI_DOWNLOAD` works on Android (libcurl, TLS certificates) or the app must download them itself; where they are stored (app files, not the APK).
3. **It runs**: on the Linux x86_64 test build and in the emulator, through the engine (new bridge calls behind `dtbridge.h`, test ids from `engine/tests/TEST-IDS.md`): one object mask from a point prompt on a public test image, one RGB denoise, one raw denoise, one upscale. Compare the Linux output with desktop `darktable` built from the same commit where that is practical (mask IoU, PSNR); say plainly where it was not compared.
4. **Speed and memory on a phone**: add a benchmark action (settings › about, plain build too) that downloads the default models on request and reports, per task: model load time, time per run at the sizes the features use (mask encoder + decoder; denoise per megapixel; upscale 2x), peak memory, and which execution provider ran (CPU, XNNPACK, NNAPI; try them and report which work). Its result must be copyable as text so the owner can paste it. Label emulator numbers as emulator numbers.
5. **Risks**: thermal / time limits for full-size denoise, memory against the app's current limits, interaction with the engine thread and the OpenCL path, what an interface would need (object mask inside the existing masks screens; neural restore as a lighttable/export action as on desktop).

## Deliver
- Branch `p10a-ai-feasibility`, engine and app changes behind a build flag that is **off in the default build** unless everything above is green (say which you chose and why).
- `docs/experiments/P10a-ai-feasibility-REPORT.md`: answers 1–5 with numbers, a go / no-go per feature, and a proposed package list (P10b…) for the interface work.
- CI: engine workflow, p2a-app, apk-only green. Short tests only.
- No personal data in the repository. Do not merge: the reviewer merges.
