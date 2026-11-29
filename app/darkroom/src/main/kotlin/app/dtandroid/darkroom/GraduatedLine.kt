// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.hypot

/*
 * Brief P6g item 2: graduated density's filter line on the photo (the manual's "graduated density" page; darktable's
 * graduatednd.c gui_post_expose and mouse handlers). While the module's panel is open the photo shows the line desktop
 * draws for the rotation and the offset (engine action get_line, desktop's _set_points_from_grad); a finger near an
 * end moves that end (the line turns), on the line moves the whole line (the rotation is kept); when the finger lifts,
 * the engine computes the rotation and the offset as desktop's button_released (set_line, _set_grad_from_points): one
 * history item, and the sliders follow. Brief P6h item 1.2: desktop's right-button drag (draw a new line) is a long
 * press away from the line, then a drag: the line runs from where the finger was held (a) to where it lifts (b), as
 * button_pressed(GDK_BUTTON_SECONDARY) sets both ends there and drags end b; on lift the same set_line (one item). A
 * long press that never moves draws nothing (desktop would write rotation 0, offset 0 for the degenerate line).
 * The finger is drawn as the line moving under it, as desktop redraws g->xa..yb while dragging.
 */

const val GRADUATEDND_OP = "graduatednd"

data class GradLineUi(
    /** the graduated density instance whose panel is open */
    val key: InstanceKey? = null,
    /** the line desktop draws: xa, ya, xb, yb as fractions of the processed picture (a: where the darker side starts) */
    val line: List<Double>? = null,
    /** what the finger holds: 0 nothing, 1 end a, 2 end b, 3 the whole line (desktop's g->dragging) */
    val dragging: Int = 0,
    /** the line while the finger moves it */
    val live: List<Double>? = null,
    val note: String? = null,
    /** the last finger that landed on the photo while the line was shown: where, and what it took (tests read it) */
    val lastDown: String? = null,
)

class GraduatedLine internal constructor(private val c: DarkroomController) {
    private val _state = MutableStateFlow(GradLineUi())
    val state: StateFlow<GradLineUi> = _state.asStateFlow()

    private var from: Pair<Double, Double>? = null
    /** the line the drag started from: the shown line, or for a new line both ends where the finger was held */
    private var base: List<Double>? = null

    /** The instance whose panel is open on an editable photo, else null. */
    fun wanted(s: DarkroomState): InstanceKey? =
        s.expanded?.takeIf { it.op == GRADUATEDND_OP && s.info != null && !s.loading && !s.readOnly }

    /** Whether the photo shows the line and takes one finger near it. */
    fun active(s: DarkroomState, u: GradLineUi = _state.value): Boolean {
        return u.key != null && u.key == wanted(s) && u.line != null && !s.before && s.cropTool == null
    }

    /** Another photo: nothing shown. */
    fun reset() { _state.value = GradLineUi(); from = null; base = null }

    /** The panel of [key] is open (or the edit changed): the line desktop draws for the parameters. */
    suspend fun sync(key: InstanceKey?) {
        if (key == null) { if (_state.value.key != null) reset(); return }
        if (_state.value.dragging != 0) return
        try {
            val r = c.engineRead { e -> e.moduleAction(key.op, key.priority, "get_line", JsonObject(emptyMap())) } as? JsonObject
            val l = lineOf(r)
            _state.update { if (it.dragging == 0) it.copy(key = key, line = l, note = null) else it }
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(key = key, line = null, note = (x as? EngineException)?.detail ?: x.message) }
        }
    }

    /** A finger down at ([x], [y]) (fractions of the picture); [rx], [ry]: half a touch target as fractions of the width and height. */
    fun touchDown(x: Double, y: Double, rx: Double, ry: Double): Boolean {
        val u = _state.value
        val l = u.line ?: return false
        if (u.key == null || c.state.value.readOnly) return false
        val which = hit(l, x, y, rx, ry)
        val d = "(%.4f, %.4f) r (%.4f, %.4f) takes %d".format(x, y, rx, ry, which)
        Timeline.mark("darkroom: graduated line down $d")
        _state.update { it.copy(lastDown = d) }
        if (which == 0) return false
        from = x to y
        base = l
        _state.update { it.copy(dragging = which, live = l) }
        return true
    }

    /**
     * P6h: a finger held still for the long-press time away from the line at ([x], [y]): a new line starts there
     * (desktop's right-button press: both ends at the pointer, end b follows). False when the line is not shown.
     */
    fun newLineStart(x: Double, y: Double): Boolean {
        val u = _state.value
        if (u.key == null || u.line == null || c.state.value.readOnly || u.dragging != 0) return false
        val l = listOf(x, y, x, y)
        Timeline.mark("darkroom: graduated new line at (%.4f, %.4f)".format(x, y))
        from = x to y
        base = l
        _state.update { it.copy(dragging = 2, live = l, lastDown = "new line at (%.4f, %.4f)".format(x, y)) }
        return true
    }

    fun touchMove(x: Double, y: Double) {
        val u = _state.value
        val f = from ?: return
        val l = base ?: u.line ?: return
        _state.update { it.copy(live = dragged(l, u.dragging, f, x to y)) }
    }

    /** The finger lifted: desktop's button_released (one history item). */
    fun touchUp() {
        val u = _state.value
        val key = u.key ?: return
        val live = u.live
        val which = u.dragging
        val b = base
        from = null
        base = null
        Timeline.mark("darkroom: graduated line up, held $which, line $live")
        if (which == 0 || live == null || live == u.line || live == b) { _state.update { it.copy(dragging = 0, live = null) }; return }
        c.launch {
            try {
                var r: JsonObject? = null
                c.engineChange { e -> r = e.moduleAction(key.op, key.priority, "set_line", setLineArgs(live, which)) as? JsonObject }
                _state.update { it.copy(dragging = 0, live = null, line = lineOf(r) ?: it.line, note = null) }
            } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
                _state.update { it.copy(dragging = 0, live = null, note = (x as? EngineException)?.detail ?: x.message) }
            }
        }
    }

    /** A finger landed on the photo but did not reach the line (for the tests' diagnosis). */
    fun seen(why: String) = _state.update { it.copy(lastDown = why) }

    /** A second finger: the drag is dropped (desktop has no second pointer; the picture is panned instead). */
    fun touchCancel() {
        from = null
        base = null
        _state.update { it.copy(dragging = 0, live = null) }
    }

    companion object {
        private fun lineOf(r: JsonObject?): List<Double>? =
            (r?.get("line") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }?.takeIf { it.size == 4 }

        /**
         * What a finger at ([x], [y]) takes, as desktop's mouse_moved selects: an end within the touch box (a first, then
         * b), else the line when the finger is within the box's half-width of the segment; 0 nothing.
         */
        fun hit(l: List<Double>, x: Double, y: Double, rx: Double, ry: Double): Int {
            if (kotlin.math.abs(x - l[0]) < rx && kotlin.math.abs(y - l[1]) < ry) return 1
            if (kotlin.math.abs(x - l[2]) < rx && kotlin.math.abs(y - l[3]) < ry) return 2
            // _dist_seg, in units of the touch box
            val ax = l[0] / rx; val ay = l[1] / ry; val bx = l[2] / rx; val by = l[3] / ry; val cx = x / rx; val cy = y / ry
            val sx = bx - ax; val sy = by - ay
            val n2 = sx * sx + sy * sy
            val t = if (n2 == 0.0) 0.0 else (((cx - ax) * sx + (cy - ay) * sy) / n2).coerceIn(0.0, 1.0)
            return if (hypot(cx - (ax + t * sx), cy - (ay + t * sy)) < 1.0) 3 else 0
        }

        /** The line after the finger moved from [f] to [to] holding [which] (desktop's mouse_moved while dragging). */
        fun dragged(l: List<Double>, which: Int, f: Pair<Double, Double>, to: Pair<Double, Double>): List<Double> = when (which) {
            1 -> listOf(to.first, to.second, l[2], l[3])
            2 -> listOf(l[0], l[1], to.first, to.second)
            3 -> { val dx = to.first - f.first; val dy = to.second - f.second; listOf(l[0] + dx, l[1] + dy, l[2] + dx, l[3] + dy) }
            else -> l
        }

        /** set_line's arguments: the line as the drag left it; the whole line keeps its rotation */
        fun setLineArgs(line: List<Double>, which: Int): JsonObject = buildJsonObject {
            putJsonArray("line") { line.forEach { add(JsonPrimitive(it)) } }
            put("whole", which == 3)
        }
    }
}
