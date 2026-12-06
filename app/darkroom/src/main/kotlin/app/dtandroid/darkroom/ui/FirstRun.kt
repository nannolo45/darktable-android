// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.Skin

/**
 * Brief P8a-2: the first run (no library folder and no LightPhotoLibrary server yet), four steps: what the app is; where
 * the photos are (folders, with "all files access" and its fallback explained; LightPhotoLibrary optional); the look;
 * ready. Every step can be skipped; settings › library starts it again.
 */
data class FirstRunUi(
    val step: Int = 0,
    val folders: List<String> = emptyList(),
    val allFilesAccess: Boolean = false,
    val skin: Skin = Skin.DARKTABLE,
    val hasServer: Boolean = false,
    /** brief P9b: false in the build without the LightPhotoLibrary add-on (its server is not offered) */
    val lplIncluded: Boolean = true,
) {
    companion object { const val STEPS = 4 }
}

class FirstRunActions(
    val onStep: (Int) -> Unit = {},
    val onSkip: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onAllFilesAccess: () -> Unit = {},
    val onServer: () -> Unit = {},
    val onSkin: (Skin) -> Unit = {},
)

@Composable
fun FirstRunScreen(ui: FirstRunUi, a: FirstRunActions, modifier: Modifier = Modifier) {
    ProvideAppText()
    val c = DtTheme.colors
    Column(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
            DtText(stringResource(R.string.firstrun_step, ui.step + 1, FirstRunUi.STEPS), DtTheme.type.small, c.textMuted,
                Modifier.weight(1f).semantics { contentDescription = "first run step ${ui.step + 1}" })
            if (ui.step < FirstRunUi.STEPS - 1) DtTextButton(stringResource(R.string.firstrun_skip), a.onSkip, compact = true)
        }
        Divider()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)
            .padding(horizontal = DtTheme.space.page), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            when (ui.step) {
                0 -> {
                    Title(stringResource(R.string.firstrun_t0))
                    Text(stringResource(R.string.firstrun_t0_a))
                    Text(stringResource(R.string.firstrun_t0_b))
                }
                1 -> {
                    Title(stringResource(R.string.firstrun_t1))
                    Text(stringResource(R.string.firstrun_t1_a))
                    if (!ui.allFilesAccess) {
                        Text(stringResource(R.string.firstrun_t1_b), muted = true)
                        DtTextButton(stringResource(R.string.settings_allow_all_files), a.onAllFilesAccess)
                    }
                    for (f in ui.folders) Text(f, muted = true)
                    DtTextButton(stringResource(R.string.settings_add_folder), a.onAddFolder, enabled = ui.allFilesAccess)
                    if (ui.lplIncluded) {
                        Text(stringResource(R.string.firstrun_t1_c), muted = true)
                        DtTextButton(if (ui.hasServer) stringResource(R.string.firstrun_lpl_added) else stringResource(R.string.firstrun_lpl_add), a.onServer)
                    }
                }
                2 -> {
                    Title(stringResource(R.string.firstrun_t2))
                    SkinChooser(ui.skin, a.onSkin)
                    Text(stringResource(R.string.firstrun_t2_a), muted = true)
                }
                else -> {
                    Title(stringResource(R.string.firstrun_t3))
                    Text(if (ui.folders.isEmpty()) stringResource(R.string.firstrun_t3_none)
                        else pluralStringResource(R.plurals.firstrun_folders, ui.folders.size, ui.folders.size))
                }
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().padding(DtTheme.space.s3), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            if (ui.step > 0) DtTextButton(stringResource(R.string.firstrun_back), { a.onStep(ui.step - 1) })
            Row(Modifier.weight(1f)) {}
            if (ui.step < FirstRunUi.STEPS - 1) DtTextButton(stringResource(R.string.firstrun_next), { a.onStep(ui.step + 1) }, selected = true)
            else DtTextButton(stringResource(R.string.firstrun_open), a.onDone, selected = true)
        }
    }
}

@Composable
private fun Title(text: String) = DtText(text, DtTheme.type.title, DtTheme.colors.textStrong, Modifier.padding(top = DtTheme.space.s3), maxLines = 2)

@Composable
private fun Text(text: String, muted: Boolean = false) =
    DtText(text, DtTheme.type.label, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text, Modifier.fillMaxWidth(), maxLines = 12)
