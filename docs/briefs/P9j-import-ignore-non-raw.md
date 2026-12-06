# P9j · "ignore non-raw files" back in import

Phone test, 6 Dec 2026: the switch is wanted when adding a folder too (P9i had moved it to the folder's sheet only).

- Import module: "ignore non-raw files" switch again (the app setting `ignore_non_raw`, remembered).
- "add to library…" with the switch on: the added folder gets its own "ignore non-raw files" (index table `raw_only`), so its non-raw files never enter the library; change it later from the folder's long press in collections.
- "copy & import…" with the switch on: non-raw files picked (and their sidecars) are skipped, with a line saying how many.
- The scan itself still follows only the folders' own settings (P9i).

Merge when p2a is green and the APK builds.
