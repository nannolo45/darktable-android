// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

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
    val c = DtTheme.colors
    Column(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
            DtText("${ui.step + 1} of ${FirstRunUi.STEPS}", DtTheme.type.small, c.textMuted,
                Modifier.weight(1f).semantics { contentDescription = "first run step ${ui.step + 1}" })
            if (ui.step < FirstRunUi.STEPS - 1) DtTextButton("skip", a.onSkip, compact = true)
        }
        Divider()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)
            .padding(horizontal = DtTheme.space.page), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            when (ui.step) {
                0 -> {
                    Title("darktable on this phone")
                    Text("An unofficial Android port of darktable: darktable's own processing engine with its modules, " +
                        "and edits kept in darktable's XMP sidecars, so a photo edited here opens with the same edit in darktable on a computer.")
                    Text("The lighttable shows your photos; tap one to edit it in the darkroom.")
                }
                1 -> {
                    Title("where are your photos?")
                    Text("Pick the folders with your photos. The app reads them where they are and writes each edit next to the photo, " +
                        "as darktable does. For that Android asks for \"all files access\"; the app is not on Google Play and uses it for your folders only.")
                    if (!ui.allFilesAccess) {
                        Text("Without it, photos you open from other apps are copied into the app and edited there.", muted = true)
                        DtTextButton("allow all files access…", a.onAllFilesAccess)
                    }
                    for (f in ui.folders) Text(f, muted = true)
                    DtTextButton("add folder…", a.onAddFolder, enabled = ui.allFilesAccess)
                    if (ui.lplIncluded) {
                        Text("Do you also use LightPhotoLibrary? Add its server now, or later in settings.", muted = true)
                        DtTextButton(if (ui.hasServer) "LightPhotoLibrary server ✓" else "I also use LightPhotoLibrary…", a.onServer)
                    }
                }
                2 -> {
                    Title("choose a look")
                    SkinChooser(ui.skin, a.onSkin)
                    Text("darktable: the desktop application's look and darkroom. " +
                        "modern: softer corners, an accent colour and a phone darkroom: tabs at the bottom, modules in groups. You can change it, and light or dark, in settings.", muted = true)
                }
                else -> {
                    Title("ready")
                    Text(if (ui.folders.isEmpty()) "No folder yet: add one in the lighttable's left panel (import) or in settings › library."
                        else "${ui.folders.size} folder(s) are being read. The lighttable shows them as they come in.")
                }
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().padding(DtTheme.space.s3), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            if (ui.step > 0) DtTextButton("back", { a.onStep(ui.step - 1) })
            Row(Modifier.weight(1f)) {}
            if (ui.step < FirstRunUi.STEPS - 1) DtTextButton("next", { a.onStep(ui.step + 1) }, selected = true)
            else DtTextButton("open the lighttable", a.onDone, selected = true)
        }
    }
}

@Composable
private fun Title(text: String) = DtText(text, DtTheme.type.title, DtTheme.colors.textStrong, Modifier.padding(top = DtTheme.space.s3), maxLines = 2)

@Composable
private fun Text(text: String, muted: Boolean = false) =
    DtText(text, DtTheme.type.label, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text, Modifier.fillMaxWidth(), maxLines = 12)
