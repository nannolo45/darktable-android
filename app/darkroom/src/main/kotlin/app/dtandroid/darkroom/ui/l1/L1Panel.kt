// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.MasksState
import app.dtandroid.darkroom.ui.CopyPasteItems
import app.dtandroid.darkroom.ui.DrawPanel
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.ImageInformation
import app.dtandroid.darkroom.ui.ImportFiles
import app.dtandroid.darkroom.ui.MasksTab
import app.dtandroid.darkroom.ui.ModuleList
import app.dtandroid.darkroom.ui.SearchLine
import app.dtandroid.darkroom.ui.SnapshotsSection
import app.dtandroid.darkroom.ui.StylesPanel
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * The l1 panel: the panel colour at the token opacity (fading while a slider is dragged), scrolling vertically inside.
 * Its content is the darkroom's existing content for the chosen tab (brief P8b: history, snapshots, copy & paste,
 * "more" and its pages are l1's own); a shape being drawn replaces it with the drawing tool's panel, as on the other
 * phone layout. A page opened from "more" has a "‹ more" row above it.
 */
@Composable
internal fun L1Panel(
    controller: DarkroomController,
    s: DarkroomState,
    live: Map<Pair<InstanceKey, Int>, Double>,
    ms: MasksState,
    content: L1Content,
    fromMore: Boolean,
    importFiles: ImportFiles?,
    fade: Float,
    modifier: Modifier,
) {
    val c = DtTheme.colors
    val bg = c.panel.copy(alpha = c.panel.alpha * DtTheme.l1.panelAlpha * fade)
    Column(modifier.background(bg)) {
        val draw = ms.draw
        if (draw == null && fromMore) BackRow("more") {
            L1Model.selectTab(controller, controller.state.value, controller.l1, L1Tab.MORE)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                draw != null -> DrawPanel(controller, s, draw, Modifier.fillMaxSize())
                content == L1Content.STYLES -> StylesPanel(controller, s, importFiles, Modifier.fillMaxSize())
                content == L1Content.MASKS -> MasksTab(controller, s, ms, Modifier.fillMaxWidth())
                content == L1Content.HISTORY -> L1HistoryTab(controller, s, Modifier.fillMaxSize())
                content == L1Content.SNAPSHOTS -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { SnapshotsSection(controller, s) }
                // brief P3j: copy and paste of the history
                content == L1Content.COPY_PASTE -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { CopyPasteItems(controller, s) {} }
                content == L1Content.MORE -> L1MorePanel(controller, s, Modifier.fillMaxSize())
                content == L1Content.INFO -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { ImageInformation(s) }
                content == L1Content.SETTINGS -> {
                    val prefs by controller.l1.prefs.collectAsState()
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { L1BarSettings(prefs) { controller.l1.update(it) } }
                }
                else -> Column(Modifier.fillMaxSize()) {
                    if (s.layout.showSearch) Box(Modifier.alpha(fade)) { Column { SearchLine(controller, s) } }
                    ModuleList(controller, s, live, tablet = false, modifier = Modifier.weight(1f), l1 = true)
                }
            }
        }
    }
}

/** "‹ [label]": back to where this page was opened from. */
@Composable
internal fun BackRow(label: String, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.l1.backRow).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "back to $label" }.padding(horizontal = DtTheme.space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtIconImage(DtIcon.Back, null, c.accent, DtTheme.sizes.icon)
        DtText(label, DtTheme.type.label, c.accent, Modifier.padding(start = DtTheme.space.xs))
    }
}
