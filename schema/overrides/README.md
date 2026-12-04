# Control schema overrides

Small hand corrections to `../ui-schema.json` (PLAN.md 3.3), one JSON file per module, named after the
operation (`flip.json`). The app's `schema` module packs every `*.json` here into the app at build time
together with `ui-schema.json` and applies them when it loads the schema
(`app/schema/src/main/kotlin/app/dtandroid/schema/Overrides.kt`). Each file says why it exists in `reason`.

Every operation names the schema node it changes and states what it expects to find there
(`expect_action_paths`, `expect_label`). When a new darktable version changes the panel, loading fails
with a message instead of silently changing the wrong control; the app's unit tests load every file.

## Operations

`replace_with_buttons`: replace a node (usually a row of icon buttons whose desktop callbacks are code)
by a row of icon buttons. Each button sets one enum parameter by a table from the current constant to the
new one. `icon` is a meaning from the icon registry (`app/ui-icons`).

```json
{ "op": "flip", "reason": "...",
  "replace_with_buttons": [ { "node": 0, "expect_action_paths": ["rotate 90 degrees CCW", "..."],
    "label": "transform",
    "buttons": [ { "action_path": "rotate 90 degrees CCW", "icon": "rotateLeft", "label": "...",
                   "param": "orientation", "map": { "ORIENTATION_NONE": "ORIENTATION_ROTATE_CCW_90_DEG", "...": "..." } } ] } ] }
```

`bind_action`: an unbound slider is read through `module_action(get)` and written through
`module_action(set)` with `fields` as arguments (the other fields keep their current value).

```json
{ "op": "temperature", "reason": "...",
  "bind_action": [ { "node": 12, "expect_label": "temperature", "get": "get_wb", "set": "set_wb",
                     "field": "temperature", "fields": ["temperature", "tint"] } ] }
```

## Files

| File | What it does |
|---|---|
| `flip.json` | orientation's four buttons (rotate left, rotate right, flip horizontally, flip vertically), with the tables of `do_rotate`, `_flip_h` and `_flip_v` in `src/iop/flip.c`. `ORIENTATION_NULL` ("auto": the image's own orientation) has a row treated as no rotation, because the schema does not know the image's orientation. Resolved in brief P8c: the app does not use that row any more; on "auto" it looks the buttons up with the image's orientation from the engine (`image_info` "orientation", `dt_image_orientation`), as desktop's `do_rotate`, `_flip_h` and `_flip_v` do (`FlipAuto`, test `P8cFlipAutoTest`). |
| `temperature.json` | white balance temperature and tint through `get_wb` / `set_wb`, so the quick panel's default temperature control works. Not asked for by brief P2a (which expected only the orientation override); see its report. |

## Brief P2j: controls that desktop keeps outside the parameters

Each entry names `node` and `expect_label` (the schema's label, empty for an unlabelled control). The app repeats
desktop's callback on the parameters (`app/schema`: `Computed.kt`, `Formulas.kt`, `SpektrafilmStocks.kt`,
`P2jOverrides.kt`); `tools/schema-unbound-controls.py` lists what is still open.

| Operation | What it does |
|---|---|
| `computed` | a slider shown from parameters and written by a named formula (`formula`, `role`, `params`, `partners`): `illuminant_hue_chroma` (color calibration), `protect_center_width` (saturation curve), `sqrt2_log` (tone equalizer) |
| `value_list` | a fixed list; each entry's `set` is written when chosen; shown is the first entry whose `read` parameters match (`tolerance` for numbers), else `unmatched`; `section` entries are headings; `unwritable` entries are greyed out with the reason |
| `stock_list` | spektrafilm's film, paper and spectral upsampling lists from the data pack (`tools/spektrafilm-stock-table.py` writes and checks the table) |
| `toggle_writes` | a switch that writes `set` when switched on, shown on when `on_when` holds |
| `action` (in a `value_list` entry or a `toggle_writes`) | brief P3b: written through the engine's module action `{"name", "args"}` (engine-api.md 5.4) instead of `set`, for the values desktop's callback writes outside a field's limits; a list entry's `set` still says when it is the one shown |
| `bind_param` | a control the extractor saw without a parameter but whose callback writes one parameter directly |
| `note` | one plain line under a control that waits for something (`class` b, c or d of the P2j report; brief P5c: f = the control is built in a hand-made panel of the app, or left out there on purpose, and the text says which) |
| `hide` | a control that changes nothing on a phone (desktop's configuration only); `reason` says why |
| `visibility` | replaces the schema's visibility rule by desktop's own condition (`when_all` or `table`) |

## Brief P3c: colour pickers

The extractor marks every control that has a colour picker on desktop: a slider or list with the picker as its quad
button (`quad.colorpicker`) or a picker toggle button (kind `colorpicker_button`). The app reads the marks into
`ModuleSchema.pickerMarks` and draws a picker button there; what a picker does comes from these operations
(`app/schema`: `P3cOverrides.kt`, `Pickers.kt`). A marked control without a `picker` entry shows its button greyed
out ("not available yet").

| Operation | What it does |
|---|---|
| `picker` | the picker of a marked node: `kinds` (`point`, `area`: desktop's `DT_COLOR_PICKER_POINT` / `_AREA`), `label` (what a picker button that stands alone says), and either `action` (a module action of engine-api.md 6.3 called with `area` or `point`: `name`, fixed `args`, `settings` argument path to a setting key, `tab_args` argument to a tabs node whose chosen page it takes (0 while the tabs are hidden), `results` result field to the setting it is written back to, `instead` another action used when the listed settings hold, `panel_state` (brief P6g) an argument the app keeps per instance between picks and takes back from the result of the same name: what desktop's panel remembers, color balance's patches) or `set_slider` (deliverable 3: a formula of `PickerFormulas` and the parameters it writes), or neither (the picker shows the picked values only) |
| `picker_setting` | an interface-only slider, list or switch that holds a picker setting (desktop keeps it in its configuration): `key`, `default`, for a list `entries` (label to the value passed to the action) and `unwritable` entries with the reason, `reapply_when` (the armed picker picks again when this setting changes and these settings hold) |

| File | Pickers |
|---|---|
| `temperature.json` | "from image area" (`wb_from_area`) |
| `exposure.json` | the exposure slider's spot mapping (`spot`), area mode and target lightness as settings |
| `channelmixerrgb.json` | the CAT tab's picker (`illuminant_from_area`, or `spot` with the area mapping's target), area mode, "take channel mixing into account" and the target as settings ("measure" greyed out) |
| `rgblevels.json` | black, gray, white (`pick`, channel from the tabs) |
| `rgbcurve.json` | "create curve" (`set_nodes_from_area`, channel from the tabs), "show color" (values only) |
| `tonecurve.json`, `colorzones.json` | "pick color" / "show color" (values only) |
| `filmicrgb.json` | middle gray luminance, white and black relative exposure, auto tune levels (deliverable 3: `set_slider`, formulas `filmic_*`) |
| `colorbalancergb.json` | the hue of offset, lift, power and gain, white fulcrum, contrast gray fulcrum (deliverable 3: `set_slider`, formulas `colorbalance_*`) |

### Brief P3c deliverable 5: values the engine gives per photo

| Operation | What it does |
|---|---|
| `action_list` | a list whose entries and current entry a module action gives for the open photo: `list` (the action), `filter` (entry fields that must match), `label`, `current` (entry fields), and either `params` (parameter to entry field, written with one `params_set`) or `action` with `action_args` (argument to entry field). Read again when the instance's parameters or the photo change. Files: `colorin.json` (input profile), `denoiseprofile.json` (profile) |
| `bind_action` (fields added) | `args_from` (argument of `set` taken from another field of `get`'s answer), `needs` (the control is greyed out while that field is null), `round` (whole numbers). File: `temperature.json` (finetune: `get_wb` tuning, `apply_preset {name, tuning}`) |

## Brief P6a

| Operation | What it does |
|---|---|
| `add_slider` | a slider desktop does not have, for a float parameter it sets only on the photo: inserted `after` a node (checked by `expect_label`), with the next free id, `label`, `tooltip`, `soft_min`/`soft_max`/`hard_min`/`hard_max`, `default`, `digits`, `format`. File: `graduatednd.json` (offset, 0..100 %) |
| `action_list` (fields added) | `enabled` (entry field false = greyed out, `reason` field says why), `section` (entry fields that make a heading), `arm_picker` (`when` entry fields, `node`: the entry arms that picker). File: `temperature.json` (settings: `list_settings`, `apply_preset {name, tuning}`) |
| `bind_action` (fields added) | `hide` (hidden instead of greyed out while `needs` is null), `range_from` (`min`, `max`, `default` from fields of `get`'s answer). File: `temperature.json` (finetune) |
| `action_button` | a desktop button whose callback the engine does as a module action: `node`, `expect_action_path` or `expect_label`, `label`, `action` (`name`, `args`, `tab_args`). Files: see the P6a report |
| `action_button` with `quad: true` | brief P9c: the button is a slider's quad (`node` is the slider), drawn as an icon at its right: the tone equalizer's two "auto-adjust" wands (`auto {which}`). File: `toneequal.json` |
| `raw_pages` | brief P6g: a stack whose page desktop chooses by the image in reload_defaults: `node` (the stack), `raw` (the page for a raw image), `non_raw` (the page otherwise). File: `rawdenoise.json` |
