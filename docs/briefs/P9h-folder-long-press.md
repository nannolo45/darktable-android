# P9h · folder tree: long press to rename or remove

Phone test, 6 Dec 2026. In the lighttable's collections module (property "folder"), a long press on a folder of the tree opens a sheet:

1. **rename…** (phone folders): the folder is renamed on disk (needs "all files access"); the index rows keep their ids and import times; sidecars kept in the app's folder follow; a collection on the folder follows. A LightPhotoLibrary folder is renamed in LightPhotoLibrary (the item is off, with a note).
2. **remove from the library…** (phone folders): the folder and its photos leave the index, the files stay. A folder below an added folder is left out of later scans until it is added again (table `excluded`). **remove from this phone…** (LightPhotoLibrary folders): the lighttable's delete over the folder's photos (unsynced edits are kept and listed, as before).

Also checked: DNG files are in the scan's and the raw filter's lists (test added, lower and upper case).

Merge when p2a is green and the APK builds (short tests only).
