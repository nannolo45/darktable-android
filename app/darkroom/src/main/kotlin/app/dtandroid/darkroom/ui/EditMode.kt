// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme

/**
 * Owner, 20 Dec 2026: "edit with  modules | sliders  (i)", a slim line of its own at the top of the module panel, in
 * both modes, so the choice is seen (the same as settings › module layout › how you edit).
 */
@Composable
fun EditModeRow(controller: DarkroomController, simplified: Boolean) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.button).background(c.header).padding(start = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(stringResource(R.string.edit_mode_with), DtTheme.type.small, c.textMuted, Modifier.weight(1f), maxLines = 1)
        EditModeSwitch(controller, simplified)
    }
    Divider()
}

/** darktable's modules or the simplified sliders, and the (i) that explains them. */
@Composable
fun EditModeSwitch(controller: DarkroomController, simplified: Boolean, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Row(modifier.fillMaxHeight().tourAnchor(TourAnchor.DR_EDIT_MODE), verticalAlignment = Alignment.CenterVertically) {
        for ((label, on) in listOf(stringResource(R.string.edit_mode_modules) to !simplified, stringResource(R.string.edit_mode_sliders) to simplified)) {
            Box(
                Modifier.fillMaxHeight().activeTab(on)
                    .clickable(enabled = !on, role = Role.Tab) { controller.setSimplified(!simplified) }
                    .semantics { contentDescription = "edit with $label"; selected = on }
                    .padding(horizontal = DtTheme.space.s1),
                contentAlignment = Alignment.Center,
            ) { DtText(label, DtTheme.type.small, activeTabText(on, c.textMuted), maxLines = 1) }
        }
        DtIconButton(DtIcon.Info, "modules or sliders: what is the difference", c.textMuted, { controller.setOverlay(Overlay.EditModeInfo) })
    }
}

/** The (i): what each mode is, that both are the same darktable edit, and how sliders map onto modules. */
@Composable
internal fun BoxScope.EditModeInfoSheet(close: () -> Unit, maxW: androidx.compose.ui.unit.Dp?) {
    val c = DtTheme.colors
    Sheet(stringResource(R.string.edit_mode_info_title), close, maxW) {
        for (id in listOf(R.string.edit_mode_info_modules, R.string.edit_mode_info_sliders, R.string.edit_mode_info_same,
            R.string.edit_mode_info_custom, R.string.edit_mode_info_files, R.string.edit_mode_info_masks, R.string.edit_mode_info_rest)) {
            DtText(stringResource(id), DtTheme.type.label, c.text, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 8)
        }
    }
}
