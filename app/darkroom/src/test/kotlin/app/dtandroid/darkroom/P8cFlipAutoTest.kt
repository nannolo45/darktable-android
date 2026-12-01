// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.schema.Control
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Brief P8c: the orientation buttons on "auto" (ORIENTATION_NULL) start from the photo's own orientation, as
 * desktop's do_rotate / _flip_h / _flip_v (src/iop/flip.c) start from dt_image_orientation(). The expected values
 * are those functions evaluated by hand here on the flip bits (1 flip y, 2 flip x, 4 swap xy).
 */
class P8cFlipAutoTest {
    private val row = TestSetup.schema.modules.getValue("flip").controls.single() as Control.ButtonRow
    private val values = TestSetup.schema.modules.getValue("flip").params.getValue("orientation").enumValues

    private fun doRotate(o: Int, cw: Boolean): Int {
        var r = o
        r = if (!cw) { if (r and 4 != 0) r xor 1 else r xor 2 } else { if (r and 4 != 0) r xor 2 else r xor 1 }
        return r xor 4
    }
    private fun flipH(o: Int) = if (o and 4 != 0) o xor 1 else o xor 2
    private fun flipV(o: Int) = if (o and 4 != 0) o xor 2 else o xor 1

    @Test
    fun autoStartsFromTheImageOrientation() {
        for (img in 0..7) {
            val start = FlipAuto.start("ORIENTATION_NULL", img)!!
            assertEquals("image orientation $img", img, values.getValue(start))
            val expect = listOf(doRotate(img, false), doRotate(img, true), flipH(img), flipV(img))
            for ((i, b) in row.buttons.withIndex())
                assertEquals("button ${b.icon} on auto, image orientation $img", expect[i], values.getValue(b.map.getValue(start)))
        }
        // a set orientation is used as it is
        assertEquals("ORIENTATION_ROTATE_180_DEG", FlipAuto.start("ORIENTATION_ROTATE_180_DEG", 5))
    }

    @Test
    fun imageInfoCarriesTheOrientation() {
        val base = """{"width":4,"height":6,"raw_width":6,"raw_height":4,"image_class":"nonraw","read_only":false,
            "exif":{"maker":"","model":"","lens":"","iso":null,"aperture":null,"exposure":null,"focal_length":null,"datetime":null},
            "rating":0,"color_labels":[]"""
        assertEquals(5, ImageInfo.fromJson(Json.parseToJsonElement("$base,\"orientation\":5}")).orientation)
        // an engine without the field (before P8c): no rotation, the old behaviour
        assertEquals(0, ImageInfo.fromJson(Json.parseToJsonElement("$base}")).orientation)
        assertEquals(6, ImageInfo.fromJson(ImageInfo.fromJson(Json.parseToJsonElement("$base,\"orientation\":6}")).toJson()).orientation)
    }
}
