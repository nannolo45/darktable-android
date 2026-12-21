// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import app.dtandroid.darkroom.LiqNode
import app.dtandroid.darkroom.LiqP
import app.dtandroid.darkroom.Liquify
import app.dtandroid.darkroom.LiquifyTool
import app.dtandroid.darkroom.LiquifyUi
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * Brief P6i: liquify's panel, as desktop's (liquify.c gui_init; the manual's "liquify" page): "warps|nodes count" and
 * the four tool buttons (node edit, curves, lines, points). The phone adds what desktop does with a modifier key on
 * the photo: for the line and curve tools the nodes placed so far with "finish" (desktop's right click) and "cancel";
 * for the selected node its warp type (a path's first node; desktop's ctrl+click on the strength handle), node type
 * (curve nodes; ctrl+click on the node), "line"/"curve" for the segment that ends at it (ctrl+alt+click on the path),
 * "add node" on that segment (ctrl+click on the path), "delete node" and "delete path" (right click).
 */

private fun toolIcon(t: LiquifyTool) = when (t) {
    LiquifyTool.NODE -> DtIcon.LiquifyNode
    LiquifyTool.CURVE -> DtIcon.LiquifyCurve
    LiquifyTool.LINE -> DtIcon.LiquifyLine
    LiquifyTool.POINT -> DtIcon.LiquifyPoint
}

private val WARP_TYPES = listOf("linear" to "linear", "radial_grow" to "radial grow", "radial_shrink" to "radial shrink")
private val NODE_TYPES = listOf("autosmooth" to "autosmooth", "cusp" to "cusp", "smooth" to "smooth", "symmetrical" to "symmetrical")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiquifyPanel(ctx: PanelContext) {
    val lq = ctx.controller.liquify
    val u by lq.state.collectAsState()
    val c = DtTheme.colors
    val sp = DtTheme.space
    val ro = ctx.readOnly
    val scope = ctx.controller
    Row(Modifier.fillMaxWidth().padding(vertical = sp.s1), verticalAlignment = Alignment.CenterVertically) {
        DtText("warps|nodes count:", DtTheme.type.label, c.textMuted, Modifier.weight(1f))
        DtText(u.label, DtTheme.type.label, c.text, Modifier.semantics { contentDescription = "warps|nodes count: ${u.label}" })
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
        for (t in LiquifyTool.entries) {
            val on = u.tool == t
            Column(
                Modifier.weight(1f).height(DtTheme.sizes.shapeButton).background(if (on) c.selected else c.raised)
                    .pointerInput(t, ro) { if (!ro) detectTapGestures(onTap = { lq.setTool(t) }) }
                    .semantics { role = Role.Button; contentDescription = t.label; stateDescription = if (on) "on" else "off" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                DtIconImage(toolIcon(t), null, if (ro) c.textDisabled else if (on) c.textBright else c.textStrong, DtTheme.sizes.icon)
                DtText(t.key, DtTheme.type.small, if (ro) c.textDisabled else c.text)
            }
        }
    }
    val hint = when (u.tool) {
        LiquifyTool.POINT -> AppText.t("add point: press on the photo and drag the strength; pinch a selected node for its size")
        LiquifyTool.LINE -> AppText.t("add line: tap a node at a time, then finish")
        LiquifyTool.CURVE -> AppText.t("add curve: tap a node at a time, then finish")
        LiquifyTool.NODE -> AppText.t("drag a handle; tap a node to select it; long press a node to delete it; two fingers on a selected node: its size")
        null -> AppText.t("use a tool to add warps")
    }
    DtText(hint, DtTheme.type.small, c.textMuted, Modifier.padding(vertical = sp.s1), maxLines = 3)
    if (u.tool == LiquifyTool.LINE || u.tool == LiquifyTool.CURVE) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sp.s1), verticalAlignment = Alignment.CenterVertically) {
            DtText(stringResource(R.string.lq_nodes_placed, u.path.size), DtTheme.type.label, c.text, Modifier.weight(1f))
            DtTextButton(stringResource(R.string.btn_finish), { scope.launch { lq.finishPath() } }, enabled = !ro && !u.busy && u.path.size >= 2)
            DtTextButton(stringResource(R.string.common_cancel), { lq.cancelPath() }, enabled = u.path.isNotEmpty())
        }
    }
    val sel = u.selected?.let { u.nodes.getOrNull(it) }
    if (u.tool == LiquifyTool.NODE && sel != null) SelectedNode(lq, u, sel, ro)
    u.note?.let { DtText(it, DtTheme.type.small, c.textStrong, maxLines = 3) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedNode(lq: Liquify, u: LiquifyUi, n: LiqNode, ro: Boolean) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val en = !ro && !u.busy
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "selected node" }) {
        DtText(stringResource(R.string.lq_selected, n.kind), DtTheme.type.label, c.textStrong, Modifier.padding(top = sp.s1))
        if (n.kind == "move") {
            DtText(AppText.t("warp type"), DtTheme.type.small, c.textMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                for ((k, label) in WARP_TYPES) DtTextButton(label, { scope.launch { lq.setWarpType(n.index, k) } }, selected = n.warpType == k, enabled = en, compact = true)
            }
        }
        if (n.kind == "curve") {
            DtText(AppText.t("node type"), DtTheme.type.small, c.textMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
                for ((k, label) in NODE_TYPES) DtTextButton(label, { scope.launch { lq.setNodeType(n.index, k) } }, selected = n.nodeType == k, enabled = en, compact = true)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s1), modifier = Modifier.padding(top = sp.s1)) {
            if (n.prev >= 0) {
                DtTextButton(if (n.kind == "curve") stringResource(R.string.btn_make_line) else stringResource(R.string.btn_make_curve), { scope.launch { lq.toggleSegment(n.index) } }, enabled = en, compact = true)
                DtTextButton(AppText.t("add node"), { scope.launch { lq.addNodeBefore(n.index) } }, enabled = en && u.count < u.max, compact = true)
            }
            DtTextButton(AppText.t("delete node"), { scope.launch { lq.delete(n.index, path = false) } }, enabled = en, compact = true)
            if (n.prev >= 0 || n.next >= 0) DtTextButton(AppText.t("delete path"), { scope.launch { lq.delete(n.index, path = true) } }, enabled = en, compact = true)
        }
    }
}

/** What the overlay draws with (tokens). */
class LiquifyLook(val line: Color, val shadow: Color, val selected: Color, val radius: Color, val lineWidth: Dp, val handle: Dp, val radiusAlpha: Float)

@Composable
fun liquifyLook() = LiquifyLook(DtTheme.colors.maskLine, DtTheme.colors.maskShadow, DtTheme.colors.accent, DtTheme.colors.maskOverlay,
    DtTheme.sizes.maskLine, DtTheme.sizes.maskHandle, DtTheme.alpha.maskFill)

private const val RING_STEPS = 48
private const val CURVE_STEPS = 24
private const val ARROW_HEAD = 0.25f // of the arrow's length, at most three handles
private const val ARROW_TURN = 0.45

/**
 * The nodes over the picture drawn at [left], [top], [w] x [h], as desktop's _draw_paths: the radius circles, the
 * path's lines and curves, the strength arrows, the centres; with the node tool the radius handles, the control points
 * of curve nodes that are not autosmooth (with their lines), and the selected node's feathering handles; the new
 * point and the line or curve being placed.
 */
fun DrawScope.drawLiquify(u: LiquifyUi, nodes: List<LiqNode>, left: Float, top: Float, w: Float, h: Float, look: LiquifyLook) {
    fun at(p: LiqP) = Offset(left + p.first.toFloat() * w, top + p.second.toFloat() * h)
    val lw = look.lineWidth.toPx()
    val hs = look.handle.toPx()
    fun seg(a: Offset, b: Offset, col: Color = look.line, width: Float = lw) {
        segment(a.x, a.y, b.x, b.y, width * 3, look.shadow, 0.6f)
        segment(a.x, a.y, b.x, b.y, width, col)
    }
    fun square(p: Offset, col: Color, size: Float = hs) {
        drawRect(look.shadow, Offset(p.x - size / 2 - 1, p.y - size / 2 - 1), Size(size + 2, size + 2))
        drawRect(col, Offset(p.x - size / 2, p.y - size / 2), Size(size, size))
    }
    fun ring(c: Offset, r: Float, col: Color, alpha: Float = 1f) {
        var prev = Offset(c.x + r, c.y)
        for (i in 1..RING_STEPS) {
            val a = 2 * Math.PI * i / RING_STEPS
            val q = Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
            segment(prev.x, prev.y, q.x, q.y, lw, col, alpha)
            prev = q
        }
    }
    fun arrow(from: Offset, to: Offset, col: Color) {
        seg(from, to, col)
        val l = hypot((to.x - from.x).toDouble(), (to.y - from.y).toDouble()).toFloat()
        if (l <= 0f) return
        val head = minOf(l * ARROW_HEAD, hs * 3)
        val a = atan2((from.y - to.y).toDouble(), (from.x - to.x).toDouble())
        for (s in listOf(-ARROW_TURN, ARROW_TURN)) {
            val e = Offset(to.x + head * cos(a + s).toFloat(), to.y + head * sin(a + s).toFloat())
            seg(to, e, col)
        }
    }
    val nodeTool = u.tool == LiquifyTool.NODE
    // radius circles first (desktop's lowest layer)
    for (n in nodes) {
        val c = at(n.center)
        val r = hypot((n.radius.first - n.center.first) * w, (n.radius.second - n.center.second) * h).toFloat()
        ring(c, r, look.radius, look.radiusAlpha)
        ring(c, r, if (u.selected == n.index) look.selected else look.line, 0.5f)
    }
    // the paths
    for (n in nodes) {
        val p = nodes.getOrNull(n.prev) ?: continue
        if (n.kind == "curve" && n.ctrl1 != null && n.ctrl2 != null) {
            var a = at(p.center)
            for (i in 1..CURVE_STEPS) {
                val b = at(Liquify.segmentPoint(p, n, i.toDouble() / CURVE_STEPS))
                seg(a, b)
                a = b
            }
        } else seg(at(p.center), at(n.center))
    }
    // handles
    for (n in nodes) {
        val c = at(n.center)
        val col = if (u.selected == n.index) look.selected else look.line
        arrow(c, at(n.strength), col)
        if (nodeTool) {
            square(at(n.radius), col)
            val prev = nodes.getOrNull(n.prev)
            if (n.kind == "curve") {
                if (prev != null && prev.nodeType != "autosmooth") n.ctrl1?.let { seg(at(prev.center), at(it), col, lw / 2); square(at(it), col, hs * 0.75f) }
                if (n.nodeType != "autosmooth") n.ctrl2?.let { seg(c, at(it), col, lw / 2); square(at(it), col, hs * 0.75f) }
            }
            if (u.selected == n.index) for (k in 1..2) square(at(Liquify.hardness(n, k)), look.selected, hs * 0.75f)
        }
        square(c, col, hs * 1.25f)
    }
    // what is being made
    u.newPoint?.let { (c, s) -> arrow(at(c), at(s), look.selected); square(at(c), look.selected, hs * 1.25f) }
    for (i in u.path.indices) {
        if (i > 0) seg(at(u.path[i - 1]), at(u.path[i]), look.selected)
        square(at(u.path[i]), look.selected, hs * 1.25f)
    }
}
