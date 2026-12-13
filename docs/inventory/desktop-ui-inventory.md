# Desktop darktable: user-interface inventory

Reference list of every user-facing option of **desktop darktable**, for comparison with the Android port. Each table has an empty **Phone app** column to be filled in.

**Version used:** darktable `5.7.0+2306~g04477d32a`, upstream commit `04477d32a00cc5abaea36d5bee084eb40c6eabb2` (master, 18 Nov 2026; the same commit the Android port pins). Built from source with GCC 13.3 on Ubuntu 24.04 (x86_64), `cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=/opt/darktable -DBUILD_TESTING=OFF`. Optional features found and enabled: Lua 5.4, OpenCL (no device present), map (osm-gps-map), colord, GraphicsMagick, GMIC, libavif, libheif, JPEG XL, OpenEXR, WebP, libsecret, PortMIDI, SDL2. `USE_AI` is **off** (it is off by default and the nightly CI does not enable it), so the AI parts (neural restore utility module, AI preferences tab, AI object mask shape) are listed from source only.

Run under Xvfb at 1920x1080 with a fresh `--configdir`, openbox window manager, the default "darktable-elegant-grey" theme, English UI, tooltips switched off for clean screenshots. Test images: the public raw files of darktable's integration test repository (darktable-org/darktable-tests, submodule `src/tests/integration`) (`mire1.cr2` Canon EOS 40D, `hlrecovery.arw` Sony RX100 III, `xtransIV.raf` Fujifilm X-T3) and two JPEGs exported from them (one geotagged with exiftool). raw.pixls.us and Wikimedia were not reachable from the build machine.

Screenshots: 209 PNG files in [`screenshots/`](screenshots/) (pngquant, at most ~200 KB each).

## How to read this document

* **Control** is the label shown in the GUI (and the name of its shortcut action). A path such as `controls/size` means the control sits under the `controls` section or tab.
* **Type** comes from darktable's own action registry (`all_actions`, see below): slider, combobox, checkbox, toggle button, button, text entry, graph, notebook tabs, color picker; "command" means something reachable by shortcut or menu.
* **Choices / range** and **Default** for processing modules come from the parameter annotations in `src/iop/*.c` (`$MIN`, `$MAX`, `$DEFAULT`, `$DESCRIPTION`), i.e. the *stored parameter* range and default. Sliders often have a narrower *soft* range in the GUI (right-click on a slider lets you type values beyond it, up to the hard range), and values in 0..1 are frequently displayed as percent. Defaults can be overridden by auto-applied presets (e.g. scene-referred workflow defaults for exposure +0.7 EV) - see "built-in presets".
* Where a cell is empty the value is decided at runtime (lists of profiles, printers, cameras) or is not a plain setting.
* Utility-module and view tables are generated from the action registry too, completed by hand where a control has no action (marked in the notes).

Data files the tables are generated from (all in [`data/`](data/)):

| File | What it is |
|---|---|
| `all_actions.txt` | dump of every shortcut-able action/widget of the running build (`<configdir>/all_actions`, written by "reinitialise input devices", ctrl+alt+shift+i) with its type id |
| `iops.json` | parameters, enums, labels, tabs and sections of every processing module, parsed from `src/iop/*.c` |
| `libs.json` | labelled widgets of utility modules, export formats/storages, darkroom view, blending GUI |
| `prefs.json` | every key of `data/darktableconfig.xml.in` (type, choices, default, descriptions, preferences tab/section) |
| `shortcutsrc.defaults` | default keyboard/mouse shortcuts written by the build |

## How to reproduce

```bash
# 1. build (about 25 min on 4 cores)
git clone --filter=blob:none https://github.com/darktable-org/darktable /home/claude/dt-upstream
cd /home/claude/dt-upstream && git checkout 04477d32a00cc5abaea36d5bee084eb40c6eabb2
git submodule update --init --depth 1
sudo apt-get install -y cmake build-essential desktop-file-utils gettext intltool libarchive-dev \
  libatk1.0-dev libcairo2-dev libcolord-dev libcolord-gtk-dev libcups2-dev libcurl4-gnutls-dev \
  libimage-exiftool-perl libgdk-pixbuf2.0-dev libglib2.0-dev libgmic-dev libgraphicsmagick1-dev \
  libgtk-3-dev libinih-dev libjson-glib-dev liblcms2-dev liblensfun-dev liblensfun-bin \
  liblensfun-data-v1 libopencv-calib3d-dev libopencv-core-dev libopencv-features2d-dev \
  libopencv-flann-dev libopencv-imgproc-dev libosmgpsmap-1.0-dev libpango1.0-dev libpng-dev \
  libportmidi-dev libpotrace-dev libpugixml-dev librsvg2-dev libsaxon-java libsdl2-dev \
  libsecret-1-dev libsqlite3-dev libtiff5-dev libwayland-bin libwayland-dev libwebp-dev libx11-dev \
  libxml2-dev libxml2-utils ninja-build perl po4a python3-jsonschema xsltproc zlib1g-dev appstream \
  libavif-dev libgphoto2-dev libimath-dev libjpeg-turbo8-dev libjxl-dev libopenexr-dev \
  libopenjp2-7-dev libheif-dev liblua5.4-dev libexiv2-dev \
  xvfb xdotool imagemagick openbox pngquant x11-utils cups printer-driver-cups-pdf
mkdir build && cd build
cmake .. -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=/opt/darktable -DBUILD_TESTING=OFF
ninja && sudo ninja install

# 2. a printer is needed or the print view refuses to open
sudo /usr/sbin/cupsd && sudo lpadmin -p PDF -E -v cups-pdf:/ -m lsb/usr/cups-pdf/CUPS-PDF_opt.ppd

# 3. test photos
mkdir -p /home/claude/dt-test-photos && cp src/tests/integration/images/{mire1.cr2,hlrecovery.arw,xtransIV.raf} /home/claude/dt-test-photos/

# 4. run and drive the GUI (tools/ is next to this document)
T=docs/inventory/tools
source $T/dtx.sh                       # helpers: dtx_start, k (keys), c (click), shot, libshot, winshot, lua
mkdir -p $CONF && cp $T/luarc $CONF/luarc   # Lua poller: lets `lua '<code>'` run inside darktable
dtx_start $PHOTOS                      # Xvfb :99 1920x1080 + openbox + darktable importing the folder
lua "local dt=require 'darktable'; dt.gui.current_view(dt.gui.views.darkroom)"
k ctrl+shift+alt+i                     # writes $CONF/all_actions
$T/shoot_modules.sh data/iops.json     # one screenshot per processing module
# other screenshots: libshot <lua lib id> <name> <crop>; dialogs: open, then winshot <name>

# 5. regenerate the data files and this document
python3 -I $T/parse_iops.py  /home/claude/dt-upstream docs/inventory/data/iops.json
python3 -I $T/parse_libs.py  /home/claude/dt-upstream docs/inventory/data/libs.json
python3 -I $T/parse_prefs.py /home/claude/dt-upstream docs/inventory/data/prefs.json
cp $CONF/all_actions docs/inventory/data/all_actions.txt; cp $CONF/shortcutsrc.defaults docs/inventory/data/
python3 -I $T/make_inventory.py docs/inventory    # hand-written parts live in tools/inventory_text.md
```

Not covered live, and why:

* **Tethering view** needs a camera connected through gphoto2; darktable refuses to enter it otherwise ("camera with tethering support is not connected"). Its utility modules (camera settings, live view, session) are listed from the action registry and source.
* **Map tiles** (OpenStreetMap) were blocked by the build machine's network policy, so the map is blank; the map view panels are complete.
* **Deprecated processing modules** cannot be opened on a new edit (darktable hides them unless an image's history already uses them), so they have no screenshot; their controls are listed from source.
* **AI features** (not compiled, see above), **OpenCL device settings** (no GPU), **camera import** (no camera), **printing itself** (a CUPS PDF printer was used to unlock the view).
* The Spektrafilm module needs a separate "data pack" download before its controls appear; the screenshot shows the download prompt, the table lists all controls from source.

---

## 1. Whole window

![lighttable overview](screenshots/lighttable_overview.png)

The window has a **header** (logo, view switcher: lighttable | darkroom | other ▾ (map, print, slideshow, tethering)), a **top toolbar** (collection filter, color-label and rating filter, sort, selection count, grouping, thumbnail overlay star menu, help `?`, visual shortcut mapping, preferences gear), **left and right panels** with utility modules, a **bottom toolbar** (view-specific), and a **filmstrip/timeline**. Every panel can be collapsed by the arrows on the screen edges (and the actions under "global/panels").

![view switcher other menu](screenshots/lt_view_other_menu.png)

Utility module headers carry: expand arrow, name, reset button, presets menu (☰: built-in/user presets, "store new preset...", "preferences..." where available, "manage presets..."). Processing-module headers carry: on/off, name and instance label, multi-instance menu, reset, presets menu (see 3.1).

### 1.1 Global actions (shortcuts)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| culling overlays/no overlays | button |  |  |  |
| culling overlays/overlays block on mouse hover | button |  |  |  |
| culling overlays/permanent extended overlays | button |  |  |  |
| culling overlays/permanent overlays | button |  |  |  |
| fullscreen | command (shortcut/menu) |  |  |  |
| grouping | toggle button |  |  |  |
| help | toggle button |  |  |  |
| modifiers | widget (type 16) |  |  |  |
| panels/all | command (shortcut/menu) |  |  |  |
| panels/all bottom | command (shortcut/menu) |  |  |  |
| panels/all top | command (shortcut/menu) |  |  |  |
| panels/bottom | command (shortcut/menu) |  |  |  |
| panels/bottom toolbar | command (shortcut/menu) |  |  |  |
| panels/collapsing controls | command (shortcut/menu) |  |  |  |
| panels/filmstrip and timeline | command (shortcut/menu) |  |  |  |
| panels/header | command (shortcut/menu) |  |  |  |
| panels/left | command (shortcut/menu) |  |  |  |
| panels/right | command (shortcut/menu) |  |  |  |
| panels/top | command (shortcut/menu) |  |  |  |
| panels/top toolbar | command (shortcut/menu) |  |  |  |
| preferences | button |  |  |  |
| quit | command (shortcut/menu) |  |  |  |
| reinitialise input devices | command (shortcut/menu) |  |  |  |
| shortcuts | toggle button |  |  |  |
| show accels window | widget (type 15) |  |  |  |
| show / hide modules | command (shortcut/menu) |  |  |  |
| switch views/darkroom | command (shortcut/menu) |  |  |  |
| switch views/lighttable | command (shortcut/menu) |  |  |  |
| switch views/map | command (shortcut/menu) |  |  |  |
| switch views/print | command (shortcut/menu) |  |  |  |
| switch views/slideshow | command (shortcut/menu) |  |  |  |
| switch views/tethering | command (shortcut/menu) |  |  |  |
| thumbnail overlays/extended overlays on mouse hover | button |  |  |  |
| thumbnail overlays/no overlays | button |  |  |  |
| thumbnail overlays/overlays block on mouse hover | button |  |  |  |
| thumbnail overlays/overlays on mouse hover | button |  |  |  |
| thumbnail overlays/permanent extended overlays | button |  |  |  |
| thumbnail overlays/permanent overlays | button |  |  |  |
| thumbnail overlays/permanent overlays extended on mouse hover | button |  |  |  |
| thumbnail overlays options | button |  |  |  |
| toggle focus peaking | toggle button |  |  |  |
| toggle tooltip visibility | command (shortcut/menu) |  |  |  |
| workspace | button |  |  |  |


`global/styles/...` additionally has one "apply style" command per installed style (534 here: the bundled camera styles and example styles).

### 1.2 Welcome screen (first start)

Eight pages; shown on first start and when "show welcome screen on next run" is ticked.

![welcome 1](screenshots/welcome_1.png) ![welcome 2](screenshots/welcome_2.png) ![welcome 3](screenshots/welcome_3.png) ![welcome 4](screenshots/welcome_4.png)
![welcome 5](screenshots/welcome_5.png) ![welcome 6](screenshots/welcome_6.png) ![welcome 7](screenshots/welcome_7.png) ![welcome 8](screenshots/welcome_8.png)

| Page | Option | Type | Choices | Default | Phone app |
|---|---|---|---|---|---|
| 2 | auto-apply pixel workflow defaults | combobox | scene-referred (sigmoid), scene-referred (filmic), scene-referred (AgX), scene-referred (spektrafilm), display-referred (legacy), none | scene-referred (sigmoid) | |
| 3 | base filmroll's directory | folder entry | | $(PICTURES_FOLDER)/Darktable | |
| 4 | create XMP files | combobox | never, after edit, on import | on import | |
| 5 | prioritize the hovered image over the selected images | checkbox | | on | |
| 6 | mouse wheel scrolls modules side panel by default | checkbox | | off | |
| 7 | darktable theme | combobox | grey, dark, darker | grey | |

---

## 2. Lighttable

![lighttable](screenshots/lighttable_overview.png)

### 2.1 Top toolbar: filter, sort, overlays

![top bar](screenshots/lt_topbar.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| filter (first top-bar rule, configurable in collection filters "show in top bar") | combobox per rule type | e.g. module order: all images, custom, legacy, v3.0 RAW, v3.0 JPEG, v5.0 RAW, v5.0 JPEG, none | all images | |
| color label filter | 5 color toggles + "and/or" toggle + reject toggle | red, yellow, green, blue, purple; and/or | none | |
| range rating filter | range selector | rejected, not rated, 1-5 stars (click-drag a range; right-click menu with predefined ranges) | all except rejected | |
| sort by | combobox | files: filename, full path, aspect ratio; times: capture/import/modification/export/print time; metadata: rating, color label, title, description; darktable: group, id, custom sort, shuffle | filename | |
| sort direction | toggle button | ascending / descending | ascending | |
| selection count | label | "n image(s) of m (#k) in current collection is selected" | | |
| grouping | toggle button | grouping on/off (collapse groups to their leader) | on | |
| thumbnail overlays (star icon) | popover | no overlays, overlays on mouse hover, extended overlays on mouse hover, permanent overlays, permanent extended overlays, permanent overlays extended on mouse hover, overlays block on mouse hover during (s) [n]; show tooltip | overlays on mouse hover | |
| help (?) | toggle | click on any widget opens its manual page | | |
| visual shortcut mapping (keyboard icon) | toggle | hover a widget + press key to assign | | |
| preferences (gear) | button | opens the preferences dialog (section 6) | | |

![filter combo](screenshots/lt_top_filter_combo.png) ![sort combo](screenshots/lt_top_sort_combo.png) ![overlays](screenshots/lt_top_overlays.png)

### 2.2 Bottom toolbar, layouts, ratings, color labels

![bottom bar](screenshots/lt_bottombar.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| rating (reject, 1-5 stars) of selected/hovered images | buttons | reject (r), 0-5 (keys 0-5) | | |
| color labels of selected/hovered images | buttons | red (F1), yellow (F2), green (F3), blue (F4), purple (F5), clear | | |
| layout: filemanager | toggle button | | active | |
| layout: zoomable lighttable | toggle button | | | |
| layout: culling, fixed number of images | toggle button (x) | number of images in culling | | |
| layout: culling, dynamic (selected images) | toggle button (ctrl+x) | | | |
| full preview | button / key | w (hold), f (sticky toggle), ctrl+w (with focus detection), shift+f (no restriction) | | |
| thumbnails per row / culling count | spin entry + - | | 5 | |
| focus peaking | toggle | | off | |
| display profile (right-click) | popover | display / preview profile, intent | system | |

Layouts (filemanager, zoomable, culling fixed, culling dynamic, preview):

![filemanager](screenshots/lt_mode_1.png) ![zoomable](screenshots/lt_mode_2.png) ![culling](screenshots/lt_mode_3.png) ![culling dynamic](screenshots/lt_mode_4.png) ![preview](screenshots/lt_mode_5.png)

Lighttable view actions:

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| align images to grid | command (shortcut/menu) |  |  |  |
| exit current layout | command (shortcut/menu) |  |  |  |
| move/horizontal | navigation |  |  |  |
| move/leave | navigation |  |  |  |
| move/page | navigation |  |  |  |
| move/vertical | navigation |  |  |  |
| move/whole | navigation |  |  |  |
| preview | preview command |  |  |  |
| preview zoom 100% | command (shortcut/menu) |  |  |  |
| preview zoom fit | command (shortcut/menu) |  |  |  |
| redo | command (shortcut/menu) |  |  |  |
| reset first image offset | command (shortcut/menu) |  |  |  |
| select single image | command (shortcut/menu) |  |  |  |
| select toggle image | command (shortcut/menu) |  |  |  |
| show infos | overlay toggle |  |  |  |
| toggle culling dynamic mode | command (shortcut/menu) |  |  |  |
| toggle culling mode | toggle |  |  |  |
| toggle culling restricted | command (shortcut/menu) |  |  |  |
| toggle culling zoom mode | command (shortcut/menu) |  |  |  |
| toggle filemanager layout | command (shortcut/menu) |  |  |  |
| toggle zoomable lighttable layout | command (shortcut/menu) |  |  |  |
| undo | command (shortcut/menu) |  |  |  |
| zoom in | command (shortcut/menu) |  |  |  |
| zoom max | command (shortcut/menu) |  |  |  |
| zoom min | command (shortcut/menu) |  |  |  |
| zoom out | command (shortcut/menu) |  |  |  |


Thumbnail table actions (apply to hovered or selected images in lighttable, filmstrip, culling):

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| color label | color label |  |  |  |
| copy history | command (shortcut/menu) |  |  |  |
| copy history parts | command (shortcut/menu) |  |  |  |
| discard history | command (shortcut/menu) |  |  |  |
| duplicate image | command (shortcut/menu) |  |  |  |
| duplicate image virgin | command (shortcut/menu) |  |  |  |
| invert selection | command (shortcut/menu) |  |  |  |
| paste history | command (shortcut/menu) |  |  |  |
| paste history parts | command (shortcut/menu) |  |  |  |
| rating | rating |  |  |  |
| select all | command (shortcut/menu) |  |  |  |
| select film roll | command (shortcut/menu) |  |  |  |
| select none | command (shortcut/menu) |  |  |  |
| select untouched | command (shortcut/menu) |  |  |  |


### 2.3 Left panel

### import

Buttons *add to library...* and *copy & import...* open the import dialog (section 7.1); camera buttons appear when a camera is detected. The *parameters* expander (no actions) holds:

![lt_lib_import](screenshots/lt_lib_import.png)
![lt_import_parameters](screenshots/lt_import_parameters.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| parameters/ignore EXIF rating | checkbox |  | off |  |
| parameters/initial rating | spin | 0 .. 5 | 1 |  |
| parameters/apply metadata | checkbox |  | off |  |
| parameters/metadata presets: title, description, creator, publisher, rights, notes, version name, preserved filename | text entries (+ per-field visibility via metadata preferences) |  | empty |  |
| parameters/tag presets: tags | text entry | comma separated | empty |  |
| add to library... | button |  |  |  |
| copy & import from camera | button |  |  |  |
| copy & import... | button |  |  |  |
| mount camera | button |  |  |  |
| tethered shoot | button |  |  |  |
| unmount camera | button |  |  |  |



### collections

One or more rules; each rule = property combobox + text/pattern entry + rule menu (▼). The list below shows the values for the property (tree for folders/tags/dates). Properties (combobox, no action):

* **files**: film roll, folder, filename
* **metadata**: tag, rating, color label, geotagging, title, description, creator, publisher, rights, notes, version name, preserved filename
* **times**: capture date, capture month, capture time, import time, modification time, export time, print time
* **capture details**: camera, lens, aperture, exposure, exposure bias, focal length, ISO, aspect ratio, white balance, flash, exposure program, metering mode
* **darktable**: group, local copy, history, module, module order

Rule menu: clear this rule, narrow down search (AND), add more images (OR), exclude images (AND NOT). Header ☰ → preferences: do not set the 'uncategorized' entry for tags, tags case sensitivity (sensitive/insensitive), number of collections to be stored (10), number of folder levels to show in lists (1), sort film rolls by (import time / folder name / display name). Header extra button: sort order of the list (ascending/descending).

![lt_lib_collect](screenshots/lt_lib_collect.png)
![lt_collect_properties](screenshots/lt_collect_properties.png)
![lt_collect_rule_menu](screenshots/lt_collect_rule_menu.png)
![dlg_collect_prefs](screenshots/dlg_collect_prefs.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| rule/property | combobox | see list above | film roll |  |
| rule/pattern | text entry (wildcards %, ranges for numbers/dates) |  | empty |  |
| rule/rule menu | menu | clear this rule; narrow down search; add more images; exclude images |  |  |
| rule/value list | list or tree with counts (single or double click selects; ctrl/shift for multiple) |  |  |  |
| sort order of list | toggle button | ascending / descending |  |  |
| back | button |  |  |  |
| forward | button |  |  |  |
| history | button |  |  |  |
| jump back to previous collection | command (shortcut/menu) |  |  |  |



### recently used collections

Hidden by default since 4.x (the history button in *collections* replaces it); can be shown via the modules list. Lists the last N collections (N = *number of collections to be stored*), one button each.

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| history (button in collections) | popup list | last 10 collections |  |  |



### collection filters

A list of filter rules (each: and/or/and not combinator, property, widget, remove, pin to top bar, on/off) and sort rules. Rule properties: files (filename, folder... ), metadata (rating range, color label, text search, tags...), times (date range histograms), capture details (aperture, exposure, focal length, ISO, exposure bias - range widgets), darktable (history, module order, local copy, duplicates, grouping). Each rule can be shown in the top bar.

![lt_lib_filtering](screenshots/lt_lib_filtering.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| rule combinator | combobox | and, or, and not | and |  |
| new rule | button + menu | list of rule properties |  |  |
| new sort | button + menu | files, times, metadata, darktable sort keys |  |  |
| history | button |  |  |  |
| new rule | button |  |  |  |
| new sort | button |  |  |  |
| rules/color label | filter rule |  |  |  |
| rules/comparator | combobox |  |  |  |
| rules/duplicates | combobox |  |  |  |
| rules/history | combobox |  |  |  |
| rules/local copy | combobox |  |  |  |
| rules/module order | combobox |  |  |  |
| rules/range rating | filter rule |  |  |  |
| rules/ratings | combobox | all; unstarred only; rejected only; all except rejected |  |  |
| sort direction | toggle button |  |  |  |
| sort order | combobox | files; times; metadata; darktable |  |  |

Built-in presets: preset/imported: last 24h, preset/imported: last 30 days, preset/initial setting, preset/landscape, preset/portrait, preset/square, preset/taken: last 24h, preset/taken: last 30 days



### image information

Read-only list. Fields: filmroll, image id, group id, filename, version, full path, local copy, import/change/export/print timestamp, flags, model, maker, lens, aperture, exposure, exposure bias, exposure program, white balance, flash, metering mode, focal length, 35mm equiv focal length, crop factor, focus distance, ISO, datetime, width, height, export width, export height, latitude, longitude, elevation, tags, categories, title, description, creator, publisher, rights, notes, version name, preserved filename. Header ☰ → preferences: choose visible fields and their order.

![lt_lib_metadata_view](screenshots/lt_lib_metadata_view.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| jump to film roll | command (shortcut/menu) |  |  |  |



### 2.4 Right panel

### selection

![lt_lib_select](screenshots/lt_lib_select.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| invert selection | button |  |  |  |
| select all | button |  |  |  |
| select film roll | button |  |  |  |
| select none | button |  |  |  |
| select untouched | button |  |  |  |



### actions on selection

Two tabs: *images* (remove, delete (trash), move..., copy..., create HDR, duplicate, rotate CCW/CW, reset rotation, copy locally, resync local copy, group, ungroup) and *metadata* (copy/paste/clear of ratings, colors, tags, geo tags, metadata; mode merge/overwrite; refresh EXIF; monochrome / color flag).

![lt_lib_image](screenshots/lt_lib_image.png)
![lt_actions_images](screenshots/lt_actions_images.png)
![lt_actions_metadata](screenshots/lt_actions_metadata.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| copy locally | button |  |  |  |
| copy... | button |  |  |  |
| create HDR | button |  |  |  |
| delete | button |  |  |  |
| duplicate | button |  |  |  |
| duplicate virgin | command (shortcut/menu) |  |  |  |
| group | button |  |  |  |
| metadata/clear | button |  |  |  |
| metadata/color | button |  |  |  |
| metadata/copy | button |  |  |  |
| metadata/flags/colors | toggle button |  |  |  |
| metadata/flags/geo tags | toggle button |  |  |  |
| metadata/flags/metadata | toggle button |  |  |  |
| metadata/flags/ratings | toggle button |  |  |  |
| metadata/flags/tags | toggle button |  |  |  |
| metadata/mode | combobox | merge; overwrite |  |  |
| metadata/monochrome | button |  |  |  |
| metadata/paste | button |  |  |  |
| metadata/refresh EXIF | button |  |  |  |
| move... | button |  |  |  |
| page | notebook tabs |  |  |  |
| remove | button |  |  |  |
| reset rotation | button |  |  |  |
| resync local copy | button |  |  |  |
| rotate selected images 90 degrees CCW | button |  |  |  |
| rotate selected images 90 degrees CW | button |  |  |  |
| ungroup | button |  |  |  |



### history stack

Copy/paste of processing history between images. *selective copy...* / *selective paste...* open the module chooser (section 7.3); the paste mode (append/overwrite) is set in preferences / the module ☰ menu. *load sidecar file...* applies an XMP; *write sidecar files* forces XMP writing.

![lt_lib_copy_history](screenshots/lt_lib_copy_history.png)
![dlg_selective_copy](screenshots/dlg_selective_copy.png)
![dlg_discard_history](screenshots/dlg_discard_history.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| compress history | button |  |  |  |
| copy | button |  |  |  |
| discard history | button |  |  |  |
| load sidecar file... | button |  |  |  |
| paste | button |  |  |  |
| selective copy... | button |  |  |  |
| selective paste... | button |  |  |  |
| write sidecar files | button |  |  |  |



### styles

Tree of styles (folders by `|` in the name), filter entry, hover preview (unless *hide preview*), *create duplicate* (apply to a duplicate), mode append/overwrite, create/edit/remove/import/export/apply. The create/edit dialogs are in section 7.4.

![lt_lib_styles](screenshots/lt_lib_styles.png)
![lt_styles_tree](screenshots/lt_styles_tree.png)
![lt_styles_mode](screenshots/lt_styles_mode.png)
![dlg_style_create](screenshots/dlg_style_create.png)
![dlg_style_edit](screenshots/dlg_style_edit.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| apply | button |  |  |  |
| create duplicate | toggle button |  |  |  |
| create... | button |  |  |  |
| edit... | button |  |  |  |
| export... | button |  |  |  |
| hide preview | toggle button |  |  |  |
| import... | button |  |  |  |
| mode | combobox | append, overwrite | append |  |
| remove | button |  |  |  |



### metadata editor

Text fields with multi-image editing (shows <leave unchanged> for mixed values), apply/cancel. Presets: all rights reserved, CC BY, CC BY-NC, CC BY-NC-ND, CC BY-NC-SA, CC BY-ND, CC BY-SA. ☰ → preferences: per field (XMP tag) display name, visible, private (not exported).

![lt_lib_metadata](screenshots/lt_lib_metadata.png)
![lt_metadata_presets_menu](screenshots/lt_metadata_presets_menu.png)
![dlg_metadata_prefs](screenshots/dlg_metadata_prefs.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| apply | button |  |  |  |
| cancel | button |  |  |  |
| creator | text entry |  |  |  |
| description | text entry |  |  |  |
| notes | text entry |  |  |  |
| preserved filename | text entry |  |  |  |
| publisher | text entry |  |  |  |
| rights | text entry |  |  |  |
| title | text entry |  |  |  |
| version name | text entry |  |  |  |

Built-in presets: preset/CC BY, preset/CC BY-NC, preset/CC BY-NC-ND, preset/CC BY-NC-SA, preset/CC BY-ND, preset/CC BY-SA, preset/all rights reserved



### tagging

Top list: tags attached to the selected/hovered images (with counts; hide darktable internal tags toggle, sort toggle, detach). Entry: type to filter / create (`a|b|c` hierarchy, Enter creates and attaches). Bottom list: the tag dictionary (list or tree view, suggestions toggle), attach on double-click, right-click menu (attach, detach, create tag..., delete tag, delete node, edit..., change path..., set as a tag, copy to entry, copy to clipboard, go to tag collection). Buttons: new, import... (Lightroom keyword file), export.... Tag properties (edit dialog): name, private, category, synonyms. ☰ → preferences: suggested tags level of confidence (50), number of recently attached tags (20).

![lt_lib_tagging](screenshots/lt_lib_tagging.png)
![lt_tagging_list](screenshots/lt_tagging_list.png)
![lt_tagging_tree](screenshots/lt_tagging_tree.png)
![lt_tagging_dict_menu](screenshots/lt_tagging_dict_menu.png)
![dlg_tagging_prefs](screenshots/dlg_tagging_prefs.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| attach | button |  |  |  |
| clear entry | button |  |  |  |
| detach | button |  |  |  |
| export... | button |  |  |  |
| import... | button |  |  |  |
| new | button |  |  |  |
| redo last tag | command (shortcut/menu) |  |  |  |
| tag | command (shortcut/menu) |  |  |  |
| toggle/dttags | toggle button |  |  |  |
| toggle/hide | toggle button |  |  |  |
| toggle/sort | toggle button |  |  |  |
| toggle/suggestion | toggle button |  |  |  |
| toggle/tree | toggle button |  |  |  |



### geotagging

Date/time of selected image, original date/time, date/time offset, apply offset, apply date/time, camera time zone, apply GPX track file... (file chooser with preview of matched images and track).

![lt_lib_geotagging](screenshots/lt_lib_geotagging.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| apply GPX track file... | button |  |  |  |
| apply date / time | button |  |  |  |
| apply geo-location | button |  |  |  |
| apply offset | button |  |  |  |
| date | text entry |  |  |  |
| select images | button |  |  |  |
| time | text entry |  |  |  |
| view entire track | button |  |  |  |



### export

Three sections: **storage options** (target storage + its settings), **format options** (file format + its settings), **global options**; then *start export* and the *multi-preset export* expander (pick several export presets and run them in one batch: *start batch export*). ☰ → *preferences...* opens the metadata export dialog (section 7.5; a single page, no tabs in this version).

Target storages: file on disk, LaTeX book template, Piwigo, copy to clipboard, send as email, website gallery. File formats: AVIF, HEIF, JPEG (8-bit), JPEG 2000 (12-bit), JPEG XL, OpenEXR, PDF, PFM, PNG, PPM (16-bit), TIFF, WebP, XCF, copy (1:1 copy of the source file, global options ignored).

![lt_lib_export](screenshots/lt_lib_export.png)
![lt_export_combo_storage](screenshots/lt_export_combo_storage.png)
![lt_export_combo_onconflict](screenshots/lt_export_combo_onconflict.png)
![lt_export_combo_format](screenshots/lt_export_combo_format.png)
![lt_export_combo_setsize](screenshots/lt_export_combo_setsize.png)
![lt_export_combo_upscale](screenshots/lt_export_combo_upscale.png)
![lt_export_combo_hqresample](screenshots/lt_export_combo_hqresample.png)
![lt_export_combo_profile](screenshots/lt_export_combo_profile.png)
![lt_export_combo_intent](screenshots/lt_export_combo_intent.png)
![lt_export_multipreset](screenshots/lt_export_multipreset.png)
![dlg_export_metadata](screenshots/dlg_export_metadata.png)
![dlg_export_metadata_add](screenshots/dlg_export_metadata_add.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| style (button next to label) | menu | none + all styles (tree) | none |  |
| mode (style append mode, shown when a style is chosen) | combobox | replace history, append history | append history |  |
| print width / print height / dpi (with set size in cm or inch) | number entries |  |  |  |
| scale (with set size by scale) | text entry | e.g. 1/2 or 0.5 | 1.0 |  |
| PQ peak | slider | nits (for PQ/HLG profiles) | 1000 |  |
| allow upscaling | combobox | no; yes | no |  |
| dpi | text entry |  | 300 |  |
| file format | combobox | AVIF, HEIF, JPEG (8-bit), JPEG 2000 (12-bit), JPEG XL, OpenEXR, PDF, PFM, PNG, PPM (16-bit), TIFF, WebP, XCF, copy | JPEG (8-bit) |  |
| format/avif/B&W as grayscale | combobox | no; yes |  |  |
| format/avif/bit depth | combobox |  |  |  |
| format/avif/chroma subsampling | combobox | auto; 4:4:4; 4:2:2; 4:2:0 |  |  |
| format/avif/compression | combobox |  |  |  |
| format/avif/quality | slider | 5 .. 100 | 90 |  |
| format/avif/tiling | combobox | on; off |  |  |
| format/heif/bit depth | combobox | 8 bit; 10 bit; 12 bit |  |  |
| format/heif/chroma subsampling | combobox | auto; 4:4:4; 4:2:2; 4:2:0 |  |  |
| format/heif/compression | combobox | lossless; lossy |  |  |
| format/heif/quality | slider | 0 .. 100 | 50 |  |
| format/jpeg/chroma subsampling | combobox | auto, 4:4:4, 4:4:0, 4:2:2, 4:2:0 | auto |  |
| format/jpeg/quality | slider | 5 .. 100 | 95 |  |
| format/j2k/DCP mode | combobox | off; Cinema2K, 24FPS; Cinema2K, 48FPS; Cinema4K, 24FPS |  |  |
| format/j2k/quality | slider | 5 .. 100 | 95 |  |
| format/jpegxl/bit depth | combobox | 8 bit; 10 bit; 12 bit; 16 bit; 32 bit (float) |  |  |
| format/jpegxl/decoding speed | slider | 0 .. 4 | 0 |  |
| format/jpegxl/encoding effort | slider | 1 .. 9 | 7 |  |
| format/jpegxl/pixel type | combobox | unsigned integer; floating point |  |  |
| format/jpegxl/quality | slider | 4 .. 100 | 95 |  |
| format/exr/bit depth | combobox | 16 bit (float); 32 bit (float) |  |  |
| format/exr/compression | combobox | uncompressed; RLE; ZIPS; ZIP; PIZ; PXR24; B44; B44A; DWAA; DWAB; HTJ2K256; HTJ2K32 |  |  |
| format/pdf/TODO: pages | combobox | all; single images; contact sheet |  |  |
| format/pdf/bit depth | combobox |  |  |  |
| format/pdf/border | text entry |  |  |  |
| format/pdf/compression | combobox | uncompressed; deflate |  |  |
| format/pdf/embed ICC profiles | combobox | no; yes |  |  |
| format/pdf/image mode | combobox | normal; draft; debug |  |  |
| format/pdf/page orientation | combobox | portrait; landscape |  |  |
| format/pdf/paper size | combobox |  |  |  |
| format/pdf/rotate images | combobox | no; yes |  |  |
| format/pdf/title | text entry |  |  |  |
| format/png/bit depth | combobox | 8 bit, 16 bit | 8 bit |  |
| format/png/compression | slider | 0 .. 9 | 5 |  |
| format/tiff/B&W as grayscale | combobox | no; yes |  |  |
| format/tiff/bit depth | combobox | 8 bit; 16 bit; 32 bit (float) |  |  |
| format/tiff/compression | combobox | uncompressed; deflate; deflate with predictor |  |  |
| format/tiff/compression level | slider | 1 .. 9 | 6 |  |
| format/tiff/pixel type | combobox | unsigned integer; floating point |  |  |
| format/webp/compression | combobox | lossy; lossless |  |  |
| format/webp/image hint | combobox | default; picture; photo; graphic |  |  |
| format/webp/quality | slider | 5 .. 100 | 95 |  |
| format/xcf/bit depth | combobox | 8 bit; 16 bit; 32 bit (float) |  |  |
| height | text entry | 0 = no limit | 0 |  |
| high quality resampling | combobox | no; yes | no |  |
| intent | combobox | image settings; perceptual; relative colorimetric; saturation; absolute colorimetric | image settings |  |
| mode | combobox | replace history; append history |  |  |
| print height | text entry |  |  |  |
| print width | text entry |  |  |  |
| profile | combobox | image settings, sRGB (web-safe), Adobe RGB (compatible), linear Rec709 RGB, Rec709 RGB, linear Rec2020 RGB, PQ Rec2020 RGB, HLG Rec2020 RGB, PQ P3 RGB, HLG P3 RGB, Display P3 RGB, linear ProPhoto RGB, BRG (for testing), + ICC files in the profile folders | image settings |  |
| scale | text entry |  |  |  |
| set size | combobox | in pixels (for file); in cm (for print); in inch (for print); by scale (for file) | in pixels (for file) |  |
| start batch export | button |  |  |  |
| start export | button |  |  |  |
| storage/latex/path | text entry |  |  |  |
| storage/piwigo/accounts | combobox |  |  |  |
| storage/piwigo/album | combobox | create new album |  |  |
| storage/piwigo/filename pattern | text entry |  |  |  |
| storage/piwigo/parent album | combobox | --- |  |  |
| storage/piwigo/password | text entry |  |  |  |
| storage/piwigo/server | text entry |  |  |  |
| storage/piwigo/user | text entry |  |  |  |
| storage/piwigo/visible to | combobox | everyone; contacts; friends; family; you |  |  |
| storage/disk/on conflict | combobox | create unique filename; overwrite; overwrite if changed; skip | create unique filename |  |
| storage/disk/path | text entry | variables $(...), folder button | $(FILE_FOLDER)/darktable_exported/$(FILE_NAME) |  |
| storage/gallery/path | text entry |  | $(HOME)/darktable_gallery/img_$(SEQUENCE) |  |
| storage/gallery/title | text entry |  | darktable gallery |  |
| store masks | combobox | no, yes (TIFF/EXR/XCF only) | no |  |
| target storage | combobox | file on disk, LaTeX book template, Piwigo, copy to clipboard, send as email, website gallery | file on disk |  |
| width | text entry | 0 = no limit | 0 |  |



Export format panels (one screenshot each):

![AVIF](screenshots/lt_export_fmt_AVIF.png) ![HEIF](screenshots/lt_export_fmt_HEIF.png) ![JPEG 2000](screenshots/lt_export_fmt_JPEG2000.png) ![JPEG XL](screenshots/lt_export_fmt_JPEGXL.png) ![OpenEXR](screenshots/lt_export_fmt_OpenEXR.png) ![PDF](screenshots/lt_export_fmt_PDF.png) ![PFM](screenshots/lt_export_fmt_PFM.png) ![PNG](screenshots/lt_export_fmt_PNG.png) ![PPM](screenshots/lt_export_fmt_PPM.png) ![TIFF](screenshots/lt_export_fmt_TIFF.png) ![WebP](screenshots/lt_export_fmt_WebP.png) ![XCF](screenshots/lt_export_fmt_XCF.png) ![copy](screenshots/lt_export_fmt_copy.png) ![JPEG](screenshots/lt_export_fmt_JPEG8.png)

| Format | Options (choices; default) | Phone app |
|---|---|---|
| AVIF | bit depth (8/10/12 bit; 8), B&W as grayscale (no/yes; no), tiling (on/off; on), compression (lossless/lossy; lossy), quality (5-100; 90), chroma subsampling (auto, 4:4:4, 4:2:2, 4:2:0; auto) | |
| HEIF | bit depth (8/10/12 bit; 8), compression (lossless/lossy; lossy), quality (50), chroma subsampling (auto, 4:4:4, 4:2:2, 4:2:0; auto) | |
| JPEG (8-bit) | quality (5-100; 95), chroma subsampling (auto, 4:4:4, 4:4:0, 4:2:2, 4:2:0; auto) | |
| JPEG 2000 (12-bit) | quality (5-100; 95), DCP mode (off, Cinema2K 24FPS, Cinema2K 48FPS, Cinema4K 24FPS; off) | |
| JPEG XL | bit depth (8 bit, 10 bit, 12 bit, 16 bit, 32 bit (float); 8), pixel type (unsigned integer / floating point, for 16 bit), quality (4-100; 95), encoding effort (1-9; 7), decoding speed (0-4; 0) | |
| OpenEXR | bit depth (16 bit (float), 32 bit (float); 32), compression (uncompressed, RLE, ZIPS, ZIP, PIZ, PXR24, B44, B44A, DWAA, DWAB, HTJ2K256, HTJ2K32; PIZ) | |
| PDF | title (untitled), paper size (A4, A3, letter, legal... or custom; A4), page orientation (portrait/landscape; portrait), border (0 mm), dpi (300), rotate images (no/yes; no), TODO: pages (all, single images, contact sheet), embed ICC profiles (no/yes; no), bit depth (8/16 bit; 8), compression (uncompressed/deflate; deflate), image mode (normal, draft, debug; normal) | |
| PFM | none | |
| PNG | bit depth (8/16 bit; 8), compression (0-9; 5) | |
| PPM (16-bit) | none | |
| TIFF | bit depth (8/16/32 bit (float); 8), pixel type (unsigned integer / floating point, 16 bit), compression (uncompressed, deflate, deflate with predictor; deflate with predictor), compression level (0-9; 6), B&W as grayscale (yes/no; no) | |
| WebP | compression (lossy/lossless; lossy), quality (5-100; 95), image hint (default, picture, photo, graphic) | |
| XCF | bit depth (8/16/32 bit (float); 32) | |
| copy | none (copies the source file; global options do not apply) | |

Export storage panels:

![file on disk](screenshots/lt_export_storage_fileon.png) ![LaTeX](screenshots/lt_export_storage_LaTeX.png) ![Piwigo](screenshots/lt_export_storage_Piwigo.png) ![clipboard](screenshots/lt_export_storage_clipboard.png) ![email](screenshots/lt_export_storage_email.png) ![gallery](screenshots/lt_export_storage_gallery.png)

| Storage | Options (default) | Phone app |
|---|---|---|
| file on disk | path pattern with variables + folder chooser (`$(FILE_FOLDER)/darktable_exported/$(FILE_NAME)`), on conflict: create unique filename / overwrite / overwrite if changed / skip | |
| LaTeX book template | path, title | |
| Piwigo | accounts, server (piwigo.com), user, password, login, visible to (everyone, contacts, friends, family, you), album, parent album, new album name, filename pattern, on conflict (don't check, skip, update metadata, overwrite) | |
| copy to clipboard | none | |
| send as email | none (uses the system mail client; width/height default 0) | |
| website gallery | path, title (darktable gallery) | |

### 2.5 Other lighttable modules

### timeline (bottom strip)

Histogram of images per year/month/day/hour under the lighttable; click or drag to select a date range (sets a date collection rule); zoom with scroll.

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| start selection | command (shortcut/menu) |  |  |  |
| stop selection | command (shortcut/menu) |  |  |  |



---

## 3. Darkroom

![darkroom](screenshots/dr_overview.png)

### 3.1 Processing-module header, presets and instances

![presets menu](screenshots/dr_presets_menu.png) ![instance menu](screenshots/dr_instance_menu.png)

| Control | Type | Choices | Default | Phone app |
|---|---|---|---|---|
| on/off (power icon) | toggle | | per module | |
| module name + instance label (ctrl+click to rename) | label / entry | | | |
| mask indicator (when a mask is active) | icon | | | |
| multi-instance menu | menu | new instance, duplicate instance, move up, move down, delete this instance, rename | | |
| reset (click), reset to default also ctrl+click resets to factory | button | | | |
| presets menu | menu | built-in + user presets (tick = matching), store new preset..., update preset, edit this preset..., delete this preset, manage presets... (preferences presets tab) | | |
| quick access to presets / styles (bottom-left buttons) | button + menu | all presets/styles | | |
| module search box | text entry | matches name and aliases | | |
| module groups bar | tabs | quick access panel, active modules, base, color, correct, effect (per layout preset) | | |
| module groups ☰ | menu | modules: all, search only, workflow: beginner, workflow: display-referred, workflow: scene-referred, manage presets... | workflow: scene-referred | |

Module groups / layouts (dialog in section 7.6) and the quick access panel:

![module groups menu](screenshots/dr_modulegroups_menu.png) ![quick access](screenshots/dr_quick_access.png)

### module groups actions

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| active modules | toggle button |  |  |  |
| cycle module groups | command |  |  |  |
| quick access panel | toggle button |  |  |  |

Built-in presets: preset/modules: all, preset/search only, preset/workflow: beginner, preset/workflow: display-referred, preset/workflow: scene-referred



### 3.2 Blending and masks (all modules that support blending)

This build has the new **mask panel** ("flexi masks"): instead of separate "drawn / parametric / raster" pages, every module's mask is a tree of groups and elements (drawn shapes, parametric channels, raster masks) combined with operators. It is shown embedded in each module (default), as a "masking" utility module in the left panel, or as a panel beside the canvas (*panel position*, see the mask panel options popover below).

![mask panel](screenshots/dr_mask_panel.png) ![mask panel with controls](screenshots/dr_mask_controls.png) ![blend modes](screenshots/dr_blend_modes.png) ![parametric element](screenshots/dr_mask_param_controls.png) ![drawn circle](screenshots/dr_mask_drawn_circle.png) ![combine operators](screenshots/dr_mask_combine_ops.png) ![wand menu](screenshots/dr_mask_wand.png) ![raster/other menu](screenshots/dr_mask_add_raster.png) ![mask options](screenshots/dr_tb_maskopts.png)

![mask on canvas](screenshots/dr_darkroom_mask_canvas.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| mask on/off (mask icon in module footer/header) | toggle | | off | |
| mask modes (legacy names used in XMP) | | off, uniformly, drawn mask, parametric mask, raster mask, drawn & parametric mask, flexi mask | off | |
| footer icons | toggles | show mask (display mask overlay), solo/eye, pick on canvas, crop to mask, lock, fold panel | | |
| blend mode | combobox | depends on blend colorspace. RGB: normal & arithmetic (normal, average, difference, multiply, divide, addition, subtract, geometric mean, harmonic mean), color channel (RGB red/green/blue channel), chromaticity & lightness (lightness, chromaticity); Lab adds lighten, darken, screen, overlay, softlight, hardlight, vividlight, linearlight, pinlight, Lab L/a/b channel, hue, color, coloradjust... | normal | |
| reverse blend order (icon next to blend mode) | toggle | input on top / output on top | off | |
| blend fulcrum (RGB modes that need it) | slider | -18 .. 18 EV (soft -3 .. 3) | 0 EV | |
| opacity (module) | slider | 0 .. 100 % | 100 % | |
| mask tree: group rows | rows | name, operator icon, invert, eye (disable/solo), chevron | | |
| group combine operator | menu | maximum (union), screen (smooth union), sum (additive union), minimum (intersection), product (smooth intersection), difference, exclusion | per layout | |
| shape tools | buttons | path, brush, circle, ellipse, gradient (AI object needs AI build) | | |
| parametric channel buttons | buttons | g (gray), R, G, B, Jz, Cz, hz (RGB scene); Lab: L, a, b, C, h; display RGB: g, R, G, B, H, S, L | | |
| + / import button | menu | add group (combine operator), add raster mask (from modules that publish one), external raster masks | | |
| delete (trash) / wand | buttons | wand: wrap in group, compose, simplify | | |
| element opacity | slider | 0 .. 100 % | 100 % | |
| controls (selected drawn shape) | sliders | size, fade-out border (circle/ellipse/path/brush: size, feather, hardness, rotation for ellipse, curvature for gradient, compression), brush: pressure mapping, smoothing | 5 %, 5 % | |
| controls (selected parametric channel) | gradient slider with 4 markers + picker | input/output, range marker (fully selected / feathered), boost factor (0 .. 18 EV) | full range | |
| help (collapsible) | text | preset notes for the selected group layout | | |
| refinements/details threshold | slider | -100 .. 100 % (stored -1 .. 1) | 0 % | |
| refinements/feathering guide | combobox | output before blur, input before blur, output after blur, input after blur | input/output after blur (per module) | |
| refinements/feathering radius | slider | 0 .. 250 px | 0 | |
| refinements/blurring radius | slider | 0 .. 100 px | 0 | |
| refinements/mask brightness | slider | -100 .. 100 % (stored -1 .. 1) | 0 | |
| refinements/mask contrast | slider | -100 .. 100 % (stored -1 .. 1) | 0 | |
| mask panel options: blend colorspace | combobox | default, Lab, RGB (display), RGB (scene) | per module | |
| mask panel options: panel position | combobox | embedded within each module, utility module in the left panel, beside the canvas | embedded | |
| mask panel options: default layout for new masks | combobox | drawn (classic), parametric (classic), drawn + parametric (classic), drawn + parametric minus an area, + saved user layouts | drawn (classic) | |
| mask panel options: show preset help notes (beginners); show mask indicator in module headers; auto-fold runs (disabled, runs of 3, runs of 5); remember last shape's opacity; reuse the last picked area; preview channel under cursor; scroll down to increase mask parameters | checkboxes / combobox | | on, on, runs of 3, on, on, on, off | |

Blending/mask actions (shortcut-able):

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blurring radius | slider | 0.0 .. 100.0 | 0.0 |  |
| boost factor | slider (mask tool) | 0.0 .. 18.0 | 0.0 |  |
| channel overlay/C | command (shortcut/menu) |  |  |  |
| channel overlay/Cz | command (shortcut/menu) |  |  |  |
| channel overlay/Jz | command (shortcut/menu) |  |  |  |
| channel overlay/L | command (shortcut/menu) |  |  |  |
| channel overlay/R | command (shortcut/menu) |  |  |  |
| channel overlay/S | command (shortcut/menu) |  |  |  |
| channel overlay/a | command (shortcut/menu) |  |  |  |
| channel overlay/b | command (shortcut/menu) |  |  |  |
| channel overlay/g | command (shortcut/menu) |  |  |  |
| channel overlay/h | command (shortcut/menu) |  |  |  |
| channel overlay/hz | command (shortcut/menu) |  |  |  |
| combine masks | combobox |  |  |  |
| controls/apply as paths | combobox (mask tool) |  |  |  |
| controls/brush pressure | combobox (brush) |  |  |  |
| controls/brush smoothing | combobox (brush) |  |  |  |
| controls/cleanup | slider (mask tool) |  |  |  |
| controls/compression | slider (mask tool) |  |  |  |
| controls/curvature | slider (mask tool) |  |  |  |
| controls/fade-out border | slider (mask tool) |  |  |  |
| controls/hardness | slider (mask tool) |  |  |  |
| controls/opacity | slider (mask tool) | _blend_masks_properties[DT_MASKS_PROPERTY_OPACITY].min .. _blend_masks_properties[DT_MASKS_PROPERTY_OPACITY].max | 1.0 |  |
| controls/refine mask boundary | combobox (mask tool) |  |  |  |
| controls/rotation | slider (mask tool) |  |  |  |
| controls/shrink or grow | slider (mask tool) | min .. max | dt_conf_get_float(key) |  |
| controls/size | slider (mask tool) |  |  |  |
| controls/smoothing | slider (mask tool) | low; medium; high | medium |  |
| details threshold | slider | -1.0 .. 1.0 | 0.0 |  |
| feathering guide | combobox |  |  |  |
| feathering radius | slider | 0.0 .. 250.0 | 0.0 |  |
| fulcrum | slider | -18.0 .. 18.0 | 0.0 |  |
| mask brightness | slider | -1.0 .. 1.0 | 0.0 |  |
| mask contrast | slider | -1.0 .. 1.0 | 0.0 |  |
| masks/add group in selected group | command (shortcut/menu) |  |  |  |
| masks/change operator of selected group | command (shortcut/menu) |  |  |  |
| masks/delete selection | command (shortcut/menu) |  |  |  |
| masks/disable / enable selected group | command (shortcut/menu) |  |  |  |
| masks/group selection | command (shortcut/menu) |  |  |  |
| masks/invert all members of selected group | command (shortcut/menu) |  |  |  |
| masks/invert output of selected group | command (shortcut/menu) |  |  |  |
| masks/invert selected element | command (shortcut/menu) |  |  |  |
| masks/lock mask | toggle button |  |  |  |
| masks/mask enabled | toggle button |  |  |  |
| masks/move selection into group | command (shortcut/menu) |  |  |  |
| masks/preview channel under cursor | command (shortcut/menu) |  |  |  |
| masks/show / hide mask panel | command (shortcut/menu) |  |  |  |
| masks/solo edit the selection | command (shortcut/menu) |  |  |  |
| masks/sticky opacity | command (shortcut/menu) |  |  |  |
| mode | combobox | normal & difference; lighten; darken; contrast enhancing; color channel; chromaticity & lightness; normal & arithmetic; color channel; chromaticity & lightness; deprecated |  |  |
| opacity | slider | _blend_masks_properties[DT_MASKS_PROPERTY_OPACITY].min .. _blend_masks_properties[DT_MASKS_PROPERTY_OPACITY].max | 1.0 |  |
| pickers/set range | color picker |  |  |  |
| pickers/show color | color picker |  |  |  |
| shapes/B | button |  |  |  |
| shapes/C | button |  |  |  |
| shapes/Cz | button |  |  |  |
| shapes/Jz | button |  |  |  |
| shapes/L | button |  |  |  |
| shapes/R | button |  |  |  |
| shapes/a | button |  |  |  |
| shapes/add brush | toggle button |  |  |  |
| shapes/add circle | toggle button |  |  |  |
| shapes/add ellipse | toggle button |  |  |  |
| shapes/add gradient | toggle button |  |  |  |
| shapes/add path | toggle button |  |  |  |
| shapes/g | button |  |  |  |
| shapes/h | button |  |  |  |
| shapes/hz | button |  |  |  |
| tools/display mask | toggle button |  |  |  |
| tools/edit on canvas | toggle button |  |  |  |
| tools/solo edit the selection | toggle button |  |  |  |
| tools/temporarily switch off blend mask | toggle button |  |  |  |
| tools/toggle blend order | toggle button |  |  |  |


### 3.3 Darkroom bottom toolbar and view settings

![darkroom toolbar](screenshots/dr_bottom_toolbar.png)

Left: quick access to presets, quick access to styles, second window. Right: color assessment (ctrl+b), raw overexposed indicator, clipping indicator, soft proofing (ctrl+s), gamut check (ctrl+g), guides overlay, mask panel/blend options, focus peaking (ctrl+shift+f). Right-click on most of them opens a settings popover:

![color assessment](screenshots/dr_tb_colorassess.png) ![raw overexposed](screenshots/dr_tb_rawoverexp.png) ![clipping](screenshots/dr_tb_clipping.png) ![soft proof](screenshots/dr_tb_softproof.png) ![guides](screenshots/dr_tb_guides.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blend mask panel | toggle button |  |  |  |
| change keyboard shortcut slider precision | command (shortcut/menu) |  |  |  |
| color assessment | toggle button |  |  |  |
| color assessment second preview | toggle button |  |  |  |
| color_assessment/total border width relative to screen | slider | 0 .. 50 % | 20 % |  |
| color_assessment/white border ratio | slider | 0 .. 100 % | 40 % |  |
| cycle modules | command |  |  |  |
| cycle overlay colors | command (shortcut/menu) |  |  |  |
| decrease brush hardness | command (shortcut/menu) |  |  |  |
| decrease brush opacity | command (shortcut/menu) |  |  |  |
| decrease brush size | command (shortcut/menu) |  |  |  |
| force pan / zoom / rotate with mouse | command |  |  |  |
| full preview | command |  |  |  |
| gamut check | toggle button |  |  |  |
| guide lines/contrast | slider | 0 .. 1 | 0.5 |  |
| guide lines/flip | combobox | none; horizontally; vertically; both | none |  |
| guide lines/overlay color | combobox | gray; red; green; yellow; cyan; magenta | gray |  |
| guide lines/toggle | toggle button |  |  |  |
| guide lines/type | combobox | none, grid, rules of thirds, metering, perspective, diagonal method, harmonious triangles, golden sections, golden spiral sections, golden spiral, golden mean (all guides) | rules of thirds |  |
| hide navigation thumbnail | command (shortcut/menu) |  |  |  |
| high quality processing | toggle button |  |  |  |
| histogram/color harmonies/analogous | toggle button |  |  |  |
| histogram/color harmonies/analogous complementary | toggle button |  |  |  |
| histogram/color harmonies/complementary | toggle button |  |  |  |
| histogram/color harmonies/dyad | toggle button |  |  |  |
| histogram/color harmonies/monochromatic | toggle button |  |  |  |
| histogram/color harmonies/split complementary | toggle button |  |  |  |
| histogram/color harmonies/square | toggle button |  |  |  |
| histogram/color harmonies/tetrad | toggle button |  |  |  |
| histogram/color harmonies/triad | toggle button |  |  |  |
| histogram/cycle color harmonies | command (shortcut/menu) |  |  |  |
| histogram/cycle vectorscope types | button |  |  |  |
| histogram/hide histogram | command (shortcut/menu) |  |  |  |
| histogram/modes/RGB parade | toggle button |  |  |  |
| histogram/modes/histogram | toggle button |  |  |  |
| histogram/modes/split | toggle button |  |  |  |
| histogram/modes/vectorscope | toggle button |  |  |  |
| histogram/modes/waveform | toggle button |  |  |  |
| histogram/switch histogram scale | button |  |  |  |
| histogram/switch scope orientation | button |  |  |  |
| histogram/switch vectorscope scale | button |  |  |  |
| histogram/toggle colors/blue | toggle button |  |  |  |
| histogram/toggle colors/green | toggle button |  |  |  |
| histogram/toggle colors/red | toggle button |  |  |  |
| image back | command (shortcut/menu) |  |  |  |
| image forward | command (shortcut/menu) |  |  |  |
| increase brush hardness | command (shortcut/menu) |  |  |  |
| increase brush opacity | command (shortcut/menu) |  |  |  |
| increase brush size | command (shortcut/menu) |  |  |  |
| move/horizontal | navigation |  |  |  |
| move/vertical | navigation |  |  |  |
| overexposed/clipping preview mode | combobox | full gamut; any RGB channel; luminance only; saturation only | full gamut |  |
| overexposed/color scheme | combobox | black & white; red & blue; purple & green | red & blue |  |
| overexposed/lower threshold | slider | -30 .. 0 EV | -12.69 EV |  |
| overexposed/toggle | toggle button |  |  |  |
| overexposed/upper threshold | slider | 0 .. 100 % | 99.99 % |  |
| profiles/black point compensation | checkbox |  |  |  |
| profiles/histogram profile | combobox | work profile, export profile, sRGB, Adobe RGB, ... | sRGB (web-safe) |  |
| profiles/softproof intent | combobox | perceptual, relative colorimetric, saturation, absolute colorimetric | perceptual |  |
| profiles/softproof profile | combobox | sRGB (web-safe), Adobe RGB, ..., ICC files | sRGB (web-safe) |  |
| quick access to presets | button |  |  |  |
| quick access to styles | button |  |  |  |
| raw overexposed/clipping threshold | slider | 0 .. 2 | 1.0 |  |
| raw overexposed/color scheme | combobox | red, green, blue, black | red |  |
| raw overexposed/mode | combobox | mark with CFA color, mark with solid color, false color | mark with CFA color |  |
| raw overexposed/toggle | toggle button |  |  |  |
| redo | command (shortcut/menu) |  |  |  |
| search modules | text entry |  |  |  |
| second window | toggle button |  |  |  |
| show drawn masks | command (shortcut/menu) |  |  |  |
| softproof | toggle button |  |  |  |
| synchronize selection | command (shortcut/menu) |  |  |  |
| toggle pinned state in second window | command (shortcut/menu) |  |  |  |
| undo | command (shortcut/menu) |  |  |  |
| zoom | combobox | small, fit, fill, 50%, 100%, 200%, 400%, 800%, 1600% | fit |  |
| zoom close-up | command (shortcut/menu) |  |  |  |
| zoom in | command (shortcut/menu) |  |  |  |
| zoom out | command (shortcut/menu) |  |  |  |


Additional popover items without own action: soft proof popover has *second preview window color assessment*, *display profile*, *preview display profile* (second window), *display intent*; guides popover has *horizontal lines*, *vertical lines*, *subdivisions* (grid guide) and per-module "show guides" toggles (crop, rotate and perspective, framing, liquify...).

### 3.4 Darkroom left panel

![navigation zoom](screenshots/dr_navigation_zoom.png)

### navigation

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| zoom (dropdown under the thumbnail) | combobox | small, fit, fill, 50%, 100%, 200%, 400%, 800%, 1600% | fit |  |
| thumbnail | click/drag | pan the main view |  |  |



### snapshots

Take snapshot, list of snapshots (click to show split view; the split line can be dragged and rotated), rename by ctrl+click, side-by-side toggle, restore history from a snapshot (button on the row).

![dr_lib_snapshots](screenshots/dr_lib_snapshots.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| side-by-side | toggle button |  |  |  |
| take snapshot | button |  |  |  |
| toggle last snapshot | command (shortcut/menu) |  |  |  |



### history

List of history items (click to go back), each with module/instance name, enabled state, multi-instance marker and a mask indicator; *compress history stack*, *create style from history* (opens the style dialog), *reset parameters* button (circle icon) and *commit to history* toggle. Ctrl+click compress = truncate above selected.

![dr_lib_history](screenshots/dr_lib_history.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| commit to history | toggle button |  |  |  |
| compress history stack | button |  |  |  |
| create style from history | button |  |  |  |



### duplicate manager

One row per version (thumbnail, version name editable, preview by press-hold, delete); buttons: create a virgin duplicate (+), duplicate with history.

![dr_lib_duplicate](screenshots/dr_lib_duplicate.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| duplicate | command (shortcut/menu) |  |  |  |
| original | command (shortcut/menu) |  |  |  |



### color picker (global)

Point or area picker (picker icon; right-click for area), live sample swatch and values, *add sample* (+) to a list of live samples (each lockable, deletable), *display samples on image/vectorscope*, *restrict scope to selection*.

![dr_lib_colorpicker](screenshots/dr_lib_colorpicker.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| add sample | button |  |  |  |
| color mode | combobox | RGB, Lab, LCh, HSL, HSV, Hex, none | RGB |  |
| display samples | toggle button |  |  |  |
| pick color | color picker |  |  |  |
| restrict scope | toggle button |  |  |  |
| statistic | combobox | mean, min, max | mean |  |



### tagging (darkroom)

Same module as in lighttable (2.4).

![dr_lib_tagging](screenshots/dr_lib_tagging.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| attach | button |  |  |  |
| clear entry | button |  |  |  |
| detach | button |  |  |  |
| export... | button |  |  |  |
| import... | button |  |  |  |
| new | button |  |  |  |
| redo last tag | command (shortcut/menu) |  |  |  |
| tag | command (shortcut/menu) |  |  |  |
| toggle/dttags | toggle button |  |  |  |
| toggle/hide | toggle button |  |  |  |
| toggle/sort | toggle button |  |  |  |
| toggle/suggestion | toggle button |  |  |  |
| toggle/tree | toggle button |  |  |  |



### image information (darkroom)

Same as lighttable.

![dr_lib_metadata_view](screenshots/dr_lib_metadata_view.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| jump to film roll | command (shortcut/menu) |  |  |  |



### export (darkroom)

Same module as lighttable 2.4, exports the current image.

![dr_lib_export](screenshots/dr_lib_export.png)



### 3.5 Scopes (top of right panel)

![scopes](screenshots/dr_scopes.png)

Histogram / waveform / RGB parade / vectorscope with buttons on hover: mode cycle, linear/log scale, waveform orientation, vectorscope type (u*v* / AzBz / RYB), color harmony guides (monochromatic, analogous, analogous complementary, complementary, split complementary, dyad, triad, tetrad, square; with rotation and width), red/green/blue channel toggles. Dragging in the histogram changes exposure/black level (exposure module). Actions are listed under `views/darkroom/histogram/...` in 3.3.

### 3.6 Filmstrip

### filmstrip

Strip of the current collection under the image; click to change image, ctrl/shift-click to select, rating/color label shortcuts apply to hovered image, drag and drop for custom sort.

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| auto-scroll to selected image | command (shortcut/menu) |  |  |  |
| center on selected image | command (shortcut/menu) |  |  |  |
| pin in second window | command (shortcut/menu) |  |  |  |



### 3.7 Module order

### module order

Shows the current pipeline order name (v5.0 RAW, v5.0 JPEG, v3.0, legacy, custom) at the bottom right of the darkroom; presets: v3.0 for RAW, v3.0 for JPEG/non-RAW, legacy, v5.0 RAW, v5.0 JPEG. Ctrl+shift+drag of a module header moves it in the pipe.

Built-in presets: preset/legacy, preset/v3.0 for JPEG@<non-RAW input, preset/v3.0 for RAW input, preset/v5.0 for JPEG@<non-RAW input, preset/v5.0 for RAW input



---

## 4. Processing modules

One section per module: screenshot of the expanded module (default settings on `mire1.cr2` or the JPEG; modules that only work on raw show "not applicable" in the screenshot when the image does not need them), then every control. Hidden (internal) modules are listed at the end.

Module index (90 visible + deprecated): [AgX](#agx) · [astrophoto denoise](#astrophoto-denoise) · [base curve](#base-curve) · [bloom](#bloom) · [blurs](#blurs) · [censorize](#censorize) · [chromatic aberrations](#chromatic-aberrations) · [color balance](#color-balance) · [color balance rgb](#color-balance-rgb) · [color calibration](#color-calibration) · [color contrast](#color-contrast) · [color correction](#color-correction) · [color equalizer](#color-equalizer) · [color harmonizer](#color-harmonizer) · [color look up table](#color-look-up-table) · [color mapping](#color-mapping) · [color reconstruction](#color-reconstruction) · [color zones](#color-zones) · [colorize](#colorize) · [composite](#composite) · [contrast & texture](#contrast--texture) · [contrast equalizer](#contrast-equalizer) · [crop](#crop) · [defringe](#defringe) · [demosaic](#demosaic) · [denoise (profiled)](#denoise-profiled) · [diffuse or sharpen](#diffuse-or-sharpen) · [dither or posterize](#dither-or-posterize) · [enlarge canvas](#enlarge-canvas) · [exposure](#exposure) · [external raster masks](#external-raster-masks) · [filmic rgb](#filmic-rgb) · [framing](#framing) · [graduated density](#graduated-density) · [grain](#grain) · [haze removal](#haze-removal) · [highlight reconstruction](#highlight-reconstruction) · [highpass](#highpass) · [hot pixels](#hot-pixels) · [input color profile](#input-color-profile) · [lens correction](#lens-correction) · [liquify](#liquify) · [local contrast](#local-contrast) · [lowlight vision](#lowlight-vision) · [lowpass](#lowpass) · [LUT 3D](#lut-3d) · [monochrome](#monochrome) · [negadoctor](#negadoctor) · [orientation](#orientation) · [output color profile](#output-color-profile) · [raw black/white point](#raw-blackwhite-point) · [raw chromatic aberrations](#raw-chromatic-aberrations) · [raw denoise](#raw-denoise) · [retouch](#retouch) · [rgb curve](#rgb-curve) · [rgb levels](#rgb-levels) · [rgb primaries](#rgb-primaries) · [rotate and perspective](#rotate-and-perspective) · [saturation curve](#saturation-curve) · [scale pixels](#scale-pixels) · [shadows and highlights](#shadows-and-highlights) · [sharpen](#sharpen) · [sigmoid](#sigmoid) · [soften](#soften) · [spektrafilm](#spektrafilm) · [split-toning](#split-toning) · [surface blur](#surface-blur) · [tone curve](#tone-curve) · [tone equalizer](#tone-equalizer) · [unbreak input profile](#unbreak-input-profile) · [velvia](#velvia) · [vignetting](#vignetting) · [watermark](#watermark) · [white balance](#white-balance) · [basic adjustments](#basic-adjustments-deprecated) (deprecated) · [channel mixer](#channel-mixer-deprecated) (deprecated) · [color transfer](#color-transfer-deprecated) (deprecated) · [contrast brightness saturation](#contrast-brightness-saturation-deprecated) (deprecated) · [crop and rotate](#crop-and-rotate-deprecated) (deprecated) · [fill light](#fill-light-deprecated) (deprecated) · [filmic](#filmic-deprecated) (deprecated) · [global tonemap](#global-tonemap-deprecated) (deprecated) · [invert](#invert-deprecated) (deprecated) · [legacy equalizer](#legacy-equalizer-deprecated) (deprecated) · [levels](#levels-deprecated) (deprecated) · [old local contrast](#old-local-contrast-deprecated) (deprecated) · [spot removal](#spot-removal-deprecated) (deprecated) · [tone mapping](#tone-mapping-deprecated) (deprecated) · [vibrance](#vibrance-deprecated) (deprecated) · [zone system](#zone-system-deprecated) (deprecated)

### AgX

internal name `agx`; source `src/iop/agx.c`; default groups: tone, technical; search aliases: tone mapping, view transform, display transform

> applies a tone mapping curve.  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: non-linear, RGB; output: linear, RGB, display-referred

![AgX](screenshots/iop_agx.png)

Tabs: settings, curve

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| base primaries | combobox | export profile; working profile; Rec2020; Display P3; Adobe RGB (compatible); sRGB | Rec2020 |  |
| black relative exposure | slider | -20 .. -0.1 | -10 |  |
| blue attenuation | slider | 0 .. 0.99 | 0 |  |
| blue purity boost | slider | 0 .. 0.99 | 0 |  |
| blue reverse rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| blue rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| curve/HDR purity | slider | 0 .. 1 | 0.5 |  |
| curve/contrast | slider | 0.1 .. 10 | 3.0 |  |
| curve/curve y gamma | slider | 0.01 .. 100 | 2.2 |  |
| curve/follow output peak | checkbox | on / off | on |  |
| curve/graph | graph / curve editor |  |  |  |
| curve/keep the pivot on the diagonal | checkbox | on / off | off |  |
| curve/pivot relative exposure | slider | 0 .. 1 | 0.606060606061 |  |
| curve/pivot target output | slider | 0 .. 1 | 0.18 |  |
| curve/shoulder power | slider | 0 .. 10 | 3.3 |  |
| curve/shoulder start | slider | 0 .. 1 | 0 |  |
| curve/target black | slider | 0 .. 0.15 | 0 |  |
| curve/target white | slider | 0.2 .. 1 | 1 |  |
| curve/toe power | slider | 0 .. 10 | 1.5 |  |
| curve/toe start | slider | 0 .. 1 | 0 |  |
| disable adjustments | checkbox | on / off | off |  |
| dynamic range scaling | slider | -0.5 .. 2 | 0.1 |  |
| exposure range/auto tune levels | color picker |  |  |  |
| exposure range/read exposure | button |  |  |  |
| green attenuation | slider | 0 .. 0.99 | 0 |  |
| green purity boost | slider | 0 .. 0.99 | 0 |  |
| green reverse rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| green rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| look/brightness | slider | 0 .. 100 | 1 |  |
| look/lift | slider | -1 .. 1 | 0 |  |
| look/preserve hue | slider | 0 .. 1 | 0.6 |  |
| look/saturation | slider | 0 .. 10 | 1 |  |
| look/slope | slider | 0 .. 10 | 1 |  |
| master purity boost | slider | 0 .. 2 | 1 |  |
| master rotation reversal | slider | 0 .. 2 | 1 |  |
| page | notebook tabs |  |  |  |
| red attenuation | slider | 0 .. 0.99 | 0 |  |
| red purity boost | slider | 0 .. 0.99 | 0 |  |
| red reverse rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| red rotation | slider | -0.5236 .. 0.5236 | 0 |  |
| reset primaries | button |  |  |  |
| reverse all | checkbox | on / off | off |  |
| reverse pre-mapping primaries | button |  |  |  |
| white relative exposure | slider | 0.1 .. 20 | 6.5 |  |

Built-in presets: blender-like|base, blender-like|punchy, sigmoid-like|default, sigmoid-like|smooth, smooth, unmodified base primaries

### astrophoto denoise

internal name `nlmeans`; source `src/iop/nlmeans.c`; default groups: correct, technical; search aliases: denoise (non-local means)

> apply a poisson noise removal  
> purpose: corrective; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![astrophoto denoise](screenshots/iop_nlmeans.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| chroma | slider | 0.0 .. 1.0 | 1.0 |  |
| luma | slider | 0.0 .. 1.0 | 0.5 |  |
| patch size | slider | 0.0 .. 10.0 | 2.0 |  |
| strength | slider | 0.0 .. 100000.0 | 50.0 |  |

### base curve

internal name `basecurve`; source `src/iop/basecurve.c`; default groups: base, technical

> apply a view transform based on personal or camera maker look,  
> purpose: corrective; input: linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![base curve](screenshots/iop_basecurve.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| curve | graph / curve editor |  |  |  |
| exposure bias | slider |  |  |  |
| exposure shift | slider |  |  |  |
| fusion | combobox |  |  |  |
| preserve colors | combobox |  |  |  |
| scale for graph | slider | 0.0 .. 40.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`x`, `y`, `basecurve`, `basecurve_nodes`, `basecurve_type`, `exposure_fusion`, `exposure_stops`
</details>

Built-in presets: Canon EOS 5D Mark II, Canon EOS 6D, Fujifilm X100S, Fujifilm X100T, NIKON D7500, Nikon D5100, Nikon D7000, Nikon D7200, Nikon D750, Nikon D800, Nikon D90, Olympus OM-D E-M10 II, Pentax K-5, Sony DSC-RX100M2, canon eos like, canon eos like alternate, cubic spline, fujifilm like, kodak easyshare like, konica minolta like, leica like, neutral, nikon like, nikon like alternate, nokia like, olympus like, olympus like alternate, panasonic like, pentax like, ricoh like, samsung like, sony alpha like

### bloom

internal name `bloom`; source `src/iop/bloom.c`; default groups: effect, effects

> apply Orton effect for a dreamy ethereal look  
> purpose: creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![bloom](screenshots/iop_bloom.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| size | slider | 0.0 .. 100.0 | 20.0 |  |
| strength | slider | 0.0 .. 100.0 | 25.0 |  |
| threshold | slider | 0.0 .. 100.0 | 90.0 |  |

### blurs

internal name `blurs`; source `src/iop/blurs.c`; default groups: effects, effect; search aliases: blur, lens, motion

> simulate physically-accurate lens and motion blurs  
> purpose: creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![blurs](screenshots/iop_blurs.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blur radius | slider | 4 .. 256 | 8 |  |
| blur type | combobox | lens; motion; gaussian | lens |  |
| concavity | slider | 1 .. 9 | 1 |  |
| curvature | slider | -2 .. 2 | 0 |  |
| diaphragm blades | slider | 3 .. 11 | 5 |  |
| direction | slider | -M_PI_F .. M_PI_F | 0 |  |
| linearity | slider | 0 .. 1 | 1 |  |
| offset | slider | -1 .. 1 | 0 |  |
| rotation | slider | -M_PI_2 .. M_PI_2 | 0 |  |

### censorize

internal name `censorize`; source `src/iop/censorize.c`; default groups: effect, effects

> censorize license plates and body parts for privacy  
> purpose: creative; input: linear or non-linear, RGB, scene-referred; process: frequential, RGB; output: special, RGB, scene-referred

![censorize](screenshots/iop_censorize.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| input blur radius | slider | 0.0 .. 500.0 | 0.0 |  |
| noise level | slider | 0.0 .. 1.0 | 0.0 |  |
| output blur radius | slider | 0.0 .. 500.0 | 0.0 |  |
| pixelization radius | slider | 0.0 .. 500.0 | 0.0 |  |

### chromatic aberrations

internal name `cacorrectrgb`; source `src/iop/cacorrectrgb.c`; default groups: correct, technical

> correct chromatic aberrations  
> purpose: corrective; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![chromatic aberrations](screenshots/iop_cacorrectrgb.png)

Section headings: advanced parameters

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| correction mode | combobox | standard; darken only; brighten only | standard |  |
| guide | combobox | red; green; blue | green |  |
| radius | slider | 1 .. 500 | 5 |  |
| strength | slider | 0 .. 4 | 0.5 |  |
| very large chromatic aberration | checkbox | on / off | off |  |

### color balance

internal name `colorbalance`; source `src/iop/colorbalance.c`; default groups: color, grading; search aliases: lift gamma gain, cdl, color grading, contrast, saturation, hue

> shift colors selectively by luminance range  
> purpose: corrective or creative; input: linear, Lab, scene-referred; process: non-linear, RGB; output: non-linear, Lab, scene-referred

![color balance](screenshots/iop_colorbalance.png)

Section headings: master, auto optimizers

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| color control sliders | combobox | HSL; RGBL; both |  |  |
| contrast | slider | 0.01 .. 1.99 | 1.0 |  |
| contrast fulcrum | slider | 0.1 .. 100.0 | 18.0 |  |
| highlights/blue | slider |  |  |  |
| highlights/factor | slider |  |  |  |
| highlights/green | slider |  |  |  |
| highlights/hue | slider |  |  |  |
| highlights/red | slider |  |  |  |
| highlights/saturation | slider | 0.0 .. 2.0 | 1.0 |  |
| input saturation | slider | 0.0 .. 2.0 | 1.0 |  |
| mid-tones/blue | slider |  |  |  |
| mid-tones/factor | slider |  |  |  |
| mid-tones/green | slider |  |  |  |
| mid-tones/hue | slider |  |  |  |
| mid-tones/red | slider |  |  |  |
| mid-tones/saturation | slider | 0.0 .. 2.0 | 1.0 |  |
| mode | combobox | lift, gamma, gain (ProPhoto RGB); slope, offset, power (ProPhoto RGB); lift, gamma, gain (sRGB) | slope, offset, power (ProPhoto RGB) |  |
| neutralize colors | combobox |  |  |  |
| optimize luma | combobox |  |  |  |
| output saturation | slider | 0.0 .. 2.0 | 1.0 |  |
| shadows/blue | slider |  |  |  |
| shadows/factor | slider |  |  |  |
| shadows/green | slider |  |  |  |
| shadows/hue | slider |  |  |  |
| shadows/red | slider |  |  |  |
| shadows/saturation | slider | 0.0 .. 2.0 | 1.0 |  |

Built-in presets: generic film, similar to Kodachrome, similar to Kodak Ektar, similar to Kodak Portra, split-toning teal-orange (1st instance), split-toning teal-orange (2nd instance)

### color balance rgb

internal name `colorbalancergb`; source `src/iop/colorbalancergb.c`; default groups: color, grading; search aliases: offset power slope, cdl, color grading, contrast, chroma_highlights, hue, vibrance, saturation

> color grading tools using alpha masks to separate  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: non-linear, RGB; output: non-linear, RGB, scene-referred

![color balance rgb](screenshots/iop_colorbalancergb.png)

Tabs: master, 4 ways, masks

Section headings: linear chroma grading, perceptual saturation grading, perceptual brilliance grading, global offset, shadows lift, highlights gain, power, luminance ranges, threshold, mask preview settings

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| brilliance/highlights | slider | -1.0 .. 1.0 | 0.0 |  |
| brilliance/mid-tones | slider | -1.0 .. 1.0 | 0.0 |  |
| brilliance/shadows | slider | -1.0 .. 1.0 | 0.0 |  |
| checkerboard size | slider | 2 .. 32 | 8 |  |
| chroma/highlights | slider | -1.0 .. 1.0 | 0.0 |  |
| chroma/mid-tones | slider | -1.0 .. 1.0 | 0.0 |  |
| chroma/shadows | slider | -1.0 .. 1.0 | 0.0 |  |
| contrast | slider | -1.0 .. 1.0 | 0 |  |
| contrast gray fulcrum | slider | 0.0 .. 1.0 | 0.1845 |  |
| gain/chroma | slider | 0.0 .. 1.0 | 0.0 |  |
| gain/hue | slider | 0.0 .. 360.0 | 0.0 |  |
| gain/luminance | slider | -1.0 .. 1.0 | 0.0 |  |
| global brilliance | slider | -1.0 .. 1.0 | 0.0 |  |
| global chroma | slider | -1.0 .. 1.0 | 0.0 |  |
| global saturation | slider | -1.0 .. 1.0 | 0.0 |  |
| global vibrance | slider | -1.0 .. 1.0 | 0 |  |
| graph | graph / curve editor |  |  |  |
| highlights fall-off | slider | 0.0 .. 3.0 | 1.0 |  |
| hue shift | slider | -180 .. 180 | 0.0 |  |
| lift/chroma | slider | 0.0 .. 1.0 | 0.0 |  |
| lift/hue | slider | 0.0 .. 360.0 | 0.0 |  |
| lift/luminance | slider | -1.0 .. 1.0 | 0.0 |  |
| mask middle-gray fulcrum | slider | 0.0 .. 1.0 | 0.1845 |  |
| offset/chroma | slider | 0.0 .. 1.0 | 0.0 |  |
| offset/hue | slider | 0.0 .. 360.0 | 0.0 |  |
| offset/luminance | slider | -1.0 .. 1.0 | 0.0 |  |
| page | notebook tabs |  |  |  |
| power/chroma | slider | 0.0 .. 1.0 | 0.0 |  |
| power/hue | slider | 0.0 .. 360.0 | 0.0 |  |
| power/luminance | slider | -1.0 .. 1.0 | 0.0 |  |
| saturation/highlights | slider | -1.0 .. 1.0 | 0.0 |  |
| saturation/mid-tones | slider | -1.0 .. 1.0 | 0.0 |  |
| saturation/shadows | slider | -1.0 .. 1.0 | 0.0 |  |
| saturation formula | combobox | JzAzBz (2021); darktable UCS (2022) | 1 |  |
| shadows fall-off | slider | 0.0 .. 3.0 | 1.0 |  |
| white fulcrum | slider | -16.0 .. 16.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`midtones_Y`, `midtones_C`, `midtones_H`, `highlights_Y`, `highlights_C`, `highlights_H`, `global_Y`, `global_C`, `global_H`, `saturation_midtones`, `brilliance_midtones`
</details>

Built-in presets: basic colorfulness | legacy, basic colorfulness | natural skin, basic colorfulness | standard, basic colorfulness | vibrant colors

### color calibration

internal name `channelmixerrgb`; source `src/iop/channelmixerrgb.c`; default groups: color; search aliases: channel mixer, white balance, monochrome

> perform color space corrections  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: linear, RGB or XYZ; output: linear, RGB, scene-referred

![color calibration](screenshots/iop_channelmixerrgb.png)

Tabs: CAT

Section headings: input, target

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| F source | combobox | F1 (Daylight 6430 K) – medium CRI; F2 (Cool White 4230 K) – medium CRI; F3 (White 3450 K) – medium CRI; F4 (Warm White 2940 K) – medium CRI; F5 (Daylight 6350 K) – medium CRI; F6 (Lite White 4150 K) – medium CRI; F7 (D65 simulator 6500 K) – high CRI; F8 (D50 simulator 5000 K) – high CRI; F9 (Cool White Deluxe 4150 K) – high CRI; F10 (Tuned RGB 5000 K) – low CRI; F11 (Tuned RGB 4000 K) – low CRI; F12 (Tuned RGB 3000 K) – low CRI | F3 (White 3450 K) – medium CRI |  |
| LED source | combobox | B1 (Blue 2733 K); B2 (Blue 2998 K); B3 (Blue 4103 K); B4 (Blue 5109 K); B5 (Blue 6598 K); BH1 (Blue-Red hybrid 2851 K); RGB1 (RGB 2840 K); V1 (Violet 2724 K); V2 (Violet 4070 K) | B5 (Blue 6598 K) |  |
| adaptation | combobox | linear Bradford (ICC v4); CAT16 (CIECAM16); non-linear Bradford; XYZ; none (bypass) | CAT16 (CIECAM16) |  |
| blue/input B | slider |  |  |  |
| blue/input G | slider |  |  |  |
| blue/input R | slider |  |  |  |
| blue/normalize channels | checkbox |  |  |  |
| brightness/input B | slider |  |  |  |
| brightness/input G | slider |  |  |  |
| brightness/input R | slider |  |  |  |
| brightness/normalize channels | checkbox |  |  |  |
| calibrate/accept | button |  |  |  |
| calibrate/chart | combobox | Xrite ColorChecker 24 pre-2014; Xrite/Calibrite ColorChecker 24 post-2014; Datacolor SpyderCheckr 24; Datacolor SpyderCheckr 48; Datacolor SpyderCheckr Photo |  |  |
| calibrate/optimize for | combobox | none; neutral colors; saturated colors; skin and soil colors; foliage colors; sky and water colors; average delta E; maximum delta E |  |  |
| calibrate/patch scale | slider | 0 .. 1 | 0.5 |  |
| calibrate/recompute | button |  |  |  |
| calibrate/validate | button |  |  |  |
| chroma | slider | 0 .. CHROMA_MAX | 0 |  |
| clip negative RGB from gamut | checkbox | on / off | on |  |
| colorfulness/input B | slider |  |  |  |
| colorfulness/input G | slider |  |  |  |
| colorfulness/input R | slider |  |  |  |
| colorfulness/normalize channels | checkbox |  |  |  |
| gamut compression | slider | 0.0 .. 12.0 | 1.0 |  |
| gray/input B | slider |  |  |  |
| gray/input G | slider |  |  |  |
| gray/input R | slider |  |  |  |
| gray/normalize channels | checkbox |  |  |  |
| green/input B | slider |  |  |  |
| green/input G | slider |  |  |  |
| green/input R | slider |  |  |  |
| green/normalize channels | checkbox |  |  |  |
| hue | slider | 0 .. HUE_MAX | 0 |  |
| illuminant | combobox | same as pipeline (D50); A (incandescent); D (daylight); E (equi-energy); F (fluorescent); LED (LED light); Planckian (black body); custom; as shot in camera; from the white balance module | D (daylight) |  |
| mapping/area mode | combobox | correction; measure |  |  |
| mapping/chroma | slider | 0 .. CHROMA_MAX | 0 |  |
| mapping/hue | slider | 0 .. HUE_MAX | 0 |  |
| mapping/lightness | slider | -2.0 .. 2.0 |  |  |
| mapping/take channel mixing into account | checkbox |  |  |  |
| page | notebook tabs |  |  |  |
| picker | color picker |  |  |  |
| red/input B | slider |  |  |  |
| red/input G | slider |  |  |  |
| red/input R | slider |  |  |  |
| red/normalize channels | checkbox |  |  |  |
| saturation algorithm | combobox | version 1 (2020); version 2 (2021); version 3 (Apr 2021) | version 3 (Apr 2021) |  |
| temperature | slider | TEMP_MIN .. TEMP_MAX | 5003 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`red`, `green`, `blue`, `saturation`, `grey`, `checker_box_set`, `checker_box`
</details>

Built-in presets: basic channel mixer, channel swap | swap G and B, channel swap | swap G and R, channel swap | swap R and B, monochrome | Fuji Acros 100, monochrome | ILFORD DELTA 100, monochrome | ILFORD DELTA 400 - 3200, monochrome | ILFORD FP4+, monochrome | ILFORD HP5+, monochrome | luminance-based, scene-referred default

### color contrast

internal name `colorcontrast`; source `src/iop/colorcontrast.c`; default groups: color, grading; search aliases: saturation

> increase saturation and separation between  
> purpose: creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![color contrast](screenshots/iop_colorcontrast.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue-yellow contrast | slider | 0.0 .. 5.0 | 1.0 |  |
| green-magenta contrast | slider | 0.0 .. 5.0 | 1.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`a_offset`, `b_offset`, `unbound`
</details>

### color correction

internal name `colorcorrection`; source `src/iop/colorcorrection.c`; default groups: color, grading

> correct white balance selectively for blacks and whites  
> purpose: corrective or creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![color correction](screenshots/iop_colorcorrection.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| grid | graph / curve editor |  |  |  |
| saturation | slider | -3.0 .. 3.0 | 1.0 |  |

Built-in presets: cooling filter, warm tone, warming filter

### color equalizer

internal name `colorequal`; source `src/iop/colorequal.c`; default groups: color; search aliases: color zones, hsl

> change saturation, hue and brightness  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: quasi-linear, RGB; output: quasi-linear, RGB, scene-referred

![color equalizer](screenshots/iop_colorequal.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| brightness/blue | slider | 0 .. 2 | 1.0 |  |
| brightness/cyan | slider | 0 .. 2 | 1.0 |  |
| brightness/green | slider | 0 .. 2 | 1.0 |  |
| brightness/lavender | slider | 0 .. 2 | 1.0 |  |
| brightness/magenta | slider | 0 .. 2 | 1.0 |  |
| brightness/orange | slider | 0 .. 2 | 1.0 |  |
| brightness/red | slider | 0 .. 2 | 1.0 |  |
| brightness/yellow | slider | 0 .. 2 | 1.0 |  |
| contrast | slider | -1.0 .. 1.0 | 0.0 |  |
| effect radius | slider | 1.0 .. 128 | 1.0 |  |
| graph | graph / curve editor |  |  |  |
| hue/blue | slider | -180 .. 180 | 0.0 |  |
| hue/cyan | slider | -180 .. 180 | 0.0 |  |
| hue/green | slider | -180 .. 180 | 0.0 |  |
| hue/lavender | slider | -180 .. 180 | 0.0 |  |
| hue/magenta | slider | -180 .. 180 | 0.0 |  |
| hue/orange | slider | -180 .. 180 | 0.0 |  |
| hue/red | slider | -180 .. 180 | 0.0 |  |
| hue/yellow | slider | -180 .. 180 | 0.0 |  |
| hue analysis radius | slider | 1.0 .. 10.0 | 1.5 |  |
| hue curve | slider | 0.05 .. 2.0 | 1.0 |  |
| node placement | slider | -23 .. 23 | 0.0 |  |
| page | notebook tabs |  |  |  |
| saturation/blue | slider | 0 .. 2 | 1.0 |  |
| saturation/cyan | slider | 0 .. 2 | 1.0 |  |
| saturation/green | slider | 0 .. 2 | 1.0 |  |
| saturation/lavender | slider | 0 .. 2 | 1.0 |  |
| saturation/magenta | slider | 0 .. 2 | 1.0 |  |
| saturation/orange | slider | 0 .. 2 | 1.0 |  |
| saturation/red | slider | 0 .. 2 | 1.0 |  |
| saturation/yellow | slider | 0 .. 2 | 1.0 |  |
| saturation threshold | slider | 0.0 .. 0.3 | 0.1 |  |
| sliders | graph / curve editor |  |  |  |
| use guided filter | checkbox | on / off | on |  |
| white level | slider | -2.0 .. 16.0 | 1.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`bright_red`, `bright_orange`, `bright_yellow`, `bright_green`, `bright_cyan`, `bright_blue`, `bright_lavender`, `bright_magenta`
</details>

Built-in presets: Kodachrome 64 like, Kodak Portra 400 like, bleach bypass, teal & orange

### color harmonizer

internal name `colorharmonizer`; source `src/iop/colorharmonizer.c`; default groups: color

> harmonize colors toward a selected palette in perceptual space  
> purpose: creative color grading; input: linear, RGB, scene-referred; process: darktable UCS / JCH (perceptual); output: linear, RGB, scene-referred

![color harmonizer](screenshots/iop_colorharmonizer.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| anchor hue | slider | 0.0 .. 1.0 | 0.1 |  |
| harmony rule | combobox | monochromatic; analogous; analogous complementary; complementary; split complementary; dyad; triad; tetrad; square; custom | complementary |  |
| hue 1 | slider |  |  |  |
| hue 2 | slider |  |  |  |
| hue 3 | slider |  |  |  |
| hue 4 | slider |  |  |  |
| neutral color protection | slider | 0.0 .. 1.0 | 0.5 |  |
| nodes | slider | 2 .. 4 | 4 |  |
| pull strength | slider | 0.0 .. 1.0 | 0.0 |  |
| pull width | slider | 0.25 .. 4.0 | 1.0 |  |
| smoothing | slider | 0.0 .. 2.0 | 0.0 |  |
| vectorscope two-way sync | checkbox |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`custom_hue`, `node_saturation`
</details>

### color look up table

internal name `colorchecker`; source `src/iop/colorchecker.c`; default groups: color, technical; search aliases: profile, lut, color grading

> perform color space corrections and apply looks  
> purpose: corrective or creative; input: linear or non-linear, Lab, display-referred; process: defined by profile, Lab; output: linear or non-linear, Lab, display-referred

![color look up table](screenshots/iop_colorchecker.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue-yellow offset | slider | -256.0 .. 256.0 | 0.0 |  |
| green-magenta offset | slider | -256.0 .. 256.0 | 0.0 |  |
| lightness | slider | -100.0 .. 200.0 | 0.0 |  |
| patch | combobox |  |  |  |
| saturation | slider | -128.0 .. 128.0 | 0.0 |  |
| target color | combobox | relative; absolute |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`source_L`, `source_a`, `source_b`, `target_L`, `target_a`, `target_b`, `num_patches`
</details>

Built-in presets: Fuji Astia emulation, Fuji Classic Chrome emulation, Fuji Monochrome emulation, Fuji Provia emulation, Fuji Velvia emulation, Helmholtz@<Kohlrausch monochrome, expanded color checker, it8 skin tones

### color mapping

internal name `colormapping`; source `src/iop/colormapping.c`; default groups: effect, effects

> transfer a color palette and tonal repartition  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![color mapping](screenshots/iop_colormapping.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| acquire as source | button |  |  |  |
| acquire as target | button |  |  |  |
| color dominance | slider | 0.0 .. 100.0 | 100.0 |  |
| histogram equalization | slider | 0.0 .. 100.0 | 50.0 |  |
| number of clusters | slider | 1 .. 5 | 1 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`hist`, `mean`, `var`, `weight`, `flag`, `source_ihist`, `source_mean`, `source_var`, `source_weight`, `target_hist`, `target_mean`, `target_var`, `target_weight`
</details>

### color reconstruction

internal name `colorreconstruct`; source `src/iop/colorreconstruction.c`; default groups: base, technical

> recover clipped highlights by propagating surrounding colors  
> purpose: corrective; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![color reconstruction](screenshots/iop_colorreconstruct.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| hue | slider | 0.0 .. 1.0 | 0.66 |  |
| precedence | combobox | none; saturated colors; hue | 0 |  |
| range extent | slider | 0.0 .. 50.0 | 10.0 |  |
| spatial extent | slider | 0.0 .. 1000.0 | 400.0 |  |
| threshold | slider | 50.0 .. 150.0 | 100.0 |  |

### color zones

internal name `colorzones`; source `src/iop/colorzones.c`; default groups: color, grading

> selectively shift hues, chroma and lightness of pixels  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![color zones](screenshots/iop_colorzones.png)

Tabs: lightness, chroma, hue

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| channel | channel tabs | lightness; chroma; hue | hue |  |
| edit by area | checkbox |  |  |  |
| graph | graph / curve editor |  |  |  |
| interpolation method | combobox |  |  |  |
| mix | slider | -200.0 .. 200.0 | 0.0 |  |
| pickers/create curve | color picker |  |  |  |
| pickers/show color | color picker |  |  |  |
| process mode | combobox | smooth; strong | smooth |  |
| select by | combobox | lightness; chroma; hue | hue |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`x`, `y`, `curve`, `curve_num_nodes`, `curve_type`, `splines_version`
</details>

Built-in presets: B&W: film, B&W: with red, B&W: with skin tones, HSL base setting, natural skin tones, polarizing filter

### colorize

internal name `colorize`; source `src/iop/colorize.c`; default groups: effect, grading

> overlay a solid color on the image  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![colorize](screenshots/iop_colorize.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| hue | slider | 0.0 .. 1.0 | 0.0 |  |
| lightness | slider | 0.0 .. 100.0 | 50.0 |  |
| saturation | slider | 0.0 .. 1.0 | 0.5 |  |
| source mix | slider | 0.0 .. 100.0 | 50.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`version`
</details>

### composite

internal name `overlay`; source `src/iop/overlay.c`; default groups: effect, effects; search aliases: layer, stack, overlay

> combine the image with elements from another processed image  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![composite](screenshots/iop_overlay.png)

Section headings: placement

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| opacity | slider | 0.0 .. 100.0 | 100.0 |  |
| rotation | slider | -180.0 .. 180.0 | 0.0 |  |
| scale | slider | 1.0 .. 500.0 | 100.0 |  |
| scale marker reference | combobox | marker width; marker height | marker width |  |
| scale marker to | combobox | image width; image height; larger image border; smaller image border | larger image border |  |
| scale on | combobox | image; larger border; smaller border; height; advanced options | image |  |
| x offset | slider | -1.0 .. 1.0, | 0.0 |  |
| y offset | slider | -1.0 .. 1.0, | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`alignment`, `imgid`, `filename`, `compositing`, `dummy1`, `dummy2`
</details>

### contrast & texture

internal name `contrastntexture`; source `src/iop/contrastntexture.c`; default groups: effects; search aliases: local contrast, texture, clarity, detail enhancement, highlights and shadows

> enhance local contrast and handle highlights and shadows  
> purpose: creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![contrast & texture](screenshots/iop_contrastntexture.png)

Section headings: texture, contrast, filter settings

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| base detail level | slider | 1.0 .. 15.0 | 5.0 |  |
| coarse details | slider | -1.0 .. 5.0 | 0.0 |  |
| fine details | slider | -1.0 .. 5.0 | 0.0 |  |
| halo control | slider | -10.0 .. 10.0 | 0.0 |  |
| highlights | slider | -5.0 .. 5.0 | 0.0 |  |
| medium details | slider | -1.0 .. 5.0 | 0.0 |  |
| noise bias | slider | 0.0 .. 1.0 | 0.001 |  |
| shadows | slider | -5.0 .. 5.0 | 0.0 |  |

### contrast equalizer

internal name `atrous`; source `src/iop/atrous.c`; default groups: correct, effects; search aliases: sharpness, acutance, local contrast, clarity

> add or remove local contrast, sharpness, acutance  
> purpose: corrective and creative; input: linear, Lab, scene-referred; process: frequential, RGB; output: linear, Lab, scene-referred

![contrast equalizer](screenshots/iop_atrous.png)

Tabs: luma, chroma, edges

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| channel | channel tabs |  |  |  |
| graph | graph / curve editor |  |  |  |
| mix | slider | -2.0 .. 2.0 | 1.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`octaves`, `x`, `y`
</details>

Built-in presets: bloom, clarity, coarse, deblur | fine blur | strength 1, deblur | fine blur | strength 2, deblur | fine blur | strength 3, deblur | large blur | strength 1, deblur | large blur | strength 2, deblur | large blur | strength 3, deblur | medium blur | strength 1, deblur | medium blur | strength 2, deblur | medium blur | strength 3, denoise, denoise & sharpen, denoise chroma, sharpen

### crop

internal name `crop`; source `src/iop/crop.c`; default groups: base, technical; search aliases: reframe, distortion

> change the framing  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: geometric, RGB; output: linear, RGB, scene-referred

![crop](screenshots/iop_crop.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| aspect | combobox |  |  |  |
| bottom | slider | 0.0 .. 1.0 |  |  |
| left | slider | 0.0 .. 1.0 |  |  |
| right | slider | 0.0 .. 1.0 |  |  |
| top | slider | 0.0 .. 1.0 |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`ratio_n`, `ratio_d`
</details>

### defringe

internal name `defringe`; source `src/iop/defringe.c`; default groups: correct, technical; search aliases: chromatic aberrations

> attenuate chromatic aberration by desaturating edges  
> purpose: corrective; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![defringe](screenshots/iop_defringe.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| edge detection radius | slider | 0.5 .. 20.0 | 4.0 |  |
| operation mode | combobox | global average (fast); local average (slow); static threshold (fast) | global average (fast) |  |
| threshold | slider | 0.5 .. 128.0 | 20.0 |  |

### demosaic

internal name `demosaic`; source `src/iop/demosaic.c`; default groups: base, technical

> reconstruct full RGB pixels from a sensor color filter array reading  
> purpose: mandatory; input: linear, raw, scene-referred; process: linear, raw; output: linear, RGB, scene-referred

![demosaic](screenshots/iop_demosaic.png)

Section headings: capture sharpen controls

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| LMMSE refine | combobox | basic; median; 3x median; refine & medians; 2x refine + medians | median |  |
| color smoothing | combobox | disabled; once; twice; three times; four times; five times | disabled |  |
| contrast sensitivity | slider | 0.0 .. 1.0 | 0.4 |  |
| corner boost | slider | 0.0 .. 1.5 | 0.0 |  |
| dual threshold | slider | 0.0 .. 1.0 | 0.2 |  |
| edge threshold | slider | 0.0 .. 1.0 | 0.0 |  |
| enabled | checkbox | on / off | off |  |
| iterations | slider | 1 .. 25 | 8 |  |
| match greens | combobox | disabled; local average; full average; full and local average | disabled |  |
| method | combobox | PPG; AMaZE; VNG4; RCD; LMMSE; RCD (dual); AMaZE (dual); passthrough (monochrome); photosite color (debug); VNG; Markesteijn 1-pass; Markesteijn 3-pass; frequency domain chroma; Markesteijn 3-pass (dual); passthrough (monochrome); photosite color (debug); Monochrome | RCD |  |
| radius | slider | 0.0 .. 1.5 | 0.5 |  |
| sharp center | slider | 0.0 .. 1.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`moire_thrs`, `moire_mix`, `dng_gainmap`
</details>

### denoise (profiled)

internal name `denoiseprofile`; source `src/iop/denoiseprofile.c`; default groups: correct, technical

> denoise using noise statistics profiled on sensors  
> purpose: corrective; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![denoise (profiled)](screenshots/iop_denoiseprofile.png)

Tabs: all, R, G, B, luma, chroma

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| adjust autoset parameters | slider |  |  |  |
| bias correction | slider |  |  |  |
| central pixel weight | slider |  |  |  |
| channel | channel tabs |  |  |  |
| color mode | combobox |  |  |  |
| compensate highlight preservation | checkbox | on / off | on |  |
| fix various bugs in algorithm | checkbox | on / off | on |  |
| graph | graph / curve editor |  |  |  |
| mode | combobox | non-local means; non-local means auto; wavelets; wavelets auto; compute variance |  |  |
| patch size | slider |  |  |  |
| preserve shadows | slider |  |  |  |
| profile | combobox |  |  |  |
| scattering | slider |  |  |  |
| search radius | slider |  |  |  |
| strength | slider |  |  |  |
| upgrade profiled transform | checkbox | on / off | on |  |
| whitebalance-adaptive transform | checkbox | on / off | on |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`radius`, `nbhood`, `shadows`, `bias`, `overshooting`, `x`, `y`, `wavelet_color_mode`
</details>

Built-in presets: wavelets: chroma only

### diffuse or sharpen

internal name `diffuse`; source `src/iop/diffuse.c`; default groups: effects; search aliases: diffusion, deconvolution, blur, sharpening, bloom, clarity, dehaze, denoise, inpaint, watercolor

> simulate directional diffusion of light with heat transfer model  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![diffuse or sharpen](screenshots/iop_diffuse.png)

Section headings: properties, speed (sharpen ↔ diffuse), direction, edge management, diffusion spatiality

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| 1st order anisotropy | slider | -10 .. 10 | 0 |  |
| 1st order speed | slider | -1 .. 1 | 0 |  |
| 2nd order anisotropy | slider | -10 .. 10 | 0 |  |
| 2nd order speed | slider | -1 .. 1 | 0 |  |
| 3rd order anisotropy | slider | -10 .. 10 | 0 |  |
| 3rd order speed | slider | -1 .. 1 | 0 |  |
| 4th order anisotropy | slider | -10 .. 10 | 0 |  |
| 4th order speed | slider | -1 .. 1 | 0 |  |
| central radius | slider | 0 .. 1024 | 0 |  |
| edge sensitivity | slider | 0 .. 4 | 0 |  |
| edge threshold | slider | -2 .. 2 | 0 |  |
| iterations | slider | 0 .. 500 | 1 |  |
| luminance masking threshold | slider | 0 .. 8 | 0 |  |
| radius span | slider | 0 .. 2048 | 8 |  |
| sharpness | slider | -1 .. 1 | 0 |  |

Built-in presets: artistic effects | bloom, artistic effects | simulate line drawing, artistic effects | simulate watercolor, dehaze | default, dehaze | extra contrast, denoise | coarse, denoise | fine, denoise | medium, inpaint highlights, lens deblur | hard, lens deblur | medium, lens deblur | soft, local contrast | fast, local contrast | fine, local contrast | normal, sharpen demosaicing | AA filter, sharpen demosaicing | no AA filter, sharpness | fast, sharpness | normal, sharpness | strong, surface blur

### dither or posterize

internal name `dither`; source `src/iop/dither.c`; default groups: correct, technical; search aliases: dithering, posterization, reduce bit depth

> reduce banding and posterization effects in output  
> purpose: corrective, artistic; input: non-linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![dither or posterize](screenshots/iop_dither.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| damping | slider | -200.0 .. 0.0 | -100.0 |  |
| method | combobox | random; Floyd-Steinberg 1-bit B&W; Floyd-Steinberg 1-bit RGB; Floyd-Steinberg 2-bit gray; Floyd-Steinberg 2-bit RGB; Floyd-Steinberg 4-bit gray; Floyd-Steinberg 4-bit RGB; Floyd-Steinberg 6-bit gray; Floyd-Steinberg 8-bit RGB; Floyd-Steinberg 16-bit RGB; Floyd-Steinberg auto; posterize 2 levels per channel; posterize 3 levels per channel; posterize 4 levels per channel; posterize 5 levels per channel; posterize 6 levels per channel; posterize 7 levels per channel; posterize 8 levels per channel | Floyd-Steinberg auto |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`palette`, `radius`, `range`
</details>

Built-in presets: dither

### enlarge canvas

internal name `enlargecanvas`; source `src/iop/enlargecanvas.c`; default groups: base, technical; search aliases: composition, expand, extend

> add empty space to the left, top, right or bottom  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![enlarge canvas](screenshots/iop_enlargecanvas.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| color | combobox | green; red; blue; black; white |  |  |
| percent bottom | slider | 0 .. 100.0 | 0 |  |
| percent left | slider | 0 .. 100.0 | 0 |  |
| percent right | slider | 0 .. 100.0 | 0 |  |
| percent top | slider | 0 .. 100.0 | 0 |  |

### exposure

internal name `exposure`; source `src/iop/exposure.c`; default groups: base, technical

> redo the exposure of the shot as if you were still in-camera  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![exposure](screenshots/iop_exposure.png)

Section headings: input, target

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| area mode | combobox | correction; measure |  |  |
| black level correction | slider | -1.0 .. 1.0 | 0.0 |  |
| compensate exposure bias | checkbox | on / off | off |  |
| compensate highlight preservation | checkbox | on / off | on |  |
| exposure | slider | -18.0 .. 18.0 | 0.0 |  |
| lightness | slider | 0 .. 100 | 50 |  |
| mode | combobox | manual; automatic | manual |  |
| percentile | slider | 0.0 .. 100.0 | 50.0 |  |
| target level | slider | -18.0 .. 18.0 | -4.0 |  |

Built-in presets: magic lantern defaults, scene-referred default

### external raster masks

internal name `rasterfile`; source `src/iop/rasterfile.c`; default groups: base, technical; search aliases: raster, mask

> read PFM/PNG files recorded for use as raster masks  
> purpose: corrective or creative; input: linear, raw, scene-referred; process: linear, raw; output: linear, raw, scene-referred

![external raster masks](screenshots/iop_rasterfile.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| mode | combobox | all RGB channels; only red; only green; only blue; red and green; red and blue; green and blue | all RGB channels |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`path`, `file`, `entry`, `entry_kind`, `entry_origin`, `entry_width`, `entry_height`, `entry_bpc`, `entry_producer`
</details>

### filmic rgb

internal name `filmicrgb`; source `src/iop/filmicrgb.c`; default groups: tone, technical; search aliases: tone mapping, curve, view transform, contrast, saturation, highlights

> apply a view transform to prepare the scene-referred pipeline  
> purpose: corrective and creative; input: linear or non-linear, RGB, scene-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![filmic rgb](screenshots/iop_filmicrgb.png)

Tabs: scene, reconstruct, look, display, options

Section headings: highlights clipping, balance

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| add noise in highlights | slider | 0.0 .. 6.0 | 0.2 |  |
| auto adjust hardness | checkbox | on / off | on |  |
| auto tune levels | combobox |  |  |  |
| black relative exposure | slider | -16 .. -0.1 | -8.0 |  |
| bloom ↔ reconstruct | slider | -100.0 .. 100.0 | 100.0 |  |
| color science | combobox | v3 (2019); v4 (2020); v5 (2021); v6 (2022); v7 (2023) | v7 (2023) |  |
| contrast | slider | 0 .. 5 | 1.0 |  |
| contrast in highlights | combobox | hard; soft; safe | hard |  |
| contrast in shadows | combobox | hard; soft; safe | hard |  |
| display highlight reconstruction mask | toggle button |  |  |  |
| dynamic range scaling | slider | -50 .. 200 | 0 |  |
| enable highlight reconstruction | checkbox | on / off | off |  |
| extreme luminance saturation | slider | -200 .. 200 | 0 |  |
| graph | graph / curve editor |  |  |  |
| gray ↔ colorful details | slider | -100.0 .. 100.0 | 100.0 |  |
| hardness | slider | 1 .. 10 | 4.0 |  |
| iterations of high-quality reconstruction | slider | 0 .. 10 | 1 |  |
| linear region | slider | 0.01 .. 99 | 0.01 |  |
| middle gray luminance | slider | 0 .. 100 | 18.45 |  |
| page | notebook tabs |  |  |  |
| preserve chrominance | combobox | no; max RGB; luminance Y; RGB power norm; RGB euclidean norm (legacy); RGB euclidean norm | RGB power norm |  |
| shadows ↔ highlights balance | slider | -50 .. 50 | 0.0 |  |
| structure ↔ texture | slider | -100.0 .. 100.0 | 0.0 |  |
| target black luminance | slider | 0.000 .. 20.000 | 0.01517634 |  |
| target middle gray | slider | 1 .. 50 | 18.45 |  |
| target white luminance | slider | 0 .. 1600 | 100 |  |
| threshold | slider | -6.0 .. 6.0 | 0.0 |  |
| transition | slider | 0.25 .. 6.0 | 3.0 |  |
| type of noise | combobox | uniform; gaussian; poissonian | DT_NOISE_GAUSSIAN |  |
| use custom middle-gray values | checkbox | on / off | off |  |
| white relative exposure | slider | 0.1 .. 16 | 4.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`y`, `x`, `type`, `compensate_icc_black`, `spline_version`
</details>

### framing

internal name `borders`; source `src/iop/borders.c`; default groups: effect, effects; search aliases: borders, enlarge canvas, expand canvas

> add solid borders or margins around the image  
> purpose: creative; input: linear or non-linear, RGB, display-referred; process: geometric, RGB; output: linear or non-linear, RGB, display-referred

![framing](screenshots/iop_borders.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| aspect | combobox | image; 3:1; 95:33; CinemaScope 2.39:1; 2:1; 16:9; 5:3; US Legal 8.5x14; golden cut; 16:10; 3:2 (4x6, 10x15cm); A4; DIN; 7:5; 4:3; US Letter 8.5x11; 14:11; 5:4 (8x10); square; constant border; custom... |  |  |
| aspect ratio | slider |  |  |  |
| basis | combobox | auto; width; height; shorter; longer |  |  |
| border size | slider |  |  |  |
| frame line offset | slider |  |  |  |
| frame line size | slider |  |  |  |
| horizontal offset | slider |  |  |  |
| horizontal position | combobox | center; 1/3; 3/8; 5/8; 2/3; custom... |  |  |
| orientation | combobox |  |  |  |
| pickers/border color | color picker |  | 1.0 |  |
| pickers/frame line color | color picker |  | 0.0 |  |
| vertical offset | slider |  |  |  |
| vertical position | combobox | center; 1/3; 3/8; 5/8; 2/3; custom... |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`aspect_text`, `aspect_orient`, `size`, `pos_h`, `pos_h_text`, `pos_v`, `pos_v_text`, `frame_size`, `frame_offset`, `max_border_size`
</details>

Built-in presets: 15:10 postcard black, 15:10 postcard white

### graduated density

internal name `graduatednd`; source `src/iop/graduatednd.c`; default groups: effect, grading

> simulate an optical graduated neutral density filter  
> purpose: corrective and creative; input: linear or non-linear, RGB, scene-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![graduated density](screenshots/iop_graduatednd.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| density | slider | -8.0 .. 8.0 | 1.0 |  |
| hardness | slider | 0.0 .. 100.0 | 0.0 |  |
| hue | slider | 0.0 .. 1.0 | 0.0 |  |
| rotation | slider | -180.0 .. 180.0 | 0.0 |  |
| saturation | slider | 0.0 .. 1.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`offset`
</details>

Built-in presets: neutral gray | ND2 (hard), neutral gray | ND2 (soft), neutral gray | ND4 (hard), neutral gray | ND4 (soft), neutral gray | ND8 (hard), neutral gray | ND8 (soft), tinted | blue ND2 (soft), tinted | brown ND4 (soft), tinted | green ND2 (soft), tinted | orange ND2 (soft), tinted | purple ND2 (soft), tinted | red ND2 (soft), tinted | yellow ND2 (soft)

### grain

internal name `grain`; source `src/iop/grain.c`; default groups: effect, effects

> simulate silver grains from film  
> purpose: creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![grain](screenshots/iop_grain.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| coarseness | slider |  |  |  |
| mid-tones bias | slider | 0.0 .. 100.0 | 100.0 |  |
| strength | slider | 0.0 .. 100.0 | 25.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`channel`, `scale`
</details>

### haze removal

internal name `hazeremoval`; source `src/iop/hazeremoval.c`; default groups: correct, technical; search aliases: dehaze, defog, smoke, smog

> remove fog and atmospheric hazing from images  
> purpose: corrective; input: linear, RGB, scene-referred; process: frequential, RGB; output: linear, RGB, scene-referred

![haze removal](screenshots/iop_hazeremoval.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| distance | slider | 0.0 .. 1.0 | 0.2 |  |
| strength | slider | -1.0 .. 1.0 | 0.2 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`compatibility_mode`, `adaptive`
</details>

### highlight reconstruction

internal name `highlights`; source `src/iop/highlights.c`; default groups: base, technical

> avoid magenta highlights and try to recover highlights colors  
> purpose: corrective; input: linear, raw, scene-referred; process: reconstruction, raw; output: linear, raw, scene-referred

![highlight reconstruction](screenshots/iop_highlights.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| candidating | slider | 0.0 .. 1.0 | 0.4 |  |
| clipping threshold | slider | 0.0 .. 2.0 | 1.0 |  |
| combine | slider | 0.0 .. 8.0 | 2.0 |  |
| diameter of reconstruction | combobox | 2 px; 4 px; 8 px; 16 px; 32 px; 64 px; 128 px (slow); 256 px (slow); 512 px (very slow); 1024 px (very slow); 2048 px (insanely slow); 4096 px (insanely slow) | 128 px (slow) |  |
| inpaint a flat color | slider | 0.0 .. 1.0 | 0.0 |  |
| iterations | slider | 1 .. 256 | 30 |  |
| method | combobox | inpaint opposed; reconstruct in LCh; clip highlights; segmentation based; guided laplacians; reconstruct color | inpaint opposed |  |
| noise level | slider | 0 .. 0.5 | 0.00 |  |
| rebuild | combobox | off; generic; flat generic; small segments; large segments; flat small segments; flat large segments | off |  |
| strength | slider | 0.0 .. 1.0 | 0.0 |  |

### highpass

internal name `highpass`; source `src/iop/highpass.c`; default groups: effect, effects

> isolate high frequencies in the image  
> purpose: creative; input: linear or non-linear, Lab, scene-referred; process: frequential, Lab; output: special, Lab, scene-referred

![highpass](screenshots/iop_highpass.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| contrast boost | slider | 0.0 .. 100.0 | 50.0 |  |
| sharpness | slider | 0.0 .. 100.0 | 50.0 |  |

### hot pixels

internal name `hotpixels`; source `src/iop/hotpixels.c`; default groups: correct, technical

> remove abnormally bright pixels  
> purpose: corrective; input: linear, raw, scene-referred; process: reconstruction, raw; output: linear, raw, scene-referred

![hot pixels](screenshots/iop_hotpixels.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| detect by 3 neighbors | checkbox | on / off | off |  |
| mark fixed pixels | checkbox | on / off | off |  |
| strength | slider | 0.0 .. 1.0 | 0.25 |  |
| threshold | slider | 0.0 .. 1.0 | 0.05 |  |

### input color profile

internal name `colorin`; source `src/iop/colorin.c`; default groups: color, technical

> convert any RGB input to pipeline reference RGB  
> purpose: mandatory; input: linear or non-linear, RGB, scene-referred; process: defined by profile; output: linear, RGB, scene-referred

![input color profile](screenshots/iop_colorin.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| gamut clipping | combobox | off; sRGB; Adobe RGB (compatible); linear Rec709 RGB; linear Rec2020 RGB | off |  |
| input profile | combobox |  |  |  |
| working profile | combobox |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`type`, `filename`, `intent`, `blue_mapping`, `type_work`, `filename_work`, `output_rgb`
</details>

### lens correction

internal name `lens`; source `src/iop/lens.cc`; default groups: correct, technical; search aliases: vignette, chromatic aberrations, distortion

> correct lenses optical flaws  
> purpose: corrective; input: linear, RGB, scene-referred; process: geometric and reconstruction, RGB; output: linear, RGB, scene-referred

![lens correction](screenshots/iop_lens.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| TCA blue | slider | 0.99 .. 1.01 | 1.0 |  |
| TCA override | checkbox | on / off | off |  |
| TCA red | slider | 0.99 .. 1.01 | 1.0 |  |
| aperture | combobox |  |  |  |
| camera model | button |  |  |  |
| correction method | combobox | embedded metadata; Lensfun database; only manual vignette | Lensfun database |  |
| corrections | combobox | none; all; distortion & TCA; distortion & vignetting; TCA & vignetting; only distortion; only TCA; only vignetting | all |  |
| distance | combobox |  |  |  |
| find camera | button |  |  |  |
| find lens | button |  |  |  |
| fine-tune/TCA blue | slider | 0.99 .. 1.01 | 1.0 |  |
| fine-tune/TCA red | slider | 0.99 .. 1.01 | 1.0 |  |
| fine-tune/distortion | slider | 0 .. 2 | 1 |  |
| fine-tune/image scale | slider | 0.1 .. 2.0 | 1 |  |
| fine-tune/vignetting | slider | 0 .. 2 | 1 |  |
| focal length | combobox |  |  |  |
| lens model | button |  |  |  |
| mode | combobox | correct; distort | correct |  |
| scale | slider | 0.1 .. 2.0 | 1.0 |  |
| target geometry | combobox | rectilinear; fisheye; panoramic; equirectangular; orthographic; stereographic; equisolid angle; Thoby fisheye | rectilinear |  |
| use latest algorithm | checkbox |  |  |  |
| vignette/radius | slider | 0.0 .. 1.0 | 0.5 |  |
| vignette/steepness | slider | 0.0 .. 1.0 | 0.5 |  |
| vignette/strength | slider | 0.0 .. 1.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`crop`, `focal`, `camera`, `lens`, `cor_ca_r_ft`, `cor_ca_b_ft`, `scale_md_v1`, `md_version`, `has_been_set`, `reserved`
</details>

### liquify

internal name `liquify`; source `src/iop/liquify.c`; default groups: correct, effects

> distort parts of the image  
> purpose: creative; input: linear, RGB, scene-referred; process: geometric, RGB; output: linear, RGB, scene-referred

![liquify](screenshots/iop_liquify.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| edit, add and delete nodes | toggle button |  |  |  |
| shapes/draw curves | toggle button |  |  |  |
| shapes/draw lines | toggle button |  |  |  |
| shapes/draw points | toggle button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`hover_master`, `fg`, `bg`, `opacity`, `flags`, `type`, `node_type`, `selected`, `hovered`, `prev`, `idx`, `next`, `point`, `strength`, `radius`, `control1`, `control2`, `type`, `status`, `ctrl1`, `ctrl2`, `header`, `warp`, `node`, `layer`, `nodes`
</details>

### local contrast

internal name `bilat`; source `src/iop/bilat.c`; default groups: tone, effects; search aliases: clarity

> manipulate local and global contrast separately  
> purpose: creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![local contrast](screenshots/iop_bilat.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| coarseness | slider |  |  |  |
| contrast | slider |  |  |  |
| detail | slider | -1.0 .. 4.0 | 0.25 |  |
| highlights | slider |  |  |  |
| midtone range | slider | 0.001 .. 1.0 | 0.5 |  |
| mode | combobox | bilateral grid; local laplacian filter | 1 |  |
| shadows | slider |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`sigma_r`, `sigma_s`
</details>

Built-in presets: HDR local tone-mapping, clarity

### lowlight vision

internal name `lowlight`; source `src/iop/lowlight.c`; default groups: effect, effects

> simulate human night vision  
> purpose: creative; input: non-linear, Lab, display-referred; process: linear, XYZ; output: non-linear, Lab, display-referred

![lowlight vision](screenshots/iop_lowlight.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue shift | slider | 0.0 .. 100.0 | 0.0 |  |
| graph | graph / curve editor |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`transition_x`, `transition_y`
</details>

Built-in presets: daylight, indoor bright, indoor dark, indoor dim, night, night street, night street dark, night street lit, twilight

### lowpass

internal name `lowpass`; source `src/iop/lowpass.c`; default groups: effect, effects

> isolate low frequencies in the image  
> purpose: creative; input: linear or non-linear, Lab, scene-referred; process: frequential, Lab; output: special, Lab, scene-referred

![lowpass](screenshots/iop_lowpass.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| brightness | slider | -3.0 .. 3.0 | 0.0 |  |
| contrast | slider | -3.0 .. 3.0 | 1.0 |  |
| radius | slider | 0.1 .. 500.0 | 10.0 |  |
| saturation | slider | -3.0 .. 3.0 | 1.0 |  |
| soften with | combobox | gaussian; bilateral filter | gaussian |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`order`, `unbound`
</details>

Built-in presets: local contrast mask

### LUT 3D

internal name `lut3d`; source `src/iop/lut3d.c`; default groups: color, technical

> perform color space corrections and apply look  
> purpose: corrective or creative; input: linear, RGB, display-referred; process: defined by profile, RGB; output: linear or non-linear, RGB, display-referred

![LUT 3D](screenshots/iop_lut3d.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| application color space | combobox | sRGB; Adobe RGB; gamma Rec709 RGB; linear Rec709 RGB; linear Rec2020 RGB; linear ProPhoto RGB | sRGB |  |
| interpolation | combobox | tetrahedral; trilinear; pyramid | tetrahedral |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`filepath`, `nb_keypoints`, `c_clut`, `lutname`
</details>

### monochrome

internal name `monochrome`; source `src/iop/monochrome.c`; default groups: color, effects

> quickly convert an image to black & white  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![monochrome](screenshots/iop_monochrome.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| grid | graph / curve editor |  |  |  |
| highlights | slider | 0.0 .. 1.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`a`, `b`, `size`
</details>

Built-in presets: red filter

### negadoctor

internal name `negadoctor`; source `src/iop/negadoctor.c`; default groups: base, technical; search aliases: film, invert, negative, scan

> invert film negative scans and simulate printing on paper  
> purpose: corrective and creative; input: linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![negadoctor](screenshots/iop_negadoctor.png)

Tabs: film properties, corrections, print properties

Section headings: color of the film base, dynamic range of the film, scanner exposure settings, shadows color cast, highlights white balance, virtual paper properties, virtual print emulation

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| D max | slider |  |  |  |
| D min blue component | slider |  |  |  |
| D min green component | slider |  |  |  |
| D min red component | slider |  |  |  |
| film stock | combobox | black and white film; color film |  |  |
| illuminant blue gain | slider |  |  |  |
| illuminant green gain | slider |  |  |  |
| illuminant red gain | slider |  |  |  |
| page | notebook tabs |  |  |  |
| paper black (density correction) | slider |  |  |  |
| paper gloss (specular highlights) | slider |  |  |  |
| paper grade (gamma) | slider |  |  |  |
| pickers/film material | color picker |  |  |  |
| pickers/illuminant | color picker |  |  |  |
| pickers/shadows | color picker |  |  |  |
| print exposure adjustment | slider |  |  |  |
| scan exposure bias | slider |  |  |  |
| shadows blue offset | slider |  |  |  |
| shadows green offset | slider |  |  |  |
| shadows red offset | slider |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`Dmin`, `wb_high`, `wb_low`, `offset`, `black`, `gamma`, `soft_clip`, `exposure`
</details>

Built-in presets: black and white film, color film

### orientation

internal name `flip`; source `src/iop/flip.c`; default groups: base, technical; search aliases: rotation, flip, mirror

> flip or rotate image by step of 90 degrees  
> purpose: corrective; input: linear, RGB, scene-referred; process: geometric, RGB; output: linear, RGB, scene-referred

![orientation](screenshots/iop_flip.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| flip horizontally | button |  |  |  |
| flip vertically | button |  |  |  |
| rotate 90 degrees CCW | button |  |  |  |
| rotate 90 degrees CW | button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`orientation`
</details>

Built-in presets: auto, flip horizontally, flip vertically, no rotation, rotate by  90 degrees, rotate by -90 degrees, rotate by 180 degrees

### output color profile

internal name `colorout`; source `src/iop/colorout.c`; default groups: color, technical

> convert pipeline reference RGB to any display RGB  
> purpose: mandatory; input: linear or non-linear, Lab, display-referred; process: defined by profile; output: non-linear, RGB or Lab, display-referred

![output color profile](screenshots/iop_colorout.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| export profile | combobox |  |  |  |
| output intent | combobox | perceptual; relative colorimetric; saturation; absolute colorimetric |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`type`, `mode`, `hdr_transfer`, `lut`, `cmatrix`, `unbounded_coeffs`, `clip`, `gamut_scale`, `gamut_tolerance`, `gamut_black`, `gamut_mark`, `gamut_context`, `gamut_xform`, `proof_channels`, `proof_xform`, `kernel_colorout`, `kernel_colorout_clut`, `type`, `filename`, `intent`
</details>

### raw black/white point

internal name `rawprepare`; source `src/iop/rawprepare.c`; default groups: base, technical

> sets technical specificities of the raw sensor  
> purpose: mandatory; input: linear, raw, scene-referred; process: linear, raw; output: linear, raw, scene-referred

![raw black/white point](screenshots/iop_rawprepare.png)

Section headings: crop

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| black level 0 | slider |  |  |  |
| black level 1 | slider |  |  |  |
| black level 2 | slider |  |  |  |
| black level 3 | slider |  |  |  |
| flat field correction | combobox | disabled; embedded GainMap | disabled |  |
| white point | slider | 0 .. UINT16_MAX |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`left`, `top`, `right`, `bottom`, `raw_black_level_separate`
</details>

Built-in presets: passthrough

### raw chromatic aberrations

internal name `cacorrect`; source `src/iop/cacorrect.c`; default groups: correct, technical

> correct chromatic aberrations for Bayer sensors  
> purpose: corrective; input: linear, raw, scene-referred; process: linear, raw; output: linear, raw, scene-referred

![raw chromatic aberrations](screenshots/iop_cacorrect.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| avoid colorshift | checkbox | on / off | 0 |  |
| iterations | combobox | once; twice; three times; four times; five times | twice |  |

### raw denoise

internal name `rawdenoise`; source `src/iop/rawdenoise.c`; default groups: correct, technical

> denoise the raw image early in the pipeline  
> purpose: corrective; input: linear, raw, scene-referred; process: linear, raw; output: linear, raw, scene-referred

![raw denoise](screenshots/iop_rawdenoise.png)

Tabs: all, R, G, B

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| channel | channel tabs |  |  |  |
| graph | graph / curve editor |  |  |  |
| noise threshold | slider | 0.0 .. 1.0 | 0.01 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`x`, `y`
</details>

### retouch

internal name `retouch`; source `src/iop/retouch.c`; default groups: correct, effects; search aliases: split-frequency, healing, cloning, stamp, blur, fill, wavelets, spot removal

> remove and clone spots,  
> purpose: corrective; input: linear, RGB, scene-referred; process: geometric and frequential, RGB; output: linear, RGB, scene-referred

![retouch](screenshots/iop_retouch.png)

Section headings: preview single scale, retouch tools, wavelet decompose, shapes

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blur radius | slider |  |  |  |
| blur type | combobox | gaussian; bilateral |  |  |
| brightness | slider | -1.0 .. 1.0 |  |  |
| editing/auto levels | toggle button |  |  |  |
| editing/cut shapes from current scale | toggle button |  |  |  |
| editing/display masks | toggle button |  |  |  |
| editing/display wavelet scale | toggle button |  |  |  |
| editing/paste cut shapes to current scale | toggle button |  |  |  |
| editing/show and edit shapes on the current scale | toggle button |  |  |  |
| editing/temporarily switch off shapes | toggle button |  |  |  |
| fill mode | combobox | erase; color |  |  |
| mask opacity | slider | 0.0 .. 1.0 | 1 |  |
| pick fill color | color picker |  |  |  |
| shapes/add brush | toggle button |  |  |  |
| shapes/add circle | toggle button |  |  |  |
| shapes/add ellipse | toggle button |  |  |  |
| shapes/add path | toggle button |  |  |  |
| tools/activate blur tool | toggle button |  |  |  |
| tools/activate cloning tool | toggle button |  |  |  |
| tools/activate fill tool | toggle button |  |  |  |
| tools/activate healing tool | toggle button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`formid`, `scale`, `algorithm`, `fill_color`, `distort_mode`, `roi`, `display_scale`, `mask_display`, `suppress_mask`, `rt_forms`, `algorithm`, `num_scales`, `curr_scale`, `merge_from_scale`, `preview_levels`, `fill_color`, `max_heal_iter`
</details>

### rgb curve

internal name `rgbcurve`; source `src/iop/rgbcurve.c`; default groups: tone, grading

> alter an image’s tones using curves in RGB color space  
> purpose: corrective and creative; input: linear, RGB, display-referred; process: non-linear, RGB; output: linear, RGB, display-referred

![rgb curve](screenshots/iop_rgbcurve.png)

Tabs: R, G, B

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| channel | channel tabs |  |  |  |
| compensate middle gray | checkbox | on / off | 0 |  |
| curve | graph / curve editor |  |  |  |
| interpolation method | combobox |  |  |  |
| mode | combobox | RGB, linked channels; RGB, independent channels | RGB, linked channels |  |
| pickers/create curve | color picker |  |  |  |
| pickers/show color | color picker |  |  |  |
| preserve colors | combobox |  | DT_RGB_NORM_LUMINANCE |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`x`, `y`, `curve_num_nodes`, `curve_type`
</details>

Built-in presets: contrast | compression, contrast | high (gamma 2.2), contrast | high (linear), contrast | medium (gamma 2.2), contrast | medium (linear), linear (gamma 1.0), non-contrast curve | exponential (base 2), non-contrast curve | gamma 0.5, non-contrast curve | gamma 2.0, non-contrast curve | logarithm (base 2)

### rgb levels

internal name `rgblevels`; source `src/iop/rgblevels.c`; default groups: tone, grading

> adjust black, white and mid-gray points in RGB color space  
> purpose: corrective and creative; input: linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![rgb levels](screenshots/iop_rgblevels.png)

Tabs: R, G, B

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| auto levels | button |  |  |  |
| auto region | toggle button |  |  |  |
| channel | channel tabs |  |  |  |
| levels | levels graph |  |  |  |
| mode | combobox | RGB, linked channels; RGB, independent channels | RGB, linked channels |  |
| pickers/black | color picker |  |  |  |
| pickers/gray | color picker |  |  |  |
| pickers/white | color picker |  |  |  |
| preserve colors | combobox |  | DT_RGB_NORM_LUMINANCE |  |

### rgb primaries

internal name `primaries`; source `src/iop/primaries.c`; default groups: color, grading

> adjustment of the RGB color primaries for color grading  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![rgb primaries](screenshots/iop_primaries.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue hue | slider | -M_PI .. M_PI | 0.0 |  |
| blue purity | slider | 0.01 .. 5.0 | 1.0 |  |
| green hue | slider | -M_PI .. M_PI | 0.0 |  |
| green purity | slider | 0.01 .. 5.0 | 1.0 |  |
| red hue | slider | -M_PI .. M_PI | 0.0 |  |
| red purity | slider | 0.01 .. 5.0 | 1.0 |  |
| tint hue | slider | -M_PI .. M_PI | 0.0 |  |
| tint purity | slider | 0.0 .. 0.99 | 0.0 |  |

### rotate and perspective

internal name `ashift`; source `src/iop/ashift.c`; default groups: correct, technical; search aliases: rotation, keystone, distortion, crop, reframe

> rotate or distort perspective  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: geometric, RGB; output: linear, RGB, scene-referred

![rotate and perspective](screenshots/iop_ashift.png)

Section headings: perspective

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| aspect adjust | slider | 0.5 .. 2.0 | 1.0 |  |
| automatic cropping | combobox | off; largest area; original format | largest area |  |
| crop factor | slider | 0.5 .. 10.0 | 1.0 |  |
| fit/both | button |  |  |  |
| fit/horizontal | button |  |  |  |
| fit/vertical | button |  |  |  |
| focal length | slider | 1.0 .. 2000.0 | DEFAULT_F_LENGTH |  |
| lens dependence | slider | 0.0 .. 100.0 | 100.0 |  |
| lens model | combobox | generic; specific | generic |  |
| lens shift (horizontal) | slider | -LENSSHIFT_RANGE_SOFT .. LENSSHIFT_RANGE_SOFT | 0.0 |  |
| lens shift (vertical) | slider | -LENSSHIFT_RANGE_SOFT .. LENSSHIFT_RANGE_SOFT | 0.0 |  |
| rotation | slider | -ROTATION_RANGE_SOFT .. ROTATION_RANGE_SOFT | 0.0 |  |
| shear | slider | -SHEAR_RANGE_SOFT .. SHEAR_RANGE_SOFT | 0.0 |  |
| structure/auto | toggle button |  |  |  |
| structure/lines | toggle button |  |  |  |
| structure/rectangle | toggle button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`cl`, `cr`, `ct`, `cb`, `last_drawn_lines`, `last_drawn_lines_count`, `last_quad_lines`
</details>

### saturation curve

internal name `satcurvergb`; source `src/iop/satcurvergb.c`; default groups: color, grading; search aliases: sat vs sat, saturation versus saturation, brilliance curve, satcurve

> remap saturation and brilliance with curves  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: linear, RGB, scene-referred; output: linear, RGB, scene-referred

![saturation curve](screenshots/iop_satcurvergb.png)

Tabs: saturation, brilliance

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| edge feathering | slider |  |  |  |
| filter radius | slider |  |  |  |
| noise protection | slider |  |  |  |
| page | notebook tabs |  |  |  |
| protect near-neutrals | slider | 0.0 .. 0.5 | 0.0 |  |
| protection transition width | slider | 0.0 .. 0.3 | 0.00 |  |
| saturation formula | combobox |  |  |  |
| use guided filter | checkbox |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`curve`, `curve_num_nodes`, `curve_type`
</details>

Built-in presets: bright mids, protect extremes, gentle brilliance, gentle saturation, neutral, protect saturated colors

### scale pixels

internal name `scalepixels`; source `src/iop/scalepixels.c`; default groups: correct, technical

> module for setting pixel aspect ratio  
> purpose: corrective; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![scale pixels](screenshots/iop_scalepixels.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| pixel aspect ratio | slider | 0.5 .. 2.0 | 1.0 |  |

### shadows and highlights

internal name `shadhi`; source `src/iop/shadhi.c`; default groups: base, grading

> modify the tonal range of the shadows and highlights  
> purpose: corrective and creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![shadows and highlights](screenshots/iop_shadhi.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| compress | slider | 0.0 .. 100.0 | 50.0 |  |
| highlights | slider | -100.0 .. 100.0 | -50.0 |  |
| highlights color adjustment | slider | 0.0 .. 100.0 | 50.0 |  |
| radius | slider | 0.1 .. 500.0 | 100.0 |  |
| shadows | slider | -100.0 .. 100.0 | 50.0 |  |
| shadows color adjustment | slider | 0.0 .. 100.0 | 100.0 |  |
| soften with | combobox | gaussian; bilateral filter | bilateral filter |  |
| white point adjustment | slider | -10.0 .. 10.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`order`, `reserved2`, `flags`, `low_approximation`
</details>

### sharpen

internal name `sharpen`; source `src/iop/sharpen.c`; default groups: correct, effects

> sharpen the details in the image using a standard UnSharp Mask (USM)  
> purpose: corrective; input: linear or non-linear, Lab, display or scene-referred; process: frequential, Lab; output: quasi-linear, Lab, display or scene-referred

![sharpen](screenshots/iop_sharpen.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| amount | slider | 0.0 .. 2.0 | 0.5 |  |
| radius | slider | 0.0 .. 99.0 | 2.0 |  |
| threshold | slider | 0.0 .. 100.0 | 0.5 |  |

Built-in presets: sharpen

### sigmoid

internal name `sigmoid`; source `src/iop/sigmoid.c`; default groups: tone, technical; search aliases: tone mapping, view transform, display transform

> apply a view transform to make an image displayable  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: non-linear, RGB; output: linear, RGB, display-referred

![sigmoid](screenshots/iop_sigmoid.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| base primaries | combobox | working profile; Rec2020; Display P3; Adobe RGB (compatible); sRGB | working profile |  |
| color processing | combobox | per channel; RGB ratio | per channel |  |
| contrast | slider | 0.1 .. 10.0 | 1.5 |  |
| follow output peak | checkbox | on / off | on |  |
| preserve hue | slider | 0.0 .. 100.0 | 100.0 |  |
| primaries/blue attenuation | slider | 0.0 .. 0.99 | 0.0 |  |
| primaries/blue rotation | slider | -0.4 .. 0.4 | 0.0 |  |
| primaries/green attenuation | slider | 0.0 .. 0.99 | 0.0 |  |
| primaries/green rotation | slider | -0.4 .. 0.4 | 0.0 |  |
| primaries/recover purity | slider | 0.0 .. 1.0 | 0.0 |  |
| primaries/red attenuation | slider | 0.0 .. 0.99 | 0.0 |  |
| primaries/red rotation | slider | -0.4 .. 0.4 | 0.0 |  |
| skew | slider | -1.0 .. 1.0 | 0.0 |  |
| target black | slider | 0.0 .. 15.0 | 0.0152 |  |
| target white | slider | 20.0 .. 1600.0 | 100.0 |  |

Built-in presets: ACES 100-nit like, Reinhard, neutral gray, scene-referred default, smooth

### soften

internal name `soften`; source `src/iop/soften.c`; default groups: effect, effects

> create a softened image using the Orton effect  
> purpose: creative; input: linear, RGB, display-referred; process: linear, RGB; output: linear, RGB, display-referred

![soften](screenshots/iop_soften.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| brightness | slider | -2.0 .. 2.0 | 0.33 |  |
| mix | slider | 0.0 .. 100.0 | 50.0 |  |
| saturation | slider | 0.0 .. 100.0 | 100.0 |  |
| size | slider | 0.0 .. 100.0 | 50.0 |  |

### spektrafilm

internal name `spektrafilm`; source `src/iop/spektrafilm.c`

> simulates the physical process of developing and printing analog film,  
> purpose: creative; input: linear, RGB, scene-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![spektrafilm](screenshots/iop_spektrafilm.png)

Tabs: film, print, grain, halation, scanner

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| DIR couplers | slider | 0.0 .. 1.0 | 1.0 |  |
| auto print exposure | checkbox | on / off | off |  |
| bandwidth adaptation | checkbox | on / off | on |  |
| black level | slider | -0.1 .. 1.0 | 0.01 |  |
| black point correction | checkbox | on / off | off |  |
| boost protect | slider | 0.0 .. 6.0 | 4.0 |  |
| boost range | slider | 0.0 .. 1.0 | 0.3 |  |
| density floor | slider | 0.0 .. 4.0 | 1.0 |  |
| developer exhaustion | slider | 0.0 .. 1.0 | 0.0 |  |
| development gamma | slider | 0.25 .. 4.0 | 1.0 |  |
| development time | slider | 0.0 .. 15.0 | 0.0 |  |
| diffusion filter type | combobox | black pro-mist; glimmerglass; pro-mist; cinebloom | black pro-mist |  |
| diffusion halo warmth | slider | -1.5 .. 1.5 | 0.0 |  |
| diffusion size | slider | 0.2 .. 4.0 | 1.0 |  |
| diffusion strength | slider | 0.0 .. 2.0 | 0.5 |  |
| dye cloud size | slider | 0.0 .. 4.0 | 1.0 |  |
| enable diffusion filter | checkbox | on / off | off |  |
| enable grain | checkbox | on / off | on |  |
| enable halation and scatter | checkbox | on / off | on |  |
| enable print diffusion | checkbox | on / off | off |  |
| fast layer gamma | slider | 0.25 .. 4.0 | 1.0 |  |
| film exposure | slider | -12.0 .. 12.0 | 0.0 |  |
| film stock | combobox |  |  |  |
| filtration M | slider | -60.0 .. 60.0 | 0.0 |  |
| filtration Y | slider | -60.0 .. 60.0 | 0.0 |  |
| format | combobox |  |  |  |
| frame long edge | slider | 5.0 .. 250.0 | 36.0 |  |
| gamut compression | checkbox | on / off | on |  |
| grain blur | slider | 0.2 .. 4.0 | 1.0 |  |
| grain strength | slider | 0.0 .. 8.0 | 1.0 |  |
| granularity | slider | 0.0 .. 4.0 | 1.0 |  |
| halation size | slider | 0.2 .. 4.0 | 1.0 |  |
| halation strength | slider | 0.0 .. 8.0 | 1.0 |  |
| highlight boost | slider | 0.0 .. 10.0 | 0.0 |  |
| inhibitor spread | slider | 0.0 .. 60.0 | 20.0 |  |
| interlayer inhibition | slider | 0.0 .. 3.0 | 1.0 |  |
| page | notebook tabs |  |  |  |
| post-compression scale | slider | 0.5 .. 4.0 | 1.0 |  |
| pre-compression boost | slider | 0.5 .. 4.0 | 1.0 |  |
| preflash M filter shift | slider | -60.0 .. 60.0 | 0.0 |  |
| preflash Y filter shift | slider | -60.0 .. 60.0 | 0.0 |  |
| preflash exposure | slider | 0.0 .. 2.0 | 0.0 |  |
| print diffusion filter type | combobox | black pro-mist; glimmerglass; pro-mist; cinebloom | black pro-mist |  |
| print diffusion halo warmth | slider | -1.5 .. 1.5 | 0.0 |  |
| print diffusion size | slider | 0.2 .. 4.0 | 1.0 |  |
| print diffusion strength | slider | 0.0 .. 2.0 | 0.5 |  |
| print exposure compensation | slider | -3.0 .. 3.0 | 0.0 |  |
| print gamma | slider | 0.5 .. 2.0 | 1.0 |  |
| print gamma blue | slider | 0.5 .. 2.0 | 1.0 |  |
| print gamma green | slider | 0.5 .. 2.0 | 1.0 |  |
| print gamma red | slider | 0.5 .. 2.0 | 1.0 |  |
| print paper | combobox |  |  |  |
| push / pull | slider |  |  |  |
| recovery radius | slider | 0.0 .. 3.0 | 0.7 |  |
| recovery strength | slider | 0.0 .. 2.0 | 1.5 |  |
| same-layer inhibition | slider | 0.0 .. 3.0 | 1.0 |  |
| scanner blur | slider | 0.0 .. 4.0 | 0.0 |  |
| scanner sharpen radius | slider | 0.0 .. 3.0 | 0.7 |  |
| scanner sharpen strength | slider | 0.0 .. 2.0 | 0.7 |  |
| scatter amount | slider | 0.0 .. 1.0 | 1.0 |  |
| scatter size | slider | 0.2 .. 4.0 | 1.0 |  |
| slow layer gamma | slider | 0.25 .. 4.0 | 1.0 |  |
| spectral upsampling | combobox |  |  |  |
| spread tail | slider | 0.0 .. 400.0 | 200.0 |  |
| sublayer particle scale | slider | 0.0 .. 2.0 | 1.0 |  |
| surface adaptation | checkbox | on / off | off |  |
| tail weight | slider | 0.0 .. 1.0 | 0.03 |  |
| uniformity | slider | 0.5 .. 1.03 | 1.0 |  |
| viewing glare | slider | 0.0 .. 1.0 | 0.0 |  |
| white level | slider | 0.0 .. 1.0 | 0.98 |  |
| white point correction | checkbox | on / off | off |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`film_hash`, `lut_hash`, `paper_hash`, `scan_film`, `push_pull_stops`, `print_development_min`, `grain_blur_base`, `upsampling_hash`, `pack_hash`
</details>

Built-in presets: film|black and white, film|cinema, film|classic, film|contrast, film|neutral, film|portrait, film|portrait contrast, film|soft pastel, film|warm, look|bleach bypass, look|crisp black and white, look|foliage, look|glow, look|kino 250D, look|skodachrome, look|split-toned, look|vivid

### split-toning

internal name `splittoning`; source `src/iop/splittoning.c`; default groups: effect, grading

> use two specific colors for shadows and highlights and  
> purpose: creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![split-toning](screenshots/iop_splittoning.png)

Section headings: properties

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| balance | slider | 0.0 .. 1.0 | 0.5 |  |
| compress | slider | 0.0 .. 100.0 | 33.0 |  |
| highlights/hue | slider | 0.0 .. 1.0 | 0.0 |  |
| highlights/saturation | slider | 0.0 .. 1.0 | 0.5 |  |
| shadows/hue | slider | 0.0 .. 1.0 | 0.0 |  |
| shadows/saturation | slider | 0.0 .. 1.0 | 0.5 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`highlight_hue`, `highlight_saturation`
</details>

Built-in presets: authentic cyanotype, authentic platinotype, authentic sepia, chocolate brown

### surface blur

internal name `bilateral`; source `src/iop/bilateral.cc`; default groups: correct, technical; search aliases: denoise (bilateral filter)

> apply edge-aware surface blur  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![surface blur](screenshots/iop_bilateral.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue | slider |  |  |  |
| green | slider |  |  |  |
| radius | slider | 1.0 .. 50.0 | 15.0 |  |
| red | slider |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`reserved`
</details>

### tone curve

internal name `tonecurve`; source `src/iop/tonecurve.c`; default groups: tone, grading

> alter an image’s tones using curves  
> purpose: corrective and creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

![tone curve](screenshots/iop_tonecurve.png)

Tabs: L, a, b

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| channel | channel tabs |  |  |  |
| color space | combobox |  | DT_S_SCALE_AUTOMATIC_RGB |  |
| curve | graph / curve editor |  |  |  |
| interpolation method | combobox |  |  |  |
| pick color | color picker |  |  |  |
| preserve colors | combobox |  | DT_RGB_NORM_AVERAGE |  |
| scale for graph | slider | 0.0 .. 40.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`x`, `y`, `tonecurve`, `tonecurve_nodes`, `tonecurve_type`, `tonecurve_preset`, `tonecurve_unbound_ab`
</details>

Built-in presets: NIKON D5100, NIKON D7500, Nikon D7000, Nikon D7200, Nikon D750, Nikon D90, Olympus OM-D E-M10 II, contrast - high (gamma 2.2), contrast - high (linear), contrast - med (gamma 2.2), contrast - med (linear), contrast compression, exponential (base 2), gamma 0.5, gamma 1.0 (linear), gamma 2.0, logarithm (base 2)

### tone equalizer

internal name `toneequal`; source `src/iop/toneequal.c`; default groups: base, grading; search aliases: tone curve, tone mapping, relight, background light, shadows highlights

> relight the scene as if the lighting was done directly on the scene  
> purpose: corrective and creative; input: linear, RGB, scene-referred; process: quasi-linear, RGB; output: quasi-linear, RGB, scene-referred

![tone equalizer](screenshots/iop_toneequal.png)

Tabs: simple, advanced, masking

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blacks | slider | -2.0 .. 2.0 | 0.0 |  |
| curve smoothing | slider | -2.33 .. +1.67 | 0.0 |  |
| dark highlights | slider | -2.0 .. 2.0 | 0.0 |  |
| deep shadows | slider | -2.0 .. 2.0 | 0.0 |  |
| display exposure mask | toggle button |  |  |  |
| edges refinement / feathering | slider |  |  |  |
| filter diffusion | slider | 1 .. 20 | 1 |  |
| graph | graph / curve editor |  |  |  |
| highlights | slider | -2.0 .. 2.0 | 0.0 |  |
| light shadows | slider | -2.0 .. 2.0 | 0.0 |  |
| luminance estimator | combobox |  | DT_TONEEQ_NORM_2 |  |
| mask contrast compensation | slider | -16.0 .. 16.0 | 0.0 |  |
| mask exposure compensation | slider | -16.0 .. 16.0 | 0.0 |  |
| mask quantization | slider | 0.0 .. 2.0 | 0.0 |  |
| mid-tones | slider | -2.0 .. 2.0 | 0.0 |  |
| page | notebook tabs |  |  |  |
| preserve details | combobox | no; averaged guided filter; guided filter; averaged EIGF; EIGF | EIGF |  |
| shadows | slider | -2.0 .. 2.0 | 0.0 |  |
| simple/+0 EV | slider |  |  |  |
| simple/-1 EV | slider |  |  |  |
| simple/-2 EV | slider |  |  |  |
| simple/-3 EV | slider |  |  |  |
| simple/-4 EV | slider |  |  |  |
| simple/-5 EV | slider |  |  |  |
| simple/-6 EV | slider |  |  |  |
| simple/-7 EV | slider |  |  |  |
| simple/-8 EV | slider |  |  |  |
| smoothing diameter | slider | 0.01 .. 100.0 | 5.0 |  |
| speculars | slider | -2.0 .. 2.0 | 0.0 |  |
| whites | slider | -2.0 .. 2.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`smoothing`, `feathering`
</details>

Built-in presets: compress shadows@<highlights | EIGF | medium, compress shadows@<highlights | EIGF | soft, compress shadows@<highlights | EIGF | strong, compress shadows@<highlights | GF | medium, compress shadows@<highlights | GF | soft, compress shadows@<highlights | GF | strong, contrast tone curve | medium, contrast tone curve | soft, contrast tone curve | strong, mask blending | all purposes, mask blending | people with backlight, relight: fill-in, simple tone curve

### unbreak input profile

internal name `profile_gamma`; source `src/iop/profile_gamma.c`; default groups: color, technical

> correct input color profiles meant to be applied on non-linear RGB  
> purpose: corrective; input: linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![unbreak input profile](screenshots/iop_profile_gamma.png)

Section headings: optimize automatically

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| auto tune levels | combobox |  |  |  |
| black relative exposure | slider | -16.0 .. 16.0 | -5.0 |  |
| dynamic range | slider | 0.01 .. 32.0 | 10.0 |  |
| gamma | slider | 0.0 .. 1.0 | 0.45 |  |
| linear | slider | 0.0 .. 1.0 | 0.1 |  |
| middle gray luma | slider | 0.1 .. 100.0 | 18.0 |  |
| mode | combobox | logarithmic; gamma | logarithmic |  |
| safety factor | slider | -100.0 .. 100.0 | 0.0 |  |

Built-in presets: 08 EV dynamic range (generic), 10 EV dynamic range (generic), 12 EV dynamic range (generic), 14 EV dynamic range (generic), 16 EV dynamic range (generic)

### velvia

internal name `velvia`; source `src/iop/velvia.c`; default groups: color, grading; search aliases: saturation

> resaturate giving more weight to blacks,  
> purpose: creative; input: linear, RGB, scene-referred; process: linear, RGB; output: linear, RGB, scene-referred

![velvia](screenshots/iop_velvia.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| mid-tones bias | slider | 0.0 .. 1.0 | 1.0 |  |
| strength | slider | 0.0 .. 100.0 | 25.0 |  |

### vignetting

internal name `vignette`; source `src/iop/vignette.c`; default groups: effect, effects

> simulate a lens fall-off close to edges  
> purpose: creative; input: non-linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![vignetting](screenshots/iop_vignette.png)

Section headings: position / form

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| automatic ratio | checkbox | on / off | off |  |
| brightness | slider | -1.0 .. 1.0 | -0.5 |  |
| dithering | combobox | off; 8-bit output; 16-bit output | off |  |
| fall-off radius | slider | 0.0 .. 200.0 | 50.0 |  |
| fall-off start | slider | 0.0 .. 200.0 | 80.0 |  |
| horizontal center | slider | -1.0 .. 1.0 |  |  |
| saturation | slider | -1.0 .. 1.0 | -0.5 |  |
| shape | slider | 0.0 .. 5.0 | 1.0 |  |
| vertical center | slider | -1.0 .. 1.0 |  |  |
| width / height ratio | slider |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`center`, `whratio`, `unbound`
</details>

Built-in presets: lomo

### watermark

internal name `watermark`; source `src/iop/watermark.c`; default groups: effect, effects

> overlay an SVG watermark like a signature on the image  
> purpose: creative; input: non-linear, RGB, display-referred; process: non-linear, RGB; output: non-linear, RGB, display-referred

![watermark](screenshots/iop_watermark.png)

Section headings: placement

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| opacity | slider | 0.0 .. 100.0 | 100.0 |  |
| pick color | color picker |  |  |  |
| rotation | slider | -180.0 .. 180.0 | 0.0 |  |
| scale | slider | 1.0 .. 500.0 | 100.0 |  |
| scale marker reference | combobox | marker width; marker height | marker width |  |
| scale marker to | combobox | image width; image height; larger image border; smaller image border | larger image border |  |
| scale on | combobox | image; larger border; smaller border; height; advanced options | image |  |
| text | text entry |  |  |  |
| x offset | slider | -1.0 .. 1.0, | 0.0 |  |
| y offset | slider | -1.0 .. 1.0, | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`alignment`, `filename`, `color`, `font`
</details>

### white balance

internal name `temperature`; source `src/iop/temperature.c`; default groups: base, grading

> scale raw RGB channels to balance white and help demosaicing  
> purpose: corrective; input: linear, raw, scene-referred; process: linear, raw; output: linear, raw, scene-referred

![white balance](screenshots/iop_temperature.png)

Section headings: scene illuminant temp

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue | slider | 0.0 .. 8.0 |  |  |
| finetune | slider | -9.0 .. 9.0 | 0.0 |  |
| green | slider | 0.0 .. 8.0 |  |  |
| prepare data for color calibration | checkbox | on / off | off |  |
| red | slider | 0.0 .. 8.0 |  |  |
| settings/as shot | toggle button |  |  |  |
| settings/camera reference | toggle button |  |  |  |
| settings/from image area | color picker |  |  |  |
| settings/settings | combobox |  |  |  |
| settings/user modified | toggle button |  |  |  |
| temperature | slider | DT_IOP_LOWEST_TEMPERATURE .. DT_IOP_HIGHEST_TEMPERATURE | 5000.0 |  |
| tint | slider | DT_IOP_LOWEST_TINT .. DT_IOP_HIGHEST_TINT | 1.0 |  |
| various | slider | 0.0 .. 8.0 |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`preset`
</details>

### basic adjustments (deprecated)

internal name `basicadj`; source `src/iop/basicadj.c`; default groups: base, grading

> apply usual image adjustments  
> purpose: creative; input: linear, RGB, scene-referred; process: non-linear, RGB; output: non-linear, RGB, scene-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| black level correction | slider |  |  |  |
| brightness | slider | -4.0 .. 4.0 | 0.0 |  |
| clip | slider | -1.0 .. 1.0 | 0.0 |  |
| contrast | slider | -1.0 .. 5.0 | 0.0 |  |
| exposure | slider | -18.0 .. 18.0 | 0.0 |  |
| highlight compression | slider |  |  |  |
| middle gray | slider | 0.05 .. 100 | 18.42 |  |
| preserve colors | combobox |  |  |  |
| saturation | slider | -1.0 .. 1.0 | 0.0 |  |
| vibrance | slider | -1.0 .. 1.0 | 0.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`black_point`, `hlcompr`, `hlcomprthresh`
</details>

### channel mixer (deprecated)

internal name `channelmixer`; source `src/iop/channelmixer.c`; default groups: color, grading

> perform color space corrections  
> purpose: corrective or creative; input: linear, RGB, display-referred; process: linear, RGB; output: linear, RGB, display-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| blue | slider | -1.0 .. 1.0 |  |  |
| destination | combobox | hue; saturation; lightness; red; green; blue; gray |  |  |
| green | slider | -1.0 .. 1.0 |  |  |
| red | slider | -1.0 .. 1.0 |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`algorithm_version`
</details>

Built-in presets: B@<W Ilford Delta 100-400, B@<W Ilford Delta 3200, B@<W Ilford FP4, B@<W Ilford HP5, B@<W Ilford SFX, B@<W Kodak T-Max 100, B@<W Kodak T-max 400, B@<W Kodak Tri-X 400, B@<W artifacts boost, B@<W blue artifacts reduce, B@<W luminance-based, B@<W smooth skin, color artifacts boost, color contrast boost, color details boost, swap G and B, swap R and B

### color transfer (deprecated)

internal name `colortransfer`; source `src/iop/colortransfer.c`; default groups: color, effects

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`flag`, `hist`, `mean`, `var`, `n`
</details>

### contrast brightness saturation (deprecated)

internal name `colisa`; source `src/iop/colisa.c`; default groups: base, grading

> adjust the look of the image  
> purpose: creative; input: non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| brightness | slider | -1.0 .. 1.0 | 0.0 |  |
| contrast | slider | -1.0 .. 1.0 | 0.0 |  |
| saturation | slider | -1.0 .. 1.0 | 0.0 |  |

### crop and rotate (deprecated)

internal name `clipping`; source `src/iop/clipping.c`; default groups: base, technical; search aliases: reframe, perspective, keystone, distortion

> change the framing and correct the perspective  
> purpose: corrective or creative; input: linear, RGB, scene-referred; process: geometric, RGB; output: linear, RGB, scene-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

Tabs: main, margins

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| angle | slider | -180.0 .. 180.0 |  |  |
| aspect | combobox |  |  |  |
| automatic cropping | combobox | on / off | on |  |
| bottom | slider | 0.0 .. 1.0 |  |  |
| flip | combobox | none; horizontal; vertical; both |  |  |
| keystone | combobox | none; vertical; horizontal; full |  |  |
| left | slider | 0.0 .. 1.0 |  |  |
| page | notebook tabs |  |  |  |
| right | slider | 0.0 .. 1.0 |  |  |
| top | slider | 0.0 .. 1.0 |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`kxa`, `kya`, `kxb`, `kyb`, `kxc`, `kyc`, `kxd`, `kyd`, `k_apply`, `ratio_n`, `ratio_d`
</details>

### fill light (deprecated)

internal name `relight`; source `src/iop/relight.c`; default groups: tone, grading

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| exposure | slider | -2.0 .. 2.0 | 0.33 |  |
| width | slider | 2.0 .. 10.0 | 4.0 |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`center`
</details>

Built-in presets: fill-light 0.25EV with 4 zones, fill-shadow -0.25EV with 4 zones

### filmic (deprecated)

internal name `filmic`; source `src/iop/filmic.c`; default groups: tone, technical

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

Section headings: destination/display, logarithmic shaper, filmic S curve

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| auto tune levels | combobox |  |  |  |
| black relative exposure | slider | -16.0 .. -0.1 | p->black_point_source |  |
| contrast | slider | 0 .. 5 | p->contrast |  |
| extreme luminance saturation | slider | 0 .. 1000 | (powf(10.0 |  |
| global saturation | slider | 0 .. 1000 | p->global_saturation |  |
| intent | combobox | contrasted; faded; linear; optimized |  |  |
| linear region | slider | 0.01 .. 16.0 | p->latitude_stops |  |
| middle gray luminance | slider | 0.0 .. 100 | p->grey_point_source |  |
| safety factor | slider | -50 .. 50 | p->security_factor |  |
| shadows / highlights balance | slider |  |  |  |
| target black luminance | slider | 0.0 .. 100.0 | p->black_point_target |  |
| target gamma | slider | 1.0 .. 2.4 | p->output_power |  |
| target middle gray | slider | 0.1 .. 50 | p->grey_point_target |  |
| target white luminance | slider | 0.0 .. 100.0 | p->white_point_target |  |
| white relative exposure | slider | 0.0 .. 16.0 | p->white_point_source |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`grey_point_source`, `black_point_source`, `white_point_source`, `security_factor`, `grey_point_target`, `black_point_target`, `white_point_target`, `output_power`, `latitude_stops`, `saturation`, `balance`, `interpolator`, `preserve_color`
</details>

Built-in presets: 09 EV (low-key), 10 EV (indoors), 11 EV (dim outdoors), 12 EV (outdoors), 13 EV (bright outdoors), 14 EV (backlighting), 15 EV (sunset), 16 EV (HDR), 18 EV (HDR++)

### global tonemap (deprecated)

internal name `globaltonemap`; source `src/iop/globaltonemap.c`; default groups: tone, grading

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| bias | slider | 0.5 .. 1 | 0.85 |  |
| detail | slider | -1.0 .. 1.0 | 0.0 |  |
| operator | combobox | reinhard; filmic; drago | drago |  |
| target | slider | 1 .. 500 | 100.0 |  |

### invert (deprecated)

internal name `invert`; source `src/iop/invert.c`; default groups: base, technical

> invert film negatives  
> purpose: corrective; input: linear, raw, display-referred; process: linear, raw; output: linear, raw, display-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| pick color of film material from image | button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`color`
</details>

### legacy equalizer (deprecated)

internal name `equalizer`; source `src/iop/equalizer.c`; default groups: correct, effects

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

### levels (deprecated)

internal name `levels`; source `src/iop/levels.c`; default groups: tone, grading

> adjust black, white and mid-gray points  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| black | slider | 0.0 .. 100.0 | 0.0 |  |
| gray | slider | 0.0 .. 100.0 | 50.0 |  |
| levels | graph / curve editor |  |  |  |
| mode | combobox | manual; automatic | manual |  |
| white | slider | 0.0 .. 100.0 | 100.0 |  |

### old local contrast (deprecated)

internal name `clahe`; source `src/iop/clahe.c`; default groups: effect, effects

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`radius`, `slope`
</details>

### spot removal (deprecated)

internal name `spots`; source `src/iop/spots.c`; default groups: correct, effects

> remove sensor dust spots  
> purpose: corrective; input: linear, RGB, scene-referred; process: geometric, raw; output: linear, RGB, scene-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| shapes/add circle | toggle button |  |  |  |
| shapes/add ellipse | toggle button |  |  |  |
| shapes/add path | toggle button |  |  |  |
| show and edit shapes | toggle button |  |  |  |

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`clone_id`, `clone_algo`
</details>

### tone mapping (deprecated)

internal name `tonemap`; source `src/iop/tonemap.cc`; default groups: tone, grading

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| contrast compression | slider | 1.0 .. 5.0 | 2.5 |  |
| spatial extent | slider | 0.0 .. 100.0 | 30 |  |

### vibrance (deprecated)

internal name `vibrance`; source `src/iop/vibrance.c`; default groups: color, grading; search aliases: saturation

> saturate and reduce the lightness of the most saturated pixels  
> purpose: creative; input: linear or non-linear, Lab, display-referred; process: non-linear, Lab; output: non-linear, Lab, display-referred

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| vibrance | slider | 0.0 .. 100.0 | 25.0 |  |

### zone system (deprecated)

internal name `zonesystem`; source `src/iop/zonesystem.c`; default groups: tone, grading

*Deprecated: not offered in the module list or search for new edits; it is only shown when an image's history already uses it.*

<details><summary>other stored parameters (no direct GUI control of that name; set via graphs, pickers, masks or internally)</summary>

`size`, `zone`
</details>



| Module | Internal name | Notes |
|---|---|---|
| crop and scale input | `demosaicscale` | internal/hidden pipeline module, no GUI |
| scale into final size | `finalscale` | internal/hidden pipeline module, no GUI |
| display encoding | `gamma` | internal/hidden pipeline module, no GUI |
| mask manager | `mask_manager` | internal/hidden pipeline module, no GUI |
| overexposed | `overexposed` | internal/hidden pipeline module, no GUI |
| raw overexposed | `rawoverexposed` | internal/hidden pipeline module, no GUI |
| rotate pixels | `rotatepixels` | internal/hidden pipeline module, no GUI |


## 5. Other views

### 5.1 Map

![map](screenshots/view_map.png)

### map settings

![map_lib_map_settings](screenshots/map_lib_map_settings.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| show OSD | checkbox |  | on |  |
| filtered images | checkbox |  | on |  |
| max images | spin | 1 .. 5000 | 100 |  |
| group size factor | spin |  | 25 |  |
| min images per group | spin | 1 .. | 1 |  |
| max polygon points | spin |  | 10000 |  |
| filtered images | button |  |  |  |
| map source | combobox | OpenStreetMap, OpenStreetMap Renderer, OpenAerialMap, Maps For Free, Google Maps / Satellite / Hybrid, Virtual Earth / Satellite / Hybrid, OpenCycleMap, Public Transport, OpenTopoMap, ... | OpenStreetMap |  |
| thumbnail display | combobox | thumbnail, count, none | thumbnail |  |



### find location

Search entry (OpenStreetMap Nominatim), result list; click a result to center and show its outline.

![map_lib_location](screenshots/map_lib_location.png)



### locations

Tree of named locations (circle/rectangle/polygon areas) used as a collection property; new location, shape type (circle/rectangle), show all, edit on map.

![map_lib_map_locations](screenshots/map_lib_map_locations.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| new location | button |  |  |  |



Collections, collection filters, image information, tagging and geotagging are also available in map view (same as lighttable). Images can be dragged from the filmstrip onto the map to geotag them.

### 5.2 Print

![print](screenshots/view_print.png)

### print settings

![print_lib_settings](screenshots/print_lib_settings.png)

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| printer/black point compensation | checkbox |  | on |  |
| page/unit | combobox | mm, cm, inch | mm |  |
| page/margins top, bottom, left, right + lock | spin entries |  | 17 mm |  |
| page/display grid + grid size; snap to grid | checkboxes + spin |  | off, 10 |  |
| page/borderless mode required | checkbox (info) |  |  |  |
| image layout/alignment | 3x3 grid |  | center |  |
| image layout/new image area, delete image area, clear layout; x, y, width, height of area | buttons + spin entries |  |  |  |
| print settings/style | menu | none + styles | none |  |
| print | button |  |  |  |
| clear layout | button |  |  |  |
| delete image area | button |  |  |  |
| intent | combobox | perceptual; relative colorimetric; saturation; absolute colorimetric | image settings |  |
| mode | combobox | replace history; append history | append history |  |
| new image area | button |  |  |  |
| orientation | combobox | portrait; landscape | portrait |  |
| paper size | combobox | printer paper sizes (A4, A3, Letter, ...) |  |  |
| print | button |  |  |  |
| printer/intent | combobox | perceptual; relative colorimetric; saturation; absolute colorimetric | perceptual |  |
| printer/media | combobox |  |  |  |
| printer/profile | combobox | color management in printer driver, ICC files | color management in printer driver |  |
| profile | combobox | image settings, sRGB, Adobe RGB, ... | image settings |  |



### 5.3 Slideshow

![slideshow](screenshots/view_slideshow.png)

Full-screen display of the current collection. No panels. Keys: space start/stop, left/right step, up/down speed (waiting time per image set in preferences "slideshow view"), Escape exits.

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| exit slideshow | command (shortcut/menu) |  |  |  |
| slow down | command (shortcut/menu) |  |  |  |
| speed up | command (shortcut/menu) |  |  |  |
| start and stop | command (shortcut/menu) |  |  |  |
| step back | command (shortcut/menu) |  |  |  |
| step forward | command (shortcut/menu) |  |  |  |


### 5.4 Tethering

![tethering refused](screenshots/view_tethering_refused.png)

Requires a camera supported by gphoto2. Not reachable here; utility modules from the action registry and source:

### camera settings

Capture image(s) button; camera properties (aperture, shutter, ISO, white balance, focus mode... as reported by the camera) with add/remove property; timer (delay, sequence count, brackets, bracket steps).

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| capture image(s) | button |  |  |  |



### live view

| Control | Type | Choices / range | Default | Phone app |
|---|---|---|---|---|
| flip live view horizontally | toggle button |  |  |  |
| move focus point in (big steps) | button |  |  |  |
| move focus point in (small steps) | button |  |  |  |
| move focus point out (big steps) | button |  |  |  |
| move focus point out (small steps) | button |  |  |  |
| overlay | combobox | none; selected image; id |  |  |
| overlay mode | combobox | normal; xor; add; saturate; multiply; screen; overlay; darken; lighten; color dodge; color burn; hard light; soft light; difference; exclusion; HSL hue; HSL saturation; HSL color; HSL luminosity |  |  |
| rotate 90 degrees CCW | button |  |  |  |
| rotate 90 degrees CW | button |  |  |  |
| run autofocus | button |  |  |  |
| split line | combobox | off; on |  |  |
| toggle live view | toggle button |  |  |  |
| zoom live view | button |  |  |  |



### session

Job name entry and *create* button (new film roll for captures).



Also in tethering: image information, metadata editor, tagging, scopes, ratings and color labels.

---

## 6. Preferences

Opened by the gear icon (or ctrl+, ). Tabs: general, import, lighttable, darkroom, processing, security, storage, miscellaneous, shortcuts, presets, Lua options (and AI when built with AI). Options that differ from the default are marked with a dot; double-click a label resets it.

### 6.1 general

![prefs general](screenshots/prefs_general.png)

| Option | Type | Choices / range | Default | Phone app | Notes |
|---|---|---|---|---|---|
| interface language | combobox | system default + all translations | system | | restart needed |
| theme | combobox | darktable, darktable-elegant-dark, darktable-elegant-darker, darktable-elegant-grey, darktable-elegant-highcontrast, darktable-icons, darktable-icons-dark, darktable-icons-darker, darktable-icons-grey, darktable-icons-highcontrast | darktable-elegant-grey | | |
| condensed module controls | checkbox | | off | | |
| rounded module headers | checkbox | | off | | |
| focused module border | combobox | none, light, dark, green, blue, yellow, orange | none | | |
| expanded module border | combobox | none, light, dark, green, blue, yellow, orange | none | | |
| accent color | combobox | none, green, blue, yellow, orange | none | | |
| use system font size | checkbox | | on | | |
| font size in points | number | | 12.0 | | when system font size off |
| GUI controls and text DPI | number | -1 (system) .. | -1 | | restart needed |
| reset view panels | button | | | | |
| modify selected theme with CSS tweaks below | checkbox + CSS text box + save CSS and apply | | off | | saved to user.css |

### 6.2 import

![prefs import](screenshots/prefs_import.png)

#### session options

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| base filmroll's directory | text entry |  | $(PICTURES_FOLDER)/Darktable |  | directory where newly imported filmrolls are stored; the default uses <b>$(PICTURES_FOLDER)</b>, which expands to your system's pictures folder: <i>~/Pictures</i> on macOS and Linux, <i>C:/Users/username/Pictures</i> on ... [`session/base_directory_pattern`] |
| filmroll name | text entry |  | $(YEAR)$(MONTH)$(DAY)_$(JOBCODE) |  | name of the imported filmroll [`session/sub_directory_pattern`] |
| keep original filename | checkbox |  | false |  | keep original filename instead of a pattern while importing from camera or card [`session/use_filename`] |
| file naming pattern | text entry |  | $(YEAR)$(MONTH)$(DAY)_$(SEQUENCE).$(FILE_EXTENSION) |  | file naming pattern used for a import session [`session/filename_pattern`] |


### 6.3 lighttable

![prefs lighttable](screenshots/prefs_lighttable.png)

#### general

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| hide built-in presets for utility modules | checkbox |  | false |  | hide built-in presets of utility modules in presets menu. [`plugins/lighttable/hide_default_presets`] |
| use single-click in the collections module | checkbox |  | false |  | check this option to use single-click to select items in the collections module. this will allow you to do range selections for date-time and numeric values. [`plugins/lighttable/collect/single-click`] |
| prioritize the hovered image over the selected images | checkbox |  | true |  | in the lighttable, where culling takes place, you can apply actions (e.g., setting ratings) to the hovered image or to the selected ones  <b>enabled</b> actions apply to the hovered image (less clicking)  <b>disabled</b>... [`plugins/lighttable/act_on`] |
| expand a single utility module at a time | checkbox |  | false |  | this option toggles the behavior of shift clicking in lighttable mode [`lighttable/ui/single_module`] |
| scroll utility modules to the top when expanded | checkbox |  | false |  | when this option is enabled then darktable will try to scroll the module to the top of the visible list [`lighttable/ui/scroll_to_module`] |
| rating an image one star twice will not zero out the rating | checkbox |  | false |  | defines whether rating an image one star twice will zero out star rating [`rating_one_double_tap`] |
| show scrollbars for central view | checkbox |  | true |  | defines whether scrollbars should be displayed [`lighttable/ui/scrollbars`] |
| show image time with milliseconds | checkbox |  | false |  | defines whether time should be displayed with milliseconds [`lighttable/ui/milliseconds`] |

#### thumbnails

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| for unaltered images, use raw file instead of embedded JPEG from size | combobox | always; small; VGA; 720p; 1080p; WQXGA; 4K; 5K; 6K; 8K; never; auto | never |  | if the thumbnail size is greater than this value, it will be processed using raw file instead of the embedded preview JPEG (better but slower). if you want all thumbnails and pre-rendered images in best quality you shoul... [`plugins/lighttable/thumbnail_raw_min_level`] |
| high quality processing from size | combobox | always; small; VGA; 720p; 1080p; WQXGA; 4K; 5K; 6K; 8K; never | 720p |  | if the thumbnail size is greater than this value, it will be processed using the full quality rendering path (better but slower). if you want all thumbnails and pre-rendered images in best quality you should choose the '... [`plugins/lighttable/thumbnail_hq_min_level`] |
| enable disk backend for thumbnail cache | checkbox |  | true |  | if enabled, write thumbnails to disk (.cache/darktable/) when evicted from the memory cache. note that this can take a lot of memory (several gigabytes for 20k images) and will never delete cached thumbnails again. it's ... [`cache_disk_backend`] |
| enable disk backend for full preview cache | checkbox |  | false |  | if enabled, write full preview to disk (.cache/darktable/) when evicted from the memory cache. note that this can take a lot of memory (several gigabytes for 20k images) and will never delete cached full previews again. ... [`cache_disk_backend_full`] |
| enable smooth scrolling for lighttable thumbnails | checkbox |  | false |  | if enabled, scrolling the lighttable scrolls by some number of pixels, as expected with a touch pad. disabled, the lighttable scrolls full rows of thumbnails, as befits a scroll wheel. [`thumbtable_fractional_scrolling`] |
| generate thumbnails in background | combobox | never; small; VGA; 720p; 1080p; WQXGA; 4K; 5K; 6K; 8K | never |  | if 'enable disk backend for thumbnail cache' is enabled thumbnails/mipmaps up to the selected size are generated while user is inactive in lighttable. [`backthumbs_mipsize`] |
| reset cached thumbnails | checkbox |  | false |  | force thumbnails to be regenerated by resetting the database. this may be needed in case some thumbnails have been manually removed or corrupted. [`backthumbs_initialize`] |
| delimiters for size categories | text entry |  | 120\|400 |  | size categories are used to be able to set different overlays and CSS values depending on the size of the thumbnail, separated by \|. for example, 120\|400 means 3 categories of thumbnails: up to 120px, 120-400px, more tha... [`plugins/lighttable/thumbnail_sizes`] |
| pattern for the thumbnail extended overlay text | text entry |  | $(FILE_NAME).$(FILE_EXTENSION)$(NL)ltbgt$(EXIF.EXPOSURE)lt/bgt • ltbgtf/$(EXIF.APERTURE)lt/bgt • ltbgt$(EXIF.FOCAL.LENGTH)lt/bgtmm • ISO ltbgt$(EXIF.ISO)lt/bgt $(GPS.LOCATION.ICON) $(EXIF.FLASH.ICON) $(SIDECAR_TXT) |  | see manual to know all the tags you can use. [`plugins/lighttable/extended_pattern`] |
| pattern for the thumbnail tooltip (empty to disable) | text entry |  | ltbgt$(FILE_NAME).$(FILE_EXTENSION)lt/bgt$(NL)$(EXIF.DATE.REGIONAL) $(EXIF.TIME.REGIONAL) $(GPS.LOCATION.ICON) $(EXIF.FLASH.ICON)$(NL)ltbgt$(EXIF.EXPOSURE)lt/bgt • ltbgtf/$(EXIF.APERTURE)lt/bgt • ltbgt$(EXIF.FOCAL.LENGTH)lt/bgtmm • ISO ltbgt$(EXIF.ISO)lt/bgt |  | see manual to know all the tags you can use. [`plugins/lighttable/thumbnail_tooltip_pattern`] |


### 6.4 darkroom

![prefs darkroom](screenshots/prefs_darkroom.png)

#### general

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| middle mouse button zooms to 200% | checkbox |  | true |  | if enabled, the zoom level will cycle between 100%, 200% and fit to viewport on middle mouse clicks. if disabled, it will toggle between viewport size and 100%, and the 'ctrl' key can be used to control the zoom level. [`darkroom/mouse/middle_button_cycle_zoom_to_200_percent`] |
| pattern for the image information line | text entry |  | $(EXIF.EXPOSURE) • f/$(EXIF.APERTURE) • $(EXIF.FOCAL.LENGTH) mm • ISO $(EXIF.ISO) $(GPS.LOCATION.ICON) $(EXIF.FLASH.ICON) |  | see manual for a list of the tags you can use. [`plugins/darkroom/image_infos_pattern`] |
| position of the image information line | combobox | top left; top right; top center; bottom; hidden | bottom |  | [`plugins/darkroom/image_infos_position`] |
| border around image in darkroom mode | spin / number |  | 10 |  | process the image in darkroom mode with a small border. set to 0 if you don't want any border. [`plugins/darkroom/ui/border_size`] |
| show scrollbars for central view | checkbox |  | false |  | defines whether scrollbars should be displayed [`darkroom/ui/scrollbars`] |
| show loading screen between images | checkbox |  | true |  | show gray loading screen when navigating between images in the darkroom disable to just show a toast message [`darkroom/ui/loading_screen`] |

#### modules

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| display of individual color channels | combobox | false color; grayscale | false color |  | defines how color channels are displayed when activated in the parametric masks feature. [`channel_display`] |
| hide built-in presets for processing modules | checkbox |  | false |  | hide built-in presets of processing modules in presets menu. [`plugins/darkroom/hide_default_presets`] |
| show the guides widget in modules UI | checkbox |  | true |  | show the guides widget in modules UI [`plugins/darkroom/show_guides_in_ui`] |
| expand a single processing module at a time | checkbox |  | true |  | this option toggles the behavior of shift clicking in darkroom mode [`darkroom/ui/single_module`] |
| only collapse modules in current group | checkbox |  | true |  | if only expanding a single module at a time, only collapse other modules in the current group - ignore modules in other groups [`darkroom/ui/single_module_group_only`] |
| expand the module when it is activated, and collapse it when disabled | checkbox |  | false |  | this option allows to expand or collapse automatically the module when it is enabled or disabled. [`darkroom/ui/activate_expand`] |
| scroll processing modules to the top when expanded | checkbox |  | true |  | when this option is enabled then darktable will try to scroll the module to the top of the visible list [`darkroom/ui/scroll_to_module`] |
| swap the utility and processing modules panels | checkbox |  | false |  | move the list of processing modules to the left of the screen [`plugins/darkroom/panel_swap`] |
| show right-side buttons in processing module headers | combobox | always; active; dim; auto; fade; fit; smooth; glide | always |  | when the mouse is not over a module, the multi-instance, reset and preset buttons can be hidden:  - 'always': always show all buttons,  - 'active': only show the buttons when the mouse is over the module,  - 'dim': butto... [`darkroom/ui/hide_header_buttons`] |
| prompt for name on addition of new instance | checkbox |  | false |  | if enabled, a rename prompt will be present for each new module instance (either new instance or duplicate) [`darkroom/ui/rename_new_instance`] |


### 6.5 processing

![prefs processing](screenshots/prefs_processing.png)

#### image processing

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| always use LittleCMS 2 to apply output color profile | checkbox |  | false |  | this is slower than the default. [`plugins/lighttable/export/force_lcms2`] |
| pixel interpolator (warp) | combobox | bilinear; bicubic; lanczos2 | bicubic |  | pixel interpolator used in modules for rotation, lens correction, liquify, cropping and final scaling (bilinear, bicubic, lanczos2). [`plugins/lighttable/export/pixel_interpolator_warp`] |
| pixel interpolator (scaling) | combobox | bilinear; bicubic; lanczos2; lanczos3 | lanczos3 |  | pixel interpolator used for scaling (bilinear, bicubic, lanczos2, lanczos3). [`plugins/lighttable/export/pixel_interpolator`] |
| LUT 3D root folder | folder chooser |  | $(home) |  | (restart) this folder (and sub-folders) contains LUT files used by LUT 3D module. (restart required) [`plugins/darkroom/lut3d/def_path`] |
| raster mask files root folder | folder chooser |  | $(home) |  | (restart) this folder (and sub-folders) contains PFM/PNG files used by the raster mask import module. (restart required) [`plugins/darkroom/segments/def_path`] |
| auto-apply pixel workflow defaults | combobox | scene-referred (sigmoid); scene-referred (filmic); scene-referred (AgX); scene-referred (spektrafilm); display-referred (legacy); none | scene-referred (sigmoid) |  | selects which workflow will be used by default in the darkroom  <b>scene-referred (sigmoid)</b> modern workflow, fewer tonemapper controls  <b>scene-referred (filmic)</b> modern workflow, more tone mapping controls  <b>s... [`plugins/darkroom/workflow`] |
| auto-apply per camera basecurve presets | checkbox |  | false |  | use the per-camera basecurve by default instead of the generic manufacturer one if there is one available. (restart required) this option is taken into account when the \"auto-apply pixel workflow defaults\" is set to \"... [`plugins/darkroom/basecurve/auto_apply_percamera_presets`] |
| detect monochrome previews | checkbox |  | false |  | many monochrome images can be identified via EXIF and preview data. beware: this slows down imports and reading of EXIF data [`ui/detect_mono_exif`] |
| show warning messages | checkbox |  | true |  | display messages in modules to warn beginner users when non-standard and possibly harmful settings are used in the pipeline. these messages can be false-positive and should be disregarded if you know what you are doing. ... [`plugins/darkroom/show_warnings`] |

#### HDR alignment

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| auto-align frames when merging HDR brackets | checkbox |  | true |  | register and warp exposure brackets onto a reference frame before merging, removing ghosting caused by a shaky tripod or handheld shots. only effective when darktable is built with OpenCV. [`plugins/lighttable/hdr_merge_auto_align`] |
| pick the HDR alignment reference automatically | checkbox |  | false |  | before merging, examine every bracket and align to the one richest in detail instead of the first frame. improves alignment when the first exposure is a poor template, at the cost of one extra decode pass over the frames... [`plugins/lighttable/hdr_merge_auto_reference`] |
| alignment detail (proxy scale) | spin / number | 0.25 .. 1.0 | 0.625 |  | fraction of the full sensor resolution at which feature detection and alignment are computed. higher values find more, more distinctive features (better on repetitive or low-contrast scenes) but cost roughly (scale / 0.5... [`plugins/lighttable/hdr_merge_proxy_scale`] |
| shadow lift for feature detection (gamma) | spin / number | 1.0 .. 6.0 | 2.2 |  | display-gamma applied to the linear raw before feature detection, to lift shadow detail into the detector's range. 1.0 disables it. higher values help under-exposed frames but can amplify shadow noise; the percentile str... [`plugins/lighttable/hdr_merge_feature_gamma`] |
| local contrast for feature detection (CLAHE clip) | spin / number | 0.0 .. 16.0 | 0.0 |  | clip limit of the local contrast enhancement (CLAHE) applied before feature detection. 0 disables it. enabling it (e.g. 2.0) helps detect features on extremely under-exposed frames, but on repetitive textures (façades, r... [`plugins/lighttable/hdr_merge_clahe_clip`] |
| feature budget per frame (keypoints) | spin / number | 500 .. 20000 | 5000 |  | maximum number of SIFT keypoints kept per frame after spatial balancing, before matching. balancing both frames to a common budget keeps a feature-dense frame from flooding the matcher with ambiguous candidates. [`plugins/lighttable/hdr_merge_sift_keypoints`] |
| save alignment debug images | checkbox |  | false |  | write per-frame diagnostic images while merging: the feature-detection input, the detected keypoints and all feature matches (green = inlier, red = outlier). saved as Netpbm (.pgm/.ppm) in a darktable_hdr_align_debug fol... [`plugins/lighttable/hdr_merge_debug_images`] |

#### CPU / memory

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| darktable resources | combobox | small; default; large | default |  | defines how much darktable may take from your system resources:  - 'default': darktable takes ~50% of your systems resources, which is enough to be performant.  - 'small': should be used if you are simultaneously running... [`resourcelevel`] |

#### OpenCL GPU acceleration

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| activate OpenCL support | checkbox |  | ${DEFCONFIG_OPENCL} |  | if found, use OpenCL runtime on your system to speed up processing by using your graphics card(s). can be switched on and off at any time. [`opencl`] |
| OpenCL fast mode | checkbox |  | false |  | (restart) if set the OpenCL compiler uses aggressive optimizing for better performance with reduced precision so more differences between CPU and OpenCL are expected. [`opencl_fast`] |
| OpenCL scheduling profile | combobox | default; multiple GPUs; very fast GPU | default |  | defines how preview and full pixelpipe tasks are scheduled on OpenCL enabled systems:  - 'default': GPU processes full and CPU processes preview pipe (adaptable by config parameters),  - 'multiple GPUs': process both pix... [`opencl_scheduling_profile`] |

#### OpenCL drivers

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| Intel GPU | checkbox |  | ${DEFCONFIG_NONAPPLE} |  | (restart) Intel(R) OpenCL Graphics for all supported platforms (vendor provided) [`clplatform_intelropenclhdgraphics`] |
| Nvidia CUDA | checkbox |  | ${DEFCONFIG_NONAPPLE} |  | (restart) Nvidia CUDA based OpenCL (vendor provided) [`clplatform_nvidiacuda`] |
| AMD ROCm | checkbox |  | false |  | (restart) AMD Accelerated Parallel Processing (vendor provided) [`clplatform_amdacceleratedparallelprocessing`] |
| RustiCL | checkbox |  | ${DEFCONFIG_NONAPPLE} |  | (restart) RustiCL Mesa OpenCL. if you want to use this, you should disable the vendor driver [`clplatform_rusticl`] |
| Apple | checkbox |  | ${DEFCONFIG_APPLE} |  | (restart) Apple OpenCL (vendor provided) [`clplatform_apple`] |
| PoCL | checkbox |  | false |  | (restart) portable computing language, runs OpenCL on the CPU. usually slower than darktable's own CPU code, mostly useful for testing. the only platform allowed to use CPU devices [`clplatform_portablecomputinglanguage`] |
| Microsoft OpenCLOn12 | checkbox |  | false |  | (restart) Microsoft OpenCLOn12, only use this if the vendor provided driver does not work or there is none provided. [`clplatform_openclon12`] |
| other platforms | checkbox |  | false |  | (restart) if set, all unspecified platforms are accepted. only do this if no vendor driver is available [`clplatform_other`] |

#### OpenCL devices

One row per detected OpenCL device (built at runtime): device enable, headroom; none on this headless build.


### 6.6 security

![prefs security](screenshots/prefs_security.png)

#### general

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| ask before removing images from the library | checkbox |  | true |  | always ask the user before removing image information from the library [`ask_before_remove`] |
| ask before deleting images from disk | checkbox |  | true |  | always ask the user before any image file is deleted [`ask_before_delete`] |
| ask before discarding history stack | checkbox |  | true |  | always ask the user before history stack is discarded on any image [`ask_before_discard`] |
| try to use trash when deleting images | checkbox |  | true |  | send files to trash instead of permanently deleting files on system that supports it [`send_to_trash`] |
| ask before moving images from film roll folder | checkbox |  | true |  | always ask the user before any image file is moved. [`ask_before_move`] |
| ask before copying images to new film roll folder | checkbox |  | true |  | always ask the user before any image file is copied. [`ask_before_copy`] |
| ask before removing empty folders | checkbox |  | false |  | always ask the user before removing any empty folder. this can happen after moving or deleting images. [`ask_before_rmdir`] |
| ask before deleting a tag | checkbox |  | true |  | [`plugins/lighttable/tagging/ask_before_delete_tag`] |
| ask before deleting a style | checkbox |  | true |  | [`plugins/lighttable/style/ask_before_delete_style`] |
| ask before deleting a preset | checkbox |  | true |  | will ask for confirmation before deleting or overwriting a preset [`plugins/lighttable/preset/ask_before_delete_preset`] |
| ask before exporting in overwrite mode | checkbox |  | true |  | will ask for confirmation before exporting files in overwrite mode [`plugins/lighttable/export/ask_before_export_overwrite`] |

#### other

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| password storage backend to use | combobox | auto; none; libsecret; kwallet; apple_keychain; windows_credentials | auto |  | (restart) the storage backend for password storage: auto, none, libsecret, kwallet, apple_keychain, windows_credentials [`plugins/pwstorage/pwstorage_backend`] |
| auto login to storage server | checkbox |  | false |  | automatically login to the configured storage server. this requires that a password storage backend is set. [`plugins/imageio/storage/export/auto_login`] |
| executable for playing audio files | text entry |  | ${DEFCONFIG_AUDIOPLAYER} |  | this external program is used to play audio files some cameras record to keep notes for images [`plugins/lighttable/audio_player`] |


### 6.7 storage

![prefs storage](screenshots/prefs_storage.png)

#### database

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| allow for multiple workspaces | checkbox |  | false |  | allow multiple workspaces which can be selected at startup [`database/multiple_workspace`] |
| create database snapshot | combobox | never; once a month; once a week; once a day; on close | once a week |  | database snapshots are created right before closing darktable. options allow you to choose how often to make snapshots:  - 'never': simply don't do snapshots. that way the only snapshots done are mandatory version-upgrad... [`database/create_snapshot`] |
| how many snapshots to keep | spin / number |  | 10 |  | after successfully creating snapshot, how many older snapshots to keep (excluding mandatory version update ones). enter -1 to keep all snapshots keep in mind that snapshots do take some space and you only need the most r... [`database/keep_snapshots`] |

#### XMP sidecar files

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| create XMP files | combobox | never; after edit; on import | on import |  | XMP sidecar files store all editing steps, ratings, tags and color labels alongside your images in an open format readable by other applications, and provide an emergency backup if the database and its backups are lost  ... [`write_sidecar_files`] |
| store XMP tags in compressed format | combobox | never; always; only large entries | only large entries |  | entries in XMP tags can get rather large and may exceed the available space to store the history stack in output files. this option allows XMP tags to be compressed and save space. [`compress_xmp_tags`] |
| auto-save interval | spin / number |  | 10 |  | automatically save history while developing using the given interval (in seconds); set to zero to disable auto-saving. auto-saving might be disabled on slow drives. [`autosave_interval`] |
| look for updated XMP files on startup | checkbox |  | false |  | check file modification times of all XMP files on startup to check if any got updated in the meantime [`run_crawler_on_start`] |


### 6.8 miscellaneous

![prefs misc](screenshots/prefs_misc.png)

#### interface

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| show splash screen at startup | checkbox |  | true |  | display a small window showing the progress of darktable startup before the main window appears [`show_splash_screen`] |
| show welcome screen on next run | checkbox |  | true |  | display the welcome setup screen the next time darktable is launched [`ui/show_welcome_screen`] |
| load default shortcuts at startup | checkbox |  | true |  | load default shortcuts before user settings. switch off to prevent deleted defaults returning [`accel/load_defaults`] |
| scale slider step with min/max | checkbox |  | true |  | vary slider step size with min/max range [`bauhaus/zoom_step`] |
| marker shape | combobox | triangle; circle; diamond; bar | triangle |  | (restart) the shape of the slider marker [`bauhaus/marker_shape`] |
| automatically update module name | checkbox |  | true |  | if enabled, the module name will be automatically updated to match a preset name or a preset instance name if present. [`darkroom/ui/auto_module_name_update`] |
| sort built-in presets first | checkbox |  | true |  | whether to show built-in presets first before user's presets in presets menu. [`modules/default_presets_first`] |
| mouse wheel scrolls modules side panel by default | checkbox |  | false |  | in darktable's darkroom, where you do your edits, all controls are listed on a panel on the right; you can choose whether you want to use the scroll wheel or scroll gesture on your touchpad to scroll the panel, or to cha... [`darkroom/ui/sidebar_scroll_default`] |
| enable touchpad gestures in darkroom | checkbox |  | true |  | use two-finger touchpad gestures in darkroom for panning and pinch-to-zoom. <b>enabled:</b> touchpad pinch gestures zoom the image and two-finger touchpad scrolling pans it; <i>Ctrl+scroll</i> still uses the legacy zoom ... [`darkroom/ui/touchpad_gestures`] |
| constrain darkroom zoom between screen fit and 100% | checkbox |  | true |  | limits scroll-wheel and pinch-to-zoom in the darkroom to the range between screen fit (zoom out) and 100% (zoom in). <b>enabled:</b> zoom is constrained; hold <i>Ctrl</i> while zooming to temporarily lift the limit and z... [`darkroom/ui/constrain_zoom`] |
| always show panels' scrollbars | checkbox |  | true |  | (restart) defines whether the panel scrollbars should be always visible or activated only depending on the content. (restart required) [`panel_scrollbars_always_visible`] |
| duration of the UI transitions in ms | spin / number | 0 .. 1000 | 250 |  | how long the transitions take (in ms) for expanding or collapsing modules and other UI elements [`darkroom/ui/transition_duration`] |
| auto-scroll filmstrip to center on selected image | checkbox |  | true |  | when enabled, the filmstrip in culling mode and in the darkroom automatically scrolls to center on the selected image [`filmstrip/ui/auto_scroll`] |
| position of the scopes module | combobox | left; right | right |  | (restart) position the scopes at the top-left or top-right of the screen [`plugins/darkroom/histogram/panel_position`] |
| method to use for getting the display profile | combobox | all; xatom; colord | all |  | this option allows to force a specific means of getting the current display profile. this is useful when one alternative gives wrong results [`ui_last/display_profile_source`] |
| convert to the display profile in darktable | checkbox |  | false |  | convert images to the display profile in darktable, and do not give them to the color management of the system. use this setting only as a workaround for compositor or driver bugs [`ui_last/display_force_cairo`] |
| display profile file | text entry |  |  |  | the absolute path of an ICC profile. darktable uses this profile as the display profile for both windows, instead of the profile from the system. if the field is empty, or the file is not a readable RGB profile, darktabl... [`ui_last/display_profile_file`] |
| order or exclude MIDI devices | text entry |  |  |  | comma-separated list of device name fragments that if matched load MIDI device at id given by location in list add encoding and number of knobs like 'Loupedeck:127,BeatStep:63:16' prefix with '-' to ignore matching devic... [`plugins/midi/devices`] |

#### tags

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| omit hierarchy in simple tag lists | checkbox |  | false |  | when creating an XMP sidecar file the hierarchical tags are also added as a simple list of non-hierarchical ones to make them visible to some other programs. when this option is checked darktable will only include their ... [`omit_tag_hierarchy`] |

#### shortcuts with multiple instances

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| prefer focused instance | checkbox |  | true |  | where multiple instances of a module are present, apply shortcuts to the instance that has focus if none are focused, the preferences below control rules that are followed (in order) to decide which module instance short... [`accel/prefer_focused`] |
| prefer expanded instances | checkbox |  | false |  | if instances of the module are expanded, ignore collapsed instances [`accel/prefer_expanded`] |
| prefer enabled instances | checkbox |  | false |  | after applying the above rule, if instances of the module are active, ignore inactive instances [`accel/prefer_enabled`] |
| prefer unmasked instances | checkbox |  | false |  | after applying the above rules, if instances of the module are unmasked, ignore masked instances [`accel/prefer_unmasked`] |
| selection order | combobox | first instance; last instance | last instance |  | after applying the above rules, apply the shortcut based on its position in the pixelpipe [`accel/select_order`] |
| allow visual assignment to specific instances | checkbox |  | false |  | when multiple instances are present on an image this allows shortcuts to be visually assigned to those specific instances otherwise shortcuts will always be assigned to the preferred instance [`accel/assign_instance`] |

#### map / geolocalization view

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| pretty print the image location | checkbox |  | true |  | show a more readable representation of the location in the image information module [`plugins/lighttable/metadata_view/pretty_location`] |

#### slideshow view

| Option | Type | Choices / range | Default | Phone app | Notes [config key] |
|---|---|---|---|---|---|
| waiting time between each image in slideshow | spin / number |  | 5 |  | [`slideshow_delay`] |


### 6.9 shortcuts

![prefs shortcuts](screenshots/prefs_shortcuts.png)

Top: tree of all actions (global, views, utility modules, processing modules, Lua scripts, fallbacks) with search; bottom: list of assigned shortcuts (shortcut, action, element, effect, speed, instance) with search, "enable fallbacks" toggle, buttons *restore...* (defaults / start-up / edits), *import...*, *export...*, *?*. Shortcuts can be keys, mouse buttons/scroll/moves with modifiers, MIDI and gamepad. Double-click an action to record a shortcut. The default set is in section 8.

### 6.10 presets

![prefs presets](screenshots/prefs_presets.png)

Tree: module → presets, columns: name, model, maker, lens, ISO, exposure, aperture, focal length, auto (auto-apply). Search, *import...*, *export...* (all presets as .dtpreset files), double-click opens the preset editor (name, description, auto-apply this preset to matching images, only show this preset for matching images, filter: model, maker, lens, ISO range, exposure range, aperture range, focal length range, format: raw/non-raw/HDR/monochrome/color).

### 6.11 Lua options

![prefs lua](screenshots/prefs_lua.png)

| Option | Type | Default | Phone app |
|---|---|---|---|
| check for updated scripts on start up | checkbox | off | |
| disable Lua scripts | checkbox | off | |
| + options registered by installed Lua scripts | various | | |

### 6.12 AI (only when built with `-DUSE_AI=ON`, not in this build)

From `src/gui/preferences_ai.c`: enable AI features, model list with download/remove (models such as denoise and object segmentation), execution provider (CPU / GPU backends), model repository. Matching utility module *neural restore* (`src/libs/neural_restore.c`, darkroom and lighttable): AI denoise / upscale of the selected images.

### 6.13 Other configuration keys

`data/prefs.json` contains all 617 configuration keys; only 114 appear in the preferences dialog. The others are UI state or are set inside utility modules (their ☰ preferences dialogs and popovers listed above).

---

## 7. Dialogs

### 7.1 Import (add to library / copy & import)

![add to library](screenshots/dlg_import_add.png) ![copy & import](screenshots/dlg_import_copy_naming.png) ![copy & import](screenshots/dlg_import_copy.png)

The first use of *copy & import* shows a one-time warning asking to check the base directory naming pattern (buttons: come back & check / understood & done).

| Control | Type | Choices | Default | Phone app |
|---|---|---|---|---|
| places | list + add (+) / remove (-) / help | home, mounted volumes, user-added folders | home | |
| folders | tree | sub-folders of the place; ▼ menu: sort order, show hidden | root | |
| select only new images | checkbox | | on | |
| recursive directory | checkbox | | off | |
| ignore non-raw images | checkbox | | off | |
| file list | table | check, name, modified date (sortable), thumbnail eye toggle | | |
| select all / select none / select new | buttons | | | |
| (copy & import) import job | text entry | | no_name | |
| (copy & import) naming rules: override today's date | text entry | date | empty | |
| (copy & import) base filmroll's directory | entry + folder button | variables | $(PICTURES_FOLDER)/Darktable | |
| (copy & import) filmroll name | entry | variables | $(YEAR)$(MONTH)$(DAY)_$(JOBCODE) | |
| (copy & import) keep original filename | checkbox | | off | |
| (copy & import) file naming pattern | entry | variables | $(YEAR)$(MONTH)$(DAY)_$(SEQUENCE).$(FILE_EXTENSION) | |
| keep this window open | checkbox | | off | |
| ?, cancel, add to library / copy & import | buttons | | | |

The import parameters (rating, metadata, tags) are in the import utility module (2.3).

### 7.2 Collections and tagging preferences

![collections settings](screenshots/dlg_collect_prefs.png) ![tagging settings](screenshots/dlg_tagging_prefs.png) ![metadata settings](screenshots/dlg_metadata_prefs.png)

### 7.3 Selective copy / paste and history

![selective copy](screenshots/dlg_selective_copy.png) ![discard history](screenshots/dlg_discard_history.png)

Columns: include, reset (paste with module defaults), on/off state, item (module + instance), mask (has mask). Module order checkbox. Buttons: ?, select all, select none, cancel, ok. Confirmation dialogs (delete history, remove images, delete files, overwrite on export...) are controlled by the *security* preferences.

### 7.4 Styles: create / edit

![create style](screenshots/dlg_style_create.png) ![edit style](screenshots/dlg_style_edit.png)

| Control | Type | Default | Phone app |
|---|---|---|---|
| name | text entry | | |
| description | text entry | | |
| item list: include, reset, on/off, item, mask | checkboxes | all included | |
| module order (v5.0 RAW) | checkbox row | included | |
| (edit) create duplicate (save as new style) | checkbox | off | |
| (edit) update list: new items from the current image's history | checkboxes | | |
| ?, select all, select none, cancel, save | buttons | | |

Styles are also applied from darkroom (bottom-left styles button, hover preview), from the export module (style + append/replace), and by `global/styles/...` shortcuts. Import/export use `.dtstyle` files.

### 7.5 Export metadata configuration

![export metadata](screenshots/dlg_export_metadata.png) ![select tag](screenshots/dlg_export_metadata_add.png)

| Control | Type | Default | Phone app |
|---|---|---|---|
| EXIF data | checkbox | on | |
| metadata | checkbox | on | |
| geo tags | checkbox | on | |
| tags | checkbox | on | |
| private tags (sub-option of tags) | checkbox | off | |
| synonyms | checkbox | off | |
| omit hierarchy | checkbox | off | |
| hierarchical tags | checkbox | off | |
| develop history | checkbox | on | |
| per metadata settings: list of (redefined tag, formula) | table, + / - | empty | |
| select tag (from +): searchable list of all Exif/Iptc/Xmp tags with type | dialog | | |

### 7.6 Module group layouts (manage presets)

![manage module layouts](screenshots/dlg_modulegroups_manage.png)

| Control | Type | Choices | Default | Phone app |
|---|---|---|---|---|
| preset | combobox | modules: all, search only, workflow: beginner, workflow: display-referred, workflow: scene-referred, user presets | workflow: scene-referred | |
| remove / duplicate / rename / new | buttons | built-in presets are read-only | | |
| show search line | checkbox | | on | |
| show quick access panel | checkbox | | on | |
| show all history modules in active group | checkbox | | off | |
| auto-apply this preset (+ gear: workflow rules) | checkbox | | off | |
| quick access column: list of widgets (module + widget) with + to add | list | | per preset | |
| group columns: icon, name, list of modules, + / - | editable | | per preset | |

### 7.7 Other dialogs seen

* collection history popup (`lt_collect_history`): ![collect history](screenshots/lt_collect_history.png)
* *create HDR*, *move...*, *copy...*: folder chooser / progress only.
* *apply GPX track file...*: file chooser with time zone and preview.
* *tag edit*, *rename path*, *create tag*: small entry dialogs.
* *preset edit* (from module ☰ "edit this preset..." or preferences/presets): see 6.10.

---

## 8. Default keyboard and mouse shortcuts

Generated from `shortcutsrc.defaults` of this build (actions named as in the shortcuts tab).

| Default key / mouse | Action → element/effect | Phone app |
|---|---|---|
| None + left | fallbacks/utility module |  |
| None + left + double | fallbacks/utility module → reset |  |
| None + right | fallbacks/utility module → presets |  |
| None + left | fallbacks/processing module → enable |  |
| None + left + long | fallbacks/processing module → focus |  |
| None + left + double | fallbacks/processing module → reset |  |
| None + right | fallbacks/processing module → presets |  |
| None + right + double | fallbacks/processing module → instance |  |
| None + shift | fallbacks/value → *10 |  |
| None + ctrl | fallbacks/value → *0.1 |  |
| None + shift + ctrl | fallbacks/value → *10 |  |
| None + horizontal | fallbacks/value → *0.1 |  |
| None + vertical | fallbacks/value → *10 |  |
| None + left + double | fallbacks/value → reset |  |
| None + vertical + left + double | fallbacks/value → top |  |
| None + scroll | fallbacks/dropdown → *-1 |  |
| None + vertical | fallbacks/dropdown → *-1 |  |
| None + left | fallbacks/dropdown → button |  |
| None + ctrl + left | fallbacks/dropdown → button → ctrl-toggle |  |
| None + left + double | fallbacks/dropdown → reset |  |
| None + shift + ctrl | fallbacks/slider → force → *10 |  |
| None + left | fallbacks/slider → button |  |
| None + ctrl + left | fallbacks/slider → button → ctrl-toggle |  |
| None + vertical + right | fallbacks/slider → zoom |  |
| None + ctrl | fallbacks/button → ctrl-activate |  |
| None + right | fallbacks/button → right-activate |  |
| None + long | fallbacks/button → right-activate |  |
| None + ctrl | fallbacks/toggle → ctrl-toggle |  |
| None + right | fallbacks/toggle → right-toggle |  |
| None + long | fallbacks/toggle → right-toggle |  |
| None + shift | fallbacks/contrast equalizer → reset |  |
| None + ctrl | fallbacks/contrast equalizer → bottom |  |
| None + shift | fallbacks/move → select |  |
| space | views/slideshow/start and stop |  |
| space | views/darkroom/image forward |  |
| minus | views/slideshow/speed up |  |
| minus + ctrl | views/darkroom/zoom out |  |
| period + shift | views/darkroom/increase brush opacity |  |
| 1 + alt | views/darkroom/zoom close-up |  |
| 2 + alt | views/darkroom/zoom → item:fill |  |
| 3 + alt | views/darkroom/zoom → item:fit |  |
| less | views/darkroom/decrease brush opacity |  |
| equal + shift | views/slideshow/slow down |  |
| equal + shift + ctrl | views/darkroom/zoom in |  |
| bracketleft | iop/flip/rotate 90 degrees CCW |  |
| bracketleft + shift | views/darkroom/decrease brush hardness |  |
| bracketleft + alt | iop/ashift/rotation → up |  |
| bracketright | iop/flip/rotate 90 degrees CW |  |
| bracketright + shift | views/darkroom/increase brush hardness |  |
| bracketright + alt | iop/ashift/rotation → down |  |
| a | views/darkroom/force pan@<zoom@<rotate with mouse |  |
| a + ctrl | views/thumbtable/select all |  |
| a + shift + ctrl | views/thumbtable/select none |  |
| b + ctrl | views/darkroom/color assessment |  |
| b + alt | views/darkroom/color assessment second preview |  |
| c | iop/crop |  |
| c + ctrl | views/thumbtable/copy history |  |
| c + shift + ctrl | views/thumbtable/copy history parts |  |
| d + ctrl | views/thumbtable/duplicate image |  |
| d + shift + ctrl | views/thumbtable/duplicate image virgin |  |
| e | iop/exposure/exposure |  |
| g | views/darkroom/guide lines/toggle |  |
| g + ctrl | views/darkroom/gamut check |  |
| h + shift + ctrl | views/darkroom/histogram/hide histogram |  |
| h + shift + ctrl | views/tethering/hide histogram |  |
| i + ctrl | views/thumbtable/invert selection |  |
| n + shift + ctrl | views/darkroom/hide navigation thumbnail |  |
| o | views/darkroom/overexposed/toggle |  |
| o + shift | views/darkroom/raw overexposed/toggle |  |
| o + ctrl | views/darkroom/cycle overlay colors |  |
| p + ctrl | lib/print_settings/print |  |
| r + alt | iop/ashift/rotation |  |
| s + shift | lib/map_settings/thumbnail display |  |
| s + ctrl | views/darkroom/softproof |  |
| s + ctrl | lib/map_settings/filtered images |  |
| v | lib/live_view/toggle live view |  |
| v + ctrl | views/thumbtable/paste history |  |
| v + shift + ctrl | views/thumbtable/paste history parts |  |
| w | views/darkroom/full preview |  |
| w | lib/live_view/zoom live view |  |
| x + ctrl | views/darkroom/synchronize selection |  |
| y + ctrl | views/map/redo |  |
| y + ctrl | views/darkroom/redo |  |
| z + ctrl | views/map/undo |  |
| z + ctrl | views/darkroom/undo |  |
| BackSpace | views/darkroom/image back |  |
| Escape | views/slideshow/exit slideshow |  |
| Left | views/map/scroll left |  |
| Left | views/slideshow/step back |  |
| Left | views/darkroom/move/horizontal → down |  |
| Left + ctrl | views/map/scroll left wide |  |
| Up | views/map/scroll up |  |
| Up | views/slideshow/slow down |  |
| Up | views/darkroom/move/vertical → up |  |
| Up + ctrl | views/map/scroll up wide |  |
| Right | views/map/scroll right |  |
| Right | views/slideshow/step forward |  |
| Right | views/darkroom/move/horizontal → up |  |
| Right + ctrl | views/map/scroll right wide |  |
| Down | views/map/scroll down |  |
| Down | views/slideshow/speed up |  |
| Down | views/darkroom/move/vertical → down |  |
| Down + ctrl | views/map/scroll down wide |  |
| KP_Add | views/slideshow/slow down |  |
| KP_Subtract | views/slideshow/speed up |  |
| Delete | iop/blend/masks/delete selection |  |
| space | views/lighttable/select toggle image |  |
| comma + ctrl | global/preferences |  |
| minus + ctrl | views/lighttable/zoom out |  |
| minus + alt | views/lighttable/zoom min |  |
| 0 | views/thumbtable/rating |  |
| 1 | views/thumbtable/rating → one |  |
| 2 | views/thumbtable/rating → two |  |
| 3 | views/thumbtable/rating → three |  |
| 4 | views/thumbtable/rating → four |  |
| 5 | views/thumbtable/rating → five |  |
| less | views/lighttable/toggle culling zoom mode |  |
| equal + shift + ctrl | views/lighttable/zoom in |  |
| equal + shift + alt | views/lighttable/zoom max |  |
| bracketleft | lib/timeline/start selection |  |
| bracketright | lib/timeline/stop selection |  |
| a + ctrl | lib/select/select all |  |
| a + shift + ctrl | lib/select/select none |  |
| b | global/panels/collapsing controls |  |
| b + shift + ctrl | global/panels/bottom |  |
| c + ctrl | lib/copy_history/copy |  |
| c + shift + ctrl | lib/copy_history/selective copy... |  |
| d | global/switch views/darkroom |  |
| d + ctrl | lib/image/duplicate |  |
| d + shift + ctrl | lib/image/duplicate virgin |  |
| e + ctrl | lib/export/start export |  |
| f | views/lighttable/preview → toggle |  |
| f + shift | views/lighttable/preview → no restriction → toggle |  |
| f + ctrl | global/panels/filmstrip and timeline |  |
| f + shift + ctrl | global/toggle focus peaking |  |
| g + ctrl | lib/image/group |  |
| g + shift + ctrl | lib/image/ungroup |  |
| h | global/show accels window |  |
| h + ctrl | global/panels/header |  |
| i | views/lighttable/show infos |  |
| i + ctrl | lib/select/invert selection |  |
| i + shift + ctrl | lib/import/copy & import... |  |
| i + shift + ctrl + alt | global/reinitialise input devices |  |
| j + ctrl | lib/metadata_view/jump to film roll |  |
| k + ctrl | lib/collect/history |  |
| k + shift + ctrl | lib/collect/jump back to previous collection |  |
| l | global/switch views/lighttable |  |
| l + shift + ctrl | global/panels/left |  |
| m | global/switch views/map |  |
| p | global/switch views/print |  |
| q + ctrl | global/quit |  |
| r | views/thumbtable/rating → reject |  |
| r + ctrl | views/lighttable/toggle culling restricted |  |
| r + shift + ctrl | global/panels/right |  |
| s | global/switch views/slideshow |  |
| t | global/switch views/tethering |  |
| t + shift | global/toggle tooltip visibility |  |
| t + ctrl | lib/tagging/tag |  |
| t + shift + ctrl | global/panels/top |  |
| t + alt | lib/tagging/redo last tag |  |
| v + ctrl | lib/copy_history/paste |  |
| v + shift + ctrl | lib/copy_history/selective paste... |  |
| w | views/lighttable/preview |  |
| w + ctrl | views/lighttable/preview → focus detection |  |
| x | views/lighttable/toggle culling mode → toggle |  |
| x + shift | views/lighttable/toggle culling mode → no restriction → toggle |  |
| x + ctrl | views/lighttable/toggle culling dynamic mode |  |
| y + ctrl | views/lighttable/redo |  |
| z + ctrl | views/lighttable/undo |  |
| Tab | global/panels/all |  |
| Return | views/lighttable/select single image |  |
| Escape | views/lighttable/exit current layout |  |
| Escape + alt | views/lighttable/move/leave → next |  |
| Home | views/lighttable/move/whole → previous |  |
| Home + shift | views/lighttable/move/whole → select → previous |  |
| Left | views/lighttable/move/horizontal → previous |  |
| Left + shift | views/lighttable/move/horizontal → select → previous |  |
| Up | views/lighttable/move/vertical → next |  |
| Up + shift | views/lighttable/move/vertical → select → next |  |
| Right | views/lighttable/move/horizontal → next |  |
| Right + shift | views/lighttable/move/horizontal → select → next |  |
| Down | views/lighttable/move/vertical → previous |  |
| Down + shift | views/lighttable/move/vertical → select → previous |  |
| Page_Up | views/lighttable/move/page → next |  |
| Page_Up + shift | views/lighttable/move/page → select → next |  |
| Page_Down | views/lighttable/move/page → previous |  |
| Page_Down + shift | views/lighttable/move/page → select → previous |  |
| End | views/lighttable/move/whole → next |  |
| End + shift | views/lighttable/move/whole → select → next |  |
| F1 | views/thumbtable/color label → red |  |
| F1 + shift | lib/filtering/rules/color label → red |  |
| F2 | views/thumbtable/color label → yellow |  |
| F2 + shift | lib/filtering/rules/color label → yellow |  |
| F3 | views/thumbtable/color label → green |  |
| F3 + shift | lib/filtering/rules/color label → green |  |
| F4 | views/thumbtable/color label → blue |  |
| F4 + shift | lib/filtering/rules/color label → blue |  |
| F5 | views/thumbtable/color label → purple |  |
| F5 + shift | lib/filtering/rules/color label → purple |  |
| F11 | global/fullscreen |  |
| Delete | lib/image/remove |  |


*Generated by `tools/make_inventory.py` from `tools/inventory_text.md` and `data/`.*
