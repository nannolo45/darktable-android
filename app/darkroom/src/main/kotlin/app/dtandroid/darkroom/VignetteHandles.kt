// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.paramAt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.max
import kotlin.math.min

/*
 * Brief X7: vignetting's handles on the photo (the manual's "vignetting" page; vignette.c gui_post_expose, _get_grab,
 * mouse_moved). While the module's panel is open the photo shows the inner ellipse (fall-off start) and the outer one
 * (end of the fall-off) around the centre, with five handles: the centre (moves the vignette), the right and top points
 * of the inner ellipse (width and height: desktop changes the width/height ratio, and the scale where the ratio passes
 * 1) and of the outer ellipse (the fall-off radius). Desktop's ctrl+drag (scale only) has no phone counterpart: the
 * "fall-off start" slider does it. Positions are fractions of the picture shown (desktop's pzx, pzy of the preview);
 * every drag is one history item (the controller's graph drag), the sliders follow.
 */

const val VIGNETTE_OP = "vignette"

/** The vignette as desktop draws it, in pixels of a picture [wd] x [ht]: centre, inner half axes, outer half axes. */
data class VignetteShape(val cx: Double, val cy: Double, val w: Double, val h: Double, val fx: Double, val fy: Double)

data class VignetteParams(val scale: Double, val falloff: Double, val cx: Double, val cy: Double, val autoratio: Boolean, val whratio: Double) {
    companion object {
        fun of(m: ModuleInstance): VignetteParams {
            fun n(p: String, d: Double) = (m.params.paramAt(p) as? JsonPrimitive)?.doubleOrNull ?: d
            val auto = (m.params.paramAt("autoratio") as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.doubleOrNull?.let { d -> d != 0.0 }) } ?: false
            return VignetteParams(n("scale", 80.0), n("falloff_scale", 50.0), n("center.x", 0.0), n("center.y", 0.0), auto, n("whratio", 1.0))
        }
    }
}

data class VignetteUi(
    val key: InstanceKey? = null,
    /** the parameters while a finger moves a handle (shown at once), else null */
    val live: VignetteParams? = null,
    /** what the finger holds: desktop's grab (1 centre, 2 width, 4 height, 8 fall-off right, 16 fall-off top), 0 none */
    val grab: Int = 0,
)

object VignetteMath {
    const val GRAB_CENTER = 1
    const val GRAB_WIDTH = 2
    const val GRAB_HEIGHT = 4
    const val GRAB_FALLOFF_X = 8
    const val GRAB_FALLOFF_Y = 16

    /** gui_post_expose / mouse_moved: the shape for parameters [p] on a picture [wd] x [ht]. */
    fun shape(p: VignetteParams, wd: Double, ht: Double): VignetteShape {
        val bigger = max(wd, ht)
        val smaller = min(wd, ht)
        val x = (p.cx + 1.0) * 0.5 * wd
        val y = (p.cy + 1.0) * 0.5 * ht
        var w = p.scale * 0.01 * 0.5 * wd
        var h = p.scale * 0.01 * 0.5 * ht
        var fx = w + p.falloff * 0.01 * 0.5 * wd
        var fy = h + p.falloff * 0.01 * 0.5 * ht
        if (!p.autoratio) {
            val f1 = bigger / smaller
            if (wd >= ht) {
                val f2 = (2.0 - p.whratio) * f1
                if (p.whratio <= 1) { h *= f1; w *= p.whratio; fx *= p.whratio; fy *= f1 }
                else { h *= f2; fy *= f2 }
            } else {
                val f2 = p.whratio * f1
                if (p.whratio <= 1) { w *= f2; fx *= f2 }
                else { w *= f1; h *= (2.0 - p.whratio); fx *= f1; fy *= (2.0 - p.whratio) }
            }
        }
        return VignetteShape(x, y, w, h, fx, fy)
    }

    /** _get_grab with the finger at ([px], [py]) pixels and a reach of [radius] pixels (desktop: 5 px). */
    fun grab(s: VignetteShape, px: Double, py: Double, radius: Double): Int {
        val x = px - s.cx
        val y = py - s.cy
        fun near(ax: Double, ay: Double) = (x - ax) * (x - ax) + (y - ay) * (y - ay) <= radius * radius
        return when {
            near(s.w, 0.0) -> GRAB_WIDTH
            near(0.0, -s.h) -> GRAB_HEIGHT
            near(0.0, 0.0) -> GRAB_CENTER
            near(s.fx, 0.0) -> GRAB_FALLOFF_X
            near(0.0, -s.fy) -> GRAB_FALLOFF_Y
            else -> 0
        }
    }

    /** mouse_moved with the button down (no ctrl): the new parameters for [grab] with the finger at ([pzx], [pzy]) (fractions). */
    fun move(p: VignetteParams, grab: Int, pzx: Double, pzy: Double, wd: Double, ht: Double): VignetteParams {
        val bigger = max(wd, ht)
        val s = shape(p, wd, ht)
        return when (grab) {
            GRAB_CENTER -> p.copy(cx = (pzx * 2.0 - 1.0).coerceIn(-1.0, 1.0), cy = (pzy * 2.0 - 1.0).coerceIn(-1.0, 1.0))
            GRAB_WIDTH -> {
                val mx = 0.5 * (if (p.whratio <= 1.0) bigger * p.whratio else bigger)
                val nw = min(bigger, max(0.1, pzx * wd - s.cx))
                val ratio = nw / s.h
                if (ratio <= 1.0) p.copy(whratio = ratio.coerceIn(0.0, 2.0))
                else p.copy(scale = (100.0 * nw / mx).coerceIn(0.0, 200.0), whratio = (2.0 - 1.0 / ratio).coerceIn(0.0, 2.0))
            }
            GRAB_HEIGHT -> {
                val nh = min(bigger, max(0.1, s.cy - pzy * ht))
                val ratio = nh / s.w
                val mx = 0.5 * (if (ratio <= 1.0) bigger * (2.0 - p.whratio) else bigger)
                if (ratio <= 1.0) p.copy(whratio = (2.0 - ratio).coerceIn(0.0, 2.0))
                else p.copy(scale = (100.0 * nh / mx).coerceIn(0.0, 200.0), whratio = (1.0 / ratio).coerceIn(0.0, 2.0))
            }
            GRAB_FALLOFF_X -> {
                val nfx = pzx * wd - s.cx
                val mx = 0.5 * (if (p.whratio <= 1.0) bigger * p.whratio else bigger)
                val d = min(2.0 * mx, max(0.0, nfx - s.w))
                p.copy(falloff = (100.0 * d / mx).coerceIn(0.0, 200.0))
            }
            GRAB_FALLOFF_Y -> {
                val nfy = s.cy - pzy * ht
                val mx = 0.5 * (if (p.whratio > 1.0) bigger * (2.0 - p.whratio) else bigger)
                val d = min(2.0 * mx, max(0.0, nfy - s.h))
                p.copy(falloff = (100.0 * d / mx).coerceIn(0.0, 200.0))
            }
            else -> p
        }
    }

    /** The parameters a move from [a] to [b] changes (the others are not written). */
    fun writes(a: VignetteParams, b: VignetteParams): Map<String, JsonPrimitive> {
        val out = LinkedHashMap<String, JsonPrimitive>()
        fun f(v: Double) = JsonPrimitive(v.toFloat().toDouble())
        if (a.cx != b.cx) out["center.x"] = f(b.cx)
        if (a.cy != b.cy) out["center.y"] = f(b.cy)
        if (a.scale != b.scale) out["scale"] = f(b.scale)
        if (a.falloff != b.falloff) out["falloff_scale"] = f(b.falloff)
        if (a.whratio != b.whratio) out["whratio"] = f(b.whratio)
        return out
    }

    /** Points of an ellipse (half axes [rx], [ry] pixels around [cx], [cy]) as fractions of the picture, for drawing. */
    fun ring(cx: Double, cy: Double, rx: Double, ry: Double, wd: Double, ht: Double, n: Int = 64): List<Pair<Double, Double>> =
        (0 until n).map { i -> val t = 2 * Math.PI * i / n; (cx + rx * kotlin.math.cos(t)) / wd to (cy + ry * kotlin.math.sin(t)) / ht }
}

/** The handles' state and the finger on them; the photo calls [touchDown], [touchMove], [touchUp]. */
class VignetteHandles internal constructor(private val c: DarkroomController) {
    private val _state = MutableStateFlow(VignetteUi())
    val state: StateFlow<VignetteUi> = _state.asStateFlow()

    /** the picture's size in pixels (the photo sets it), for the shape's proportions */
    @Volatile var pictureW = 0.0
        private set
    @Volatile var pictureH = 0.0
        private set
    private var start: VignetteParams? = null

    fun setPictureSize(w: Int, h: Int) { pictureW = w.toDouble(); pictureH = h.toDouble() }

    /** The vignetting instance whose panel is open on an editable photo, else null. */
    fun wanted(s: DarkroomState): InstanceKey? =
        s.expanded?.takeIf { it.op == VIGNETTE_OP && s.info != null && !s.loading && !s.readOnly && s.modules.any { m -> m.key == it } }

    fun active(s: DarkroomState): Boolean = wanted(s) != null && !s.before && s.cropTool == null && pictureW > 0 && pictureH > 0

    /** The parameters shown: the drag's while a finger moves, else the instance's. */
    fun shown(s: DarkroomState): VignetteParams? {
        val k = wanted(s) ?: return null
        _state.value.live?.takeIf { _state.value.key == k }?.let { return it }
        return s.modules.firstOrNull { it.key == k }?.let { VignetteParams.of(it) }
    }

    /** A finger down at ([x], [y]) (fractions); [reachX]: half a touch target as a fraction of the width. True when it takes a handle. */
    fun touchDown(x: Double, y: Double, reachX: Double): Boolean {
        val s = c.state.value
        val k = wanted(s) ?: return false
        val p = shown(s) ?: return false
        val g = VignetteMath.grab(VignetteMath.shape(p, pictureW, pictureH), x * pictureW, y * pictureH, reachX * pictureW)
        if (g == 0) return false
        start = p
        _state.value = VignetteUi(k, p, g)
        return true
    }

    fun touchMove(x: Double, y: Double) {
        val u = _state.value
        val k = u.key ?: return
        val p = u.live ?: return
        if (u.grab == 0) return
        val next = VignetteMath.move(p, u.grab, x, y, pictureW, pictureH)
        val w = VignetteMath.writes(start ?: p, next)
        _state.update { it.copy(live = next) }
        if (w.isNotEmpty()) c.curveDrag(k, w)
    }

    fun touchUp() {
        val k = _state.value.key
        if (k != null) c.curveEnd(k)
        start = null
        _state.update { it.copy(live = null, grab = 0) }
    }

    fun reset() { start = null; _state.value = VignetteUi() }
}
