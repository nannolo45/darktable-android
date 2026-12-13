# X3: collections, filters, sort

Branch `x3-collections-filters-sort`, based on main `b70d7cc`. No engine change (nothing under `engine/` or `upstream/`): every new field comes from the photo's EXIF (androidx ExifInterface, already in the app) or from the darktable sidecar (the library's read-only XMP reader). X2 (`dtb_image_details`) is not on main and is not needed.

## What I could not do or did differently (read first)

- **Local copy** (rule and filter): not added. Desktop's "local copy" covers images on removable or network storage that were copied to the cache. On the phone every photo in the library is already a local file (LightPhotoLibrary photos are downloaded copies and have their own "LightPhotoLibrary" property).
- **Image id**: desktop has no "image id" property. It has "group id", which the phone index does not hold. As the brief asked, I added an "image id" rule that takes numbers and ranges.
- **White balance** only gives `Auto` / `Manual`. The phone reads the EXIF tag only. Desktop prefers the maker notes (`Exiv2::whiteBalance`: "Daylight", "Cloudy" and so on), which ExifInterface does not read.
- **Module** values are operation names (`exposure`, `colorbalancergb`). Desktop matches the localized module name (`memory.darktable_iop_names`). The library has no table of module names.
- **Geotagging** offers `tagged` and `not tagged` (has GPS or not). The phone has no location tags, so desktop's location tree is not offered.
- **Aspect ratio** is the file's width / height from EXIF. Desktop uses the image after crop.
- **Custom sort** keeps one position per photo. Desktop keeps a separate position for each tag when the collection is a tag (`tag_join` in `collection.c`).
- **Shuffle** keeps its order (a seed stored with the sort) until shuffle is picked again or "shuffle again" is tapped. Desktop reshuffles on every query (`RANDOM()`).
- **The date filter** of the collection filters is still the year › month › day tree. Date ranges are available in collection rules (range editor and typed text).
- **One-time full rescan after the update.** When the index is upgraded to the new columns, every row is marked to be read again on the next scan. On a large library the first scan after the update takes as long as a first import. Rows whose file ExifInterface cannot read keep what the engine filled in.
- **Export / print time** come from the sidecar's `darktable:export_timestamp` and `darktable:print_timestamp`. They are set when desktop darktable wrote them. I did not check whether the phone's own export updates them.
- **Not run on a phone.** All results come from JVM and Robolectric tests on CI.

## Item by item

1. **Collection rule kinds: done**, except local copy (see above).
   - New rule kinds: geotagging, creator, publisher, rights, notes, version name, export time, print time, exposure bias, aspect ratio, white balance, flash, exposure program, metering mode, image id, module, module order.
   - Each sits in desktop's group in the property menu and has a property icon.
   - Numbers (aperture, exposure, exposure bias, focal length, ISO, aspect ratio, image id) take desktop's text: `[100;400]`, `=`, `<`, `>`, `<=`, `>=`, `<>`, `1/250`, `2"`. This follows `dt_collection_split_operator_number` and `..._exposure`, with desktop's rounding (aperture to 0.1, bias and ratio to 0.01, focal length to whole mm for one value).
   - Dates (capture, import, modification, export, print) take `YYYY[:MM[:DD[ hh[:mm[:ss]]]]]`, comparisons, `[from;to]`, `now`, and the relative forms `[-0000:00:07;now]` and `[from;+span]` (`dt_collection_split_operator_datetime`).
   - Text properties use desktop's patterns: contains, `%`, `"exact"`, comma lists, `unnamed`.
   - Touch-friendly range editor: the rule's value sheet has **range…**, which opens a two-thumb slider over the values present, with the count histogram behind it. For dates the stops are the days that have photos. **type a value…** takes the typed text, which is checked before it is accepted.
2. **Collection filters: done**, except local copy.
   - aperture, exposure, focal length, exposure bias, and now ISO too, are two-thumb range sliders with the histogram behind. A rule saved earlier with one ISO value still matches.
   - history (basic / auto applied / altered), grouping, module and module order are value lists.
   - Desktop's history states use the sidecar's `history_basic_hash`, `history_auto_hash` and `history_current_hash`, as `collection.c` does with `history_hash`.
3. **Sort keys: done.**
   - New keys: id, title, description, shuffle, custom sort, full path, film roll, version, export time, print time, creator, publisher, rights. The sort menu shows them in desktop's groups.
   - Custom sort: when it is the first sort key, a long press picks a photo up (with the rest of the selection when it is part of a multi-selection) and dragging drops it. Dragged backwards it goes before the photo under the finger; dragged forwards it goes after it. The photos take the positions they held in the new order, so photos outside the collection keep their places (`Sort.moveBefore`, as `dt_collection_move_before`).
   - Positions are stored in the index (`position`, default `id << 32` as desktop's). They are not written to the sidecar, because desktop does not write them there either.

Collections module rules from the project notes are kept: "add rule" is the + in the header, rules show property icons, and there is no "select" tab.

## How to reproduce

- Library unit tests (pure JVM). In CI they run in the p2b workflow; locally I used a settings file that includes only `:library` and `:sidecars`:
  ```
  mkdir x3lib && cd x3lib
  printf 'pluginManagement { repositories { mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { mavenCentral() } }\ninclude(":library", ":sidecars")\nproject(":library").projectDir = file("REPO/app/library")\nproject(":sidecars").projectDir = file("REPO/app/sidecars")\n' > settings.gradle.kts
  echo 'plugins { id("org.jetbrains.kotlin.jvm") version "2.2.21" apply false }' > build.gradle.kts
  gradle :library:test
  ```
  Log: `docs/experiments/X3-library-tests.txt`: 76 tests, 0 failed. New tests are in `X3CollectionsTest` (13 tests). `P8a2LighttableTest.everyKeyBothWaysWithEmptyValuesLast` now covers the new sort keys too; version and shuffle are tested in `X3CollectionsTest`.
- Interface tests: workflow `p2a-app.yml` on the branch. `X3CollectionsScreenshotTest` (360 dp) covers the property menu, the ISO range editor (a tap moves the near thumb and gives `[100;800]`), the aperture filter slider (`[2.8;16.0]`, then the whole range gives no restriction), the sort groups with shuffle / shuffle again, and the custom sort drag and drop (drop mark, then `onReorder`). Screenshots are `phone-x3-*.png` in the run's artefacts.
- Strings: `python3 -I tools/l10n/check-strings.py` (1078 strings, 0 problems). Screen rules: `python3 tools/app/check-screen-rules.py` (0 violations).

## Results

These are CI runs on GitHub's x86_64 runners, not phone numbers.

- p2a-app run 49069173337: unit and screenshot tests BUILD SUCCESSFUL, 1084 tests, 0 failed, including `X3CollectionsScreenshotTest` 5/5 (`docs/experiments/X3-ci-results.txt`).
- apk-only run 49068353643: success (app-engine compiled, APKs built).
- The final runs on the report commit are listed in the final hand-off.

## Upstream surprises (read only)

- `src/common/collection.c`, `dt_collection_split_operator_number`: the regex `(1/)?([0-9]+\.?[0-9]*)` has no sign, so desktop cannot type `<0` or `[-1;0]` for exposure bias; that text falls through to `LIKE`. The phone accepts a sign.
- `collection.c`, history rule: "basic" also matches images with no `history_hash` row at all. The phone treats a sidecar without hashes but with a history as altered.
- `collection.c` around line 217: custom sort joins `tagged_images.position` when the collection is a tag, so desktop has one order per tag.
- `src/common/exif.cc`, `_read_xmp_timestamps`: sidecar timestamps are GTimeSpan (µs since 0001-01-01) from `xmp_version` 6, and unix seconds before that. The phone converts both.

## Open questions for the reviewer

1. Should custom sort positions be kept per tag, as desktop does?
2. Should module values show the module's display name? That needs a name table on the library side, or one from the engine through the bridge.
3. Should shuffle reshuffle on every opening, as desktop does?

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
