# Desktop preferences on the phone (brief X8)

Every option of desktop darktable's preferences dialog (docs/inventory/desktop-ui-inventory.md section 6, keys from
docs/inventory/data/prefs.json, darktable at the pinned commit 04477d3) with one decision:

- **a**: added to the phone's settings in this work package, with desktop's label, choices and default, and wired to real
  behaviour (engine keys through `dtb_conf_set`, the rest honoured by the app);
- **b**: already covered by a phone setting (named);
- **c**: not applicable on a phone (reason);
- **—**: applicable, not done in X8 (reason; listed in docs/experiments/X8-preferences-REPORT.md).

Engine keys (a) go to darktable through `dtb_conf_set` (engine/src/x8_conf.c, whitelist, bridge test C82). The app keeps
them in settings/app.json under `desktop_prefs`, named by their darktablerc keys (app/darkroom/.../DesktopPrefs.kt).

The X8 gap list also names "demosaicing for zoomed-out darkroom", "auto-apply chromatic adaptation defaults", "auto-apply
sharpen" and "show/hide deprecated modules": none of them is a preference of the pinned darktable (not in
darktableconfig.xml.in nor in the development manual's processing page); chromatic adaptation now follows "auto-apply
pixel workflow defaults" (covered, P11e).

Counts: **a** 24, **b** 19, **c** 84, **—** 7 (total 134).

## 6.1 general

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| interface language |  | system | **b** | settings › look › language (P9m) |
| theme |  | darktable-elegant-grey | **b** | settings › look › look (skin) and theme (dark, mid grey, light, follow system) |
| condensed module controls |  | off | **c** | desktop CSS density; the phone's spacing comes from the skin tokens |
| rounded module headers |  | off | **c** | desktop CSS; the skins draw the headers |
| focused module border |  | none | **c** | desktop CSS; the skins mark the open module |
| expanded module border |  | none | **c** | desktop CSS |
| accent color |  | none | **c** | desktop CSS; each skin has its accent |
| use system font size |  | on | **b** | always: Android's font size setting scales the app's text |
| font size in points |  | 12 | **c** | Android's font size setting |
| GUI controls and text DPI |  | -1 | **c** | Android's display density |
| reset view panels |  | — | **c** | desktop window panels |
| modify selected theme with CSS tweaks | `themes/usercss` | off | **c** | GTK CSS |

## 6.2 import

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *session options* | | | | |
| base filmroll's directory | `session/base_directory_pattern` | $(PICTURES_FOLDER)/Darktable | **c** | copy & import puts photos into the app's own storage (Android), not a pictures folder the user names |
| filmroll name | `session/sub_directory_pattern` | $(YEAR)$(MONTH)$(DAY)_$(JOBCODE) | **b** | lighttable › import › parameters… › film roll name (ImportParams.filmRollPattern, P9l) |
| keep original filename | `session/use_filename` | false | **b** | import › parameters… › keep original filename (P9l) |
| file naming pattern | `session/filename_pattern` | $(YEAR)$(MONTH)$(DAY)_$(SEQUENCE).$(F… | **b** | import › parameters… › file naming pattern (P9l) |

## 6.3 lighttable

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *thumbnails* | | | | |
| for unaltered images, use raw file instead of embedded JPEG from size | `plugins/lighttable/thumbnail_raw_min_level` | never | **c** | desktop's thumbnail sizes up to 8K; the phone's grid thumbnails are small and come from the embedded JPEG or the edit's render (Thumbnails.kt) |
| high quality processing from size | `plugins/lighttable/thumbnail_hq_min_level` | 720p | **c** | same: no size-dependent pipeline choice for phone-sized thumbnails |
| enable disk backend for thumbnail cache | `cache_disk_backend` | true | **b** | settings › library › thumbnail cache (a disk cache with a size limit, always on) |
| enable disk backend for full preview cache | `cache_disk_backend_full` | false | **c** | the full preview is rendered by the engine when a photo opens; there is no full-preview disk cache |
| enable smooth scrolling for lighttable thumbnails | `thumbtable_fractional_scrolling` | false | **c** | scroll wheel vs touch pad; touch scrolling is always smooth |
| generate thumbnails in background | `backthumbs_mipsize` | never | **c** | background generation of desktop mipmaps while idle; on a phone it would cost battery, thumbnails are made when scanned or shown |
| reset cached thumbnails | `backthumbs_initialize` | false | **b** | settings › about › storage › cache › clear (thumbnails are made again) |
| delimiters for size categories | `plugins/lighttable/thumbnail_sizes` | 120\|400 | **c** | CSS size categories for desktop overlays |
| pattern for the thumbnail extended overlay text | `plugins/lighttable/extended_pattern` | $(FILE_NAME).$(FILE_EXTENSION)$(NL)lt… | **c** | desktop's hover / extended overlay block; phone thumbnails show fixed touch-sized overlays (stars, labels) |
| pattern for the thumbnail tooltip (empty to disable) | `plugins/lighttable/thumbnail_tooltip_pattern` | ltbgt$(FILE_NAME).$(FILE_EXTENSION)lt… | **c** | tooltips need hover |
| *general* | | | | |
| hide built-in presets for utility modules | `plugins/lighttable/hide_default_presets` | false | **c** | the phone's lighttable modules have no presets menu |
| use single-click in the collections module | `plugins/lighttable/collect/single-click` | false | **c** | mouse double-click vs single-click; on the phone a tap is always single |
| prioritize the hovered image over the selected images | `plugins/lighttable/act_on` | true | **c** | hovered image vs selection: there is no hover on a touch screen; actions use the selection or the long-pressed photo |
| expand a single utility module at a time | `lighttable/ui/single_module` | false | **c** | shift-click on module headers |
| scroll utility modules to the top when expanded | `lighttable/ui/scroll_to_module` | false | **c** | side panel scrolling of a desktop window; the phone's panels are drawers |
| rating an image one star twice will not zero out the rating | `rating_one_double_tap` | false | **a** | settings › library › lighttable (app: RatingTap; as desktop, only one star tapped again clears the rating, 13 Dec) |
| show scrollbars for central view | `lighttable/ui/scrollbars` | true | **c** | scrollbars of the central view; touch scrolling |
| show image time with milliseconds | `lighttable/ui/milliseconds` | false | **—** | not done: the library index keeps the EXIF time without sub-seconds (SubSecTime is not read); listed in the report |

## 6.4 darkroom

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *general* | | | | |
| middle mouse button zooms to 200% | `darkroom/mouse/middle_button_cycle_zoom_to_200_percent` | true | **c** | middle mouse button |
| *modules* | | | | |
| display of individual color channels | `channel_display` | false color | **c** | desktop shows a channel while the mouse hovers a parametric mask slider; there is no hover |
| *general* | | | | |
| pattern for the image information line | `plugins/darkroom/image_infos_pattern` | $(EXIF.EXPOSURE) • f/$(EXIF.APERTURE)… | **a** | settings › editing › image information line › pattern (the line under the photo; tablet: next to the name) |
| position of the image information line | `plugins/darkroom/image_infos_position` | bottom | **a** | settings › editing › image information line › position: bottom or hidden (desktop's top positions are where the phone's top bar is) |
| *modules* | | | | |
| hide built-in presets for processing modules | `plugins/darkroom/hide_default_presets` | false | **a** | settings › editing › modules › hide built-in presets for processing modules (presets list) |
| show the guides widget in modules UI | `plugins/darkroom/show_guides_in_ui` | true | **c** | desktop's guides widget inside module panels; the phone's guides are in the darkroom's view sheet (X6) |
| expand a single processing module at a time | `darkroom/ui/single_module` | true | **b** | always on: the phone opens one module at a time (DarkroomState.expanded) |
| only collapse modules in current group | `darkroom/ui/single_module_group_only` | true | **c** | follows from one open module at a time |
| expand the module when it is activated, and collapse it when disabled | `darkroom/ui/activate_expand` | false | **c** | desktop's header on/off button; on the phone a module is switched on from its open panel |
| scroll processing modules to the top when expanded | `darkroom/ui/scroll_to_module` | true | **c** | desktop side panel scrolling; the phone's module list and panel layout decide |
| *general* | | | | |
| border around image in darkroom mode | `plugins/darkroom/ui/border_size` | 10 | **c** | the phone fits the photo to the screen with the theme's inset tokens |
| show scrollbars for central view | `darkroom/ui/scrollbars` | false | **c** | scrollbars of the central view; the phone pans with a finger |
| show loading screen between images | `darkroom/ui/loading_screen` | true | **c** | the phone always shows the next photo's thumbnail under an "opening…" line (desktop's "off" toast); a blank grey screen would hide it |
| *modules* | | | | |
| swap the utility and processing modules panels | `plugins/darkroom/panel_swap` | false | **c** | window layout (left / right panels) |
| show right-side buttons in processing module headers | `darkroom/ui/hide_header_buttons` | always | **c** | buttons shown on mouse-over |
| prompt for name on addition of new instance | `darkroom/ui/rename_new_instance` | false | **—** | not done: a name prompt on new instance; listed in the report |

## 6.5 processing

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *CPU / memory* | | | | |
| darktable resources | `resourcelevel` | default | **b** | settings › editing › processing memory (P4b) |
| *HDR alignment* | | | | |
| auto-align frames when merging HDR brackets | `plugins/lighttable/hdr_merge_auto_align` | true | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| pick the HDR alignment reference automatically | `plugins/lighttable/hdr_merge_auto_reference` | false | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| alignment detail (proxy scale) | `plugins/lighttable/hdr_merge_proxy_scale` | 0.625 | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| shadow lift for feature detection (gamma) | `plugins/lighttable/hdr_merge_feature_gamma` | 2.2 | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| local contrast for feature detection (CLAHE clip) | `plugins/lighttable/hdr_merge_clahe_clip` | 0.0 | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| feature budget per frame (keypoints) | `plugins/lighttable/hdr_merge_sift_keypoints` | 5000 | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| save alignment debug images | `plugins/lighttable/hdr_merge_debug_images` | false | **c** | the phone has no "create HDR" (selected images); it comes with that action |
| *OpenCL GPU acceleration* | | | | |
| activate OpenCL support | `opencl` | ${DEFCONFIG_OPENCL} | **b** | settings › editing › GPU (OpenCL) switch (P4d) |
| OpenCL fast mode | `opencl_fast` | false | **c** | desktop OpenCL compiler tuning; on the phone the GPU check decides whether the GPU is used |
| OpenCL scheduling profile | `opencl_scheduling_profile` | default | **c** | multi-GPU scheduling; a phone has one GPU and the bridge schedules the pipes |
| *OpenCL drivers* | | | | |
| Intel GPU | `clplatform_intelropenclhdgraphics` | ${DEFCONFIG_NONAPPLE} | **c** | desktop OpenCL driver; Android has the phone vendor's driver only |
| Nvidia CUDA | `clplatform_nvidiacuda` | ${DEFCONFIG_NONAPPLE} | **c** | desktop OpenCL driver |
| AMD ROCm | `clplatform_amdacceleratedparallelprocessing` | false | **c** | desktop OpenCL driver |
| RustiCL | `clplatform_rusticl` | ${DEFCONFIG_NONAPPLE} | **c** | desktop OpenCL driver |
| Apple | `clplatform_apple` | ${DEFCONFIG_APPLE} | **c** | desktop OpenCL driver |
| PoCL | `clplatform_portablecomputinglanguage` | false | **c** | desktop OpenCL driver |
| Microsoft OpenCLOn12 | `clplatform_openclon12` | false | **c** | desktop OpenCL driver |
| other platforms | `clplatform_other` | false | **c** | desktop OpenCL driver (the bridge sets it itself when it loads the phone's driver, speed.c) |
| *image processing* | | | | |
| always use LittleCMS 2 to apply output color profile | `plugins/lighttable/export/force_lcms2` | false | **a** | settings › editing › image processing (engine: dtb_conf_set) |
| pixel interpolator (warp) | `plugins/lighttable/export/pixel_interpolator_warp` | bicubic | **a** | settings › editing › image processing (engine) |
| pixel interpolator (scaling) | `plugins/lighttable/export/pixel_interpolator` | lanczos3 | **a** | settings › editing › image processing (engine) |
| LUT 3D root folder | `plugins/darkroom/lut3d/def_path` | $(home) | **b** | settings › editing › styles, presets & LUTs › LUT files (the app's LUT folder, dtb_lut_folder_set) |
| raster mask files root folder | `plugins/darkroom/segments/def_path` | $(home) | **c** | the external raster mask module has no phone panel yet (X7 gap); the folder comes with it |
| auto-apply pixel workflow defaults | `plugins/darkroom/workflow` | scene-referred (sigmoid) | **b** | settings › editing › new edits › auto-apply pixel workflow defaults (P11e) |
| auto-apply per camera basecurve presets | `plugins/darkroom/basecurve/auto_apply_percamera_presets` | false | **a** | settings › editing › image processing (engine) |
| detect monochrome previews | `ui/detect_mono_exif` | false | **a** | settings › editing › image processing (engine) |
| show warning messages | `plugins/darkroom/show_warnings` | true | **c** | darktable raises module warnings only for modules with desktop panels (imageop.c: module->gui_data); the engine runs without them |

## 6.6 security

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *general* | | | | |
| ask before removing images from the library | `ask_before_remove` | true | **a** | settings › library › security (app: lighttable remove asks) |
| ask before deleting images from disk | `ask_before_delete` | true | **a** | settings › library › security |
| ask before discarding history stack | `ask_before_discard` | true | **a** | settings › library › security |
| try to use trash when deleting images | `send_to_trash` | true | **c** | files in the user's folders are deleted in place (File.delete); Android's trash only holds MediaStore items, which these are not (P8i) |
| ask before moving images from film roll folder | `ask_before_move` | true | **a** | settings › library › security |
| ask before copying images to new film roll folder | `ask_before_copy` | true | **a** | settings › library › security (app: copy… asks before the folder picker) |
| ask before removing empty folders | `ask_before_rmdir` | false | **c** | the app never removes folders after moving or deleting photos |
| ask before deleting a tag | `plugins/lighttable/tagging/ask_before_delete_tag` | true | **a** | settings › library › security (tag dictionary) |
| ask before deleting a style | `plugins/lighttable/style/ask_before_delete_style` | true | **a** | settings › library › security (lighttable and darkroom styles) |
| ask before deleting a preset | `plugins/lighttable/preset/ask_before_delete_preset` | true | **a** | settings › library › security (darkroom presets) |
| ask before exporting in overwrite mode | `plugins/lighttable/export/ask_before_export_overwrite` | true | **a** | settings › library › security (export with "on conflict: overwrite") |
| *other* | | | | |
| password storage backend to use | `plugins/pwstorage/pwstorage_backend` | auto | **c** | libsecret / kwallet; LightPhotoLibrary's device tokens are kept by the app |
| auto login to storage server | `plugins/imageio/storage/export/auto_login` | false | **c** | desktop storage server login; the phone has no such storage |
| executable for playing audio files | `plugins/lighttable/audio_player` | ${DEFCONFIG_AUDIOPLAYER} | **c** | external program for camera voice notes |

## 6.7 storage

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *database* | | | | |
| allow for multiple workspaces | `database/multiple_workspace` | false | **c** | the phone has one library index, rebuilt from folders and sidecars |
| create database snapshot | `database/create_snapshot` | once a week | **c** | the phone's library index is not darktable's library.db; the edits are the sidecars |
| how many snapshots to keep | `database/keep_snapshots` | 10 | **c** | same |
| *XMP sidecar files* | | | | |
| create XMP files | `write_sidecar_files` | on import | **a** | settings › library › XMP sidecar files › create XMP files and setup step 5: never / after edit / on import, default on import, as desktop ("never" keeps the edits inside the app; it replaced the former "write .xmp next to the photo" switch, 13 Dec) |
| store XMP tags in compressed format | `compress_xmp_tags` | only large entries | **a** | settings › library › XMP sidecar files (engine) |
| auto-save interval | `autosave_interval` | 10 | **—** | not done: the phone writes the edit when it leaves or switches photos (DarkroomController.save); a timed save would cancel renders in flight; listed in the report |
| look for updated XMP files on startup | `run_crawler_on_start` | false | **b** | settings › library › check folders for new photos when the app opens (changed sidecars are read again by their time stamp) |

## 6.8 miscellaneous

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| *shortcuts with multiple instances* | | | | |
| prefer focused instance | `accel/prefer_focused` | true | **c** | keyboard shortcuts |
| prefer expanded instances | `accel/prefer_expanded` | false | **c** | keyboard shortcuts |
| prefer enabled instances | `accel/prefer_enabled` | false | **c** | keyboard shortcuts |
| prefer unmasked instances | `accel/prefer_unmasked` | false | **c** | keyboard shortcuts |
| selection order | `accel/select_order` | last instance | **c** | keyboard shortcuts |
| allow visual assignment to specific instances | `accel/assign_instance` | false | **c** | keyboard shortcuts |
| *interface* | | | | |
| show splash screen at startup | `show_splash_screen` | true | **c** | Android's start screen |
| show welcome screen on next run | `ui/show_welcome_screen` | true | **b** | settings › about › tutorial › run the setup again (P13a) |
| load default shortcuts at startup | `accel/load_defaults` | true | **c** | keyboard shortcuts |
| scale slider step with min/max | `bauhaus/zoom_step` | true | **c** | mouse wheel slider steps (sliders are not changed by X8) |
| marker shape | `bauhaus/marker_shape` | triangle | **c** | slider drawing comes from the skin (ui-theme) |
| automatically update module name | `darkroom/ui/auto_module_name_update` | true | **a** | settings › editing › modules (engine) |
| *slideshow view* | | | | |
| waiting time between each image in slideshow | `slideshow_delay` | 5 | **c** | no slideshow view on the phone yet (X9 needs a direction) |
| *tags* | | | | |
| omit hierarchy in simple tag lists | `omit_tag_hierarchy` | false | **a** | settings › library › XMP sidecar files (engine) |
| *interface* | | | | |
| sort built-in presets first | `modules/default_presets_first` | true | **a** | settings › editing › modules (presets list) |
| *map / geolocalization view* | | | | |
| pretty print the image location | `plugins/lighttable/metadata_view/pretty_location` | true | **—** | not done: the image information shows latitude / longitude as the engine gives them; listed in the report |
| *interface* | | | | |
| mouse wheel scrolls modules side panel by default | `darkroom/ui/sidebar_scroll_default` | false | **c** | mouse wheel |
| enable touchpad gestures in darkroom | `darkroom/ui/touchpad_gestures` | true | **b** | touch gestures are always on; settings › touch configures them |
| constrain darkroom zoom between screen fit and 100% | `darkroom/ui/constrain_zoom` | true | **—** | not done: the phone's pinch zoom has its own limits; the X6 zoom chips touch the same code; listed in the report |
| always show panels' scrollbars | `panel_scrollbars_always_visible` | true | **c** | desktop panel scrollbars |
| duration of the UI transitions in ms | `darkroom/ui/transition_duration` | 250 | **c** | Android's animator duration scale (developer options) governs animations |
| auto-scroll filmstrip to center on selected image | `filmstrip/ui/auto_scroll` | true | **—** | not done: the phone's filmstrip does not scroll by itself yet; listed in the report |
| position of the scopes module | `plugins/darkroom/histogram/panel_position` | right | **c** | window layout |
| method to use for getting the display profile | `ui_last/display_profile_source` | all | **c** | X11 atom / colord; Android shows sRGB |
| convert to the display profile in darktable | `ui_last/display_force_cairo` | false | **c** | desktop compositor workaround |
| display profile file | `ui_last/display_profile_file` |  | **c** | desktop display ICC file; Android shows sRGB |
| order or exclude MIDI devices | `plugins/midi/devices` |  | **c** | MIDI controllers |

## 6.9 to 6.12, and keys outside the dialog

| Option | Key | Default | Decision | Phone setting / reason |
|---|---|---|---|---|
| OpenCL devices (one row per device) |  | — | **c** | desktop devices; the phone's one GPU is settings › editing › GPU |
| 6.9 shortcuts tab |  | — | **c** | keyboard, mouse, MIDI and gamepad shortcuts; settings › touch holds the phone's gestures |
| 6.10 presets tab |  | — | **b** | each module's presets list › edit preset (X5: name, description, auto-apply, filter) |
| 6.11 Lua options |  | — | **c** | no Lua in the phone engine |
| 6.12 AI tab |  | — | **b** | settings › AI (P10b) |
| show mask indicator in module headers (not in the dialog in this darktable) | `darkroom/ui/show_mask_indicator` | true | **a** | settings › editing › modules (named by the X8 gap list) |
| import: initial rating | `ui_last/import_initial_rating` | 1 | **b** | lighttable › import › parameters… › initial rating (P9l) |
| import: ignore EXIF rating | `ui_last/ignore_exif_rating` | false | **—** | not done: the phone's library index never reads EXIF ratings (it starts photos at the initial rating), so the switch would only reach the engine and make index and sidecar disagree; open question in the report |

