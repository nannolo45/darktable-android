# P8k · UI consistency pass (4 Dec 2026)

Branch `p8k-ui-consistency` from `main`. One pull request. Read `CLAUDE.md` and PLAN.md 3.6 (tokens and icons).

The owner, on the phone: "make sure the UI is consistent, right now there's a bunch of differently sized buttons and text
all over the place". LightPhotoLibrary just had the same pass (its `docs/phone-ui-consistency.md`: type 24 / 17 / 15 /
13 / 12, buttons 44, chips 36, rows 52, radii 6 / 10 / 16 / full, spacing 4 / 8 / 12 / 16 / 24, one header and one sheet
header pattern). Apply the same discipline here, within darktable's look: both skins ("darktable", "modern"), light
and dark.

## 1. Audit ("before")
Every distinct button height, padding and text size, text style, corner radius and spacing used in: lighttable (header,
drawers, drawer module headers, collections / filters, bottom icon bar, selection header and action bar, sheets,
banners and strip), darkroom (module headers, sliders, tabs, more / ⋮ menus, sheets), settings, dialogs. Write it to
`docs/design/ui-consistency.md`, including where screen code bypasses the tokens.

## 2. One small scale
Consolidate the `ui-theme` tokens into a small scale (type, button sizes including compact, icon button, list row,
radius, spacing) and make every screen use it. Equal things look equal: all sheet action rows, all text buttons in
bars, all module headers, all section headers, all help notes. Touch targets ≥ 44 dp (48 preferred); text contrast ≥
4.5:1. No change of behaviour, gestures or which actions exist; darktable's desktop-like structure stays. Darkroom
sliders keep their density but use the same label sizes.

## 3. Out of scope
LightPhotoLibrary screens and files (`LplScreens`, the LPL module, `:lpl-ui`, `lpl-shell`): another package is moving
them. Only the tokens they read may change.

## 4. Screenshots
Update the existing screenshot tests; add before / after captures of about ten key screens (lighttable grid, selection
with the action bar, left drawer, right drawer, a sheet, darkroom with a module open, the darkroom's more menu,
settings, both skins in dark) and publish them as earlier packages did (the `app-preview` release of the CI run). List
them in the design document.

## Checks
Unit, screenshot and compile checks only (no long emulator runs). Merge rule as P8d: p2a, p2c and apk-only green.
