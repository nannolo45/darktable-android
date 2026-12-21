// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.paramAt
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief DT58-composite (JVM): composite's hand-built nodes are desktop's area and 3 x 3 alignment; choosing a photo of
 * the series is one history item naming its file, the open photo is refused, "no overlay" clears it, the alignment
 * toggles write 0..8.
 */
class Dt58CompositeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = InstanceKey(OVERLAY_OP, 0)

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    private fun items(c: DarkroomController) = c.state.value.history.items.size
    private fun mod(c: DarkroomController) = c.state.value.modules.first { it.key == key }

    @Test fun theSchemaNodesAreDesktops() {
        val m = TestSetup.schema.modules.getValue(OVERLAY_OP)
        assertNotNull("the area node", m.control(CompositeNodes.AREA))
        assertEquals(9, m.control(CompositeNodes.ALIGNMENT_GRID)!!.children.count { it.label == null })
    }

    @Test fun choosingAPhotoIsOneHistoryItem() = runBlocking {
        val (c, _) = TestSetup.controller(tmp.root)
        c.setViewport(Viewport(400, 300))
        val items0 = items(c)
        val series = c.state.value.series.items
        assertTrue("the test series has more than one photo", series.size > 1)
        // the stand-in series names files it does not make; the overlay must be on the phone
        for (i in 0..1) File(series[i].rawPath).apply { parentFile?.mkdirs(); if (!isFile) writeText("raw") }
        // the open photo is refused, nothing written
        c.chooseOverlayImage(key, series[0])
        assertEquals(items0, items(c))
        assertTrue(c.state.value.message != null)
        // another photo of the series
        c.chooseOverlayImage(key, series[1])
        waitFor("overlay set") { c.composite.filename(mod(c)).isNotEmpty() }
        assertEquals(File(series[1].rawPath).canonicalPath, c.composite.filename(mod(c)))
        assertEquals(1, c.composite.seriesIndex(c.state.value, c.composite.filename(mod(c))))
        assertEquals(items0 + 1, items(c))
        // alignment: top left
        c.framing.setAlignment(key, 0).join()
        waitFor("alignment") { c.composite.alignment(mod(c)) == 0 }
        // no overlay
        c.clearOverlayImage(key)
        waitFor("cleared") { c.composite.filename(mod(c)).isEmpty() }
        assertEquals(0, (mod(c).params.paramAt("imgid") as JsonPrimitive).content.toDouble().toInt())
    }
}
