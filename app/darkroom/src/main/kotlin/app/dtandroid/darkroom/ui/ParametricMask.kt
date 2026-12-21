// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.ChannelSpec
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.ParamChannels
import app.dtandroid.darkroom.ParamElement
import app.dtandroid.darkroom.ParamSheet
import app.dtandroid.darkroom.ParametricMasks
import app.dtandroid.darkroom.RangeMath
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P3d stage 2b: the parametric section of the masks tab (manual: masks, parametric). Channel buttons per blend
 * colour space; a row per active channel with the input range (four markers), the output range behind a toggle,
 * invert, boost factor (scene channels), a picker on the photo and remove. No early return or `continue` in the
 * composables below (stage 1 crash: a skipped group handed a remembered lambda to the wrong call site).
 */

@Composable
fun ParametricSection(controller: DarkroomController, s: DarkroomState, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val pm = controller.parametric
    val p by pm.state.collectAsState()
    val b = p.blend
    SheetSection("parametric elements")
    if (b != null) {
        ListControl("colour space", ParamChannels.spaceLabel(p.space) + if (b.colorspace == "default") " (module's)" else "", enabled = !ro) {
            pm.openSheet(ParamSheet.Space)
        }
        val specs = ParamChannels.of(p.space)
        if (specs.isEmpty()) {
            DtText("parametric masks are not offered in this colour space", DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.s2), maxLines = 3)
        }
        for (rowSpecs in specs.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(vertical = sp.hair), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                for (spec in rowSpecs) {
                    val n = p.elements.count { it.base == spec.base }
                    ChannelButton(spec.label, n > 0, !ro, Modifier.weight(1f)) { controller.launch { pm.addChannel(spec) } }
                }
                for (i in rowSpecs.size until 4) Spacer(Modifier.weight(1f))
            }
        }
        for (el in p.elements) {
            key(el.id) { ChannelRow(controller, s, el, ro) }
        }
    }
    p.note?.let { DtText(it, DtTheme.type.small, c.textStrong, Modifier.padding(vertical = sp.s1), maxLines = 3) }
}

@Composable
internal fun ChannelButton(label: String, on: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    var m = modifier.height(DtTheme.sizes.button).clip(shape).background(if (on) c.selected else c.raised)
    if (on) m = m.border(DtTheme.sizes.border, c.accent, shape)
    Box(
        m.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "add channel $label"; stateDescription = if (on) "in use" else "not in use" },
        contentAlignment = Alignment.Center,
    ) {
        DtText(label, DtTheme.type.label, if (!enabled) c.textDisabled else if (on) c.textBright else c.textStrong)
    }
}

@Composable
internal fun ChannelRow(controller: DarkroomController, s: DarkroomState, el: ParamElement, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val pm = controller.parametric
    val label = ParamChannels.of(el.space).firstOrNull { it.base == el.base }?.label ?: el.base
    Column(Modifier.fillMaxWidth().padding(top = sp.s2)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DtText(label, DtTheme.type.label, c.textStrong, Modifier.weight(1f))
            if (el.whole) {
                Box(Modifier.semantics { contentDescription = "$label: the whole range, this restricts nothing" }, contentAlignment = Alignment.Center) {
                    DtIconImage(DtIcon.Warning, null, c.textMuted, DtTheme.sizes.icon)
                }
            }
            DtTextButton(stringResource(R.string.btn_output_range), { controller.launch { pm.setShowOutput(el.id, !el.showOutput) } }, selected = el.showOutput, enabled = !ro, compact = true)
            DtIconButton(DtIcon.Invert, "invert channel $label", if (el.inverse) c.textBright else c.textMuted, enabled = !ro,
                onClick = { controller.launch { pm.setInvert(el.id, !el.inverse) } })
            DtIconButton(DtIcon.Remove, "remove channel $label", c.text, enabled = !ro,
                onClick = { controller.launch { pm.removeChannel(el.id) } })
        }
        SliderLine(controller, s, el, false, "$label input range", ro)
        if (el.showOutput) SliderLine(controller, s, el, true, "$label output range", ro)
        if (!el.showOutput && !RangeMath.isFull(el.outRange)) {
            DtText("an output range is set and still applies", DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.hair), maxLines = 2)
        }
        if (el.boostSupported) BoostSlider(label, el.id, el.boost, !ro) { controller.launch { pm.setBoost(el.id, it) } }
    }
}

@Composable
private fun SliderLine(controller: DarkroomController, s: DarkroomState, el: ParamElement, output: Boolean, description: String, ro: Boolean) {
    val c = DtTheme.colors
    val pm = controller.parametric
    val keyOf = pm.state.value.key
    val id = pm.pickerId(el.id, output)
    val armed = keyOf != null && controller.pickerArmed(s, keyOf, id)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RangeSlider4(if (output) el.outRange else el.inRange, !ro, description, { r -> controller.launch { pm.setRange(el.id, output, r) } }, Modifier.weight(1f))
        DtIconButton(DtIcon.ColorPicker, "pick the range of $description from the photo", if (armed) c.accent else c.text, enabled = !ro && keyOf != null,
            onClick = { if (keyOf != null) controller.launch { controller.togglePicker(keyOf, id) } })
    }
}

@Composable
private fun BoostSlider(label: String, id: Int, value: Double, enabled: Boolean, onSet: (Double) -> Unit) {
    val slider = Control.Slider(
        id = 2, label = "boost factor $label", tooltip = null, hiddenByDefault = false, binding = Binding.Param("mask.boost"),
        softMin = 0.0, softMax = 18.0, hardMin = 0.0, hardMax = 18.0, default = 0.0, step = 0.1,
        digits = 1, factor = 1.0, offset = 0.0, format = " EV", textDefault = null, integer = false,
    )
    var moving by remember(id) { mutableStateOf<Double?>(null) }
    SliderControl(slider.label ?: "", slider, moving ?: value, enabled,
        onDrag = { moving = it }, onDragEnd = { moving?.let(onSet); moving = null }, onReset = { onSet(0.0) }, onExact = {})
}

/** The sheets of the parametric section: colour space, its confirmation, feathering guide. */
@Composable
fun BoxScope.ParametricOverlays(controller: DarkroomController, s: DarkroomState, tablet: Boolean) {
    val pm = controller.parametric
    val p by pm.state.collectAsState()
    val sheet = p.sheet
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    val close = { pm.openSheet(null) }
    val ro = s.readOnly
    when (sheet) {
        ParamSheet.Space -> Sheet("blend colour space", close, maxW) {
            for (cs in listOf("default", "lab", "rgb_display", "rgb_scene")) {
                SheetItem(if (cs == "default") stringResource(R.string.btn_module_s_default) else ParamChannels.spaceLabel(cs), !ro, selected = cs == p.blend?.colorspace) {
                    pm.askSpace(cs)
                }
            }
        }
        is ParamSheet.ConfirmSpace -> Sheet("change the colour space? the parametric elements are removed", close, maxW) {
            SheetItem(stringResource(R.string.common_change), !ro) { controller.launch { pm.confirmSpace() } }
            SheetItem(stringResource(R.string.common_cancel), true, onClick = close)
        }
        ParamSheet.Guide -> Sheet("feathering guide", close, maxW) {
            for ((k, label) in ParametricMasks.GUIDES) SheetItem(label, !ro, selected = k == p.guide) { controller.launch { pm.setGuide(k) } }
        }
        null -> {}
    }
}
