// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme

/**
 * Owner, 20 Dec 2026: darktable's modules or the simplified sliders, chosen first thing in settings › darkroom &
 * processing (not in the darkroom, where switching mid-edit is not wanted and the line took room), with what the
 * difference is and how the two are handled one tap away.
 */
@Composable
internal fun EditModeSection(l1: L1Prefs, onL1: ((L1Prefs) -> L1Prefs) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    DtSection(stringResource(R.string.setup_how_edit), stringResource(R.string.edit_mode_note)) {
        DtSectionBody {
            Option(stringResource(R.string.setup_edit_modules), stringResource(R.string.setup_edit_modules_note), !l1.simplified,
                "edit with modules") { onL1 { it.copy(simplified = false) } }
            Option(stringResource(R.string.setup_edit_simplified), stringResource(R.string.setup_edit_simplified_note), l1.simplified,
                "edit with sliders") { onL1 { it.copy(simplified = true) } }
            DtSettingRow(stringResource(R.string.edit_mode_info_title), onClick = { open = !open }, icon = app.dtandroid.ui.icons.DtIcon.Info,
                description = "modules or sliders: what is the difference")
            if (open) for (id in listOf(R.string.edit_mode_info_modules, R.string.edit_mode_info_sliders, R.string.edit_mode_info_same,
                R.string.edit_mode_info_custom, R.string.edit_mode_info_files, R.string.edit_mode_info_masks, R.string.edit_mode_info_rest)) {
                DtText(stringResource(id), DtTheme.type.label, DtTheme.colors.text,
                    Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 8)
            }
        }
    }
}
