// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.graph

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.PanelContext
import app.dtandroid.ui.theme.BandDraw
import app.dtandroid.ui.theme.BandFrame
import app.dtandroid.ui.theme.BandLine
import app.dtandroid.ui.theme.BandMark
import app.dtandroid.ui.theme.BandNodes
import app.dtandroid.ui.theme.DtTheme
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * Brief X7: AgX's read-only curve graph ("show curve", agx.c `_agx_draw_curve`): the curve the pipe renders from the
 * engine's `curve` action, the diagonal faint, the EV guides as vertical lines (every whole EV between the black and
 * white relative exposure), the pivot as a node, and the toe / shoulder sections desktop overdraws as a warning in the
 * second colour. Read again whenever the parameters change. Desktop's text labels are left out (the sliders carry the
 * numbers).
 */
data class AgxCurve(
    val points: List<Pair<Double, Double>>,
    val blackEv: Double,
    val whiteEv: Double,
    val gamma: Double,
    val pivot: Pair<Double, Double>?,
    val toeEnd: Double?,
    val shoulderStart: Double?,
) {
    /** x of every whole EV between black and white (agx.c's vertical guides) */
    fun evGuides(): List<Double> {
        val range = whiteEv - blackEv
        if (range <= 1e-6) return emptyList()
        return (ceil(blackEv).toInt()..floor(whiteEv).toInt()).map { ((it - blackEv) / range).coerceIn(0.0, 1.0) }
    }

    /** y of desktop's linear output guides (0.18 / 16 .. 1) before the gamma */
    fun linearGuides(): List<Double> =
        listOf(0.18 / 16, 0.18 / 8, 0.18 / 4, 0.18 / 2, 0.18, 0.18 * 2, 0.18 * 4, 1.0).map { it.pow(1.0 / gamma) }

    companion object {
        fun parse(e: JsonElement?): AgxCurve? {
            val o = e as? JsonObject ?: return null
            fun d(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull
            fun pair(x: JsonElement?) = (x as? JsonArray)?.takeIf { it.size >= 2 }?.let {
                val a = (it[0] as? JsonPrimitive)?.doubleOrNull
                val b = (it[1] as? JsonPrimitive)?.doubleOrNull
                if (a != null && b != null) a to b else null
            }
            val pts = (o["points"] as? JsonArray)?.mapNotNull { pair(it) } ?: return null
            return AgxCurve(pts, d("black_relative_ev") ?: -10.0, d("white_relative_ev") ?: 6.5, d("curve_gamma") ?: 2.2,
                pair(o["pivot"]), d("toe_warning_end"), d("shoulder_warning_start"))
        }
    }
}

const val AGX_OP = "agx"

@Composable
fun AgxGraph(ctx: PanelContext) {
    var curve by remember(ctx.key) { mutableStateOf<AgxCurve?>(null) }
    var failed by remember(ctx.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(ctx.key, ctx.instance.params) {
        try {
            curve = AgxCurve.parse(ctx.controller.engineRead { it.moduleAction(AGX_OP, ctx.key.priority, "curve") })
            failed = null
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            failed = (x as? app.dtandroid.engine.api.EngineException)?.detail ?: x.message
        }
    }
    val band = DtTheme.band
    val c = DtTheme.colors
    val insetPx = with(LocalDensity.current) { DtTheme.space.s1.toPx() }
    val description = stringResource(R.string.x7_agx_graph)
    Box(
        Modifier.widthIn(max = DtTheme.sizes.curveMaxHeight).fillMaxWidth().aspectRatio(1f)
            .semantics { contentDescription = description; stateDescription = curve?.let { "%d points".format(it.points.size) } ?: "" }
            .drawBehind {
                val k = curve ?: return@drawBehind
                fun line(from: Double, to: Double, second: Boolean) = k.points.filter { it.first >= from - 1e-9 && it.first <= to + 1e-9 }
                    .flatMap { listOf(it.first.toFloat(), it.second.toFloat()) }.toFloatArray()
                val lines = ArrayList<BandLine>()
                lines += BandLine(floatArrayOf(0f, 0f, 1f, 1f), faded = true)
                for (y in k.linearGuides()) lines += BandLine(floatArrayOf(0f, y.toFloat(), 1f, y.toFloat()), color = c.curveGrid)
                lines += BandLine(line(0.0, 1.0, false))
                k.toeEnd?.let { lines += BandLine(line(0.0, it, true), second = true) }
                k.shoulderStart?.let { lines += BandLine(line(it, 1.0, true), second = true) }
                val nodes = k.pivot?.let { listOf(BandNodes(floatArrayOf(it.first.toFloat()), floatArrayOf(it.second.toFloat()))) } ?: emptyList()
                BandDraw.draw(this, band, BandFrame(lines, nodes, gridX = 1, gridY = 1, baseY = null,
                    marks = k.evGuides().map { BandMark(it.toFloat()) }), insetPx, 0f)
            },
    )
    failed?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 2) }
}
