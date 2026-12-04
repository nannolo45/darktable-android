// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.SheetItem
import app.dtandroid.darkroom.ui.SheetSection
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.ToggleControl
import app.dtandroid.darkroom.ui.Sheet
import app.dtandroid.darkroom.ui.ProgressLine
import app.dtandroid.darkroom.ui.PanelHeading
import app.dtandroid.darkroom.ui.Divider
import app.dtandroid.darkroom.ui.BatchProgress
import app.dtandroid.lpl.SharedKind
import app.dtandroid.lpl.SharedPolicy
import app.dtandroid.lpl.SharedProgress
import app.dtandroid.lpl.SharedRow
import app.dtandroid.lpl.SharedSettings
import app.dtandroid.lpl.SharedView
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Brief P3l (R11, PLAN.md 3.9 and 4.5): styles, presets and module layouts that came through LightPhotoLibrary.
 * Stateless: the app fills them from its [app.dtandroid.lpl.SharedSync] view; screenshot tests with examples.
 * Nothing changes on the phone before "Update" in the review sheet.
 */
object SharedUi {
    /** The review sheet's choices (the app keeps them until Update or Later). */
    data class Review(
        val rows: List<SharedRow>,
        /** new and changed items ticked for taking in */
        val take: Set<Long>,
        /** conflicts decided: `mine`, `theirs`, `both` */
        val conflicts: Map<Long, String> = emptyMap(),
        /** deletions decided: true = delete here too, false = keep on this phone */
        val deletions: Map<Long, Boolean> = emptyMap(),
        val busy: Boolean = false,
        val error: String? = null,
        /** brief P6j: the update under way (from the app's view of the server) */
        val progress: SharedProgress? = null,
    ) {
        /** what "Update n" counts */
        val count: Int get() = take.size + conflicts.size + deletions.size
    }

    /** "24 Nov 14:05" */
    fun time(t: Double): String = if (t <= 0) "" else SimpleDateFormat("d MMM HH:mm", Locale.ENGLISH).format(Date((t * 1000).toLong()))

    fun banner(v: SharedView): String? {
        // brief P6j: while an update runs or waits, the banner says how far it is
        v.progress?.let { p ->
            return if (p.waiting) "Styles, presets and layouts: waiting for LightPhotoLibrary · ${p.done} of ${p.total} done"
            else "Updating styles, presets and layouts · ${minOf(p.done + 1, p.total)} of ${p.total}"
        }
        val n = v.waiting.size
        if (n == 0) return v.lastUpdate?.let { "Styles, presets and layouts updated: $it" }
        val from = v.devices.let { d -> if (d.size <= 2) d.joinToString(" and ") else "${d[0]}, ${d[1]} and ${d.size - 2} more" }
        return "$n ${if (n == 1) "update" else "updates"} to styles, presets and layouts from $from"
    }

    fun group(k: SharedKind) = when (k) {
        SharedKind.STYLE -> "Styles"
        SharedKind.PRESET -> "Presets"
        SharedKind.LAYOUT -> "Module layouts"
    }

    /** "26 Nov" (the compact line of the review sheet) */
    fun day(t: Double): String = if (t <= 0) "" else SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date((t * 1000).toLong()))

    /** Brief P6j: groups with more lines than this in all start closed. */
    const val COLLAPSE_ABOVE = 20
    const val DELETED_GROUP = "Deleted elsewhere"

    /** The sheet's groups in order (Styles, Presets, Module layouts, Deleted elsewhere), empty ones left out. */
    fun groups(rows: List<SharedRow>): List<Pair<String, List<SharedRow>>> {
        val g = rows.groupBy { if (it.change == SharedRow.Change.DELETED) null else it.meta.key.kind }
        return listOf(SharedKind.STYLE, SharedKind.PRESET, SharedKind.LAYOUT, null).mapNotNull { k -> g[k]?.let { (k?.let(::group) ?: DELETED_GROUP) to it } }
    }

    /** Whether the line is chosen: ticked (new, changed) or decided (conflict, deletion). */
    fun chosen(r: SharedRow, review: Review): Boolean = when (r.change) {
        SharedRow.Change.NEW, SharedRow.Change.CHANGED -> r.meta.id in review.take
        SharedRow.Change.CONFLICT -> r.meta.id in review.conflicts
        SharedRow.Change.DELETED -> r.meta.id in review.deletions
        SharedRow.Change.UNUSABLE -> false
    }

    enum class Tick { ALL, NONE, SOME }

    /** A group's tick over its lines that can be chosen (greyed ones do not count). */
    fun tick(rows: List<SharedRow>, review: Review): Tick {
        val choosable = rows.filter { it.change != SharedRow.Change.UNUSABLE }
        val n = choosable.count { chosen(it, review) }
        return when {
            n == 0 -> Tick.NONE
            n == choosable.size -> Tick.ALL
            else -> Tick.SOME
        }
    }

    /** Conflicts and deletions of the group not decided yet ("3 need a choice"). */
    fun needChoice(rows: List<SharedRow>, review: Review): Int = rows.count {
        (it.change == SharedRow.Change.CONFLICT && it.meta.id !in review.conflicts) || (it.change == SharedRow.Change.DELETED && it.meta.id !in review.deletions)
    }

    /**
     * The group tick: when every new or changed line of the group is ticked they are all unticked, otherwise they are
     * all ticked. Conflicts and deletions are left as they are: they are decided in their dialogs.
     */
    fun toggleGroup(rows: List<SharedRow>, review: Review): Review {
        val ids = rows.filter { it.change == SharedRow.Change.NEW || it.change == SharedRow.Change.CHANGED }.map { it.meta.id }.toSet()
        if (ids.isEmpty()) return review
        return review.copy(take = if (review.take.containsAll(ids)) review.take - ids else review.take + ids)
    }

    /** A line's detail ("new · Desktop · 26 Nov") and, for conflicts and deletions, the words that open their dialog. */
    fun detail(r: SharedRow, review: Review): Pair<String, String?> {
        val m = r.meta
        val device = m.deviceName.ifEmpty { "another device" }
        val day = day(m.changedAt)
        return when (r.change) {
            SharedRow.Change.NEW -> "new · $device · $day" to null
            SharedRow.Change.CHANGED -> "changed · $device · $day" to null
            SharedRow.Change.CONFLICT -> "changed on $device · $day" + (conflictChoice(review.conflicts[m.id])?.let { " · $it" } ?: "") to "changed here too ›"
            SharedRow.Change.DELETED -> "deleted on $device · $day" +
                (review.deletions[m.id]?.let { if (it) " · delete here too" else " · keep on this phone" } ?: "") to "Decide ›"
            SharedRow.Change.UNUSABLE -> "needs a newer darktable" to null
        }
    }

    fun conflictChoice(c: String?) = when (c) {
        "mine" -> "keep this phone's"
        "theirs" -> "take the other"
        "both" -> "keep both"
        else -> null
    }
}

/**
 * The photo list's line about waiting updates, with Review; after an update, what was taken in and what kept waiting.
 * Brief P6j: with [progress], a bar under the line while an update runs.
 */
@Composable
fun SharedBanner(text: String, onReview: (() -> Unit)?, progress: SharedProgress? = null, onDismiss: (() -> Unit)? = null) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.header).padding(start = DtTheme.space.panel, end = DtTheme.space.xs, top = DtTheme.space.xs, bottom = DtTheme.space.xs)
            .semantics { contentDescription = "shared banner: $text" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s),
    ) {
        Box(Modifier.size(DtTheme.sizes.versionDot).clip(CircleShape).background(if (onReview != null) c.syncWaiting else c.syncDone))
        DtText(text, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 3)
        onReview?.let { DtTextButton("Review", it) }
        onDismiss?.let { DtTextButton("OK", it) }
    }
    progress?.let { ProgressLine(it.fraction, Modifier.semantics { contentDescription = "shared update progress ${it.done} of ${it.total}" }) }
    Divider()
}

/** A dot on a button (the settings button while something waits). */
@Composable
fun BoxScope.WaitingDot() {
    Box(Modifier.align(Alignment.TopEnd).padding(DtTheme.space.xs).size(DtTheme.sizes.versionDot).clip(CircleShape)
        .background(DtTheme.colors.syncWaiting).semantics { contentDescription = "something waits" })
}

@Composable
private fun CheckBox(on: Boolean, enabled: Boolean = true) {
    val c = DtTheme.colors
    Box(Modifier.size(DtTheme.sizes.checkbox).border(DtTheme.sizes.border, if (enabled) c.text else c.textDim)
        .background(if (on) c.header else c.sliderTrack), contentAlignment = Alignment.Center) {
        if (on) DtIconImage(DtIcon.Check, null, c.textStrong, DtTheme.sizes.checkbox)
    }
}

@Composable
private fun CheckBox(tick: SharedUi.Tick, enabled: Boolean) {
    if (tick != SharedUi.Tick.SOME) { CheckBox(tick == SharedUi.Tick.ALL, enabled); return }
    val c = DtTheme.colors
    // some of the group chosen: a bar across the box
    Box(Modifier.size(DtTheme.sizes.checkbox).border(DtTheme.sizes.border, if (enabled) c.text else c.textDim).background(c.sliderTrack),
        contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth(SOME_BAR).height(DtTheme.sizes.progressLine).background(c.textStrong))
    }
}

/**
 * Brief P6j: the item's name, then its detail line in small text on the same row when both fit, under it otherwise
 * (the detail then up to two lines).
 */
@Composable
private fun NameAndDetail(name: String, detail: String, enabled: Boolean, modifier: Modifier) {
    val c = DtTheme.colors
    val gap = with(LocalDensity.current) { DtTheme.space.m.roundToPx() }
    Layout(
        content = {
            DtText(name, DtTheme.type.body, if (enabled) c.textStrong else c.textDim, middle = true)
            DtText(detail, DtTheme.type.small, if (enabled) c.textMuted else c.textDim, maxLines = 2)
        },
        modifier = modifier,
    ) { ms, cs ->
        val free = cs.copy(minWidth = 0, minHeight = 0)
        val n = ms[0].measure(free)
        // the detail's one-line width decides (a measurable is measured once only)
        val detailWidth = ms[1].maxIntrinsicWidth(cs.maxHeight)
        if (n.width + gap + detailWidth <= cs.maxWidth) {
            val d1 = ms[1].measure(free)
            val h = maxOf(n.height, d1.height)
            layout(cs.maxWidth, h) {
                n.placeRelative(0, (h - n.height) / 2)
                d1.placeRelative(n.width + gap, (h - d1.height) / 2)
            }
        } else {
            val d = ms[1].measure(free.copy(maxWidth = cs.maxWidth))
            layout(cs.maxWidth, n.height + d.height) {
                n.placeRelative(0, 0)
                d.placeRelative(0, n.height)
            }
        }
    }
}

@Composable
private fun ReviewLine(r: SharedRow, review: SharedUi.Review, onToggle: () -> Unit, onOpen: () -> Unit) {
    val c = DtTheme.colors
    val m = r.meta
    val (line, action) = SharedUi.detail(r, review)
    val enabled = r.change != SharedRow.Change.UNUSABLE
    val ticked = SharedUi.chosen(r, review)
    Row(
        Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.touch)
            .clickable(enabled = enabled && !review.busy, role = if (action == null) Role.Checkbox else Role.Button, onClick = if (action == null) onToggle else onOpen)
            .semantics { contentDescription = "shared ${m.key.name}: $line" + if (ticked) " · chosen" else "" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.l),
    ) {
        CheckBox(ticked, enabled)
        NameAndDetail(m.key.name, line, enabled, Modifier.weight(1f))
        action?.let { DtText(it, DtTheme.type.label, c.text) }
    }
}

/** Brief P6j: a group's heading: its tick (all / none / some), open or closed, its count, and how many lines need a choice. */
@Composable
private fun GroupHeading(label: String, rows: List<SharedRow>, review: SharedUi.Review, open: Boolean, onOpen: () -> Unit, onTick: () -> Unit) {
    val c = DtTheme.colors
    val tick = SharedUi.tick(rows, review)
    val need = SharedUi.needChoice(rows, review)
    val tickable = rows.any { it.change == SharedRow.Change.NEW || it.change == SharedRow.Change.CHANGED } && !review.busy
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(c.header))
        Row(
            Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.touch).clickable(role = Role.Button, onClick = onOpen)
                .semantics { contentDescription = "group $label"; stateDescription = if (open) "expanded" else "collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(DtTheme.sizes.touch).clickable(enabled = tickable, role = Role.Checkbox, onClick = onTick)
                    .semantics { contentDescription = "choose all of $label: " + tick.name.lowercase() },
                contentAlignment = Alignment.CenterStart,
            ) { CheckBox(tick, tickable) }
            DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.rotate(if (open) NO_TURN else QUARTER_TURN))
            DtText(label, DtTheme.type.body, c.textStrong, Modifier.padding(start = DtTheme.space.xs))
            DtText("${rows.size}", DtTheme.type.small, c.textMuted, Modifier.padding(start = DtTheme.space.s).weight(1f))
            if (need > 0) DtText("$need need a choice", DtTheme.type.small, c.text, Modifier.padding(start = DtTheme.space.s))
        }
    }
}

/**
 * The review sheet: groups Styles / Presets / Module layouts / Deleted elsewhere, each with its count and a group tick,
 * closed at first when there are more than [SharedUi.COLLAPSE_ABOVE] lines (brief P6j); a conflict line opens the
 * conflict dialog, a deletion the deletion dialog; greyed lines need a newer darktable. One compact line per item.
 * The footer (Later, Update n) stays visible while the list scrolls.
 */
@Composable
fun BoxScope.SharedReviewSheet(
    review: SharedUi.Review,
    onToggle: (Long) -> Unit,
    onConflict: (SharedRow) -> Unit,
    onDeletion: (SharedRow) -> Unit,
    onLater: () -> Unit,
    onUpdate: () -> Unit,
    onToggleGroup: (List<SharedRow>) -> Unit = {},
) {
    val groups = SharedUi.groups(review.rows)
    var open by remember { mutableStateOf(if (review.rows.size > SharedUi.COLLAPSE_ABOVE) emptySet() else groups.map { it.first }.toSet()) }
    val p = review.progress
    Sheet("Updates from LightPhotoLibrary", onLater, DtTheme.sizes.formMaxWidth, scroll = false, footer = {
        review.error?.let { DtText(it, DtTheme.type.label, DtTheme.colors.text, Modifier.padding(top = DtTheme.space.s), maxLines = 4) }
        if (p != null) {
            // brief P6j: "Updating 37 of 216", the item under way; it goes on when the sheet is hidden or the app leaves the screen
            BatchProgress(p.words, p.fraction, Modifier.padding(top = DtTheme.space.s), step = p.current)
            DtText(if (p.waiting) "It goes on by itself when LightPhotoLibrary answers." else "It goes on if you hide this or leave the app.",
                DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(top = DtTheme.space.xs), maxLines = 2)
        } else DtText("Nothing changes on this phone before Update.", DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(top = DtTheme.space.m), maxLines = 2)
        Row(Modifier.fillMaxWidth().padding(top = DtTheme.space.m), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s, Alignment.End)) {
            if (review.busy) DtTextButton("Hide", onLater) else DtTextButton("Later", onLater)
            DtTextButton(if (review.busy) "Updating…" else "Update ${review.count}", onUpdate, enabled = !review.busy && review.count > 0)
        }
    }) {
        if (review.rows.isEmpty()) DtText("Nothing waits.", DtTheme.type.label, DtTheme.colors.textMuted, Modifier.padding(vertical = DtTheme.space.m))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = DtTheme.sizes.sheetMaxHeight)) {
            for ((label, rows) in groups) {
                val isOpen = label in open
                item(key = "group $label") {
                    GroupHeading(label, rows, review, isOpen, { open = if (isOpen) open - label else open + label }, { onToggleGroup(rows) })
                }
                if (isOpen) items(rows, key = { it.meta.id }) { r ->
                    ReviewLine(r, review, { onToggle(r.meta.id) }, { if (r.change == SharedRow.Change.DELETED) onDeletion(r) else onConflict(r) })
                }
            }
        }
    }
}

private const val SOME_BAR = 0.6f
private const val NO_TURN = 0f
private const val QUARTER_TURN = -90f

/**
 * The conflict dialog: the item, both devices with their change times, Keep this phone's / Take <device>'s / Keep both
 * (the other copy then arrives as "<name> (<device>)"), and "Same choice for the other conflicts in this update".
 * Parameter values are not shown (they are not decoded). Keep both is not offered when either side is a deletion.
 */
@Composable
fun BoxScope.SharedConflictDialog(
    row: SharedRow,
    phoneName: String,
    sameForOthers: Boolean,
    others: Int,
    onSameForOthers: () -> Unit,
    onChoose: (String) -> Unit,
    onClose: () -> Unit,
) {
    val m = row.meta
    val device = m.deviceName.ifEmpty { "the other device" }
    val phoneDeleted = row.conflict?.deleted == true
    Sheet(m.key.name, onClose, DtTheme.sizes.formMaxWidth) {
        DtText("Changed on two devices since the last update.", DtTheme.type.label, DtTheme.colors.text, maxLines = 2)
        SheetSection(phoneName)
        DtText((if (phoneDeleted) "deleted" else "changed") + " · " + SharedUi.time(row.conflict?.changedAt ?: 0.0), DtTheme.type.label, DtTheme.colors.text)
        SheetSection(device)
        DtText((if (m.deleted) "deleted" else "changed") + " · " + SharedUi.time(m.changedAt), DtTheme.type.label, DtTheme.colors.text)
        SheetSection("keep")
        SheetItem("Keep this phone's", true) { onChoose("mine") }
        SheetItem("Take $device's", true) { onChoose("theirs") }
        if (!phoneDeleted && !m.deleted) {
            SheetItem("Keep both", true) { onChoose("both") }
            DtText("The other copy arrives as \"${m.key.name} ($device)\".", DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2)
        }
        if (others > 0) Row(
            Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.touch).clickable(role = Role.Checkbox, onClick = onSameForOthers)
                .semantics { contentDescription = "same choice for the other conflicts" + if (sameForOthers) " · chosen" else "" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.l),
        ) {
            CheckBox(sameForOthers)
            DtText("Same choice for the other conflicts in this update ($others)", DtTheme.type.label, DtTheme.colors.text, Modifier.weight(1f), maxLines = 2)
        }
    }
}

/** The deletion dialog: deleted on <device> · <when>; Delete here too / Keep on this phone / Decide later. */
@Composable
fun BoxScope.SharedDeletionDialog(row: SharedRow, onDelete: () -> Unit, onKeep: () -> Unit, onLater: () -> Unit) {
    val m = row.meta
    Sheet(m.key.name, onLater, DtTheme.sizes.formMaxWidth) {
        DtText("Deleted on ${m.deviceName.ifEmpty { "another device" }} · ${SharedUi.time(m.changedAt)}", DtTheme.type.label, DtTheme.colors.text, maxLines = 2)
        SheetItem("Delete here too", true, onClick = onDelete)
        SheetItem("Keep on this phone", true, onClick = onKeep)
        SheetItem("Decide later", true, onClick = onLater)
        DtText("A kept item stays on this phone only; it is not offered again. If you change it later, it comes back on the other devices.",
            DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(top = DtTheme.space.s), maxLines = 4)
    }
}

/**
 * Settings › LightPhotoLibrary: "Share through LightPhotoLibrary", the three kinds, what happens when the same item
 * changed on two devices, the "Now" line with Review, and what was sent from this phone.
 */
@Composable
fun SharedSettingsSection(
    values: SharedSettings.Values,
    view: SharedView?,
    serverKnowsSharing: Boolean?,
    onChange: (SharedSettings.Values) -> Unit,
    onReview: () -> Unit,
) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)) {
        PanelHeading("styles, presets and module layouts")
        ToggleControl("Share through LightPhotoLibrary", values.on, enabled = true) { onChange(values.copy(on = !values.on)) }
        ToggleControl("Styles", values.styles, enabled = values.on) { onChange(values.copy(styles = !values.styles)) }
        ToggleControl("Your presets", values.presets, enabled = values.on) { onChange(values.copy(presets = !values.presets)) }
        ToggleControl("Module layouts", values.layouts, enabled = values.on) { onChange(values.copy(layouts = !values.layouts)) }
        SheetSection("Same item changed on two devices")
        SheetItem("Ask me (default)", values.on, selected = values.policy == SharedPolicy.ASK) { onChange(values.copy(policy = SharedPolicy.ASK)) }
        SheetItem("Newest wins", values.on, selected = values.policy == SharedPolicy.NEWEST) { onChange(values.copy(policy = SharedPolicy.NEWEST)) }
        SheetSection("Now")
        val now = when {
            !values.on -> "Sharing is off: nothing is sent or offered. Import by hand still works."
            serverKnowsSharing == false -> "This LightPhotoLibrary does not share styles, presets and layouts yet."
            view == null || view.checkedAt <= 0 -> "Not checked yet."
            else -> "${view.waiting.size} waiting · checked ${SharedUi.time(view.checkedAt)}"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
            DtText(now, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 3)
            if (values.on && view != null && view.rows.isNotEmpty()) DtTextButton("Review", onReview)
        }
        view?.error?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 3) }
        SheetSection("Sent from this phone")
        val sent = view?.sent.orEmpty()
        if (sent.isEmpty()) DtText("Nothing yet.", DtTheme.type.small, c.textMuted)
        for (s in sent.take(8)) DtText("${s.name} · ${SharedUi.group(s.kind).lowercase()} · ${s.what} · ${SharedUi.time(s.at)}", DtTheme.type.small, c.textMuted)
        DtText("Styles (.dtstyle) and presets (.dtpreset) can still be imported by hand in the darkroom's styles and presets menus; " +
            "module layouts in the layout editor.", DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s), maxLines = 4)
    }
}
