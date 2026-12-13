# X8b: desktop preferences rechecked with the strict rule (pull request description)

Branch `x8b-preferences-recheck`, rebased on main a053efa (#107). It still contains the unmerged `xmp-write-choice`
commit c58b8e5 underneath. No pull request was opened (brief: the reviewer merges).

**Read first.** These rows still fall short of desktop and are marked **—** in the mapping:
- interface language;
- theme;
- LUT 3D root folder;
- the 6.12 AI tab;
- "activate OpenCL support". It has the same choices, but its default is different on purpose.

Section 5 has the reasons and the questions. The p2a-app run on this branch has 2 failing tests, P8f360/P8f411
`longPressSheet`. They test the one-star rule that came with the base branch `xmp-write-choice`, not this work (section 3).

The rule for this recheck: a phone control matches desktop only if it offers **the same choices with the same default**.
An on/off switch standing in for a list does not count. Neither does a switch merged with another one, or a fixed
behaviour.

## 1. What the brief asked and what was delivered

| item | state |
|---|---|
| Compare each of the 19 **b** rows (and the others) strictly with desktop | **done**: table in section 4. 5 of the 19 really matched; 8 are fixed now (**a**); 5 still fall short (**—**); 1 does not apply (**c**) |
| Check that the 8 setup steps offer the same choices as the matching settings | **done**: they use the settings' own choosers (section 4.3). No setup step has fewer choices than its setting |
| Skim the **c** rows for any that apply on a phone after all; implement the small ones | **done**: 10 **c** rows apply on a phone and were implemented (section 4.2) |
| Implement every row that falls short, with desktop's labels, choices and defaults, wired to real behaviour | **partly**: 18 rows done; the 5 rows above are not (section 5) |
| Engine keys through the X8 `dtb_conf_set` whitelist, with a bridge test under a new id | **done**: `opencl_scheduling_profile` and `opencl_fast` (engine/src/x8_conf.c), bridge test **C86** |
| Update preferences-mapping.md (decisions and counts) | **done**: a 42, b 5, c 75, — 12 (total 134; X8 had a 24, b 19, c 84, — 7). `docs/experiments/X8b-results/gen_mapping.py` rebuilds the file and checks the counts |
| Strings with Italian twins; unit and Robolectric tests, one setContent each; old tests updated, not deleted | **done** (section 3) |

## 2. How to reproduce

```
python3 -I docs/experiments/X8b-results/gen_mapping.py > /tmp/m.md && diff /tmp/m.md docs/inventory/preferences-mapping.md   # no difference
python3 -I tools/l10n/check-strings.py                          # 0 problems
(cd app && python3 -I ../tools/app/check-screen-rules.py)       # 0 violations
bash engine/tests/check_test_ids.sh                             # registry and run_tests.sh agree
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=x8b-preferences-recheck
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x8b-preferences-recheck -f 'inputs[tests]=C86 C82'
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x8b-preferences-recheck
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=x8b-preferences-recheck
```

With a Linux engine build: `engine/tests/run_tests.sh <bridge-build> <dt-linux> <images> <out> C86`. The OpenCL part of
C86 needs an OpenCL driver: `DTB_TEST_OCL_LIB` set to the PoCL library, as on the CI runner.

## 3. Results

All CI numbers come from GitHub's x86_64 runners, not from a phone.

- **engine.yml run 49154103553** (head 4dd1e24): **success**.
  - The first attempt failed in the x86_64 job at "Host tools and NDK": packages.microsoft.com returned 403 for apt.
  - A rerun of the failed job passed.
- **g0-app run 49156750189** (head c27adfb, tests C86 C82), job linux. Log: `docs/experiments/X8b-results/g0-linux-C86-C82.log`.
  - **C86 PASS** (cr2):
    - after the refusals, keys read back 5/5. Refused: "Very fast GPU" (wrong capital), "fast" (not a darktable profile), "1" as a boolean;
    - after OpenCL starts with fast mode on and the profile "very fast GPU": OpenCL running 1, profile "very fast GPU",
      fast mode 1;
    - each profile set while OpenCL runs is applied at once: 4/4.
  - **C82 PASS** on cr2, raf and arw. The X8 keys still work.
  - Jobs apk and linux: success.
- **p2a-app run 49159774841** (head 1b4e948, after the rebase on main): 1155 tests, **2 failed**. The run before the
  rebase (49155821425, head c27adfb) had the same result: 1153 tests, the same 2 failed.
  - Failing: `P8f360ScreenshotTest.longPressSheet` and `P8f411ScreenshotTest.longPressSheet`. Both expect "★3 tapped
    again on a 3-star photo clears it".
  - The base branch `xmp-write-choice` (2c22f7a) changed `RatingTap.next` so that only one star clears, as desktop.
    The P8f test was not updated there. This branch does not touch the rating code or that test. The fix belongs to
    `xmp-write-choice`.
  - All tests of this work pass:
    - X8bPreferencesRecheckTest 10/10;
    - X8bPreferencesRecheckScreenshotTest 7/7;
    - X8PreferencesTest 7/7 and X8PreferencesScreenshotTest 6/6;
    - P9lImportTest 13/13 and P9lScreenshotTest 4/4.
  - Screen rules: 0 violations.
- **Library module tests.** p2a-app does not run `:library:test`; only p2b-real-engine does. So I ran them on the build
  workspace (x86_64) with a Gradle build of just `:library` and `:sidecars`: **102 tests, 0 failures**. This includes
  X8bScannerOptionsTest 2/2, P9lImportParametersTest 14/14 and P8aLibraryIndexTest 6/6.
- **apk-only run 49159777096** (head 1b4e948): **success**.
- The engine sources did not change in the rebase; main #105 to #107 touch only the app.

Tests changed rather than deleted:
- **X8PreferencesTest**: the engine conf list has 10 keys now, not 8. "top left" is a valid position now, so the
  fallback test uses "middle".
- **P9lImportTest, P9lImportParametersTest, P9lScreenshotTest**: "keep original filename" is off by default now. The
  tests that check original names now set it on themselves. The screenshot test turns it on, then off again.
- **P8aSettingsScreenshotTest**: the resources choice "more" is now called "large".

## 4. Verdict per preference

### 4.1 The 19 rows that were **b**

| preference | what desktop offers | what the phone had | verdict |
|---|---|---|---|
| interface language | system + 37 translations | system, English, Italian | **not done** (—): see question 1 |
| theme | 10 GTK themes | skins × dark / mid grey / light / follow system | **not done** (—): see question 2 |
| use system font size | on/off, default on | always on (fixed) | **fixed**: switch in settings › look › text size, default on |
| filmroll name | text pattern, default `$(YEAR)$(MONTH)$(DAY)_$(JOBCODE)` | same | **matched** |
| keep original filename | on/off, default **off** | on/off, default **on** | **fixed**: default off |
| file naming pattern | text pattern, desktop default | same | **matched** |
| enable disk backend for thumbnail cache | on/off, default on | always on | **fixed**: switch; off keeps thumbnails in memory only (128 MB) |
| reset cached thumbnails | one-shot flag | "clear cache" button | **matched** (UX translation: a button for a one-shot flag) |
| expand a single processing module at a time | on/off, default on | always on | **fixed**: switch; off lets several modules stay open |
| darktable resources | small / default / large, default "default" | "processing memory": less / normal / more | **fixed**: desktop's names, order and default. The memory each level gives stays phone-sized (question 6) |
| activate OpenCL support | on/off, default on | on/off, default off until the GPU check passes | **not matched** (—): see question 4 |
| LUT 3D root folder | any folder | fixed app folder | **not done** (—): see question 3 |
| auto-apply pixel workflow defaults | 6 choices, default scene-referred (sigmoid) | same 6, same default | **matched** |
| look for updated XMP files on startup | on/off, default off | merged into "check folders for new photos" | **fixed**: its own switch, default off |
| show welcome screen on next run | on/off | only "run the setup again" | **fixed**: switch in settings › about › tutorial (on = setup at next start) |
| enable touchpad gestures in darkroom | touchpad gestures or scroll wheel | always on | **not possible** (c): a phone has no scroll wheel for "off" to fall back to |
| 6.10 presets tab | every preset in one list, with columns, search, import / export, edit, delete | per-module presets lists only | **fixed**: settings › editing › styles, presets & LUTs › presets… |
| 6.12 AI tab | enable, auto-check / check for updates, import from file, repositories, per-model enabled, execution provider | enable, mobile data, per-model download / delete | **not done** (—): see question 5 |
| import: initial rating | 0–5, default 1 | same | **matched** |

### 4.2 Rows that were **c** or **a** and now match

| preference | what desktop offers | what the phone had | verdict |
|---|---|---|---|
| font size in points | 5–30 in steps of 0.2, default 12, greyed out while the system size is used | none | **fixed**: text entry with the same range, steps and greying |
| enable disk backend for full preview cache | on/off, default off | none | **fixed**: on keeps the lighttable's full previews in cache/library-full |
| expand a single utility module at a time | on/off, default off | several drawer modules open (fixed) | **fixed** |
| scroll utility modules to the top when expanded | on/off, default off | none | **fixed** |
| only collapse modules in current group | on/off, default on | behaved as "off" | **fixed**: greyed out while "expand a single…" is off |
| expand the module when it is activated, and collapse it when disabled | on/off, default off | none | **fixed**: the header's power button opens or closes the module |
| scroll processing modules to the top when expanded | on/off, default on | always on | **fixed** |
| show loading screen between images | on/off, default on | always the thumbnail ("off") | **fixed**: on shows the background with "loading `…' ..." |
| OpenCL scheduling profile | default / multiple GPUs / very fast GPU | none | **fixed**: engine key, applied at once (C86) |
| OpenCL fast mode | on/off, default off | none | **fixed**: engine key, takes effect at the next OpenCL start (C86) |
| position of the image information line | top left / top right / top center / bottom / hidden | bottom / hidden | **fixed**: all five; the top positions draw the line over the photo's area |

### 4.3 The setup (Setup.kt, 8 steps)

Each step calls the same chooser as its setting (`setupActionsOn`). These are:
- language, which has the same shortfall as the setting (question 1);
- theme;
- create XMP files: never / after edit / on import;
- thumbnail cache size;
- the 6 pixel workflows;
- long press and panel close;
- AI on/off;
- export format and size.

GPU is shown read-only. No step offers fewer choices than its setting. Desktop's welcome screen also asks for
"prioritize the hovered image" and "mouse wheel scrolls modules"; both are **c** (no hover, no wheel).

## 5. Open questions for the reviewer

1. **Interface language.** darktable has 37 translations. Shipping their tables would add about 16 MB raw (5 MB
   compressed), and the app's own text exists in English and Italian only. Should the app ship all of darktable's
   tables, with the app's own text falling back to English?
2. **Theme.** Desktop has darker, darkest and high-contrast variants that the phone's skins do not have. Does the owner
   want new skin variants, or should the phone keep its own set?
3. **LUT 3D root folder.** The LightPhotoLibrary LUT sync and the import write into the app's fixed folder. If the user
   can pick the folder, should the sync follow it, or stay with the app folder?
4. **OpenCL default.** Desktop defaults to on. The phone stays off until its GPU check passes, because vendor drivers
   are unreliable (P4e). Is this accepted as a deliberate difference?
5. **AI tab.** Repositories, update checks, import from file and per-model enabled are missing. Desktop's execution
   providers (CUDA, ROCm, …) do not exist on Android. Should this be its own work package?
6. **darktable resources.** The labels, choices and default now match. The memory each level gives is the phone's own
   (ProcessingResources), not desktop's 512/8/128/700 table. Is that acceptable?
7. **Include subfolders.** Desktop's `ui_last/import_recursive` is off by default; the phone's is on. This is not a
   preferences-dialog row, so it was left alone.

## 6. Surprises in upstream

- `common/opencl.c` `dt_opencl_init` resets `opencl_scheduling_profile` to "default" when `opencl_checksum` changes, and
  the bridge's first OpenCL start always changes it. `dtb_opencl_set` (engine/src/speed.c) therefore saves the profile
  before init and puts it back afterwards.
- `opencl_fast` is read only in `dt_opencl_init` (`cl->fastcl`). That is why desktop says "restart required", and why
  the phone says it counts from the next start.
- `use_system_font` defaults to false in darktableconfig.xml.in, but `gui/gtk.c` `dt_gui_load_theme` sets it to TRUE
  when it was never set. Desktop users see "on", so the phone defaults to on.
- `gui/preferences.c` resets a stored font size below 5 or above 20 to 12, although the entry accepts up to 30.
  `FontPoints.read` does the same.

## 7. What changed, by file (short)

- Engine:
  - `engine/src/x8_conf.c`: two whitelisted keys; `dt_opencl_update_settings` runs after a set.
  - `engine/src/speed.c`: the profile is kept across init; `opencl_info` reports `scheduling_profile` and `fast_mode`.
  - `engine/include/dtbridge.h`: documents the new keys and fields.
  - `engine/tests/dtb_test_x8b.c`: test C86.
- App:
  - `DesktopPrefs.kt`: new fields, `FontPoints`, `ModuleExpand`, `OpenclProfile`, five positions.
  - `SettingsDesktop.kt` and `SettingsScreen.kt`: the new rows.
  - `PresetsManager.kt` and `PresetsManagerScreen.kt`: the presets tab.
  - `ModuleList.kt`, `DarkroomController.kt` and `Photo.kt`: module expand rules, scroll, loading screen, top info line.
  - `Lighttable.kt` and `LighttablePage.kt`: utility module rules.
  - `AppLibrary.kt` and `LibraryScanner.kt`: crawler switch and disk backends.
  - `Theme.kt` (`fontScale`) and `MainActivity.kt`: font size.
  - `Screens.kt`: presets page and welcome switch.
  - `ImportParams.kt`: keep-original-filename default.
