// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.darkroom.CheckerNodes
import app.dtandroid.darkroom.CheckerUi
import app.dtandroid.darkroom.ColorChecker
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.launch

/*
 * Brief P6h item 4: color calibration's "calibrate with a color checker" section, hand-built at the schema's "chart" row
 * (nodes 59 to 61 inside the collapsible "calibrate with a color checker": chart, optimize for, patch scale). As on
 * desktop (profiling starts when the section opens), the chart's frame is on the photo while the section is open
 * (brief P6i item 3.1: the P6h switch "chart frame on the photo" is gone); the chart and "optimize for" as choice rows,
 * "patch scale" as a slider, then desktop's three buttons (recompute, validate, accept) and its report.
 */
private const val SL_SAFETY = 9601
private val safetySlider = maskSlider(SL_SAFETY, "patch scale", 0.0, 1.0, 0.5, 100.0, 0, "%")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CheckerRows(id: Int, ctx: PanelContext) {
    if (id != CheckerNodes.CHART) return
    val ck = ctx.controller.checker
    val u by ck.state.collectAsState()
    val scope = ctx.controller
    val c = DtTheme.colors
    val sp = DtTheme.space
    val on = u.started && u.key == ctx.key
    // the section is open while these rows are composed: the frame starts with them and goes with them
    LaunchedEffect(ctx.key, ctx.readOnly) { if (!ctx.readOnly) ck.setStarted(ctx.key, true) }
    DisposableEffect(ctx.key) { onDispose { ck.stop(ctx.key) } }
    if (!on) {
        u.note?.let { DtText(it, DtTheme.type.small, c.textStrong, maxLines = 3) }
        return
    }
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "color checker" }) {
        DtText("chart", DtTheme.type.label, c.textMuted, Modifier.padding(top = sp.s1))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
            u.charts.forEachIndexed { i, name ->
                DtTextButton(name, { scope.launch { ck.setChart(i) } }, selected = i == u.chart, enabled = !u.busy, compact = true)
            }
        }
        DtText("optimize for", DtTheme.type.label, c.textMuted, Modifier.padding(top = sp.s1))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
            CheckerNodes.OPTIMIZATIONS.forEachIndexed { i, name ->
                DtTextButton(name, { ck.setOptimization(i) }, selected = i == u.optimization, enabled = !u.busy, compact = true)
            }
        }
        MaskSlider(safetySlider, u.safety, !u.busy, live = false) { v -> scope.launch { ck.setSafety(v) } }
        DtText("move the frame's four corners onto the chart's corner marks", DtTheme.type.small, c.textMuted, maxLines = 2)
        Row(Modifier.fillMaxWidth().padding(vertical = sp.s1), horizontalArrangement = Arrangement.spacedBy(sp.s1)) {
            DtTextButton(stringResource(R.string.btn_recompute), { scope.launch { ck.calibrate() } }, enabled = !u.busy && u.box != null, icon = DtIcon.Refresh)
            DtTextButton(stringResource(R.string.btn_validate), { scope.launch { ck.validate() } }, enabled = !u.busy && u.box != null, icon = DtIcon.Softproof)
            DtTextButton(stringResource(R.string.btn_accept), { scope.launch { ck.accept() } }, enabled = !u.busy && u.profile != null, icon = DtIcon.Check)
        }
        u.report?.let {
            DtText(ColorChecker.plain(it), DtTheme.type.small, c.text, Modifier.semantics { contentDescription = "checker report" }, maxLines = 20)
        }
        u.note?.let { DtText(it, DtTheme.type.small, c.textStrong, maxLines = 3) }
    }
}

/** The chart's frame (lines and square corner handles, the crop tool's look) and the patches' sampling squares. */
fun DrawScope.drawChecker(u: CheckerUi, left: Float, top: Float, w: Float, h: Float, look: CropLook) {
    val b = u.live ?: u.box ?: return
    fun at(x: Double, y: Double) = Offset(left + x.toFloat() * w, top + y.toFloat() * h)
    val lw = look.frameLine.toPx()
    // a closed outline of four corners as four lines (screen rules: no free paths outside ui-icons)
    fun quad(q: List<Double>, col: androidx.compose.ui.graphics.Color, t: Float) {
        for (k in 0 until 4) {
            val a = at(q[2 * k], q[2 * k + 1]); val e = at(q[2 * ((k + 1) % 4)], q[2 * ((k + 1) % 4) + 1])
            segment(a.x, a.y, e.x, e.y, t, col)
        }
    }
    for ((col, t) in listOf(look.dim to lw * 3, look.frame to lw)) quad(b, col, t)
    // the squares only for the frame the engine placed them in (not while a corner moves)
    if (u.live == null) for (sq in u.patches) {
        if (sq.size < 8) continue
        quad(sq, look.grid, look.gridLine.toPx())
    }
    val hs = look.handleSize.toPx()
    for (k in 0 until 4) {
        val q = at(b[2 * k], b[2 * k + 1])
        drawRect(look.handleFill, Offset(q.x - hs / 2, q.y - hs / 2), Size(hs, hs))
        drawRect(look.handle, Offset(q.x - hs / 2, q.y - hs / 2), Size(hs, hs), style = Stroke(look.handleLine.toPx()))
    }
}
