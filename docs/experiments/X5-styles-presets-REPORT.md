# X5: styles and presets (pull request description)

Branch `x5-styles-presets`. The build workspace cannot open pull requests, so this file is the description. CI run ids are at the end.

## 1. Asked and delivered

| # | Brief item | State |
|---|---|---|
| 1 | Export styles to .dtstyle (one or several, file picker or folder, desktop's file) + bridge call + test | **done** |
| 2 | Style edit as desktop's dialog (rename, description, tick items, "duplicate" = save as new, module order) + duplicate | **done** |
| 3 | "create duplicate" when applying a style in the lighttable | **done** |
| 4 | Rendered style preview in the style page, optional and lazy | **done** |
| 5 | Edit preset sheet (name, description, auto apply, only show for matching images, model/maker/lens with %, ISO, exposure, aperture, focal length, format), stored and honoured; .dtpreset export per preset | **done**; one caveat below |

Details:

1. **Export.** New bridge call `dtb_styles_export(names_json, dir, overwrite)` writes one file per style with upstream's `dt_styles_save_to_file`. It answers `{written:[{name,path}], refused:[{name,reason}]}` with the reasons `not_found`, `exists` and `io`. The app writes into its cache folder and then hands the bytes to Android: one file goes through "save as" (`ACTION_CREATE_DOCUMENT`); several go through a folder picker (`ACTION_OPEN_DOCUMENT_TREE`, one document per file). Where:
   - darkroom: "export…" in the styles list and in a style's page;
   - lighttable: "export…" in the styles module and in a style's page.
   The export sheet has a name filter, select all / none, and "export N".
2. **Edit.** New bridge call `dtb_style_update(name, changes_json)` takes `{name, description, items, module_order, duplicate}`.
   - With `duplicate`, it calls upstream's `dt_styles_create_from_style`, so the original is unchanged.
   - Otherwise it runs the same SQL as `dt_styles_update` and writes the same backup .dtstyle into the config `styles/` folder.
   - The sheet has name, description, select all / none, one tick per item (off items are marked), "module order" and "create duplicate (save as a new style)". "duplicate…" opens the same sheet with the box ticked and the name ending in " (copy)".
   - Favourites and recently used follow a rename.
3. **Create duplicate.** A toggle in the lighttable styles module, stored in the style settings as `create_duplicate`, off by default as in desktop. When it is on, applying a style first makes a new version of each photo (the existing duplicate code, now `AppLibrary.duplicateVersions`) and applies the style to the new versions only.
4. **Preview.** Shown in the darkroom style page and in the new lighttable style page, which opens with a long press on a style row (desktop shows it on hover).
   - How it renders: inside a history group, apply the style, render a 256 px preview, cancel the group. Nothing changes on the photo.
   - In the lighttable it uses the first photo acted on, through `withPhotoSession`. While another photo is open in the darkroom it shows a note instead.
   - A "preview" switch (setting `show_preview`, on by default) turns it off. It renders only when a page opens, never in lists.
5. **Presets.** New bridge call `dtb_preset_update(op, name, changes_json)` updates every version row of a user preset (built-in presets: ARG). Behaviour:
   - An empty model, maker or lens becomes `%`. A missing upper bound is stored as darktable's "no limit". FOR_MATRIX is kept.
   - The sheet shows the conditions only while "auto apply" or "only show" is ticked, as desktop does.
   - Exposure and aperture are picked from desktop's value lists (gui/presets.c). Formats are five toggles: non-raw, raw, HDR, monochrome, colour. Desktop's rule "one of raw/non-raw and one of HDR/mono/colour" is checked before saving.
   - **Honoured**: auto-apply runs in upstream's own `_dev_auto_apply_presets` when a photo without history opens (C75 shows the user preset winning). The presets list hides presets that do not fit and offers "presets for other images (N)" to reach and edit them.
   - **Export**: "export…" in the edit sheet writes the .dtpreset with the existing `dtb_preset_export` and hands it to the same saver.
   - **Caveat**: the fake engine's matching uses its own example EXIF. Phone behaviour depends on the real EXIF of the photo.

## 2. How to reproduce

```
# bridge (Linux, an upstream build at the pinned commit)
cmake -G Ninja -S engine -B /tmp/x5-bridge -DDT_SOURCE_DIR=... -DDT_BUILD_DIR=... -DDT_INSTALL_PREFIX=...
ninja -C /tmp/x5-bridge
engine/tests/run_tests.sh /tmp/x5-bridge <dt prefix> <darktable-tests> /tmp/out C74 C75
# app logic on the fake engine
cd app && gradle :engine-api:test --tests '*FakeX5Test*' :darkroom:testDebugUnitTest --tests '*X5*'
python3 -I tools/l10n/check-strings.py; python3 tools/app/check-screen-rules.py
```
CI: `engine.yml`, then `g0-app.yml` with `tests=C74 C75`, then `p2a-app.yml` and `apk-only.yml`.

## 3. Results

- **C74** (styles) and **C75** (presets): PASS on cr2, raf and arw in g0-app's linux job (run 49082030123), and locally (`docs/experiments/x5-results/*.log`, x86_64, 2 cores).
  - export: 11 plugins, 6301 bytes; the import round trip gives the same items.
  - rename keeps the module order (1163 chars).
  - duplicate: 1 item, the original keeps 11.
  - filter: 4 of 4 checks.
  - auto-apply: exposure 1.2340 with the preset on, 0.7000 off, 0.7000 for another camera.
- engine-api `FakeX5Test`: 3 tests pass.
- darkroom `X5StylesPresetsTest`: 7 tests pass.
- Screenshot tests: `X5LighttableStylesScreenshotTest` (2 tests), and `PhoneX5Screenshots` / `TabletX5Screenshots` (2 each), one setContent per test: all pass (p2a-app run 49088595120: 1109 JVM tests, 0 failed).
- check-strings: 0 problems. check-screen-rules: 0 violations. check_test_ids: 83 ids agree.

### CI runs (branch head 0a4cbc1 unless noted)

- engine.yml 49078966702: success. The x86_64 job got HTTP 429 the first time and was rerun once.
- g0-app 49082030123 (tests C74 C75, at 9346c32): linux C74/C75 PASS on cr2, raf and arw; apk success; emulator success.
- p2a-app 49088595120: success, 1109 tests, 0 failed.
- apk-only 49088596779: success.
- Earlier failed runs were HTTP 429 or apt 403 on the runners, or my own test and compile mistakes. All of those are fixed in later commits.
- Main had not moved at the last fetch (e177ddd), so no rebase was needed.

## 4. Upstream surprises

- `src/common/styles.c`, `dt_styles_update`: the style is renamed **before** `_dt_style_update_iop_order(name, …)` looks up its id by the old name. A rename with module order on therefore stores the image's order, or nothing, instead of the style's own. The bridge reads the order first and does the steps in its own SQL. Upstream is not edited.
- `dt_styles_create_from_style` takes the module order from the image id it is given, not from the source style. For a duplicate of a style that has no order of its own, the bridge first writes the open image's history, so the order passed is the current one (`engine/src/x5_styles.c`, `dtb_style_update`).
- Presets store "not monochrome" and "not colour" as inverted bits (FOR_NOT_MONO, FOR_NOT_COLOR). The bridge converts them to plain words in JSON.

## 5. Open questions

- In the lighttable style page, module names come from `Dt10n.tr(op)`. Shortcut actions are not renamed when a style is renamed (desktop re-registers them; this app has no style shortcuts).
- The lighttable opens a style's page with a long press, because there is no hover. Is that the gesture you want?
- The preview renders at 256 px on the first acted photo. Should it use the photo under the finger instead?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
