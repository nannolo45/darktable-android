// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import app.dtandroid.ui.theme.DataDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.GroupsSide
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.SIMPLE_KEY
import app.dtandroid.darkroom.key
import app.dtandroid.darkroom.ShapeType
import app.dtandroid.darkroom.simple.GradingRange
import app.dtandroid.darkroom.simple.MixerColour
import app.dtandroid.darkroom.simple.SimpleGroup
import app.dtandroid.darkroom.simple.SimpleInput
import app.dtandroid.darkroom.simple.SimpleLayout
import app.dtandroid.darkroom.simple.SimpleLayoutGroup
import app.dtandroid.darkroom.simple.SimpleLayouts
import app.dtandroid.darkroom.simple.SimpleSlider
import app.dtandroid.darkroom.simple.SimpleSliders
import app.dtandroid.darkroom.simple.SimpleState
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Dt10n
import app.dtandroid.schema.Control
import app.dtandroid.schema.SpektrafilmStocks
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Simplified mode (owner, 13 Dec 2026): Lightroom-style sliders over darktable's modules, laid out as the darkroom
 * workspace lays out the module groups: the groups as tabs above the sliders or as a narrow strip beside them ([strip],
 * settings › look › module layout › "module groups in the darkroom"; the strip on the left or the right as [side] says), each group with its icon and a dot when it has
 * edits; "simplified ▾" where the module layout's name is, opening the module layouts menu.
 */
@Composable
fun SimpleWorkspace(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, strip: Boolean,
                    split: Modifier, modifier: Modifier = Modifier, side: GroupsSide = GroupsSide.LEFT) {
    val inp = controller.simpleInput(s)
    // owner, 13 Dec 2026: the groups and sliders come from the chosen simplified layout
    val prefs by controller.l1.prefs.collectAsState()
    val layout = SimpleLayouts.current(prefs.simpleLayouts, prefs.simpleLayout)
    // a hidden group's tab goes (the film group inside a mask), and its selection falls on the first group
    val shown = SimpleLayouts.shown(layout, inp)
    val sel = s.simpleGroup.takeIf { it in shown } ?: shown.firstOrNull() ?: 0
    Column(modifier) {
        SimpleMaskRow(controller, s, inp, split)
        if (!strip) SimpleTabRow(controller, layout, shown, sel, inp, split.fillMaxWidth().tourAnchor(TourAnchor.DR_SIMPLE_GROUPS))
        SimpleNameRow(controller, s, layout, split)
        val group = layout.groups.getOrNull(sel)
        if (strip) Row(Modifier.weight(1f).fillMaxWidth()) {
            // brief P13b-1: the strip on the side chosen (left as before)
            val right = side == GroupsSide.RIGHT
            if (!right) SimpleStrip(controller, layout, shown, sel, inp, right)
            SimpleSliderList(controller, s, group, inp, live, Modifier.weight(1f))
            if (right) SimpleStrip(controller, layout, shown, sel, inp, right)
        } else SimpleSliderList(controller, s, group, inp, live, Modifier.weight(1f))
    }
}

/** The groups as tabs (as the module group tabs: [DtTabRow] and [TabFace]). */
@Composable
private fun SimpleTabRow(controller: DarkroomController, layout: SimpleLayout, shown: List<Int>, sel: Int, inp: SimpleInput, modifier: Modifier) {
    DtTabRow(shown, sel, { controller.selectSimpleGroup(it) }, DtTheme.sizes.groupTabs, modifier) { i, on ->
        GroupWithDot(layout.groups[i], inp, if (on) DtTheme.colors.textBright else DtTheme.colors.textDim)
    }
}

/** The groups as a narrow strip at the side (as the module groups' strip; [right]: it is on the right). */
@Composable
private fun SimpleStrip(controller: DarkroomController, layout: SimpleLayout, shown: List<Int>, sel: Int, inp: SimpleInput, right: Boolean) {
    val c = DtTheme.colors
    Column(Modifier.width(DtTheme.sizes.groupStrip).fillMaxHeight().tourAnchor(TourAnchor.DR_SIMPLE_GROUPS).background(c.header).verticalScroll(rememberScrollState())) {
        for (i in shown) {
            val g = layout.groups[i]
            val on = i == sel
            Box(
                Modifier.fillMaxWidth().height(DtTheme.sizes.groupStripItem)
                    .background(if (on) c.bg else c.header)
                    .activeTab(on, vertical = true, atEnd = right)
                    .clickable(role = Role.Tab) { controller.selectSimpleGroup(i) },
                contentAlignment = Alignment.Center,
            ) { GroupWithDot(g, inp, if (on) c.textBright else c.textDim) }
        }
    }
}

@Composable
private fun GroupWithDot(g: SimpleLayoutGroup, inp: SimpleInput, col: Color) {
    val edited = SimpleSliders.edited(SimpleLayouts.sliders(g), inp)
    Box {
        TabFace(DtIcon.byKey(g.icon) ?: DtIcon.GroupBasic, AppText.t(SimpleLayouts.tabLabel(g)), "group ${g.name}" + if (edited) ", has edits" else "", col)
        if (edited) Box(
            Modifier.align(Alignment.TopEnd).offset(x = DtTheme.space.s1).size(DtTheme.sizes.labelDot)
                .background(DtTheme.colors.textStrong, CircleShape),
        )
    }
}

/**
 * Owner, 13 Dec 2026 (mockup M2): where the sliders work: chips for the whole photo and each mask, "+ mask" with its
 * kinds, and for a mask "edit mask" (the masks tab on the shapes) and "delete".
 */
@Composable
private fun SimpleMaskRow(controller: DarkroomController, s: DarkroomState, inp: SimpleInput, split: Modifier) {
    val c = DtTheme.colors
    // the pinned masks (the masks tab lists them all and pins them)
    val names = controller.simpleMaskChips(s)
    Column(split.fillMaxWidth().background(c.header)) {
        // owner, 20 Dec 2026: one chip style for the whole photo, each mask and "+ mask", each with its icon so they read
        // as masks and as buttons, evenly spaced, the same space above and below
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SimpleChip(AppText.t("whole photo"), DtIcon.MaskModeUniform, inp.scope == null, onClick = { controller.selectSimpleScope(null) })
            for (n in names) SimpleChip(n, DtIcon.Mask, inp.scope == n, onClick = { controller.selectSimpleScope(n) })
            SimpleChip(AppText.t("mask"), DtIcon.Add, s.simpleNewMask, enabled = !s.readOnly, description = "new mask",
                onClick = { controller.toggleSimpleNewMask() })
        }
        if (s.simpleNewMask) NewSimpleMaskKinds(controller, Modifier.padding(start = DtTheme.space.page, end = DtTheme.space.page, bottom = DtTheme.space.s2))
        val scope = inp.scope
        if (scope != null) Row(
            Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DtText(AppText.t("only inside the mask") + " · " + scope, DtTheme.type.small, c.textMuted, Modifier.weight(1f), maxLines = 1)
            DtTextButton(AppText.t("edit mask"), { controller.launch { simpleEditMask() } }, compact = true)
            DtTextButton(AppText.t("delete"), { controller.launch { simpleDeleteMask() } }, compact = true, enabled = !s.readOnly, destructive = true)
        }
    }
}

/**
 * A chip of simplified mode (the mask chips, the tone mapper choice): a framed rounded button with an optional icon; the
 * chosen one framed and written in the accent colour on the selected background.
 */
@Composable
private fun SimpleChip(label: String, icon: DtIcon?, selected: Boolean, enabled: Boolean = true, description: String? = null, onClick: () -> Unit) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    val ink = when { !enabled -> c.textDisabled; selected -> c.accent; else -> c.text }
    Row(
        Modifier.height(DtTheme.sizes.buttonCompact).clip(shape).background(if (selected) c.selected else c.bg)
            .border(DtTheme.sizes.border, if (selected) c.accent else c.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description ?: label; this.selected = selected }
            .padding(horizontal = DtTheme.space.s2),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) DtIconImage(icon, null, ink, DtTheme.sizes.icon)
        DtText(label, DtTheme.type.label, ink, maxLines = 1)
    }
}

/** The kinds of a new simplified mask: brush, linear and radial gradient, and darktable's object shape when AI is set up. */
@Composable
internal fun NewSimpleMaskKinds(controller: DarkroomController, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        DtTextButton(AppText.t("brush"), { controller.launch { simpleNewMask(ShapeType.BRUSH) } }, compact = true)
        DtTextButton(AppText.t("linear gradient"), { controller.launch { simpleNewMask(ShapeType.GRADIENT) } }, compact = true)
        DtTextButton(AppText.t("radial gradient"), { controller.launch { simpleNewMask(ShapeType.ELLIPSE) } }, compact = true)
        if (controller.masks.objectAvailable()) DtTextButton(AppText.t("object"), { controller.launch { simpleNewMask(null) } }, compact = true)
    }
}

/**
 * Owner, 13 Dec 2026: the masks tab in simplified mode: every simplified mask of the photo, each pinned as a chip above
 * the sliders or not, with its shapes (darktable's mask editor on the instance that holds them), rename and delete;
 * the kinds of a new mask above. Owner, 14 Dec 2026: one compact row per mask that opens on a tap, and a grip to drag
 * the masks into the order the list and the chips show.
 */
@Composable
internal fun SimpleMasksList(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val ro = s.readOnly
    DtText(AppText.t("new mask"), DtTheme.type.label, c.textMuted, Modifier.padding(top = sp.s1))
    if (!ro) NewSimpleMaskKinds(controller, Modifier.padding(vertical = sp.s1))
    val names = controller.simpleMasks(s)
    if (names.isEmpty()) {
        DtText(AppText.t("no masks in this edit yet"), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.s2))
        return
    }
    DtText(AppText.t("pinned masks show as chips above the sliders"), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.s1), maxLines = 2)
    var open by remember { mutableStateOf<String?>(null) }
    val drag = rememberRowDrag()
    for (n in names) {
        val pinned = controller.simpleMaskPinned(s, n)
        val expanded = open == n
        Column(
            Modifier.fillMaxWidth().dragged(drag, n)
                .background(if (drag.held == n || expanded) c.header else c.panel)
                .border(DtTheme.sizes.border, c.border)
        ) {
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch), verticalAlignment = Alignment.CenterVertically) {
                // the grip: drag up or down to move the mask
                DragGrip(drag, n, names, "drag to reorder $n", onStart = { open = null }) { to -> controller.moveSimpleMask(n, to) }
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { open = if (expanded) null else n }
                        .semantics { contentDescription = "mask $n" + if (expanded) ", open" else "" },
                    contentAlignment = Alignment.CenterStart,
                ) { DtText(n, DtTheme.type.body, if (n == s.simpleScope) c.textBright else c.textStrong, maxLines = 1) }
                Box(
                    Modifier.fillMaxHeight().clickable(role = Role.Switch) { controller.toggleSimpleMaskPin(n) }
                        .semantics { contentDescription = if (pinned) "pinned as a chip" else "not pinned" }
                        .padding(horizontal = sp.s2),
                    contentAlignment = Alignment.Center,
                ) { DtText(AppText.t(if (pinned) "pinned" else "pin"), DtTheme.type.small, if (pinned) c.accentTab else c.textMuted) }
                DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.padding(end = sp.s2))
            }
            if (expanded) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = sp.s2, end = sp.s2, bottom = sp.s2),
                horizontalArrangement = Arrangement.spacedBy(sp.s1),
            ) {
                DtTextButton(AppText.t("use"), { controller.selectSimpleScope(n); controller.setView(app.dtandroid.darkroom.BottomView.MODULES) }, compact = true)
                DtTextButton(AppText.t("edit mask"), { controller.launch { simpleEditMask(n) } }, compact = true)
                DtTextButton(AppText.t("rename"), { controller.setOverlay(Overlay.SimpleMaskName(n)) }, compact = true, enabled = !ro)
                DtTextButton(AppText.t("delete"), { controller.launch { simpleDeleteMask(n) } }, compact = true, enabled = !ro, destructive = true)
            }
        }
    }
}

/** "simplified ▾": the module layouts menu, where the module layout's name is in the workspace. */
@Composable
private fun SimpleNameRow(controller: DarkroomController, s: DarkroomState, layout: SimpleLayout, split: Modifier) {
    val c = DtTheme.colors
    Row(
        split.fillMaxWidth().height(DtTheme.sizes.touch).tourAnchor(TourAnchor.DR_LAYOUTS).background(c.bg)
            .clickable(role = Role.Button) { controller.setOverlay(if (s.overlay == Overlay.Layouts) null else Overlay.Layouts) }
            .semantics { contentDescription = "module layouts: " + if (layout.name == SimpleLayouts.BUILTIN_NAME) "simplified" else layout.name }
            .padding(start = DtTheme.space.page, end = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // the built-in layout reads "simplified" as before; a user layout shows its own name
        DtText(if (layout.name == SimpleLayouts.BUILTIN_NAME) AppText.t("simplified") else layout.name, DtTheme.type.label, c.textStrong,
            Modifier.weight(1f, fill = false), maxLines = 1)
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
    }
}

@Composable
private fun SimpleSliderList(controller: DarkroomController, s: DarkroomState, g: SimpleLayoutGroup?, inp: SimpleInput,
                             live: Map<Pair<InstanceKey, Int>, Double>, modifier: Modifier) {
    val c = DtTheme.colors
    Column(modifier.fillMaxHeight().tourAnchor(TourAnchor.DR_SLIDERS).background(c.panel).verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.page)) {
        if (g == null) return@Column
        DtText(AppText.t(g.name), DtTheme.type.body, c.textStrong, Modifier.padding(top = DtTheme.space.s2, bottom = DtTheme.space.s1))
        var colours = false
        var ranges = false
        val all = SimpleLayouts.sliders(g)
        // owner, 20 Dec 2026: the choice of tone mapper above the group's sliders, even when none of them shows yet
        if (all.any { it.group == SimpleGroup.TONE_MAPPER }) { tone = true; ToneMapperChoice(controller, s, inp) }
        for (sl in all.filter { it.shownIf(inp) }) {
            // the colour mixer's colours and colour grading's ranges, above the first slider that needs them
            if (sl.group == SimpleGroup.MIXER && !colours) { colours = true; ColourChoice(controller, s) }
            if (sl.group == SimpleGroup.GRADING && sl.key != "grading_balance" && sl.key != "grading_blending" && !ranges) { ranges = true; RangeChoice(controller, s) }
            SimpleSliderRow(controller, sl, inp, live)
        }
        if (g.sliders.isEmpty()) DtText(AppText.t("no sliders in this group: add them in manage simplified layouts"), DtTheme.type.small, c.textMuted,
            Modifier.padding(vertical = DtTheme.space.s2), maxLines = 3)
        val mods = SimpleLayouts.modules(g)
        if (mods.isNotEmpty()) DtText(AppText.t("darktable") + ": " + mods, DtTheme.type.small, c.textMuted,
            Modifier.padding(top = DtTheme.space.s2, bottom = DtTheme.space.s4), maxLines = 3)
    }
}

/** A slider row: darktable's touch slider ([SliderControl]) on a slider that reads and writes its modules. */
@Composable
private fun SimpleSliderRow(controller: DarkroomController, sl: SimpleSlider, inp: SimpleInput, live: Map<Pair<InstanceKey, Int>, Double>) {
    val c = DtTheme.colors
    // inside a mask a module not made yet reads its defaults switched off: that is the mask's neutral, not "off"
    val v = sl.read(inp).let { if (inp.scope != null && it.state == SimpleState.OFF) it.copy(state = SimpleState.EXACT, note = null) else it }
    val shown = live[SIMPLE_KEY to sl.id] ?: v.value
    // brief P13c-2: the walk's "move a slider" points at the exposure slider (the box adds nothing to the others)
    Box(if (sl.key == EXPOSURE_OP) Modifier.tourAnchor(TourAnchor.DR_EXPOSURE) else Modifier) { SliderControl(
        label = AppText.t(sl.label),
        slider = controlOf(sl, sl.neutralIn(inp)),
        value = shown,
        enabled = v.state != SimpleState.LOCKED,
        onDrag = { controller.simpleDrag(sl, it) },
        onDragEnd = { controller.simpleEndDrag(sl) },
        onReset = { controller.launch { simpleReset(sl) } },
        // owner, 14 Dec 2026: a long press types the value, as on the modules' sliders
        onExact = { if (v.state != SimpleState.LOCKED) controller.setOverlay(Overlay.SimpleNumberEntry(sl.id)) },
    ) }
    val note = v.note
    if (v.state != SimpleState.EXACT && note != null) {
        val word = when (v.state) {
            SimpleState.TUNED -> AppText.t("tuned")
            SimpleState.CUSTOM -> AppText.t("custom")
            SimpleState.OFF -> AppText.t("off")
            SimpleState.LOCKED -> AppText.t("locked")
            SimpleState.EXACT -> ""
        }
        DtText("$word · ${AppText.t(note)}", DtTheme.type.small, c.textMuted, Modifier.padding(bottom = DtTheme.space.s1), maxLines = 2)
    } else if (note != null) {
        DtText(AppText.t(note), DtTheme.type.small, c.textMuted, Modifier.padding(bottom = DtTheme.space.s1))
    }
}

/** The simplified slider as a darktable slider description, so it is drawn and formatted as every other slider. */
internal fun controlOf(sl: SimpleSlider, neutral: Double = sl.neutral): Control.Slider = Control.Slider(
    id = sl.id, label = sl.label, tooltip = null, hiddenByDefault = false, binding = Binding.None,
    softMin = sl.softMin, softMax = sl.softMax, hardMin = sl.softMin, hardMax = sl.softMax, default = neutral,
    step = if (sl.digits == 0) 1.0 else Math.pow(10.0, -sl.digits.toDouble()), digits = sl.digits, factor = 1.0, offset = 0.0,
    format = sl.unit, textDefault = null, integer = false,
)

/**
 * Owner, 20 Dec 2026: which tone mapper makes the picture's tone: none, sigmoid, AgX, filmic rgb or spektrafilm, as
 * chips; choosing one switches it on and the others off (one history step). Below, spektrafilm's film stock while it is
 * the one.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ToneMapperChoice(controller: DarkroomController, s: DarkroomState, inp: SimpleInput) {
    val c = DtTheme.colors
    val on = SimpleSliders.toneMappersOn(inp)
    val current = SimpleSliders.toneMapper(inp)
    val ro = s.readOnly || inp.scope != null
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
    ) {
        SimpleChip(AppText.t("none"), null, selected = on.isEmpty(), enabled = !ro, onClick = { controller.launch { simpleToneMapper(null) } })
        for (op in SimpleSliders.TONE_MAPPERS) {
            if (inp.first(op) == null) continue
            SimpleChip(controller.schema.modules[op]?.name?.let { Dt10n.module(it) } ?: op, null, selected = current == op, enabled = !ro, onClick = { controller.launch { simpleToneMapper(op) } })
        }
    }
    if (current == null && on.size > 1) DtText(AppText.t("two tone mappers are on: choose one"), DtTheme.type.small, c.textMuted,
        Modifier.padding(bottom = DtTheme.space.s1), maxLines = 2)
    if (current == "spektrafilm") FilmStockChoice(controller, s, inp)
}

/**
 * Owner, 13 Dec 2026: spektrafilm's film stock, as its module shows it (the list computed from the parameters and the
 * data pack the app carries); choosing one writes what desktop's _film_changed writes, one history step.
 */
@Composable
private fun FilmStockChoice(controller: DarkroomController, s: DarkroomState, inp: SimpleInput) {
    val m = inp.first("spektrafilm") ?: return
    val film = controller.schema.modules[m.op]?.computed?.values?.filterIsInstance<SpektrafilmStocks.Film>()?.firstOrNull() ?: return
    val p = m.params
    val text = film.current(p)?.let { film.entries(p).getOrNull(it)?.label } ?: ""
    ListControl(AppText.t("film stock"), text, !s.readOnly && !inp.masked(m)) {
        controller.setOverlay(Overlay.ListEntries(m.key, film.controlId))
    }
}

/** The colour mixer's eight colours (the colour equalizer's nodes). */
@Composable
private fun ColourChoice(controller: DarkroomController, s: DarkroomState) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = DtTheme.space.s2),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        for (col in MixerColour.entries) {
            val sel = col == s.simpleColour
            Box(
                Modifier.size(DtTheme.sizes.buttonCompact)
                    .border(DtTheme.sizes.tabIndicator, if (sel) c.textBright else c.panel, CircleShape)
                    .padding(DtTheme.space.s1)
                    .background(DataDraw.rgb(col.r, col.g, col.b), CircleShape)
                    .clickable(role = Role.RadioButton) { controller.selectSimpleColour(col) }
                    .semantics { contentDescription = col.key; selected = sel },
            )
        }
    }
}

/** Colour grading's four ranges, as chips. */
@Composable
private fun RangeChoice(controller: DarkroomController, s: DarkroomState) {
    Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        for (r in GradingRange.entries) {
            DtTab(AppText.t(r.key), r == s.simpleRange, { controller.selectSimpleRange(r) }, Modifier.weight(1f))
        }
    }
}
