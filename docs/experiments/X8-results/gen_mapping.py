#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
# Brief X8: writes docs/inventory/preferences-mapping.md from docs/inventory/data/prefs.json and the decisions below;
# fails when a key of the preferences dialog has no decision.
#   python3 -I docs/experiments/X8-results/gen_mapping.py docs/inventory/data/prefs.json > docs/inventory/preferences-mapping.md
import json,sys
d=json.load(open(sys.argv[1]))
keys={k['name']:k for k in d['keys']}
A,B,C,N='a','b','c','—'
D={
# import
'session/base_directory_pattern':(C,"copy & import puts photos into the app's own storage (Android), not a pictures folder the user names"),
'session/sub_directory_pattern':(B,"lighttable › import › parameters… › film roll name (ImportParams.filmRollPattern, P9l)"),
'session/use_filename':(B,"import › parameters… › keep original filename (P9l)"),
'session/filename_pattern':(B,"import › parameters… › file naming pattern (P9l)"),
# lighttable general
'plugins/lighttable/hide_default_presets':(C,"the phone's lighttable modules have no presets menu"),
'plugins/lighttable/collect/single-click':(C,"mouse double-click vs single-click; on the phone a tap is always single"),
'plugins/lighttable/act_on':(C,"hovered image vs selection: there is no hover on a touch screen; actions use the selection or the long-pressed photo"),
'lighttable/ui/single_module':(C,"shift-click on module headers"),
'lighttable/ui/scroll_to_module':(C,"side panel scrolling of a desktop window; the phone's panels are drawers"),
'rating_one_double_tap':(A,"settings › library › lighttable (app: RatingTap)"),
'lighttable/ui/scrollbars':(C,"scrollbars of the central view; touch scrolling"),
'lighttable/ui/milliseconds':(N,"not done: the library index keeps the EXIF time without sub-seconds (SubSecTime is not read); listed in the report"),
# thumbs
'plugins/lighttable/thumbnail_raw_min_level':(C,"desktop's thumbnail sizes up to 8K; the phone's grid thumbnails are small and come from the embedded JPEG or the edit's render (Thumbnails.kt)"),
'plugins/lighttable/thumbnail_hq_min_level':(C,"same: no size-dependent pipeline choice for phone-sized thumbnails"),
'cache_disk_backend':(B,"settings › library › thumbnail cache (a disk cache with a size limit, always on)"),
'cache_disk_backend_full':(C,"the full preview is rendered by the engine when a photo opens; there is no full-preview disk cache"),
'thumbtable_fractional_scrolling':(C,"scroll wheel vs touch pad; touch scrolling is always smooth"),
'backthumbs_mipsize':(C,"background generation of desktop mipmaps while idle; on a phone it would cost battery, thumbnails are made when scanned or shown"),
'backthumbs_initialize':(B,"settings › about › storage › cache › clear (thumbnails are made again)"),
'plugins/lighttable/thumbnail_sizes':(C,"CSS size categories for desktop overlays"),
'plugins/lighttable/extended_pattern':(C,"desktop's hover / extended overlay block; phone thumbnails show fixed touch-sized overlays (stars, labels)"),
'plugins/lighttable/thumbnail_tooltip_pattern':(C,"tooltips need hover"),
# darkroom general
'darkroom/mouse/middle_button_cycle_zoom_to_200_percent':(C,"middle mouse button"),
'plugins/darkroom/image_infos_pattern':(A,"settings › editing › image information line › pattern (the line under the photo; tablet: next to the name)"),
'plugins/darkroom/image_infos_position':(A,"settings › editing › image information line › position: bottom or hidden (desktop's top positions are where the phone's top bar is)"),
'plugins/darkroom/ui/border_size':(C,"the phone fits the photo to the screen with the theme's inset tokens"),
'darkroom/ui/scrollbars':(C,"scrollbars of the central view; the phone pans with a finger"),
'darkroom/ui/loading_screen':(C,"the phone always shows the next photo's thumbnail under an \"opening…\" line (desktop's \"off\" toast); a blank grey screen would hide it"),
# darkroom modules
'channel_display':(C,"desktop shows a channel while the mouse hovers a parametric mask slider; there is no hover"),
'plugins/darkroom/hide_default_presets':(A,"settings › editing › modules › hide built-in presets for processing modules (presets list)"),
'plugins/darkroom/show_guides_in_ui':(C,"desktop's guides widget inside module panels; the phone's guides are in the darkroom's view sheet (X6)"),
'darkroom/ui/single_module':(B,"always on: the phone opens one module at a time (DarkroomState.expanded)"),
'darkroom/ui/single_module_group_only':(C,"follows from one open module at a time"),
'darkroom/ui/activate_expand':(C,"desktop's header on/off button; on the phone a module is switched on from its open panel"),
'darkroom/ui/scroll_to_module':(C,"desktop side panel scrolling; the phone's module list and panel layout decide"),
'plugins/darkroom/panel_swap':(C,"window layout (left / right panels)"),
'darkroom/ui/hide_header_buttons':(C,"buttons shown on mouse-over"),
'darkroom/ui/rename_new_instance':(N,"not done: a name prompt on new instance; listed in the report"),
# processing
'plugins/lighttable/export/force_lcms2':(A,"settings › editing › image processing (engine: dtb_conf_set)"),
'plugins/lighttable/export/pixel_interpolator_warp':(A,"settings › editing › image processing (engine)"),
'plugins/lighttable/export/pixel_interpolator':(A,"settings › editing › image processing (engine)"),
'plugins/darkroom/lut3d/def_path':(B,"settings › editing › styles, presets & LUTs › LUT files (the app's LUT folder, dtb_lut_folder_set)"),
'plugins/darkroom/segments/def_path':(C,"the external raster mask module has no phone panel yet (X7 gap); the folder comes with it"),
'plugins/darkroom/workflow':(B,"settings › editing › new edits › auto-apply pixel workflow defaults (P11e)"),
'plugins/darkroom/basecurve/auto_apply_percamera_presets':(A,"settings › editing › image processing (engine)"),
'ui/detect_mono_exif':(A,"settings › editing › image processing (engine)"),
'plugins/darkroom/show_warnings':(C,"darktable raises module warnings only for modules with desktop panels (imageop.c: module->gui_data); the engine runs without them"),
'resourcelevel':(B,"settings › editing › processing memory (P4b)"),
'opencl':(B,"settings › editing › GPU (OpenCL) switch (P4d)"),
'opencl_fast':(C,"desktop OpenCL compiler tuning; on the phone the GPU check decides whether the GPU is used"),
'opencl_scheduling_profile':(C,"multi-GPU scheduling; a phone has one GPU and the bridge schedules the pipes"),
'clplatform_intelropenclhdgraphics':(C,"desktop OpenCL driver; Android has the phone vendor's driver only"),
'clplatform_nvidiacuda':(C,"desktop OpenCL driver"),
'clplatform_amdacceleratedparallelprocessing':(C,"desktop OpenCL driver"),
'clplatform_rusticl':(C,"desktop OpenCL driver"),
'clplatform_apple':(C,"desktop OpenCL driver"),
'clplatform_portablecomputinglanguage':(C,"desktop OpenCL driver"),
'clplatform_openclon12':(C,"desktop OpenCL driver"),
'clplatform_other':(C,"desktop OpenCL driver (the bridge sets it itself when it loads the phone's driver, speed.c)"),
# security
'ask_before_remove':(A,"settings › library › security (app: lighttable remove asks)"),
'ask_before_delete':(A,"settings › library › security"),
'ask_before_discard':(A,"settings › library › security"),
'send_to_trash':(C,"files in the user's folders are deleted in place (File.delete); Android's trash only holds MediaStore items, which these are not (P8i)"),
'ask_before_move':(A,"settings › library › security"),
'ask_before_copy':(A,"settings › library › security (app: copy… asks before the folder picker)"),
'ask_before_rmdir':(C,"the app never removes folders after moving or deleting photos"),
'plugins/lighttable/tagging/ask_before_delete_tag':(A,"settings › library › security (tag dictionary)"),
'plugins/lighttable/style/ask_before_delete_style':(A,"settings › library › security (lighttable and darkroom styles)"),
'plugins/lighttable/preset/ask_before_delete_preset':(A,"settings › library › security (darkroom presets)"),
'plugins/lighttable/export/ask_before_export_overwrite':(A,"settings › library › security (export with \"on conflict: overwrite\")"),
'plugins/pwstorage/pwstorage_backend':(C,"libsecret / kwallet; LightPhotoLibrary's device tokens are kept by the app"),
'plugins/imageio/storage/export/auto_login':(C,"desktop storage server login; the phone has no such storage"),
'plugins/lighttable/audio_player':(C,"external program for camera voice notes"),
# storage
'database/multiple_workspace':(C,"the phone has one library index, rebuilt from folders and sidecars"),
'database/create_snapshot':(C,"the phone's library index is not darktable's library.db; the edits are the sidecars"),
'database/keep_snapshots':(C,"same"),
'write_sidecar_files':(A,"settings › library › XMP sidecar files › create XMP files: after edit / on import (desktop's \"never\" = \"write the XMP next to the photo\" off)"),
'compress_xmp_tags':(A,"settings › library › XMP sidecar files (engine)"),
'autosave_interval':(N,"not done: the phone writes the edit when it leaves or switches photos (DarkroomController.save); a timed save would cancel renders in flight; listed in the report"),
'run_crawler_on_start':(B,"settings › library › check folders for new photos when the app opens (changed sidecars are read again by their time stamp)"),
# misc interface
'show_splash_screen':(C,"Android's start screen"),
'ui/show_welcome_screen':(B,"settings › about › tutorial › run the setup again (P13a)"),
'accel/load_defaults':(C,"keyboard shortcuts"),
'bauhaus/zoom_step':(C,"mouse wheel slider steps (sliders are not changed by X8)"),
'bauhaus/marker_shape':(C,"slider drawing comes from the skin (ui-theme)"),
'darkroom/ui/auto_module_name_update':(A,"settings › editing › modules (engine)"),
'modules/default_presets_first':(A,"settings › editing › modules (presets list)"),
'darkroom/ui/sidebar_scroll_default':(C,"mouse wheel"),
'darkroom/ui/touchpad_gestures':(B,"touch gestures are always on; settings › touch configures them"),
'darkroom/ui/constrain_zoom':(N,"not done: the phone's pinch zoom has its own limits; the X6 zoom chips touch the same code; listed in the report"),
'panel_scrollbars_always_visible':(C,"desktop panel scrollbars"),
'darkroom/ui/transition_duration':(C,"Android's animator duration scale (developer options) governs animations"),
'filmstrip/ui/auto_scroll':(N,"not done: the phone's filmstrip does not scroll by itself yet; listed in the report"),
'plugins/darkroom/histogram/panel_position':(C,"window layout"),
'ui_last/display_profile_source':(C,"X11 atom / colord; Android shows sRGB"),
'ui_last/display_force_cairo':(C,"desktop compositor workaround"),
'ui_last/display_profile_file':(C,"desktop display ICC file; Android shows sRGB"),
'plugins/midi/devices':(C,"MIDI controllers"),
'omit_tag_hierarchy':(A,"settings › library › XMP sidecar files (engine)"),
'accel/prefer_focused':(C,"keyboard shortcuts"),
'accel/prefer_expanded':(C,"keyboard shortcuts"),
'accel/prefer_enabled':(C,"keyboard shortcuts"),
'accel/prefer_unmasked':(C,"keyboard shortcuts"),
'accel/select_order':(C,"keyboard shortcuts"),
'accel/assign_instance':(C,"keyboard shortcuts"),
'plugins/lighttable/metadata_view/pretty_location':(N,"not done: the image information shows latitude / longitude as the engine gives them; listed in the report"),
'slideshow_delay':(C,"no slideshow view on the phone yet (X9 needs a direction)"),
}
# HDR
for k in keys:
    if k.startswith('plugins/lighttable/hdr_merge'): D[k]=(C,"the phone has no \"create HDR\" (selected images); it comes with that action")
tabs=[('import','6.2 import'),('lighttable','6.3 lighttable'),('darkroom','6.4 darkroom'),('processing','6.5 processing'),('security','6.6 security'),('storage','6.7 storage'),('misc','6.8 miscellaneous')]
secname={}
for t in d['tabs']:
    for s in t['sections']: secname[(t['name'],s['name'] or 'general')]=s['title']
dialog=[k for k in d['keys'] if k['tab']]
missing=[k['name'] for k in dialog if k['name'] not in D]
if missing: print("MISSING",missing,file=sys.stderr); sys.exit(1)
cnt={A:0,B:0,C:0,N:0}
out=[]
def row(label,key,dec,why,default):
    cnt[dec]+=1
    k=f"`{key}`" if key else ""
    out.append(f"| {label} | {k} | {default} | **{dec}** | {why} |")
GEN=[("interface language","",B,"settings › look › language (P9m)","system"),
("theme","",B,"settings › look › look (skin) and theme (dark, mid grey, light, follow system)","darktable-elegant-grey"),
("condensed module controls","",C,"desktop CSS density; the phone's spacing comes from the skin tokens","off"),
("rounded module headers","",C,"desktop CSS; the skins draw the headers","off"),
("focused module border","",C,"desktop CSS; the skins mark the open module","none"),
("expanded module border","",C,"desktop CSS","none"),
("accent color","",C,"desktop CSS; each skin has its accent","none"),
("use system font size","",B,"always: Android's font size setting scales the app's text","on"),
("font size in points","",C,"Android's font size setting","12"),
("GUI controls and text DPI","",C,"Android's display density","-1"),
("reset view panels","",C,"desktop window panels","—"),
("modify selected theme with CSS tweaks","themes/usercss",C,"GTK CSS","off")]
out.append("## 6.1 general\n\n| Option | Key | Default | Decision | Phone setting / reason |\n|---|---|---|---|---|")
for g in GEN: row(g[0],g[1],g[2],g[3],g[4])
for t,title in tabs:
    out.append(f"\n## {title}\n\n| Option | Key | Default | Decision | Phone setting / reason |\n|---|---|---|---|---|")
    last=None
    for k in dialog:
        if k['tab']!=t: continue
        sec=secname.get((t,k['section'] or 'general'),k['section'])
        if sec!=last: out.append(f"| *{sec}* | | | | |"); last=sec
        dec,why=D[k['name']]
        default=str(k.get('default')).replace('|','\\|')
        if len(default)>40: default=default[:37]+'…'
        row(k['short'] or k['name'],k['name'],dec,why,default)
out.append("\n## 6.9 to 6.12, and keys outside the dialog\n\n| Option | Key | Default | Decision | Phone setting / reason |\n|---|---|---|---|---|")
for r in [("OpenCL devices (one row per device)","",C,"desktop devices; the phone's one GPU is settings › editing › GPU","—"),
("6.9 shortcuts tab","",C,"keyboard, mouse, MIDI and gamepad shortcuts; settings › touch holds the phone's gestures","—"),
("6.10 presets tab","",B,"each module's presets list › edit preset (X5: name, description, auto-apply, filter)","—"),
("6.11 Lua options","",C,"no Lua in the phone engine","—"),
("6.12 AI tab","",B,"settings › AI (P10b)","—"),
("show mask indicator in module headers (not in the dialog in this darktable)","darkroom/ui/show_mask_indicator",A,"settings › editing › modules (named by the X8 gap list)","true"),
("import: initial rating","ui_last/import_initial_rating",B,"lighttable › import › parameters… › initial rating (P9l)","1"),
("import: ignore EXIF rating","ui_last/ignore_exif_rating",N,"not done: the phone's library index never reads EXIF ratings (it starts photos at the initial rating), so the switch would only reach the engine and make index and sidecar disagree; open question in the report","false"),
]: row(*r)
hdr="""# Desktop preferences on the phone (brief X8)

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

"""
summary=f"Counts: **a** {cnt[A]}, **b** {cnt[B]}, **c** {cnt[C]}, **—** {cnt[N]} (total {sum(cnt.values())}).\n\n"
print(hdr+summary+"\n".join(out)+"\n")
print(json.dumps(cnt),file=sys.stderr)
