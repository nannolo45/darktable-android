# P9d: LightPhotoLibrary photos as film rolls and folders; thumbnails after a restart

## Item 1: film rolls and folders (owner, phone, 4 Dec 2026)
Photos from LightPhotoLibrary appear in the lighttable (collections > film roll / folder, image information) under the
place they were sent from in LPL, as darktable desktop would show a folder tree:
- from a library folder: that folder's path (film roll = its last name);
- from a series: the series path down to the frame or strip (`Grecia > Athens > Bnw > 02`, film roll `02`).
Not a number, as before (`files/lpl/work/<server>/<id>/` was the film roll).

**Cause (checked on the code).** `WorkStore` keeps each photo in its own folder; `AppLibrary.rescan` scans each
`work/<server>` root and `LibraryScanner` sets a row's `folder` to the directory of the file; `CollectionKind.FILM_ROLL` /
`FOLDER` (`valuesOf`, `matches`), the film-roll line of the image information and "select film roll" all read
`LibraryImage.folder`, whose last part is the LPL id.

**Route (a): keep the layout, map the display.** The files, XMPs, versions, previews, state and the agent's keys all use
`<server>/<id>/`; the id folder is what keeps two photos named `IMG_0001.RAF` from different NAS folders apart. Moving to
`work/<server>/<place>/<file>` (b) would need a one-time migration of files that may hold unsynced edits, and file names
repeat across places. So `LibraryImage` gets `nasFolder` (a new index column, added to old indexes on open) and
`rollFolder = nasFolder ?: folder`; the real `folder` stays for every file operation. Everything shown or collected uses
`rollFolder`; collections saved before still match (a value that is the old directory is accepted).
Where the place comes from: R21 (PLAN 4.3), a `place` list in the edit job / link, kept in the photo's state; without it
the NAS folder from `relpath` in `/checkout` (already in LPL's answer, no contract change), kept in the state and asked
once for photos taken before. Plain build: unaffected (`NoLpl`).

## Item 2: edited photo shows the camera's preview after a restart
**Cause.** `AppLibrary.thumbnail` keyed its disk cache on the index row (`xmpMtime`, `edited`), and `rendered()` fell back
to the embedded JPEG when the engine was not ready within 10 s (it starts after the list) or the render failed, and that
fallback was then written to the cache under the key of the edit. After a restart the cached camera preview was served
until the sidecar changed, i.e. until the photo was opened in the darkroom again. Also the row can lag behind the files
(the folder scan does not run at the start for phone folders).
**Fix.** Key from the files as they are (`ThumbCachePolicy.key`: path, version, sidecar time and size, photo time); whether
the photo is edited is read from the sidecar; the embedded preview is only a placeholder for an edited photo: never
cached (`mayStore`), the lighttable asks again every 5 s (12 times) until the render comes; the render is also stored for
the darkroom's filmstrip. `FileThumbnailStore` names files after the photo's path too (file names repeat across folders).

## Tests
JVM: `P9dFilmRollsTest` in `library` and `lpl` (scan names, tree, counts, old collections, old index, place cleaning,
latest send wins, backfill, cache rule). Short CI only; no emulator tests.
