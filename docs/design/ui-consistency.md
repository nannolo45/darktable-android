# UI consistency pass (brief P8k, 4 Dec 2026)

The owner, on the phone: "make sure the UI is consistent, right now there's a bunch of differently sized buttons and
text all over the place". LightPhotoLibrary had the same pass the same day (its `docs/phone-ui-consistency.md`). This
pass defines one small scale in `ui-theme` and one pattern per kind of element, and applies them to the darktable
screens in both skins (darktable, modern), light and dark. It changes no behaviour, gesture or action, and keeps the
desktop-like structure (drawers, module headers, darkroom density). LightPhotoLibrary's screens (`LplScreens`, the LPL
module, `:lpl-ui`, `lpl-shell`) are not touched: they only read tokens whose values changed (see "older names").

Reproduce the audit: `python3 -I tools/app/ui-audit.py main` (before) and `python3 -I tools/app/ui-audit.py` (working
tree). Contrast: `python3 -I tools/app/ui-contrast.py --check`. The scale is also checked by
`TokensTest.theScaleIsSmallInEverySkin` (every skin and mode).

## Before

### What the screens used (main at ab012ce)

Screen code had no literal sizes, colours or font sizes: every value came from a token. The inconsistency was in
*which* tokens were used for the same kind of thing, and in tokens whose values did not form a scale.

| Kind | Before |
|---|---|
| Text sizes | body 14, label 13, small 12, tiny 11; module names 14 (darktable) / 15 (modern); `title` = body 14 medium |
| Spacing | nine names with nine values: xxs 2, xs 4, s 6, m 8, l 10, xl 12, panel 14, xxl 16, xxxl 20 |
| Corner radii | darktable control 4, sheet 0; modern control 8, sheet 8; full (CircleShape) for pills, dots and badges |
| Button heights | 44 (`size.touch`) for text, icon, choice buttons, pills and tabs; 48 (`touchLarge`) for power and mask icons; chips 32 (`l1.chip`), pills 32 (`l1.pillHeight`): under 44 |
| Row heights | sheet items 48, module-list menu items 44, history rows 44 (darktable) / 40 (modern, under 44), modern back row 40 (under 44), modern "more" list and bar rows 44, drawer trees 44 |
| Headers | darkroom module headers 44 / 48 at 14 / 15; lighttable drawer module headers and settings group headers 40 (`panelHeader`, under 44) at 13; tablet panel headings 40 at 14 |
| Top bars | six screens each with their own Row: paddings 4 / 8 / 14 start and 6 vertical (≈56 high); layout editor 48 (`sheetHeader`); crash log and the app shell without a back button at 14 inset; lighttable header 48 |
| Sheet headers | `Sheet()` (title 14 medium + "close" 13 in text grey), the styles / presets panel (its own copy, on the header grey), the modern file menu (its own copy, with a caption) |
| Help notes | five private `Note()`s: 12 muted with vertical padding 4, 6 or 8; masks panel 12 with 6; settings subheadings 13 strong, sheet sections 12 muted |
| Text buttons in bars | 13, padding 12 (8 compact); choices padding 6; pills padding 8; tabs padding 6; gaps between buttons 4 (lighttable) or 6 (settings) |
| Drawer content | folder, date, tag, style trees, image information, recent collections, LightPhotoLibrary status at 12; "n selected" at 13 while the normal header is "lighttable · darkroom" at 14 medium |
| Chips (modern) | 32 high, 12 text, 4 apart (tap pitch 36) |
| Contrast under 4.5:1 | darktable dark: muted text on the header grey 4.2, destructive 4.0 on panel and 3.4 on the header grey; darktable light: destructive 4.1 on the header grey; modern light: accent 4.4 on the page and 3.9 on raised |

### Where screen code bypassed the tokens
- literal dp / sp, literal colours, `fontSize` / `fontWeight`: none (CLAUDE.md rule 5 held).
- the touch-target token `size.touch` used directly as the height of buttons and rows in 21 files (it now is
  `size.button` or `size.row` where the thing is a button or a row; inside darkroom modules the dense 44 rows stay
  `size.touch`).

### Audit output (before)

Revision: main

#### text style
| token | uses | files |
|---|---|---|
| label | 146 | BandEditor.kt, BatteryHint.kt, CheckerPanel.kt, ColorDialog.kt, Common.kt, Controls.kt, CopyPasteSheets.kt, CrashLogScreen.kt …+28 |
| small | 137 | BatchProgress.kt, CheckerPanel.kt, ColorDialog.kt, Controls.kt, CrashLogScreen.kt, CurveEditor.kt, DarkroomScreen.kt, ExportScreen.kt …+25 |
| body | 45 | BatchProgress.kt, ColorDialog.kt, Common.kt, FramingWatermarkPanel.kt, History.kt, L1FileMenu.kt, L1Modules.kt, L1Pages.kt …+9 |
| tiny | 30 | BandEditor.kt, Controls.kt, CurveEditor.kt, L1Modules.kt, L1Pages.kt, L1Rows.kt, L1Styles.kt, LayoutEditorScreen.kt …+4 |
| title | 15 | CrashLogScreen.kt, DarkroomScreen.kt, ExportScreen.kt, FirstRun.kt, L1FileMenu.kt, LayoutEditorScreen.kt, LensPanel.kt, Lighttable.kt …+4 |
| value | 6 | ColorDialog.kt, Controls.kt, FramingWatermarkPanel.kt, L1Rows.kt |
| moduleName | 3 | ModuleList.kt |
| number | 2 | History.kt, L1Pages.kt |

#### height / size
| token | uses | files |
|---|---|---|
| touch | 52 | BandEditor.kt, ColorDialog.kt, Common.kt, Controls.kt, DarkroomScreen.kt, ExportScreen.kt, FramingWatermarkPanel.kt, History.kt …+17 |
| sliderRow | 19 | ColorDialog.kt, Controls.kt, FramingWatermarkPanel.kt, LensPanel.kt, RetouchPanel.kt, Sheets.kt, StylesSheets.kt |
| border | 8 | Common.kt, Controls.kt, LayoutEditorScreen.kt, Lighttable.kt, Sheets.kt, StylesSheets.kt |
| progressLine | 6 | BatchProgress.kt, ExportScreen.kt, Photo.kt |
| sheetItem | 6 | L1FileMenu.kt, LayoutEditorScreen.kt, Sheets.kt, StylesSheets.kt |
| touchLarge | 5 | L1Modules.kt, MasksPanel.kt, ModuleList.kt |
| sheetHeader | 4 | L1FileMenu.kt, LayoutEditorScreen.kt, Sheets.kt, StylesSheets.kt |
| icon | 4 | Lighttable.kt |
| shapeButton | 4 | LiquifyPanel.kt, MasksPanel.kt, PerspectivePanel.kt, RetouchPanel.kt |
| fillSwatch | 3 | ColorDialog.kt, LutPanel.kt, RetouchPanel.kt |
| panelHeader | 3 | Common.kt, Lighttable.kt |
| bottomTabs | 3 | DarkroomScreen.kt, Lighttable.kt |
| historyRow | 3 | History.kt, L1Pages.kt |
| versionDot | 3 | Lighttable.kt, VersionsSheet.kt |
| moduleHeader | 3 | ModuleList.kt |
| toolsRow | 3 | L1Pages.kt, L1Rows.kt |
| sliderTrack | 2 | Screens.kt |
| colorHue | 2 | ColorDialog.kt |
| checkbox | 2 | Controls.kt, RetouchPanel.kt |
| versionThumbWidth | 2 | Lighttable.kt, VersionsSheet.kt |
| cellOverlay | 2 | Lighttable.kt |
| labelDot | 2 | Lighttable.kt |
| infoLine | 2 | Photo.kt |
| moduleTile | 2 | L1Modules.kt |
| scrubTrack | 2 | L1Pages.kt |
| pillHeight | 2 | L1Rows.kt |
| colorField | 1 | ColorDialog.kt |
| photoPhoneHeight | 1 | DarkroomScreen.kt |
| tabletTopBar | 1 | DarkroomScreen.kt |
| lighttableHeader | 1 | Lighttable.kt |
| listRow | 1 | Lighttable.kt |
| listThumb | 1 | Lighttable.kt |
| ratingCell | 1 | Lighttable.kt |
| moduleSeparator | 1 | ModuleList.kt |
| menuItem | 1 | ModuleList.kt |
| chip | 1 | L1Modules.kt |
| scrubThumb | 1 | L1Pages.kt |
| moreTile | 1 | L1Pages.kt |
| backRow | 1 | L1Panel.kt |
| sectionsRow | 1 | L1Rows.kt |
| sectionMarkWidth | 1 | L1Rows.kt |

#### spacing
| token | uses | files |
|---|---|---|
| xs | 195 | BandEditor.kt, BatchProgress.kt, BatteryHint.kt, CheckerPanel.kt, ColorDialog.kt, Common.kt, Controls.kt, CopyPasteSheets.kt …+26 |
| panel | 130 | BatchProgress.kt, BatteryHint.kt, Common.kt, Controls.kt, CrashLogScreen.kt, DarkroomScreen.kt, ExportScreen.kt, FirstRun.kt …+19 |
| s | 116 | BandEditor.kt, BatchProgress.kt, BatteryHint.kt, ColorDialog.kt, Common.kt, Controls.kt, CopyPasteSheets.kt, CrashLogScreen.kt …+27 |
| xxs | 78 | Controls.kt, CrashLogScreen.kt, DarkroomScreen.kt, ExportScreen.kt, History.kt, L1Modules.kt, L1Pages.kt, L1Rows.kt …+17 |
| m | 70 | ColorDialog.kt, Common.kt, Controls.kt, DarkroomScreen.kt, ExportScreen.kt, FirstRun.kt, FramingWatermarkPanel.kt, History.kt …+16 |
| l | 32 | ColorDialog.kt, CurveEditor.kt, DarkroomScreen.kt, FirstRun.kt, FramingWatermarkPanel.kt, History.kt, L1FileMenu.kt, L1Modules.kt …+10 |
| note | 11 | StylesSheets.kt |
| prefs | 10 | L1Styles.kt, LighttablePage.kt, StylesSheets.kt |
| xxl | 10 | DarkroomScreen.kt, LayoutEditorScreen.kt, MasksPanel.kt, ModuleList.kt, StylesSheets.kt |
| xl | 9 | Common.kt, DarkroomScreen.kt, L1Rows.kt, LayoutEditorScreen.kt, Lighttable.kt, ModuleList.kt, Sheets.kt, StylesSheets.kt …+1 |
| search | 6 | L1Styles.kt, StylesSheets.kt |
| none | 5 | Controls.kt, L1Darkroom.kt, MaskTree.kt, ModuleList.kt |
| styles | 4 | L1Styles.kt, LighttablePage.kt, StylesSheets.kt |
| xxxl | 4 | LayoutEditorScreen.kt, ModuleList.kt, Sheets.kt |
| page | 4 | StylesSheets.kt |
| start | 2 | Retouch.kt |
| rotation | 2 | Retouch.kt |
| presetsFor | 2 | StylesSheets.kt |
| loading | 2 | L1Styles.kt, StylesSheets.kt |
| open | 2 | StylesSheets.kt |
| copy | 1 | Retouch.kt |
| toPx | 1 | Lighttable.kt |
| moduleIndent | 1 | Lighttable.kt |
| moduleGap | 1 | Lighttable.kt |
| menuIndent | 1 | ModuleList.kt |
| bitmap | 1 | Photo.kt |
| screen | 1 | RetouchPanel.kt |
| x | 1 | RetouchPanel.kt |
| y | 1 | RetouchPanel.kt |
| presets | 1 | StylesSheets.kt |
| presetsOpen | 1 | StylesSheets.kt |
| lastPreset | 1 | StylesSheets.kt |

#### corner radius
| token | uses | files |
|---|---|---|
| CircleShape | 27 | Controls.kt, L1Handle.kt, L1Pages.kt, L1Rows.kt, Lighttable.kt, Photo.kt, VersionsSheet.kt |
| radiusControl | 25 | Common.kt, L1Modules.kt, L1Pages.kt, L1Rows.kt, L1Styles.kt, Lighttable.kt, MasksPanel.kt, ParametricMask.kt …+3 |
| radiusSheet | 2 | L1FileMenu.kt, Sheets.kt |

#### bypasses of the tokens
- literal dp/sp: none
- literal colour: none
- fontSize/fontWeight in screen code: none
- sizes.touch used as a button or row height: Common.kt (4), Controls.kt (1), DarkroomScreen.kt (2), ExportScreen.kt (1), History.kt (1), LayoutEditorScreen.kt (3), Lighttable.kt (3), MaskTree.kt (1), MasksPanel.kt (6), ModuleList.kt (1), ParametricMask.kt (1), PerspectivePanel.kt (1), RetouchPanel.kt (1), Sheets.kt (1), StylesSheets.kt (2), VersionsSheet.kt (2), BandEditor.kt (3), L1Modules.kt (1), L1Pages.kt (3), L1Rows.kt (1), L1Styles.kt (1)

(The spacing table counts every `sp.` too; in the styles files `sp` is the styles state, not spacing: `note`, `prefs`,
`search`, … are its fields.)

## After: the scale (`app/ui-theme/tokens.json`)

| Token | Value | Used for |
|---|---|---|
| `type.title` (`DtTheme.type.title`, medium) | 17 | every top bar title (lighttable · darkroom, photo name, settings, export, …) and every sheet title |
| `type.body` | 15 | sheet, menu and list rows; history rows; module names (`type.moduleName` = body in both skins) |
| `type.label` | 13 | every button (text, choice, pill, tab, chip), slider labels and values, drawer content rows, help notes, subheadings (`type.subheading` = 13 medium) |
| `type.small` | 12 | captions: counts, badges, tab bar labels, second lines; `type.tiny` folds into it |
| `size.button` | 44 | every text, icon and choice button, pill and tab |
| `size.buttonCompact` | 36 | chips only (modern module groups, snapshots, the series pill, the drag pill), 8 apart: tap pitch 44 |
| `size.row` | 48 | sheet items, menu items, history rows (both skins), the modern "more" list and bar rows, back row, drawer trees, filter rule rows |
| `size.topBar` | 56 | the minimum height of every top bar (also `size.lighttableHeader`) |
| `size.moduleHeader` | 44 / 48 | darkroom module headers, lighttable drawer module headers, settings group headers, panel headings |
| `radius.mark` / `radius.control` / `radius.sheet` / full | darktable 2 / 4 / 0; modern 6 / 10 / 16 | marks (instance chip, badges); buttons, pills, chips, cards; sheets; dots and round pills |
| `space.s1` … `space.s5` | 4 / 8 / 12 / 16 / 24 | gaps and paddings; `space.page` 16 is the side inset of every page, sheet and drawer; `space.hair` 2 only for lines and badge offsets |
| touch targets | ≥ 44 | checked in `TokensTest` for buttons, rows, headers, the modern back and history rows |

**Older names.** The darktable screens now use the scale's names. The older spacing names stay as aliases of the scale
(`xs` = s1, `s` = `m` = s2, `l` = `xl` = s3, `panel` = `xxl` = s4 / page, `xxxl` = s5, `xxs` = hair) so the
LightPhotoLibrary screens, which this package must not edit, still build; they get the scale's values (6 → 8, 10 → 12,
14 → 16, 20 → 24).

**Contrast.** Every text colour (text, strong, bright, muted, dim, accent, accent tab, destructive) on every surface
(page, panel, header, raised) is ≥ 4.5:1 in all four skin × mode sets (`tools/app/ui-contrast.py`). Changed:
darktable dark muted `#9e9e9e` → `#a8a8a8`, destructive `#e0685f` → `#f2938a`; darktable light destructive `#b3261e`
→ `#9c1f18`; modern light accent `#a85f12` → `#8f500f`.

## The patterns (one composable each)

| Pattern | Composable | Where |
|---|---|---|
| Top bar | `DtTopBar` + `DtTopBarTitle` (Common.kt) | darkroom (phone), settings, export, lens lists, manage module layouts, crash log, the app shell's `TopBar` (start screen, LightPhotoLibrary screens through it). The lighttable header keeps its own row (view tabs in the middle) at `size.topBar` with the title style; "n selected" now uses the title style too, so the header does not change size or type when selecting starts. The modern darkroom's top bar is drawn over the photo and keeps its height. |
| Sheet header | `SheetHeader` (Sheets.kt) | every `Sheet` (darkroom and lighttable sheets, menus, dialogs), the styles / presets panel (with its back button), the modern file menu (with its caption). Title 17 medium; "close" 13 in the accent, 44 high. |
| Section header | `DtSectionHeader`, lighttable `ModuleHeader`, `PanelHeading` | same height and text as a darkroom module header (`size.moduleHeader`, `type.moduleName`) |
| Help note | `DtNote` | all help notes (lighttable, settings, processing, styles, module layouts, masks): 13 muted, 4 above and below |
| Subheading | `DtSubHeading` | settings subheadings and sheet sections (`SheetSection`): 13 medium muted, 12 above, 4 below; module section labels use the same style |
| Text button | `DtTextButton` | 44 high, 13, padding 12 (8 compact); rows of buttons 8 apart |
| Chip | modern group chips, snapshot chips | 36 high, 13, 8 apart |

## Screens changed
Lighttable (header, drawers' module headers, folder / date / tag / style trees, image information, LightPhotoLibrary
status, recent collections, filter rules, notes, button rows), darkroom phone top bar, module list and quick-access
headers (text size), history (rows 48), masks panel notes, styles and presets panel header, the modern skin's chips,
snapshot chips, series and drag pills, "more" list, bar rows, back row, file menu; settings (top bar, group headers,
subheadings, notes); export; lens lists; manage module layouts; crash log; the app shell's top bar; every sheet header.

## Screenshots
`P8kScreenshotTest.kt` captures the same key screens before and after (phone, 390 × 844 dp, dark), both skins:

| # | Screen | File (`…-darktable.png` and `…-modern.png`) |
|---|---|---|
| 01 | lighttable grid | `phone-p8k-01-grid-*` |
| 02 | selection with the action bar | `phone-p8k-02-selection-*` |
| 03 | left drawer | `phone-p8k-03-left-drawer-*` |
| 04 | right drawer | `phone-p8k-04-right-drawer-*` |
| 05 | a sheet (selection "more") | `phone-p8k-05-sheet-*` |
| 06 | settings | `phone-p8k-06-settings-*` |
| 07 | darkroom with a module open | `phone-p8k-07-darkroom-module-*` |
| 08 | darkroom "more" menu | `phone-p8k-08-darkroom-more-*` |

Before: release `app-preview-214a9c0133e2` (main's UI with this test added, branch `p8k-ui-before`).
After: release `app-preview-<first 12 characters of the pull request's head commit>` (the pull request names it). Files are at `https://github.com/nannolo45/darktable-android/releases/download/<tag>/<file>`.
