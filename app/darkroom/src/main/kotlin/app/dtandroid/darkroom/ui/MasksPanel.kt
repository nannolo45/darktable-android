// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Paint
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.DrawTool
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.MaskMode
import app.dtandroid.darkroom.MaskSheet
import app.dtandroid.darkroom.MaskMemberState
import app.dtandroid.darkroom.ModuleMask
import app.dtandroid.darkroom.MaskShape
import app.dtandroid.darkroom.Masks
import app.dtandroid.darkroom.ParamChannels
import app.dtandroid.darkroom.MasksState
import app.dtandroid.darkroom.ShapeOutline
import app.dtandroid.darkroom.ShapeType
import app.dtandroid.darkroom.key
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Brief P3d (stage 1): the masks tab, the drawing tools' panel, their sheets, the mask indicator of a module header,
 * and the shapes drawn over the photo (ui-spec.md section "masks"; mockup docs/design/mockups/P3d-Masks.html with
 * the owner's changes: the mask controls live in the masks tab, a module only shows that it has a mask).
 */

fun shapeIcon(type: String): DtIcon = when (type) {
    "brush" -> DtIcon.MaskBrush
    "circle" -> DtIcon.MaskCircle
    "ellipse" -> DtIcon.MaskEllipse
    "gradient" -> DtIcon.MaskGradient
    "path" -> DtIcon.MaskPath
    // brief P10b: desktop's object shape (an AI selection); the wand, as desktop's tools that choose for you
    "object" -> DtIcon.Wand
    else -> DtIcon.Mask
}

private fun moduleOf(s: DarkroomState, key: InstanceKey?): ModuleInstance? = key?.let { k -> s.modules.firstOrNull { it.key == k } }

/** A mask slider of the tab or the tool panel: [factor] turns the value into what is shown (0.05 -> "5 %"). */
internal fun maskSlider(id: Int, label: String, min: Double, max: Double, default: Double, factor: Double, digits: Int, unit: String) =
    Control.Slider(
        id = id, label = label, tooltip = null, hiddenByDefault = false, binding = Binding.Param("mask.$label"),
        softMin = min, softMax = max, hardMin = min, hardMax = max, default = default, step = 1.0 / factor,
        digits = digits, factor = factor, offset = 0.0, format = unit, textDefault = null, integer = false,
    )

/** A slider that keeps its value while the finger moves and gives it at the end ([onSet]; one history item). */
@Composable
internal fun MaskSlider(slider: Control.Slider, value: Double, enabled: Boolean, live: Boolean, onSet: (Double) -> Unit) {
    var moving by remember(slider.id) { mutableStateOf<Double?>(null) }
    SliderControl(
        slider.label ?: "", slider, moving ?: value, enabled,
        onDrag = { v -> if (live) onSet(v) else moving = v },
        onDragEnd = { moving?.let { onSet(it) }; moving = null },
        onReset = { onSet(slider.default) },
        onExact = {},
    )
}

// ----------------------------------------------------------------------- the mask indicator and "mask…"

/**
 * In a module's header whenever its mask mode is not off: desktop's "display mask" circle. Brief P8d item 6: a tap shows
 * the mask on the photo (accent while shown) for the open module, else opens the masks tab on it
 * ([DarkroomController.maskIconTap]).
 */
@Composable
fun MaskIndicator(controller: DarkroomController, s: DarkroomState, m: ModuleInstance, name: String) {
    // brief X8: desktop's "show mask indicator in module headers" (darkroom/ui/show_mask_indicator)
    if (!controller.desktopPrefs.maskIndicator) return
    val mode = s.maskModes[m.key]
    if (!m.supportsBlending || !Masks.indicated(mode)) return
    val label = MaskMode.of(mode)?.label ?: (mode ?: "")
    val shown = s.showMask == m.key
    DtIconButton(
        DtIcon.Mask, "display mask of $name: $label", if (shown) DtTheme.colors.accent else DtTheme.colors.text,
        onClick = { controller.maskIconTap(m.key) }, iconSize = DtTheme.sizes.maskIndicator,
        modifier = Modifier.semantics { stateDescription = if (shown) "mask shown" else "mask hidden" },
    )
}

/** The last row of an open module that has blending: "mask…" with its mode; opens the masks tab. */
@Composable
fun MaskRow(controller: DarkroomController, s: DarkroomState, m: ModuleInstance) {
    if (!m.supportsBlending) return
    val mode = MaskMode.of(s.maskModes[m.key] ?: "off")?.label ?: (s.maskModes[m.key] ?: "")
    Box(Modifier.fillMaxWidth().background(DtTheme.colors.panel).padding(horizontal = DtTheme.space.page)) {
        ListControl("mask…", mode, enabled = true) { controller.openMasks(m.key) }
    }
}

// ----------------------------------------------------------------------- the masks tab

/**
 * Brief P8d item 7: the masks tab. Nothing chosen: the list of the edit's masks (one row per module instance with a
 * drawn, parametric or drawn & parametric mask: name, type, shapes, the "display mask" eye; its shapes below when
 * unfolded), "+ new mask" on top. A row chosen: its detail with the existing controls (desktop's blending masks), and
 * "‹ masks" back to the list. The data and the XMP are written as before (darktable's mask logic, [Masks]).
 */
@Composable
fun MasksTab(controller: DarkroomController, s: DarkroomState, ms: MasksState, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    val ro = s.readOnly
    Column(modifier.fillMaxWidth().background(c.panel).verticalScroll(rememberScrollState()).padding(horizontal = sp.page, vertical = sp.s1)) {
        val inst = moduleOf(s, ms.key)
        if (inst == null) {
            // owner, 13 Dec 2026: simplified mode lists its own masks (made of labelled instances) and pins them as chips
            if (controller.l1.prefs.value.simplified) SimpleMasksList(controller, s) else MasksList(controller, s, ms, ro)
        } else {
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch).clickable(role = Role.Button) { masks.deselect() }
                .semantics { contentDescription = "back to the masks" }, verticalAlignment = Alignment.CenterVertically) {
                DtIconImage(DtIcon.Back, null, c.text, DtTheme.sizes.icon)
                DtText("masks", DtTheme.type.label, c.text, Modifier.padding(start = sp.s1))
            }
            DtText(fullName(inst), DtTheme.type.body, c.textStrong, Modifier.padding(vertical = sp.s1))
            val m = ms.module
            when {
                m == null -> Note(AppText.t("reading the mask…"))
                !m.supported -> Note(stringResource(R.string.msk_no_blending, fullName(inst)))
                else -> ModuleMaskSection(controller, s, ms, inst, ro)
            }
        }
        ms.note?.let { DtText(it, DtTheme.type.small, c.textStrong, Modifier.padding(vertical = sp.s1), maxLines = 3) }
        // the detail keeps desktop's mask manager (every group and shape) under the module's controls
        if (inst != null) {
            Spacer(Modifier.height(sp.s2))
            Divider()
            Manager(controller, s, ms)
        }
        Spacer(Modifier.height(sp.s4))
    }
}

/** Brief P8d item 7: the modes that make a module's row in the list of masks. */
fun listedMask(engineMode: String?): Boolean =
    MaskMode.of(engineMode ?: "off").let { it == MaskMode.DRAWN || it == MaskMode.PARAMETRIC || it == MaskMode.BOTH }

@Composable
private fun MasksList(controller: DarkroomController, s: DarkroomState, ms: MasksState, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    DtTextButton(AppText.t("+ new mask"), { masks.openSheet(MaskSheet.NewMaskModule) }, Modifier.fillMaxWidth().padding(vertical = sp.s1)
        .semantics { contentDescription = "new mask" }, enabled = !ro)
    val listed = s.modules.filter { it.supportsBlending && listedMask(s.maskModes[it.key]) }
    if (listed.isEmpty()) { Note(AppText.t("no masks in this edit yet")); return }
    // owner, 14 Dec 2026: one compact row per mask, framed, that opens on a tap (its shapes and "edit mask"), and a
    // grip to drag the masks into the order the list keeps for the photo
    var open by remember { mutableStateOf(emptySet<InstanceKey>()) }
    val drag = rememberRowDrag()
    val ordered = controller.moduleMaskOrder(s, listed)
    val ids = ordered.map { "${it.op}/${it.priority}" }
    for (m in ordered) {
        val id = "${m.op}/${m.priority}"
        val shapes = ms.forms.filter { !it.isGroup && m.key in it.users }
        val unfolded = m.key in open
        val shown = s.showMask == m.key
        Column(
            Modifier.fillMaxWidth().padding(vertical = sp.hair).dragged(drag, id)
                .background(if (drag.held == id || unfolded) c.header else c.panel)
                .border(DtTheme.sizes.border, c.border)
        ) {
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch), verticalAlignment = Alignment.CenterVertically) {
                DragGrip(drag, id, ids, "drag to reorder the mask of ${fullName(m)}", onStart = { open = emptySet() }) { to ->
                    controller.moveModuleMask(s, listed, m.key, to)
                }
                Row(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { open = if (unfolded) open - m.key else open + m.key }
                        .semantics { contentDescription = "mask of ${fullName(m)}" + if (unfolded) ", open" else "" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DtText(fullName(m), DtTheme.type.label, c.textStrong, Modifier.weight(1f, fill = false), maxLines = 1)
                    DtText(" · " + (MaskMode.of(s.maskModes[m.key] ?: "")?.label ?: "") + " · " +
                        AppText.pluralOr(R.plurals.msk_n_shapes, shapes.size, "%d shape", "%d shapes"), DtTheme.type.small, c.textMuted, maxLines = 1)
                }
                DtIconButton(DtIcon.Eye, "display mask of ${fullName(m)}", if (shown) c.accent else c.textMuted, {
                    if (shown) controller.setShowMask(null)
                    else if (m.enabled && Masks.displayable(s.maskModes[m.key])) controller.setShowMask(m.key)
                }, Modifier.semantics { stateDescription = if (shown) "mask shown" else "mask hidden" }, enabled = m.enabled, keepTint = true)
            }
            if (unfolded) {
                for (f in shapes) Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch).padding(start = DtTheme.sizes.touch),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                    DtIconImage(shapeIcon(f.type), null, c.text, DtTheme.sizes.icon)
                    DtText(Masks.shapeLabel(f), DtTheme.type.small, c.text)
                }
                DtTextButton(AppText.t("edit mask"), { controller.launch { masks.select(m.key) } },
                    Modifier.padding(start = DtTheme.sizes.touch, bottom = sp.s2), compact = true)
            }
        }
    }
}

@Composable
private fun Note(text: String) = DtNote(text, maxLines = 3) // brief P8k: the shared help note

@Composable
private fun ModuleMaskSection(controller: DarkroomController, s: DarkroomState, ms: MasksState, inst: ModuleInstance, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    val m = ms.module ?: return
    val pst by controller.parametric.state.collectAsState()
    val mode = m.mode
    // P12 (owner, 10 Dec 2026): show / hide the mask on top, above the mask modes; every mode that is on can be shown
    // (desktop's "display mask" button: an off module is switched on and an off mask becomes uniform first)
    val shown = s.showMask == m.key
    ModeButton(AppText.t(if (shown) "hide mask" else "show mask"), DtIcon.ShowMask, shown, enabled = !ro || shown || (inst.enabled && Masks.displayable(m.engineMode)),
        Modifier.fillMaxWidth().padding(top = sp.hair, bottom = sp.s1), description = "show mask") { masks.toggleShowMask() }
    // brief X7: desktop's mask lock (blend_gui.c _mask_lock_sync): the mask's own controls are out of reach while it is
    // locked; the blend mode, opacity and showing the mask stay
    val blendRo = ro
    @Suppress("NAME_SHADOWING") val ro = ro || m.locked
    SheetSection("mask")
    for (row in listOf(listOf(MaskMode.OFF, MaskMode.UNIFORM, MaskMode.DRAWN), listOf(MaskMode.PARAMETRIC, MaskMode.BOTH))) {
        Row(Modifier.fillMaxWidth().padding(vertical = sp.hair), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
            for (md in row) {
                // P3d 2c: the engine reads drawn & parametric as a drawn tree holding parametric elements
                val hasParam = pst.all.isNotEmpty()
                val on = when (md) {
                    MaskMode.DRAWN -> mode == MaskMode.DRAWN && !hasParam
                    MaskMode.BOTH -> mode == MaskMode.BOTH || (mode == MaskMode.DRAWN && hasParam)
                    else -> mode == md
                }
                ModeButton(md.label, modeIcon(md), on, !ro && md.available, Modifier.weight(1f), description = "mask mode ${md.label}") {
                    controller.launch { masks.setMode(md) }
                }
            }
        }
    }
    if (mode == null) Note(stringResource(R.string.msk_not_edited, m.engineMode ?: ""))
    // brief X7: the lock, beside the modes as desktop's lock beside its header (shown while it can matter)
    if ((mode != null && mode != MaskMode.OFF) || m.locked) {
        ToggleControl(stringResource(R.string.x7_lock_mask), m.locked, enabled = !blendRo) { controller.launch { masks.setLocked(!m.locked) } }
        if (m.locked) Note(stringResource(R.string.x7_lock_note))
    }
    if (mode != null && mode != MaskMode.OFF) {
        MaskSlider(maskSlider(1, "opacity", 0.0, 100.0, 100.0, 1.0, 0, " %"), m.opacity, !blendRo, live = false) {
            controller.launch { masks.setOpacity(it) }
        }
        ListControl(AppText.t("blend mode"), Masks.blendLabel(m.blendMode), enabled = !blendRo) { masks.openSheet(MaskSheet.BlendModes) }
        // brief X7: desktop's blend order toggle next to the blend mode, and the fulcrum for the modes that use it
        ToggleControl(stringResource(R.string.x7_reverse_order), m.reverse, enabled = !blendRo) { controller.launch { masks.setReverse(!m.reverse) } }
        if (m.fulcrumUsed) {
            MaskSlider(fulcrumSlider(stringResource(R.string.x7_fulcrum)), m.fulcrum, !blendRo, live = false) { controller.launch { masks.setFulcrum(it) } }
        }
    }
    if (mode == MaskMode.DRAWN || mode == MaskMode.BOTH) {
        DrawnShapes(controller, ms, inst, m, ro)
        ToggleControl(AppText.t("invert mask"), m.invert, enabled = !ro) { controller.launch { masks.setInvert(!m.invert) } }
    }
    // brief P3d stage 2b: the parametric mode and the refinement
    if (mode == MaskMode.PARAMETRIC || mode == MaskMode.DRAWN || mode == MaskMode.BOTH) ParametricSection(controller, s, ro)
    if (mode == MaskMode.PARAMETRIC) {
        ToggleControl(AppText.t("invert mask"), m.invert, enabled = !ro) { controller.launch { masks.setInvert(!m.invert) } }
    }
    if (mode != null && mode != MaskMode.OFF && mode != MaskMode.UNIFORM) RefinementSection(controller, s, ro)
}

// brief P3d fix: no early return or `continue` inside the composables below (a skipped group made the slot table
// hand a remembered lambda to the wrong call site, a ClassCastException when the shapes of a module changed)
@Composable
private fun DrawnShapes(controller: DarkroomController, ms: MasksState, inst: ModuleInstance, m: ModuleMask, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    val n = m.members.size
    DtText(if (n == 0) AppText.t("no shapes in this module's mask yet") else AppText.get(R.string.msk_group_title, fullName(inst)) + " · " + AppText.pluralOr(R.plurals.msk_n_members, n, "%d member", "%d members"),
        DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.s1))
    // P3d 2c: the group a new shape goes into (tap a group row in the tree to choose it)
    val target = Masks.target(ms)
    val targetName = target?.takeIf { it != m.rootId }?.let { g -> ms.forms.firstOrNull { it.id == g }?.let { Masks.shapeLabel(it) } } ?: fullName(inst)
    DtText("new shapes go into: $targetName", DtTheme.type.small, c.textStrong, Modifier.padding(bottom = sp.s1).semantics { contentDescription = "new shapes go into: $targetName" }, maxLines = 2)
    if (target != null && target != m.rootId) {
        DtTextButton(AppText.t("use the module's group"), { masks.useModuleGroup() }, Modifier.fillMaxWidth(), enabled = !ro, compact = true)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
        for (t in ShapeType.entries) {
            Column(
                Modifier.weight(1f).height(DtTheme.sizes.shapeButton).background(c.raised)
                    .clickable(enabled = !ro, role = Role.Button) { masks.startDraw(t) }
                    .semantics { contentDescription = "add ${t.key}" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                DtIconImage(shapeIcon(t.key), null, if (ro) c.textDisabled else c.textStrong, DtTheme.sizes.icon)
                DtText(t.key, DtTheme.type.small, if (ro) c.textDisabled else c.text)
            }
        }
    }
    // brief P10b: desktop's object shape (AI), while AI is on and its model is installed
    if (masks.objectAvailable()) {
        Spacer(Modifier.height(sp.s1))
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.shapeButton).background(c.raised)
                .clickable(enabled = !ro, role = Role.Button) { masks.startObject() }
                .semantics { contentDescription = "add object" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            DtIconImage(shapeIcon("object"), null, if (ro) c.textDisabled else c.textStrong, DtTheme.sizes.icon)
            DtText(" " + stringResource(R.string.obj_add_object), DtTheme.type.small, if (ro) c.textDisabled else c.text)
        }
    }
    Spacer(Modifier.height(sp.s1))
    DtTextButton(AppText.t("use an existing shape…"), { masks.openSheet(MaskSheet.Existing) }, Modifier.fillMaxWidth(), enabled = !ro)
    AddParametric(controller, target, ro)
    // brief X7: desktop's "add raster mask": another module's mask as an element of the tree
    DtTextButton(stringResource(R.string.x7_add_raster), { masks.openSheet(MaskSheet.Raster) }, Modifier.fillMaxWidth()
        .semantics { contentDescription = "add raster mask" }, enabled = !ro)
    // P3d 2a: the mask as a tree (MaskTree.kt) replaces stage 1's single "combine shapes" row and flat member rows
    MaskTree(controller, ms, m, ro)
}

/** P3d 2c: "add parametric…": the channel buttons of parametric mode, adding an element to the chosen group. */
@Composable
private fun AddParametric(controller: DarkroomController, target: Int?, ro: Boolean) {
    val sp = DtTheme.space
    val pm = controller.parametric
    val p by pm.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    DtTextButton(AppText.t("add parametric…"), { open = !open }, Modifier.fillMaxWidth(), selected = open, enabled = !ro)
    if (open) {
        val specs = ParamChannels.of(p.space)
        if (specs.isEmpty()) DtText(AppText.t("parametric masks are not offered in this colour space"), DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(vertical = sp.s2), maxLines = 3)
        for (rowSpecs in specs.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(vertical = sp.hair), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                for (spec in rowSpecs) {
                    ChannelButton(spec.label, false, !ro, Modifier.weight(1f)) {
                        open = false
                        controller.launch { pm.addChannel(spec, target, select = true) }
                    }
                }
                for (i in rowSpecs.size until 4) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MemberRow(controller: DarkroomController, ms: MasksState, f: MaskShape, mem: MaskMemberState, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    val name = Masks.shapeLabel(f)
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.touch).background(if (ms.selected == f.id) c.selected else c.panel)
            .clickable(role = Role.Button) { controller.launch { masks.selectShape(f.id) } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtIconImage(shapeIcon(f.type), null, c.text, DtTheme.sizes.icon, Modifier.padding(end = sp.s2))
        DtText(name, DtTheme.type.label, c.textStrong, Modifier.weight(1f))
        DtIconButton(DtIcon.Invert, "invert $name", if (mem.inverse) c.textBright else c.textMuted, enabled = !ro,
            onClick = { controller.launch { masks.setMemberInvert(f.id, !mem.inverse) } },
            modifier = Modifier.semantics { stateDescription = if (mem.inverse) "on" else "off" })
        DtIconButton(DtIcon.Remove, "remove $name from this module", c.text, enabled = !ro,
            onClick = { controller.launch { masks.detach(f.id) } })
    }
}

/** P12: desktop's icon of each mask mode (blend_gui.c's mode buttons, dtgtk/paint.c), drawn in app/ui-icons/svg. */
internal fun modeIcon(mode: MaskMode): DtIcon = when (mode) {
    MaskMode.OFF -> DtIcon.MaskModeOff
    MaskMode.UNIFORM -> DtIcon.MaskModeUniform
    MaskMode.DRAWN -> DtIcon.MaskModeDrawn
    MaskMode.PARAMETRIC -> DtIcon.MaskModeParametric
    MaskMode.BOTH -> DtIcon.MaskModeDrawnParametric
}

/**
 * A mask mode (or show mask): desktop's icon and the name; the chosen one with a ring in the accent colour (as the
 * mockup), so it shows in every skin.
 */
@Composable
private fun ModeButton(label: String, icon: DtIcon, selected: Boolean, enabled: Boolean, modifier: Modifier, description: String = label,
                       onClick: () -> Unit) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    var m = modifier.height(DtTheme.sizes.button).clip(shape).background(if (selected) c.selected else c.raised)
    if (selected) m = m.border(DtTheme.sizes.border, c.accent, shape)
    val tint = when {
        !enabled -> c.textDisabled
        selected -> c.textBright
        else -> c.textStrong
    }
    Row(
        m.clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = DtTheme.space.s1)
            .semantics { contentDescription = description; stateDescription = if (selected) "selected" else "not selected" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        DtIconImage(icon, null, tint, DtTheme.sizes.icon)
        DtText(label, DtTheme.type.label, tint, Modifier.padding(start = DtTheme.space.s1), maxLines = 1)
    }
}

/** Desktop's mask manager: every group and shape of the photo. */
@Composable
private fun Manager(controller: DarkroomController, s: DarkroomState, ms: MasksState) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    SheetSection(AppText.t("shapes and groups of this photo"))
    val groups = ms.forms.filter { it.isGroup }
    val inGroup = groups.flatMap { g -> g.members.map { it.id } }.toSet()
    if (groups.isEmpty() && ms.forms.isEmpty()) Note(AppText.t("empty until shapes are drawn"))
    for (g in groups) {
        val owner = moduleOf(s, g.rootOf)
        val title = AppText.get(R.string.msk_group_title, owner?.let { fullName(it) } ?: Masks.shapeLabel(g))
        val open = g.id !in ms.folded
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.touch).clickable(role = Role.Button) { masks.toggleFold(g.id) }
                .semantics { stateDescription = if (open) "expanded" else "collapsed" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DtText(title, DtTheme.type.label, c.textStrong, Modifier.weight(1f))
            DtText(AppText.pluralOr(R.plurals.msk_n_shapes, g.members.size, "%d shape", "%d shapes"), DtTheme.type.small, c.textMuted)
            DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.padding(start = sp.s1))
        }
        if (open) {
            if (g.members.isEmpty()) Note(AppText.t("no shapes"))
            for (mem in g.members) ms.forms.firstOrNull { it.id == mem.id }?.let { f -> ManagerRow(controller, ms, f, g.rootOf, mem.inverse) }
        }
    }
    SheetSection(AppText.t("shapes not in a group"))
    val loose = ms.forms.filter { !it.isGroup && it.id !in inGroup }
    if (loose.isEmpty()) Note(if (ms.forms.isEmpty()) AppText.t("no shapes yet") else AppText.t("every shape is in a group"))
    for (f in loose) ManagerRow(controller, ms, f, null, false)
}

@Composable
private fun ManagerRow(controller: DarkroomController, ms: MasksState, f: MaskShape, from: InstanceKey?, inverse: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    val name = Masks.shapeLabel(f)
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.touch).background(if (ms.selected == f.id) c.selected else c.panel)
            .clickable(role = Role.Button) { controller.launch { masks.selectShape(f.id) } }
            .semantics { contentDescription = "shape $name"; stateDescription = if (ms.selected == f.id) "shown on the photo" else "" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(sp.s2))
        DtIconImage(shapeIcon(f.type), null, c.text, DtTheme.sizes.icon, Modifier.padding(end = sp.s2))
        Column(Modifier.weight(1f)) {
            DtText(name, DtTheme.type.label, c.textStrong)
            if (f.users.size > 1) DtText(stringResource(R.string.msk_used_by, f.users.size), DtTheme.type.small, c.textMuted)
        }
        if (inverse) DtIconImage(DtIcon.Invert, null, c.textMuted, DtTheme.sizes.icon)
        DtIconButton(DtIcon.More, "more, $name", c.text, onClick = { masks.openSheet(MaskSheet.More(f.id, from)) })
    }
}

// ----------------------------------------------------------------------- drawing mode

private val HINTS = mapOf(
    ShapeType.BRUSH to AppText.t("drag on the photo to paint the mask"),
    ShapeType.CIRCLE to AppText.t("tap the photo to place the circle, drag to move it"),
    ShapeType.ELLIPSE to AppText.t("tap the photo to place the ellipse, drag to move it"),
    ShapeType.GRADIENT to AppText.t("tap the photo to place the line, drag to move it; the tinted side is below"),
    ShapeType.PATH to AppText.t("tap the photo to add a point"),
)

private val EDIT_HINTS = mapOf(
    ShapeType.BRUSH to AppText.t("drag on the photo to move the brush strokes"),
    ShapeType.CIRCLE to AppText.t("drag on the photo to move the circle"),
    ShapeType.ELLIPSE to AppText.t("drag on the photo to move the ellipse"),
    ShapeType.GRADIENT to AppText.t("drag on the photo to move the line"),
    ShapeType.PATH to AppText.t("drag a point of the path to move it"),
)

/** The tool panel that replaces the bottom panel while a shape is drawn. */
@Composable
fun DrawPanel(controller: DarkroomController, s: DarkroomState, d: DrawTool, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val masks = controller.masks
    Column(modifier.fillMaxWidth().background(c.panel).padding(horizontal = sp.page, vertical = sp.s2)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            DtText("${moduleOf(s, d.key)?.let { fullName(it) } ?: d.key.op} · ${if (d.editing != null) "edit " else ""}${d.type.key}", DtTheme.type.body, c.textStrong)
            DtText(if (d.editing != null) EDIT_HINTS[d.type] ?: "" else HINTS[d.type] ?: "", DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.hair), maxLines = 2)
            if (d.editing != null && d.usedBy > 1) DtText(stringResource(R.string.msk_used_by_d, d.usedBy), DtTheme.type.small, c.textStrong, Modifier.padding(bottom = sp.hair))
            val size = maskSlider(11, "size", 0.005, 0.5, 0.05, 100.0, 1, " %")
            val feather = maskSlider(12, "feather", 0.0, 0.5, 0.05, 100.0, 1, " %")
            val hardness = maskSlider(13, "hardness", 0.0, 1.0, 0.66, 100.0, 0, " %")
            val opacity = maskSlider(14, "opacity", 0.0, 1.0, 1.0, 100.0, 0, " %")
            val rotation = maskSlider(15, "rotation", -180.0, 180.0, 0.0, 1.0, 0, "°")
            val flatness = maskSlider(16, "flatness", 0.1, 1.0, 0.7, 100.0, 0, " %")
            val compression = maskSlider(17, "compression", 0.01, 1.0, 0.5, 100.0, 0, " %")
            val sliders = when (d.type) {
                ShapeType.BRUSH -> if (d.editing != null) emptyList() else listOf(size to d.size, hardness to d.hardness, opacity to d.opacity)
                ShapeType.CIRCLE -> listOf(size to d.size, feather to d.feather)
                ShapeType.ELLIPSE -> listOf(size to d.size, feather to d.feather, rotation to d.rotation, flatness to d.flatness)
                ShapeType.GRADIENT -> listOf(rotation to d.rotation, compression to d.compression)
                ShapeType.PATH -> emptyList()
            }
            for ((sl, v) in sliders) MaskSlider(sl, v, enabled = true, live = true) { masks.setDrawValue(sl.label ?: "", it) }
            Row(Modifier.fillMaxWidth().padding(vertical = sp.s1), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                when (d.type) {
                    ShapeType.BRUSH -> {
                        if (d.editing == null) DtTextButton(AppText.t("undo stroke"), { masks.undoStroke() }, Modifier.weight(1f), enabled = d.strokes.isNotEmpty(), compact = true)
                        DtTextButton(AppText.t("show mask"), { masks.toggleDrawShow() }, Modifier.weight(1f)
                            .semantics { stateDescription = if (d.showMask) "on" else "off" }, selected = d.showMask, compact = true)
                    }
                    ShapeType.PATH -> if (d.editing == null) {
                        DtTextButton(AppText.t("remove last point"), { masks.removeLastPoint() }, Modifier.weight(1f), enabled = d.points.isNotEmpty(), compact = true)
                        DtTextButton(AppText.t("close path"), { masks.closePath() }, Modifier.weight(1f), enabled = d.points.size >= 3 && !d.closed, compact = true)
                    } else Unit
                    else -> Unit
                }
            }
            DtText(AppText.t("two fingers move and zoom the photo"), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.hair))
        }
        Row(Modifier.fillMaxWidth().padding(top = sp.s1), horizontalArrangement = Arrangement.spacedBy(sp.s2)) {
            DtTextButton(stringResource(R.string.common_cancel), { masks.cancelDraw() }, Modifier.weight(1f))
            DtTextButton(stringResource(R.string.common_done), { controller.launch { masks.finishDraw() } }, Modifier.weight(1f), selected = d.canFinish, enabled = d.canFinish)
        }
    }
}

// ----------------------------------------------------------------------- sheets

@Composable
fun BoxScope.MasksOverlays(controller: DarkroomController, s: DarkroomState, ms: MasksState, tablet: Boolean) {
    val sheet = ms.sheet ?: return
    val masks = controller.masks
    val close = { masks.openSheet(null) }
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    val ro = s.readOnly
    fun form(id: Int) = ms.forms.firstOrNull { it.id == id }
    when (sheet) {
        // brief P8d item 7: "+ new mask": the module (the focused one first), then the shape or parametric
        MaskSheet.NewMaskModule -> Sheet(AppText.t("new mask on…"), close, maxW) {
            val all = masks.blendingModules()
            val first = all.sortedBy { if (it.key == s.expanded) 0 else 1 }
            for (m in first) SheetItem(fullName(m) + if (m.key == s.expanded) " · focused" else "", enabled = true, selected = m.key == s.expanded) {
                masks.openSheet(MaskSheet.NewMaskShape(m.key))
            }
        }
        is MaskSheet.NewMaskShape -> Sheet(AppText.t("new mask: draw a shape or use parametric"), close, maxW) {
            for (t in ShapeType.entries) SheetItem(t.key, enabled = true) { controller.launch { masks.newMask(sheet.key, t) } }
            // brief P10b: the object shape (AI)
            if (masks.objectAvailable()) SheetItem(stringResource(R.string.obj_add_object), enabled = true) { controller.launch { masks.newObjectMask(sheet.key) } }
            SheetItem(stringResource(R.string.btn_parametric), enabled = true) { controller.launch { masks.newMask(sheet.key, null) } }
        }
        MaskSheet.Modules -> Sheet(AppText.t("module whose mask to edit"), close, maxW) {
            for (m in masks.blendingModules()) {
                val marked = Masks.indicated(s.maskModes[m.key])
                SheetItem(fullName(m) + if (marked) " · mask" else "", enabled = true, selected = m.key == ms.key) {
                    controller.launch { masks.select(m.key) }
                }
            }
        }
        MaskSheet.BlendModes -> {
            val m = ms.module ?: return
            Sheet(AppText.t("blend mode"), close, maxW) {
                for (b in masks.blendModes(m.colorspace)) SheetItem(Masks.blendLabel(b), !ro, selected = b == m.blendMode) {
                    controller.launch { masks.setBlendMode(b) }
                }
            }
        }
        MaskSheet.Raster -> {
            val m = ms.module ?: return
            Sheet(stringResource(R.string.x7_add_raster_title), close, maxW) {
                RasterSourceItems(controller, m, ro)
            }
        }
        MaskSheet.Combine -> {
            val m = ms.module ?: return
            Sheet(AppText.t("combine shapes"), close, maxW) {
                for ((label, op) in Masks.COMBINE) SheetItem(label, !ro, selected = op == m.operator) { controller.launch { masks.setCombine(label) } }
            }
        }
        MaskSheet.Existing -> {
            val m = ms.module ?: return
            val members = m.members.map { it.id }.toSet()
            Sheet(AppText.t("use an existing shape"), close, maxW) {
                val usable = Masks.existingOffers(ms.forms, m)
                if (usable.isEmpty()) SheetSection(AppText.t("no shapes in this photo yet"))
                for (f in usable) {
                    val inIt = f.id in members
                    SheetItem(Masks.shapeLabel(f) + if (inIt) " · in this module" else "", enabled = !ro && !inIt, selected = inIt) {
                        controller.launch { masks.attach(f.id) }
                    }
                }
            }
        }
        is MaskSheet.More -> {
            val f = form(sheet.id) ?: return
            Sheet(Masks.shapeLabel(f), close, maxW) {
                SheetSection(if (f.users.isEmpty()) AppText.t("used by no module") else AppText.pluralOr(R.plurals.msk_used_by, f.users.size, "used by %d module", "used by %d modules"))
                if (masks.editable(f)) SheetItem(AppText.t("edit"), !ro) { controller.launch { masks.startEdit(f.id) } }
                SheetItem(stringResource(R.string.common_rename), !ro) { masks.openSheet(MaskSheet.Rename(f.id)) }
                SheetItem(AppText.t("use in another module…"), !ro) { masks.openSheet(MaskSheet.UseIn(f.id)) }
                if (!f.isGroup) SheetItem(stringResource(R.string.common_duplicate), !ro) { controller.launch { masks.duplicate(f.id, sheet.from) } }
                // P3d 2a: tree rows know their group: wrap, group together, remove from any group
                val g = sheet.group
                if (g != null) {
                    SheetItem(AppText.t("wrap in group"), !ro) { controller.launch { masks.wrapInGroup(g, f.id) } }
                    SheetItem(AppText.t("group together…"), !ro && (form(g)?.members?.size ?: 0) > 1) { masks.openSheet(MaskSheet.Together(g, f.id)) }
                }
                if (sheet.from != null) SheetItem(AppText.t("remove from this group"), !ro) { controller.launch { masks.detach(f.id, sheet.from) } }
                else if (g != null) SheetItem(AppText.t("remove from this group"), !ro) { controller.launch { masks.removeFrom(g, f.id) } }
                SheetItem(AppText.t("delete shape"), !ro && f.rootOf == null) { masks.openSheet(MaskSheet.Delete(f.id)) }
            }
        }
        is MaskSheet.Rename -> {
            val f = form(sheet.id) ?: return
            TextEntrySheet(stringResource(R.string.msk_rename, Masks.shapeLabel(f)), AppText.t("name of this shape"), f.name, number = false, onClose = close) { text ->
                if (text.isBlank()) AppText.t("a shape needs a name") else { controller.launch { masks.rename(f.id, text) }; null }
            }
        }
        is MaskSheet.UseIn -> {
            val f = form(sheet.id) ?: return
            Sheet(stringResource(R.string.msk_use_in, Masks.shapeLabel(f)), close, maxW) {
                for (m in masks.blendingModules()) {
                    val inIt = m.key in f.users
                    SheetItem(fullName(m) + if (inIt) " · uses it" else "", enabled = !ro && !inIt, selected = inIt) {
                        controller.launch { masks.attach(f.id, m.key) }
                    }
                }
            }
        }
        is MaskSheet.Operator, is MaskSheet.Together -> MaskTreeSheets(controller, ms, sheet, maxW, ro)
        is MaskSheet.Delete -> {
            val f = form(sheet.id) ?: return
            Sheet(stringResource(R.string.msk_delete_everywhere, Masks.shapeLabel(f)), close, maxW) {
                SheetItem(stringResource(R.string.common_delete), !ro) { controller.launch { masks.delete(f.id) } }
                SheetItem(stringResource(R.string.common_cancel), true, onClick = close)
            }
        }
    }
}

// ----------------------------------------------------------------------- on the photo

/** The colours and sizes of masks over the photo, from the tokens. */
class MaskLook(val fill: Color, val line: Color, val shadow: Color, val lineWidth: Dp, val handle: Dp, val fillAlpha: Float)

@Composable
fun maskLook() = MaskLook(DtTheme.colors.maskOverlay, DtTheme.colors.maskLine, DtTheme.colors.maskShadow,
    DtTheme.sizes.maskLine, DtTheme.sizes.maskHandle, DtTheme.alpha.maskFill)

/** A straight piece from (x0, y0) to (x1, y1), [width] wide (the screen rules keep lines to rectangles). */
internal fun DrawScope.segment(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Color, alpha: Float = 1f) {
    val dx = x1 - x0
    val dy = y1 - y0
    val length = sqrt(dx * dx + dy * dy)
    if (length <= 0f) return
    val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
    rotate(angle, Offset(x0, y0)) { drawRect(color, Offset(x0, y0 - width / 2), Size(length, width), alpha = alpha) }
}

internal fun DrawScope.line(pts: List<Offset>, closed: Boolean, look: MaskLook) {
    val w = look.lineWidth.toPx()
    val all = if (closed && pts.size > 2) pts + pts.first() else pts
    for (i in 1 until all.size) segment(all[i - 1].x, all[i - 1].y, all[i].x, all[i].y, w * 3, look.shadow, 0.6f)
    for (i in 1 until all.size) segment(all[i - 1].x, all[i - 1].y, all[i].x, all[i].y, w, look.line)
}

internal fun DrawScope.handle(p: Offset, look: MaskLook) {
    val h = look.handle.toPx()
    drawRect(look.shadow, Offset(p.x - h / 2 - 1, p.y - h / 2 - 1), Size(h + 2, h + 2))
    drawRect(look.line, Offset(p.x - h / 2, p.y - h / 2), Size(h, h))
}

/** A shape of the photo (tapped in the list) over the picture drawn at [left], [top], [w] x [h]. */
fun DrawScope.drawMaskOutline(o: ShapeOutline, left: Float, top: Float, w: Float, h: Float, look: MaskLook) {
    val pts = o.points.map { Offset(left + it.first.toFloat() * w, top + it.second.toFloat() * h) }
    clipRect(left, top, left + w, top + h) { line(pts, o.closed, look) }
}

/** The shape being drawn, in fractions of the picture drawn at [left], [top], [w] x [h]. */
fun DrawScope.drawDrawTool(d: DrawTool, left: Float, top: Float, w: Float, h: Float, look: MaskLook) {
    val side = min(w, h)
    fun at(p: Pair<Double, Double>) = Offset(left + p.first.toFloat() * w, top + p.second.toFloat() * h)
    clipRect(left, top, left + w, top + h) {
        when (d.type) {
            ShapeType.BRUSH -> {
                val strokes = d.strokes.map { it.points to it } + listOfNotNull(d.current?.let { it to null })
                for ((points, st) in strokes) {
                    val pts = points.map { at(it) }
                    val r = ((st?.size ?: d.size) * side).toFloat()
                    if (d.showMask) {
                        // the stroke drawn opaque into a layer that is then laid over at the stroke's opacity, so
                        // its overlapping pieces do not add up
                        val a = look.fillAlpha * (0.4f + 0.6f * (st?.hardness ?: d.hardness).toFloat()) * (st?.opacity ?: d.opacity).toFloat()
                        val canvas = drawContext.canvas
                        canvas.saveLayer(Rect(left, top, left + w, top + h), Paint().apply { alpha = a })
                        for (i in 1 until pts.size) segment(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, 2 * r, look.fill)
                        for (p in pts) drawOval(look.fill, Offset(p.x - r, p.y - r), Size(2 * r, 2 * r))
                        canvas.restore()
                    } else {
                        line(pts, false, look)
                    }
                }
            }
            ShapeType.CIRCLE, ShapeType.ELLIPSE -> {
                val cpt = d.center ?: return@clipRect
                val p = at(cpt)
                val rx = (d.size * side).toFloat()
                val ry = if (d.type == ShapeType.ELLIPSE) (d.size * d.flatness * side).toFloat() else rx
                val f = (d.feather * side).toFloat()
                val turn = if (d.type == ShapeType.ELLIPSE) d.rotation.toFloat() else 0f
                rotate(turn, p) {
                    drawOval(look.fill, Offset(p.x - rx, p.y - ry), Size(2 * rx, 2 * ry), alpha = look.fillAlpha)
                    drawOval(look.line, Offset(p.x - rx, p.y - ry), Size(2 * rx, 2 * ry), style = Stroke(look.lineWidth.toPx()))
                    if (f > 0f) drawOval(look.line, Offset(p.x - rx - f, p.y - ry - f), Size(2 * (rx + f), 2 * (ry + f)),
                        alpha = 0.6f, style = Stroke(look.lineWidth.toPx()))
                }
                handle(p, look)
            }
            ShapeType.GRADIENT -> {
                val cpt = d.center ?: return@clipRect
                val p = at(cpt)
                val far = 2 * max(w, h)
                rotate(d.rotation.toFloat(), p) {
                    // the tinted side below the line, fading over the compression's width
                    val band = max(1f, (d.compression * side).toFloat())
                    drawRect(look.fill, Offset(p.x - far, p.y + band), Size(2 * far, far), alpha = look.fillAlpha)
                    drawRect(look.fill, Offset(p.x - far, p.y), Size(2 * far, band), alpha = look.fillAlpha / 2)
                    segment(p.x - far, p.y, p.x + far, p.y, look.lineWidth.toPx() * 3, look.shadow, 0.6f)
                    segment(p.x - far, p.y, p.x + far, p.y, look.lineWidth.toPx(), look.line)
                }
                handle(p, look)
            }
            ShapeType.PATH -> {
                val pts = (d.points + listOfNotNull(d.pending)).map { at(it) }
                line(pts, d.closed, look)
                for (p in pts) handle(p, look)
            }
        }
    }
}

// ----------------------------------------------------------------------- brief X7: blending and raster masks

/** desktop's fulcrum slider (blend_gui.c): -18..18 EV, soft -3..3, 3 digits shown as 2 here. */
internal fun fulcrumSlider(label: String) = Control.Slider(
    id = 4, label = label, tooltip = null, hiddenByDefault = false, binding = Binding.Param("mask.fulcrum"),
    softMin = -Masks.FULCRUM_SOFT, softMax = Masks.FULCRUM_SOFT, hardMin = -Masks.FULCRUM_MAX, hardMax = Masks.FULCRUM_MAX,
    default = 0.0, step = 0.01, digits = 2, factor = 1.0, offset = 0.0, format = " EV", textDefault = null, integer = false,
)

/**
 * The entries of "add raster mask": the masks other instances offer, in pipe order. Those after this module are greyed
 * (desktop lists them in its menu but cannot use them: they are processed later); a switched-off source says so.
 */
@Composable
internal fun RasterSourceItems(controller: DarkroomController, m: ModuleMask, ro: Boolean) {
    val masks = controller.masks
    if (m.rasterSources.isEmpty()) {
        SheetSection(stringResource(R.string.x7_raster_none))
        return
    }
    val usable = m.rasterSources.filter { it.usable }
    val later = m.rasterSources.filter { !it.usable }
    for (src in usable) {
        val off = if (src.enabled) "" else " · " + stringResource(R.string.x7_raster_source_off)
        SheetItem(src.name + off, enabled = !ro) { controller.launch { masks.addRaster(src) } }
    }
    if (later.isNotEmpty()) {
        SheetSection(stringResource(R.string.x7_raster_later))
        for (src in later) SheetItem(src.name, enabled = false) {}
    }
}
