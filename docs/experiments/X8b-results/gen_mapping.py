#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# Brief X8b: docs/inventory/preferences-mapping.md after the strict recheck. Runs the X8 generator
# (docs/experiments/X8-results/gen_mapping.py, which fails on a dialog key without a decision), then applies the
# decisions below (X8b and the 13 Dec create-XMP / one-star rows) by option name, and checks the counts.
#   python3 -I docs/experiments/X8b-results/gen_mapping.py > docs/inventory/preferences-mapping.md
import subprocess, sys, re
from collections import Counter
gen = subprocess.run([sys.executable, "-I", "docs/experiments/X8-results/gen_mapping.py", "docs/inventory/data/prefs.json"],
                     capture_output=True, text=True, check=True).stdout
OVERRIDES = {
    'interface language': ('—', "X8b: not matched: desktop offers the system language and 37 translations, the phone the system language, English and Italian (P9m). darktable's tables for every language would add ~16 MB (5 MB compressed) and the app's own text exists in English and Italian only; open question in X8b report"),
    'theme': ('a', 'THEME-LUT (owner, 13 Dec 2026): settings › look › "original darktable" skin, whose variants are desktop\'s themes by name (darktable, darktable-elegant-dark, -darker, -grey, -highcontrast; the darktable-icons* ones add no colours), default darktable-elegant-grey; colours from data/themes/*.css (tools/theme/desktop-themes.py). The other skins keep dark / mid grey / light / follow system'),
    'use system font size': ('a', 'X8b: settings › look › text size › use system font size, on as desktop (gui/gtk.c sets it on when never set); off, the points below set the text size (was: always on)'),
    'font size in points': ('a', 'X8b: settings › look › text size › font size in points, 12, 5 to 30 in 0.2 steps; greyed out while the system size is used (DtTheme fontScale = points / 12)'),
    'filmroll name': ('b', 'lighttable › import › parameters… › film roll name (ImportParams.filmRollPattern, P9l); X8b: same text pattern, same default'),
    'keep original filename': ('a', 'X8b: import › parameters… › keep original filename, now off by default as desktop (was on)'),
    'file naming pattern': ('b', 'import › parameters… › file naming pattern (P9l); X8b: same pattern, same default'),
    'enable disk backend for thumbnail cache': ('a', 'X8b: settings › library › thumbnails, on as desktop; off: thumbnails are kept in memory only (128 MB) and made again after a restart (was: always on)'),
    'enable disk backend for full preview cache': ('a', 'X8b: settings › library › thumbnails, off as desktop; on: the full previews the lighttable makes are kept on disk (cache/library-full) and read back'),
    'reset cached thumbnails': ('b', "settings › about › storage › cache › clear (thumbnails are made again); X8b: desktop's one-shot flag as a button (UX translation)"),
    'expand a single utility module at a time': ('a', 'X8b: settings › library › lighttable, off as desktop: the lighttable drawers keep several modules open; on, opening one closes the others'),
    'scroll utility modules to the top when expanded': ('a', 'X8b: settings › library › lighttable, off as desktop; on, an opened drawer module is scrolled to the top of the drawer'),
    'rating an image one star twice will not zero out the rating': ('a', 'settings › library › lighttable (app: RatingTap; as desktop, only one star tapped again clears the rating, 13 Dec)'),
    'position of the image information line': ('a', "settings › editing › image information line › position: X8b: desktop's five choices (top left, top right, top center, bottom, hidden), default bottom; the top positions draw the line over the top of the photo's area"),
    'expand a single processing module at a time': ('a', 'X8b: settings › editing › modules, on as desktop; off, modules stay open together (was: always on)'),
    'only collapse modules in current group': ('a', 'X8b: settings › editing › modules, on as desktop: opening a module closes only the open ones of the group shown; greyed out while "expand a single…" is off'),
    'expand the module when it is activated, and collapse it when disabled': ('a', "X8b: settings › editing › modules, off as desktop; the module header's power button opens the module when it switches it on and closes it when it switches it off"),
    'scroll processing modules to the top when expanded': ('a', 'X8b: settings › editing › modules, on as desktop; off, the list does not scroll to the opened module'),
    'show loading screen between images': ('a', 'X8b: settings › editing › modules, on as desktop: the darkroom background with "loading `…\' ..." while the next photo opens; off, its thumbnail shows instead (was: always the thumbnail)'),
    'darktable resources': ('a', 'X8b: settings › editing › darktable resources: desktop\'s small / default / large, default "default" (was "processing memory" with less / normal / more). The memory each level gives is sized for the phone (ProcessingResources), not desktop\'s numbers'),
    'activate OpenCL support': ('—', 'X8b: same choices (settings › editing › GPU switch, P4d); default differs: desktop on, the phone off until its GPU check passes (vendor drivers, P4e Adreno kernels). Deliberate; open question in X8b report'),
    'OpenCL fast mode': ('a', 'X8b: settings › editing › OpenCL GPU acceleration, off as desktop; engine key through dtb_conf_set (C86); counts from the next OpenCL start (desktop: restart required)'),
    'OpenCL scheduling profile': ('a', 'X8b: settings › editing › OpenCL GPU acceleration: default / multiple GPUs / very fast GPU, default "default"; dtb_conf_set then dt_opencl_update_settings applies it at once (C86)'),
    'LUT 3D root folder': ('a', "THEME-LUT (owner, 13 Dec 2026): settings › LUT files › LUT 3D root folder: choose folder… (a real path; shared storage needs all files access, else the app folder and copy LUT files in), back to the default (the app folder); LightPhotoLibrary LUT sync and Add from phone… write into the folder in use"),
    'auto-apply pixel workflow defaults': ('b', 'settings › editing › new edits › auto-apply pixel workflow defaults (P11e); X8b: same six choices, same default'),
    'create XMP files': ('a', 'settings › library › XMP sidecar files › create XMP files and setup step 5: never / after edit / on import, default on import, as desktop ("never" keeps the edits inside the app; it replaced the former "write .xmp next to the photo" switch, 13 Dec)'),
    'look for updated XMP files on startup': ('a', 'X8b: settings › library › XMP sidecar files, off as desktop: its own switch (it was merged into "check folders for new photos when the app opens"); on, changed sidecars of photos already in the library are read again when the app opens'),
    'show welcome screen on next run': ('a', "X8b: settings › about › tutorial › show welcome screen on next run: on means the setup shows at the next start (the tutorial store's setup mark); desktop's default on is the first run"),
    'enable touchpad gestures in darkroom': ('c', 'X8b: desktop\'s choice is between touchpad gestures and the scroll wheel; a phone has a touch screen and no scroll wheel, so "off" has nothing to fall back to'),
    '6.10 presets tab': ('a', "X8b: settings › editing › styles, presets & LUTs › presets…: every module's presets on one page with desktop's columns (model, maker, lens, ISO, exposure, aperture, focal length, auto), search, import… / export…, edit preset and delete for user presets"),
    '6.12 AI tab': ('—', "X8b: not matched: settings › AI (P10b) has enable, mobile data, per-model download and delete; desktop's auto check for updates, check for updates, import from file, repositories and per-model enabled are missing, and its execution providers (CUDA, ROCm, …) do not exist on Android; open question in X8b report"),
    'import: initial rating': ('b', 'lighttable › import › parameters… › initial rating (P9l); X8b: 0 to 5, default 1, as desktop'),
}
HEADER = '# Desktop preferences on the phone (brief X8)\n\nEvery option of desktop darktable\'s preferences dialog (docs/inventory/desktop-ui-inventory.md section 6, keys from\ndocs/inventory/data/prefs.json, darktable at the pinned commit 04477d3) with one decision:\n\n- **a**: added to the phone\'s settings in this work package, with desktop\'s label, choices and default, and wired to real\n  behaviour (engine keys through `dtb_conf_set`, the rest honoured by the app);\n- **b**: already covered by a phone setting (named);\n- **c**: not applicable on a phone (reason);\n- **—**: applicable, not done or not matched (reason; listed in docs/experiments/X8-preferences-REPORT.md and X8b-preferences-recheck-REPORT.md).\n\nEngine keys (a) go to darktable through `dtb_conf_set` (engine/src/x8_conf.c, whitelist, bridge test C82). The app keeps\nthem in settings/app.json under `desktop_prefs`, named by their darktablerc keys (app/darkroom/.../DesktopPrefs.kt).\n\nThe X8 gap list also names "demosaicing for zoomed-out darkroom", "auto-apply chromatic adaptation defaults", "auto-apply\nsharpen" and "show/hide deprecated modules": none of them is a preference of the pinned darktable (not in\ndarktableconfig.xml.in nor in the development manual\'s processing page); chromatic adaptation now follows "auto-apply\npixel workflow defaults" (covered, P11e).\n\nCounts after the X8b recheck: **a** 42, **b** 5, **c** 75, **—** 12 (total 134). (X8: a 24, b 19, c 84, — 7.) After THEME-LUT\n(theme and LUT 3D root folder): **a** 44, **—** 10.\n\nBrief X8b rechecked every row with a stricter rule: a phone control counts as matching (**b**) only if it offers the same\nchoices as desktop with the same default; an on/off switch for a list, a merged switch or a fixed behaviour does not.\nRows fixed in X8b are **a** and say "X8b:"; rows that still fall short are **—** with the reason. The verdict for each\nrow is in docs/experiments/X8b-preferences-recheck-REPORT.md.\n\n'
lines = gen.split("\n")
used = set()
for i, l in enumerate(lines):
    if not (l.startswith("| ") and "**" in l): continue
    cells = l.split(" | ")
    name = cells[0][2:]
    if name in OVERRIDES:
        dec, why = OVERRIDES[name]
        cells[3] = "**" + dec + "**"; cells[4] = why + " |"
        lines[i] = " | ".join(cells); used.add(name)
unused = set(OVERRIDES) - used
if unused: print("UNUSED", sorted(unused), file=sys.stderr); sys.exit(1)
body = "\n".join(lines)
body = body[body.index("## 6.1 general"):]
cnt = Counter(re.findall(r"\| \*\*(a|b|c|—)\*\* \|", body))
want = {"a": 44, "b": 5, "c": 75, "—": 10}
if dict(cnt) != want: print("COUNTS", dict(cnt), "expected", want, file=sys.stderr); sys.exit(1)
sys.stdout.write(HEADER + body)
print(dict(cnt), file=sys.stderr)
