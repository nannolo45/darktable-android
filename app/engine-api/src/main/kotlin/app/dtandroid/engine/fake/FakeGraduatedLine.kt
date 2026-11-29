// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.fake

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Brief P6g item 2: graduated density's line as desktop computes it (src/iop/graduatednd.c _set_points_from_grad,
 * _set_grad_from_points), for the stand-in engine, which has no distortion: the module's input is the processed
 * picture of [w] x [h] pixels. Points are normalised (0..1) in that picture; rotation in degrees, offset in percent.
 * The engine runs desktop's own code (engine/src/p6g_actions.c, test C48).
 */
object FakeGraduatedLine {
    fun pointsFromGrad(rotation: Double, offset: Double, w: Double, h: Double): List<Double> {
        val v = Math.toRadians(-rotation)
        val sinv = sin(v)
        val p = DoubleArray(4)
        if (sinv == 0.0) {
            if (rotation == 0.0) { p[0] = w * 0.1; p[2] = w * 0.9; p[1] = h * offset / 100.0; p[3] = p[1] }
            else { p[2] = w * 0.1; p[0] = w * 0.9; p[1] = h * (1.0 - offset / 100.0); p[3] = p[1] }
        } else if (abs(sinv) == 1.0) {
            if (rotation == 90.0) { p[0] = w * offset / 100.0; p[2] = p[0]; p[3] = h * 0.1; p[1] = h * 0.9 }
            else { p[0] = w * (1.0 - offset / 100.0); p[2] = p[0]; p[1] = h * 0.1; p[3] = h * 0.9 }
        } else {
            val cosv = cos(v)
            var xx1 = (sinv - cosv + 1.0 - offset / 50.0) * w * 0.5 / sinv
            var xx2 = (sinv + cosv + 1.0 - offset / 50.0) * w * 0.5 / sinv
            var yy1 = 0.0
            var yy2 = h
            val a = h / (xx2 - xx1)
            val b = -xx1 * a
            if (xx2 > w) { yy2 = a * w + b; xx2 = w }
            if (xx2 < 0) { yy2 = b; xx2 = 0.0 }
            if (xx1 > w) { yy1 = a * w + b; xx1 = w }
            if (xx1 < 0) { yy1 = b; xx1 = 0.0 }
            xx2 -= (xx2 - xx1) * 0.1
            xx1 += (xx2 - xx1) * 0.1
            yy2 -= (yy2 - yy1) * 0.1
            yy1 += (yy2 - yy1) * 0.1
            val firstA = if (rotation < 90.0 && rotation > -90.0) xx1 < xx2 else xx2 < xx1
            if (firstA) { p[0] = xx1; p[1] = yy1; p[2] = xx2; p[3] = yy2 } else { p[2] = xx1; p[3] = yy1; p[0] = xx2; p[1] = yy2 }
        }
        return listOf(p[0] / w, p[1] / h, p[2] / w, p[3] / h)
    }

    /** rotation (degrees) and offset (percent) of the line through a and b; (0, 0) where desktop finds none */
    @Suppress("UNUSED_PARAMETER")
    fun gradFromPoints(xa: Double, ya: Double, xb: Double, yb: Double, w: Double, h: Double): Pair<Double, Double> {
        // desktop works on the module's input normalised by its size: here the picture itself
        val p = doubleArrayOf(xa, ya, xb, yb)
        fun r(v: Double) = p[1] * cos(v) - p[0] * sin(v) + p[2] * sin(v) - p[3] * cos(v)
        var v1 = -PI
        var v2 = PI
        val r1 = r(v1)
        var r2: Double
        val pas = PI / 16.0
        do {
            v2 += pas
            r2 = r(v2)
            if (r1 * r2 < 0) break
        } while (v2 <= PI)
        if (v2 == PI) return 0.0 to 0.0
        val eps = 0.0001
        var v: Double
        var iter = 0
        do {
            v = (v1 + v2) / 2.0
            val rv = r(v)
            if (rv < eps && rv > -eps) break
            if (rv * r2 < 0) v1 = v else { r2 = rv; v2 = v }
        } while (iter++ < 1000)
        if (iter >= 1000) return 0.0 to 0.0
        val dx = p[2] - p[0]
        if (dx > eps) {
            if (v >= PI / 2) v -= PI
            if (v < -PI / 2) v += PI
        } else if (dx < -eps) {
            if (v < PI / 2 && v >= 0) v -= PI
            if (v > -PI / 2 && v < 0) v += PI
        } else v = if (p[3] - p[1] <= 0.0) -PI / 2 else PI / 2
        val rotation = Math.toDegrees(-v)
        val ofs = (-2.0 * sin(v) * p[0]) + sin(v) - cos(v) + 1.0 + (2.0 * cos(v) * p[1])
        return rotation to ofs * 50.0
    }
}
