// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.AskBefore
import app.dtandroid.darkroom.CreateXmp
import app.dtandroid.darkroom.DesktopPrefs
import app.dtandroid.darkroom.InfoLinePosition
import app.dtandroid.darkroom.R

/**
 * Brief X8: desktop's preferences on the phone's settings pages, with darktable's labels, choices and defaults
 * (docs/inventory/preferences-mapping.md lists every desktop preference and where it went). The rows change
 * [app.dtandroid.darkroom.AppPrefs.desktop]; the app passes the engine's keys on to darktable (dtb_conf_set).
 */
private fun SettingsActions.desktop(change: (DesktopPrefs) -> DesktopPrefs) = onPrefs { it.copy(desktop = change(it.desktop)) }

private fun SettingsActions.ask(change: (AskBefore) -> AskBefore) = desktop { it.copy(ask = change(it.ask)) }

@Composable
private fun compressText(v: String): String = when (v) {
    "never" -> stringResource(R.string.x8_compress_never)
    "always" -> stringResource(R.string.x8_compress_always)
    else -> stringResource(R.string.x8_compress_large)
}

@Composable
internal fun createXmpText(v: CreateXmp): String = stringResource(when (v) {
    CreateXmp.NEVER -> R.string.x8_xmp_never
    CreateXmp.AFTER_EDIT -> R.string.x8_xmp_after_edit
    CreateXmp.ON_IMPORT -> R.string.x8_xmp_on_import
})

@Composable
private fun positionText(v: InfoLinePosition): String = stringResource(if (v == InfoLinePosition.HIDDEN) R.string.x8_pos_hidden else R.string.x8_pos_bottom)

/** settings › editing: desktop's "image processing", the modules' options and the image information line */
@Composable
internal fun DesktopEditingSections(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit, type: (SettingsText) -> Unit) {
    val d = ui.prefs.desktop
    DtSection(stringResource(R.string.x8_sec_processing), stringResource(R.string.x8_processing_note)) {
        val warp = DesktopPrefs.WARP_CHOICES
        ChoiceRow(stringResource(R.string.x8_warp), d.pixelInterpolatorWarp, warp, warp.indexOf(d.pixelInterpolatorWarp), choose) { i ->
            a.desktop { it.copy(pixelInterpolatorWarp = warp[i]) }
        }
        val scaling = DesktopPrefs.SCALING_CHOICES
        ChoiceRow(stringResource(R.string.x8_scaling), d.pixelInterpolatorScaling, scaling, scaling.indexOf(d.pixelInterpolatorScaling), choose) { i ->
            a.desktop { it.copy(pixelInterpolatorScaling = scaling[i]) }
        }
        DtSwitchRow(stringResource(R.string.x8_lcms2), d.forceLcms2, { a.desktop { it.copy(forceLcms2 = !it.forceLcms2) } })
        DtSwitchRow(stringResource(R.string.x8_basecurve), d.basecurvePerCamera, { a.desktop { it.copy(basecurvePerCamera = !it.basecurvePerCamera) } })
        DtSwitchRow(stringResource(R.string.x8_mono), d.detectMonochrome, { a.desktop { it.copy(detectMonochrome = !it.detectMonochrome) } })
    }
    DtSection(stringResource(R.string.x8_sec_modules), stringResource(R.string.x8_modules_note)) {
        DtSwitchRow(stringResource(R.string.x8_mask_indicator), d.maskIndicator, { a.desktop { it.copy(maskIndicator = !it.maskIndicator) } })
        DtSwitchRow(stringResource(R.string.x8_hide_builtin), d.hideBuiltinPresets, { a.desktop { it.copy(hideBuiltinPresets = !it.hideBuiltinPresets) } })
        DtSwitchRow(stringResource(R.string.x8_builtin_first), d.builtinPresetsFirst, { a.desktop { it.copy(builtinPresetsFirst = !it.builtinPresetsFirst) } })
        DtSwitchRow(stringResource(R.string.x8_module_name), d.autoModuleName, { a.desktop { it.copy(autoModuleName = !it.autoModuleName) } })
    }
    DtSection(stringResource(R.string.x8_sec_info_line), stringResource(R.string.x8_info_note)) {
        val title = stringResource(R.string.x8_info_pattern)
        DtSettingRow(title, d.infoPattern, { type(SettingsText(title, d.infoPattern) { v -> a.desktop { it.copy(infoPattern = v) } }) })
        val positions = InfoLinePosition.entries
        val names = positions.map { positionText(it) }
        ChoiceRow(stringResource(R.string.x8_info_position), positionText(d.infoPosition), names, positions.indexOf(d.infoPosition), choose) { i ->
            a.desktop { it.copy(infoPosition = positions[i]) }
        }
        DtSettingRow(stringResource(R.string.x8_info_reset), onClick = { a.desktop { it.copy(infoPattern = DesktopPrefs.DEFAULT_INFO_PATTERN) } },
            enabled = d.infoPattern != DesktopPrefs.DEFAULT_INFO_PATTERN)
    }
}

/** settings › library: desktop's XMP sidecar files, the lighttable's rating option and "security" (ask before …) */
@Composable
internal fun DesktopLibrarySections(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val d = ui.prefs.desktop
    DtSection(stringResource(R.string.x8_sec_xmp), stringResource(R.string.x8_xmp_note)) {
        val modes = CreateXmp.entries
        val names = modes.map { createXmpText(it) }
        ChoiceRow(stringResource(R.string.x8_create_xmp), createXmpText(d.createXmp), names, modes.indexOf(d.createXmp), choose) { i ->
            a.desktop { it.copy(createXmp = modes[i]) }
        }
        val all = DesktopPrefs.COMPRESS_CHOICES
        val texts = all.map { compressText(it) }
        ChoiceRow(stringResource(R.string.x8_compress), compressText(d.compressXmp), texts, all.indexOf(d.compressXmp), choose) { i ->
            a.desktop { it.copy(compressXmp = all[i]) }
        }
        DtSwitchRow(stringResource(R.string.x8_omit), d.omitTagHierarchy, { a.desktop { it.copy(omitTagHierarchy = !it.omitTagHierarchy) } })
    }
    DtSection(stringResource(R.string.x8_sec_lighttable), stringResource(R.string.x8_rating_note)) {
        DtSwitchRow(stringResource(R.string.x8_rating_keep), d.ratingOneDoubleTap, { a.desktop { it.copy(ratingOneDoubleTap = !it.ratingOneDoubleTap) } })
    }
    val k = d.ask
    DtSection(stringResource(R.string.x8_sec_security), stringResource(R.string.x8_security_note)) {
        DtSwitchRow(stringResource(R.string.x8_ask_remove), k.remove, { a.ask { it.copy(remove = !it.remove) } })
        DtSwitchRow(stringResource(R.string.x8_ask_delete), k.delete, { a.ask { it.copy(delete = !it.delete) } })
        DtSwitchRow(stringResource(R.string.x8_ask_discard), k.discard, { a.ask { it.copy(discard = !it.discard) } })
        DtSwitchRow(stringResource(R.string.x8_ask_move), k.move, { a.ask { it.copy(move = !it.move) } })
        DtSwitchRow(stringResource(R.string.x8_ask_copy), k.copy, { a.ask { it.copy(copy = !it.copy) } })
        DtSwitchRow(stringResource(R.string.x8_ask_tag), k.deleteTag, { a.ask { it.copy(deleteTag = !it.deleteTag) } })
        DtSwitchRow(stringResource(R.string.x8_ask_style), k.deleteStyle, { a.ask { it.copy(deleteStyle = !it.deleteStyle) } })
        DtSwitchRow(stringResource(R.string.x8_ask_preset), k.deletePreset, { a.ask { it.copy(deletePreset = !it.deletePreset) } })
        DtSwitchRow(stringResource(R.string.x8_ask_export), k.exportOverwrite, { a.ask { it.copy(exportOverwrite = !it.exportOverwrite) } })
    }
}

/** the search's entries of [DesktopEditingSections] */
@Composable
internal fun desktopEditingIndex(add: (String, String?, SettingsCategory, Int?, String) -> Unit) {
    val ed = SettingsCategory.EDITING
    val proc = stringResource(R.string.x8_sec_processing)
    val words = stringResource(R.string.x8_keywords_processing)
    for (id in listOf(R.string.x8_warp, R.string.x8_scaling, R.string.x8_lcms2, R.string.x8_basecurve, R.string.x8_mono))
        add(stringResource(id), proc, ed, null, words)
    val mod = stringResource(R.string.x8_sec_modules)
    for (id in listOf(R.string.x8_mask_indicator, R.string.x8_hide_builtin, R.string.x8_builtin_first, R.string.x8_module_name))
        add(stringResource(id), mod, ed, null, "preset")
    val info = stringResource(R.string.x8_sec_info_line)
    add(stringResource(R.string.x8_info_pattern), info, ed, null, "exif")
    add(stringResource(R.string.x8_info_position), info, ed, null, "exif")
}

/** the search's entries of [DesktopLibrarySections] */
@Composable
internal fun desktopLibraryIndex(add: (String, String?, SettingsCategory, Int?, String) -> Unit) {
    val lib = SettingsCategory.LIBRARY
    val xmp = stringResource(R.string.x8_sec_xmp)
    for (id in listOf(R.string.x8_create_xmp, R.string.x8_compress, R.string.x8_omit)) add(stringResource(id), xmp, lib, null, "xmp sidecar")
    add(stringResource(R.string.x8_rating_keep), stringResource(R.string.x8_sec_lighttable), lib, null, "star")
    val sec = stringResource(R.string.x8_sec_security)
    val words = stringResource(R.string.x8_keywords_security)
    for (id in listOf(R.string.x8_ask_remove, R.string.x8_ask_delete, R.string.x8_ask_discard, R.string.x8_ask_move, R.string.x8_ask_copy,
                      R.string.x8_ask_tag, R.string.x8_ask_style, R.string.x8_ask_preset, R.string.x8_ask_export))
        add(stringResource(id), sec, lib, null, words)
}
