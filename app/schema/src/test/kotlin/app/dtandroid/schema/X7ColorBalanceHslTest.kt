// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Brief X7 (JVM): colour balance's HSL sliders (colorbalance.c set_HSL_sliders / HSL_CALLBACK): hue and saturation of
 * the lift, gamma and gain RGB factors halved, written back as hsl2rgb(h, s, 0.5) * 2.
 */
class X7ColorBalanceHslTest {
    private val schema by lazy { SchemaLoader.fromResources() }
    private fun slider(id: Int) = schema.modules.getValue("colorbalance").computed.getValue(id) as ComputedSlider
    private val noRecall: (Int) -> Double? = { null }
    /** the parameters as the engine gives them: lift is an array (factor, red, green, blue) */
    private fun lift(r: Double, g: Double, b: Double) =
        JsonObject(mapOf("lift" to kotlinx.serialization.json.JsonArray(listOf(1.0, r, g, b).map { JsonPrimitive(it) })))
    private fun JsonObject.at(i: Int) = ((this["lift"] as kotlinx.serialization.json.JsonArray)[i] as JsonPrimitive).double
    /** writes keyed "lift[i]" applied to the array */
    private fun JsonObject.with(w: Map<String, JsonPrimitive>): JsonObject {
        val a = (0..3).map { i -> w["lift[$i]"] ?: JsonPrimitive(at(i)) }
        return JsonObject(this + ("lift" to kotlinx.serialization.json.JsonArray(a)))
    }

    @Test fun hueAndSaturationSlidersAreComputed() {
        for (id in listOf(9, 10, 16, 17, 23, 24)) {
            val c = schema.modules.getValue("colorbalance").control(id) as Control.Slider
            assertEquals("control $id", Binding.Computed, c.binding)
        }
    }

    @Test fun neutralFactorsShowNoSaturation() {
        assertEquals(0.0, slider(10).value(lift(1.0, 1.0, 1.0), noRecall)!!, 1e-6)
    }

    @Test fun writeThenReadBack() {
        val hue = slider(9)
        val sat = slider(10)
        // saturation 40 % on neutral factors, then hue 120 degrees (green)
        val p1 = lift(1.0, 1.0, 1.0)
        val w1 = sat.write(40.0, p1, noRecall)
        assertEquals(setOf("lift[1]", "lift[2]", "lift[3]"), w1.keys)
        val p2 = p1.with(w1)
        val w2 = hue.write(120.0, p2, noRecall)
        val p3 = p2.with(w2)
        assertEquals(120.0, hue.value(p3, noRecall)!!, 0.05)
        assertEquals(40.0, sat.value(p3, noRecall)!!, 0.05)
        assertEquals("the factor is not touched", 1.0, p3.at(0), 0.0)
        val r = p3.at(1)
        val g = p3.at(2)
        assertTrue("green is the largest factor", g > r)
        // lightness 0.5: the factors average around 1 (hsl2rgb(h, s, 0.5) * 2)
        val b = p3.at(3)
        assertEquals(1.0, (maxOf(r, g, b) + minOf(r, g, b)) / 2.0, 1e-5)
    }

    @Test fun hslMatchesColorspacesH() {
        val hsl = Formulas.rgbToHsl(0.8f, 0.2f, 0.2f)
        assertEquals(0.0f, hsl[0], 1e-6f)
        assertEquals(0.5f, hsl[2], 1e-6f)
        val rgb = Formulas.hslToRgb(hsl[0], hsl[1], hsl[2])
        assertEquals(0.8f, rgb[0], 1e-5f)
        assertEquals(0.2f, rgb[1], 1e-5f)
        assertEquals(0.2f, rgb[2], 1e-5f)
    }
}
