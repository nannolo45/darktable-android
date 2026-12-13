// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.DarkroomLayout
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief X7 on the phone: the masks tab with a raster mask from another module, the fulcrum and the lock; the "add
 * raster mask" sheet; colour correction's grid; monochrome's filter; AgX's curve graph. One setContent per test.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class X7MasksModulesScreenshotTest : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    private val exposure = InstanceKey("exposure", 0)
    private val cbrgb = InstanceKey("colorbalancergb", 0)

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(10) }
        assertTrue("timed out: $what", cond())
    }

    /** both masks on; returns the instance that can use the other's mask */
    private suspend fun DarkroomController.twoMasks(): InstanceKey {
        setView(BottomView.MASKS)
        masks.select(exposure); masks.setMode(MaskMode.DRAWN)
        masks.select(cbrgb); masks.setMode(MaskMode.DRAWN)
        return if (masks.state.value.module!!.rasterSources.any { it.op == "exposure" && it.usable }) cbrgb else exposure
    }

    @Test fun rasterMaskFulcrumAndLock() {
        val c = show {
            val user = twoMasks()
            masks.select(user)
            masks.addRaster(masks.state.value.module!!.rasterSources.first { it.usable })
            masks.setBlendMode("multiply")
            masks.setFulcrum(1.0)
        }
        waitUntil("raster element") { c.masks.state.value.forms.any { it.type == "raster" } }
        compose.onAllNodesWithText("raster mask", substring = true).onFirst().performScrollTo()
        settle(c)
        capture("phone-x7-01-raster-mask-fulcrum")
        compose.onNodeWithText("fulcrum", substring = true).assertExists()
        compose.onNodeWithText("lock mask", substring = true).assertExists()
    }

    @Test fun addRasterSheet() {
        val c = show {
            val user = twoMasks()
            masks.select(user)
            masks.openSheet(MaskSheet.Raster)
        }
        settle(c)
        capture("phone-x7-02-add-raster-sheet")
        compose.onAllNodesWithText("add raster mask", substring = true).onFirst().assertExists()
    }

    @Test fun colourCorrectionGrid() {
        val key = InstanceKey(COLORCORRECTION_OP, 0)
        val c = show {
            setEnabled(key, true)
            setParams(key, mapOf("loa" to JsonPrimitive(-15.0), "lob" to JsonPrimitive(-10.0), "hia" to JsonPrimitive(12.0), "hib" to JsonPrimitive(18.0)))
            toggleExpanded(key)
        }
        compose.onNodeWithContentDescription("colour correction grid", substring = true).performScrollTo()
        settle(c)
        capture("phone-x7-03-colour-correction-grid")
    }

    @Test fun monochromeFilter() {
        val key = InstanceKey(MONOCHROME_OP, 0)
        val c = show {
            setEnabled(key, true)
            setParams(key, mapOf("a" to JsonPrimitive(30.0), "b" to JsonPrimitive(-40.0), "size" to JsonPrimitive(1.5)))
            toggleExpanded(key)
        }
        compose.onNodeWithContentDescription("monochrome filter", substring = true).performScrollTo()
        settle(c)
        capture("phone-x7-04-monochrome-filter")
        compose.onNodeWithText("filter size").assertExists()
    }

    @Test fun agxCurveGraph() {
        val key = InstanceKey("agx", 0)
        val c = show {
            setEnabled(key, true)
            toggleExpanded(key)
        }
        compose.onNodeWithText("show curve").performScrollTo().performClick()
        settle(c)
        compose.onNodeWithContentDescription("AgX tone curve", substring = true).performScrollTo()
        settle(c)
        capture("phone-x7-05-agx-curve")
    }

    @Test fun outputProfileWithUserIcc() {
        val key = InstanceKey("colorout", 0)
        val bytes = ByteArray(200).also { b -> "acsp".forEachIndexed { i, ch -> b[36 + i] = ch.code.toByte() } }
        val c = show {
            icc.picker = { }
            icc.import(listOf("printer-glossy.icc" to bytes, "notes.txt" to ByteArray(10)), "out")
            toggleExpanded(key)
        }
        compose.onNodeWithText("add ICC profile…").performScrollTo()
        settle(c)
        capture("phone-x7-06-output-profile-user-icc")
        compose.onNodeWithText("printer-glossy", substring = true).assertExists()
    }
}
