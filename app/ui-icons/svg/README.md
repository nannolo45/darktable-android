# Icons

One SVG per icon, stroke style on a 24 x 24 grid, drawn in black (`#000000`): the app tints them with the
theme's colours. The file name is the icon's meaning (`power.svg` is `DtIcon.Power`, `chevronDown.svg` is
`DtIcon.ChevronDown`). At build time each file is converted to an Android vector drawable and the
registry `DtIcon` is generated from the file names (`app/ui-icons/build.gradle.kts`). Replacing an icon is
replacing one file; adding a file adds an icon.

Supported SVG: what Android's own converter (`Svg2Vector`) accepts; keep to `path`, `rect`, `circle`,
`line`, `polyline`, with `fill="none"` and a stroke.

One exception to the stroke style: `sliderMarker.svg`, the small filled triangle under a slider's value
(10 x 6, as in the mockups).

Second exception: `favoriteOn.svg`, the filled star of a favourite style (brief P3b), next to the outlined
`favorite.svg`, so the two states differ in shape and not only in tint.

Third exception: `invert.svg` (brief P3d), a circle with its left half filled, darktable's sign for an inverted
mask or shape.

Brief P3d added `mask.svg` (the mask indicator in a module's header) and the five shape icons `maskBrush.svg`,
`maskCircle.svg`, `maskEllipse.svg`, `maskGradient.svg`, `maskPath.svg`, drawn after the approved mockup
(docs/design/mockups/P3d-Masks.html).

Brief PUI3a added the l1 layout's icons: `export.svg` (export button in its top bar), `compare.svg` (the
before/after comparison), and two of its tools: `modules.svg` (sliders) and `styles.svg` (stacked frames).

Brief P3f added `versions.svg` (the versions chip and sheet), `duplicate.svg` and `duplicateVirgin.svg`
(the two buttons of the versions sheet), drawn after the approved mockup (docs/design/mockups/P3f-Versions.html).

Brief P3n added the three structure buttons of rotate and perspective: `perspectiveRectangle.svg`,
`perspectiveFindLines.svg` and `perspectiveDrawLines.svg`, drawn after the approved mockup (owner, 25 Nov 2026).

Brief P6e added `alignMark.svg`, the mark in each of the nine cells of watermark's alignment grid (desktop's 3 x 3
toggle buttons): the cell's place in the grid says the alignment, the selected cell is highlighted.

Brief P8b added the lightcraft-style darkroom's bar and "more" icons: `history.svg` (clock), `snapshots.svg`,
`info.svg`, `copy.svg`, `copySelective.svg`, `paste.svg`, `pasteSelective.svg`, `pasteOnto.svg`, `settings.svg`,
`layout.svg` (module layout), and the view switches and folders of the modules and styles tabs: `viewList.svg`,
`viewGrid.svg`, `viewRail.svg`, `folder.svg`.

Brief P8b section 5 (the l1 file menu) added `share.svg`, `sync.svg`, `saveFile.svg` (JPEG to a file) and
`sidecar.svg` (save XMP).

Brief P8e redrew `settings.svg` as a cog (eight teeth around a hole; the earlier drawing read as a sun) and
added `syncOff.svg` (the sync arrows struck through), the lighttable tile's "not synced yet" mark.

Brief P8g added the lighttable tab bar's icons: `filter.svg` (a funnel), `sort.svg` (arrows down and up) and
`perRow.svg` (a small and a large square: thumbnails per row).

Brief P8i added `trash.svg`, the delete button of the lighttable's multi-select header (drawn in the destructive colour).

P12 (owner, 10 Dec 2026) added desktop's mask mode icons, drawn after dtgtk/paint.c (darktable's own drawings):
`maskModeOff.svg` (dtgtk_cairo_paint_cancel), `maskModeUniform.svg`, `maskModeDrawn.svg`, `maskModeParametric.svg` and
`maskModeDrawnParametric.svg` (dtgtk_cairo_paint_masks_uniform, _drawn, _parametric, _drawn_and_parametric; desktop's
gradient ring is a plain stroke here, its two ticks filled), `showMask.svg` (dtgtk_cairo_paint_showmask, filled with a
round hole: the masks page's show / hide mask button), and retouch's algorithms `toolHeal.svg` (filled square with a
cross cut out), `toolClone.svg`, `toolFill.svg` (the bucket's contents filled) and `toolBlur.svg`
(dtgtk_cairo_paint_tool_heal, _clone, _fill, _blur). The drawings are generated from desktop's coordinates.

P12b added desktop's icons of module buttons, also generated from dtgtk/paint.c: `masksEye.svg` (retouch's "show and
edit shapes", dtgtk_cairo_paint_masks_eye; its dashes drawn one by one, as SVG dash arrays are not converted),
`eyeToggle.svg` ("temporarily switch off shapes", dtgtk_cairo_paint_eye_toggle, filled pupil), `refresh.svg`
(colour checker "recompute"), `softproof.svg` (colour checker "validate", filled with a triangle cut out) and
`fitVertical.svg`, `fitHorizontal.svg`, `fitBoth.svg` (rotate and perspective's fit buttons,
dtgtk_cairo_paint_perspective 1, 2, 3). Buttons whose desktop icon matches one already here use it: `camera.svg`
(AgX "read exposure", colour harmonizer "analyze"), `styles.svg` (AgX "reset primaries"), `check.svg` (colour checker
"accept"), `folder.svg` (lut 3D "choose…"), `showMask.svg` (retouch "display masks").

P12c added, from dtgtk/paint.c: `bulb.svg` (white balance "camera reference", dtgtk_cairo_paint_bulb; "as shot" uses
`camera.svg`, "user modified" `maskModeDrawn.svg`, as desktop), `cutForms.svg` and `pasteForms.svg` (retouch's cut
and paste of a scale's shapes), `solidArrowDown.svg` (lens's find camera / find lens, dtgtk_cairo_paint_solid_arrow
pointing down). Spektrafilm's "reset only this section" uses `reset.svg`.

P12d added, from dtgtk/paint.c: `autoLevels.svg` (retouch "auto levels", dtgtk_cairo_paint_auto_levels) and
`waveletScale.svg` (retouch "display wavelet scale", dtgtk_cairo_paint_display_wavelet_scale, its "off" drawing).
The modules' own "display mask" buttons and quads (tone equalizer, saturation curve, filmic, color zones,
highlights, demosaic, color balance rgb) use `showMask.svg` (dtgtk_cairo_paint_showmask), as desktop.

Brief P13b-2 added `arrowRight.svg`: the direction of a swipe or drag in the setup's pictures and the tours' cues
(turned for left, up and down).
