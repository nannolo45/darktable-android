// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode

/*
 * Brief P9m: the words of the app's choice lists (enums that carry an English label for the logs and the tests) in the
 * language in use. The English [label]s stay as they are; screens show these.
 */

fun Skin.text(): String = AppText.or(when (this) { Skin.DARKTABLE -> R.string.skin_darktable; Skin.MODERN -> R.string.skin_modern; Skin.SUMI -> R.string.skin_sumi; Skin.SOFT -> R.string.skin_soft; Skin.ORIGINAL -> R.string.skin_original; Skin.FILMBOX -> R.string.skin_filmbox; Skin.INSTANT -> R.string.skin_instant; Skin.GRADE -> R.string.skin_grade }, label)

fun ThemeMode.text(): String = AppText.get(when (this) { ThemeMode.DARK -> R.string.theme_dark; ThemeMode.MID -> R.string.theme_mid; ThemeMode.LIGHT -> R.string.theme_light; ThemeMode.SYSTEM -> R.string.theme_system })

fun AppLanguage.text(): String =
    // a language is named in itself, as desktop names it ("Deutsch (de)", "English"), whatever the app shows
    if (this == AppLanguage.SYSTEM) AppText.get(R.string.language_system) else name

fun LongPressAction.text(): String = AppText.get(when (this) {
    LongPressAction.SELECT -> R.string.longpress_select; LongPressAction.QUICK -> R.string.longpress_quick; LongPressAction.ACTIONS -> R.string.longpress_actions
    LongPressAction.PREVIEW -> R.string.longpress_preview
})

fun ExportTarget.text(): String = AppText.get(when (this) { ExportTarget.DEVICE -> R.string.target_device; ExportTarget.SHARE -> R.string.target_share; ExportTarget.LPL -> R.string.target_lpl })

fun ExportTarget.noteText(): String = AppText.get(when (this) { ExportTarget.DEVICE -> R.string.target_device_note; ExportTarget.SHARE -> R.string.target_share_note; ExportTarget.LPL -> R.string.target_lpl_note })

fun ExportSize.text(): String = AppText.get(when (this) { ExportSize.ORIGINAL -> R.string.size_original; ExportSize.E2048 -> R.string.size_2048; ExportSize.E3840 -> R.string.size_3840 })

/** brief P11a: settings › gestures */
fun NavView.text(): String = AppText.get(when (this) { NavView.LIGHTTABLE -> R.string.gesture_view_lighttable; NavView.DARKROOM -> R.string.gesture_view_darkroom })

fun NavGesture.text(): String = AppText.get(when (this) {
    NavGesture.EDGE_LEFT -> R.string.gesture_edge_left; NavGesture.EDGE_RIGHT -> R.string.gesture_edge_right
    NavGesture.TOP_LEFT -> R.string.gesture_top_left; NavGesture.TOP_RIGHT -> R.string.gesture_top_right
    NavGesture.BOTTOM_LEFT -> R.string.gesture_bottom_left; NavGesture.BOTTOM_RIGHT -> R.string.gesture_bottom_right
    NavGesture.SWIPE_LEFT -> R.string.gesture_swipe_left; NavGesture.SWIPE_RIGHT -> R.string.gesture_swipe_right
    NavGesture.TWO_LEFT -> R.string.gesture_two_left; NavGesture.TWO_RIGHT -> R.string.gesture_two_right
    NavGesture.TWO_UP -> R.string.gesture_two_up; NavGesture.TWO_DOWN -> R.string.gesture_two_down
    NavGesture.TWO_TAP -> R.string.gesture_two_tap
})

/** an action's words in [view] ("switch view" is "open the darkroom" in the lighttable, "back to the lighttable" in the darkroom) */
fun NavAction.text(view: NavView): String = AppText.get(when (this) {
    NavAction.NONE -> R.string.gaction_none
    NavAction.LEFT_PANEL -> R.string.gaction_left_panel; NavAction.RIGHT_PANEL -> R.string.gaction_right_panel
    NavAction.SWITCH_VIEW -> if (view == NavView.LIGHTTABLE) R.string.gaction_to_darkroom else R.string.gaction_to_lighttable
    NavAction.SETTINGS -> R.string.gaction_settings
    NavAction.SELECT_ALL -> R.string.gaction_select_all; NavAction.SELECT_NONE -> R.string.gaction_select_none
    NavAction.GRID_LIST -> R.string.gaction_grid_list
    NavAction.FULL_PREVIEW -> R.string.gaction_full_preview
    NavAction.NEXT_PHOTO -> R.string.gaction_next_photo; NavAction.PREVIOUS_PHOTO -> R.string.gaction_previous_photo
    NavAction.UNDO -> R.string.gaction_undo; NavAction.REDO -> R.string.gaction_redo
    NavAction.FILMSTRIP -> R.string.gaction_filmstrip
    NavAction.VIEW_AIDS -> R.string.gaction_view_aids; NavAction.SCOPE -> R.string.gaction_scope
})

fun PanelClose.text(): String = AppText.get(when (this) {
    PanelClose.OPPOSITE -> R.string.gclose_opposite; PanelClose.SAME -> R.string.gclose_same; PanelClose.EITHER -> R.string.gclose_either
})
