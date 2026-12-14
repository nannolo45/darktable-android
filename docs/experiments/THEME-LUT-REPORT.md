# THEME-LUT: "original darktable" theme and a choosable LUT 3D root folder

Branch `theme-original-lut-folder`. The owner approved both changes (X8b report, questions 2 and 3).

**Read this first.** Every test of this work passes. The final p2a-app run **49174875621** (head 9eca880, after the last
rebase on main) ran **1386 tests with 0 failures**. Only its Publish step failed. The run before it (49172325245, same
code) had 1 failure: `P3aCropToolTest.theToolOpensOnTheUncroppedPictureWithoutChangingTheEdit` (expected 1, was 2).
That test passed in the final run; it is timing-dependent and unrelated (this work does not touch the crop tool).

The LightPhotoLibrary (LPL) sync tests (`:lpl:test`, `:sidecars:test`) are not part of p2a-app. They were run on the
build workspace instead (section 2).

## 1. What was asked and what was delivered

| item | state |
|---|---|
| One skin "original darktable" (Italian "darktable originale") whose variants are desktop's themes, with desktop's names | **done**: settings › look and setup step 2. Variants: `darktable`, `darktable-elegant-dark`, `darktable-elegant-darker`, `darktable-elegant-grey`, `darktable-elegant-highcontrast` |
| Colours taken from desktop's CSS files as tokens | **done**: `tools/theme/desktop-themes.py` reads `data/themes/*.css` at the pinned commit and writes `app/ui-theme/original-*-tokens.json` (47 colour tokens each) |
| Default variant: darktable-elegant-grey | **done** (`DesktopTheme.DEFAULT`) |
| Existing skins and their variants unchanged; the variant row switches to the skin's own list | **done**: with "original darktable" the row lists desktop's themes. With the other skins it still shows dark / mid grey / light / follow system |
| Persist and migrate | **done**: new `desktop_theme` key in settings/app.json, kept separate from `theme`, so each skin keeps its own variant. A file without the key gets desktop's default. A stored `darktable-icons*` name opens its colour twin |
| Screenshot tests: lighttable, darkroom and settings in each new variant, one setContent per test | **done**: `TlThemeOriginalScreenshotTest.kt`, 5 + 5 + 6 tests |
| Choosable LUT 3D root folder (desktop's `plugins/darkroom/lut3d/def_path`) | **done**: settings › LUT files › "LUT 3D root folder" offers "choose folder…" (the library's folder picker) and "back to the default" |
| Folder needs a real path; shared storage needs "all files access"; otherwise explain and offer the app folder plus "copy LUT files in" | **done** (`LutRoot.resolve`). There are three refusals: no path (cloud or network folder), no all files access, not readable. Each shows its reason and the buttons |
| Default = the current app folder | **done**: `files/lpl/luts`, as before |
| LPL LUT sync and LUT import write into the chosen folder | **done**: one `LutFolder` instance (engine, lut 3D's chooser, import, sync) is moved with `LutFolder.moveTo` |
| Unit tests for path resolution and the sync target | **done**: `TlThemeLutFolderTest` (5 tests) and `TlLutFolderSyncTest` (4 tests) |
| Strings in values plus Italian twins; check-strings | **done**: `theme_lut_strings.xml`; 1758 strings, 0 problems |

Desktop's theme list (docs/inventory/desktop-ui-inventory.md, preferences › general › theme) has 10 entries. The 5
`darktable-icons*` themes are not offered:

- each one imports `darktable-icons.css` (module group tabs drawn as icons) and then `darktable.css` or the matching
  `darktable-elegant-*.css`;
- so they add no colours of their own.

Two of the five variants look the same on a phone:

- `darktable` and `darktable-elegant-darker` differ only in fonts. Elegant uses Roboto through `chunk-fonts.css`.
- Android's system font is already Roboto.

Both are kept because desktop lists both.

## 2. How to reproduce

```
python3 -I tools/theme/desktop-themes.py <darktable>/data/themes --check   # the committed token files match the CSS
python3 -I tools/l10n/check-strings.py                                     # 0 problems
(cd app && python3 -I ../tools/app/check-screen-rules.py)                  # 0 violations
python3 -I tools/app/check-lpl-boundary.py                                 # passed
python3 -I docs/experiments/X8b-results/gen_mapping.py > /tmp/m.md && diff /tmp/m.md docs/inventory/preferences-mapping.md
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=theme-original-lut-folder
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=theme-original-lut-folder
```

`<darktable>` is `upstream/darktable` once the submodule is fetched. The run below used the same five CSS files plus
`darktable.css`, downloaded from raw.githubusercontent.com at commit 04477d3.

There is no Android SDK on the build workspace. The JVM-only LPL and sidecars tests ran from a temporary two-module
Gradle settings file, placed in a new folder beside `app/` and deleted afterwards:

```
settings.gradle.kts: include(":lpl", ":sidecars"); project(":lpl").projectDir = file("../app/lpl"); project(":sidecars").projectDir = file("../app/sidecars")
build.gradle.kts:    plugins { id("org.jetbrains.kotlin.jvm") version "2.2.21" apply false }
gradle --no-daemon --continue :sidecars:test :lpl:test
```

## 3. Results

These are CI numbers from GitHub's x86_64 runners, not from a phone.

- **apk-only run 49172327106** (head 6c2f06d): success. The APK builds.
- **p2a-app run 49172325245** (head 6c2f06d): 1215 tests, 1 failed (the unrelated `P3aCropToolTest`, see the top).
  - Log extract: `docs/experiments/THEME-LUT-results/p2a-49172325245-summary.txt`.
  - All tests of this work pass:
    - TokensTest 16/16, including the new `originalDarktableSkin`;
    - TlThemeLutFolderTest 5/5;
    - TlThemeOriginalLighttableTest 5/5, TlThemeOriginalDarkroomTest 5/5, TlThemeOriginalSettingsTest 6/6;
    - TlLutFolderScreenshotTest 3/3.
  - The updated older tests pass: P8dLighttable 6/6, SkinChooser 1/1, P12aSettingsThemes 1/1 and P6cLutFiles 3/3.
- An earlier pair of runs (49171218048 and 49171221235) failed to compile. The cause was a `/*` inside a KDoc in
  Tokens.kt: Kotlin nests comments, so the rest of the file was commented out. Fixed in 6c2f06d.
- **Build workspace** (x86_64, 2 cores): `:lpl:test` and `:sidecars:test` ran 238 tests, 0 failed. This includes
  TlLutFolderSyncTest 4/4 and P6bLutsTest 21/21 (`docs/experiments/THEME-LUT-results/jvm-lpl-sidecars-tests.txt`).
- **p2a-app run 49174875621** (head 9eca880, final, rebased on main e68a6e6): the unit and screenshot tests report
  "BUILD SUCCESSFUL". The per-class lines add up to 1386 tests, 0 failed or errors. Only "Publish the APK and the
  screenshots as release files" failed. The p2a screenshots (`phone-original-<theme>-theme-{lighttable,darkroom,settings}.png`
  and `phone-darktable-tl-lut-folder-0[1-3]-*.png`) are in that run's output.

### Where the phone differs from desktop's colours

The app's rule is that text must reach 4.5:1 contrast on its surface (TokensTest.checkContrast). Where desktop's own
pair is lower, the generator first lifts the text towards white. If that is not enough, it darkens the surface. The
smallest step that reaches 4.5:1 is used. Each change is listed in its JSON file's `comment` and in
`THEME-LUT-results/desktop-themes-check.txt`.

| variant | changed from desktop |
|---|---|
| darktable, elegant-darker, elegant-highcontrast | labels (`plugin_label_color`) #919191 → #a6a6a6 |
| elegant-dark | text #c6c6c6 → #d9d9d9; labels #ababab → #d9d9d9; bright text #f1f1f1 → #fff; selected #777 → #757575 |
| elegant-grey | text #f1f1f1 → #fff; labels #c6c6c6 → #fff; section headers and selected #848484 / #919191 → #757575 |

Desktop's darktable-elegant-grey is far below 4.5:1 almost everywhere: white text on a mid-grey ground. Its labels
therefore end up as white as its text, and it loses the dim-label step.

## 4. Upstream surprises

- `data/themes/darktable-elegant-darker.css` defines no colours. It is `darktable.css` with Roboto, the same colours as
  the plain `darktable` theme.
- `darktable.css` says `darkroom_bg_color` "need to be middle grey to correctly work on images. And for all themes"
  (grey_50, #777777). No elegant theme overrides it, so every variant keeps the photo surround at #777777. This is
  checked in TokensTest.
- GTK resolves `@define-color` references when the colour is used, not when it is defined. For example,
  `bauhaus_bg = shade(@plugin_bg_color, 0.75)` in darktable.css follows elegant-grey's own `plugin_bg_color`. The
  generator resolves them the same way.

## 5. How the LUT folder behaves

- **Stored value:** settings/app.json `lut_folder`, an absolute path. When the key is missing, the app folder is used.
  "Back to the default" removes the key.
- **Picking a folder:**
  - the picked folder's path comes from `PickFolder.treePath`, as for the library's folders;
  - inside the app's own storage it is used as it is;
  - in shared storage or on a memory card it needs "all files access";
  - a folder with no path (a cloud or network folder) is refused.
- **When the chosen folder cannot be used:** the access was taken back, or the card was removed. The app folder is used,
  the reason is shown, and the setting is kept. The chosen folder comes back once it can be read again; this is
  checked on every resume.
- **Sync:**
  - LPL's book of the LUT exchange now records which folder it describes;
  - in another folder it starts over: the new folder's files are compared with LPL's, and those not in LPL are sent as
    new files; files the new folder lacks are offered or downloaded under the existing download option;
  - files of the folder left behind are **not** marked as removed;
  - each folder has its own removal marks;
  - downloads use a temporary file inside the LUT folder, because a chosen folder's parent may not be writable.
- **Changing the folder copies or moves no files.**

## 6. Open questions for the reviewer

1. If the owner picks a large existing LUT folder while automatic sync is on, the next sync sends every file to LPL as
   new. That is how the exchange works today (PLAN.md 4.6), but should picking a folder ask first?
2. darktable-elegant-grey cannot keep its dim labels and still meet the 4.5:1 rule. Accept white labels, or let this
   skin follow desktop exactly and exempt it from the rule (this needs a rule change)?
3. Offer the 5 `darktable-icons*` names as aliases, even though they look the same as their twins?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
