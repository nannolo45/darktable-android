# Bridge test ids

The registry of every id used by `engine/tests/run_tests.sh`. **New ids are taken from here:** add a row for the next
free id (next is **C46**) in the same commit that adds the test, and say in your pull request which id you took.
Two parallel branches once both took C37; `check_test_ids.sh` (run first by `run_tests.sh`, also by hand) now fails
when an id is used in `run_tests.sh` without a row here, when a row has no test, when an id appears twice in this
table, or when a test block with the same id appears twice (T6 and C6 share one block and are the only exceptions,
listed under "Shared ids" below). A sub-test such as C28b, run inside another id's block, gets its own row.

Command: the `dtb_test` sub-command (or the tool) the test runs. Source: file(s) under `engine/tests/` holding the checks.
Brief: the brief (`docs/briefs/`) that introduced it.

| Id | Command | Source | Brief | What |
|----|---------|--------|-------|------|
| T1 | render, modules | dtb_test.c (cmd_render in main flow) | S3 | render equals darktable-cli; modules/history JSON parse |
| T2 | param | dtb_test.c | S3 | parameter change, XMP round trip |
| T3 | instances, exposures, render | dtb_test.c | S3 | multiple instances, reopen |
| T4 | history | dtb_test.c | S3 | history editing |
| T5 | region | dtb_test.c; t5_expected.txt | S3, P1c | region render bounds |
| T6 | guard | dtb_test.c; make_guard_xmps.py | S3 | guard against unknown module / newer version (shares a block with C6) |
| T7 | timing | dtb_test.c | S3 | timing |
| T8 | cancel | dtb_test.c | S3 | cancel a render |
| T9 | mask | dtb_test.c | S3 | parametric mask |
| X1 | extras | dtb_test.c | S3 | export, preview, extras |
| C1 | api | dtb_test.c | P1a | engine_info, image_info, modules JSON |
| C2 | params | dtb_test.c | P1a | paths, types, ranges, params_set, reset |
| C3 | undo | dtb_test.c | P1a | undo/redo |
| C4 | actions | dtb_test.c | P1a | module actions |
| C4d | opencl_lib | dtb_test_p4d.c | P4d | the app's OpenCL library choice is honoured (cr2 only) |
| C5 | threads | dtb_test.c | P1a | set_threads, set_thread_cpus |
| C6 | readonly | dtb_test.c | P1a | read-only refusal (shares a block with T6) |
| C7 | output | dtb_test.c; dtb_test_p1b2.c | P1a | xmp_write, export, metadata_reload |
| C8 | reopen | dtb_test.c | P1c | open(raw, NULL) default edit, open(raw, xmp) |
| C9 | drag | dtb_test.c | P1c | a drag resynchronises one item |
| C10 | e1 | dtb_test.c | P1b | undecodable files refused at open |
| C11 | persist (presets) | dtb_test.c | P1b | presets persist |
| C12 | persist (styles) | dtb_test.c | P1b | styles persist |
| C13 | defedit | dtb_test.c | P1b | default edit equals reopened XMP |
| C14 | actions2 | dtb_test.c | P1b | colorin profiles, denoise, WB tuning, framing, lens |
| C15 | cpus | dtb_test.c | P1b | started with CPU 0 only |
| C16 | times | dtb_test.c | P1b | per-module times |
| C17 | bypass | dtb_test_p1b2.c | P1b2 | a render that leaves one instance out |
| C18 | undohash | dtb_test_p1b2.c | P1b2 | undo/redo keep the history hashes |
| C19 | pickers | dtb_test_p1b2.c | P1b2 | colour pickers, histogram |
| C20 | coords | dtb_test_p1b2.c | P1b2 | coordinates original/picture |
| C21 | blend | dtb_test_p1b2.c | P1b2 | blending |
| C22 | masks | dtb_test_p1b2.c | P1b2 | drawn masks |
| C23 | masks_desktop | dtb_test_p1b2.c | P1b2 | masks against desktop darktable |
| C24 | maskshow | dtb_test_p1b2.c | P1b2 | mask display overlay (P12: uniform and shapeless drawn masks all yellow, off refused; P12c: with tone equalizer on, and its own mask) |
| C25 | dtb_pickref (tool) | dtb_pickref.c, pickref_*.c | P3c | picker actions against darktable's callbacks |
| C26 | masktree | dtb_test_p3d.c | P3d | mask tree |
| C27 | exportprog | dtb_test_p3g.c | P3g | export progress and cancel |
| C28 | snaphist | dtb_test_p3h.c | P3h | render another history position |
| C28b | undomask | dtb_test_p3h.c | P3h | sub-test run inside the C28 block: a drawn mask above the history end survives undo, redo, compress |
| C29 | copypaste; dtb_p3jref (tool) | dtb_test_p3j.c, dtb_p3jref.c | P3j | copy/paste history against desktop |
| C30 | check | dtb_test.c | P2g | stale data.db.lock removed at start |
| C31 | shared | dtb_test_p3l.c | P3l | R11 shared styles/presets |
| C32 | retouch | dtb_test_p3m.c | P3m | retouch shapes, colour look up table |
| C33 | perspective | dtb_test_p3n.c | P3n | perspective guides |
| C34 | memory | dtb_test_p4a.c | P4a | memory info and trim |
| C35 | resources, resources1 | dtb_test_p4b.c | P4b | start-up resource options |
| C36 | opencl | dtb_test_p4b.c | P4b | OpenCL allowed (cr2 only) |
| C37 | rtfocus | dtb_test_p4c.c | P4c | retouch focus |
| C38 | pickwork | dtb_test_p4c.c | P4c | picker in working profile |
| C39 | diffpreset | dtb_test_p4c.c | P4c | diffuse built-in presets |
| C40 | modaudit | dtb_test_p5a.c | P5a | all modules; runs only when named |
| C41 | wbsettings | dtb_test_p6a.c | P6a | white balance settings list, camera presets and fine tuning against wb_presets.json; darktable-cli parity |
| C42 | gradoffset | dtb_test_p6a.c | P6a | graduated density offset (slider); darktable-cli parity |
| C43 | dtb_pickref p6a (tool) | dtb_pickref.c, pickref_*.c | P6a | P6a pickers and buttons, white balance presets' temperature/tint, against darktable's callbacks |
| C44 | lut3dfiles | dtb_test_p6b.c | P6b | LUT folder set through the bridge; .cube, .3dl, Hald .png by relative path; missing file; darktable-cli parity |
| C45 | lensbyhand | dtb_test_p6d.c | P6d | lens correction by hand: camera and lens lists, auto-searches on Exif, get_state, set_camera, set_lens, set_value, one history item each, refusals, undo, XMP round trip, render differs from module off; darktable-cli parity |
| C46 | colordialog | dtb_test_p6e.c | P6e | framing border and frame line colours as the colour dialog writes them (one item, no drift), framing and watermark pickers, watermark list_files and list_fonts, file/text/font/colour/alignment, a text watermark draws pixels, XMP round trip; darktable-cli parity |
| C47 | graphs | dtb_test_p6f.c | P6f | the graph editors' curves (base curve, saturation curve, lowlight, raw denoise, denoise (profiled) wavelets): one params_set is one item and reads back, render differs from the default curve, XMP round trip (parameters and render identical); darktable-cli parity per module |
| C48 | dtb_pickref p6g (tool) | dtb_pickref.c, pickref_*.c | P6g | P6g actions (levels and basic adjustments auto, colour harmonizer analyze, color balance pickers and optimizers, spektrafilm pickers, graduated density line) against darktable's own functions |
| C49 | p6gactions | dtb_test_p6g.c | P6g | P6g actions through the API: one history item, answered values read back, render changes, repeatable, XMP round trip; darktable-cli parity per case |
| C50 | p6hhistory | dtb_test_p6h.c | P6h | one history item and one undo step per action that switches its module on (rgb levels, levels, basic adjustments auto; colour harmonizer analyze); action inside the app's group; graduated density's new line; darktable-cli parity |
| C51 | p6hchecker | dtb_test_p6h.c | P6h | color calibration's colour checker: chart list, box, calibrate (one item), accept (one item, matrix as answered), validate (no item); synthetic chart (tools/p6h-synthetic-images.py) dE lowered, a box off the chart worse; darktable-cli parity |
| C52 | p6hnega | dtb_test_p6h.c | P6h | negadoctor's seven pickers: one item each, values read back, render changes; synthetic negative's film base; darktable-cli parity |
| C53 | dtb_pickref p6h (tool) | dtb_pickref.c, pickref_checker_p6h.c, pickref_negadoctor_p6h.c | P6h | color calibration's colour checker (calibrate, validate; four charts, optimisations, boxes) against darktable's own process(); negadoctor's seven pickers against its callback |
| C54 | p6hdiffuse | dtb_test_p6h.c | P6h | diffuse (lens deblur, medium) render time with 4 and 8 threads asked; a measurement (clamped to the machine's cores) |
| C55 | p6iliquify | dtb_test_p6i.c | P6i | liquify through the API: nodes, add_point, add_path (line, curve), move (every handle), warp_type, node_type, segment, add_node, delete (node, path): one history item each, read back, render changes, refusals leave nothing, one undo per gesture, 100-node limit, processed/image spaces agree, XMP round trip; darktable-cli parity per case |
| C56 | dtb_pickref p6i (tool) | dtb_pickref.c, pickref_liquify_p6i.c | P6i | liquify's actions against desktop's own button_pressed / mouse_moved / button_released (iop/liquify.c compiled with a stand-in view) driven through the same gestures: parameters compared |
| C57 | p6ihand | dtb_test_p6i.c, tools/p6i-liquify-xmp.py | P6i | a liquify history written outside the bridge (hand-packed parameters appended to the test edit): nodes read as written, parameters byte for byte after the bridge's XMP write, darktable-cli on both files equals the bridge |
| C58 | p8corient | dtb_test_p8c.c, tools/p8c-orient-fixtures.py | P8c | EXIF orientation 6 and 8: a JPEG made in the test and copies of the test CR2 with the IFD0 orientation tag set, opened with no XMP, the desktop test XMP (flip "auto") and that XMP without its flip entry: full render, preview pipe and export portrait and upright (export tag 1 or none), equal to darktable-cli; the bridge's XMP after a change renders the same in darktable-cli |
| C59 | p8ameta | dtb_test_p8a.c | P8a | dtb_metadata_set / dtb_metadata_get without a session: rating, colour labels, tags, the metadata editor's fields written to a new sidecar and to a copy of the test edit; darktable re-reading the files (a session and metadata_get) sees them; the edit's history unchanged; partial updates; refusals change nothing; a guarded sidecar never rewritten; RAW unchanged; time per photo |
| C60 | stylecancel | dtb_test.c | P8b | a style applied inside a history group that is cancelled: history and modules as before, no redo step, no `darktable|style|` tag and the change timestamp of before in the XMP; kept: tagged; undo of it keeps the tag as desktop does |
| C61 | p9cgraphs | dtb_test_p9c.c | P9c | tone equalizer's mask_histogram (256 bins over -8..0 EV, counts add up to the pixels, 5 %/95 % deciles ordered, nothing written; off: ARG) and auto exposure / contrast (off: switched on, one item, nothing else; on: one item each, value read back, the mask's middle not further from -4 EV); saturation curve's and colour zones' histograms (counts add up, nothing written) |
| C62 | p10aai | dtb_test_p10a.c | P10a | darktable's AI (USE_AI engines only; runs only when named, DTB_TEST_AI_MODELS = a folder of .dtmodel files): models installed through the bridge; object mask on a synthetic disc (IoU > 0.85) and on the test raw; RGB denoise (PSNR vs input 22..80 dB); 2x upscale (size doubled); raw denoise of a 1024 px sensor crop; each model file on ONNX Runtime per provider (CPU must work; XNNPACK reported) |
| C63 | p10bjobs | dtb_test_p10b.c | P10b | the AI thread (USE_AI engines; only when named, DTB_TEST_AI_MODELS): AI switched off and too little free memory refused (plain message); raw denoise of the whole test raw runs while the engine thread renders previews (renders finish while the job runs); dtb_ai_job_end imports the DNG, groups it with the source, writes its sidecar; RAW unchanged; the DNG opens and renders; a queued job cancelled at once, a running one mid-run (stops within 20 s, nothing written) |
| C64 | p10bobject | dtb_test_p10b.c | P10b | object mask (USE_AI engines; only when named): encode on the AI thread, one tap (coverage, PGM preview), a removing tap, commit as darktable path forms into exposure's mask, one undo step removes it, the XMP read again has the paths |
| C66 | p10bdenoise | dtb_test_p10b.c | P10b | RGB denoise (USE_AI engines; only when named): darktable's export into a denoised TIFF, imported and grouped, opens; cancel mid-run writes nothing |
| C67 | p11eworkflow | dtb_test_p11e.c | P11e | dtb_workflow_set: "scene-referred (filmic)" / "(sigmoid)" / "" decide whether a photo opened without an edit starts with filmic rgb or sigmoid; misspelt values refused |
| C82 | x8conf | dtb_test_x8.c | X8 | dtb_conf_set / dtb_conf_get (whitelisted darktablerc keys of desktop's preferences): unknown key, NULL, misspelt choice, lanczos3 for warp and a bad boolean refused, nothing changed; every key set and read back; pixel interpolator (scaling) bilinear vs lanczos3 changes a render at scale 0.23 and bilinear again gives the first render; compress_xmp_tags never: no params "gz" packed, always: all; omit_tag_hierarchy off: dc:subject holds parent and leaf, on: only the leaf. C81 left for parallel branches |
| C86 | x8bopencl | dtb_test_x8b.c | X8b | dtb_conf_set opencl_scheduling_profile / opencl_fast (desktop's OpenCL scheduling profile and fast mode): misspelt profile and bad boolean refused, nothing changed; every value read back; with the runner's OpenCL library (PoCL, cr2 only, as C4d): "very fast GPU" and fast mode set before the start are applied after it (dtb_opencl_info scheduling_profile, fast_mode) and darktablerc keeps the profile; each profile set while OpenCL runs is applied at once. C85 left for parallel branches |
| C88 | aitab | dtb_test_aitab.c | ai-tab-parity | desktop's preferences › AI through the bridge (USE_AI engines; only when named; two small .dtmodel archives made by run_tests.sh, no download): an imported model is listed by dtb_ai_info with name, version, status, origin "file" and becomes the task's model; plugins/ai/models/active/<task> through dtb_conf_set switches it off ("") and on; bad ids and an unknown task refused, nothing changed; plugins/ai/provider auto / CPU read back, CUDA refused; a catalog model below its min_version is "update_required"; delete leaves the task without a model. C87 left for parallel branches |
| C89 | x10filmic | dtb_test_x10.c | 5.8 parity | filmic rgb's curve graph (module action curve, desktop's look-only view): 256 points inside 0..1 and non-decreasing, the five nodes on the curve, latitude inside the nodes, no history written, a higher contrast steeper around grey |
| C90 | x10harmony | dtb_test_x10h.c | 5.8 parity | colour harmonizer's vectorscope link: module action from_vectorscope sets rule and anchor hue from a guide (history written), to_vectorscope reads the guide back within a degree through the module's RYB tables without history, refusals (harmony 0, rotation 360, missing rotation) change nothing |
| C68 | moduleview | dtb_test_p1b2.c | P12d | a module's own views (module_view render option): tone equalizer mask grey, saturation curve, color zones, color balance rgb (3), highlights clipped, filmic reconstruction mask, demosaic capture sharpening (2), retouch wavelet scale differ from the picture; each leaves the session and the next plain preview unchanged; bad views refused; retouch "auto_levels" action writes ordered preview levels in one history item |
| C70 | x2lighttable | dtb_test_x2.c | X2 | dtb_image_flip (one flip item per call, CW swaps the size, four turns and reset come back, the session's photo refused), dtb_sidecar_load (history replaced, metadata kept, guarded / missing source and guarded target refused), monochrome flag through the XMP's darktable\|mode\|monochrome tag (a new import of a RAW copy gets it back), geo / version name / preserved filename round trip, dtb_image_details, dtb_metadata_fields / field_set; RAW unchanged. C69 left free for the parallel X1 branch |
| C72 | x4tags | dtb_test_x4.c | X4 | dtb_tag_properties_set / dtb_tag_properties: refusals (not an array, darktable's tag, empty step, no name, wrong types) change nothing; category, private and synonyms set and read back, a tag without photos made, unlisted tags cleared; darktable's export of a photo carrying the tags leaves out the category and the private tag and adds synonyms only with the matching metadata flags; an empty set clears all; RAW unchanged. C71 reserved |
| C74 | x5styles | dtb_test_x5.c | X5 | dtb_styles_export (desktop's file name and darktable_style 1.0 format with every item, not_found / exists refused, overwrite, import round trip gives the same items); dtb_style_update (rename keeps items and module order, description, items kept, module order off and on, duplicate as a new style leaving the first unchanged, refusals change nothing); edited styles apply |
| C75 | x5presets | dtb_test_x5.c | X5 | dtb_preset_update: description, auto-apply, filter, model / maker / lens, ranges, format read back; "fits" follows the filter (other camera, non-raw only); built-in and bad values refused; auto-apply honoured by darktable on a RAW copy opened without an edit (on: the preset's exposure; off and another camera: not) |
| C76 | x6display | dtb_test_x6.c | X6 | the render option "display": refusals (types, unknown names, out of range); the clipping indicator (iop/overexposed.c) marks most of the picture at an upper threshold of 1 % and far fewer pixels (under half, at least 20 points fewer) at -30 EV .. 100 %; the raw overexposed indicator (iop/rawoverexposed.c, threshold 0, solid black) blackens most of the preview (rendered from the full-size input) and of a region; focus peaking (common/focus_peaking.h) colours some pixels; after each, the plain preview and region and the session are unchanged; times reported. C73 to C75 reserved for parallel branches |
| C78 | x7raster | dtb_test_x7.c | X7 | raster masks (desktop's "add raster mask"): blend_get raster_sources (off: not offered; on: usable after it, not before), dtb_mask_add type raster read back by dtb_masks, render inside / outside the source circle equals no mask / instance off, inverted, refusals change nothing, undo / redo, XMP round trip; fulcrum parameter_used and reset to 0 EV by a mode without it. C76, C77 reserved for X6 |
| C79 | x7curve | dtb_test_x7.c | X7 | AgX module action "curve" (the graph agx.c draws): 201 points, non-decreasing inside 0..1, pivot on the curve, black / white relative EV, nothing written to history, contrast 2 -> 4 steeper around the pivot |
| C80 | x7icc | dtb_test_x7.c | X7 | user ICC files: colorin / colorout action user_profiles adds files from <configdir>/color/in and /out to the profile lists as darktable does at start (input; output, working when a matrix profile), a non-ICC file listed with loaded false and a reason, second call adds nothing, colorin list_profiles (input, work) and colorout list_profiles (output) list them once, choosing it marks it current and is one history item, listing writes no history |
| C91 | cmclusters | dtb_test_colormapping.c | dt58 | color mapping (colormapping.c): module actions acquire {which} (L histogram and k-means clusters of the module's preview input written as desktop's process_clusters, one history item; source remembered as desktop's flowback), clusters (3x3 sRGB grid per cluster as cluster_preview_draw, no history), set_clusters (gui_changed clears source and target); remembered source taken by a target acquire; refusals change nothing |
| C84 | x9datetime | dtb_test_x9.c | X9 | dtb_metadata_get "datetime" (the RAW's own capture date/time without a sidecar) and dtb_metadata_set "datetime" (desktop's geotagging apply offset / apply date/time): written to the sidecar's exif:DateTimeOriginal, read back by metadata_get, a session (dtb_image_info) and a new import of a RAW copy reading the sidecar; milliseconds kept; date/time and geo in one call; history unchanged; malformed values refused leaving the sidecar unchanged; RAW unchanged. C77 to C83 left for parallel branches |
| C92 | dt58composite | dtb_test_dt58c.c | DT58-composite | composite (iop/overlay.c) with another photo: a JPEG exported 3 EV brighter set through module_action overlay set_image (one history item, `image` reads back file and found, same image again writes nothing), the preview brighter; the open photo itself, a missing file and no path refused with nothing written; opacity 0 as without the overlay; scale 30 %: smaller than full, top left differs from centre; XMP round trip names the same file and renders the same; clear empties it, undo brings it back |
| C93 | x58raster | dtb_test_x58.c | 5.8 | external raster masks (rasterfile, darktable 5.8): action "info" none on a fresh edit; "import" refuses a file that is no PNG / PFM without history; "import" of a PFM writes the entry into "<raw>.dtdata" beside the RAW copy and into the params, one history item; "info" lists the entry present; "vectorize" adds the traced path forms to the mask manager (dtb_masks), one history item; undo removes them |
| C94 | x58export | dtb_test_x58export.c | export-metadata-variables | darktable 5.8 parity export leftovers: dtb_export_metadata_tags (sorted, Xmp.dc.title listed); dtb_variables_expand without a session refused, $(TITLE), $(TAGS), $(GPS.*), $(SEQUENCE), $(EXPORT.EXTENSION^^) as darktable expands them after dtb_metadata_set, $(CATEGORY_EACH[0,x58]) one file name per tag (multi), bad options refused; dtb_export metadata_list writes expanded formulas into the file, bad entries refused and write nothing; RAW unchanged |
| C65 | worker | worker_test.py | P10f | dtb_worker from outside (runs only when named): full-size PNG export against darktable-cli, JPEG at 1024 px with desktop-style names (_1), progress in order, bad request exit 2, missing file reported per item; with DTB_TEST_AI_MODELS: models installed through the worker, raw denoise -> DNG (Bayer CFA / X-Trans linear) that the engine and darktable-cli open again, denoise and 2x upscale -> TIFF of the expected size, SIGTERM during the model -> exit 3, no file |

## Shared ids

`T6` and `C6` are both named in one block of `run_tests.sh` (`if want T6 || want C6`), so each is allowed two `want` lines.
