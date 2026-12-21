// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.graph.FILMIC_OP
import app.dtandroid.darkroom.ui.graph.FilmicCurve
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 5.8 parity: filmic rgb's curve graph reads the engine's "curve" answer and splits it where desktop changes colour. */
class FilmicGraphTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun parsesTheStandInAnswerAndSplitsTheOutOfRangeEnd() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root, thumbnails = false)
        val k = FilmicCurve.parse(c.engineRead { it.moduleAction(FILMIC_OP, 0, "curve") })
        assertNotNull(k)
        assertEquals(256, k!!.points.size)
        assertEquals(5, k.nodes.size)
        assertEquals(0.4 to 0.7, k.latitude)
        assertFalse(k.contrastClamped)
        val segs = k.segments()
        assertEquals(listOf(false, true), segs.map { it.second })
        // joined: the out-of-range segment starts where the normal one ends
        assertEquals(segs[0].first.last(), segs[1].first.first())
        assertTrue(segs.sumOf { it.first.size } == 257)
    }

    @Test fun nothingWithoutPoints() {
        assertEquals(null, FilmicCurve.parse(kotlinx.serialization.json.JsonObject(emptyMap())))
    }
}
