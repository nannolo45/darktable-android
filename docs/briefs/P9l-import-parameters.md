# P9l · import parameters and copy & import naming (desktop parity)

Follows the audit in `docs/briefs/P9k-update-path-subfolders.md` (read its tables first). The owner asked for the rows marked "not built", except camera import and tethering (not in this brief).
Reference: upstream `src/libs/import.c`, `src/control/jobs/film_jobs.c`, `src/common/import_session.c`, `data/darktableconfig.xml.in` (keys `ui_last/import_*`, `session/*`), and the manual's import page. Read them before building.

## Items
1. **Initial rating** (desktop "initial rating", default 1): a control in the import module's new "parameters" part (0–5 stars). It applies to photos that come into the library from now on and have no sidecar (add to library, rescan finding new files, copy & import). It must be the rating darktable itself then holds for the photo: the index row and the sidecar the engine later writes must agree (today the scan shows `DEFAULT_RATING_WITHOUT_XMP` = 1). Photos already in the library do not change when the control changes.
2. **Apply metadata** (desktop "apply metadata" + its fields and "tags", and the metadata presets if the engine exposes them): switch, then title, description, creator, publisher, rights, and tags. Applied once to each newly imported photo that has no sidecar, through `dtb_metadata_set` (which writes the sidecar), as a background job with progress and cancel (a folder can hold thousands of photos; the darkroom must stay usable; follow the existing background/batch rules). A photo that already has a sidecar is never touched (desktop: the XMP wins).
3. **Copy & import naming** (desktop "naming rules"): import job name, override today's date, film roll name pattern (`session/sub_directory_pattern`, default `$(YEAR)$(MONTH)$(DAY)_$(JOBCODE)`), file naming pattern (`session/filename_pattern`), "keep original filename" (on by default here, since that is what the app does today). Copies land in a film-roll subfolder of the app's copy folder; the lighttable shows them as that film roll. Use darktable's own variable expansion through the bridge if it can be reached without touching `upstream/` (a new bridge call is fine: take test ids from `engine/tests/TEST-IDS.md`); otherwise implement the documented subset ($(YEAR) $(MONTH) $(DAY) $(HOUR) $(MINUTE) $(SECONDS) $(JOBCODE) $(SEQUENCE) $(FILE_NAME) $(FILE_EXTENSION), EXIF variants) and list what is missing. Existing copies stay where they are and keep working. Desktop's "base film roll directory" stays the app's copy folder (say so in the note).
4. **Layout**: the import module stays short: the two buttons, "ignore non-raw files", "include subfolders", and a "parameters…" row that opens a sheet with items 1–3 (desktop keeps them in a collapsible "parameters" / "naming rules" part of the dialog). Tokens and icons from `ui-theme` / `ui-icons` only.

## Not in this brief
Camera import, tethering, the file list with "select new" (see the audit).

## Acceptance
- Unit tests for every item (library/darkroom modules); a bridge test if a bridge call is added.
- p2a-app green, apk-only green; engine workflow green if `engine/` changed. Short tests only; do not wait for p2b.
- Report `docs/experiments/P9l-import-parameters-REPORT.md` in the form CLAUDE.md asks, with what differs from desktop and why.
- No personal data in the repository. Do not merge: the reviewer merges.
