# X9: slideshow, map and geotagging, print (tethering left out)

Branch `x9-slideshow-map-print`. This file is the pull request description (the build workspace cannot open pull requests).

**Read first. Items not done or done differently from desktop:**
- **The locations module (map_locations.c) is not done.** It keeps named areas as `darktable|locations|…` tags in desktop's data.db. The bridge has no API for that table, and building one is engine work this package did not cover.
- **Map grouping is not desktop's DBSCAN.** Photos closer than the same distance desktop uses (thumbnail size × "group size factor" / 100) are grouped greedily on the screen. Groups are similar to desktop's but not identical.
- **The slideshow starts playing.** Desktop starts paused and waits for space. On a phone that is one tap too many. It stops at the end ("end of images"), as desktop does, and has no loop or random order (desktop has neither; the "shuffle" sort gives random order).
- **Only OpenStreetMap is offered as the map source.** The other desktop sources need API keys or have tile policies the app cannot meet. The attribution always shows and cannot be turned off.
- **Print: printer profile, printer intent, black point compensation and media are not offered.** Android's print service takes a PDF and handles colour itself. The print screen says so.
- No phone test was possible on the build workspace: map tiles, the print dialog and the GPX picker were checked by compile only. See "What to check on a phone".

## 1. What the brief asked, item by item

| Item | State | Where |
|---|---|---|
| Slideshow from the lighttable (selection, else the whole collection, current sort) | done | selection menu "slideshow", the view switch's "other ▾" › slideshow; `Slideshow.start` |
| Slideshow from the full-screen preview | done | play button in the preview's top bar (`LighttablePreview.kt`) |
| Full screen, auto-advance, desktop's delay (1–60 s, default 5, speed up / slow down) | done | `X9SlideshowScreen.kt`, delay kept as desktop's `slideshow_delay` |
| Tap pauses and shows the controls; swipe next / previous; screen stays on | done | `keepScreenOn` on the view while it shows |
| Engine's picture, cached, as the preview | done | same `FullPicture` as the full-screen preview (`AppLibrary.fullPicture`, LRU cache); the next photo is loaded ahead |
| Map view from the lighttable header (third segment / menu) | done | chevron "other views" after `lighttable \| darkroom` opens map / print / slideshow; the map's header reads `lighttable \| darkroom \| map` |
| Geotagged photos as thumbnail markers, grouped with count badges | done (grouping differs, see top) | `MapGroups.group`, `X9MapScreen.kt` |
| Tap = open preview (a group spread over places zooms in first); long press = select | done | |
| Long press on the map / drag from the filmstrip = set location | done | long press asks "set the location of n selected photos"; dragging a filmstrip photo onto the map sets it (with the selection when the photo is selected) |
| OSM standard tiles, tile policy (User-Agent, cache, attribution) | done | `OsmTiles` in `X9Pages.kt`: User-Agent `dt-android/<version> (<application id>)`, tiles cached in the app's cache dir (200 MB cap), 2 download threads, "© OpenStreetMap contributors" always drawn, linked to openstreetmap.org/copyright |
| GPL-compatible map library, no API keys | done | osmdroid-android 6.1.20 (Apache-2.0), see section 6 |
| Map settings (source, show OSD, max images, filtered images, group size, min per group, thumbnail display) | done | `MapSettingsSheet`, desktop's defaults (OSD on, filtered off, 100, 25, 1, thumbnail) |
| Locations module | **not done** | see top |
| Geotagging module in the lighttable's right panel | done | `RightModule.GEOTAGGING` between tagging and neural restore (desktop positions 500 / 450 / 400) |
| Apply GPX (Android picker; offset, time zone, preview of matches) | done | GPX sheet: track segments (name, start, end, points, images) and each photo with its match; "apply geo-location" / "apply offset and geo-location" |
| Date/time offset, camera time zone (desktop default UTC), lock offset | done | |
| Offset from a clock photo (type the right date/time: the offset follows) | done | "date/time" entry sets the offset from the photo's original, as desktop |
| Apply offset / apply date/time | done | engine: new `"datetime"` member of `dtb_metadata_set` / `dtb_metadata_get` (C84) |
| Remove geo data, copy / paste location | done | |
| Writes through the metadata path to the XMP, never the RAW | done | `AppLibrary.metadataEach` → `dtb_metadata_set` (version guard kept) |
| Print from the photo menu and the lighttable selection | done | darkroom menu "print…", selection menu "print…", "other ▾" › print |
| Paper size, orientation, margins (+ lock), unit, 3 × 3 alignment, fit / fill | done | `X9PrintScreen.kt`, layout in `PrintPage.layout` |
| ICC profile and intent, rendered by `dtb_export` at the needed DPI; style | done | `X9Printing.render`: export profile / intent / style / style mode, sized for the image rectangle at 150–600 dpi |
| Hand-off to PrintManager with a PdfDocument adapter | done | one page per photo; pages laid out again for the paper picked in the system dialog |
| Printer profile / BPC listed as not applicable | done | note on the print screen |
| Strings in values / values-it | done | `x9_strings.xml` in darkroom and app-engine; `check-strings.py`: 1585 strings, 0 problems |
| Unit tests: GPX matching (offset, time zone), grouping, print layout | done | `X9ViewsTest` (9 tests), `X9CaptureDateTest` (library, 2 tests) |
| Robolectric screenshot tests: slideshow controls, map settings, geotagging panel, print screen | done | `X9ScreenshotTest` (5 tests, one setContent each; the map uses the plain tile stand-in) |
| Tethering | left out, as the brief says | |

## 2. How to reproduce

```
# bridge test C84 (engine + Linux bridge tests)
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=x9-slideshow-map-print
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x9-slideshow-map-print -f 'inputs[tests]=C84'
# darkroom unit and screenshot tests, string and screen-rule checks
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x9-slideshow-map-print
# the phone APK (compiles app-engine with osmdroid)
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=x9-slideshow-map-print
# locally
python3 -I tools/l10n/check-strings.py
(cd app && python3 -I ../tools/app/check-screen-rules.py)
(cd engine/tests && bash check_test_ids.sh)
```

## 3. Results

- engine.yml run 49118440764: success.
- g0-app run 49119781089 (`tests=C84`): `PASS C84` on cr2, raf and arw, `PASS safety: RAW files unchanged`, passes=4 failures=0 (`docs/experiments/X9-results/g0-49119781089-C84.txt`). The RAW's own date/time is read (e.g. cr2 `2007:09:11 13:53:33.180`). A new date/time is written to the sidecar and read back by `metadata_get`, by a session and by a new import, with the history unchanged. Milliseconds are kept. Date/time and geo can be set in one call. 9 malformed values are refused and leave the sidecar unchanged.
- apk-only run 49123047047: BUILD SUCCESSFUL (arm64, lpl and plain; osmdroid resolved from Maven Central).
- p2a-app run 49124859676 (code at 7c5314d): success. The darkroom unit and screenshot tests pass, including `X9ViewsTest` (9 of 9) and `X9ScreenshotTest` (5 of 5). The string check and the screen-rule check pass. The interface preview APK builds. An earlier run (49122665529) failed `P8gTabBarTest.moduleOrder`, which pins the right panel's modules. That test now lists geotagging in desktop's place: this is the intended change, not a weakened test.
- Library (`:library:test` runs only in p2b, which needs the emulator): run locally on the build workspace (x86_64, JVM). 100 tests, 99 pass. The one failure, `P8aXmpReaderTest.sidecarsWrittenByThisApp`, reads a repository file through a path relative to the working directory, which a scratch project does not have. It does not touch X9 code. `X9CaptureDateTest` passes 2 of 2.
- `check_test_ids.sh`: 86 ids, registry and run_tests.sh agree.

## 4. Upstream surprises

- `src/common/image.c` `dt_image_set_datetime` takes a GList of image ids, and its `_set_datetime` goes through `dt_image_cache_write_release_info(…, DT_IMAGE_CACHE_SAFE, …)`. The bridge's `dtb_metadata_set` passes a one-element list, then writes the XMP itself (`dtb__xmp_write_image`), as it does for the other members.
- `src/libs/geotagging.c` `_apply_gpx`: with an offset set, "apply" also moves each photo's date/time (`dt_control_datetime`), not only its place. The app does the same ("apply offset and geo-location").
- `src/views/slideshow.c` starts paused, and has neither loop nor random order.
- `src/views/map.c` `_view_map_build_main_query`: "filtered images" off means every geotagged image of the library is shown, not only the collection. The app follows this.
- `src/libs/map_settings.c` and `views/map.c`: grouping is DBSCAN (`common/dbscan.c`) with epsilon = thumbnail size (128 px) × factor / 100. The app uses the same distance but groups greedily.

## 5. Other notes

- Library index: a darktable-form `exif:DateTimeOriginal` in the sidecar ("YYYY:MM:DD hh:mm:ss[.sss]") now comes before the file's EXIF, so the lighttable shows a date/time changed by geotagging. Another program's sidecar (ISO form) does not override EXIF. Tested in `X9CaptureDateTest`.
- The view switch keeps the chevron's width in every header, so the words `lighttable | darkroom` sit at the same place in both views (owner's request of 10 Dec). Both headers moved left by half a button compared with main.
- Map, print and slideshow preferences are kept in the library index's settings (`x9.prefs`), as desktop keeps them in darktablerc.
- A print renders each photo in a square box of the long side it needs either way round (the edit may turn it), capped at 8000 px.

## 6. Dependency added

`org.osmdroid:osmdroid-android:6.1.20` in `:app-engine` only. Apache-2.0 (GPL-3.0 compatible), on Maven Central, no transitive dependencies, no API key, no Google Play services. It is not in the interface preview app (`:app`), which keeps no INTERNET permission. MapLibre was the other option: it is heavier, with native libraries for every ABI, and it is built for vector tiles, while OpenStreetMap's standard tiles are raster.

## 7. Final CI runs

Code at `7c5314d`; later commits change only this report and `docs/experiments/X9-results/`.

| Workflow | Run | Result |
|---|---|---|
| engine.yml | 49118440764 | success (engine with C84) |
| g0-app.yml, tests=C84 | 49119781089 | success, C84 PASS on cr2 / raf / arw, RAW files unchanged |
| apk-only.yml | 49123047047 | BUILD SUCCESSFUL (at 0856360; 7c5314d only changes a unit test) |
| p2a-app.yml | 49124859676 | success |

`origin/main` did not move while this package was built (x7 / x8 had not landed), so no rebase was needed.

## 8. Open questions for the reviewer

1. Should the slideshow start paused, as desktop does?
2. Locations module: is a bridge API for desktop's `darktable|locations|` tags wanted, as a separate package?
3. Should the map show a confirmation before a filmstrip drag sets a location? Desktop does not ask.

## What to check on a phone

- Lighttable › chevron after "darkroom" › map: tiles load, markers show for geotagged photos, pinch and drag work, the attribution opens the copyright page.
- Long press on the map with photos selected, then "set the location…". Drag a photo from the strip onto the map.
- Right panel › geotagging › apply GPX track file…: pick a .gpx and check the matches, then apply. Also try "apply offset".
- Selection menu › slideshow: auto-advance, tap to pause, swipe, delay − / +.
- Selection menu › print… (also darkroom menu › print…): change paper and alignment, then print to "Save as PDF".

🤖 Generated with [Claude Code](https://claude.com/claude-code)

https://claude.ai/code/session_01SnXMKstpMJq1CUbyorpqL9
