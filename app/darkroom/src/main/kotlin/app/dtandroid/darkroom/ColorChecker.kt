// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.hypot

/*
 * Brief P6h item 4: color calibration's "calibrate with a color checker" (the manual's color calibration page, section
 * "extracting settings using a color checker"; darktable's channelmixerrgb.c). While the section is open the chart's
 * frame is on the photo (desktop's is_profiling_started, set when the section opens; brief P6i: no switch): four corners (desktop's box, top left, top right, bottom right,
 * bottom left) a finger moves one at a time (mouse_moved: the node near the pointer), and the patches' sampling squares
 * the engine places through desktop's homography. "chart", "optimize for" and "patch scale" are desktop's preferences
 * (darkroom/modules/channelmixerrgb/...), kept here for the app's run. "recompute" (desktop's calibrate) keeps the frame
 * in the parameters and solves the profile on the module's input (engine checker_calibrate, desktop's
 * _extract_color_checker); "validate" measures the output (checker_validate); "accept" writes the solved profile
 * (checker_accept: one history item). The report is desktop's own text.
 */

const val CHANNELMIXERRGB_OP = "channelmixerrgb"

object CheckerNodes {
    /** the schema's "chart", "optimize for" and "patch scale" rows: the hand-built section stands at the first */
    const val CHART = 59
    const val OPTIMIZE = 60
    const val SAFETY = 61
    fun handles(id: Int) = id == CHART || id == OPTIMIZE || id == SAFETY

    /** desktop's "optimize for" list (gui_init), in its order (dt_solving_strategy_t) */
    val OPTIMIZATIONS = listOf("none", "neutral colors", "saturated colors", "skin and soil colors", "foliage colors",
        "sky and water colors", "average delta E", "maximum delta E")
}

data class CheckerUi(
    val key: InstanceKey? = null,
    /** the section is open: the frame on the photo */
    val started: Boolean = false,
    val charts: List<String> = emptyList(),
    val chart: Int = 1,
    val optimization: Int = 0,
    val safety: Double = 0.5,
    /** the four corners, x0 y0 .. x3 y3, fractions of the picture */
    val box: List<Double>? = null,
    /** the patches' sampling squares, four corners each */
    val patches: List<List<Double>> = emptyList(),
    /** the corner a finger holds (0..3), -1 none; [live]: the frame while it moves */
    val dragging: Int = -1,
    val live: List<Double>? = null,
    val report: String? = null,
    /** the profile "recompute" solved, for "accept" */
    val profile: JsonObject? = null,
    val busy: Boolean = false,
    val note: String? = null,
)

class ColorChecker internal constructor(private val c: DarkroomController) {
    private val _state = MutableStateFlow(CheckerUi())
    val state: StateFlow<CheckerUi> = _state.asStateFlow()
    private var from: Pair<Double, Double>? = null

    fun wanted(s: DarkroomState): InstanceKey? =
        s.expanded?.takeIf { it.op == CHANNELMIXERRGB_OP && s.info != null && !s.loading && !s.readOnly }

    /** Whether the photo shows the frame and takes a finger near a corner. */
    fun active(s: DarkroomState, u: CheckerUi = _state.value): Boolean =
        u.started && u.key != null && u.key == wanted(s) && u.box != null && !s.before && s.cropTool == null

    fun reset() { _state.value = CheckerUi(); from = null }

    private fun noteOf(x: Exception) = (x as? EngineException)?.detail ?: x.message

    /** The section closed (its rows left the panel): the frame goes. */
    fun stop(key: InstanceKey) {
        if (_state.value.key == key) { from = null; _state.update { it.copy(started = false, dragging = -1, live = null) } }
    }

    /** The section opened (desktop starts profiling when "calibrate with a color checker" opens). */
    suspend fun setStarted(key: InstanceKey, on: Boolean) {
        if (!on) { _state.update { it.copy(started = false, dragging = -1, live = null) }; return }
        if (_state.value.key != key) _state.value = CheckerUi(key = key)
        try {
            val l = c.engineRead { e -> e.moduleAction(key.op, key.priority, "checker_list", JsonObject(emptyMap())) } as? JsonObject
            val names = (l?.get("charts") as? JsonArray)?.mapNotNull { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.content } ?: emptyList()
            _state.update { u ->
                u.copy(key = key, started = true, charts = names,
                    chart = if (u.charts.isEmpty()) c.panelMemory.int(CHART)?.takeIf { it in names.indices } ?: (l?.get("chart") as? JsonPrimitive)?.intOrNull ?: u.chart else u.chart,
                    optimization = if (u.charts.isEmpty()) c.panelMemory.int(OPTIMIZATION)?.takeIf { it in CheckerNodes.OPTIMIZATIONS.indices } ?: (l?.get("optimization") as? JsonPrimitive)?.intOrNull ?: u.optimization else u.optimization,
                    safety = if (u.charts.isEmpty()) c.panelMemory.number(SAFETY)?.takeIf { it in 0.0..1.0 } ?: (l?.get("safety") as? JsonPrimitive)?.doubleOrNull ?: u.safety else u.safety, note = null)
            }
            refreshBox(null)
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(key = key, started = false, note = noteOf(x)) }
        }
    }

    private fun args(u: CheckerUi, box: List<Double>?): JsonObject = buildJsonObject {
        put("chart", u.chart)
        put("optimization", u.optimization)
        put("safety", u.safety)
        if (box != null) putJsonArray("box") { box.forEach { add(JsonPrimitive(it)) } }
    }

    /** The frame (given, or the parameters' / desktop's first) and its patches from the engine; nothing written. */
    private suspend fun refreshBox(box: List<Double>?) {
        val u = _state.value
        val key = u.key ?: return
        try {
            val r = c.engineRead { e -> e.moduleAction(key.op, key.priority, "checker_box", args(u, box)) } as? JsonObject
            _state.update { it.copy(box = nums(r?.get("box")) ?: box ?: it.box, patches = (r?.get("patches") as? JsonArray)?.mapNotNull { nums(it) } ?: emptyList()) }
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(note = noteOf(x)) }
        }
    }

    suspend fun setChart(i: Int) { c.panelMemory.set(CHART, i); _state.update { it.copy(chart = i, profile = null, report = null) }; refreshBox(_state.value.box) }
    fun setOptimization(i: Int) { c.panelMemory.set(OPTIMIZATION, i); _state.update { it.copy(optimization = i.coerceIn(0, CheckerNodes.OPTIMIZATIONS.size - 1)) } }
    suspend fun setSafety(v: Double) { c.panelMemory.set(SAFETY, v); _state.update { it.copy(safety = v.coerceIn(0.0, 1.0)) }; refreshBox(_state.value.box) }

    // ------------------------------------------------------------------ the corners on the photo

    fun touchDown(x: Double, y: Double, rx: Double, ry: Double): Boolean {
        val u = _state.value
        val b = u.box ?: return false
        if (!u.started || c.state.value.readOnly) return false
        val k = corner(b, x, y, rx, ry)
        if (k < 0) return false
        from = x to y
        _state.update { it.copy(dragging = k, live = b) }
        return true
    }

    fun touchMove(x: Double, y: Double) {
        val u = _state.value
        val f = from ?: return
        val b = u.box ?: return
        if (u.dragging < 0) return
        _state.update { it.copy(live = moved(b, u.dragging, x - f.first, y - f.second)) }
    }

    fun touchUp() {
        val live = _state.value.live
        from = null
        _state.update { it.copy(dragging = -1, live = null, box = live ?: it.box) }
        if (live != null) c.launch { refreshBox(live) }
    }

    fun touchCancel() { from = null; _state.update { it.copy(dragging = -1, live = null) } }

    // ------------------------------------------------------------------ the buttons

    /** desktop's "recompute": the frame kept in the parameters (one item when it moved), the profile solved */
    suspend fun calibrate() = run("checker_calibrate") { r ->
        _state.update { it.copy(report = str(r["report"]), profile = r["profile"] as? JsonObject) }
    }

    /** desktop's "validate": the output's delta E */
    suspend fun validate() = run("checker_validate") { r -> _state.update { it.copy(report = str(r["report"])) } }

    /** desktop's "accept": the solved profile written (one history item) */
    suspend fun accept() {
        val u = _state.value
        val key = u.key ?: return
        val p = u.profile?.takeIf { (it["ready"] as? JsonPrimitive)?.booleanOrNull == true } ?: return
        _state.update { it.copy(busy = true) }
        try {
            c.engineChange { e -> e.moduleAction(key.op, key.priority, "checker_accept", buildJsonObject { put("profile", p) }) }
            _state.update { it.copy(busy = false, note = null) }
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(busy = false, note = noteOf(x)) }
        }
    }

    private suspend fun run(action: String, done: (JsonObject) -> Unit) {
        val u = _state.value
        val key = u.key ?: return
        _state.update { it.copy(busy = true) }
        try {
            var r: JsonObject? = null
            c.engineChange { e -> r = e.moduleAction(key.op, key.priority, action, args(u, u.box)) as? JsonObject }
            r?.let(done)
            _state.update { it.copy(busy = false, note = null) }
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(busy = false, note = noteOf(x)) }
        }
    }

    companion object {
        // desktop's darkroom/modules/channelmixerrgb/colorchecker, optimization, safety
        private const val CHART = "channelmixerrgb/colorchecker"
        private const val OPTIMIZATION = "channelmixerrgb/optimization"
        private const val SAFETY = "channelmixerrgb/safety"

        private fun str(e: JsonElement?) = (e as? JsonPrimitive)?.content
        private fun nums(e: JsonElement?): List<Double>? = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }

        /**
         * The corner a finger at ([x], [y]) takes: the nearest within the touch box ([rx], [ry]: half a touch target as
         * fractions of the width and height; desktop: 15 pixels of the preview), -1 none.
         */
        fun corner(b: List<Double>, x: Double, y: Double, rx: Double, ry: Double): Int {
            var best = -1
            var bestD = 1.0
            for (k in 0 until 4) {
                val d = hypot((x - b[2 * k]) / rx, (y - b[2 * k + 1]) / ry)
                if (d < bestD) { bestD = d; best = k }
            }
            return best
        }

        /** The frame with corner [k] moved by ([dx], [dy]) (desktop's _update_bounding_box on the active node). */
        fun moved(b: List<Double>, k: Int, dx: Double, dy: Double): List<Double> =
            b.mapIndexed { i, v -> if (i == 2 * k) v + dx else if (i == 2 * k + 1) v + dy else v }

        /** desktop's report without its markup (<b>, <tt>) */
        fun plain(report: String): String = report.replace(Regex("</?(b|tt)>"), "").trim()
    }
}
