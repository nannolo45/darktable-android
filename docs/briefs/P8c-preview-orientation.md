# Brief P8c: rendered previews sent to LightPhotoLibrary come out sideways

Owner's report (30 Nov 2026): a portrait JPEG from a Nikon COOLPIX (EXIF orientation tag ≠ 1), edited in this app on the
phone, shows sideways in LightPhotoLibrary (photo page and tab mosaics). LPL's side (PR LPL#25, merged) found that its
PC agent's darktable exports are upright with orientation tag 1, and that uploads from this app are the likely cause.
LPL now accepts `POST /api/photos/{id}/preview?oriented=0` meaning "this render did not apply the camera orientation"
(it then turns it), and otherwise applies only the upload's own EXIF orientation tag.

Branch `p8c-preview-orientation` from `main`. One PR.

1. **Find the cause** with a public test JPEG and a test RAW that carry orientation 6 and 8 (make the JPEG in the test
   with any tool; a RAW from the public test set with a portrait orientation if one exists). Check, through the engine:
   does the pipe the app renders for the LPL preview (and for its own thumbnails, the darkroom view and exports) apply
   darktable's orientation (the `flip` module's auto-orientation from EXIF, `dt_image_t.orientation`)? Is the EXIF
   orientation read when the app opens a JPEG/RAW (darktable's import path vs the bridge's open)? Does the uploaded
   JPEG carry an orientation tag that contradicts its pixels?
2. **Fix at the source**: every render the app makes (darkroom, thumbnails, export, LPL preview) must be upright exactly
   as desktop darktable shows the same file with the same XMP. Prefer making the engine see the orientation as desktop
   darktable does (bridge change if needed, with a C test id registered). Written JPEGs: orientation tag 1 (or none) on
   upright pixels.
3. **Sidecar compatibility**: an XMP written by the app for a rotated photo must open upright in desktop darktable, and
   a desktop XMP (with or without a flip entry) must open upright in the app. Test both with the fixture.
4. Only if the source cannot be fixed in this package: send `oriented=0` with the LPL preview upload when the render is
   known to be un-oriented, and say why in the PR.
5. Earlier note in PLAN/follow-ups ("orientation override assumes no Exif rotation"): resolve or update it.

Acceptance: bridge tests (if changed) + JVM tests green; an emulator test in p2b opens the rotated JPEG and RAW, checks
the rendered preview is portrait, uploads to StubLpl and checks the stored preview is portrait; all workflows green
(p2a, p2b, p2c, apk-only; engine/g0 if the bridge changed). No personal data.
