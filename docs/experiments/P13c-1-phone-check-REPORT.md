# P13c-1 `p13c-1-phone-check`: the setup's "your phone" step

Brief: `docs/briefs/P13c-phone-check-and-walkthrough.md`, section P13c-1. Branch `p13c-1-phone-check`; code at commit
`6f20ce54753384bf60e29f4fb21960c3480a4f2b` (this report is a docs-only commit on top of it).

## 1. What the brief asked and what was delivered

| item | state | notes |
|---|---|---|
| new step "your phone" at position 4 (welcome, theme, layout, **phone**, photos, …) | done | `SetupStep.PHONE`; "step n of N" is now n of 10, plus "ready" |
| memory row: total memory, RAM class, darktable resources recommendation, "darktable may use about N GB of M", bar picture | done | recommendation "default" for every class, "small" below 3.5 GiB reported (`PhoneAdvice.SMALL_MEMORY_BELOW`). The bar shows darktable's share with a legend (darktable / Android and other apps). "Applies at the next start of the app" under the row, and the settings' "applies at the next start" line when the choice differs from the plan in force |
| processor row (cores, ABI, SoC on API 31+), marked information | done | `Build.SOC_MODEL` left out when blank or "unknown" |
| GPU row: `OpenClLibraries.probe()`, "test the GPU" running `Processing.setGpu(true, …)` (test photo fetch included), progress line, result on / off with reason / slower ("use anyway" stays in settings), "not available on this phone" | done | new `Processing.testGpu`: waits for darktable to start (the setup may show before the engine is ready; the wait is the test's first progress line), then `setGpu(true, …)`. Runs in `AppEngine.scope`, so it continues while the person goes on. After "off" there is "test again". `SetupGpu.UNAVAILABLE` is now passed (when no OpenCL library loads) |
| storage row: free bytes (`StatFs` of the app's files dir) → thumbnail cache 1024 / 512 / 256 / 128 at 32 / 8 / 2 GB | done | GB taken as GiB (2^30), as the rest of the processing code. Bar of the free space with the cache's share and a legend |
| screen row: smallest width dp, phone or tablet layout, information | done | tablet from 600 dp smallest width (Android's `sw600dp`); the text says the app picks the layout by itself |
| battery saver row, only when on | done | `PowerManager.isPowerSaveMode`; read again each time the step shows |
| photo access row | done | the photos step's button, or "allowed" (marked information then) |
| performance preferences row | **not done, by the brief's own rule** | none exists: `docs/inventory/preferences-mapping.md` says "demosaicing for zoomed-out darkroom" is not a preference of the pinned darktable, and there is no "prefer performance over quality" in it either. The only speed-related desktop preferences the phone carries (OpenCL fast mode, scheduling profile) do not trade quality for speed. The brief says "only preferences that exist in the app today; do not add new engine settings", so the row is left out (noted in `PhoneAdvice`'s comment) |
| "use the recommended settings" (all at once; rows already at the recommendation say "recommended ✓") | done | the page's main button (accent), with a line listing what it changes; "every setting is as recommended ✓" instead when nothing is left. It applies memory, cache **and starts the GPU test when a driver was found and never tested** (see open question 1) |
| each row with a choice opens its list as other pages do | done | memory (small / default / large) and thumbnails cache open the setup's list sheet |
| GPU section moved out of extras (extras keeps AI, export defaults, colour space) | done | extras' "later" line no longer names settings › editing |
| ready page "phone" row (memory · GPU · cache) going back to the step | done | e.g. "memory default · GPU on · thumbnails 1 GB"; "testing the GPU…" while the test runs |
| model: `PhoneProfile`, `PhoneAdvice.recommend(profile, prefs, processing)`, Advice with setting, recommended value, match, text | done | `app/darkroom/.../speed/PhoneAdvice.kt` (plain Kotlin). `Advice` is a sealed class (`Memory`, `ThumbnailCache`, `Gpu`), each with `setting`, `matches`, `why` (string resource). The app fills `PhoneProfile` in `app/app-engine/.../real/PhoneProbe.kt` |
| `SetupActions.onMemory`, `onGpuTest`; `SetupUi.phone`, processing state | done | `SetupUi.processing: ProcessingUi` (busy text, note, gpu, slower, memory, pending); `SetupGpu.of(phone, processing)` |
| unit tests for every class and boundary | done | `P13cPhoneAdviceTest` (8 tests) |
| screenshot tests: 12 GB with driver, 4 GB without, test running, finished on, finished off with reason, battery saver; darktable, modern, sumi; one Italian cut-off test | done | `P13cPhoneScreenshotTest` (18 shots, each at the top and scrolled to the end, plus 4 behaviour tests), `P13cPhoneItalianTest` (2 cut-off tests: no driver + battery saver + memory pending, and GPU off with reason). The step is also in `P13aThemesSetupTest` (all four themes × three variants), `P13bSetupStepsTest` and `P13aSetupItalianTest` (whole flow) |
| existing setup tests updated for 10 steps | done | `P13aTutorialTest` (step list, numbers), `P8a2FirstRunScreenshotTest` (walk 11 pages, "step 1 of 10", workflow "step 7 of 10", new phone shots, extras test now checks the GPU line is gone instead of "on") |

## 2. How to reproduce

```
python3 -I tools/l10n/check-strings.py
python3 -I tools/app/check-screen-rules.py
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=p13c-1-phone-check
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=p13c-1-phone-check
```

## 3. Results

- `check-strings.py`: 1971 strings checked, 0 problems. `check-screen-rules.py`: 213 files, 0 violations.
- p2a-app run **50657972233** on `6f20ce54`: `TOTAL tests 1498  failed 0  errors 0  skipped 0` (P13cPhoneAdviceTest 8, P13cPhoneScreenshotTest 22,
  P13cPhoneItalianTest 2, P8a2FirstRunScreenshotTest 35, P13aTutorialTest 13, P13aThemesSetupTest 12, P13bSetupStepsTest 4,
  P13aSetupItalianTest 2, all 0 failed). The job is marked failed only by its last step, "Publish the APK and the screenshots as
  release files" (HTTP 403 rate limit after 464 assets); the test step passed.
- apk-only run **50658408588** on `6f20ce54`: `BUILD SUCCESSFUL in 4m 48s`, no Kotlin errors (app-engine compiled, both flavours).
- Earlier runs on `dec74b0b` (first version): p2a-app 50655034052 (1498 tests, 0 failed; publish step 422), apk-only 50655464689 (success).
- Screenshots: release `app-preview-6f20ce547533`, files `a-p13c-phone-<theme>-<case>-1.png` / `-2.png`, `a-p13c-ready-phone-row.png`,
  `phone-it-sumi-p13c-phone-*.png`. Most telling: `a-p13c-phone-darktable-12gb-driver-1.png`, `a-p13c-phone-modern-4gb-no-driver-2.png`,
  `phone-it-sumi-p13c-phone-small-2.png`. (The theme-variant shots `phone-*-p13b-themes-setup-phone.png` are in the earlier release
  `app-preview-dec74b0bb537`; the second run's upload stopped at the rate limit before them.)
- No phone measurements were taken: the page's numbers in the screenshots come from made-up profiles in the tests.

## 4. Upstream surprises

None new. darktable's "memory it counts" (MemTotal less 1 GB below 8 GB, floor 512 MB) is taken from the existing comment in
`ProcessingResources.kt` (common/darktable.c); the "about N GB" figure is labelled "about" for that reason.

## 5. Open questions for the reviewer

1. "use the recommended settings" also starts the GPU test when a driver was found and never tested. That fetches a 16 MB test
   photo (as settings' switch does without asking). The button's line says "test the GPU" among the changes. If the owner would
   rather keep the test a separate tap, drop `Advice.Gpu` from `useRecommended`.
2. The probe says "not available" when neither `libOpenCL.so` nor `libOpenCL_adreno.so` loads from the app. The bridge may still
   find a driver by other paths when settings' switch is used; the brief asked for the probe, so the setup follows it.
3. The recommended cache size is exact: someone who chose 2 GB on a phone with 100 GB free is shown "recommended: 1 GB" and the
   button would lower it. An "at least" rule is a one-line change in `Advice.ThumbnailCache.matches`.
4. The GPU test's progress lines and result notes come from `Processing`/`GpuCheck` in English (as in settings); they are not
   translated (visible in the Italian screenshots).
5. `setup_gpu_note` (the old extras line) is no longer used; left in the string files so P13c-2 does not conflict.
