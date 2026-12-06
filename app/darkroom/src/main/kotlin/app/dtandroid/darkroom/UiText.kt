// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode

/*
 * Brief P9m: the words of the app's choice lists (enums that carry an English label for the logs and the tests) in the
 * language in use. The English [label]s stay as they are; screens show these.
 */

fun Skin.text(): String = AppText.or(when (this) { Skin.DARKTABLE -> R.string.skin_darktable; Skin.MODERN -> R.string.skin_modern }, key)

fun ThemeMode.text(): String = AppText.get(when (this) { ThemeMode.DARK -> R.string.theme_dark; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.SYSTEM -> R.string.theme_system })

fun AppLanguage.text(): String = when (this) {
    // a language is named in itself, whatever the app shows
    AppLanguage.SYSTEM -> AppText.get(R.string.language_system)
    AppLanguage.ENGLISH -> "English"
    AppLanguage.ITALIAN -> "Italiano"
}

fun LongPressAction.text(): String = AppText.get(when (this) {
    LongPressAction.SELECT -> R.string.longpress_select; LongPressAction.QUICK -> R.string.longpress_quick; LongPressAction.ACTIONS -> R.string.longpress_actions
})

fun ExportTarget.text(): String = AppText.get(when (this) { ExportTarget.DEVICE -> R.string.target_device; ExportTarget.SHARE -> R.string.target_share; ExportTarget.LPL -> R.string.target_lpl })

fun ExportTarget.noteText(): String = AppText.get(when (this) { ExportTarget.DEVICE -> R.string.target_device_note; ExportTarget.SHARE -> R.string.target_share_note; ExportTarget.LPL -> R.string.target_lpl_note })

fun ExportSize.text(): String = AppText.get(when (this) { ExportSize.ORIGINAL -> R.string.size_original; ExportSize.E2048 -> R.string.size_2048; ExportSize.E3840 -> R.string.size_3840 })
