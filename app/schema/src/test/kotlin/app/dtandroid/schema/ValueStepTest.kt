// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner, 13 Dec 2026: the − / + buttons of the slider value dialog step by the slider's own step, within its range. */
class ValueStepTest {
    private val schema = SchemaLoader.fromResources()
    private fun slider(op: String, label: String) =
        schema.modules.getValue(op).allControls().filterIsInstance<Control.Slider>().first { it.label == label }

    @Test fun aStepIsTheSlidersStepAndStaysInRange() {
        val ev = slider("exposure", "exposure")
        assertTrue("exposure has a step", ev.step > 0.0)
        assertEquals(1.0 + ev.step, ValueFormat.stepped(ev, 1.0, 1), 1e-9)
        assertEquals(1.0 - 3 * ev.step, ValueFormat.stepped(ev, 1.0, -3), 1e-9)
        val hi = maxOf(ev.hardMin, ev.hardMax)
        val lo = minOf(ev.hardMin, ev.hardMax)
        assertEquals(hi, ValueFormat.stepped(ev, hi, 10), 0.0)
        assertEquals(lo, ValueFormat.stepped(ev, lo, -10), 0.0)
    }

    @Test fun everySliderMovesAndStaysInRange() {
        var n = 0
        for (m in schema.modules.values) for (s in m.allControls().filterIsInstance<Control.Slider>()) {
            val lo = minOf(s.hardMin, s.hardMax)
            val hi = maxOf(s.hardMin, s.hardMax)
            if (hi <= lo) continue
            val mid = s.default.coerceIn(lo, hi)
            val up = ValueFormat.stepped(s, mid, 1)
            val down = ValueFormat.stepped(s, mid, -1)
            assertTrue("${m.op} ${s.label}: in range", up in lo..hi && down in lo..hi)
            assertTrue("${m.op} ${s.label}: + moves or is at the top", up > mid || mid >= hi)
            assertTrue("${m.op} ${s.label}: − moves or is at the bottom", down < mid || mid <= lo)
            if (s.integer) assertEquals("${m.op} ${s.label}: whole", Math.round(up).toDouble(), up, 0.0)
            n++
        }
        assertTrue("sliders checked: $n", n > 100)
    }
}
