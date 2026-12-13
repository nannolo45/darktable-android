// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.dtandroid.darkroom.SpPage
import app.dtandroid.darkroom.simple.GradingRange
import app.dtandroid.darkroom.simple.MixerColour
import app.dtandroid.darkroom.simple.SimpleGroup
import app.dtandroid.darkroom.simple.SimpleInput
import app.dtandroid.darkroom.simple.SimpleSlider
import app.dtandroid.darkroom.simple.SimpleSliders
import app.dtandroid.darkroom.simple.SimpleState
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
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
    Column(modifier) {
        if (!strip) SimpleTabRow(controller, s, inp, split.fillMaxWidth().tourAnchor(TourAnchor.DR_SIMPLE_GROUPS))
        SimpleNameRow(controller, s, split)
        if (strip) Row(Modifier.weight(1f).fillMaxWidth()) {
            // brief P13b-1: the strip on the side chosen (left as before)
            val right = side == GroupsSide.RIGHT
            if (!right) SimpleStrip(controller, s, inp, right)
            SimpleSliderList(controller, s, inp, live, Modifier.weight(1f))
            if (right) SimpleStrip(controller, s, inp, right)
        } else SimpleSliderList(controller, s, inp, live, Modifier.weight(1f))
    }
}

/** The groups as tabs (as the module group tabs: [DtTabRow] and [TabFace]). */
@Composable
private fun SimpleTabRow(controller: DarkroomController, s: DarkroomState, inp: SimpleInput, modifier: Modifier) {
    DtTabRow(SimpleGroup.entries.toList(), s.simpleGroup, { controller.selectSimpleGroup(it) }, DtTheme.sizes.groupTabs, modifier) { g, sel ->
        GroupWithDot(g, inp, if (sel) DtTheme.colors.textBright else DtTheme.colors.textDim)
    }
}

/** The groups as a narrow strip at the side (as the module groups' strip; [right]: it is on the right). */
@Composable
private fun SimpleStrip(controller: DarkroomController, s: DarkroomState, inp: SimpleInput, right: Boolean) {
    val c = DtTheme.colors
    Column(Modifier.width(DtTheme.sizes.groupStrip).fillMaxHeight().tourAnchor(TourAnchor.DR_SIMPLE_GROUPS).background(c.header).verticalScroll(rememberScrollState())) {
        for (g in SimpleGroup.entries) {
            val sel = g == s.simpleGroup
            Box(
                Modifier.fillMaxWidth().height(DtTheme.sizes.groupStripItem)
                    .background(if (sel) c.bg else c.header)
                    .activeTab(sel, vertical = true, atEnd = right)
                    .clickable(role = Role.Tab) { controller.selectSimpleGroup(g) },
                contentAlignment = Alignment.Center,
            ) { GroupWithDot(g, inp, if (sel) c.textBright else c.textDim) }
        }
    }
}

@Composable
private fun GroupWithDot(g: SimpleGroup, inp: SimpleInput, col: Color) {
    val edited = SimpleSliders.edited(g, inp)
    Box {
        TabFace(DtIcon.byKey(g.icon) ?: DtIcon.GroupBasic, AppText.t(g.short), "group ${g.label}" + if (edited) ", has edits" else "", col)
        if (edited) Box(
            Modifier.align(Alignment.TopEnd).offset(x = DtTheme.space.s1).size(DtTheme.sizes.labelDot)
                .background(DtTheme.colors.textStrong, CircleShape),
        )
    }
}

/** "simplified ▾": the module layouts menu, where the module layout's name is in the workspace. */
@Composable
private fun SimpleNameRow(controller: DarkroomController, s: DarkroomState, split: Modifier) {
    val c = DtTheme.colors
    Row(
        split.fillMaxWidth().height(DtTheme.sizes.touch).tourAnchor(TourAnchor.DR_LAYOUTS).background(c.bg)
            .clickable(role = Role.Button) { controller.setOverlay(if (s.overlay == Overlay.Layouts) null else Overlay.Layouts) }
            .semantics { contentDescription = "module layouts: simplified" }
            .padding(start = DtTheme.space.page, end = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(AppText.t("simplified"), DtTheme.type.label, c.textStrong)
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
    }
}

@Composable
private fun SimpleSliderList(controller: DarkroomController, s: DarkroomState, inp: SimpleInput,
                             live: Map<Pair<InstanceKey, Int>, Double>, modifier: Modifier) {
    val c = DtTheme.colors
    val g = s.simpleGroup
    Column(modifier.fillMaxHeight().tourAnchor(TourAnchor.DR_SLIDERS).background(c.panel).verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.page)) {
        DtText(AppText.t(g.label), DtTheme.type.body, c.textStrong, Modifier.padding(top = DtTheme.space.s2, bottom = DtTheme.space.s1))
        if (g == SimpleGroup.MIXER) ColourChoice(controller, s)
        if (g == SimpleGroup.GRADING) RangeChoice(controller, s)
        for (sl in SimpleSliders.of(g)) SimpleSliderRow(controller, sl, inp, live)
        DtText(AppText.t("darktable") + ": " + g.modules, DtTheme.type.small, c.textMuted,
            Modifier.padding(top = DtTheme.space.s2, bottom = DtTheme.space.s2), maxLines = 3)
        SaveAsStyle(controller, s)
    }
}

/**
 * "save as style…" (owner, 13 Dec 2026): the edit as a darktable style, through desktop's "create new style" dialog
 * (the styles sheet's page), so it lists the history items the sliders wrote and the style works in full mode and on
 * desktop. The result note ("style named … successfully created") shows under the button.
 */
@Composable
private fun SaveAsStyle(controller: DarkroomController, s: DarkroomState) {
    val sp by controller.stylesPresets.state.collectAsState()
    DtTextButton(AppText.t("save as style…"), {
        controller.launch { stylesPresets.loadStyles(); stylesPresets.setPage(SpPage.StyleCreate) }
    }, Modifier.fillMaxWidth(), enabled = s.info != null, compact = true)
    val note = sp.note
    if (note != null && sp.page == null) {
        DtText(note, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(top = DtTheme.space.s1), maxLines = 3)
    }
    Spacer(Modifier.height(DtTheme.space.s4))
}

/** A slider row: darktable's touch slider ([SliderControl]) on a slider that reads and writes its modules. */
@Composable
private fun SimpleSliderRow(controller: DarkroomController, sl: SimpleSlider, inp: SimpleInput, live: Map<Pair<InstanceKey, Int>, Double>) {
    val c = DtTheme.colors
    val v = sl.read(inp)
    val shown = live[SIMPLE_KEY to sl.id] ?: v.value
    SliderControl(
        label = AppText.t(sl.label),
        slider = controlOf(sl),
        value = shown,
        enabled = v.state != SimpleState.LOCKED,
        onDrag = { controller.simpleDrag(sl, it) },
        onDragEnd = { controller.simpleEndDrag(sl) },
        onReset = { controller.launch { simpleSet(sl, sl.neutral) } },
        onExact = {},
    )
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
private fun controlOf(sl: SimpleSlider): Control.Slider = Control.Slider(
    id = sl.id, label = sl.label, tooltip = null, hiddenByDefault = false, binding = Binding.None,
    softMin = sl.softMin, softMax = sl.softMax, hardMin = sl.softMin, hardMax = sl.softMax, default = sl.neutral,
    step = if (sl.digits == 0) 1.0 else Math.pow(10.0, -sl.digits.toDouble()), digits = sl.digits, factor = 1.0, offset = 0.0,
    format = sl.unit, textDefault = null, integer = false,
)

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
