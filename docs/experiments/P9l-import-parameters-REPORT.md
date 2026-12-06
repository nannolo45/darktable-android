# P9l · import parameters and copy & import naming: report

Branch `p9l-import-parameters`. Brief: `docs/briefs/P9l-import-parameters.md`. Audit: `docs/briefs/P9k-update-path-subfolders.md`.
Nothing under `upstream/` and nothing in `engine/` was changed (no bridge call added, so no new bridge test id).

## 1. What the brief asked and what was delivered

| item | state |
|---|---|
| 1 initial rating (0 to 5, default 1) in import's "parameters" | done |
| 2 apply metadata (title, description, creator, publisher, rights, tags) as a background job with progress and stop | done; metadata presets not built (see differences) |
| 3 copy & import naming: import job, override date, film roll pattern, keep original filename, file naming pattern | done with the documented subset of darktable's variables, in Kotlin (see differences) |
| 4 layout: short import module, "parameters…" row, sheet | done |

### How it works
- **Parameters** live in `ImportParams` (library module), stored in the app settings file (`AppPrefs.import`). Keys follow darktable's (`ui_last/import_initial_rating`, `ui_last/import_apply_metadata`, `ui_last/import_jobcode`, `session/sub_directory_pattern`, `session/use_filename`, `session/filename_pattern`).
- **Initial rating.** `LibraryScanner` takes `initialRating`; a row that is new, has no sidecar and is not a LightPhotoLibrary photo gets it. A row already in the index keeps its rating (also when its file changes), so changing the control never changes photos already in the library. darktable's engine gives a photo it imports without a sidecar 1 star (`ui_last/import_initial_rating` is never set by the app, the engine's library is `:memory:`). So when the initial rating is not 1 the rating is written to the photo's sidecar (below) and the sidecar, the index row and the engine agree. With 1 and no metadata nothing is written (no sidecar is created at import: desktop writes one, the app has never done so).
- **Apply metadata / the rating write.** After any scan, `LibraryScanner.onNewWithoutSidecar` hands the new rows to `AppLibrary.applyToNew`, which starts `ImportJob` (darkroom module): one piece of background work per photo through `DarkroomController.bg` (waits for the darkroom to be quiet, put back when the user works), `dtb_metadata_set` per photo, no photo opened, progress and stop in the lighttable's line. A photo that has a sidecar is skipped (desktop: the XMP wins). Batches queue. A photo the job did not reach (stop, engine did not start, failure) gets the engine's rating of 1 in the index again, so row and sidecar never disagree.
- **Copy & import.** `WorkFolder.import(files, Naming)`: photos in the order of their names, sequence from 1 (as darktable); each copy goes to `<copy folder>/<film roll>/<name>`; the film roll is the pattern expanded (job name, today or the override date, the photo's EXIF time for `$(EXIF.*)`, falling back to the time of the copy); `/` in the pattern makes nested folders, `..`, hidden names and characters a file name cannot hold are neutralised. The sidecar picked with a photo follows it under its new name. After a copy the library is read, so the copies show as that film roll in the lighttable. Copies made before stay where they are.
- **Layout.** The import module: the two buttons, "ignore non-raw files", "include subfolders", "parameters…". The sheet (`ImportSheet.kt`) holds initial rating, apply metadata with its fields, and the naming rules; unknown variables and a bad date are explained in it; an example "A copy lands in <roll>/<file>" is shown.

## 2. Reproduce
CI: `gh workflow run p2a-app --ref p9l-import-parameters`, `gh workflow run apk-only --ref p9l-import-parameters`.
Tests (library and darkroom modules, run by p2a-app): `P9lImportParametersTest` (scanner and variables), `P9lImportTest` (values, job, settings, copy), screenshot test `P9lScreenshotTest` (module, sheet, switches; pictures `phone-p9l-0*.png`).

## 3. Results
See the pull request description for the run ids and results.

## 4. What differs from desktop, and why
| desktop | app | why |
|---|---|---|
| variables expanded by darktable (`src/common/variables.c`) | Kotlin subset: YEAR (SHORT), MONTH (SHORT, LONG), DAY, HOUR (AMPM), MINUTE, SECOND, MSEC; the same with `EXIF.`; EXIF.ISO, APERTURE, FOCAL.LENGTH, MAKER, MODEL, LENS (and MAKER, MODEL, LENS); JOBCODE; SEQUENCE (also `[n,m]`, `SEQUENCEn`); FILE_NAME, FILE_EXTENSION; CONFLICT; underscore and dotted spellings | reaching `dt_variables_expand` needs a new bridge call plus JNI and an engine build; the subset covers the documented import variables. Not supported, expanded to nothing and listed in the sheet: GPS and location, other EXIF values (exposure, flash, metering, white balance, program, bias, crop factor, focus distance), `$(ID)`, `$(VERSION...)`, `$(ROLL.NAME)`, `$(FILE.FOLDER)`, `$(STARS)`, `$(LABELS)`, `$(TAGS...)`, `$(CATEGORY...)`, `$(USERNAME)`, home/pictures/desktop folders, `$(NL)`, metadata tags |
| keep original filename off by default | on by default | it is what the app did until now |
| base film roll directory (`session/base_directory_pattern`) | fixed: the app's copy folder | the app cannot write to arbitrary places chosen by pattern; the lighttable reads the copy folder |
| a file pattern that cannot give a unique name is refused | the copy gets `_2`, `_3` after its name | a copy is never refused for a name |
| the pattern's result without an extension is used as is | the original's extension is added | the engine needs the extension |
| import time `$(YEAR)…` from the clock | same, or the override date; the photo's time for `$(EXIF.*)` is the EXIF time, else the time of the copy (the picker gives no file time) | Android's picker |
| EXIF rating overrides the initial rating (`ui_last/ignore_exif_rating`) | not read: the initial rating applies | not asked; the index does not read EXIF ratings |
| sidecar written at import (`write_sidecar_files` on import) | a sidecar is written only when there is something to write (rating other than 1, or apply metadata) | the app has never written sidecars at import; thousands of files would be written |
| metadata presets in the import dialog | not built | the bridge exposes no metadata presets |
| tags typed in a tag picker | comma separated text; `a|b|c` for a hierarchy | one-line fields on a phone |
| camera import, tethering, file list with "select new" | not built | not in this brief |

## 5. Surprises in upstream
- `dt_image_import` (`src/common/image.c`, `_image_import_internal`) takes the initial rating from `ui_last/import_initial_rating` at the time of the engine's first import of the photo. The engine's library is in memory, so that happens again each process: the rating of a photo without a sidecar is therefore the engine's, not the index's, unless the sidecar says otherwise. This is why the rating is written.
- `dt_variables_expand` increments the sequence before expanding (first photo is 1 with the default start).

## 6. Open questions for the reviewer
- Whether a sidecar should be written at import for every new photo (desktop's default) instead of only when there is something to write.
- Whether to add a bridge call for `dt_variables_expand` later (the subset may drift from darktable).
- Old copies sit at the top of the copy folder; the old "working folder" list (top level only) does not list copies in film roll folders; the lighttable shows all of them.
