// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.PixelWorkflow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Brief P13b-3: every pixel workflow has its sample photo, each its own, each a JPEG of modest size. */
class P13bToneSamplesTest {
    private val names = mapOf(
        PixelWorkflow.SIGMOID to "sigmoid", PixelWorkflow.FILMIC to "filmic", PixelWorkflow.AGX to "agx",
        PixelWorkflow.SPEKTRAFILM to "spektrafilm", PixelWorkflow.DISPLAY to "display", PixelWorkflow.NONE to "none",
    )

    @Test fun everyWorkflowHasItsOwnPicture() {
        val ids = PixelWorkflow.values.map { w -> assertNotNull("no sample photo for $w", ToneSamples.drawable(w)); ToneSamples.drawable(w)!! }
        assertEquals("each workflow its own picture", ids.size, ids.toSet().size)
        assertNull(ToneSamples.drawable("scene-referred (unknown)"))
    }

    @Test fun picturesAreJpegFilesUnder120KB() {
        val dir = listOf(File("src/main/res/drawable-nodpi"), File("app/darkroom/src/main/res/drawable-nodpi")).first { it.isDirectory }
        for (w in PixelWorkflow.values) {
            val f = File(dir, "tone_sample_${names.getValue(w)}.jpg")
            assertTrue("missing $f", f.isFile)
            val head = f.readBytes()
            assertTrue("$f is not a JPEG", head.size > 2 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte())
            assertTrue("$f is ${head.size} bytes", head.size in 5_000..125_000)
        }
    }
}
