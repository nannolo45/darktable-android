// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** darktable 5.8 external raster masks: the file names desktop's chooser offers and its info label. */
class X58RasterFileTest {
    @Test
    fun extensions() {
        assertEquals("png", RasterFile.extension("Download/mask.PNG"))
        assertEquals("pfm", RasterFile.extension("depth.pfm"))
        assertEquals(null, RasterFile.extension("mask.tif"))
        assertEquals(null, RasterFile.extension("png"))
    }

    @Test
    fun infoLabel() {
        val side = RasterFile.parse(Json.parseToJsonElement(
            """{"source":"sidecar","entry":"mask-0123456789abcdef","width":300,"height":200,"present":false}""").jsonObject)
        assertFalse(side.present)
        assertEquals("mask 01234567, 300 x 200 (missing from sidecar)", RasterFile.label(side))
        val none = RasterFile.parse(Json.parseToJsonElement("""{"source":"none"}""").jsonObject)
        assertEquals("no mask imported", RasterFile.label(none))
        assertEquals("folder: a.png", RasterFile.label(RasterFileUi(source = "folder", file = "a.png")))
    }
}
