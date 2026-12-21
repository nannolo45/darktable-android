// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import app.dtandroid.schema.Dt10n
import app.dtandroid.darkroom.AppText
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.L1BarEdit
import app.dtandroid.darkroom.L1FoldedRow
import app.dtandroid.darkroom.L1HistoryFold
import app.dtandroid.darkroom.L1Labels
import app.dtandroid.darkroom.L1More
import app.dtandroid.darkroom.L1MoreItem
import app.dtandroid.darkroom.L1Page
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Step
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.ui.DtIconButton
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.PanelHeading
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt

// ----------------------------------------------------------------------- history tab

/**
 * Brief P8b item 2: the history tab. Snapshots on top (take, show in the split view, delete), the scrubber over the
 * whole history (0 = original … n; a drag goes there live, navigation only), the list as steps or folded by module,
 * then undo, redo and "compress history stack".
 */
@Composable
internal fun L1HistoryTab(controller: DarkroomController, s: DarkroomState, modifier: Modifier) {
    var byModule by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        SnapshotsRow(controller, s)
        Scrubber(controller, s)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        ) {
            DtTextButton(stringResource(R.string.btn_steps), { byModule = false }, selected = !byModule, compact = true)
            DtTextButton(AppText.t("by module"), { byModule = true }, selected = byModule, compact = true)
            Spacer(Modifier.weight(1f))
            val c = DtTheme.colors
            DtIconButton(DtIcon.Undo, "undo", c.textStrong, enabled = s.undo.canUndo, onClick = { controller.launch { undo() } })
            DtIconButton(DtIcon.Redo, "redo", c.textStrong, enabled = s.undo.canRedo, onClick = { controller.launch { redo() } })
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (byModule) FoldedRows(controller, s) else StepRows(controller, s)
            Box(Modifier.fillMaxWidth().padding(DtTheme.space.page)) {
                DtTextButton(AppText.t("compress history stack"), { controller.launch { historyCompress() } }, Modifier.fillMaxWidth(), enabled = !s.readOnly)
            }
        }
    }
}

/** The history's steps with the darkroom's names for them. */
internal fun l1Steps(s: DarkroomState): List<L1Step> {
    val names = s.modules.associate { (it.op to it.priority) to it.name }
    return s.history.items.map { item ->
        val base = names[item.op to item.priority] ?: item.name
        L1Step(item.op, item.priority, if (item.instanceName.isEmpty()) base else "$base ${item.instanceName}", item.enabled)
    }
}

@Composable
private fun SnapshotsRow(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    val snaps = s.snapshots
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1).semantics { contentDescription = "snapshots" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        DtTextButton(Dt10n.tr("take snapshot"), { controller.launch { takeSnapshot() } }, enabled = s.info != null && !snaps.full, compact = true)
        // the newest snapshots that fit; the snapshots page (bar or "more") lists them all
        for (sn in snaps.list.takeLast(DtTheme.l1.snapshotChips)) {
            val sel = sn.id == snaps.selected
            Row(
                Modifier.height(DtTheme.sizes.buttonCompact).clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
                    .background(if (sel) c.accent else DtTheme.l1.tile)
                    .clickable(role = Role.Button) { controller.selectSnapshot(sn.id) }
                    .semantics { contentDescription = "snapshot ${sn.name}"; selected = sel; stateDescription = if (sel) "shown" else "not shown" }
                    .padding(start = DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DtText(sn.name, DtTheme.type.label, if (sel) c.bg else c.text)
                DtIconButton(DtIcon.Close, "delete snapshot ${sn.name}", if (sel) c.bg else c.textMuted, { controller.deleteSnapshot(sn.id) }, iconSize = DtTheme.sizes.icon)
            }
        }
    }
}

/** 0 … n over the panel's width; a tap or a drag goes to that step at once (history_goto: navigation only). Also in the plain skin's history tab. */
@Composable
internal fun Scrubber(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    val n = s.history.items.size
    var dragging by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(controller) {
        // only the newest position counts; each goto runs to its end in the darkroom's own scope
        snapshotFlow { target }.filterNotNull().conflate().collect { t ->
            if (t != controller.state.value.history.end) controller.launch { historyGoto(t) }.join()
        }
    }
    val shown = if (dragging) target ?: s.history.end else s.history.end
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
        DtText("0", DtTheme.type.small, c.textMuted)
        BoxWithConstraints(
            Modifier.weight(1f).height(DtTheme.sizes.touch).padding(horizontal = DtTheme.space.s2)
                .semantics {
                    contentDescription = "history scrubber"
                    stateDescription = "step $shown of $n"
                    setProgress { v -> target = v.roundToInt().coerceIn(0, n); true }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val density = LocalDensity.current
            val w = with(density) { maxWidth.toPx() }
            val thumb = with(density) { DtTheme.l1.scrubThumb.toPx() }
            val frac = if (n == 0) 0f else shown.toFloat() / n
            Box(Modifier.fillMaxSize().pointerInput(n) {
                detectTapGestures { p -> target = L1HistoryFold.scrubStep(p.x / size.width, n) }
            }.pointerInput(n) {
                detectHorizontalDragGestures(
                    onDragStart = { p -> dragging = true; target = L1HistoryFold.scrubStep(p.x / size.width, n) },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ -> change.consume(); target = L1HistoryFold.scrubStep(change.position.x / size.width, n) }
            })
            Box(Modifier.fillMaxWidth().height(DtTheme.l1.scrubTrack).clip(CircleShape).background(c.textMuted.copy(alpha = DtTheme.alpha.dimmed)))
            Box(Modifier.fillMaxWidth(frac).height(DtTheme.l1.scrubTrack).clip(CircleShape).background(c.accent))
            Box(
                Modifier.offset { IntOffset((frac * w - thumb / 2).roundToInt().coerceIn(0, (w - thumb).roundToInt().coerceAtLeast(0)), 0) }
                    .size(DtTheme.l1.scrubThumb).clip(CircleShape).background(c.accent)
            )
        }
        DtText("$n", DtTheme.type.small, c.textMuted)
    }
}

@Composable
private fun HistoryLine(n: Int, label: String, extra: String?, selected: Boolean, dimmed: Boolean, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.row)
            .background(if (selected) c.selected else c.panel.copy(alpha = 0f))
            .alpha(if (dimmed) DtTheme.alpha.dimmed else 1f)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = "history $n $label" }
            .padding(horizontal = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val col = if (selected) c.textBright else c.text
        DtText("$n", DtTheme.type.number, col, Modifier.width(DtTheme.sizes.historyNumber))
        DtText(label, DtTheme.type.body, col, Modifier.weight(1f).padding(start = DtTheme.space.s3))
        extra?.let { DtText(it, DtTheme.type.small, col) }
    }
}

/** Steps, newest on top, "original" at the bottom; the steps above the current one dimmed. */
@Composable
private fun StepRows(controller: DarkroomController, s: DarkroomState) {
    val steps = l1Steps(s)
    for (n in steps.size downTo 0) {
        val st = steps.getOrNull(n - 1)
        HistoryLine(n, st?.label ?: "original", if (st != null && !st.enabled) "off" else null, n == s.history.end, n > s.history.end) {
            controller.launch { historyGoto(n) }
        }
    }
}

/** One row per module instance with ×n; a tap goes to its newest step. */
@Composable
private fun FoldedRows(controller: DarkroomController, s: DarkroomState) {
    val rows: List<L1FoldedRow> = L1HistoryFold.byModule(l1Steps(s))
    for (r in rows) {
        val extra = listOfNotNull(if (r.count > 1) "×${r.count}" else null, if (!r.enabled) "off" else null).joinToString(" ").ifEmpty { null }
        HistoryLine(r.latest, r.label, extra, r.latest == s.history.end, r.latest > s.history.end) { controller.launch { historyGoto(r.latest) } }
    }
    HistoryLine(0, "original", null, s.history.end == 0, false) { controller.launch { historyGoto(0) } }
}

// ----------------------------------------------------------------------- more

internal fun L1MoreItem.icon(): DtIcon = when (this) {
    L1MoreItem.SNAPSHOTS -> DtIcon.Snapshots
    L1MoreItem.HISTORY -> DtIcon.History
    L1MoreItem.STYLES -> DtIcon.Styles
    L1MoreItem.MASKS -> DtIcon.Mask
    L1MoreItem.COPY -> DtIcon.Copy
    L1MoreItem.SELECTIVE_COPY -> DtIcon.CopySelective
    L1MoreItem.PASTE -> DtIcon.Paste
    L1MoreItem.SELECTIVE_PASTE -> DtIcon.PasteSelective
    L1MoreItem.PASTE_ONTO -> DtIcon.PasteOnto
    L1MoreItem.LAYOUT -> DtIcon.Layout
    L1MoreItem.QUICK -> DtIcon.QuickAccess
    L1MoreItem.MODULES -> DtIcon.Modules
    L1MoreItem.SETTINGS -> DtIcon.Settings
}

/**
 * Brief P8b item 2 and section 5: "more" (the edit menu): what is not on the bar, in two sections (copy & paste,
 * workspace), as an
 * icon grid (default) or, with the setting "more as list", a list with the same icons.
 */
@Composable
internal fun L1MorePanel(controller: DarkroomController, s: DarkroomState, modifier: Modifier) {
    val prefs by controller.l1.prefs.collectAsState()
    val cp by controller.copyPaste.state.collectAsState()
    LaunchedEffect(Unit) { controller.copyPaste.refresh() }
    val writable = s.info != null && s.readOnlyReason == null
    val has = cp.clipboard != null
    fun enabled(i: L1MoreItem): Boolean = when (i) {
        L1MoreItem.COPY, L1MoreItem.SELECTIVE_COPY -> writable
        L1MoreItem.PASTE, L1MoreItem.SELECTIVE_PASTE -> writable && has
        L1MoreItem.PASTE_ONTO -> has && s.series.items.size > 1 && cp.job?.running != true
        else -> true
    }
    fun label(i: L1MoreItem): String = if (i == L1MoreItem.LAYOUT) "${i.label} · ${s.layoutName}" else i.label
    val run: (L1MoreItem) -> Unit = { i -> openMoreItem(controller, i) }
    Column(modifier.verticalScroll(rememberScrollState())) {
        for (sec in L1More.sections(prefs.bar)) {
            PanelHeading(sec.title)
            if (prefs.moreAsList) {
                for (i in sec.items) MoreListRow(i.icon(), label(i), enabled(i)) { run(i) }
            } else {
                for (rowItems in sec.items.chunked(DtTheme.l1.moreColumns)) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s1)) {
                    for (i in rowItems) MoreTile(i.icon(), label(i), enabled(i), Modifier.weight(1f)) { run(i) }
                    repeat(DtTheme.l1.moreColumns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** What an entry of "more" does. */
internal fun openMoreItem(controller: DarkroomController, i: L1MoreItem) {
    val s = controller.state.value
    val st = controller.l1
    val p = controller.copyPaste
    when (i) {
        L1MoreItem.SNAPSHOTS -> L1Model.openPage(controller, s, st, L1Page.SNAPSHOTS)
        L1MoreItem.HISTORY -> L1Model.openPage(controller, s, st, L1Page.HISTORY)
        L1MoreItem.SETTINGS -> L1Model.openPage(controller, s, st, L1Page.SETTINGS)
        L1MoreItem.COPY -> controller.launch { p.copy() }
        L1MoreItem.SELECTIVE_COPY -> controller.launch { p.openCopySheet() }
        L1MoreItem.PASTE -> controller.launch { p.paste() }
        L1MoreItem.SELECTIVE_PASTE -> controller.launch { p.openPasteSheet() }
        L1MoreItem.PASTE_ONTO -> p.choosePhotos()
        else -> i.tab?.let { L1Model.selectTab(controller, s, st, it) }
    }
}

@Composable
private fun MoreTile(icon: DtIcon, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    Column(
        modifier.height(DtTheme.l1.moreTile).alpha(if (enabled) 1f else DtTheme.alpha.dimmed)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "more $label" }
            .padding(DtTheme.space.hair),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DtIconImage(icon, null, c.text, DtTheme.sizes.iconLarge)
        DtText(label, DtTheme.type.small, c.text, Modifier.padding(top = DtTheme.space.hair), maxLines = 2)
    }
}

@Composable
private fun MoreListRow(icon: DtIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.row).alpha(if (enabled) 1f else DtTheme.alpha.dimmed)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "more $label" }
            .padding(horizontal = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        DtIconImage(icon, null, c.text, DtTheme.sizes.icon)
        DtText(label, DtTheme.type.body, c.text, Modifier.weight(1f))
    }
}

// ----------------------------------------------------------------------- bottom bar settings

/**
 * Brief P8b item 2: settings › interface › "darkroom bottom bar" (also "more › settings" in the darkroom): a live
 * preview of the bar, its tabs with up, down and remove, the tabs that can be added (up to five slots, "more" always
 * last), labels under the icons, the panel height per tab or for all, "more" as grid or list.
 */
@Composable
fun L1BarSettings(prefs: L1Prefs, onChange: ((L1Prefs) -> L1Prefs) -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        // the bar as the darkroom shows it, with the first tab chosen
        Row(
            Modifier.fillMaxWidth().height(DtTheme.l1.toolsRow).background(c.panel).padding(DtTheme.space.s1)
                .semantics { contentDescription = "bar preview: " + prefs.bar.joinToString(", ") { it.label } },
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        ) {
            val first = prefs.bar.first()
            for (t in prefs.bar) {
                val show = when (prefs.labels) { L1Labels.ALWAYS -> true; L1Labels.SELECTED -> t == first; L1Labels.NEVER -> false }
                TabCell(t, t == first, show, true, Modifier.weight(1f).fillMaxHeight()) {}
            }
        }
        DtText(stringResource(R.string.l1_tabs_on_bar, L1Tab.MAX_SLOTS), DtTheme.type.label, c.textMuted)
        val tabs = prefs.bar.filter { it != L1Tab.MORE }
        for ((i, t) in tabs.withIndex()) BarRow(t) {
            DtIconButton(DtIcon.MoveUp, "move ${t.label} up", c.text, { onChange { it.copy(bar = L1BarEdit.move(it.bar, t, -1)) } }, enabled = i > 0)
            DtIconButton(DtIcon.MoveDown, "move ${t.label} down", c.text, { onChange { it.copy(bar = L1BarEdit.move(it.bar, t, 1)) } }, enabled = i < tabs.size - 1)
            DtIconButton(DtIcon.Remove, "remove ${t.label} from the bar", c.text, { onChange { it.copy(bar = L1BarEdit.remove(it.bar, t)) } })
        }
        BarRow(L1Tab.MORE) {}
        val addable = L1BarEdit.addable(prefs.bar)
        if (addable.isEmpty()) DtText(AppText.t("The bar is full: remove a tab to add another."), DtTheme.type.small, c.textMuted, maxLines = 2)
        else {
            DtText(AppText.t("add to the bar"), DtTheme.type.label, c.textMuted)
            for (t in addable) BarRow(t) {
                DtIconButton(DtIcon.Add, "add ${t.label} to the bar", c.text, { onChange { it.copy(bar = L1BarEdit.add(it.bar, t)) } })
            }
        }
        DtText(AppText.t("labels under icons"), DtTheme.type.label, c.textMuted)
        Choices(L1Labels.entries.map { it.label to (prefs.labels == it) }) { i -> onChange { it.copy(labels = L1Labels.entries[i]) } }
        DtText(AppText.t("panel height"), DtTheme.type.label, c.textMuted)
        Choices(listOf(AppText.t("same for every tab") to !prefs.stopPerTab, AppText.t("remembered per tab") to prefs.stopPerTab)) { i -> onChange { it.copy(stopPerTab = i == 1) } }
        DtText(stringResource(R.string.l1_more_as), DtTheme.type.label, c.textMuted)
        Choices(listOf(AppText.t("icon grid") to !prefs.moreAsList, AppText.t("list") to prefs.moreAsList)) { i -> onChange { it.copy(moreAsList = i == 1) } }
        // brief P8d item 9: the darkroom's layout switches live here, not in its panels
        DtText(AppText.t("modules as"), DtTheme.type.label, c.textMuted)
        Choices(app.dtandroid.darkroom.L1ModulesView.entries.map { it.key to (it == prefs.modulesView) }) { i ->
            onChange { it.copy(modulesView = app.dtandroid.darkroom.L1ModulesView.entries[i]) }
        }
        DtText(AppText.t("styles as"), DtTheme.type.label, c.textMuted)
        Choices(app.dtandroid.darkroom.L1StylesView.entries.map { it.key to (it == prefs.stylesView) }) { i ->
            onChange { it.copy(stylesView = app.dtandroid.darkroom.L1StylesView.entries[i]) }
        }
    }
}

/** Brief P8d items 9 and 10: one row of choices spread over the width, the chosen one in the accent. */
@Composable
private fun Choices(items: List<Pair<String, Boolean>>, onChoose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        for ((i, p) in items.withIndex()) app.dtandroid.darkroom.ui.DtChoice(p.first,
            if (p.second) app.dtandroid.darkroom.ui.ChoiceState.ON else app.dtandroid.darkroom.ui.ChoiceState.OFF, { onChoose(i) }, Modifier.weight(1f))
    }
}

@Composable
private fun BarRow(t: L1Tab, actions: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.row).semantics(mergeDescendants = false) { contentDescription = "bar tab ${t.label}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        DtIconImage(t.icon(), null, DtTheme.colors.text, DtTheme.sizes.icon)
        DtText(t.label, DtTheme.type.body, DtTheme.colors.text, Modifier.weight(1f))
        actions()
    }
}
