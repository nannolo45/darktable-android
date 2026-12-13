# Desktop darktable: user-interface inventory

Reference list of every user-facing option of **desktop darktable**, for comparison with the Android port. Each table has an empty **Phone app** column to be filled in.

**Version used:** darktable `5.7.0+2306~g04477d32a`, upstream commit `04477d32a00cc5abaea36d5bee084eb40c6eabb2` (master, 18 Nov 2026; the same commit the Android port pins). Built from source with GCC 13.3 on Ubuntu 24.04 (x86_64), `cmake -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=/opt/darktable -DBUILD_TESTING=OFF`. Optional features found and enabled: Lua 5.4, OpenCL (no device present), map (osm-gps-map), colord, GraphicsMagick, GMIC, libavif, libheif, JPEG XL, OpenEXR, WebP, libsecret, PortMIDI, SDL2. `USE_AI` is **off** (it is off by default and the nightly CI does not enable it), so the AI parts (neural restore utility module, AI preferences tab, AI object mask shape) are listed from source only.

Run under Xvfb at 1920x1080 with a fresh `--configdir`, openbox window manager, the default "darktable-elegant-grey" theme, English UI, tooltips switched off for clean screenshots. Test images: the public raw files of darktable's integration test repository (darktable-org/darktable-tests, submodule `src/tests/integration`) (`mire1.cr2` Canon EOS 40D, `hlrecovery.arw` Sony RX100 III, `xtransIV.raf` Fujifilm X-T3) and two JPEGs exported from them (one geotagged with exiftool). raw.pixls.us and Wikimedia were not reachable from the build machine.

Screenshots: {{COUNT}} PNG files in [`screenshots/`](screenshots/) (pngquant, at most ~200 KB each).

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

@@ACTIONS {"prefix": "global", "skip": ["styles/"]}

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

@@ACTIONS {"prefix": "views/lighttable"}

Thumbnail table actions (apply to hovered or selected images in lighttable, filmstrip, culling):

@@ACTIONS {"prefix": "views/thumbtable"}

### 2.3 Left panel

@@LIB {"title": "import", "id": "import", "shots": ["lt_lib_import", "lt_import_parameters"], "files": ["src/libs/import.c"], "intro": "Buttons *add to library...* and *copy & import...* open the import dialog (section 7.1); camera buttons appear when a camera is detected. The *parameters* expander (no actions) holds:", "rows": [["parameters/ignore EXIF rating", "checkbox", "", "off"], ["parameters/initial rating", "spin", "0 .. 5", "1"], ["parameters/apply metadata", "checkbox", "", "off"], ["parameters/metadata presets: title, description, creator, publisher, rights, notes, version name, preserved filename", "text entries (+ per-field visibility via metadata preferences)", "", "empty"], ["parameters/tag presets: tags", "text entry", "comma separated", "empty"]]}

@@LIB {"title": "collections", "id": "collect", "shots": ["lt_lib_collect", "lt_collect_properties", "lt_collect_rule_menu", "dlg_collect_prefs"], "files": ["src/libs/collect.c"], "intro": "One or more rules; each rule = property combobox + text/pattern entry + rule menu (▼). The list below shows the values for the property (tree for folders/tags/dates). Properties (combobox, no action):\n\n* **files**: film roll, folder, filename\n* **metadata**: tag, rating, color label, geotagging, title, description, creator, publisher, rights, notes, version name, preserved filename\n* **times**: capture date, capture month, capture time, import time, modification time, export time, print time\n* **capture details**: camera, lens, aperture, exposure, exposure bias, focal length, ISO, aspect ratio, white balance, flash, exposure program, metering mode\n* **darktable**: group, local copy, history, module, module order\n\nRule menu: clear this rule, narrow down search (AND), add more images (OR), exclude images (AND NOT). Header ☰ → preferences: do not set the 'uncategorized' entry for tags, tags case sensitivity (sensitive/insensitive), number of collections to be stored (10), number of folder levels to show in lists (1), sort film rolls by (import time / folder name / display name). Header extra button: sort order of the list (ascending/descending).", "rows": [["rule/property", "combobox", "see list above", "film roll"], ["rule/pattern", "text entry (wildcards %, ranges for numbers/dates)", "", "empty"], ["rule/rule menu", "menu", "clear this rule; narrow down search; add more images; exclude images", ""], ["rule/value list", "list or tree with counts (single or double click selects; ctrl/shift for multiple)", "", ""], ["sort order of list", "toggle button", "ascending / descending", ""]]}

@@LIB {"title": "recently used collections", "id": "recentcollect", "shots": [], "intro": "Hidden by default since 4.x (the history button in *collections* replaces it); can be shown via the modules list. Lists the last N collections (N = *number of collections to be stored*), one button each.", "rows": [["history (button in collections)", "popup list", "last 10 collections", ""]]}

@@LIB {"title": "collection filters", "id": "filtering", "shots": ["lt_lib_filtering"], "files": ["src/libs/filtering.c", "src/libs/filters/rating.c", "src/libs/filters/history.c"], "intro": "A list of filter rules (each: and/or/and not combinator, property, widget, remove, pin to top bar, on/off) and sort rules. Rule properties: files (filename, folder... ), metadata (rating range, color label, text search, tags...), times (date range histograms), capture details (aperture, exposure, focal length, ISO, exposure bias - range widgets), darktable (history, module order, local copy, duplicates, grouping). Each rule can be shown in the top bar.", "rows": [["rule combinator", "combobox", "and, or, and not", "and"], ["new rule", "button + menu", "list of rule properties", ""], ["new sort", "button + menu", "files, times, metadata, darktable sort keys", ""]]}

@@LIB {"title": "image information", "id": "metadata_view", "shots": ["lt_lib_metadata_view"], "intro": "Read-only list. Fields: filmroll, image id, group id, filename, version, full path, local copy, import/change/export/print timestamp, flags, model, maker, lens, aperture, exposure, exposure bias, exposure program, white balance, flash, metering mode, focal length, 35mm equiv focal length, crop factor, focus distance, ISO, datetime, width, height, export width, export height, latitude, longitude, elevation, tags, categories, title, description, creator, publisher, rights, notes, version name, preserved filename. Header ☰ → preferences: choose visible fields and their order.", "rows": []}

### 2.4 Right panel

@@LIB {"title": "selection", "id": "select", "shots": ["lt_lib_select"]}

@@LIB {"title": "actions on selection", "id": "image", "shots": ["lt_lib_image", "lt_actions_images", "lt_actions_metadata"], "files": ["src/libs/image.c"], "intro": "Two tabs: *images* (remove, delete (trash), move..., copy..., create HDR, duplicate, rotate CCW/CW, reset rotation, copy locally, resync local copy, group, ungroup) and *metadata* (copy/paste/clear of ratings, colors, tags, geo tags, metadata; mode merge/overwrite; refresh EXIF; monochrome / color flag)."}

@@LIB {"title": "history stack", "id": "copy_history", "shots": ["lt_lib_copy_history", "dlg_selective_copy", "dlg_discard_history"], "intro": "Copy/paste of processing history between images. *selective copy...* / *selective paste...* open the module chooser (section 7.3); the paste mode (append/overwrite) is set in preferences / the module ☰ menu. *load sidecar file...* applies an XMP; *write sidecar files* forces XMP writing."}

@@LIB {"title": "styles", "id": "styles", "shots": ["lt_lib_styles", "lt_styles_tree", "lt_styles_mode", "dlg_style_create", "dlg_style_edit"], "files": ["src/libs/styles.c"], "intro": "Tree of styles (folders by `|` in the name), filter entry, hover preview (unless *hide preview*), *create duplicate* (apply to a duplicate), mode append/overwrite, create/edit/remove/import/export/apply. The create/edit dialogs are in section 7.4.", "notes": {"mode": ["append, overwrite", "append"]}}

@@LIB {"title": "metadata editor", "id": "metadata", "shots": ["lt_lib_metadata", "lt_metadata_presets_menu", "dlg_metadata_prefs"], "intro": "Text fields with multi-image editing (shows <leave unchanged> for mixed values), apply/cancel. Presets: all rights reserved, CC BY, CC BY-NC, CC BY-NC-ND, CC BY-NC-SA, CC BY-ND, CC BY-SA. ☰ → preferences: per field (XMP tag) display name, visible, private (not exported)."}

@@LIB {"title": "tagging", "id": "tagging", "shots": ["lt_lib_tagging", "lt_tagging_list", "lt_tagging_tree", "lt_tagging_dict_menu", "dlg_tagging_prefs"], "intro": "Top list: tags attached to the selected/hovered images (with counts; hide darktable internal tags toggle, sort toggle, detach). Entry: type to filter / create (`a|b|c` hierarchy, Enter creates and attaches). Bottom list: the tag dictionary (list or tree view, suggestions toggle), attach on double-click, right-click menu (attach, detach, create tag..., delete tag, delete node, edit..., change path..., set as a tag, copy to entry, copy to clipboard, go to tag collection). Buttons: new, import... (Lightroom keyword file), export.... Tag properties (edit dialog): name, private, category, synonyms. ☰ → preferences: suggested tags level of confidence (50), number of recently attached tags (20)."}

@@LIB {"title": "geotagging", "id": "geotagging", "shots": ["lt_lib_geotagging"], "intro": "Date/time of selected image, original date/time, date/time offset, apply offset, apply date/time, camera time zone, apply GPX track file... (file chooser with preview of matched images and track)."}

@@LIB {"title": "export", "id": "export", "shots": ["lt_lib_export", "lt_export_combo_storage", "lt_export_combo_onconflict", "lt_export_combo_format", "lt_export_combo_setsize", "lt_export_combo_upscale", "lt_export_combo_hqresample", "lt_export_combo_profile", "lt_export_combo_intent", "lt_export_multipreset", "dlg_export_metadata", "dlg_export_metadata_add"], "files": ["src/libs/export.c", "src/imageio/storage/disk.c", "src/imageio/storage/piwigo.c", "src/imageio/format/avif.c", "src/imageio/format/heif.c", "src/imageio/format/jpeg.c", "src/imageio/format/j2k.c", "src/imageio/format/jxl.c", "src/imageio/format/exr.cc", "src/imageio/format/pdf.c", "src/imageio/format/png.c", "src/imageio/format/tiff.c", "src/imageio/format/webp.c", "src/imageio/format/xcf.c"], "intro": "Three sections: **storage options** (target storage + its settings), **format options** (file format + its settings), **global options**; then *start export* and the *multi-preset export* expander (pick several export presets and run them in one batch: *start batch export*). ☰ → *preferences...* opens the metadata export dialog (section 7.5; a single page, no tabs in this version).\n\nTarget storages: file on disk, LaTeX book template, Piwigo, copy to clipboard, send as email, website gallery. File formats: AVIF, HEIF, JPEG (8-bit), JPEG 2000 (12-bit), JPEG XL, OpenEXR, PDF, PFM, PNG, PPM (16-bit), TIFF, WebP, XCF, copy (1:1 copy of the source file, global options ignored).", "notes": {"target storage": ["file on disk, LaTeX book template, Piwigo, copy to clipboard, send as email, website gallery", "file on disk"], "file format": ["AVIF, HEIF, JPEG (8-bit), JPEG 2000 (12-bit), JPEG XL, OpenEXR, PDF, PFM, PNG, PPM (16-bit), TIFF, WebP, XCF, copy", "JPEG (8-bit)"], "storage/disk/path": ["variables $(...), folder button", "$(FILE_FOLDER)/darktable_exported/$(FILE_NAME)"], "storage/disk/on conflict": [null, "create unique filename"], "set size": [null, "in pixels (for file)"], "width": ["0 = no limit", "0"], "height": ["0 = no limit", "0"], "allow upscaling": [null, "no"], "high quality resampling": [null, "no"], "store masks": ["no, yes (TIFF/EXR/XCF only)", "no"], "profile": ["image settings, sRGB (web-safe), Adobe RGB (compatible), linear Rec709 RGB, Rec709 RGB, linear Rec2020 RGB, PQ Rec2020 RGB, HLG Rec2020 RGB, PQ P3 RGB, HLG P3 RGB, Display P3 RGB, linear ProPhoto RGB, BRG (for testing), + ICC files in the profile folders", "image settings"], "PQ peak": ["nits (for PQ/HLG profiles)", "1000"], "intent": [null, "image settings"], "dpi": ["", "300"], "format/jpeg/quality": ["5 .. 100", "95"], "format/jpeg/chroma subsampling": ["auto, 4:4:4, 4:4:0, 4:2:2, 4:2:0", "auto"], "format/png/bit depth": ["8 bit, 16 bit", "8 bit"], "format/png/compression": ["0 .. 9", "5"], "format/webp/quality": ["5 .. 100", "95"], "format/avif/quality": ["5 .. 100", "90"], "format/pdf/dpi": ["", "300"], "storage/gallery/path": ["", "$(HOME)/darktable_gallery/img_$(SEQUENCE)"], "storage/gallery/title": ["", "darktable gallery"]}, "rows": [["style (button next to label)", "menu", "none + all styles (tree)", "none"], ["mode (style append mode, shown when a style is chosen)", "combobox", "replace history, append history", "append history"], ["print width / print height / dpi (with set size in cm or inch)", "number entries", "", ""], ["scale (with set size by scale)", "text entry", "e.g. 1/2 or 0.5", "1.0"]]}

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

@@LIB {"title": "timeline (bottom strip)", "id": "timeline", "shots": [], "intro": "Histogram of images per year/month/day/hour under the lighttable; click or drag to select a date range (sets a date collection rule); zoom with scroll."}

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

@@LIB {"title": "module groups actions", "id": "modulegroups", "shots": []}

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

@@ACTIONS {"prefix": "iop/blend", "files": ["src/develop/blend_gui.c"]}

### 3.3 Darkroom bottom toolbar and view settings

![darkroom toolbar](screenshots/dr_bottom_toolbar.png)

Left: quick access to presets, quick access to styles, second window. Right: color assessment (ctrl+b), raw overexposed indicator, clipping indicator, soft proofing (ctrl+s), gamut check (ctrl+g), guides overlay, mask panel/blend options, focus peaking (ctrl+shift+f). Right-click on most of them opens a settings popover:

![color assessment](screenshots/dr_tb_colorassess.png) ![raw overexposed](screenshots/dr_tb_rawoverexp.png) ![clipping](screenshots/dr_tb_clipping.png) ![soft proof](screenshots/dr_tb_softproof.png) ![guides](screenshots/dr_tb_guides.png)

@@ACTIONS {"prefix": "views/darkroom", "files": ["src/views/darkroom.c", "src/gui/guides.c"], "notes": {"overexposed/clipping preview mode": [null, "full gamut"], "overexposed/color scheme": [null, "red & blue"], "overexposed/lower threshold": ["-30 .. 0 EV", "-12.69 EV"], "overexposed/upper threshold": ["0 .. 100 %", "99.99 %"], "raw overexposed/mode": ["mark with CFA color, mark with solid color, false color", "mark with CFA color"], "raw overexposed/color scheme": ["red, green, blue, black", "red"], "raw overexposed/clipping threshold": ["0 .. 2", "1.0"], "color_assessment/total border width relative to screen": ["0 .. 50 %", "20 %"], "color_assessment/white border ratio": ["0 .. 100 %", "40 %"], "profiles/softproof profile": ["sRGB (web-safe), Adobe RGB, ..., ICC files", "sRGB (web-safe)"], "profiles/softproof intent": ["perceptual, relative colorimetric, saturation, absolute colorimetric", "perceptual"], "profiles/histogram profile": ["work profile, export profile, sRGB, Adobe RGB, ...", "sRGB (web-safe)"], "guide lines/type": ["none, grid, rules of thirds, metering, perspective, diagonal method, harmonious triangles, golden sections, golden spiral sections, golden spiral, golden mean (all guides)", "rules of thirds"], "guide lines/overlay color": [null, "gray"], "guide lines/contrast": ["0 .. 1", "0.5"], "guide lines/flip": [null, "none"], "zoom": ["small, fit, fill, 50%, 100%, 200%, 400%, 800%, 1600%", "fit"]}}

Additional popover items without own action: soft proof popover has *second preview window color assessment*, *display profile*, *preview display profile* (second window), *display intent*; guides popover has *horizontal lines*, *vertical lines*, *subdivisions* (grid guide) and per-module "show guides" toggles (crop, rotate and perspective, framing, liquify...).

### 3.4 Darkroom left panel

![navigation zoom](screenshots/dr_navigation_zoom.png)

@@LIB {"title": "navigation", "id": "navigation", "shots": [], "files": ["src/libs/navigation.c"], "rows": [["zoom (dropdown under the thumbnail)", "combobox", "small, fit, fill, 50%, 100%, 200%, 400%, 800%, 1600%", "fit"], ["thumbnail", "click/drag", "pan the main view", ""]]}

@@LIB {"title": "snapshots", "id": "snapshots", "shots": ["dr_lib_snapshots"], "intro": "Take snapshot, list of snapshots (click to show split view; the split line can be dragged and rotated), rename by ctrl+click, side-by-side toggle, restore history from a snapshot (button on the row)."}

@@LIB {"title": "history", "id": "history", "shots": ["dr_lib_history"], "intro": "List of history items (click to go back), each with module/instance name, enabled state, multi-instance marker and a mask indicator; *compress history stack*, *create style from history* (opens the style dialog), *reset parameters* button (circle icon) and *commit to history* toggle. Ctrl+click compress = truncate above selected."}

@@LIB {"title": "duplicate manager", "id": "duplicate", "shots": ["dr_lib_duplicate"], "intro": "One row per version (thumbnail, version name editable, preview by press-hold, delete); buttons: create a virgin duplicate (+), duplicate with history."}

@@LIB {"title": "color picker (global)", "id": "colorpicker", "shots": ["dr_lib_colorpicker"], "files": ["src/libs/colorpicker.c"], "notes": {"statistic": ["mean, min, max", "mean"], "color mode": ["RGB, Lab, LCh, HSL, HSV, Hex, none", "RGB"]}, "intro": "Point or area picker (picker icon; right-click for area), live sample swatch and values, *add sample* (+) to a list of live samples (each lockable, deletable), *display samples on image/vectorscope*, *restrict scope to selection*."}

@@LIB {"title": "tagging (darkroom)", "id": "tagging", "shots": ["dr_lib_tagging"], "intro": "Same module as in lighttable (2.4)."}

@@LIB {"title": "image information (darkroom)", "id": "metadata_view", "shots": ["dr_lib_metadata_view"], "intro": "Same as lighttable."}

@@LIB {"title": "export (darkroom)", "id": "export", "shots": ["dr_lib_export"], "intro": "Same module as lighttable 2.4, exports the current image.", "skip": [""]}

### 3.5 Scopes (top of right panel)

![scopes](screenshots/dr_scopes.png)

Histogram / waveform / RGB parade / vectorscope with buttons on hover: mode cycle, linear/log scale, waveform orientation, vectorscope type (u*v* / AzBz / RYB), color harmony guides (monochromatic, analogous, analogous complementary, complementary, split complementary, dyad, triad, tetrad, square; with rotation and width), red/green/blue channel toggles. Dragging in the histogram changes exposure/black level (exposure module). Actions are listed under `views/darkroom/histogram/...` in 3.3.

### 3.6 Filmstrip

@@LIB {"title": "filmstrip", "id": "filmstrip", "shots": [], "intro": "Strip of the current collection under the image; click to change image, ctrl/shift-click to select, rating/color label shortcuts apply to hovered image, drag and drop for custom sort."}

### 3.7 Module order

@@LIB {"title": "module order", "id": "ioporder", "shots": [], "intro": "Shows the current pipeline order name (v5.0 RAW, v5.0 JPEG, v3.0, legacy, custom) at the bottom right of the darkroom; presets: v3.0 for RAW, v3.0 for JPEG/non-RAW, legacy, v5.0 RAW, v5.0 JPEG. Ctrl+shift+drag of a module header moves it in the pipe."}

---

## 4. Processing modules

One section per module: screenshot of the expanded module (default settings on `mire1.cr2` or the JPEG; modules that only work on raw show "not applicable" in the screenshot when the image does not need them), then every control. Hidden (internal) modules are listed at the end.

@@MODULES

### Internal modules (no user interface)

@@HIDDENMODULES

---

## 5. Other views

### 5.1 Map

![map](screenshots/view_map.png)

@@LIB {"title": "map settings", "id": "map_settings", "shots": ["map_lib_map_settings"], "files": ["src/libs/map_settings.c"], "notes": {"map source": ["OpenStreetMap, OpenStreetMap Renderer, OpenAerialMap, Maps For Free, Google Maps / Satellite / Hybrid, Virtual Earth / Satellite / Hybrid, OpenCycleMap, Public Transport, OpenTopoMap, ...", "OpenStreetMap"], "thumbnail display": ["thumbnail, count, none", "thumbnail"]}, "rows": [["show OSD", "checkbox", "", "on"], ["filtered images", "checkbox", "", "on"], ["max images", "spin", "1 .. 5000", "100"], ["group size factor", "spin", "", "25"], ["min images per group", "spin", "1 ..", "1"], ["max polygon points", "spin", "", "10000"]]}

@@LIB {"title": "find location", "id": "location", "shots": ["map_lib_location"], "intro": "Search entry (OpenStreetMap Nominatim), result list; click a result to center and show its outline."}

@@LIB {"title": "locations", "id": "map_locations", "shots": ["map_lib_map_locations"], "intro": "Tree of named locations (circle/rectangle/polygon areas) used as a collection property; new location, shape type (circle/rectangle), show all, edit on map."}

Collections, collection filters, image information, tagging and geotagging are also available in map view (same as lighttable). Images can be dragged from the filmstrip onto the map to geotag them.

### 5.2 Print

![print](screenshots/view_print.png)

@@LIB {"title": "print settings", "id": "print_settings", "shots": ["print_lib_settings"], "files": ["src/libs/print_settings.c"], "notes": {"printer/profile": ["color management in printer driver, ICC files", "color management in printer driver"], "printer/intent": [null, "perceptual"], "paper size": ["printer paper sizes (A4, A3, Letter, ...)", ""], "orientation": [null, "portrait"], "profile": ["image settings, sRGB, Adobe RGB, ...", "image settings"], "intent": [null, "image settings"], "mode": [null, "append history"]}, "rows": [["printer/black point compensation", "checkbox", "", "on"], ["page/unit", "combobox", "mm, cm, inch", "mm"], ["page/margins top, bottom, left, right + lock", "spin entries", "", "17 mm"], ["page/display grid + grid size; snap to grid", "checkboxes + spin", "", "off, 10"], ["page/borderless mode required", "checkbox (info)", "", ""], ["image layout/alignment", "3x3 grid", "", "center"], ["image layout/new image area, delete image area, clear layout; x, y, width, height of area", "buttons + spin entries", "", ""], ["print settings/style", "menu", "none + styles", "none"], ["print", "button", "", ""]]}

### 5.3 Slideshow

![slideshow](screenshots/view_slideshow.png)

Full-screen display of the current collection. No panels. Keys: space start/stop, left/right step, up/down speed (waiting time per image set in preferences "slideshow view"), Escape exits.

@@ACTIONS {"prefix": "views/slideshow"}

### 5.4 Tethering

![tethering refused](screenshots/view_tethering_refused.png)

Requires a camera supported by gphoto2. Not reachable here; utility modules from the action registry and source:

@@LIB {"title": "camera settings", "id": "camera", "shots": [], "intro": "Capture image(s) button; camera properties (aperture, shutter, ISO, white balance, focus mode... as reported by the camera) with add/remove property; timer (delay, sequence count, brackets, bracket steps)."}

@@LIB {"title": "live view", "id": "live_view", "shots": [], "files": ["src/libs/live_view.c"]}

@@LIB {"title": "session", "id": "session", "shots": [], "intro": "Job name entry and *create* button (new film roll for captures)."}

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

@@PREFTAB import

### 6.3 lighttable

![prefs lighttable](screenshots/prefs_lighttable.png)

@@PREFTAB lighttable

### 6.4 darkroom

![prefs darkroom](screenshots/prefs_darkroom.png)

@@PREFTAB darkroom

### 6.5 processing

![prefs processing](screenshots/prefs_processing.png)

@@PREFTAB processing

### 6.6 security

![prefs security](screenshots/prefs_security.png)

@@PREFTAB security

### 6.7 storage

![prefs storage](screenshots/prefs_storage.png)

@@PREFTAB storage

### 6.8 miscellaneous

![prefs misc](screenshots/prefs_misc.png)

@@PREFTAB misc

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

@@SHORTCUTS

---

*Generated by `tools/make_inventory.py` from `tools/inventory_text.md` and `data/`.*
