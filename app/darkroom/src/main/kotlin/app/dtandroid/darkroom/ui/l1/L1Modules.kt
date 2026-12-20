// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.background
import app.dtandroid.darkroom.ui.l1Shown
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.schema.Dt10n
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.ui.tourAnchor
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.GroupTab
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.GroupsSide
import app.dtandroid.darkroom.L1ModulesView
import app.dtandroid.darkroom.Masks
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.key
import app.dtandroid.darkroom.ui.DtIconButton
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.EXPOSURE_OP
import app.dtandroid.darkroom.ui.ModuleList
import app.dtandroid.darkroom.ui.SearchLine
import app.dtandroid.darkroom.ui.fullName
import app.dtandroid.darkroom.ui.groupIcon
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P8b item 3: the modules tab in l1. A header with the module layout (its menu) and the view switch, the search
 * when the layout shows it, then the list (today's), the grid (group chips that wrap, tiles three per row) or the rail
 * (groups at the side, rows beside). From the grid and the rail a module opens alone with a "‹ group" row.
 */
@Composable
internal fun L1ModulesTab(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, fade: Float, modifier: Modifier) {
    val prefs = controller.l1Shown()
    val view = prefs.modulesView
    val opened = view != L1ModulesView.LIST && s.forceShow != null
    // owner, 13 Dec 2026: "simplified" in the module layouts menu: sliders in place of the module list (groups as a strip
    // with the rail view or settings' strip, else as tabs)
    if (prefs.simplified) {
        app.dtandroid.darkroom.ui.SimpleWorkspace(controller, s, live,
            strip = view == L1ModulesView.RAIL || prefs.groupsPlacement == app.dtandroid.darkroom.GroupsPlacement.STRIP,
            split = Modifier, modifier = modifier.alpha(fade), side = prefs.groupsSide)
        return
    }
    Column(modifier) {
        if (opened) {
            BackRow(L1Model.groupLabel(s)) { controller.showModule(null) }
        } else {
            Box(Modifier.alpha(fade)) { ModulesHeader(controller, s, view) }
            if (s.layout.showSearch) Box(Modifier.alpha(fade)) { Column { SearchLine(controller, s) } }
        }
        val list: @Composable (Modifier) -> Unit = { m -> ModuleList(controller, s, live, tablet = false, modifier = m, l1 = true) }
        when {
            // the module alone: the list as today
            opened || view == L1ModulesView.LIST -> list(Modifier.weight(1f))
            // a search shows its modules as tiles or rows, without the groups
            view == L1ModulesView.GRID -> Column(Modifier.weight(1f).fillMaxWidth()) {
                val searching = s.search.isNotEmpty()
                if (!searching) GroupChips(controller, s)
                if (s.group == GroupTab.Quick && !searching) list(Modifier.weight(1f)) else ModuleTiles(controller, s, Modifier.weight(1f))
            }
            else -> Row(Modifier.weight(1f).fillMaxWidth()) {
                val searching = s.search.isNotEmpty()
                // brief P13b-1: the rail on the side chosen (left as before)
                val right = prefs.groupsSide == GroupsSide.RIGHT
                if (!right) GroupRail(controller, s)
                if (s.group == GroupTab.Quick && !searching) list(Modifier.weight(1f)) else ModuleRows(controller, s, Modifier.weight(1f))
                if (right) GroupRail(controller, s)
            }
        }
    }
}

/** Module layout name ▾ (darktable's layouts menu) and list · grid · rail. */
@Composable
private fun ModulesHeader(controller: DarkroomController, s: DarkroomState, view: L1ModulesView) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.button).tourAnchor(TourAnchor.DR_LAYOUTS).padding(start = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { controller.setOverlay(Overlay.Layouts) }
                .semantics { contentDescription = "module layout ${s.layoutName}" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DtText(s.layoutName, DtTheme.type.label, c.textStrong)
            DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
        }
        // owner, 20 Dec 2026: modules | sliders and its (i), in the header's free end
        app.dtandroid.darkroom.ui.EditModeSwitch(controller, simplified = false)
        // brief P8d item 9: list / grid / rail is chosen in settings › interface (not here)
    }
}

/** active, quick access, the layout's groups: chips that wrap onto more lines (never scrolled sideways). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupChips(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    FlowRow(
        Modifier.fillMaxWidth().tourAnchor(TourAnchor.DR_CHIPS).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        for (sec in L1Model.chips(s)) {
            val sel = sec.tab == s.group
            Row(
                Modifier.height(DtTheme.sizes.buttonCompact).clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
                    .background(if (sel) c.accent else DtTheme.l1.tile)
                    .clickable(role = Role.Tab) { if (!sel) controller.selectGroup(sec.tab) }
                    .semantics { contentDescription = "chip ${sec.label}" + if (sec.marked) ", has changes" else ""; selected = sel }
                    .padding(horizontal = DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair),
            ) {
                DtIconImage(sectionIcon(sec), null, if (sel) c.bg else c.text, DtTheme.sizes.icon)
                DtText(sec.label, DtTheme.type.label, if (sel) c.bg else c.text)
                if (sec.marked) DtText("•", DtTheme.type.label, if (sel) c.bg else c.accent)
            }
        }
    }
}

private fun sectionIcon(sec: L1Section): DtIcon = when (sec.tab) {
    GroupTab.Quick -> DtIcon.QuickAccess
    GroupTab.Active -> DtIcon.Power
    else -> groupIcon(sec.icon ?: "")
}

/** How many instances of [m]'s module there are (×n on its tile when more than one). */
/**
 * A tile's or rail row's name: the module's, with the instance's name when it is the user's (an instance named after
 * an auto-applied built-in preset, "_builtin_…", shows the module's name only).
 */
private fun tileName(m: ModuleInstance): String = if (m.instanceName.isEmpty() || m.instanceName.startsWith("_builtin_")) Dt10n.module(m.name) else fullName(m)

private fun instances(s: DarkroomState, m: ModuleInstance): Int = s.modules.count { it.op == m.op && !it.hidden }

private fun masked(s: DarkroomState, m: ModuleInstance): Boolean = m.supportsBlending && Masks.indicated(s.maskModes[m.key])

/** A tap opens [m] alone; a long press switches it on or off (where it can be switched and the photo is writable). */
private fun Modifier.moduleTouch(controller: DarkroomController, s: DarkroomState, m: ModuleInstance): Modifier {
    val name = tileName(m)
    val canPower = m.canSwitch && !s.readOnly
    val open = { controller.showModule(m.key) }
    val power = { controller.launch { setEnabled(m.key, !m.enabled) }; Unit }
    return this.pointerInput(m.key, canPower, m.enabled) {
        detectTapGestures(onTap = { open() }, onLongPress = if (canPower) ({ power() }) else null)
    }.semantics {
        role = Role.Button
        contentDescription = "module $name"
        stateDescription = if (m.enabled) "on" else "off"
        onClick("open $name") { open(); true }
        if (canPower) onLongClick(if (m.enabled) "turn off $name" else "turn on $name") { power(); true }
    }
}

/** Brief P8d item 6: a module's power, `size.touchLarge` square; a tap switches it on or off (one history item). */
@Composable
private fun PowerButton(controller: DarkroomController, s: DarkroomState, m: ModuleInstance, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val on = m.enabled
    DtIconButton(DtIcon.Power, (if (on) "turn off " else "turn on ") + tileName(m), if (!m.canSwitch) c.textDisabled else if (on) c.accent else c.textMuted,
        { controller.launch { setEnabled(m.key, !on) } }, modifier.size(DtTheme.sizes.touchLarge).semantics { stateDescription = if (on) "on" else "off" },
        enabled = m.canSwitch && !s.readOnly, keepTint = true)
}

/** Brief P8d item 6: desktop's "display mask" circle on a module; accent while the mask is shown ([DarkroomController.maskIconTap]). */
@Composable
private fun MaskButton(controller: DarkroomController, s: DarkroomState, m: ModuleInstance) {
    val shown = s.showMask == m.key
    DtIconButton(DtIcon.Mask, "display mask of ${tileName(m)}", if (shown) DtTheme.colors.accent else DtTheme.colors.text, { controller.maskIconTap(m.key) },
        Modifier.semantics { stateDescription = if (shown) "mask shown" else "mask hidden" })
}

/** The chosen group's modules as tiles, three per row: power state, name, ×n, mask mark. */
@Composable
private fun ModuleTiles(controller: DarkroomController, s: DarkroomState, modifier: Modifier) {
    val mods = controller.visibleModules(s)
    val cols = DtTheme.l1.tileColumns
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.page),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        if (mods.isEmpty()) DtText("No module in this group.", DtTheme.type.label, DtTheme.colors.textMuted, Modifier.padding(DtTheme.space.s3))
        for (row in mods.chunked(cols)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            // brief P13a: the tour's "a module" stop points at the first tile
            for (m in row) ModuleTile(controller, s, m, (if (m === mods.first()) Modifier.weight(1f).tourAnchor(TourAnchor.DR_MODULE) else Modifier.weight(1f))
                .then(if (m === mods.firstOrNull { it.op == EXPOSURE_OP }) Modifier.tourAnchor(TourAnchor.DR_EXPOSURE) else Modifier))
            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(DtTheme.space.s3))
    }
}

@Composable
private fun ModuleTile(controller: DarkroomController, s: DarkroomState, m: ModuleInstance, modifier: Modifier) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    val on = m.enabled
    Box(
        modifier.height(DtTheme.l1.moduleTile).clip(shape).background(DtTheme.l1.tile)
            .then(if (on) Modifier.border(DtTheme.l1.tileOutline, c.accent, shape) else Modifier)
            .moduleTouch(controller, s, m)
            .padding(DtTheme.space.s1),
    ) {
        // brief P8d item 6: power is its own button (a tap switches, the rest of the tile opens); the mask circle shows the mask
        if (m.canSwitch) PowerButton(controller, s, m, Modifier.align(Alignment.TopStart))
        Row(Modifier.align(Alignment.TopEnd), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair), verticalAlignment = Alignment.CenterVertically) {
            if (masked(s, m)) MaskButton(controller, s, m)
            val n = instances(s, m)
            if (n > 1) DtText("×$n", DtTheme.type.small, c.textMuted)
        }
        DtText(tileName(m), DtTheme.type.small, if (on) c.textBright else c.text, Modifier.align(Alignment.BottomStart), maxLines = 2)
    }
}

/** The groups as a rail at the side (icon and short name); owner, 10 Dec 2026: narrower (`size.l1Rail` 84 → 60) and lower. */
@Composable
private fun GroupRail(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    Column(Modifier.width(DtTheme.l1.rail).fillMaxHeight().tourAnchor(TourAnchor.DR_RAIL).background(DtTheme.l1.tile).verticalScroll(rememberScrollState())) {
        for (sec in L1Model.chips(s)) {
            val sel = sec.tab == s.group
            Column(
                Modifier.fillMaxWidth().height(DtTheme.l1.railItem).background(if (sel) c.accent else DtTheme.l1.tile)
                    .clickable(role = Role.Tab) { if (!sel) controller.selectGroup(sec.tab) }
                    .semantics { contentDescription = "rail ${sec.label}" + if (sec.marked) ", has changes" else ""; selected = sel },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                DtIconImage(sectionIcon(sec), null, if (sel) c.bg else c.text, DtTheme.sizes.icon)
                DtText(sec.label, DtTheme.type.small, if (sel) c.bg else c.text, Modifier.padding(horizontal = DtTheme.space.hair))
            }
        }
    }
}

/** The chosen group's modules as rows beside the rail: power state, name, ×n, mask mark. */
@Composable
private fun ModuleRows(controller: DarkroomController, s: DarkroomState, modifier: Modifier) {
    val c = DtTheme.colors
    val mods = controller.visibleModules(s)
    Column(modifier.verticalScroll(rememberScrollState())) {
        if (mods.isEmpty()) DtText("No module in this group.", DtTheme.type.label, c.textMuted, Modifier.padding(DtTheme.space.s3))
        for (m in mods) {
            val on = m.enabled
            Row(
                (if (m === mods.first()) Modifier.tourAnchor(TourAnchor.DR_MODULE) else Modifier)
                    .then(if (m === mods.firstOrNull { it.op == EXPOSURE_OP }) Modifier.tourAnchor(TourAnchor.DR_EXPOSURE) else Modifier)
                    .fillMaxWidth().height(DtTheme.sizes.touchLarge).moduleTouch(controller, s, m).padding(end = DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
            ) {
                // brief P8d item 6: a tap on power switches the module (one history item) and does not open it
                PowerButton(controller, s, m)
                DtText(tileName(m), DtTheme.type.body, if (on) c.textBright else c.text, Modifier.weight(1f))
                if (masked(s, m)) MaskButton(controller, s, m)
                val n = instances(s, m)
                if (n > 1) DtText("×$n", DtTheme.type.small, c.textMuted)
            }
        }
    }
}
