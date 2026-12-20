// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.schema.Dt10n
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.GroupTab
import app.dtandroid.darkroom.GroupsSide
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.key
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.schema.Control
import app.dtandroid.schema.layout.GroupIcons
import app.dtandroid.schema.layout.QuickAccess
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import app.dtandroid.schema.ParamRuleInputs
import app.dtandroid.schema.Rules
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * darktable's module groups bar for the current layout: active modules (power icon), the
 * quick access panel when the layout shows it, then the layout's groups with their icons and
 * names; at the end the layouts menu, where desktop has its presets button.
 */
@Composable
fun GroupTabs(controller: DarkroomController, s: DarkroomState) {
    Row(Modifier.fillMaxWidth().tourAnchor(TourAnchor.DR_GROUPS), verticalAlignment = Alignment.CenterVertically) {
        GroupTabRow(controller, s, Modifier.weight(1f))
        DtIconButton(DtIcon.Presets, "module layouts: ${s.layoutName}", DtTheme.colors.text, onClick = {
            controller.setOverlay(if (s.overlay == Overlay.Layouts) null else Overlay.Layouts)
        })
    }
    if (s.layout.showSearch) SearchLine(controller, s)
}

/** The group tabs' entries: active, quick access when the layout shows it, then the layout's groups. */
private fun groupEntries(s: DarkroomState): List<GroupTab> = buildList {
    add(GroupTab.Active)
    if (s.layout.quickAccessShown) add(GroupTab.Quick)
    s.layout.groups.indices.forEach { add(GroupTab.Group(it)) }
}

/** Whether [tab] is the group shown (not while a search or a single module is shown). */
private fun groupShown(s: DarkroomState, tab: GroupTab, sel: Boolean) = sel && s.search.isEmpty() && s.forceShow == null && tab == s.group

@Composable
private fun GroupTabRow(controller: DarkroomController, s: DarkroomState, modifier: Modifier) {
    DtTabRow(groupEntries(s), s.group, { controller.selectGroup(it) }, DtTheme.sizes.groupTabs, modifier) { tab, sel ->
        GroupFace(s, tab, if (groupShown(s, tab, sel)) DtTheme.colors.textBright else DtTheme.colors.textDim)
    }
}

@Composable
private fun GroupFace(s: DarkroomState, tab: GroupTab, col: androidx.compose.ui.graphics.Color) {
    when (tab) {
        GroupTab.Active -> TabFace(DtIcon.Power, AppText.t("active"), "active modules", col)
        GroupTab.Quick -> TabFace(DtIcon.QuickAccess, AppText.t("quick"), "quick access panel", col)
        is GroupTab.Group -> s.layout.groups.getOrNull(tab.index)?.let { g ->
            TabFace(groupIcon(g.icon), Dt10n.group(g.name), "group ${g.name}", col)
        }
        GroupTab.AllModules -> Unit
    }
}

/**
 * Owner, 10 Dec 2026: the modern darkroom's workspace in the darktable and sumi themes (phone): the module layout's
 * name ▾ (darktable's layouts menu, as modern's header) at the start of the search line, then the module groups as
 * tabs above the list or as a narrow strip beside it ([strip], on the left or the right as [side] says; settings › look
 * › module layout). [split] is the swipe
 * that resizes the photo: on the layout's name, and on the tabs when they show. The name shares the search's row, so
 * the module list keeps the height it had.
 */
@Composable
fun PhoneWorkspace(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, strip: Boolean,
                   split: Modifier, modifier: Modifier = Modifier, side: GroupsSide = GroupsSide.LEFT) {
    Column(modifier) {
        val name: @Composable (Modifier) -> Unit = { m -> WorkspaceName(controller, s, split.then(m)) }
        if (!strip) GroupTabRow(controller, s, split.fillMaxWidth().tourAnchor(TourAnchor.DR_GROUPS))
        // owner, 20 Dec 2026: the modules | sliders switch at the end of the line, where it is seen
        if (s.layout.showSearch) SearchLine(controller, s, leading = name, trailing = { EditModeSwitch(controller, simplified = false) })
        else Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch).background(DtTheme.colors.bg), verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            EditModeSwitch(controller, simplified = false)
        }
        if (strip) Row(Modifier.weight(1f).fillMaxWidth()) {
            // brief P13b-1: the strip on the side chosen (left as before)
            val right = side == GroupsSide.RIGHT
            if (!right) GroupStrip(controller, s, right)
            ModuleList(controller, s, live, tablet = false, modifier = Modifier.weight(1f))
            if (right) GroupStrip(controller, s, right)
        } else ModuleList(controller, s, live, tablet = false, modifier = Modifier.weight(1f))
    }
}

/** The module layout's name and ▾; a tap opens (or closes) the layouts menu. */
@Composable
private fun WorkspaceName(controller: DarkroomController, s: DarkroomState, split: Modifier) {
    val c = DtTheme.colors
    Row(
        split.fillMaxHeight().tourAnchor(TourAnchor.DR_LAYOUTS)
            .clickable(role = Role.Button) { controller.setOverlay(if (s.overlay == Overlay.Layouts) null else Overlay.Layouts) }
            .semantics { contentDescription = "module layouts: ${s.layoutName}" }
            .padding(start = DtTheme.space.page, end = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(s.layoutName, DtTheme.type.label, c.textStrong, Modifier.weight(1f, fill = false))
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
    }
}

/**
 * The groups as a narrow strip at the side: icon and short name, the open one marked as the theme marks tabs, on the
 * strip's outer edge ([right]: the strip is on the right).
 */
@Composable
private fun GroupStrip(controller: DarkroomController, s: DarkroomState, right: Boolean) {
    val c = DtTheme.colors
    Column(Modifier.width(DtTheme.sizes.groupStrip).fillMaxHeight().tourAnchor(TourAnchor.DR_GROUPS).background(c.header).verticalScroll(rememberScrollState())) {
        for (tab in groupEntries(s)) {
            val sel = tab == s.group
            val shown = groupShown(s, tab, sel)
            Box(
                Modifier.fillMaxWidth().height(DtTheme.sizes.groupStripItem)
                    .background(if (sel) c.bg else c.header)
                    .activeTab(sel, vertical = true, atEnd = right)
                    .clickable(role = Role.Tab) { controller.selectGroup(tab) },
                contentAlignment = Alignment.Center,
            ) { GroupFace(s, tab, if (shown) c.textBright else c.textDim) }
        }
    }
}

/** The icon of a group's icon name; names darktable does not know draw as "basic", as on desktop. */
fun groupIcon(name: String): DtIcon =
    DtIcon.byKey("group" + GroupIcons.drawn(name).replaceFirstChar { it.uppercase() }) ?: DtIcon.GroupBasic

@Composable
internal fun TabFace(icon: DtIcon, name: String, description: String, col: androidx.compose.ui.graphics.Color) {
    Column(Modifier.semantics { contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
        DtIconImage(icon, null, col, DtTheme.sizes.icon)
        DtText(name, DtTheme.type.small, col, Modifier.padding(horizontal = DtTheme.space.hair))
    }
}

/** "search modules by name or tag": shown when the layout has "show search line" on. */
@Composable
internal fun SearchLine(controller: DarkroomController, s: DarkroomState, leading: (@Composable (Modifier) -> Unit)? = null,
                        trailing: (@Composable () -> Unit)? = null) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.touch).background(c.bg).padding(start = if (leading == null) DtTheme.space.page else DtTheme.space.none),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // owner, 10 Dec 2026: the module layout's name may take up to two thirds of the line, the search the rest
        leading?.invoke(Modifier.weight(2f, fill = false))
        DtIconImage(DtIcon.Search, null, c.textMuted, DtTheme.sizes.icon)
        Box(Modifier.weight(1f).tourAnchor(TourAnchor.DR_SEARCH).padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
            if (s.search.isEmpty()) DtText(AppText.t(if (leading == null) "search modules by name or tag" else "search"), DtTheme.type.label, c.textMuted)
            BasicTextField(
                value = s.search,
                onValueChange = { controller.setSearch(it) },
                singleLine = true,
                textStyle = DtTheme.type.label.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search modules" },
            )
        }
        if (s.search.isNotEmpty()) DtIconButton(DtIcon.Close, "clear text", c.text, onClick = { controller.setSearch("") })
        trailing?.invoke()
    }
    Divider()
}

/**
 * The scrolling module list of the current group, or the quick panel. Brief PUI3a: [l1] is the l1 layout's panel:
 * no background of its own (the panel has one), a chevron at the end of each row, the quick access panel as a flat
 * list of controls, and in "active" a row opens its module in its group.
 */
@Composable
fun ModuleList(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, tablet: Boolean, modifier: Modifier = Modifier,
               l1: Boolean = false) {
    val mods = controller.visibleModules(s)
    val listState = rememberLazyListState()
    // bring a module that was just expanded to the top of the list
    // (brief X8b: desktop's "scroll processing modules to the top when expanded", on by default)
    LaunchedEffect(s.expanded, s.group) {
        if (!controller.desktopPrefs.scrollToModule) return@LaunchedEffect
        val i = mods.indexOfFirst { it.key == s.expanded }
        if (i >= 0) listState.animateScrollToItem(i + 1)
    }
    // desktop's drag and drop of module headers (ctrl+shift+drag): here a long press on a header, then a drag
    val drag = remember { ModuleDragState() }
    Box((if (l1) modifier.fillMaxSize() else modifier.fillMaxSize().background(DtTheme.colors.bg)).clipToBounds()
        .moduleReorder(controller, listState, mods, drag, enabled = !s.readOnly && s.group != GroupTab.Quick)) {
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        item { Spacer(Modifier.height(DtTheme.space.hair)) }
        if (s.group == GroupTab.Quick && s.search.isEmpty() && s.forceShow == null) {
            item { QuickPanel(controller, s, live, flat = l1) }
        } else {
            if (mods.isEmpty()) item {
                DtText(
                    when {
                        s.search.isNotEmpty() -> "No module matches \"${s.search}\"."
                        s.group == GroupTab.Active -> "No module is active at this point in the history."
                        s.group == GroupTab.AllModules -> "No module in any group of this layout."
                        else -> "No module in this group."
                    },
                    DtTheme.type.label, DtTheme.colors.textMuted,
                    Modifier.padding(horizontal = DtTheme.space.s4, vertical = DtTheme.space.s5), maxLines = 3,
                )
            }
            items(mods, key = { "${it.op}/${it.priority}" }) { m ->
                // brief P13a: the tour's "a module" stop points at the first header
                // brief P13c-2: the walk's "move a slider" points at exposure (its first instance)
                Box(Modifier.draggedDim(drag, m.key)) { ModuleBlock(controller, s, live, m, tablet, l1, first = m.key == mods.firstOrNull()?.key,
                    exposure = m.key == mods.firstOrNull { it.op == EXPOSURE_OP }?.key) }
            }
        }
        item { Spacer(Modifier.height(DtTheme.space.s4)) }
    }
    ModuleDragOverlay(listState, mods, drag)
    }
}

@Composable
private fun ModuleBlock(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, m: ModuleInstance, tablet: Boolean,
                        l1: Boolean = false, first: Boolean = false, exposure: Boolean = false) {
    val schema = controller.schema.modules[m.op] ?: return
    val open = s.expanded == m.key || m.key in s.alsoOpen
    // brief PUI3a: in the l1 layout the headers fade while a slider is dragged
    val fade = dragFade() ?: 1f
    val faded = if (l1) Modifier.alpha(fade) else Modifier
    Column((if (exposure) Modifier.tourAnchor(TourAnchor.DR_EXPOSURE) else Modifier).fillMaxWidth().padding(bottom = DtTheme.sizes.moduleGap)) {
        // brief PUI2a: the modern skin has no gap but a hairline between modules (tokens)
        if (DtTheme.sizes.moduleSeparator > DtTheme.space.none) Box(faded.fillMaxWidth().height(DtTheme.sizes.moduleSeparator).background(DtTheme.colors.border))
        // brief PUI3a: in "active" an l1 row opens its module in its group
        val inActive = l1 && s.group == GroupTab.Active && s.forceShow == null
        ModuleHeader(controller, s, m, open, showIcons = tablet || open, chevron = l1,
            onOpen = if (inActive) ({ controller.goToModule(m.key) }) else null,
            modifier = if (first) faded.tourAnchor(TourAnchor.DR_MODULE) else faded)
        val menu = s.overlay
        if (tablet && menu is Overlay.Instances && menu.key == m.key) InstancesMenuInline(controller, s, m)
        if (open) ModulePanel(PanelContext(controller, s, live, schema, m, s.readOnly))
        // brief P3d: the module's mask is edited in the masks tab; its panel ends with the way there
        if (open) {
            if (l1) Box(faded) { MaskRow(controller, s, m) } else MaskRow(controller, s, m)
        }
    }
}

/** Header bar: power icon (only where `can_switch`), name, instance label, and the three icon buttons. */
@Composable
fun ModuleHeader(controller: DarkroomController, s: DarkroomState, m: ModuleInstance, open: Boolean, showIcons: Boolean,
                 /** brief PUI3a: a chevron at the end (the l1 layout's rows) */
                 chevron: Boolean = false,
                 /** brief PUI3a: what a tap on the name does; null: open or close the module here */
                 onOpen: (() -> Unit)? = null,
                 modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val full = fullName(m)
    Row(
        modifier.fillMaxWidth().height(DtTheme.sizes.moduleHeader).background(if (open) c.raised else c.header),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (m.canSwitch) {
            DtIconButton(
                DtIcon.Power, (if (m.enabled) "Turn off " else "Turn on ") + full,
                if (m.enabled) c.accentPower else c.textDisabled,
                enabled = !s.readOnly,
                keepTint = true,
                onClick = { controller.launch { setEnabledFromHeader(m.key, !m.enabled) } },
                // brief P8d item 6: a generous target, so power and the header's other taps are not confused
                modifier = Modifier.size(DtTheme.sizes.touchLarge).semantics { stateDescription = if (m.enabled) "on" else "off" },
            )
        } else {
            Spacer(Modifier.width(DtTheme.space.page))
        }
        Row(
            Modifier.weight(1f).height(DtTheme.sizes.moduleHeader)
                .clickable(role = Role.Button) { if (onOpen != null) onOpen() else controller.toggleExpanded(m.key) }
                .semantics { contentDescription = full; stateDescription = if (open) "expanded" else "collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // owner (10 Dec 2026): the module's name is never squeezed by its label; the label takes what is left and is
            // shortened at its end (desktop's header: "name • label", the label ellipsized)
            DtText(Dt10n.module(m.name), DtTheme.type.moduleName, if (m.enabled) c.textStrong else c.textDim)
            val label = instanceLabel(m.instanceName)
            if (label.isNotEmpty()) {
                DtText("• $label", DtTheme.type.moduleName, c.textDim, Modifier.padding(start = DtTheme.space.s2).weight(1f, fill = false))
            }
        }
        // brief P3d: the module has a mask (also when closed); a tap opens the masks tab
        MaskIndicator(controller, s, m, full)
        if (showIcons) {
            DtIconButton(DtIcon.Instances, "Instances of $full", c.text, enabled = !s.readOnly, onClick = {
                controller.setOverlay(if (s.overlay == Overlay.Instances(m.key)) null else Overlay.Instances(m.key))
            })
            DtIconButton(DtIcon.Reset, "Reset $full", c.text, enabled = !s.readOnly, onClick = { controller.launch { reset(m.key) } })
            DtIconButton(DtIcon.Presets, "Presets for $full", c.text, onClick = { controller.setOverlay(Overlay.Presets(m.key)) })
        }
        if (chevron) {
            DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon,
                Modifier.padding(start = DtTheme.space.s1, end = DtTheme.space.page).rotate(if (open) CHEVRON_OPEN else CHEVRON_CLOSED))
        }
    }
}

private const val CHEVRON_OPEN = 180f
private const val CHEVRON_CLOSED = -90f

fun fullName(m: ModuleInstance) = instanceLabel(m.instanceName).let { if (it.isEmpty()) Dt10n.module(m.name) else "${Dt10n.module(m.name)} $it" }

/**
 * A module instance's label as desktop shows it (develop/imageop.c `_iop_panel_name`): none for an empty name or "0";
 * else the name through `dt_util_localize_segmented_name`, so a preset darktable applied by itself (stored
 * "_builtin_scene-referred default") reads "scene-referred default", translated. A name the user typed stays as is.
 */
fun instanceLabel(name: String): String = if (name.isEmpty() || name == "0") "" else app.dtandroid.darkroom.DtNames.display(name)

/** What the instances menu offers for a module (ui-spec.md 2), shared by the sheet and the inline menu. */
data class MenuItem(val label: String, val enabled: Boolean, val run: () -> Unit)

fun instanceMenu(controller: DarkroomController, s: DarkroomState, m: ModuleInstance): List<MenuItem> {
    val all = s.modules.filter { !it.hidden }
    val idx = all.indexOfFirst { it.key == m.key }
    val count = s.modules.count { it.op == m.op }
    val ro = s.readOnly
    return listOf(
        MenuItem("new instance", !ro && !m.oneInstance) { controller.launch { instanceNew(m.key) } },
        MenuItem("duplicate instance", !ro && !m.oneInstance) { controller.launch { instanceDuplicate(m.key) } },
        // up in the list is later in the pipe
        MenuItem("move up", !ro && idx in 0 until all.lastIndex) { controller.launch { instanceMove(m.key, up = true) } },
        MenuItem("move down", !ro && idx > 0) { controller.launch { instanceMove(m.key, up = false) } },
        MenuItem("delete", !ro && count > 1) { controller.launch { instanceDelete(m.key) } },
        MenuItem("rename", !ro) { controller.setOverlay(Overlay.Rename(m.key)) },
    )
}

/** Tablet: the instances menu opens inline under the header. */
@Composable
private fun InstancesMenuInline(controller: DarkroomController, s: DarkroomState, m: ModuleInstance) {
    val c = DtTheme.colors
    Column(
        Modifier.fillMaxWidth()
            .padding(start = DtTheme.space.menuIndent, end = DtTheme.space.s2, bottom = DtTheme.space.s2, top = DtTheme.space.hair)
            .background(c.bg).border(DtTheme.sizes.border, c.border),
    ) {
        for (it in instanceMenu(controller, s, m)) {
            Box(
                Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(enabled = it.enabled, role = Role.Button, onClick = it.run)
                    .padding(horizontal = DtTheme.space.s3),
                contentAlignment = Alignment.CenterStart,
            ) { DtText(it.label, DtTheme.type.body, if (it.enabled) c.textStrong else c.textDisabled) }
        }
    }
}

/**
 * The quick access panel (darktable manual, "quick access panel"): per module a header with
 * its on-off button when the layout lists it, the module name, reset, presets and "go to the
 * full module", then the module's listed widgets. A module with several instances has its
 * widgets disabled, as on desktop. Entries the app cannot use are shown greyed with their name.
 */
@Composable
private fun QuickPanel(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>,
                       /** brief PUI3a: the l1 layout's flat list: no module headers, the module's name small and dim before each control */
                       flat: Boolean = false) {
    val sp = DtTheme.space
    val blocks = controller.quickPanel(s)
    Column(Modifier.fillMaxWidth()) {
        if (blocks.isEmpty()) DtText(
            "The quick access panel of this layout is empty. Add widgets in \"manage module layouts\" (the menu at the end of the tabs).",
            DtTheme.type.label, DtTheme.colors.textMuted, Modifier.padding(horizontal = sp.s4, vertical = sp.s5), maxLines = 4,
        )
        for (b in blocks) {
            if (!flat) QuickHeader(controller, s, b)
            val bg = if (flat) Modifier else Modifier.background(DtTheme.colors.panel)
            Column(Modifier.fillMaxWidth().then(bg).padding(start = sp.page, end = sp.page, top = sp.s1, bottom = sp.s2)) {
                if (b.severalInstances) DtText(
                    "this quick access widget is disabled as there are multiple instances of this module present. Please use the full module to access this widget...",
                    DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(vertical = sp.s1), maxLines = 3,
                )
                val m = b.instance
                for (e in b.entries) {
                    val ms = e.module
                    val c = e.control
                    if (m == null || ms == null || c == null || e.kind != QuickAccess.Kind.CONTROL) {
                        UnavailableControl(e.label, e.reason)
                        continue
                    }
                    if (!controller.quickVisible(m, e)) continue
                    if (flat) DtText(b.moduleName, DtTheme.type.small, DtTheme.colors.textDim, Modifier.alpha(dragFade() ?: 1f).padding(top = sp.s1))
                    SingleControl(c, PanelContext(controller, s, live, ms, m, s.readOnly), e.label, disabled = b.severalInstances)
                }
            }
        }
    }
}

@Composable
private fun QuickHeader(controller: DarkroomController, s: DarkroomState, b: DarkroomController.QuickBlock) {
    val c = DtTheme.colors
    val m = b.instance
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.moduleHeader).background(c.header).padding(top = DtTheme.space.hair),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (b.onOff != null && m != null && m.canSwitch) {
            DtIconButton(
                DtIcon.Power, (if (m.enabled) "Turn off " else "Turn on ") + b.moduleName,
                if (m.enabled) c.accentPower else c.textDisabled,
                enabled = !s.readOnly && !b.severalInstances, keepTint = true,
                onClick = { controller.launch { setEnabledFromHeader(m.key, !m.enabled) } },
                // brief P8d item 6: a generous target, so power and the header's other taps are not confused
                modifier = Modifier.size(DtTheme.sizes.touchLarge).semantics { stateDescription = if (m.enabled) "on" else "off" },
            )
        } else {
            Spacer(Modifier.width(DtTheme.space.page))
        }
        DtText(b.moduleName, DtTheme.type.moduleName, if (m?.enabled == true) c.textStrong else c.textDim, Modifier.weight(1f))
        if (m != null) MaskIndicator(controller, s, m, b.moduleName) // brief P3d
        if (m != null) {
            DtIconButton(DtIcon.Reset, "Reset ${b.moduleName}", c.text, enabled = !s.readOnly && !b.severalInstances,
                onClick = { controller.launch { reset(m.key) } })
            DtIconButton(DtIcon.Presets, "Presets for ${b.moduleName}", c.text, onClick = { controller.setOverlay(Overlay.Presets(m.key)) })
            DtIconButton(DtIcon.Link, "go to the full version of the ${b.moduleName} module", c.text, onClick = { controller.goToModule(m.key) })
        }
    }
}

/** brief P13c-2: the module the walk's "move a slider" stop points at */
internal const val EXPOSURE_OP = "exposure"
