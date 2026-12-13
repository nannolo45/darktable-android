# X2: lighttable actions and image data

Branch `x2-lighttable-actions`. Work package X2 of `docs/inventory/gap-list.md`. The reference was desktop darktable 5.7 (`src/libs/image.c`, `src/common/image.c`, `src/common/history.c`, `src/libs/metadata.c`, `src/common/metadata.c`, `src/control/jobs/control_jobs.c` at the pinned upstream commit).

## 1. What was asked and what was delivered

| Item | Status | Notes |
|---|---|---|
| Rotate CCW / CW / reset rotation | done | `dtb_image_flip`: uses the orientation arithmetic of `dt_image_flip`, then `dt_image_set_flip` (one flip history item, as desktop writes it). A photo that is open in the darkroom is closed first. The bridge refuses the session's photo. |
| Group / ungroup | done (logic only) | `Grouping` on the index's existing `image_groups` table. The leader is the first photo's group leader, as on desktop. When a leader is ungrouped, the next member takes over the group. **The grid does not show groups yet**: no G badge and no collapsing. Image information shows the group id. |
| Refresh EXIF | partly | Reads the EXIF again from the file into the phone's index (androidx ExifInterface). It does not run darktable's `dt_exif_read`. The engine's in-memory library keeps what it read when it imported the photo. |
| Monochrome / colour | done | `dtb_metadata_set {"monochrome": bool}` changes the same flags as `_image_set_monochrome_flag`. Desktop keeps this flag in library.db, and the app's library is `:memory:`. So after reading an XMP, the bridge now restores the flag from the `darktable|mode|monochrome` tag, in `dtb_open` and in the lighttable load. See question 1. |
| Copy… / move… | done | Uses Android's folder picker (needs "all files access"). Each photo's file and the sidecars of all its versions go to the chosen folder, with the same names. A file that is already there is never overwritten: that photo is left out and named in the message. Move asks for confirmation (like delete), copies, checks the sizes, then removes the originals and their index rows. LightPhotoLibrary photos can be copied but not moved. A destination outside the library is added to the library. RAW files are only read. "Copy locally" and "resync local copy" are not done: they are desktop's feature for off-line media. |
| Selection-bar choices | done | New choices: rotate left, rotate right, copy…, move…, group, paste metadata (settings › selection bar, and the "more" sheet). |
| Metadata copy / paste / clear, "what" toggles, merge / overwrite | done | `MetadataCopy` follows `_execute_metadata`. Merge adds labels and tags and sets only the source's non-empty fields. Overwrite replaces them and clears the target's visible fields. Geo tags always take the source's value. Clear asks for confirmation. The "what" and mode choices last only while the app runs (desktop keeps them in darktablerc). |
| Load sidecar file… | done (as desktop) | `dtb_sidecar_load` = `dt_history_load_and_apply(..., history_only=TRUE)`: the file's history replaces the photo's, and the metadata stays. **Desktop has no append mode for this button**, so none was added. The brief's "append/overwrite" is not met for that reason. A source file with unknown modules or newer module versions is refused, because those parts would be lost. |
| Write sidecar files | done | Each sidecar is written again with darktable's writer (`dtb_metadata_set {}`). A photo with no sidecar gets one. |
| Metadata editor: version name, image id | done / not shown | Version name and preserved filename are added, as desktop's editor shows them. Image id is internal on desktop (`data.meta_data.internal`), so it is not editable here. It is shown in image information. |
| Per-field visible / private preferences | done | A ⚙ in the module header opens a sheet. It uses `dtb_metadata_fields` and `dtb_metadata_field_set` and is stored in darktable's `data.meta_data` (data.db, so it lasts across starts). Export leaves out fields that are hidden or private (`common/exif.cc`). The editor shows only the visible fields. Fields are now read from the engine, so creator and the other fields show their real values. |
| Image information | done | New `dtb_image_details` call. New rows: image id, group id, import, change, export and print timestamps, flags (monochrome), exposure bias, exposure program, white balance, flash, metering mode, crop factor, focus distance, latitude, longitude, elevation, creator, publisher, rights, notes, version name, preserved filename. Each is placed in desktop's order. Not added: local copy, export width / height, 35 mm equivalent, categories. |

## 2. Bridge changes (`engine/include/dtbridge.h`)
- `dtb_metadata_set` and `dtb_metadata_get` gain `version_name`, `preserved_filename`, `geo` and `monochrome`. What `get` returns can still be passed straight to `set`, which LighttableBatch's discard relies on.
- New calls: `dtb_image_flip`, `dtb_sidecar_load`, `dtb_image_details`, `dtb_metadata_fields`, `dtb_metadata_field_set`. They are in the new file `engine/src/lighttable.c`, with their JNI and Kotlin API.
- `engine/src/output.c` is untouched, to avoid conflicts with the X1 branch.
- New bridge test **C70** (`x2lighttable`). I used C70 rather than C69 and left C69 free for the parallel X1 branch, so the two branches do not take the same id.

## 3. How to reproduce
```
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/engine.yml/dispatches -f ref=x2-lighttable-actions
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/g0-app.yml/dispatches -f ref=x2-lighttable-actions -f 'inputs[tests]=C70 C59'
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/p2a-app.yml/dispatches -f ref=x2-lighttable-actions
gh api -X POST repos/nannolo45/darktable-android/actions/workflows/apk-only.yml/dispatches -f ref=x2-lighttable-actions
python3 -I tools/l10n/check-strings.py
```

## 4. Results
- engine run 49061247569: success (arm64 and x86_64).
- g0-app run 49061249130, linux job: **C70 and C59 PASS** on cr2, raf and arw, and the RAW files are unchanged. The log is in `X2-bridge-tests-g0-49061249130.txt`. Example: a CW turn makes 3908x2602 into 2602x3908, four more turns bring it back, and reset brings it back; load sidecar takes 9, 12 and 14 entries and keeps title and rating. The apk job of that same run failed with the first app compile error, which was fixed afterwards.
- p2a-app run 49064189560: BUILD SUCCESSFUL. All unit and Robolectric tests pass, including `X2SelectionActionsTest` (library) and `X2LighttableActionsTest` (6 tests).
- An earlier p2a run (49062034232) had 3 failures: Italian labels cut off in 3 columns, and the tests scrolling where no column scrolls. Both were fixed.
- apk-only: success on b43991a (run 49063549129), and run again on the final commit (see the hand-off).
- check-strings: 1023 strings, 0 problems.

## 5. Upstream notes
- `dt_image_flip` returns early for the darkroom's image and records an undo. The bridge reuses its arithmetic and calls `dt_image_set_flip` directly.
- The user's monochrome flag is not in the XMP: only the tag is, and `dt_exif_xmp_read` does not set the flag from the tag.

## 6. Open questions for the reviewer
1. Is it acceptable for the bridge to restore the monochrome flag from the `darktable|mode|monochrome` tag in `dtb_open`? Without it the flag is lost at every restart. This changes the rendering of any photo whose XMP has that tag, as desktop would render it.
2. Groups are now stored but nothing in the grid shows them yet. Should a G badge and a collapsed view go into X3 or here?
3. Should the metadata "what" toggles and mode be saved in settings?

## What to check on a phone
- Rotate a photo left and right in the right panel, then use reset rotation. The thumbnail should turn, and the darkroom should open turned.
- Copy and move photos to another folder. The move question should appear first, and a second copy into the same folder should leave the photo out with a message.
- Metadata tab: copy from one photo and paste onto others, in merge mode and in overwrite mode. Also try clear, monochrome and colour.
- History stack: load sidecar file… with a desktop XMP.
- Metadata editor: the ⚙ preferences. Hide version name, mark creator private, then export and check that creator is not in the file.
- Image information: the new rows on a photo with GPS data.
