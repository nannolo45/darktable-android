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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/*
 * Brief P6i: liquify on the photo (the manual's "liquify" page; darktable's iop/liquify.c). The panel has desktop's
 * four tools (node edit, curves, lines, points) and its "warps|nodes count". With a tool on, the photo shows every
 * node as desktop draws it: the radius circle, the strength arrow, the path's lines and curves, the centre; with the
 * node tool also the radius handle and the control points of curve nodes that are not autosmooth, and for the
 * selected node its two feathering (hardness) handles.
 *
 * Phone gestures (desktop's mouse in brackets):
 *  - point tool: a finger down places the centre, its drag sets the strength handle where it lifts (click and drag);
 *    a tap gives the stamp's strength; afterwards the node tool is on (desktop switches to it);
 *  - line and curve tools: each tap places a node (click); "finish" ends the path (right click);
 *  - node tool: a drag of a handle moves it (one history item when the finger lifts); a tap on a centre selects it
 *    (click); a long press on a centre deletes the node (right click); two fingers pinching with a node selected
 *    change its radius (scroll over the node while creating it); the panel's buttons for the selected node do what
 *    desktop's ctrl+click (warp type, node type, add a node), ctrl+alt+click (line/curve) and right click on a path
 *    (delete the path) do.
 * The engine does the parameters (module actions nodes, add_point, add_path, move, warp_type, node_type, segment,
 * add_node, delete: desktop's own code, engine tests C55, C56); points are fractions of the processed picture.
 */

const val LIQUIFY_OP = "liquify"

enum class LiquifyTool(val key: String, private val en: String) {
    NODE("node", "edit, add and delete nodes"),
    CURVE("curve", "draw curves"),
    LINE("line", "draw lines"),
    POINT("point", "draw points");

    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)
}

typealias LiqP = Pair<Double, Double>

data class LiqNode(
    val index: Int,
    /** "move" (a point or a path's first node), "line", "curve" */
    val kind: String,
    val prev: Int,
    val next: Int,
    /** cusp, smooth, symmetrical, autosmooth */
    val nodeType: String,
    /** linear, radial_grow, radial_shrink */
    val warpType: String,
    val center: LiqP,
    val radius: LiqP,
    val strength: LiqP,
    val ctrl1: LiqP? = null,
    val ctrl2: LiqP? = null,
    val control1: Double = 0.5,
    val control2: Double = 0.75,
)

/** A handle a finger holds: [handle] is the engine's name (center, radius, strength, ctrl1, ctrl2, hardness1, hardness2). */
data class LiqDrag(val index: Int, val handle: String, val from: LiqP, val at: LiqP, val moved: Boolean = false)

data class LiquifyUi(
    val key: InstanceKey? = null,
    val nodes: List<LiqNode> = emptyList(),
    /** desktop's "warps|nodes count" label */
    val label: String = "0 | 0",
    val count: Int = 0,
    val max: Int = 100,
    val tool: LiquifyTool? = null,
    val selected: Int? = null,
    val drag: LiqDrag? = null,
    /** the point tool's new point while the finger is down: centre and strength handle */
    val newPoint: Pair<LiqP, LiqP>? = null,
    /** the line or curve tool's nodes placed so far */
    val path: List<LiqP> = emptyList(),
    /** two fingers pinching the selected node: its radius times this */
    val pinch: Double? = null,
    val busy: Boolean = false,
    val note: String? = null,
)

class Liquify internal constructor(private val c: DarkroomController) {
    private val _state = MutableStateFlow(LiquifyUi())
    val state: StateFlow<LiquifyUi> = _state.asStateFlow()

    /**
     * The stamp for new nodes (desktop's preferences plugins/darkroom/liquify/radius, strength, angle): radius and
     * strength as fractions of the picture's shorter side, the strength's angle in radians on the screen. Desktop's
     * first stamp at the "fit" view: 0.09 of the shorter side, strength 1.5 times that, angle 0.
     */
    var stampRadius = c.panelMemory.number(RADIUS)?.takeIf { it > 0.0 } ?: 0.09
        private set
    var stampStrength = c.panelMemory.number(STRENGTH)?.takeIf { it > 0.0 } ?: 0.135
        private set
    var stampAngle = c.panelMemory.number(ANGLE) ?: 0.0
        private set

    /** the picture's size in pixels of the processed picture (for lengths and angles); set by the photo */
    private var pw = 1.0
    private var ph = 1.0

    fun wanted(s: DarkroomState): InstanceKey? =
        s.expanded?.takeIf { it.op == LIQUIFY_OP && s.info != null && !s.loading }

    /** Whether the photo shows the nodes (a tool is on, as desktop's layers) and takes fingers. */
    fun active(s: DarkroomState, u: LiquifyUi = _state.value): Boolean =
        u.key != null && u.key == wanted(s) && u.tool != null && !s.before && s.cropTool == null

    fun reset() { _state.value = LiquifyUi() }

    private fun noteOf(x: Exception) = (x as? EngineException)?.detail ?: x.message

    /** The picture's aspect, from the photo (processed pixels). */
    fun setPictureSize(w: Int, h: Int) { if (w > 0 && h > 0) { pw = w.toDouble(); ph = h.toDouble() } }

    /** The panel of [key] is open (or the edit changed): the nodes from the engine. */
    suspend fun sync(key: InstanceKey?) {
        if (key == null) { if (_state.value.key != null) reset(); return }
        if (_state.value.key != key) _state.value = LiquifyUi(key = key)
        if (_state.value.drag != null || _state.value.pinch != null) return
        try {
            val r = c.engineRead { e -> e.moduleAction(key.op, key.priority, "nodes", JsonObject(emptyMap())) } as? JsonObject
            take(r)
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(note = noteOf(x)) }
        }
    }

    private fun take(r: JsonObject?) {
        r ?: return
        val nodes = parse(r)
        _state.update { u ->
            u.copy(nodes = nodes, label = (r["label"] as? JsonPrimitive)?.content ?: u.label,
                count = (r["count"] as? JsonPrimitive)?.intOrNull ?: nodes.size,
                max = (r["max"] as? JsonPrimitive)?.intOrNull ?: u.max,
                selected = u.selected?.takeIf { s -> s < nodes.size }, note = null)
        }
    }

    // ------------------------------------------------------------------ the panel

    /** A tool button (desktop's radio buttons: the same tool again turns it off). */
    fun setTool(t: LiquifyTool?) = _state.update {
        val next = if (it.tool == t) null else t
        it.copy(tool = next, path = emptyList(), newPoint = null, drag = null, pinch = null, note = null)
    }

    fun select(index: Int?) = _state.update { it.copy(selected = index) }

    /** The line or curve tool's "finish" (desktop's right click): the nodes placed so far are one path, one item. */
    suspend fun finishPath() {
        val u = _state.value
        val t = u.tool ?: return
        if (t != LiquifyTool.LINE && t != LiquifyTool.CURVE) return
        if (u.path.size < 2) { _state.update { it.copy(path = emptyList()) }; return }
        val p0 = u.path[0]
        val args = buildJsonObject {
            put("kind", t.key)
            putJsonArray("points") { u.path.forEach { add(xy(it)) } }
            put("radius", xy(radiusPoint(p0)))
            put("strength", xy(strengthPoint(p0)))
        }
        if (act("add_path", args)) _state.update { it.copy(path = emptyList(), tool = LiquifyTool.NODE) }
    }

    fun cancelPath() = _state.update { it.copy(path = emptyList()) }

    /** desktop's ctrl+click on the strength handle (cycle), or a warp type chosen: a path's first node */
    suspend fun setWarpType(index: Int, type: String?) =
        act("warp_type", buildJsonObject { put("index", index); if (type != null) put("type", type) })

    /** desktop's ctrl+click on a curve node (cycle), or a node type chosen */
    suspend fun setNodeType(index: Int, type: String?) =
        act("node_type", buildJsonObject { put("index", index); if (type != null) put("type", type) })

    /** desktop's ctrl+alt+click on the segment that ends at [index]: line <-> curve */
    suspend fun toggleSegment(index: Int) = act("segment", buildJsonObject { put("index", index) })

    /** desktop's ctrl+click on the segment that ends at [index], here at the segment's middle */
    suspend fun addNodeBefore(index: Int) {
        val u = _state.value
        val n = u.nodes.getOrNull(index) ?: return
        val p = u.nodes.getOrNull(n.prev) ?: return
        act("add_node", buildJsonObject { put("index", index); put("at", xy(segmentPoint(p, n, 0.5))) })
    }

    /** desktop's right click on a node, or on a path (the whole path) */
    suspend fun delete(index: Int, path: Boolean) {
        if (act("delete", buildJsonObject { put("index", index); if (path) put("path", true) }))
            _state.update { it.copy(selected = null) }
    }

    /** One engine action on the open instance (one history item); the answer is the new node list. */
    private suspend fun act(action: String, args: JsonObject): Boolean {
        val key = _state.value.key ?: return false
        if (c.state.value.readOnly) return false
        _state.update { it.copy(busy = true) }
        return try {
            var r: JsonObject? = null
            c.engineChange { e -> r = e.moduleAction(key.op, key.priority, action, args) as? JsonObject }
            take(r)
            _state.update { it.copy(busy = false) }
            r != null
        } catch (x: kotlinx.coroutines.CancellationException) { throw x } catch (x: Exception) {
            _state.update { it.copy(busy = false, note = noteOf(x)) }
            false
        }
    }

    // ------------------------------------------------------------------ the photo

    /**
     * A finger down at ([x], [y]) (fractions of the picture); [rx], [ry]: half a touch target as fractions of the width
     * and height. True when liquify takes the finger.
     */
    fun touchDown(x: Double, y: Double, rx: Double, ry: Double): Boolean {
        val u = _state.value
        if (u.key == null || c.state.value.readOnly || u.busy) return false
        val p = x to y
        return when (u.tool) {
            LiquifyTool.POINT -> { _state.update { it.copy(newPoint = p to strengthPoint(p)) }; true }
            LiquifyTool.LINE, LiquifyTool.CURVE -> true
            LiquifyTool.NODE -> {
                val h = hit(u.nodes, u.selected, x, y, rx, ry, pw, ph) ?: return false
                _state.update { it.copy(drag = LiqDrag(h.first, h.second, p, p)) }
                true
            }
            null -> false
        }
    }

    /** The finger moved to ([x], [y]); [slop]: the touch slop as a fraction of the width. */
    fun touchMove(x: Double, y: Double, slop: Double) = _state.update { u ->
        when {
            u.newPoint != null -> u.copy(newPoint = u.newPoint.first to (x to y))
            u.drag != null -> {
                val d = u.drag
                val moved = d.moved || hypot(x - d.from.first, (y - d.from.second) * ph / pw) > slop
                u.copy(drag = d.copy(at = x to y, moved = moved))
            }
            else -> u
        }
    }

    /** Whether the finger holds a node's centre without having moved (a long press there deletes the node). */
    fun holdsCentre(): Boolean = _state.value.drag?.let { it.handle == "center" && !it.moved } == true

    /** A long press on a centre: the node deleted (desktop's right click on a node), one item. */
    fun longPress() {
        val d = _state.value.drag ?: return
        _state.update { it.copy(drag = null) }
        c.launch { this@Liquify.delete(d.index, path = false) }
    }

    /** The finger lifted at ([x], [y]) after moving [moved] (fraction of the width). */
    fun touchUp(x: Double, y: Double, moved: Boolean) {
        val u = _state.value
        when (u.tool) {
            LiquifyTool.POINT -> {
                val np = u.newPoint ?: return
                _state.update { it.copy(newPoint = null) }
                val centre = np.first
                val strength = if (moved) (x to y) else strengthPoint(centre)
                if (moved) remember(centre, strength, null)
                c.launch {
                    val ok = this@Liquify.act("add_point", buildJsonObject {
                        put("point", xy(centre)); put("radius", xy(radiusPoint(centre))); put("strength", xy(strength))
                    })
                    // desktop: after a point the node tool is on (unless ctrl+click made the tool continuous)
                    if (ok) this@Liquify._state.update { s -> s.copy(tool = LiquifyTool.NODE, selected = s.nodes.lastIndex.takeIf { s.nodes.isNotEmpty() }) }
                }
            }
            LiquifyTool.LINE, LiquifyTool.CURVE -> if (!moved && u.path.size < u.max - u.count)
                _state.update { it.copy(path = it.path + (x to y)) }
            LiquifyTool.NODE -> {
                val d = u.drag ?: return
                if (!d.moved) {
                    _state.update { it.copy(drag = null, selected = if (d.handle == "center") (if (it.selected == d.index) null else d.index) else it.selected) }
                    return
                }
                val n = u.nodes.getOrNull(d.index)
                if (n != null) remember(n.center, if (d.handle == "strength") d.at else null, if (d.handle == "radius") d.at else null)
                c.launch {
                    this@Liquify.act("move", buildJsonObject { put("index", d.index); put("handle", d.handle); put("to", xy(d.at)) })
                    this@Liquify._state.update { it.copy(drag = null) }
                }
            }
            null -> {}
        }
    }

    fun touchCancel() = _state.update { it.copy(drag = null, newPoint = null) }

    /** Two fingers on the photo with a node selected (node tool): they pinch its radius. */
    fun pinchBegin(): Boolean {
        val u = _state.value
        if (u.tool != LiquifyTool.NODE || u.selected == null || c.state.value.readOnly) return false
        _state.update { it.copy(pinch = 1.0, drag = null) }
        return true
    }

    fun pinchTo(scale: Double) = _state.update { if (it.pinch != null) it.copy(pinch = scale.coerceIn(MIN_PINCH, MAX_PINCH)) else it }

    /** The fingers lifted: the radius written (one item). */
    fun pinchEnd() {
        val u = _state.value
        val k = u.pinch ?: return
        val n = u.selected?.let { u.nodes.getOrNull(it) }
        if (n == null || k == 1.0) { _state.update { it.copy(pinch = null) }; return }
        val to = pinched(n, k)
        remember(n.center, null, to)
        c.launch {
            this@Liquify.act("move", buildJsonObject { put("index", n.index); put("handle", "radius"); put("to", xy(to)) })
            this@Liquify._state.update { it.copy(pinch = null) }
        }
    }

    /** The nodes as the photo shows them now: the held handle where the finger is, the pinched radius. */
    fun shown(u: LiquifyUi = _state.value): List<LiqNode> {
        var nodes = u.nodes
        u.drag?.takeIf { it.moved }?.let { d -> nodes = dragged(nodes, d.index, d.handle, d.at, pw, ph) }
        val k = u.pinch
        val s = u.selected
        if (k != null && s != null && s < nodes.size) nodes = nodes.mapIndexed { i, n -> if (i == s) n.copy(radius = pinched(n, k)) else n }
        return nodes
    }

    /** The stamp's radius handle for a node at [p] (to the right, as desktop's `pt + radius`). */
    fun radiusPoint(p: LiqP): LiqP = p.first + stampRadius * min(pw, ph) / pw to p.second

    /** The stamp's strength handle for a node at [p]. */
    fun strengthPoint(p: LiqP): LiqP {
        val l = stampStrength * min(pw, ph)
        return p.first + l * cos(stampAngle) / pw to p.second + l * sin(stampAngle) / ph
    }

    /** desktop keeps the last radius and strength dragged (dt_conf_set_float in mouse_moved) for the next node */
    private fun remember(centre: LiqP, strength: LiqP?, radius: LiqP?) {
        val m = min(pw, ph)
        if (strength != null) {
            val dx = (strength.first - centre.first) * pw
            val dy = (strength.second - centre.second) * ph
            if (hypot(dx, dy) > 0) { stampStrength = hypot(dx, dy) / m; stampAngle = atan2(dy, dx) }
        }
        if (radius != null) {
            val l = hypot((radius.first - centre.first) * pw, (radius.second - centre.second) * ph)
            if (l > 0) stampRadius = l / m
        }
        c.panelMemory.set(RADIUS, stampRadius); c.panelMemory.set(STRENGTH, stampStrength); c.panelMemory.set(ANGLE, stampAngle)
    }

    companion object {
        private const val RADIUS = "liquify/radius"
        private const val STRENGTH = "liquify/strength"
        private const val ANGLE = "liquify/angle"

        const val MIN_PINCH = 0.05
        const val MAX_PINCH = 20.0

        private fun xy(p: LiqP) = JsonArray(listOf(JsonPrimitive(p.first), JsonPrimitive(p.second)))
        private fun pt(e: JsonElement?): LiqP? = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
            ?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.content ?: ""
        private fun int(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: -1
        private fun num(o: JsonObject, k: String, d: Double) = (o[k] as? JsonPrimitive)?.doubleOrNull ?: d

        /** The engine's `nodes` answer. */
        fun parse(r: JsonObject): List<LiqNode> = (r["nodes"] as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            LiqNode(int(o, "index"), str(o, "kind"), int(o, "prev"), int(o, "next"), str(o, "node_type"), str(o, "warp_type"),
                pt(o["center"]) ?: return@mapNotNull null, pt(o["radius"]) ?: return@mapNotNull null,
                pt(o["strength"]) ?: return@mapNotNull null, pt(o["ctrl1"]), pt(o["ctrl2"]),
                num(o, "control1", 0.5), num(o, "control2", 0.75))
        } ?: emptyList()

        /** A point of the segment that ends at [n] (from [p]): straight, or desktop's cubic bezier. */
        fun segmentPoint(p: LiqNode, n: LiqNode, t: Double): LiqP {
            val c1 = n.ctrl1
            val c2 = n.ctrl2
            if (n.kind != "curve" || c1 == null || c2 == null)
                return p.center.first + (n.center.first - p.center.first) * t to p.center.second + (n.center.second - p.center.second) * t
            val u = 1 - t
            fun b(a: Double, b1: Double, b2: Double, d: Double) = u * u * u * a + 3 * u * u * t * b1 + 3 * u * t * t * b2 + t * t * t * d
            return b(p.center.first, c1.first, c2.first, n.center.first) to b(p.center.second, c1.second, c2.second, n.center.second)
        }

        /** The feathering handles: on the line from the centre to the radius handle at control1, control2 (desktop's cmix). */
        fun hardness(n: LiqNode, which: Int): LiqP {
            val t = if (which == 1) n.control1 else n.control2
            return n.center.first + (n.radius.first - n.center.first) * t to n.center.second + (n.radius.second - n.center.second) * t
        }

        /**
         * The handles a finger takes, as desktop's _hit_paths (the strength handle 5 pixels in from its tip is desktop's;
         * here the tip), the nearest within the touch box: (index, handle) or null. [w], [h]: the picture's size in
         * pixels (any scale), [rx], [ry]: half a touch target as fractions of the width and height.
         */
        fun hit(nodes: List<LiqNode>, selected: Int?, x: Double, y: Double, rx: Double, ry: Double, w: Double, h: Double): Pair<Int, String>? {
            var best: Pair<Int, String>? = null
            var bestD = 1.0
            fun test(i: Int, name: String, p: LiqP?) {
                p ?: return
                val d = hypot((x - p.first) / rx, (y - p.second) / ry)
                if (d < bestD) { bestD = d; best = i to name }
            }
            for (n in nodes) {
                val prev = nodes.getOrNull(n.prev)
                if (n.kind == "curve") {
                    // desktop: ctrl1 when the previous node is not autosmooth, ctrl2 when this one is not
                    if (prev != null && prev.nodeType != "autosmooth") test(n.index, "ctrl1", n.ctrl1)
                    if (n.nodeType != "autosmooth") test(n.index, "ctrl2", n.ctrl2)
                }
                test(n.index, "radius", n.radius)
                if (selected == n.index) { test(n.index, "hardness1", hardness(n, 1)); test(n.index, "hardness2", hardness(n, 2)) }
                test(n.index, "strength", n.strength)
            }
            // centres last: they win over a handle at the same distance (desktop's centre layer is above)
            for (n in nodes) {
                val d = hypot((x - n.center.first) / rx, (y - n.center.second) / ry)
                if (d <= bestD) { bestD = d; best = n.index to "center" }
            }
            return best
        }

        /**
         * The nodes with one handle at [to] (fractions of the picture of [w] x [h] pixels), as desktop's mouse_moved
         * drags it: a centre takes its radius and strength handles and the neighbouring control points along; a smooth
         * or symmetrical node keeps its other control point opposite; a feathering handle is a fraction of the radius
         * (at most 1). What the engine writes on the lift (move): the photo shows this while the finger moves.
         */
        fun dragged(nodes: List<LiqNode>, index: Int, handle: String, to: LiqP, w: Double, h: Double): List<LiqNode> {
            val d = nodes.getOrNull(index) ?: return nodes
            val out = nodes.toMutableList()
            fun plus(p: LiqP?, dx: Double, dy: Double) = p?.let { it.first + dx to it.second + dy }
            when (handle) {
                "center" -> {
                    val dx = to.first - d.center.first
                    val dy = to.second - d.center.second
                    out[index] = d.copy(center = to, radius = plus(d.radius, dx, dy)!!, strength = plus(d.strength, dx, dy)!!,
                        ctrl2 = if (d.kind == "curve") plus(d.ctrl2, dx, dy) else d.ctrl2)
                    nodes.getOrNull(d.next)?.takeIf { it.kind == "curve" }?.let { out[it.index] = it.copy(ctrl1 = plus(it.ctrl1, dx, dy)) }
                    nodes.getOrNull(d.prev)?.takeIf { it.kind == "curve" }?.let { out[it.index] = out[it.index].copy(ctrl2 = plus(out[it.index].ctrl2, dx, dy)) }
                }
                "radius" -> out[index] = d.copy(radius = to)
                "strength" -> out[index] = d.copy(strength = to)
                "ctrl1" -> if (d.kind == "curve") {
                    out[index] = d.copy(ctrl1 = to)
                    val p = nodes.getOrNull(d.prev)
                    if (p != null && p.kind == "curve") out[p.index] = p.copy(ctrl2 = opposite(p.center, p.ctrl2, to, p.nodeType, w, h) ?: p.ctrl2)
                }
                "ctrl2" -> if (d.kind == "curve") {
                    out[index] = d.copy(ctrl2 = to)
                    val n = nodes.getOrNull(d.next)
                    if (n != null && n.kind == "curve") out[n.index] = n.copy(ctrl1 = opposite(d.center, n.ctrl1, to, d.nodeType, w, h) ?: n.ctrl1)
                }
                "hardness1", "hardness2" -> {
                    val r = hypot((d.radius.first - d.center.first) * w, (d.radius.second - d.center.second) * h)
                    val f = if (r > 0) min(1.0, hypot((to.first - d.center.first) * w, (to.second - d.center.second) * h) / r) else 0.0
                    out[index] = if (handle == "hardness1") d.copy(control1 = f) else d.copy(control2 = f)
                }
            }
            return out
        }

        /** desktop's smooth (same length, opposite direction) and symmetrical (mirrored) control point; null: unchanged */
        private fun opposite(centre: LiqP, other: LiqP?, dragged: LiqP, nodeType: String, w: Double, h: Double): LiqP? = when (nodeType) {
            "smooth" -> other?.let {
                val l = hypot((centre.first - it.first) * w, (centre.second - it.second) * h)
                val a = atan2((centre.second - dragged.second) * h, (centre.first - dragged.first) * w)
                centre.first + l * cos(a) / w to centre.second + l * sin(a) / h
            }
            "symmetrical" -> 2 * centre.first - dragged.first to 2 * centre.second - dragged.second
            else -> null
        }

        /** The radius handle of [n] scaled by [k] about its centre (the pinch). */
        fun pinched(n: LiqNode, k: Double): LiqP =
            n.center.first + (n.radius.first - n.center.first) * k to n.center.second + (n.radius.second - n.center.second) * k
    }
}
