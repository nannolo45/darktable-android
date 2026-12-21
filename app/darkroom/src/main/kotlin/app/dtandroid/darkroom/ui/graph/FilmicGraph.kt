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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * filmic rgb's read-only curve graph in desktop's default "look only" view (filmicrgb.c `dt_iop_tonecurve_draw`): the
 * spline from the engine's `curve` action (log-normalized scene on x, display in log/gamma space on y), drawn in the
 * second colour where it leaves the black-white range as desktop draws it orange, the five nodes (black, toe, grey,
 * shoulder, white) and the latitude bounds as marks. Read again whenever the parameters change. Desktop's other views
 * and text labels are left out (the sliders carry the numbers).
 */
data class FilmicCurve(
    /** x, y, out of range */
    val points: List<Triple<Double, Double, Boolean>>,
    val nodes: List<Pair<Double, Double>>,
    val latitude: Pair<Double, Double>?,
    val contrastClamped: Boolean,
) {
    /** the curve split where it enters or leaves the out-of-range state: (segment, out of range) */
    fun segments(): List<Pair<List<Pair<Double, Double>>, Boolean>> {
        val out = ArrayList<Pair<List<Pair<Double, Double>>, Boolean>>()
        var cur = ArrayList<Pair<Double, Double>>()
        var state: Boolean? = null
        for ((x, y, o) in points) {
            if (state != null && o != state) {
                cur.add(x to y)  // joined: each segment ends where the next begins
                out.add(cur to state)
                cur = ArrayList()
            }
            cur.add(x to y)
            state = o
        }
        if (cur.size > 1 && state != null) out.add(cur to state)
        return out
    }

    companion object {
        fun parse(e: JsonElement?): FilmicCurve? {
            val o = e as? JsonObject ?: return null
            fun num(x: JsonElement?) = (x as? JsonPrimitive)?.doubleOrNull
            val pts = (o["points"] as? JsonArray)?.mapNotNull { p ->
                val a = p as? JsonArray ?: return@mapNotNull null
                val x = num(a.getOrNull(0)); val y = num(a.getOrNull(1))
                if (x == null || y == null) null else Triple(x, y, (a.getOrNull(2) as? JsonPrimitive)?.booleanOrNull ?: false)
            } ?: return null
            val nodes = (o["nodes"] as? JsonArray)?.mapNotNull { p ->
                val a = p as? JsonArray ?: return@mapNotNull null
                val x = num(a.getOrNull(0)); val y = num(a.getOrNull(1))
                if (x == null || y == null) null else x to y
            } ?: emptyList()
            val lat = (o["latitude"] as? JsonArray)?.let { a -> num(a.getOrNull(0))?.let { lo -> num(a.getOrNull(1))?.let { hi -> lo to hi } } }
            return FilmicCurve(pts, nodes, lat, (o["contrast_clamped"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }
    }
}

const val FILMIC_OP = "filmicrgb"

@Composable
fun FilmicGraph(ctx: PanelContext) {
    var curve by remember(ctx.key) { mutableStateOf<FilmicCurve?>(null) }
    var failed by remember(ctx.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(ctx.key, ctx.instance.params) {
        try {
            curve = FilmicCurve.parse(ctx.controller.engineRead { it.moduleAction(FILMIC_OP, ctx.key.priority, "curve") })
            failed = null
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            failed = (x as? app.dtandroid.engine.api.EngineException)?.detail ?: x.message
        }
    }
    val band = DtTheme.band
    val c = DtTheme.colors
    val insetPx = with(LocalDensity.current) { DtTheme.space.s1.toPx() }
    val description = stringResource(R.string.x10_filmic_graph)
    Box(
        Modifier.widthIn(max = DtTheme.sizes.curveMaxHeight).fillMaxWidth().aspectRatio(1f)
            .semantics { contentDescription = description; stateDescription = curve?.let { "%d points".format(it.points.size) } ?: "" }
            .drawBehind {
                val k = curve ?: return@drawBehind
                val lines = ArrayList<BandLine>()
                lines += BandLine(floatArrayOf(0f, 0f, 1f, 1f), faded = true)
                for ((seg, out) in k.segments())
                    lines += BandLine(seg.flatMap { listOf(it.first.toFloat(), it.second.toFloat()) }.toFloatArray(), second = out)
                val nodes = if (k.nodes.isEmpty()) emptyList()
                    else listOf(BandNodes(k.nodes.map { it.first.toFloat() }.toFloatArray(), k.nodes.map { it.second.toFloat() }.toFloatArray()))
                val marks = k.latitude?.let { listOf(BandMark(it.first.toFloat()), BandMark(it.second.toFloat())) } ?: emptyList()
                BandDraw.draw(this, band, BandFrame(lines, nodes, gridX = 4, gridY = 4, baseY = null, marks = marks), insetPx, 0f)
            },
    )
    if (curve?.contrastClamped == true) DtText(stringResource(R.string.x10_filmic_clamped), DtTheme.type.small, c.textMuted, maxLines = 2)
    failed?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 2) }
}
