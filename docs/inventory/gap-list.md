# Desktop darktable vs phone app: gap list and work packages

Built from [desktop-ui-inventory.md](desktop-ui-inventory.md) (desktop darktable 5.7.0+2306, the commit the port pins, 209 screenshots) compared with the phone app's code on main (13 Dec 2026). Each package lists what desktop has and the phone lacks, and how it would translate to a touch screen. "Same" means the desktop control can be copied as it is (a row, a list, a slider); "UX" means it needs a mobile translation.

Kept out on purpose: things that only make sense with a mouse or keyboard (shortcut editor, hover behaviour, second window, MIDI), Lua, and the simplified slider mode (planned in another thread).

## X1. Export parity (start here)

| Desktop | Phone today | Plan |
|---|---|---|
| on conflict: create unique filename / overwrite / overwrite if changed / skip | none (folder picker decides, share overwrites) | Same: a row under target storage, default "create unique filename". "overwrite if changed" compares the export's history hash with the file's stored one, as desktop does |
| set size in pixels (W × H), in %, in cm/inch with DPI; scale | long edge 2048 / 3840 / original only | Same: "set size" choice (original, pixels, percent, print size) with fields; keep the two quick long-edge presets as chips |
| allow upscaling | hardcoded off | Same: toggle |
| rendering intent (image settings, perceptual, relative colorimetric, saturation, absolute) | none | Same: row under profile |
| profile list incl. the photo's ICC choices | 4 entries | Same: full list from the engine |
| style + append/replace mode at export | none | Same: style picker (the existing styles tree) + mode |
| metadata options: exif, metadata, geo tags, tags (private, synonyms, omit hierarchy), develop history, per-format formulas | none | UX: one "metadata…" sheet with the toggles; formulas list as rows |
| JPEG chroma subsampling; PNG compression; TIFF compression, level, B&W as grayscale, float; WebP lossless + image hint | quality / bit depth only | Same: rows per format |
| formats JPEG XL, AVIF, HEIF, EXR, PFM, PPM, XCF, JPEG 2000, PDF, copy | JPEG, PNG, TIFF, WebP | Same rows; only those the Android engine is built with (check `engine/` deps: JXL/AVIF likely need new libs, see note) |
| full variable list ($(TITLE), $(LABELS), $(RATING), $(EXIF.*), $(ROLL.NAME), $(JOBCODE)…) | 11 variables | Same: a variables sheet with tap-to-insert |
| export presets (store / apply) | none | UX: "presets" button on the export screen, list + save |
| storages: email, gallery, LaTeX, Piwigo, clipboard | device / share / LPL | Not planned: Android share covers email/clipboard; Piwigo/gallery/LaTeX skipped unless asked |

## X2. Lighttable actions and image data

- Actions on selection, images tab: rotate (ccw / cw / reset), group / ungroup, refresh EXIF, set monochrome / colour, copy / move files, copy locally. Same: more rows in the actions panel and selection-bar choices.
- Metadata tab: copy / paste / clear metadata with the "what" choice (ratings, colours, tags, geo tags, metadata) and merge / overwrite. Same.
- History stack: load sidecar file, write sidecar files. Same (Android file picker).
- Metadata editor: version name, image id; per-field visible / private preferences. Same.
- Image information: GPS, flash, exposure bias / program, white balance, metering, creator / publisher / rights / notes, export / print timestamps, image and group id, local copy. Same.

## X3. Collections, filters, sort

- Collection rule kinds missing: geotagging, module, module order, local copy, export / print timestamp, creator, publisher, rights, notes, version name, white balance, flash, exposure program, metering, exposure bias, image id, aspect ratio, plus range input for numbers and dates.
- Collection filters missing: aperture, exposure, focal length, history, grouping, module, local copy, range widgets (UX: a two-thumb range slider instead of desktop's drag-on-histogram).
- Sort keys missing: id, title, description, shuffle, custom (drag and drop: UX, long press and drag in the grid), path, film roll, version, export / print time, creator / publisher / rights.

## X4. Tagging dictionary

Desktop: dictionary tree and list, search across all tags, create / rename / delete (with sub-tags), category and private flags, synonyms, import / export of tag files, show darktable tags, sort by name or count, suggestions. Phone: attached tags, recent tags, new tag. UX: a full-screen "tag dictionary" page reached from the tagging module; long press a tag for rename / delete / properties.

## X5. Styles and presets

- Style export (.dtstyle), edit and duplicate a style, "create duplicate" on apply, style preview. Same rows; preview as a thumbnail in the style detail.
- Module presets: auto-apply and "only show for" (camera, lens, ISO, exposure, aperture, focal length, raw / non-raw / HDR, mono / colour), preset export, favourite presets. Same: an "edit preset" sheet with these fields.

## X6. Darkroom viewing aids (UX)

| Desktop | Phone translation |
|---|---|
| scopes: histogram, waveform, RGB parade, vectorscope (+ colour harmonies) | a small scope overlay on the photo, toggled from the ⋮ menu, tap to cycle mode |
| raw overexposed and clipping indicators with their settings | toggles in a "view" sheet; overlay drawn on the preview |
| guide lines (grid, thirds, diagonal, triangles, golden…), flip, colour | "guides" in the view sheet |
| focus peaking | toggle in the view sheet |
| soft proofing, gamut check, colour assessment | toggles in the view sheet; profile choices from the engine |
| global colour picker (several live samples, mode, display as RGB/Lab/LCh/HSL…) | extend the existing picked-colour readout to a "colour picker" sheet with saved samples |
| navigation zoom presets (fit, 100 %, 200 %) | chips in the view sheet |

## X7. Masks and module gaps

- Raster masks (use another module's mask), blend fulcrum for scene-referred modes, mask panel positions (desktop's new mask panel). Same, inside the existing masks page.
- Module parts still missing (from the P5a audit): colour correction grid, monochrome filter graph, colour balance HSL view, vignette on-photo handles, filmic / AgX curve graph, colour harmonizer vectorscope, colour mapping, composite, external raster masks, your own ICC files. Each a small UX piece.

## X8. Preferences

Port the desktop preferences that change results or behaviour on a phone: processing (pixel interpolator, demosaic for zoomed-out darkroom, auto-apply chromatic adaptation default, auto-apply sharpen, per-camera workflow), storage (write sidecar for each image: on import / after edit / never; look for updated XMP on startup; XMP history compression), lighttable (rating one double-tap behaviour, overlay options), darkroom (mask indicator, pattern for image infos line, show loading screen). Same: rows in the existing settings categories.

## X9. Other views (needs a direction from Tom)

- **Map / geotagging:** desktop map view + geotagging module (apply GPX, offset, time zone). Phone: needs map tiles (OpenStreetMap) and location data; a "map" page from the lighttable header.
- **Slideshow:** easy on a phone (full-screen auto-advance from the preview, delay setting).
- **Print:** desktop print view with page layout and printer profiles. Phone: Android's print service; probably low value.
- **Tethering:** needs USB camera control (gphoto2 on Android); not planned.

## Note on formats

The phone engine is built by `engine.yml`; adding JPEG XL / AVIF / HEIF / EXR export means adding those libraries to the Android engine build (`deps/`). X1 first ships the options of the four existing formats and lists which extra formats the engine already has.
