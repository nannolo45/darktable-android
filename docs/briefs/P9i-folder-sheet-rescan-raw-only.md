# P9i · folder sheet: rescan and "ignore non-raw files"

Phone test, 6 Dec 2026: "rescan folders" seems to do nothing; "ignore non-raw files" does not work (JPEGs stay); both belong in the folder's long-press sheet.

Found:
- "rescan folders" did scan, but its result line is only drawn in an empty grid: nothing to see.
- "ignore non-raw files" only kept *new* non-raw files out; those already in the library stayed (P8f's choice).

Built:
1. The folder's long-press sheet has **rescan** (that folder alone; the result line is shown in the sheet: photos by format, new / changed / gone) and, for phone folders, **ignore non-raw files** (kept per folder in the index, table `raw_only`; holds for the folders below; turning it on takes the folder's non-raw photos out of the library, files and sidecars untouched; turning it off brings them back).
2. The sheet shows what the folder holds by format ("12 dng · 35 jpg").
3. The import module loses the switch and "rescan folders" (settings keeps its "rescan" of everything). The old global setting is no longer read; "copy & import…" takes every file picked.

Differs from desktop: darktable's "ignore non-raw images" is an option of the import dialog; here it is a folder's standing setting, because folders are read again on every scan.

Merge when p2a is green and the APK builds.
