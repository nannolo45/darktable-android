// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.fake

import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.math.hypot
import kotlin.math.min

/**
 * Brief P6i: the stand-in's liquify actions (engine-api.md 5.4) on a picture without distortions (points are fractions
 * of the picture, the same in both spaces). The node list lives in the instance's history items, so undo and redo
 * follow it. The real computations (desktop's node code, smoothing, the warp) are the engine's (C55, C56): here
 * control points of autosmooth curves are a third of the way along their segment, and nothing is rendered.
 */
internal object FakeLiquify {
    /** the member of the stand-in's parameters that holds the nodes */
    const val KEY = "_liquify_nodes"
    const val MAX = 100

    private data class N(
        var kind: String, var nodeType: String, var warpType: String, var prev: Int, var next: Int,
        var c: DoubleArray, var r: DoubleArray, var s: DoubleArray, var c1: DoubleArray?, var c2: DoubleArray?,
        var control1: Double, var control2: Double,
    )

    private fun fail(e: EngineError, msg: String): Nothing = throw EngineException(e, msg)

    private fun arr(p: DoubleArray) = JsonArray(listOf(JsonPrimitive(p[0]), JsonPrimitive(p[1])))
    private fun pt(e: JsonElement?): DoubleArray? = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
        ?.takeIf { it.size == 2 }?.toDoubleArray()

    private fun read(nodes: List<JsonObject>): MutableList<N> = nodes.map { o ->
        fun s(k: String) = (o[k] as? JsonPrimitive)?.content ?: ""
        fun i(k: String) = (o[k] as? JsonPrimitive)?.intOrNull ?: -1
        fun d(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        N(s("kind"), s("node_type"), s("warp_type"), i("prev"), i("next"), pt(o["center"])!!, pt(o["radius"])!!,
            pt(o["strength"])!!, pt(o["ctrl1"]), pt(o["ctrl2"]), d("control1"), d("control2"))
    }.toMutableList()

    private fun write(ns: List<N>): List<JsonObject> = ns.mapIndexed { k, n ->
        buildJsonObject {
            put("index", k); put("kind", n.kind); put("prev", n.prev); put("next", n.next)
            put("node_type", n.nodeType); put("warp_type", n.warpType)
            put("center", arr(n.c)); put("radius", arr(n.r)); put("strength", arr(n.s))
            n.c1?.let { put("ctrl1", arr(it)) }; n.c2?.let { put("ctrl2", arr(it)) }
            put("control1", n.control1); put("control2", n.control2)
            put("radius_px", hypot(n.r[0] - n.c[0], n.r[1] - n.c[1])); put("strength_px", hypot(n.s[0] - n.c[0], n.s[1] - n.c[1]))
        }
    }

    /** The `nodes` answer (with `index` when given). */
    fun answer(nodes: List<JsonObject>, index: Int): JsonObject {
        val warps = nodes.count { (it["kind"] as? JsonPrimitive)?.content == "move" }
        return buildJsonObject {
            put("space", "processed"); put("warps", warps); put("count", nodes.size); put("max", MAX)
            put("label", "$warps | ${nodes.size}")
            put("image_size", JsonArray(listOf(JsonPrimitive(1.0), JsonPrimitive(1.0))))
            if (index >= 0) put("index", index)
            put("nodes", JsonArray(nodes))
        }
    }

    private fun point(a: JsonObject, k: String): DoubleArray? {
        if (!a.containsKey(k)) return null
        return pt(a[k]) ?: fail(EngineError.ARG, "$k: [x, y]")
    }

    private fun index(a: JsonObject, ns: List<N>): Int {
        val k = (a["index"] as? JsonPrimitive)?.intOrNull ?: -1
        if (k < 0 || k >= ns.size) fail(EngineError.ARG, "index: a node of the list (nodes)")
        return k
    }

    private fun third(p0: DoubleArray, p1: DoubleArray, t: Double) = doubleArrayOf(p0[0] + (p1[0] - p0[0]) * t, p0[1] + (p1[1] - p0[1]) * t)

    /** autosmooth curves: control points a third of the way (the engine solves desktop's linear system) */
    private fun smooth(ns: List<N>) {
        for (n in ns) if (n.kind == "curve" && n.nodeType == "autosmooth" && n.prev >= 0) {
            val p = ns[n.prev].c
            n.c1 = third(p, n.c, 1.0 / 3); n.c2 = third(p, n.c, 2.0 / 3)
        }
    }

    /** desktop's node_delete + node_gc: the slot goes, the indices above move down */
    private fun removeAt(ns: MutableList<N>, k: Int) {
        ns.removeAt(k)
        for (n in ns) {
            if (n.prev > k) n.prev-- else if (n.prev == k) n.prev = -1
            if (n.next > k) n.next-- else if (n.next == k) n.next = -1
        }
    }

    /** One writing action: the new node list and the index the answer names. */
    fun apply(nodes: List<JsonObject>, action: String, a: JsonObject): Pair<List<JsonObject>, Int> {
        val ns = read(nodes)
        var at = -1
        when (action) {
            "add_point" -> {
                val c = point(a, "point") ?: fail(EngineError.ARG, "point: [x, y]")
                if (ns.size >= MAX) fail(EngineError.RANGE, "liquify holds $MAX nodes at most")
                val r = point(a, "radius") ?: doubleArrayOf(c[0] + 0.09, c[1])
                val s = point(a, "strength") ?: doubleArrayOf(c[0] + 0.135, c[1])
                ns += N("move", "autosmooth", "linear", -1, -1, c, r, s, null, null, 0.5, 0.75)
                at = ns.lastIndex
            }
            "add_path" -> {
                val kind = (a["kind"] as? JsonPrimitive)?.content
                if (kind != "line" && kind != "curve") fail(EngineError.ARG, "kind: line or curve")
                val pts = (a["points"] as? JsonArray)?.map { pt(it) ?: fail(EngineError.ARG, "points: [x, y]") } ?: emptyList()
                if (pts.size < 2) fail(EngineError.ARG, "points: two or more [x, y]")
                if (ns.size + pts.size > MAX) fail(EngineError.RANGE, "liquify holds $MAX nodes at most")
                val c0 = pts[0]
                val r = point(a, "radius") ?: doubleArrayOf(c0[0] + 0.09, c0[1])
                val s = point(a, "strength") ?: doubleArrayOf(c0[0] + 0.135, c0[1])
                val rl = hypot(r[0] - c0[0], r[1] - c0[1])
                val sv = doubleArrayOf(s[0] - c0[0], s[1] - c0[1])
                at = ns.size
                for ((i, p) in pts.withIndex()) {
                    val k = ns.size
                    ns += N(if (i == 0) "move" else kind, "autosmooth", "linear", if (i == 0) -1 else k - 1, -1, p,
                        if (i == 0) r else doubleArrayOf(p[0] + rl, p[1]), if (i == 0) s else doubleArrayOf(p[0] + sv[0], p[1] + sv[1]),
                        null, null, 0.5, 0.75)
                    if (i > 0) ns[k - 1].next = k
                }
            }
            "move" -> {
                val k = index(a, ns)
                val h = (a["handle"] as? JsonPrimitive)?.content
                val to = point(a, "to") ?: fail(EngineError.ARG, "to: [x, y]")
                val d = ns[k]
                when (h) {
                    "center" -> {
                        val dx = to[0] - d.c[0]; val dy = to[1] - d.c[1]
                        d.r = doubleArrayOf(d.r[0] + dx, d.r[1] + dy); d.s = doubleArrayOf(d.s[0] + dx, d.s[1] + dy); d.c = to
                    }
                    "radius" -> d.r = to
                    "strength" -> d.s = to
                    "ctrl1" -> if (d.kind == "curve") d.c1 = to
                    "ctrl2" -> if (d.kind == "curve") d.c2 = to
                    "hardness1", "hardness2" -> {
                        val rl = hypot(d.r[0] - d.c[0], d.r[1] - d.c[1])
                        val f = if (rl > 0) min(1.0, hypot(to[0] - d.c[0], to[1] - d.c[1]) / rl) else 0.0
                        if (h == "hardness1") d.control1 = f else d.control2 = f
                    }
                    else -> fail(EngineError.ARG, "handle: center, radius, strength, ctrl1, ctrl2, hardness1 or hardness2")
                }
                at = k
            }
            "warp_type" -> {
                val k = index(a, ns)
                if (ns[k].kind != "move") fail(EngineError.ARG, "the warp type belongs to a path's first node")
                val types = listOf("linear", "radial_grow", "radial_shrink")
                val t = (a["type"] as? JsonPrimitive)?.content
                ns[k].warpType = t?.also { if (it !in types) fail(EngineError.ARG, "type: linear, radial_grow or radial_shrink") }
                    ?: types[(types.indexOf(ns[k].warpType) + 1) % types.size]
                at = k
            }
            "node_type" -> {
                val k = index(a, ns)
                if (ns[k].kind != "curve") fail(EngineError.ARG, "the node type belongs to a curve node")
                val types = listOf("cusp", "smooth", "symmetrical", "autosmooth")
                val t = (a["type"] as? JsonPrimitive)?.content
                ns[k].nodeType = t?.also { if (it !in types) fail(EngineError.ARG, "type: cusp, smooth, symmetrical or autosmooth") }
                    ?: types[(types.indexOf(ns[k].nodeType) + 1) % types.size]
                at = k
            }
            "segment" -> {
                val k = index(a, ns)
                val n = ns[k]
                if (n.prev < 0) fail(EngineError.ARG, "index: a node that ends a segment (not a path's first)")
                if (n.kind == "curve") { n.kind = "line"; n.c1 = null; n.c2 = null } else n.kind = "curve"
                n.nodeType = "autosmooth"
                at = k
            }
            "add_node" -> {
                val k = index(a, ns)
                val n = ns[k]
                if (n.prev < 0) fail(EngineError.ARG, "index: a node that ends a segment (not a path's first)")
                if (ns.size >= MAX) fail(EngineError.RANGE, "liquify holds $MAX nodes at most")
                point(a, "at") ?: fail(EngineError.ARG, "at: [x, y]")
                val p = ns[n.prev]
                val m = third(p.c, n.c, 0.5)
                val nk = ns.size
                ns += N(n.kind, "autosmooth", p.warpType, n.prev, k, m, third(p.r, n.r, 0.5), third(p.s, n.s, 0.5), null, null,
                    (p.control1 + n.control1) / 2, (p.control2 + n.control2) / 2)
                p.next = nk
                n.prev = nk
                at = nk
            }
            "delete" -> {
                val k = index(a, ns)
                val whole = (a["path"] as? JsonPrimitive)?.booleanOrNull == true
                if (whole) {
                    var first = k
                    while (ns[first].prev >= 0) first = ns[first].prev
                    val members = generateSequence(first) { ns[it].next.takeIf { n -> n >= 0 } }.toList().sortedDescending()
                    for (i in members) removeAt(ns, i)
                } else {
                    val n = ns[k]
                    if (n.prev < 0 && n.next >= 0) { ns[n.next].prev = -1; ns[n.next].kind = "move" }
                    else if (n.prev >= 0) { ns[n.prev].next = n.next; if (n.next >= 0) ns[n.next].prev = n.prev }
                    removeAt(ns, k)
                }
            }
            else -> fail(EngineError.NOT_FOUND, "liquify: no action \"$action\"")
        }
        smooth(ns)
        return write(ns) to at
    }
}
