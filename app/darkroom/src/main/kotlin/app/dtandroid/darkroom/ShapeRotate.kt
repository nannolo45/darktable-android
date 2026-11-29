// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.CoordsDirection
import app.dtandroid.engine.api.DarktableEngine
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/*
 * Brief P6h item 2: two fingers turn the selected shape that has a rotation (a mask's ellipse or gradient while it is
 * drawn or edited; retouch's selected ellipse). Desktop turns these shapes with the mouse circling the shape's centre
 * (develop/masks/ellipse.c _ellipse_events_mouse_moved, form_rotating / rotate handle; gradient.c
 * _gradient_events_mouse_moved, form_rotating): dv is the pointer's angle change on the screen (y down), and
 *   ellipse:  rotation += dv   (-dv when the view is mirrored: check_angle < 0)
 *   gradient: rotation -= dv   (+dv when mirrored)
 * Here dv is the angle change of the line between the two fingers. Circles, paths and brush strokes have no rotation
 * and ignore the gesture (the fingers zoom as before). The result is kept in -180..180 as the rotation sliders.
 */
object ShapeRotate {
    /** turns of the fingers' line smaller than this stay a pinch (zoom); larger ones take the shape */
    const val START_DEGREES = 8.0

    /** The angle in degrees of the line from ([ax], [ay]) to ([bx], [by]) on the screen (y down). */
    fun angle(ax: Double, ay: Double, bx: Double, by: Double): Double = Math.toDegrees(atan2(by - ay, bx - ax))

    /** [to] - [from] in -180..180 (the shortest turn). */
    fun delta(from: Double, to: Double): Double = wrap(to - from)

    /** [v] in (-180, 180]. */
    fun wrap(v: Double): Double {
        var r = v % 360.0
        if (r > 180.0) r -= 360.0
        if (r <= -180.0) r += 360.0
        return r
    }

    /** The shape's rotation after the fingers turned by [screenDelta] degrees (desktop's sign rule above). */
    fun rotated(type: String, start: Double, screenDelta: Double, mirrored: Boolean): Double {
        val d = if (mirrored) -screenDelta else screenDelta
        return when (type) {
            "ellipse" -> wrap(start + d)
            "gradient" -> wrap(start - d)
            else -> start
        }
    }

    /** Whether a shape of [type] turns (desktop's shapes with a rotation). */
    fun turns(type: String): Boolean = type == "ellipse" || type == "gradient"

    /**
     * desktop's check_angle: the processed picture's x and y axes taken back to the original image; mirrored when
     * they swap orientation (a flip), as dt_dev_distort_backtransform of the two axis probes there.
     */
    fun mirrored(ox: Pair<Double, Double>, xEnd: Pair<Double, Double>, yEnd: Pair<Double, Double>, ow: Int, oh: Int): Boolean {
        val xx = (xEnd.first - ox.first) * ow; val xy = (xEnd.second - ox.second) * oh
        val yx = (yEnd.first - ox.first) * ow; val yy = (yEnd.second - ox.second) * oh
        val check = atan2(yy, yx) - atan2(xy, xx)
        return atan2(sin(check), cos(check)) < 0.0
    }

    /** The engine's answer for the picture at its centre (false when it cannot tell). */
    suspend fun mirroredIn(e: DarktableEngine): Boolean {
        val r = e.coordsTransform(CoordsDirection.TO_ORIGINAL, listOf(0.5 to 0.5, 0.51 to 0.5, 0.5 to 0.51))
        val p = r.points
        if (p.size < 3 || p.any { it == null } || r.originalWidth <= 0) return false
        return mirrored(p[0]!!, p[1]!!, p[2]!!, r.originalWidth, r.originalHeight)
    }

    /** [pts] (picture fractions of a [w] x [h] picture) turned by [deg] degrees on the screen about [about]. */
    fun turnPoints(pts: List<Pair<Double, Double>>, about: Pair<Double, Double>, deg: Double, w: Double, h: Double): List<Pair<Double, Double>> {
        val a = Math.toRadians(deg)
        val c = cos(a); val s = sin(a)
        return pts.map { (x, y) ->
            val dx = (x - about.first) * w; val dy = (y - about.second) * h
            (about.first + (dx * c - dy * s) / w) to (about.second + (dx * s + dy * c) / h)
        }
    }
}
