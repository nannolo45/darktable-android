# P9k · desktop's import and folder options: audit, "update path to files…", "include subfolders"

Request (6 Dec 2026): check desktop's source for the options of import and of the folder menu and cover them.
Read: `src/libs/import.c`, `src/libs/collect.c`, `data/darktableconfig.xml.in` at the pinned commit (04477d3).

## Folder menu (collections, right click on a folder or film roll)
| desktop | app |
|---|---|
| update path to files… | **built here**: folder sheet › "update path to files…" (pick where the files are now; rows, settings and app-kept sidecars follow; nothing is moved on disk) |
| remove… | P9h: "remove from the library…" |
| – | app only: rename…, rescan, ignore non-raw files, include subfolders |

## Import dialog ("add to library…")
| desktop | app |
|---|---|
| ignore non-raw images | P9i/P9j |
| recursive directory | **built here**: "include subfolders" in import (default on, as the app did until now) and per folder in its sheet |
| select only new images / select all, none, new / mark already imported | no file list: a folder is added whole and read again on rescan; a photo already in the library is never added twice. Not built |
| keep this window open | does not apply |
| initial rating | **P9l**: import › parameters… › initial rating (0 to 5, default 1) |
| apply metadata (title, description, creator, publisher, rights, presets), tags | **P9l**: import › parameters… (no presets: the engine has none to offer) |
| import tags from XMP | always on (the sidecar is read) |
| places (home, pictures, mounted, custom), thumbnails, sort by name/modified | Android's folder picker |

## "copy & import…"
| desktop | app |
|---|---|
| import job, override today's date, base film roll directory, film roll name, file naming pattern | **P9l**: import › parameters… › naming rules; the base directory is the app's copy folder |
| keep original filename | **P9l**: a switch, on by default here |
| copy & import from camera, tethered shoot, mount camera | not built (gphoto2 is not in the port) |

## Built
1. "update path to files…" (index `renameFolder` without a disk rename, then the new folder is read; the collection follows).
2. "include subfolders": index table `flat`; the scan does not enter folders below a flat folder (a folder below it that was added itself is still read).

Differs from desktop: "recursive directory" is off by default there; here "include subfolders" is on by default, because the app has always read subfolders and existing libraries depend on it.

Merge when p2a is green and the APK builds.
