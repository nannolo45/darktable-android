# ai-tab-parity: desktop's preferences › AI on the phone (report and pull request description)

Asked by the owner after the X8b recheck (docs/experiments/X8b-preferences-recheck-REPORT.md, question 5 and the 6.12
row). Reference: upstream at the pinned commit 04477d3, `src/gui/preferences_ai.c`, `src/common/ai_models.c`,
`src/ai/backend_common.c`, `data/darktableconfig.xml.in` (keys `plugins/ai/*`). Nothing under `upstream/` was changed.

**Not tried on a phone.** Everything below ran on CI machines (Linux x86_64 and Robolectric).

## 1. Item by item

| item | state | evidence |
|---|---|---|
| model repositories: list, add, remove; desktop's default repository | **done** | settings › AI › repositories: `darktable-org/darktable-ai` first, not removable (desktop's row zero); add… takes `owner/repo` (desktop's pattern), refuses a listed one, reads the repository's model list and asks desktop's "add this repository?" with its text; remove. Stored as desktop's `plugins/ai/third_party_repositories` list (AiPrefs). Unit test AiTabParityTest, screenshots 04, 06 |
| "check for updates" and "automatically check for model updates" | **done** | check asks every repository as desktop does (raw.githubusercontent.com/<repo>/HEAD/releases-index.json -> release for this darktable version -> its versions.json); auto check on (desktop default), once per app start, quiet, only when AI is on (desktop's rule). Unit tests for the parsing and the version rule |
| update available indication, update action | **done** | model status "update available" (a newer version in the repository the model came from; models imported from a file have none, desktop's rule) and "update required" (darktable's min_version, from the engine); the result of a check is desktop's dialog as a card ("n models have updates available" / "… must be updated" / "could not reach n repositories", later / update now); each outdated row has "update". Screenshots 02, test `controlsCallTheirActions` |
| import model from file (.dtmodel, Android picker) | **done** | "import from file…" opens Android's document picker; a .dtmodel is copied to the cache, its top folder read as the id (desktop's `_zip_top_dir`), installed by darktable's installer on the AI thread; the row shows "source: imported from file". Bridge test C88 installs a file archive and checks how darktable lists it |
| per-model enabled switch, honoured by the features | **done** | desktop's "enabled" column is `plugins/ai/models/active/<task>`: one model per task, or none (`_on_enabled_toggled`). The switch sends it to darktable (`dtb_conf_set`, new whitelist keys); darktable's own loaders read it (`common/ai/restore.c`, the object mask via `dt_ai_models_get_active_for_task`). The app's neural restore buttons and the masks' "object (AI)" now follow the task's enabled model (`AiModels.taskReady`) instead of fixed model ids. C88: off / on read back through `dtb_ai_info` |
| other options of the tab | **done**, with one **not done** | download / update default (default catalog models not on disk or outdated, one after the other); per-row download / update / cancel / delete instead of desktop's check boxes + "download / update selected" / "delete selected"; "install from repository…" (the chosen repository's models beyond the catalog, desktop's rule; desktop's "replace installed model?" question); model rows show desktop's columns (name, task, status, version, source, default, enabled). **Not done:** desktop's model card (click on a model: scope, author, source, paper, training data, notes): it needs a bridge call reading the model's config.json; the phone shows name, task, size and licence |
| execution provider | **done (auto / CPU) / not applicable (the rest)** | "AI acceleration" offers auto and CPU, desktop's default auto: exactly the entries desktop's combo shows on a platform whose ONNX Runtime advertises no GPU provider (`_provider_visible`, `dt_ai_providers_bundled`). Sent to darktable (`plugins/ai/provider`, `dt_ai_registry_set_provider`). CUDA, MIGraphX, OpenVINO, CoreML, DirectML are not compiled for Android in darktable's table (`ai/backend_common.c dt_ai_providers[]`). The engine's ONNX Runtime has XNNPACK and NNAPI, but darktable's provider table does not include them (adding them is an upstream change), and P10a measured XNNPACK slower than CPU on every model and NNAPI failing on every model. The ONNX Runtime library row is shown as "bundled (CPU only)" and the GPU index rows are not shown (no such providers), both with the reason |
| network respects "download over mobile data" | **done** | update checks (auto and manual), repository lists, adding a repository and downloads all go through the same check (Wi-Fi or another unmetered network unless the switch is on); the automatic check is skipped quietly otherwise |
| bridge additions minimal, test C88 via g0-app | **done** | `dtb_conf_set/get` whitelist: `plugins/ai/models/active/{mask,denoise,rawdenoise,upscale}` (a model id or "", ids with `/ \ ,` control characters, `.` or `..` refused) and `plugins/ai/provider` (auto / CPU). `dtb_ai_info` adds name, version, min_version, status, from_catalog, origin, active per model, the per-task models, the official repository and the provider (added members only). C88 PASS (below) |
| strings, Italian, check-strings | **done** | `aitab_strings.xml` in app/darkroom and app/app-engine, values and values-it; `python3 -I tools/l10n/check-strings.py`: 1819 strings, 0 problems. The two "download the model …" notes of neural restore now say "no model is enabled for …" |
| unit + Robolectric screenshot tests | **done** | AiTabParityTest (8 tests), AiTabParityScreenshotTest (3 tests, one setContent each); P10b's screenshot tests unchanged and passing |
| preferences-mapping.md AI rows | **done** | the 6.12 row is split into 13 rows (a 9, b 1, c 2, — 1); counts updated |

Differences from desktop, on purpose:
- AI off: desktop greys the rows out; the phone hides them (P10b's design, kept: its screenshot test asserts it).
- Desktop's "manage repositories…" is a button inside the "install from repository" dialog with cancel / ok; the phone
  shows the repositories as a section of settings › AI and applies each add / remove at once.
- The app records where it installed a model from (`AiPrefs.origins`), because darktable's installer marks everything
  the app installs as "file" (the app downloads, `dt_ai_models_install_local` installs) and the engine's darktablerc is
  only written at a clean shutdown (`dt_cleanup`), which Android rarely gives. For the same reason the app keeps the
  per-task choices and sends them at every start; after a delete or install it follows darktable's own change (desktop's
  fallback to the default model, `_activate_if_unset`).
- The download's checksum comes from the repository's versions.json (as desktop), no longer from a table in the app.
  The model list is darktable's registry (catalog + models found on disk), so it now also shows the catalog's
  "mask segnext vitb-sax2 hq" (422 MB), as desktop does; names are darktable's catalog names.
- Upscale models stay "not offered on phones" (P10b); "install from repository" refuses them with the reason.

## 2. How to reproduce

```
python3 -I tools/l10n/check-strings.py
python3 -I tools/app/check-screen-rules.py
sh engine/tests/check_test_ids.sh
# CI (dispatch with ref ai-tab-parity):
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=ai-tab-parity
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=ai-tab-parity -f "inputs[tests]=C88 C82 C86"
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=ai-tab-parity
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=ai-tab-parity
# locally with a Linux AI engine: engine/tests/run_tests.sh <bridge-build> <prefix> <darktable-tests> <out> C88
```

## 3. Results (CI, x86_64, not phone numbers)

- engine 49170496011: success (Android arm64-v8a and x86_64 engines with AI build the bridge changes).
- g0-app 49171600748 (tests C88 C82 C86), Linux bridge tests:
  - **C88 PASS** (cr2): fresh folder: no mask model, 5 catalog models listed; imported model: name "aitab test mask",
    version 2.0, status downloaded, origin file, active; enabled off and on through `plugins/ai/models/active/mask`;
    bad ids and an unknown task refused; provider CPU and auto read back, CUDA and cpu refused; denoise-nind 0.5:
    update_required (below the catalog's min_version 1.0), not "installed"; delete: imported model gone, mask
    without a model; denoise-nind not downloaded.
  - C82 PASS (cr2, raf, arw), C86 PASS (cr2): the X8 / X8b keys unchanged.
  - **Not green as a whole run:** its G0 "apk" job (the G0 instrumented test APK, not affected by this branch) failed
    first on Maven Central's HTTP 429 while resolving Gradle dependencies, then twice in "Fetch both engine archives"
    with "release not found" although the release `engine-04477d32-7bcf996e2068` exists (REST API, published 22:11).
    Rerun as allowed and then left alone to spare the Actions quota; the emulator job was therefore skipped. The
    bridge tests (job "linux") are the part this branch needs and passed; the app's APKs build in apk-only.
- p2a-app 49171596634: rule check, Italian text check, "Unit and screenshot tests" BUILD SUCCESSFUL (AiTabParityTest 8/0
  failed, AiTabParityScreenshotTest 3/0 failed), interface preview APK BUILD SUCCESSFUL; only the final "Publish the
  APK and the screenshots as release files" step failed (known).
- apk-only 49171598560: success.

Screenshots (Robolectric, not a phone): `phone-darktable-aitab-01-general` … `-06-repositories` in the p2a-app
artifacts.

## 4. Surprises in upstream

- `src/common/ai_models.c dt_ai_models_install_local` records every installed archive as `file`, and
  `_activate_if_unset` makes it the task's model even when the user had cleared the task (the key holds ""): desktop's
  own downloads go through `dt_ai_models_download_sync`, which records the repository instead.
- `dt_ai_models_get_active_for_task` writes the default model into darktablerc the first time it is asked (documented
  side effect), so asking `dtb_ai_info` can create the key.
- `src/ai/backend_common.c dt_ai_providers[]` has no Android providers; XNNPACK / NNAPI would need code in
  `ai/backend_onnx.c` (upstream).
- Pre-existing, not fixed here: app/app-engine's `p9m_strings.xml` defines `ai_installing` and `ai_downloading` with
  arguments, the same names as app/darkroom's settings strings without arguments; in the APK the app module's value
  wins, so settings › AI's "installing…" may show "installing %1$s…". Worth a rename in a later package.

## 5. Open questions for the reviewer

1. Desktop's model card (click on a model) needs a bridge call (`dt_ai_models_get_card`); add it in a follow-up?
2. Should the repositories section move behind "install from repository…" (desktop's place), or stay visible?
3. P10b's screenshot test fixes "AI off hides every row"; desktop greys them out. Keep the phone's way?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
