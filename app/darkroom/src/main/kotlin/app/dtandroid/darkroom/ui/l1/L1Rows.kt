// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.ui.tourAnchor
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.GroupTab
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.L1Labels
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.ui.DtIconButton
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.groupIcon
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

// ----------------------------------------------------------------------- top bar and pill

/** Back · series pill (opens and closes the filmstrip) · undo · compare · export · more, over the photo on a soft shade. */
@Composable
internal fun L1TopBar(controller: DarkroomController, s: DarkroomState, fade: Float, onBack: () -> Unit, export: HostAction?, modifier: Modifier) {
    val c = DtTheme.colors
    Row(
        modifier.fillMaxWidth().alpha(fade).background(DtTheme.l1.shade).padding(horizontal = DtTheme.space.s1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair),
    ) {
        DtIconButton(DtIcon.Back, "Back", c.textBright, onBack, Modifier.tourAnchor(TourAnchor.DR_LEAVE), iconSize = DtTheme.sizes.iconLarge)
        val pill = L1Model.seriesPill(s)
        if (pill.isNotEmpty()) {
            Box(
                Modifier.height(DtTheme.sizes.touch).clickable(role = Role.Button) { controller.toggleFilmstrip() }
                    .semantics {
                        contentDescription = (if (s.filmstrip) "Hide" else "Show") + " filmstrip for ${s.series.name}"
                        stateDescription = if (s.filmstrip) "expanded" else "collapsed"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.height(DtTheme.sizes.buttonCompact).clip(CircleShape)
                        .background(if (s.filmstrip) c.accent else DtTheme.l1.pill).padding(horizontal = DtTheme.space.s3),
                    contentAlignment = Alignment.Center,
                ) { DtText(pill, DtTheme.type.value, if (s.filmstrip) c.bg else c.textBright) }
            }
        }
        Spacer(Modifier.weight(1f))
        DtIconButton(DtIcon.Undo, "undo", c.textBright, enabled = s.undo.canUndo, onClick = { controller.launch { undo() } },
            modifier = Modifier.tourAnchor(TourAnchor.DR_UNDO)) // brief P13c-2: the walk's undo stop
        // the existing before/after
        // brief P3h: with snapshots taken, the split view with the newest one; without, "before" as until now
        val comparing = s.before || s.snapshots.selected != null
        DtIconButton(DtIcon.Compare, "compare", if (comparing) c.accent else c.textBright, onClick = { controller.launch { compare() } },
            keepTint = true, modifier = Modifier.tourAnchor(TourAnchor.DR_COMPARE).semantics { stateDescription = if (comparing) "on" else "off" })
        app.dtandroid.darkroom.ui.ExportIndicator(controller, s, compact = true) // brief P3g
        // brief P3g: the export button opens the darkroom's export screen (the host's own export action, if any, stays in "more")
        DtIconButton(DtIcon.Export, export?.label ?: "export…", c.textBright, enabled = s.info != null, onClick = { controller.exports.open() },
            modifier = Modifier.tourAnchor(TourAnchor.DR_EXPORT))
        DtIconButton(DtIcon.More, "more", c.textBright, { controller.setOverlay(Overlay.HostMenu) }, Modifier.tourAnchor(TourAnchor.DR_MENU), iconSize = DtTheme.sizes.iconLarge)
    }
}

/** `module · control · value` at the top while a slider is dragged. */
@Composable
internal fun L1Pill(text: String, modifier: Modifier) {
    Box(
        modifier.padding(top = DtTheme.space.s2).height(DtTheme.sizes.buttonCompact).clip(CircleShape).background(DtTheme.l1.pill)
            .padding(horizontal = DtTheme.space.s3).semantics { contentDescription = "dragging $text" },
        contentAlignment = Alignment.Center,
    ) { DtText(text, DtTheme.type.value, DtTheme.colors.textBright) }
}

// ----------------------------------------------------------------------- sections

/**
 * `quick`, the layout's groups, `active`, all on one row (or column, sideways): never scrolled sideways. With more
 * sections than the token `count.l1SectionsFull` (and always in the column) each shows its icon and a short label.
 */
@Composable
internal fun L1Sections(controller: DarkroomController, s: DarkroomState, vertical: Boolean, fade: Float) {
    val sections = L1Model.sections(s)
    val chosen = L1Model.selectedSection(s)
    val compact = vertical || sections.size > DtTheme.l1.sectionsFull
    val cell: @Composable (L1Section, Modifier) -> Unit = { sec, m ->
        SectionCell(sec, sec.tab == chosen, compact, m) { L1Model.selectSection(controller, controller.state.value, sec.tab) }
    }
    val bg = DtTheme.colors.panel.let { it.copy(alpha = it.alpha * DtTheme.l1.panelAlpha) }
    if (vertical) {
        Column(Modifier.width(DtTheme.l1.sideColumn).fillMaxHeight().tourAnchor(TourAnchor.DR_SECTIONS).alpha(fade).background(bg)) {
            for (sec in sections) cell(sec, Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth().height(DtTheme.l1.sectionsRow).tourAnchor(TourAnchor.DR_SECTIONS).alpha(fade).background(bg)) {
            for (sec in sections) cell(sec, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun SectionCell(sec: L1Section, selected: Boolean, compact: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    val col = if (selected) c.accent else c.textDim
    val description = when (sec.tab) {
        GroupTab.Quick -> "quick access panel"
        GroupTab.Active -> "active modules"
        else -> "group ${sec.label}"
    } + if (sec.marked) ", has changes" else ""
    Column(
        modifier.clickable(role = Role.Tab, onClick = onClick).semantics { contentDescription = description; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (compact) {
            val icon = when (sec.tab) {
                GroupTab.Quick -> DtIcon.QuickAccess
                GroupTab.Active -> DtIcon.Power
                else -> groupIcon(sec.icon ?: "")
            }
            DtIconImage(icon, null, col, DtTheme.sizes.icon)
            DtText(sec.label, DtTheme.type.small, col, Modifier.padding(horizontal = DtTheme.space.hair))
        } else {
            DtText(sec.label, DtTheme.type.label, col, Modifier.padding(horizontal = DtTheme.space.hair))
        }
        // the short mark under a group with a changed module
        val markModifier = Modifier.padding(top = DtTheme.space.hair).size(DtTheme.l1.sectionMarkWidth, DtTheme.l1.sectionMark)
        if (sec.marked) Box(markModifier.clip(CircleShape).background(c.accent)) else Spacer(markModifier)
    }
}

// ----------------------------------------------------------------------- tools

/**
 * Brief P8b: the bottom bar: the tabs the settings put there, "more" last; the chosen one filled with the accent.
 * Labels under the icons: always, under the chosen tab only, or never (the settings' choice).
 */
@Composable
internal fun L1Tabs(controller: DarkroomController, s: DarkroomState, prefs: L1Prefs, chosen: L1Tab, vertical: Boolean, fade: Float) {
    val bg = DtTheme.colors.panel
    val tap: (L1Tab) -> Unit = { t -> L1Model.selectTab(controller, controller.state.value, controller.l1, t) }
    fun label(t: L1Tab) = when (prefs.labels) {
        L1Labels.ALWAYS -> true
        L1Labels.SELECTED -> t == chosen
        L1Labels.NEVER -> false
    }
    if (vertical) {
        Column(Modifier.width(DtTheme.l1.sideColumn).fillMaxHeight().tourAnchor(TourAnchor.DR_TABS).alpha(fade).background(bg).padding(DtTheme.space.s1),
            verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1, Alignment.CenterVertically)) {
            for (t in prefs.bar) TabCell(t, t == chosen, label(t), tabEnabled(s, t), Modifier.fillMaxWidth().height(DtTheme.l1.toolsRow).tourAnchor(TourAnchor.tab(t))) { tap(t) }
        }
    } else {
        Row(Modifier.fillMaxWidth().height(DtTheme.l1.toolsRow).tourAnchor(TourAnchor.DR_TABS).alpha(fade).background(bg).padding(DtTheme.space.s1),
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for (t in prefs.bar) TabCell(t, t == chosen, label(t), tabEnabled(s, t), Modifier.weight(1f).fillMaxHeight().tourAnchor(TourAnchor.tab(t))) { tap(t) }
        }
    }
}

/** Export and versions need an open photo (versions also a host that keeps them). */
internal fun tabEnabled(s: DarkroomState, t: L1Tab): Boolean = when (t) {
    L1Tab.EXPORT -> s.info != null
    L1Tab.VERSIONS -> s.info != null && s.versionsAvailable
    else -> true
}

internal fun L1Tab.icon(): DtIcon = when (this) {
    L1Tab.STYLES -> DtIcon.Styles
    L1Tab.MODULES -> DtIcon.Modules
    L1Tab.MASKS -> DtIcon.Mask
    L1Tab.HISTORY -> DtIcon.History
    L1Tab.SNAPSHOTS -> DtIcon.Snapshots
    L1Tab.QUICK -> DtIcon.QuickAccess
    L1Tab.COPY_PASTE -> DtIcon.Copy
    L1Tab.EXPORT -> DtIcon.Export
    L1Tab.VERSIONS -> DtIcon.Versions
    L1Tab.LAYOUT -> DtIcon.Layout
    L1Tab.MORE -> DtIcon.More
}

/** The bar's short label of a tab. */
internal val L1Tab.short: String get() = when (this) {
    L1Tab.QUICK -> "quick"
    L1Tab.COPY_PASTE -> "copy"
    L1Tab.LAYOUT -> "layout"
    else -> label
}

@Composable
internal fun TabCell(t: L1Tab, selected: Boolean, showLabel: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    val col = if (selected) c.bg else c.text
    Column(
        modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(if (selected) c.accent else c.panel)
            .alpha(if (enabled) 1f else DtTheme.alpha.dimmed)
            .clickable(enabled = enabled, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = "tool ${t.label}"; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DtIconImage(t.icon(), null, col, DtTheme.sizes.icon)
        if (showLabel) DtText(t.short, DtTheme.type.small, col)
    }
}
