// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.FlipAuto
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.PanelMemory
import app.dtandroid.darkroom.ui.graph.BandEditor
import app.dtandroid.darkroom.ui.graph.BandHost
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import app.dtandroid.schema.Binding
import app.dtandroid.schema.ComputedList
import app.dtandroid.schema.ComputedToggle
import app.dtandroid.darkroom.ui.graph.CurveEditorHost
import app.dtandroid.schema.Control
import app.dtandroid.schema.ModuleSchema
import app.dtandroid.schema.ParamRuleInputs
import app.dtandroid.schema.Rules
import app.dtandroid.schema.ValueFormat
import app.dtandroid.schema.settingBool
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import app.dtandroid.ui.theme.SliderGradient

/** What the generated controls need from the screen. */
class PanelContext(
    val controller: DarkroomController,
    val state: DarkroomState,
    val live: Map<Pair<InstanceKey, Int>, Double>,
    val module: ModuleSchema,
    val instance: ModuleInstance,
    val readOnly: Boolean,
) {
    val key = InstanceKey(instance.op, instance.priority)
    val inputs = ParamRuleInputs(module, instance.params) { k -> controller.settingValue(state, instance.op, k) }
}

/**
 * The body of an expanded module, generated from the control schema
 * (ui-spec.md sections 2 and 3). Modules without generated controls show a
 * one-line note.
 */
@Composable
fun ModulePanel(ctx: PanelContext, modifier: Modifier = Modifier) {
    val sp = DtTheme.space
    // brief PUI3a: in the l1 layout the panel's colour fades while a slider is dragged
    val fade = dragFade()
    val bg = DtTheme.colors.panel.let { if (fade == null) it else it.copy(alpha = it.alpha * fade) }
    Column(
        modifier.fillMaxWidth().background(bg)
            .padding(start = sp.page, end = sp.page, top = sp.s1, bottom = sp.s2),
    ) {
        if (ctx.module.op == app.dtandroid.darkroom.RETOUCH_OP) {
            // brief P3m: retouch's and the colour look up table's editors are hand-built, inside the module as desktop
            RetouchPanel(ctx)
        } else if (ctx.module.op == app.dtandroid.darkroom.LIQUIFY_OP) {
            // brief P6i: liquify's tools and the selected node (its parameters are the nodes drawn on the photo)
            LiquifyPanel(ctx)
        } else if (ctx.module.op == app.dtandroid.darkroom.LUT_OP) {
            LutPanel(ctx)
        } else if (ctx.module.op == app.dtandroid.darkroom.LUT3D_OP) {
            // brief P6b: the file row (desktop's file button and list) is hand-built over the phone's LUT folder;
            // the schema's row (control 0: button and file list) is left out, the other controls stay generated
            Lut3dFileRow(ctx)
            Controls(ctx.module.controls.filter { it.id != 0 }, ctx)
        } else if (ctx.module.op == app.dtandroid.darkroom.RASTERFILE_OP) {
            // darktable 5.8: external raster masks' file row (import into the .dtdata sidecar, vectorize) under the mode
            Controls(ctx.module.controls, ctx)
            RasterFileRow(ctx)
        } else if (ctx.controller.icc.handles(ctx.module.op) && ctx.module.editableCount > 0) {
            // brief X7: the user's ICC files under the generated controls
            Controls(ctx.module.controls, ctx)
            IccFilesRow(ctx)
        } else if (ctx.module.op == app.dtandroid.darkroom.ASHIFT_OP && ctx.module.editableCount > 0) {
            // brief P3n: structure and fit first (approved mockup), then the module's generated controls
            if (!ctx.readOnly) PerspectivePanel(ctx)
            Controls(ctx.module.controls, ctx)
        } else if (ctx.module.editableCount == 0) {
            DtText(
                "The editor for this module is not available yet. It still renders and can be switched.",
                DtTheme.type.label, DtTheme.colors.textMuted, Modifier.padding(vertical = sp.s2), maxLines = 3,
            )
        } else {
            Controls(ctx.module.controls, ctx)
        }
    }
}

@Composable
private fun Controls(controls: List<Control>, ctx: PanelContext) {
    for ((i, c) in controls.withIndex()) {
        // brief P3e-b: what the band editor replaces (its notebook, colour zones' own lists) is not built here
        if (!Rules.isVisible(ctx.module, c, ctx.inputs) || BandHost.hides(ctx.module, c)) continue
        // P12c: spektrafilm's section heading with desktop's "reset only this section" button
        if (c is Control.Group && SectionReset.isHeading(c, ctx)) {
            SectionReset.Heading(c, SectionReset.following(controls, i), ctx)
            continue
        }
        ControlView(c, ctx)
        // brief P2j: a control that waits for a later tool says so in one line (brief P6f: not under a slider the app now drives)
        // (brief P6h: nor under the colour checker's hand-built section)
        val handBuilt = ctx.module.op == app.dtandroid.darkroom.CHANNELMIXERRGB_OP && app.dtandroid.darkroom.CheckerNodes.handles(c.id)
        if (!handBuilt && !app.dtandroid.darkroom.ui.graph.GraphViews.isScaleSlider(ctx.module.op, c)) ctx.module.notes[c.id]?.let { ControlNote(it) }
    }
}

@Composable
private fun ControlView(c: Control, ctx: PanelContext) {
    // brief P6d: lens correction's camera, lens and value rows are hand-built (desktop's menus and editable lists)
    if (ctx.module.op == app.dtandroid.darkroom.LENS_OP && app.dtandroid.darkroom.LensNodes.handles(c.id)) {
        LensRows(c.id, ctx)
        return
    }
    // brief P6h: color calibration's colour checker section (chart, optimize for, patch scale, its buttons and report)
    if (ctx.module.op == app.dtandroid.darkroom.CHANNELMIXERRGB_OP && app.dtandroid.darkroom.CheckerNodes.handles(c.id)) {
        CheckerRows(c.id, ctx)
        return
    }
    // brief P6e: framing's colour rows, watermark's marker/text/font/colour grid and its alignment are hand-built
    if (app.dtandroid.darkroom.FramingWatermarkNodes.handles(ctx.module.op, c.id)) {
        FramingWatermarkRows(c.id, ctx)
        return
    }
    // brief DT58-composite: composite's overlay photo area and its alignment are hand-built
    if (app.dtandroid.darkroom.CompositeNodes.handles(ctx.module.op, c.id)) {
        CompositeRows(c.id, ctx)
        return
    }
    // brief P6f: tone curve's and base curve's "scale for graph", a display zoom of the curve graph (no parameter)
    if (c is Control.Slider && app.dtandroid.darkroom.ui.graph.GraphViews.isScaleSlider(ctx.module.op, c)) {
        app.dtandroid.darkroom.ui.graph.GraphScaleSlider(c, ctx)
        return
    }
    when (c) {
        // containers: their children fade one by one (the dragged slider may be one of them)
        is Control.Stack, is Control.Page, is Control.Group, is Control.Collapsible, is Control.Tabs -> ControlBody(c, ctx)
        else -> Fading(ctx, c.id) { ControlBody(c, ctx) }
    }
}

/** Brief PUI3a: in the l1 layout every control but the dragged slider fades while a slider is dragged. */
@Composable
private fun Fading(ctx: PanelContext, controlId: Int, content: @Composable () -> Unit) {
    val f = dragFade { it.key == ctx.key && it.controlId == controlId }
    if (f == null) content() else Box(Modifier.alpha(f)) { content() }
}

@Composable
private fun ControlBody(c: Control, ctx: PanelContext) {
    val sensitive = Rules.isSensitive(ctx.module, c, ctx.inputs)
    when (c) {
        is Control.Slider -> GeneratedSlider(c, ctx, sensitive)
        is Control.ComboBox -> GeneratedList(c, ctx, sensitive)
        is Control.Toggle -> GeneratedToggle(c, ctx, sensitive)
        is Control.Section -> SectionLabel(c.label ?: "")
        is Control.Collapsible -> Collapsible(c, ctx)
        is Control.Tabs -> TabsBlock(c, ctx)
        is Control.Stack -> if (BandHost.pagesFollowTabs(ctx.module.op)) {
            // brief P3e-b: colour equalizer's sliders of the tab the graph shows
            val page = c.pages.getOrNull(ctx.controller.tabPage(ctx.state, ctx.key, BandHost.tabsId(ctx.module) ?: -1))
            if (page != null) for (child in page.children) ControlView(child, ctx)
        } else if (c.id in ctx.module.rawPages) {
            // brief P6g: the page desktop's reload_defaults shows for this image (raw denoise: raw or not)
            val isRaw = ctx.state.info?.imageClass?.let { it != app.dtandroid.engine.api.ImageClass.NONRAW } ?: true
            val want = ctx.module.rawPages.getValue(c.id).page(isRaw)
            Controls(c.pages.filter { it.id == want }, ctx)
        } else Controls(c.pages, ctx)
        is Control.Page -> Controls(c.children, ctx)
        is Control.Group -> if (WhiteBalanceButtons.isRow(c, ctx)) WhiteBalanceButtons.Row(c, ctx) else Controls(c.children, ctx)
        // P12d: the label desktop puts beside a "display mask" button; the button carries the same words here
        is Control.Label -> if (!c.label.isNullOrBlank() && !ModuleViews.isButtonLabel(ctx.module.op, c.id)) {
            DtText(c.label!!.trim(), DtTheme.type.subheading, DtTheme.colors.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 3)
        }
        is Control.ButtonRow -> ButtonRowView(c, ctx)
        // brief P3c: a picker button that stands alone (white balance's "from image area", levels' black, gray, white)
        is Control.Unsupported -> when {
            // P12d: a module's own "display mask" button (tone equalizer, saturation curve, filmic, color zones)
            ModuleViews.button(ctx.module.op, c.id) != null -> ModuleViews.Toggle(c, ctx)
            c.id in ctx.module.pickerMarks -> PickerButtonRow(c, ctx)
            // 5.8 parity: colour harmonizer's "vectorscope two-way sync" and "import" (set from vectorscope)
            ctx.module.actionButtons[c.id]?.choices?.firstOrNull()?.action == app.dtandroid.darkroom.HARMONIZER_FROM_SCOPE -> HarmonizerVectorscope(c, ctx)
            // brief P6a: a desktop button the engine does (rgb levels' "auto", AgX's buttons)
            c.id in ctx.module.actionButtons -> ActionButtonRow(c, ctx)
            // brief P3e-b: the band editor stands in for desktop's graph of contrast equalizer, colour zones and colour equalizer
            c.id == BandHost.graphId(ctx.module) -> BandEditor(ctx)
            // brief P3e: the graph of the curve modules, levels and the tone equalizer; other buttons and graphs: later packages
            // brief X7: color correction's split-toning grid and monochrome's filter graph
            c.kind == "graph" && app.dtandroid.darkroom.ColorPads.handles(ctx.module.op) -> ColorPad(ctx)
            // brief X7: AgX's read-only curve
            c.kind == "graph" && ctx.module.op == app.dtandroid.darkroom.ui.graph.AGX_OP -> app.dtandroid.darkroom.ui.graph.AgxGraph(ctx)
            // darktable 5.8 parity: color mapping's source and target cluster strips
            c.kind == "graph" && ctx.module.op == app.dtandroid.darkroom.ui.graph.COLORMAPPING_OP -> app.dtandroid.darkroom.ui.graph.ColorMappingGraph(ctx, c.id)
            // 5.8 parity: filmic rgb's read-only curve ("look only" view)
            c.kind == "graph" && ctx.module.op == app.dtandroid.darkroom.ui.graph.FILMIC_OP -> app.dtandroid.darkroom.ui.graph.FilmicGraph(ctx)
            c.kind == "graph" -> CurveEditorHost(c, ctx)
            else -> {}
        }
    }
}

/**
 * One slider, list or switch on its own, as the quick access panel shows it: with
 * darktable's widget name as label; [disabled] greys it out (several instances, read-only).
 */
@Composable
fun SingleControl(c: Control, ctx: PanelContext, label: String, disabled: Boolean) {
    val sensitive = !disabled && Rules.isSensitive(ctx.module, c, ctx.inputs)
    Fading(ctx, c.id) {
        when (c) {
            is Control.Slider -> GeneratedSlider(c, ctx, sensitive, label)
            is Control.ComboBox -> GeneratedList(c, ctx, sensitive, label)
            is Control.Toggle -> GeneratedToggle(c, ctx, sensitive, label)
            else -> UnavailableControl(label, null)
        }
    }
}

/** One short line under a control that cannot be used yet, saying what it waits for (brief P2j). */
@Composable
fun ControlNote(text: String) {
    DtText(text, DtTheme.type.small, DtTheme.colors.textDisabled, Modifier.padding(bottom = DtTheme.space.s1), maxLines = 2)
}

/** A quick access entry the app cannot use yet: its name, greyed out, and why. */
@Composable
fun UnavailableControl(label: String, reason: String?) {
    Column(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow).padding(vertical = DtTheme.space.s1), verticalArrangement = Arrangement.Center) {
        DtText(label, DtTheme.type.label, DtTheme.colors.textDisabled)
        if (reason != null) DtText(reason, DtTheme.type.small, DtTheme.colors.textDisabled, maxLines = 2)
    }
}

// ----------------------------------------------------------------------- slider

/** A generated slider bound to the schema's parameter (or action). */
@Composable
private fun GeneratedSlider(c0: Control.Slider, ctx: PanelContext, sensitive: Boolean, label: String? = null) {
    // brief P6a: limits and default the engine gives per state (white balance's fine tuning: the preset's tunings)
    val c = ctx.controller.withActionRange(ctx.state, ctx.key, c0)
    val value = ctx.controller.sliderValue(ctx.state, ctx.key, c, ctx.live) ?: c.default
    // brief P3c deliverable 5: a value the engine gives only in some states (white balance's fine tuning)
    val present = (c.binding as? Binding.Action)?.needs?.let { n ->
        ctx.state.actionValues[ctx.key]?.get(n).let { it != null && it !is kotlinx.serialization.json.JsonNull }
    } ?: true
    // brief P6a: desktop hides such a slider while it has no value (white balance's finetune)
    if (!present && (c.binding as? Binding.Action)?.hide == true) return
    val enabled = sensitive && !ctx.readOnly && c.binding !is Binding.None && present
    // brief P3c: a slider with desktop's picker quad gets the picker button at its right, as on desktop
    if (c.id in ctx.module.pickerMarks && label == null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GeneratedSliderBody(c, ctx, enabled, value, label) }
            PickerButton(ctx, c.id, sensitive)
        }
        return
    }
    // P12d: a slider with desktop's "display mask" quad (highlights, demosaic, color balance rgb), at its right
    if (ModuleViews.quad(ctx.module.op, c.id) != null && label == null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GeneratedSliderBody(c, ctx, enabled, value, label) }
            ModuleViews.QuadButton(c, ctx, sensitive)
        }
        return
    }
    // brief P9c: a slider with a quad button the engine does (the tone equalizer's "auto-adjust" wands), at its right
    val quad = ctx.module.actionButtons[c.id]?.takeIf { it.quad }
    if (quad != null && label == null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { GeneratedSliderBody(c, ctx, enabled, value, label) }
            DtIconButton(DtIcon.Wand, quad.label, DtTheme.colors.text,
                onClick = { ctx.controller.launch { pressActionButton(ctx.key, c.id) } },
                enabled = sensitive && !ctx.readOnly)
        }
        return
    }
    GeneratedSliderBody(c, ctx, enabled, value, label)
}

@Composable
private fun GeneratedSliderBody(c: Control.Slider, ctx: PanelContext, enabled: Boolean, value: Double, label: String?) {
    // brief PUI3a: the l1 layout watches drags (null elsewhere)
    val watch = LocalSliderDrag.current
    SliderControl(
        label = label ?: c.label ?: "",
        slider = c,
        value = value,
        enabled = enabled,
        onDrag = { v ->
            ctx.controller.drag(ctx.key, c.id, c.binding, v, c.integer)
            watch?.moved(SliderDrag(ctx.key, c.id, fullName(ctx.instance), label ?: c.label ?: "", ValueFormat.text(c, v)))
        },
        onDragEnd = {
            ctx.controller.endDrag(ctx.key, c.id, c.binding, c.integer)
            watch?.ended()
        },
        onReset = { ctx.controller.launch { setSlider(ctx.key, c.binding, c.default, c.integer, c.id) } },
        onExact = { ctx.controller.setOverlay(Overlay.NumberEntry(ctx.key, c.id)) },
    )
}

/**
 * darktable's bauhaus slider for touch: label left, value right, a track with
 * a lighter fill from the left and a small marker under the value. The whole
 * row is the touch target. A horizontal drag moves the value through the soft
 * range; a long press opens exact entry; a double tap on the label or on the
 * bar (the track with its marker) resets to the default, as a double click
 * does on desktop (brief P3a); a double tap anywhere else on the row (the
 * value) opens exact entry.
 */
@Composable
fun SliderControl(
    label: String,
    slider: Control.Slider,
    value: Double,
    enabled: Boolean,
    onDrag: (Double) -> Unit,
    onDragEnd: () -> Unit,
    onReset: () -> Unit,
    onExact: () -> Unit,
) {
    val c = DtTheme.colors
    val z = DtTheme.sizes
    var width by remember { mutableIntStateOf(1) }
    val current by rememberUpdatedState(value)
    var dragStart by remember { mutableFloatStateOf(0f) }
    var dragDx by remember { mutableFloatStateOf(0f) }
    val fraction = ValueFormat.fraction(slider, value)
    val text = ValueFormat.text(slider, value)
    val textColor = if (enabled) c.text else c.textDisabled
    var rowModifier = Modifier.fillMaxWidth().height(z.sliderRow).onSizeChanged { width = it.width.coerceAtLeast(1) }
        .semantics { contentDescription = label; stateDescription = text }
    if (enabled) {
        rowModifier = rowModifier
            .pointerInput(slider.id) {
                detectHorizontalDragGestures(
                    onDragStart = { dragStart = ValueFormat.fraction(slider, current); dragDx = 0f },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd,
                ) { change, dx ->
                    change.consume()
                    dragDx += dx
                    onDrag(ValueFormat.valueAt(slider, dragStart + dragDx / width))
                }
            }
            .pointerInput(slider.id) {
                detectTapGestures(onDoubleTap = { onExact() }, onLongPress = { onExact() })
            }
    }
    Column(rowModifier, verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            var labelModifier = Modifier.weight(1f)
            if (enabled) labelModifier = labelModifier.pointerInput(slider.id) {
                detectTapGestures(onDoubleTap = { onReset() }, onLongPress = { onExact() })
            }
            DtText(label, DtTheme.type.label, textColor, labelModifier)
            DtText(text, DtTheme.type.value, textColor, Modifier.padding(start = DtTheme.space.s2))
        }
        // brief P3a deliverable 5: the bar resets on a double tap (desktop: double click on the slider); its long
        // press stays exact entry. Its touch area is the bar and the gap above it, from under the label row.
        var barModifier = Modifier.fillMaxWidth()
        if (enabled) barModifier = barModifier.pointerInput(slider.id) {
            detectTapGestures(onDoubleTap = { onReset() }, onLongPress = { onExact() })
        }
        Column(barModifier.semantics { contentDescription = "$label bar" }) {
        Spacer(Modifier.height(DtTheme.space.s2))
        val round = DtTheme.shapes.sliderThumbRound
        val thumb = z.sliderThumbRound
        // brief PUI2a: `round` draws a circle in the accent colour on the track; the bar's height grows to hold it
        val barHeight = if (round) maxOf(thumb, z.sliderTrack) else z.sliderTrack + z.sliderMarkerHeight
        val trackY = if (round) (barHeight - z.sliderTrack) / 2 else DtTheme.space.none
        BoxWithConstraints(Modifier.fillMaxWidth().height(barHeight)) {
            // P1c: a slider with colour stops shows them in its track, as desktop's
            // _draw_baseline (bauhaus.c) does: the gradient over the track's colour, the fill only
            // for sliders with desktop's fill feedback, brightening ("screen") so the colours stay
            val gradientAlpha = DtTheme.alpha.sliderGradient
            val gradient = remember(slider, width, gradientAlpha) {
                SliderGradient.brush(
                    slider.gradient.map { SliderGradient.Stop(it.position, it.red, it.green, it.blue) },
                    slider.softMin, slider.softMax, slider.hardMin, slider.hardMax, width.toFloat(),
                    gradientAlpha,
                )
            }
            Box(Modifier.offset(y = trackY).fillMaxWidth().height(z.sliderTrack).background(c.sliderTrack)) {
                if (gradient != null) {
                    Box(Modifier.fillMaxWidth().height(z.sliderTrack).background(gradient))
                    if (slider.fillFeedback) {
                        Box(
                            Modifier.fillMaxWidth(fraction).height(z.sliderTrack).drawBehind {
                                drawRect(if (enabled) c.sliderFill else c.header, blendMode = BlendMode.Screen)
                            },
                        )
                    }
                } else if (DtTheme.shapes.sliderRamp && enabled) {
                    // brief P12c: the grade skin fills a plain slider with the grade ramp laid across the whole track
                    val ramp = DtTheme.colors.grade
                    Box(Modifier.fillMaxWidth(fraction).height(z.sliderTrack).drawBehind {
                        drawRect(Brush.horizontalGradient(ramp, startX = 0f, endX = maxOf(1f, size.width / maxOf(fraction, 0.001f))))
                    })
                } else {
                    Box(Modifier.fillMaxWidth(fraction).height(z.sliderTrack).background(if (enabled) c.sliderFill else c.header))
                }
            }
            if (round) {
                Box(
                    Modifier.offset(x = maxWidth * fraction - thumb / 2).size(thumb)
                        .background(if (enabled) c.accent else c.header, CircleShape),
                )
            } else DtIconImage(
                DtIcon.SliderMarker, null, textColor, z.sliderMarkerWidth,
                Modifier.offset(x = maxWidth * fraction - z.sliderMarkerWidth / 2, y = z.sliderTrack)
                    .size(z.sliderMarkerWidth, z.sliderMarkerHeight),
            )
        }
        }
    }
}

// ----------------------------------------------------------------------- list and switch

@Composable
private fun GeneratedList(c: Control.ComboBox, ctx: PanelContext, sensitive: Boolean, label: String? = null) {
    // brief P2f: crop's aspect list (override): the entry from ratio_d / ratio_n, and desktop's flip button
    val aspect = ctx.module.aspect?.takeIf { c.binding == Binding.Aspect && it.controlId == c.id }
    if (aspect != null) {
        val p = ctx.instance.params
        fun int(n: String) = (p.paramAt(n) as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: -1
        // brief P3a: with the crop tool open, the ratio chosen in the tool (written when the tool is left)
        val (rd, rn) = ctx.controller.cropRatioShown(ctx.state, ctx.key, int(aspect.ratioD), int(aspect.ratioN))
        val text = app.dtandroid.schema.CropAspect.label(aspect, rd, rn)
        val enabled = sensitive && !ctx.readOnly
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                ListControl(label ?: c.label ?: "", text, enabled) { ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id)) }
            }
            DtIcon.byKey(aspect.flipIcon)?.let { icon ->
                DtIconButton(icon, aspect.flipLabel, DtTheme.colors.text, enabled = enabled, onClick = { ctx.controller.launch { flipAspect(ctx.key) } })
            }
        }
        return
    }
    // brief P2j: a list whose entries and choice are computed from the parameters (override)
    val computed = ctx.module.computed[c.id] as? ComputedList
    if (computed != null && c.binding == Binding.Computed) {
        val p = ctx.instance.params
        val cur = computed.current(p)
        val text = cur?.let { computed.entries(p).getOrNull(it)?.label } ?: computed.fallbackText(p) ?: ""
        val enabled = sensitive && !ctx.readOnly && computed.enabled(p)
        ListControl(label ?: c.label ?: "", text, enabled) { ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id)) }
        return
    }
    // brief P3c deliverable 5: a list the engine gives for this photo (input profiles, denoise profiles)
    if (c.binding == Binding.ActionList) {
        val model = ctx.module.actionLists[c.id]
        val entries = model?.entries(ctx.state.actionLists[ctx.key to c.id]) ?: emptyList()
        val cur = model?.currentIndex(entries) ?: -1
        val text = entries.getOrNull(cur)?.let { model?.label(it) } ?: ""
        ListControl(label ?: c.label ?: "", text, sensitive && !ctx.readOnly && entries.isNotEmpty()) {
            ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id))
        }
        return
    }
    // brief P3c: a picker setting shows the app's own value
    (c.binding as? Binding.Setting)?.let { sb ->
        val setting = ctx.module.pickerSettings[c.id]
        val i = setting?.entryOf(ctx.controller.settingValue(ctx.state, ctx.key.op, sb.key)) ?: -1
        val text = setting?.entries?.getOrNull(i)?.first ?: ""
        ListControl(label ?: c.label ?: "", text, sensitive && !ctx.readOnly) { ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id)) }
        return
    }
    val current = when (val b = c.binding) {
        is Binding.Param -> ctx.inputs.param(b.path)
        else -> c.entries.getOrNull(c.currentPos)?.value
    }
    val entry = c.entries.firstOrNull { it.value == current }?.label ?: current?.toString() ?: ""
    val enabled = sensitive && !ctx.readOnly && c.binding !is Binding.None && c.entries.isNotEmpty()
    // brief P3c: a list with desktop's picker quad (filmic's auto tune levels) gets the picker button at its right;
    // one without entries (only there for its picker) shows its name and the button
    if (c.id in ctx.module.pickerMarks && label == null && c.entries.isEmpty()) {
        val usable = ctx.module.pickers[c.id] != null && !ctx.readOnly
        Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow), verticalAlignment = Alignment.CenterVertically) {
            DtText(c.label ?: "", DtTheme.type.label, if (usable) DtTheme.colors.text else DtTheme.colors.textDisabled, Modifier.weight(1f))
            PickerButton(ctx, c.id, sensitive)
        }
        return
    }
    if (c.id in ctx.module.pickerMarks && label == null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ListControl(c.label ?: "", entry, enabled) { ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id)) } }
            PickerButton(ctx, c.id, sensitive)
        }
        return
    }
    ListControl(label ?: c.label ?: "", entry, enabled) { ctx.controller.setOverlay(Overlay.ListEntries(ctx.key, c.id)) }
}

/** Label left, current entry right; opens a sheet with the entries. */
@Composable
fun ListControl(label: String, entry: String, enabled: Boolean, onOpen: () -> Unit) {
    val col = if (enabled) DtTheme.colors.text else DtTheme.colors.textDisabled
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).clickable(enabled = enabled, role = Role.DropdownList, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(label, DtTheme.type.label, col, Modifier.weight(1f))
        Box(Modifier.weight(1f).padding(start = DtTheme.space.s2), contentAlignment = Alignment.CenterEnd) {
            DtText(entry, DtTheme.type.label, col)
        }
        DtIconImage(DtIcon.ChevronDown, null, col, DtTheme.sizes.icon, Modifier.padding(start = DtTheme.space.s1))
    }
}

@Composable
private fun GeneratedToggle(c: Control.Toggle, ctx: PanelContext, sensitive: Boolean, label: String? = null) {
    val b = c.binding
    val computed = ctx.module.computed[c.id] as? ComputedToggle
    if (computed != null && b == Binding.Computed) {
        val on = computed.on(ctx.instance.params)
        ToggleControl(label ?: c.label ?: "", on, sensitive && !ctx.readOnly) {
            ctx.controller.launch { toggleComputed(ctx.key, c.id, !on) }
        }
        return
    }
    // brief P3c: a picker setting ("take channel mixing into account"): the app's own value
    if (b is Binding.Setting) {
        val on = ctx.controller.settingValue(ctx.state, ctx.key.op, b.key)?.settingBool() ?: c.default
        ToggleControl(label ?: c.label ?: "", on, sensitive && !ctx.readOnly) {
            ctx.controller.launch { setSetting(ctx.key, c.id, JsonPrimitive(!on)) }
        }
        return
    }
    val on = when (b) {
        is Binding.Param -> (ctx.instance.params.paramAt(b.path) as? JsonPrimitive)?.booleanOrNull ?: c.default
        else -> c.default
    }
    val enabled = sensitive && !ctx.readOnly && b is Binding.Param
    ToggleControl(label ?: c.label ?: "", on, enabled) {
        if (b is Binding.Param) ctx.controller.launch { setParam(ctx.key, b.path, JsonPrimitive(!on)) }
    }
}

/** Label and darktable's check-style box. */
@Composable
fun ToggleControl(label: String, on: Boolean, enabled: Boolean, icon: DtIcon? = null, onToggle: () -> Unit) {
    val c = DtTheme.colors
    val col = if (enabled) c.text else c.textDisabled
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow)
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onToggle)
            .semantics { stateDescription = if (on) "on" else "off" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // P12b: desktop's icon of the toggle (retouch's show shapes, display masks, switch off shapes)
        if (icon != null) DtIconImage(icon, null, col, DtTheme.sizes.icon, Modifier.padding(end = DtTheme.space.s1))
        DtText(label, DtTheme.type.label, col, Modifier.weight(1f), maxLines = 2)
        Box(
            Modifier.padding(start = DtTheme.space.s2).size(DtTheme.sizes.checkbox)
                .border(DtTheme.sizes.border, col).background(if (on) c.header else c.sliderTrack),
            contentAlignment = Alignment.Center,
        ) {
            if (on) DtIconImage(DtIcon.Check, null, if (enabled) c.textStrong else c.textDisabled, DtTheme.sizes.checkbox)
        }
    }
}

// ----------------------------------------------------------------------- containers

@Composable
private fun SectionLabel(text: String) {
    Column(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2)) {
        DtText(text, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(bottom = DtTheme.space.hair))
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(DtTheme.colors.textDisabled))
    }
}

@Composable
private fun Collapsible(c: Control.Collapsible, ctx: PanelContext) {
    // kept for the next photo as desktop's sections are (dt_gui_new_collapsible_section's configuration key); the colour
    // checker's always starts closed there (channelmixerrgb.c gui_update), as opening it starts the profiling
    val memory = ctx.controller.panelMemory
    val section = PanelMemory.section(ctx.instance.op, c.id)
        .takeIf { ctx.instance.op != app.dtandroid.darkroom.CHANNELMIXERRGB_OP || c.children.none { it.id == app.dtandroid.darkroom.CheckerNodes.CHART } }
    var open by rememberSaveable(ctx.instance.op, ctx.instance.priority, c.id) { mutableStateOf(section?.let { memory.flag(it) } ?: c.expanded) }
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.touch).clickable(role = Role.Button) { open = !open; section?.let { memory.set(it, open) } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(c.label ?: "", DtTheme.type.label, DtTheme.colors.textStrong, Modifier.weight(1f))
        // P12c: spektrafilm's collapsible sections carry desktop's "reset only this section" in their header too
        if (SectionReset.module(ctx)) SectionReset.Button(c.label ?: "", SectionReset.leaves(c.children), ctx)
        DtIconImage(DtIcon.ChevronDown, null, DtTheme.colors.textMuted, DtTheme.sizes.icon,
            Modifier.rotate(if (open) HALF_TURN else NO_TURN))
    }
    if (open) Column(Modifier.fillMaxWidth().padding(start = DtTheme.space.s2)) { Controls(c.children, ctx) }
}

private const val HALF_TURN = 180f
private const val NO_TURN = 0f

@Composable
private fun TabsBlock(c: Control.Tabs, ctx: PanelContext) {
    val pages = c.pages.filter { Rules.isVisible(ctx.module, it, ctx.inputs) }
    if (pages.isEmpty()) return
    // brief P3c: the chosen page is the controller's (a picker takes its channel from it)
    val selected = ctx.controller.tabPage(ctx.state, ctx.key, c.id)
    val page = pages.getOrElse(selected) { pages[0] }
    Column(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1)) {
        DtTabRow(pages, page, { ctx.controller.chooseTab(ctx.key, c.id, pages.indexOf(it)) }, DtTheme.sizes.touch) { p, sel ->
            DtText(p.label ?: "", DtTheme.type.label, if (sel) DtTheme.colors.textBright else DtTheme.colors.textDim)
        }
        Controls(page.children, ctx)
    }
}

@Composable
private fun ButtonRowView(c: Control.ButtonRow, ctx: PanelContext) {
    val enabled = !ctx.readOnly
    Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow), verticalAlignment = Alignment.CenterVertically) {
        DtText(c.label ?: "", DtTheme.type.label, if (enabled) DtTheme.colors.text else DtTheme.colors.textDisabled, Modifier.weight(1f))
        for (b in c.buttons) {
            val icon = DtIcon.byKey(b.icon) ?: continue
            DtIconButton(icon, b.label, DtTheme.colors.text, enabled = enabled, onClick = {
                val raw = (ctx.instance.params.paramAt(b.param) as? JsonPrimitive)?.content
                // brief P8c: "auto" starts from the photo's own (EXIF) orientation, as desktop's buttons do
                val cur = if (ctx.instance.op == "flip") FlipAuto.start(raw, ctx.state.info?.orientation ?: 0) else raw
                val next = cur?.let { b.map[it] } ?: return@DtIconButton
                ctx.controller.launch { setParam(ctx.key, b.param, JsonPrimitive(next)) }
            })
        }
    }
}

/** Number shown in the exact-entry field. */
fun exactText(c: Control.Slider, v: Double) = ValueFormat.numberText(c, v)

// ----------------------------------------------------------------------- brief P3c: colour pickers

/**
 * Desktop's picker button on control [controlId]: arms the picker for that control (the photo shows its selection),
 * shown on while armed; tapping it again disarms it. A picker the app has not built yet is shown greyed out.
 */
@Composable
fun PickerButton(ctx: PanelContext, controlId: Int, sensitive: Boolean = true) {
    val spec = ctx.module.pickers[controlId]
    val armed = ctx.controller.pickerArmed(ctx.state, ctx.key, controlId)
    val enabled = spec != null && sensitive && !ctx.readOnly
    val c = DtTheme.colors
    val what = spec?.label?.takeIf { it.isNotBlank() }
    val description = when {
        spec == null -> "colour picker (not available yet)"
        what != null -> "colour picker: $what"
        else -> "colour picker"
    }
    DtIconButton(
        DtIcon.ColorPicker, description, if (armed) c.textBright else c.text,
        onClick = { ctx.controller.launch { togglePicker(ctx.key, controlId) } },
        modifier = (if (armed) Modifier.background(c.selected) else Modifier).semantics { stateDescription = if (armed) "on" else "off" },
        enabled = enabled,
    )
}

/** Brief P6a: a desktop button done by a module action: its text (or, for a menu, one button per entry). */
@Composable
private fun ActionButtonRow(c: Control.Unsupported, ctx: PanelContext) {
    val b = ctx.module.actionButtons[c.id] ?: return
    Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        // P12b: desktop's icon of the button (override "icon"), before its words
        val icon = b.icon?.let { DtIcon.byKey(it) }
        if (b.choices.size > 1) {
            if (icon != null) DtIconImage(icon, null, if (ctx.readOnly) DtTheme.colors.textDisabled else DtTheme.colors.text, DtTheme.sizes.icon)
            DtText(b.label, DtTheme.type.label, if (ctx.readOnly) DtTheme.colors.textDisabled else DtTheme.colors.text, Modifier.weight(1f), maxLines = 2)
        }
        for ((i, ch) in b.choices.withIndex()) {
            DtTextButton(ch.label, onClick = { ctx.controller.launch { pressActionButton(ctx.key, c.id, i) } },
                modifier = if (b.choices.size == 1) Modifier.weight(1f) else Modifier, enabled = !ctx.readOnly, compact = b.choices.size > 1,
                icon = if (b.choices.size == 1) icon else null)
        }
    }
}

/**
 * 5.8 parity: colour harmonizer's vectorscope link (colorharmonizer.c _sync_to_vectorscope_toggled,
 * _on_vectorscope_harmony_changed, _push_to_vectorscope). Desktop's toggle "vectorscope two-way sync" (off by default):
 * on, the module's rule and anchor hue are drawn as the RYB vectorscope's harmony guide whenever they change, and a
 * standard guide chosen on the vectorscope becomes the module's rule and anchor (only while the module is on, as
 * desktop); "import" (set from vectorscope) does the second once and is greyed out while syncing, as desktop.
 */
@Composable
private fun HarmonizerVectorscope(c: Control.Unsupported, ctx: PanelContext) {
    val va by ctx.controller.viewAids.prefs.collectAsState()
    val sync = va.harmonizerSync
    ToggleControl(AppText.t("vectorscope two-way sync"), sync, !ctx.readOnly) {
        val on = !sync
        ctx.controller.updateViewAids { it.copy(harmonizerSync = on) }
        if (on) ctx.controller.launch { ctx.controller.pushHarmonizerToScope(ctx.key) }
    }
    if (!sync) ActionButtonRow(c, ctx)
    // module to vectorscope, on every change of the parameters
    LaunchedEffect(ctx.key, ctx.instance.params, sync) {
        if (sync) try { ctx.controller.pushHarmonizerToScope(ctx.key) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) {}
    }
    // vectorscope to module, when the guide changes there (only a module that is on follows)
    LaunchedEffect(ctx.key, va.harmony, va.harmonyRotation, sync) {
        if (sync && ctx.instance.enabled && !ctx.readOnly)
            try { ctx.controller.pullScopeToHarmonizer(ctx.key) } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (_: Exception) {}
    }
}

/** A picker button that stands alone on desktop (an icon in a row): its meaning in words, the button at the right. */
@Composable
private fun PickerButtonRow(c: Control.Unsupported, ctx: PanelContext) {
    val spec = ctx.module.pickers[c.id]
    val text = spec?.label ?: c.tooltip?.lineSequence()?.firstOrNull() ?: "colour picker"
    val enabled = spec != null && !ctx.readOnly
    Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow), verticalAlignment = Alignment.CenterVertically) {
        DtText(text, DtTheme.type.label, if (enabled) DtTheme.colors.text else DtTheme.colors.textDisabled, Modifier.weight(1f), maxLines = 2)
        PickerButton(ctx, c.id)
    }
}

/**
 * P12c: white balance's row of desktop buttons (temperature.c gui_init: "as shot" dtgtk_cairo_paint_camera, the "from
 * image area" picker, "user modified" dtgtk_cairo_paint_masks_drawn, "camera reference" dtgtk_cairo_paint_bulb). Each
 * chooses that entry of the settings list (the same module action, one history item); the one in use is shown on, and
 * one the list greys out ("user modified" with no remembered values) is greyed out here too.
 */
internal object WhiteBalanceButtons {
    private const val SETTINGS = "settings/settings"
    private val BUTTONS = listOf(
        Triple("settings/as shot", "as shot", DtIcon.Camera),
        Triple("settings/user modified", "user modified", DtIcon.MaskModeDrawn),
        Triple("settings/camera reference", "camera reference", DtIcon.Bulb),
    )

    fun isRow(c: Control.Group, ctx: PanelContext): Boolean =
        ctx.module.op == "temperature" && c.children.any { ctx.module.actionPaths[it.id] == BUTTONS[0].first }

    @Composable
    fun Row(c: Control.Group, ctx: PanelContext) {
        val listId = ctx.module.actionPaths.entries.firstOrNull { it.value == SETTINGS }?.key
        val model = listId?.let { ctx.module.actionLists[it] }
        val entries = model?.entries(ctx.state.actionLists[ctx.key to listId]) ?: emptyList()
        val cur = model?.currentIndex(entries) ?: -1
        val picker = c.children.firstOrNull { it.id in ctx.module.pickerMarks }
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.sliderRow).padding(vertical = DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        ) {
            for ((i, b) in BUTTONS.withIndex()) {
                val index = entries.indexOfFirst { (it["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content == b.second }
                val e = entries.getOrNull(index)
                val enabled = !ctx.readOnly && e != null && model?.isEnabled(e) == true
                DtTextButton(AppText.t(b.second), { ctx.controller.launch { chooseActionList(ctx.key, listId!!, index) } },
                    Modifier.weight(1f).semantics { contentDescription = "white balance ${b.second}" },
                    selected = index >= 0 && index == cur, enabled = enabled, compact = true, icon = b.third)
                // desktop's order: as shot, the picker, user modified, camera reference
                if (i == 0 && picker != null) PickerButton(ctx, picker.id)
            }
        }
    }
}

/**
 * P12c: spektrafilm's "reset only this section" (spektrafilm.c _section_add, _section_reset_clicked): a fixed section's
 * heading row (its label and the reset button, desktop's dtgtk_cairo_paint_reset) resets the controls under it up to
 * the next section; a collapsible section's header resets what it holds.
 */
internal object SectionReset {
    private const val TOOLTIP = "reset only this section"

    fun module(ctx: PanelContext) = ctx.module.op == "spektrafilm"

    fun isHeading(c: Control.Group, ctx: PanelContext): Boolean =
        module(ctx) && c.children.any { it is Control.Section } && c.children.any { it is Control.Unsupported && it.tooltip == TOOLTIP }

    /** The controls a fixed section holds: those after its heading, up to the next section. */
    fun following(controls: List<Control>, heading: Int): List<Control> {
        val out = ArrayList<Control>()
        for (c in controls.drop(heading + 1)) {
            if (c is Control.Collapsible || (c is Control.Group && c.children.any { it is Control.Section })) break
            out += c
        }
        return leaves(out)
    }

    fun leaves(cs: List<Control>): List<Control> = cs.flatMap { c ->
        when (c) {
            is Control.Group -> leaves(c.children)
            is Control.Collapsible -> leaves(c.children)
            is Control.Slider, is Control.Toggle, is Control.ComboBox -> listOf(c)
            else -> emptyList()
        }
    }

    @Composable
    fun Heading(c: Control.Group, targets: List<Control>, ctx: PanelContext) {
        val label = c.children.firstOrNull { it is Control.Section }?.label ?: ""
        Row(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
            DtText(label, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.weight(1f))
            Button(label, targets, ctx)
        }
    }

    @Composable
    fun Button(label: String, targets: List<Control>, ctx: PanelContext) {
        DtIconButton(DtIcon.Reset, AppText.t("reset this section") + ": " + label, DtTheme.colors.textMuted,
            onClick = { ctx.controller.launch { resetControls(ctx.key, targets) } }, enabled = !ctx.readOnly && targets.isNotEmpty())
    }
}

/**
 * P12d: the modules' own views, from desktop's buttons and slider quads (dtgtk_cairo_paint_showmask): by schema
 * node, the view dtbridge.h's "module_view" names. A tap shows the view on the photo, a second tap ends it; one view
 * at a time, and it ends when the module loses the focus (DarkroomController.toggleModuleView).
 */
object ModuleViews {
    /** desktop's toggle buttons: tone equalizer "display exposure mask", saturation curve "display saturation mask",
     *  filmic "display highlight reconstruction mask", color zones "display selection" */
    internal val buttons = mapOf(
        ("toneequal" to 25) to "mask", ("satcurvergb" to 6) to "mask", ("filmicrgb" to 15) to "mask", ("colorzones" to 12) to "mask",
    )

    /** desktop's toggle quads on sliders: highlights' four "visualize" quads, demosaic's three, color balance rgb's masks */
    internal val quads = mapOf(
        ("highlights" to 5) to "clipped", ("highlights" to 6) to "combine", ("highlights" to 7) to "candidating",
        ("highlights" to 9) to "strength",
        ("demosaic" to 8) to "dual", ("demosaic" to 17) to "sharpened", ("demosaic" to 18) to "radius",
        ("colorbalancergb" to 41) to "shadows", ("colorbalancergb" to 42) to "midtones", ("colorbalancergb" to 43) to "highlights",
    )

    fun button(op: String, id: Int): String? = buttons[op to id]
    fun isButtonLabel(op: String, id: Int): Boolean = (op to id) in labels

    /** the labels beside tone equalizer's and filmic's buttons (desktop's row: label, button) */
    private val labels = setOf("toneequal" to 24, "filmicrgb" to 14)
    fun quad(op: String, id: Int): String? = quads[op to id]

    @Composable
    fun Toggle(c: Control.Unsupported, ctx: PanelContext) {
        val view = button(ctx.module.op, c.id) ?: return
        val on = ctx.state.moduleView == app.dtandroid.darkroom.ModuleView(ctx.key, view)
        ToggleControl(c.tooltip ?: c.label ?: "", on, !ctx.readOnly, DtIcon.ShowMask) {
            ctx.controller.toggleModuleView(ctx.key, view)
        }
    }

    @Composable
    fun QuadButton(c: Control.Slider, ctx: PanelContext, sensitive: Boolean) {
        val view = quad(ctx.module.op, c.id) ?: return
        val on = ctx.state.moduleView == app.dtandroid.darkroom.ModuleView(ctx.key, view)
        val col = DtTheme.colors
        DtIconButton(
            DtIcon.ShowMask, AppText.t("show mask"), if (on) col.textBright else col.text,
            onClick = { ctx.controller.toggleModuleView(ctx.key, view) },
            modifier = (if (on) Modifier.background(col.selected) else Modifier).semantics { stateDescription = if (on) "on" else "off" },
            enabled = sensitive && !ctx.readOnly,
        )
    }
}
