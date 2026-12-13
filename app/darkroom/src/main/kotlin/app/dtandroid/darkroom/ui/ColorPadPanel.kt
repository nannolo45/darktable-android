// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import app.dtandroid.darkroom.COLORCORRECTION_OP
import app.dtandroid.darkroom.ColorPads
import app.dtandroid.darkroom.R
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import app.dtandroid.ui.theme.DataDraw
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.PadDraw

/*
 * Brief X7: color correction's split-toning grid and monochrome's filter graph (desktop's drawing areas, control 0 of
 * both modules). Color correction: drag the dark point (shadows) or the bright point (highlights); a double tap on a
 * point sets it back to neutral, elsewhere it resets the module (desktop's double click). Monochrome: a tap or a drag
 * moves the filter; desktop's mouse wheel on the graph (filter size) is the "filter size" slider under it; a double tap
 * resets filter and size. Each drag is one history item (the controller's graph drag), as the curve editors.
 */

/** Monochrome's filter size slider (desktop: mouse wheel on the graph, 0.5 .. 3). */
internal fun monoSizeSlider(label: String) = Control.Slider(
    id = MONO_SIZE_CONTROL, label = label, tooltip = null, hiddenByDefault = false, binding = Binding.Param("size"),
    softMin = ColorPads.MONO_SIZE_MIN, softMax = ColorPads.MONO_SIZE_MAX, hardMin = ColorPads.MONO_SIZE_MIN, hardMax = ColorPads.MONO_SIZE_MAX,
    default = ColorPads.MONO_SIZE_DEFAULT, step = 0.1, digits = 2, factor = 1.0, offset = 0.0, format = "", textDefault = null, integer = false,
)

/** a control id the schema does not use (monochrome's schema has nodes 0 and 1) */
internal const val MONO_SIZE_CONTROL = 9001

@Composable
fun ColorPad(ctx: PanelContext) {
    val cc = ctx.module.op == COLORCORRECTION_OP
    val c = DtTheme.colors
    val sz = DtTheme.sizes
    val enabled = !ctx.readOnly
    // the drag in progress shows at once; the engine follows through the controller's graph drag
    var splitNow by remember(ctx.key) { mutableStateOf<ColorPads.Split?>(null) }
    var filterNow by remember(ctx.key) { mutableStateOf<ColorPads.Filter?>(null) }
    val split = splitNow ?: ColorPads.split(ctx.instance)
    val filter = filterNow ?: ColorPads.filter(ctx.instance)
    val currentSplit by rememberUpdatedState(split)
    val currentFilter by rememberUpdatedState(filter)
    var held by remember(ctx.key) { mutableStateOf(0) }
    val reachPx = with(androidx.compose.ui.platform.LocalDensity.current) { sz.touch.toPx() / 2f }
    val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { sz.curveGridLine.toPx() }
    val lineLook = c.curveLine
    val nodeLook = c.curveNode
    val lineW = with(androidx.compose.ui.platform.LocalDensity.current) { sz.curveLine.toPx() }
    val nodeR = with(androidx.compose.ui.platform.LocalDensity.current) { sz.curveNode.toPx() }
    val description = if (cc) stringResource(R.string.x7_cc_grid) else stringResource(R.string.x7_mono_graph)
    val state = if (cc) "shadows a %.1f b %.1f, highlights a %.1f b %.1f".format(split.loa, split.lob, split.hia, split.hib)
        else "a %.1f b %.1f size %.2f".format(filter.a, filter.b, filter.size)
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.widthIn(max = sz.curveMaxHeight).fillMaxWidth().aspectRatio(1f).background(c.curveBg).padding(DtTheme.space.s1)
                    .semantics { contentDescription = description; stateDescription = state }
                    .pointerInput(ctx.key, enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures(
                            onTap = { p ->
                                if (!cc) ctx.controller.curveCommit(ctx.key, ColorPads.monoWrites(fx(p, size), fy(p, size)))
                            },
                            onDoubleTap = { p ->
                                if (cc) {
                                    val which = ColorPads.nearest(currentSplit, fx(p, size), fy(p, size), (reachPx / size.width).toDouble())
                                    ctx.controller.curveCommit(ctx.key, ColorPads.ccReset(which, ColorPads.CC_DEFAULTS))
                                } else ctx.controller.curveCommit(ctx.key, ColorPads.monoReset())
                            },
                        )
                    }
                    .pointerInput(ctx.key, enabled) {
                        if (!enabled) return@pointerInput
                        detectDragGestures(
                            onDragStart = { p ->
                                if (cc) held = ColorPads.nearest(currentSplit, fx(p, size), fy(p, size), (reachPx / size.width).toDouble())
                                else filterNow = currentFilter
                            },
                            onDrag = { change, _ ->
                                val x = fx(change.position, size)
                                val y = fy(change.position, size)
                                if (cc) {
                                    if (held != 0) {
                                        val w = ColorPads.ccWrites(held, x, y)
                                        val s = currentSplit
                                        splitNow = if (held == 1) s.copy(loa = ColorPads.ccValue(x), lob = ColorPads.ccValue(y))
                                            else s.copy(hia = ColorPads.ccValue(x), hib = ColorPads.ccValue(y))
                                        ctx.controller.curveDrag(ctx.key, w)
                                    }
                                } else {
                                    filterNow = currentFilter.copy(a = ColorPads.monoValue(x), b = ColorPads.monoValue(y))
                                    ctx.controller.curveDrag(ctx.key, ColorPads.monoWrites(x, y))
                                }
                            },
                            onDragEnd = { ctx.controller.curveEnd(ctx.key); held = 0; splitNow = null; filterNow = null },
                            onDragCancel = { ctx.controller.curveEnd(ctx.key); held = 0; splitNow = null; filterNow = null },
                        )
                    }
                    .drawBehind {
                        val n = ColorPads.CELLS
                        val cells = (0 until n).map { j ->
                            (0 until n).map { i ->
                                val lab = if (cc) ColorPads.ccCell(i, j, split.saturation) else ColorPads.monoCell(i, j, filter)
                                DataDraw.lab(lab[0], lab[1], lab[2])
                            }
                        }
                        PadDraw.cells(this, cells, gapPx)
                        if (cc) {
                            val lx = ColorPads.ccFraction(split.loa).toFloat()
                            val ly = ColorPads.ccFraction(split.lob).toFloat()
                            val hx = ColorPads.ccFraction(split.hia).toFloat()
                            val hy = ColorPads.ccFraction(split.hib).toFloat()
                            PadDraw.line(this, lx, ly, hx, hy, lineLook, lineW)
                            // shadows dark, highlights bright, as desktop; the held one larger
                            PadDraw.point(this, lx, ly, if (held == 1) nodeR * 1.6f else nodeR, c.curveBg, nodeLook, lineW)
                            PadDraw.point(this, hx, hy, if (held == 2) nodeR * 1.6f else nodeR, nodeLook, c.curveBg, lineW)
                        } else {
                            PadDraw.ring(this, ColorPads.monoFraction(filter.a).toFloat(), ColorPads.monoFraction(filter.b).toFloat(),
                                ColorPads.monoRadius(filter.size).toFloat(), lineLook, lineW)
                        }
                    },
            )
        }
        DtText(if (cc) stringResource(R.string.x7_cc_hint) else stringResource(R.string.x7_mono_hint), DtTheme.type.small, c.textMuted,
            Modifier.padding(vertical = DtTheme.space.hair), maxLines = 3)
        if (!cc) SingleControl(monoSizeSlider(stringResource(R.string.x7_mono_size)), ctx, stringResource(R.string.x7_mono_size), disabled = !enabled)
    }
}

private fun fx(p: Offset, size: IntSize) = (p.x / size.width).toDouble().coerceIn(0.0, 1.0)
private fun fy(p: Offset, size: IntSize) = (1.0 - p.y / size.height).coerceIn(0.0, 1.0)
