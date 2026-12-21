// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.R
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Owner, 20 Dec 2026: darktable's modules or the simplified sliders, chosen first thing in settings › darkroom &
 * processing (not in the darkroom, where switching mid-edit is not wanted and the line took room), with what the
 * difference is and how the two are handled one tap away.
 * Owner, 21 Dec 2026: the same two choices as the setup's (each with its picture: the real darkroom drawn small), and the
 * difference as a small picture of sliders moving modules and a few short lines with icons instead of a wall of text.
 */
@Composable
internal fun EditModeSection(l1: L1Prefs, onL1: ((L1Prefs) -> L1Prefs) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val p = LocalSettingsPics.current
    @Composable fun pic(description: String, prefs: L1Prefs) =
        Miniature(DtTheme.sizes.pictureOption, "picture $description") { MiniDarkroom(p?.darkroom, prefs) }
    DtSection(stringResource(R.string.setup_how_edit), stringResource(R.string.edit_mode_note)) {
        PictureOption(stringResource(R.string.setup_edit_modules), stringResource(R.string.setup_edit_modules_note), !l1.simplified,
            "edit with modules", { onL1 { it.copy(simplified = false) } }) { pic("edit with modules", l1.copy(simplified = false)) }
        PictureOption(stringResource(R.string.setup_edit_simplified), stringResource(R.string.setup_edit_simplified_note), l1.simplified,
            "edit with sliders", { onL1 { it.copy(simplified = true) } }) { pic("edit with simplified sliders", l1.copy(simplified = true)) }
        DtSettingRow(stringResource(R.string.edit_mode_info_title), onClick = { open = !open }, icon = DtIcon.Info,
            description = "modules or sliders: what is the difference")
        if (open) DtSectionBody {
            DtText(stringResource(R.string.edit_map_title), DtTheme.type.small, DtTheme.colors.accent,
                Modifier.padding(horizontal = DtTheme.space.s3), maxLines = 2)
            SliderToModule(stringResource(R.string.edit_map_exposure), SHARE_EXPOSURE, stringResource(R.string.edit_map_exposure_module))
            SliderToModule(stringResource(R.string.edit_map_shadows), SHARE_SHADOWS, stringResource(R.string.edit_map_shadows_module))
            SliderToModule(stringResource(R.string.edit_map_saturation), SHARE_SATURATION, stringResource(R.string.edit_map_saturation_module))
            Box(Modifier.height(DtTheme.space.s2))
            Fact(DtIcon.Sync, stringResource(R.string.edit_fact_same))
            Fact(DtIcon.Edit, stringResource(R.string.edit_fact_custom))
            Fact(DtIcon.Sidecar, stringResource(R.string.edit_fact_files))
            Fact(DtIcon.Mask, stringResource(R.string.edit_fact_masks))
            Fact(DtIcon.Modules, stringResource(R.string.edit_fact_rest))
        }
    }
}

/** One slider (its name over a small track at [share]) with an arrow to the module it moves underneath. */
@Composable
private fun SliderToModule(slider: String, share: Float, module: String) {
    val c = DtTheme.colors
    val z = DtTheme.sizes
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.hair).semantics { contentDescription = "$slider moves $module" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(slider, DtTheme.type.small, c.textStrong, maxLines = 1)
            Box(Modifier.fillMaxWidth().height(z.sliderTrack).clip(RoundedCornerShape(z.sliderTrack)).background(c.sliderTrack)) {
                Box(Modifier.fillMaxWidth(share).height(z.sliderTrack).background(c.sliderFill))
            }
        }
        DtIconImage(DtIcon.ArrowRight, null, c.accent, z.icon)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            DtIconImage(DtIcon.Modules, null, c.textMuted, z.icon)
            DtText(module, DtTheme.type.small, c.text, Modifier.weight(1f), maxLines = 2)
        }
    }
}

/** One short line with its icon. */
@Composable
private fun Fact(icon: DtIcon, text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.hair),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3)) {
        DtIconImage(icon, null, DtTheme.colors.accent, DtTheme.sizes.icon)
        DtText(text, DtTheme.type.small, DtTheme.colors.text, Modifier.weight(1f), maxLines = 4)
    }
}

/** where the example sliders sit on their tracks (a picture, not values) */
private const val SHARE_EXPOSURE = 0.62f
private const val SHARE_SHADOWS = 0.7f
private const val SHARE_SATURATION = 0.4f
