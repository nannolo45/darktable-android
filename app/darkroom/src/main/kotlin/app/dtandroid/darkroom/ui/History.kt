// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.darkroom.AppText
import app.dtandroid.schema.Dt10n
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * History rows: newest on top, "original" at the bottom, the current step
 * selected and the steps above it dimmed; tap goes to a step (ui-spec.md 4).
 * darktable 5.8 (libs/history.c _lib_history_create_button): no on/off icon on each step; small marks for an always-on,
 * a deprecated or a turned-off module, and a compare icon that shows the photo as it was at that step beside the live
 * edit (lit while shown; a second tap ends it).
 */
@Composable
fun HistoryRows(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    val names = s.modules.associate { (it.op to it.priority) to it.name }
    val byOp = s.modules.groupBy { it.op }
    val compared = s.snapshots.comparedEnd
    val items = s.history.items
    for (n in items.size downTo 0) {
        val item = items.getOrNull(n - 1)
        val sel = n == s.history.end
        val name = if (item == null) Dt10n.tr("original") else {
            val base = names[item.op to item.priority] ?: item.name
            instanceLabel(item.instanceName).let { if (it.isEmpty()) base else "$base $it" }
        }
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.row)
                .background(if (sel) c.selected else c.bg)
                .alpha(if (n > s.history.end) DtTheme.alpha.dimmed else 1f)
                .clickable(role = Role.Button) { controller.launch { historyGoto(n) } }
                .semantics { selected = sel }
                .padding(horizontal = DtTheme.space.page),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val col = if (sel) c.textBright else c.text
            DtText("$n", DtTheme.type.number, col, Modifier.width(DtTheme.sizes.historyNumber))
            DtText(name, DtTheme.type.body, col, Modifier.weight(1f).padding(start = DtTheme.space.s3))
            if (item != null) {
                val m = byOp[item.op]?.let { l -> l.firstOrNull { it.priority == item.priority } ?: l.firstOrNull() }
                val mark = DtTheme.sizes.icon
                if (m != null && !m.canSwitch) DtIconImage(DtIcon.Power, Dt10n.tr("always-on module"), col, mark)
                if (m != null && m.deprecated) DtIconImage(DtIcon.Warning, Dt10n.tr("deprecated module"), col, mark)
                if (!item.enabled) DtIconImage(DtIcon.Power, Dt10n.tr("module turned off"), c.textMuted, mark, Modifier.alpha(DtTheme.alpha.dimmed))
            }
            val lit = compared == n
            DtIconButton(DtIcon.Compare, Dt10n.tr("compare the live edit with the image as it was at this step"),
                if (lit) c.textBright else c.textMuted, { controller.launch { compareHistory(n) } },
                modifier = Modifier.semantics { selected = lit })
        }
    }
}

/** "compress history stack", and on phones undo and redo next to it. */
@Composable
fun HistoryActions(controller: DarkroomController, s: DarkroomState, withUndo: Boolean) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        if (withUndo) {
            DtIconButton(DtIcon.Undo, "undo", c.textStrong, enabled = s.undo.canUndo, onClick = { controller.launch { undo() } })
            DtIconButton(DtIcon.Redo, "redo", c.textStrong, enabled = s.undo.canRedo, onClick = { controller.launch { redo() } })
        }
        DtTextButton(AppText.t("compress history stack"), { controller.launch { historyCompress() } }, Modifier.weight(1f), enabled = !s.readOnly)
    }
}

/**
 * Brief P3h, mockup B3-Snapshots: the snapshots section as darktable's snapshots module (it sits above the history on
 * desktop's left panel): heading, "take snapshot", one row per snapshot (tap: show it in the split view, tap again:
 * end the split; delete on the right), and, while one is shown, the split view's "rotate" and "switch sides".
 */
@Composable
fun SnapshotsSection(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    val snaps = s.snapshots
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "snapshots" }) {
        PanelHeading("snapshots")
        Column(
            Modifier.fillMaxWidth().background(c.panel)
                .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
            verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair),
        ) {
            DtTextButton(Dt10n.tr("take snapshot"), { controller.launch { takeSnapshot() } }, Modifier.fillMaxWidth(),
                enabled = s.info != null && !snaps.full)
            if (snaps.list.isEmpty()) DtText(stringResource(R.string.hist_no_snaps), DtTheme.type.body, c.textMuted, Modifier.padding(vertical = DtTheme.space.s2))
            for (sn in snaps.list) {
                val sel = sn.id == snaps.selected
                Row(
                    Modifier.fillMaxWidth().background(if (sel) c.selected else c.panel),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).height(DtTheme.sizes.touch)
                            .clickable(role = Role.Button) { controller.selectSnapshot(sn.id) }
                            .semantics { selected = sel; stateDescription = if (sel) "shown" else "not shown" }
                            .padding(horizontal = DtTheme.space.page),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DtText(sn.name, DtTheme.type.body, if (sel) c.textBright else c.text)
                    }
                    DtIconButton(DtIcon.Close, "delete snapshot ${sn.name}", if (sel) c.textBright else c.text, { controller.deleteSnapshot(sn.id) })
                }
            }
            if (snaps.selected != null) {
                Row(
                    Modifier.fillMaxWidth().padding(top = DtTheme.space.s2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
                ) {
                    DtTextButton(if (snaps.split.vertical) stringResource(R.string.hist_divider_v) else stringResource(R.string.hist_divider_h), { controller.rotateSplit() }, Modifier.weight(1f))
                    DtTextButton(stringResource(R.string.hist_switch_sides), { controller.switchSplitSides() }, Modifier.weight(1f))
                }
            }
        }
    }
}

/** Phone: the history tab (brief P3h: the snapshots above it, as on desktop's left panel). */
@Composable
fun HistoryView(controller: DarkroomController, s: DarkroomState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = DtTheme.space.hair)) {
        // owner, 13 Dec 2026: undo and redo at the top of the tab, not under the whole list
        UndoRedoRow(controller, s)
        SnapshotsSection(controller, s)
        PanelHeading("history")
        // owner, 9 Dec 2026: the stepped history slider of the l1 skin here too (a tap or drag goes to that step)
        if (s.history.items.isNotEmpty()) app.dtandroid.darkroom.ui.l1.Scrubber(controller, s)
        HistoryRows(controller, s)
        HistoryActions(controller, s, withUndo = false)
    }
}

/** Undo and redo, at the right of a row of their own (the phone's history tab, above the snapshots). */
@Composable
private fun UndoRedoRow(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2, Alignment.End),
    ) {
        DtIconButton(DtIcon.Undo, "undo", c.textStrong, enabled = s.undo.canUndo, onClick = { controller.launch { undo() } })
        DtIconButton(DtIcon.Redo, "redo", c.textStrong, enabled = s.undo.canRedo, onClick = { controller.launch { redo() } })
    }
}
