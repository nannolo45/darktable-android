# X1 export parity: report

Branch `x1-export-parity`. Work package X1 of `docs/inventory/gap-list.md` (branch `docs-desktop-inventory`).
The behaviour reference is upstream darktable at the pinned commit: `src/imageio/storage/disk.c`, `src/libs/export.c`,
`src/libs/export_metadata.c`, `src/common/variables.c`, `src/imageio/format/{jpeg,png,tiff,webp}.c`,
`data/darktableconfig.xml.in`.

## Delivered, item by item

1. **On conflict** (done). Row under "file name" for *this device*: create unique filename (default), overwrite,
   overwrite if changed, skip. Unique names follow disk.c: `name.ext`, then `name_01.ext`, `name_02.ext`, ...
   (`"_%.2d"`, so `_100` after `_99`); only the file name changes, not the subfolders; photos of one series
   never get the same name. Works for the picked folder (documents provider: the child is looked up and opened
   with `"wt"` to overwrite) and for Pictures/darktable (MediaStore query by `DISPLAY_NAME` + `RELATIVE_PATH`).
   *Overwrite if changed*: disk.c compares the existing file's modification time with the image's
   `change_timestamp`, and skips when the file is newer. The phone does the same with the photo's
   `darktable:change_timestamp` in its XMP (written by `dt_exif_xmp_write` from the library). The open photo's
   sidecar is written first, so the time stamp includes the live edit. A photo that was never changed (time stamp 0)
   is skipped when a file is already there, as desktop does. Photos left out are counted, and the end line says so
   ("skipping NAME", "N skipped (on conflict)"). Limitation: in Pictures/darktable, MediaStore only lists files the app
   wrote itself (no storage permission), so a file of the same name from another app is not seen (MediaStore then
   adds its own " (1)").
2. **Set size** (done). Original and long edge 2048 / 3840 stay as quick choices. Added: in pixels (W × H, 0 = no limit),
   in percent (the engine's `scale`; desktop's "by scale"), and in print size in cm or inch with dpi. Pixels come from
   libs/export.c's `ceilf(cm × dpi / 2.54)` / `ceilf(in × dpi)`, and the dpi goes into the file (`metadata/resolution`).
   Allow upscaling is a toggle (default no). High quality resampling is unchanged.
3. **Rendering intent and profiles** (done). Intent row: image settings / perceptual / relative colorimetric /
   saturation / absolute colorimetric. Profiles: every built-in export profile of desktop's list except BRG
   (for testing). Not done: the ICC files of the profile folders (the engine has no call that lists them).
4. **Style at export + mode** (done). The styles are read through the existing styles state and shown in the same
   folding `NameTree` the styles sheets use. Mode: replace history / append history. Default *replace*:
   `style_append` has no entry in darktableconfig.xml.in, so `dt_conf_get_bool` gives false. The inventory table
   says "append history"; the code says replace.
5. **Format options** (done for the four formats the engine has): JPEG chroma subsampling (auto, 4:4:4, 4:4:0, 4:2:2,
   4:2:0), PNG compression 0..9 (5), TIFF compression (uncompressed / deflate / deflate with predictor) + level 1..9 (6)
   + B&W as grayscale, WebP lossy/lossless + image hint. Not done: TIFF's 16-bit float *pixel type*, because it needs
   `HAVE_IMATH` and the Android engine is built without OpenEXR/Imath. 32 bit TIFF is always float. Note:
   `tools/build-engine-android.sh` sets `-DUSE_WEBP=OFF`, so WebP exports on the phone fail with "not built", whatever
   the options are.
6. **Metadata sheet** (done): EXIF data, metadata, geo tags, tags, private tags, synonyms, omit hierarchy (these three
   are greyed out without tags), hierarchical tags, develop history; darktable's default
   flags. Not done: the per-format "calculated metadata" formulas list.
7. **Variables** (done, partly): a tap-to-insert sheet grouped as file / date of the export / EXIF / more. New: dotted
   names, `$(ROLL.NAME)`, `$(YEAR.SHORT)`, `$(MONTH.SHORT|LONG)`, `$(MSEC)`, `$(EXIF.YEAR..SECOND)`, `$(EXIF.ISO)`,
   `$(EXIF.EXPOSURE)` (darktable's words, `/` as `_`), `$(EXIF.APERTURE)`, `$(EXIF.FOCAL.LENGTH)`, `$(EXIF.MAKER|MODEL|LENS)`,
   `$(STARS)`, `$(LABELS)`, `$(WIDTH|HEIGHT.MAX|SENSOR)`, `$(JOBCODE)`, `$(DARKTABLE.NAME)`. The EXIF values come from the
   engine's image info. A series now names each photo after opening it, so its EXIF is known. Not done:
   `$(TITLE)`, `$(TAGS)`, `$(CATEGORY…)`, GPS, `$(ID)`: the image info has no field for them.

Persistence: all new choices are in the export defaults file. "On conflict" and the metadata flags are also kept when
they are changed on the export screen, as the folder is. Settings › export adds allow upscaling, intent, on conflict and
the full profile list (the pixels, percent and print sizes are set on the export screen and are shown in Settings).

## Engine / bridge change

`dtb_export` takes new optional JSON keys; an absent key behaves as before (`dtbridge.h`, `engine-api.md` 2.8):
`intent`, `scale`, `dpi`, `style`, `style_append`, `metadata_flags`, `jpeg_subsample`, `png_compression`,
`tiff_compression`, `tiff_compression_level`, `tiff_grayscale`, `webp_lossless`, `webp_hint`, and the profiles
`linrec709 rec709 linrec2020 pqrec2020 hlgrec2020 pqp3 hlgp3 linprophoto`. The format's configuration keys are now
put back *after* the export, not after `get_params`: `jpeg.c` reads `jpeg/subsample` and `metadata/resolution` inside
`write_image`. The app sends a new key only when it differs from darktable's default, so an engine built before this
change still takes darktable's default settings. The bridge test C-table in `dtb_test.c` (export cases) gains 10 cases.
They run in g0-app, which was not dispatched for this branch.

## How to reproduce

- `python3 -I tools/l10n/check-strings.py` (0 problems)
- CI: `engine.yml`, `p2a-app.yml` (unit + Robolectric: `X1ExportParityTest`, `PhoneX1ExportScreenshots`), `apk-only.yml`.

## Open questions

- Should "skip" / "overwrite if changed" also look at files other apps put in Pictures/darktable? That needs a media
  read permission.
- Style mode default: code (replace) vs the inventory table (append).
