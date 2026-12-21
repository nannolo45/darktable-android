// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.graph

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.ColorMath
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.PanelContext
import app.dtandroid.ui.theme.DataDraw
import app.dtandroid.ui.theme.DtTheme
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

const val COLORMAPPING_OP = "colormapping"

/** colormapping.c's two drawing areas: node 1 shows the source clusters, node 3 the target clusters. */
const val COLORMAPPING_SOURCE_NODE = 1

/**
 * darktable 5.8 parity: color mapping's clusters as the engine's `clusters` action gives them. [grids] holds, per
 * cluster, the nine colours of desktop's 3x3 grid (row = b step, column = a step), already in sRGB through desktop's
 * own Lab transform; null when the side is not acquired.
 */
data class ColorMappingClusters(
    val n: Int,
    val source: List<List<String>>?,
    val target: List<List<String>>?,
    val sourceRemembered: Boolean,
) {
    companion object {
        private fun side(e: JsonElement?): List<List<String>>? {
            val o = e as? JsonObject ?: return null
            val grid = o["grid"] as? JsonArray ?: return null
            return grid.map { cl -> (cl as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList() }
        }

        fun parse(e: JsonElement?): ColorMappingClusters? {
            val o = e as? JsonObject ?: return null
            val n = (o["n"] as? JsonPrimitive)?.intOrNull ?: return null
            return ColorMappingClusters(n, side(o["source"]), side(o["target"]),
                (o["source_remembered"] as? JsonPrimitive)?.contentOrNull == "true")
        }
    }
}

/**
 * colormapping.c cluster_preview_draw: a strip three times as wide as high on desktop's dark background, the n
 * clusters side by side with a small gap, each a 3x3 grid of colours (a and b at mean - sd, mean, mean + sd, L 53.39).
 * A side not acquired yet shows grey grids, as desktop draws zero means and deviations. Read again whenever the
 * parameters change.
 */
@Composable
fun ColorMappingGraph(ctx: PanelContext, nodeId: Int) {
    val source = nodeId == COLORMAPPING_SOURCE_NODE
    var clusters by remember(ctx.key) { mutableStateOf<ColorMappingClusters?>(null) }
    var failed by remember(ctx.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(ctx.key, ctx.instance.params) {
        try {
            clusters = ColorMappingClusters.parse(ctx.controller.engineRead { it.moduleAction(COLORMAPPING_OP, ctx.key.priority, "clusters") })
            failed = null
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            failed = (x as? app.dtandroid.engine.api.EngineException)?.detail ?: x.message
        }
    }
    val bg = DtTheme.band.bg
    val grey = DataDraw.lab(53.390011, 0.0, 0.0)
    val density = LocalDensity.current
    val insetPx = with(density) { DtTheme.space.s1.toPx() }
    val sepPx = with(density) { DtTheme.space.s1.toPx() } / 2f
    val cellGapPx = with(density) { DtTheme.space.s1.toPx() } / 8f
    val k = clusters
    val grids = if (source) k?.source else k?.target
    val description = stringResource(if (source) R.string.cm_graph_source else R.string.cm_graph_target)
    val what = stringResource(when {
        grids == null -> R.string.cm_graph_empty
        source && k?.sourceRemembered == true -> R.string.cm_graph_remembered
        else -> R.string.cm_graph_acquired
    })
    val state = if (k != null) stringResource(R.string.cm_graph_state, k.n, what) else ""
    Box(
        Modifier.fillMaxWidth().aspectRatio(3f)
            .semantics { contentDescription = description; stateDescription = state }
            .drawBehind {
                drawRect(bg)
                val kk = k ?: return@drawBehind
                val n = kk.n.coerceIn(0, 5)
                if (n == 0) return@drawBehind
                val width = size.width - 2 * insetPx
                val height = size.height - 2 * insetPx
                val qwd = (width - (n - 1) * sepPx) / n
                for (cl in 0 until n) {
                    val x0 = insetPx + cl * (qwd + sepPx)
                    val cells = grids?.getOrNull(cl)
                    for (j in 0..2) for (i in 0..2) {
                        val color = cells?.getOrNull(j * 3 + i)?.let { ColorMath.parseHex(it) }?.let { DataDraw.rgb(it.r, it.g, it.b) } ?: grey
                        drawRect(color, Offset(x0 + qwd * i / 3f, insetPx + height * j / 3f),
                            Size(qwd / 3f - cellGapPx, height / 3f - cellGapPx))
                    }
                }
            },
    )
    failed?.let { DtText(it, DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2) }
}
