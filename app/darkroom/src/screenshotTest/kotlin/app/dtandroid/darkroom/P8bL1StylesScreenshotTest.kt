// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.DarkroomLayout
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P8b item 4 on the phone (l1, stand-in engine): the styles tab as list and as grid, with the photo rendered
 * with each style (made without touching the history), a folder, the preview bar: cancel leaves the history as it
 * was, append adds the style as one undo step.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP8bStylesScreenshots : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    private fun files(c: DarkroomController): List<Pair<String, ByteArray>> {
        val exp = c.state.value.modules.first { it.op == "exposure" }
        val cb = c.state.value.modules.first { it.op == "colorbalancergb" }
        val out = ArrayList<Pair<String, ByteArray>>()
        for (i in 1..4) out += "look $i.dtstyle" to P3bFiles.style("pack|look %02d".format(i), "",
            listOf(P3bFiles.item(exp, mapOf("exposure" to JsonPrimitive(0.3 * i))), P3bFiles.item(cb, mapOf("vibrance" to JsonPrimitive(0.05 * i)))))
        for (i in 1..5) out += "camera $i.dtstyle" to P3bFiles.style("_l10n_darktable|_l10n_camera styles|Camera ${100 + i}", "", listOf(P3bFiles.item(exp)))
        out += "mono.dtstyle" to P3bFiles.style("monochrome", "black and white", listOf(P3bFiles.item(cb, mapOf("saturation_global" to JsonPrimitive(-1.0)))))
        return out
    }

    private fun tap(desc: String) {
        compose.onNodeWithContentDescription(desc).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun listGridFolderPreview() {
        val c = show(tokens = l1) {
            stylesPresets.import(files(this), tmp.newFolder())
            stylesPresets.setPage(null)
            stylesPresets.toggleFavorite("monochrome")
        }
        val n0 = c.state.value.history.items.size
        val e0 = c.state.value.history.end
        val mods0 = c.state.value.modules
        compose.onNodeWithContentDescription("tool styles").performClick()
        compose.waitForIdle()
        waitUntil("styles read") { c.stylesPresets.state.value.styles != null }
        // brief P8d item 9: list / grid is chosen in settings › interface; the tab has no switch
        compose.onNodeWithContentDescription("styles as list").assertDoesNotExist()
        settle(c)
        capture("phone-l1-p8b-30-styles-list")
        compose.runOnIdle { c.l1.update { it.copy(stylesView = L1StylesView.GRID) } }
        compose.waitForIdle()
        assertEquals(L1StylesView.GRID, c.l1.prefs.value.stylesView)
        compose.onNodeWithContentDescription("style folder darktable, 5 styles").assertExists()
        compose.onNodeWithContentDescription("style folder pack, 4 styles").assertExists()
        compose.onNodeWithContentDescription("style monochrome").assertExists()
        // the photo rendered with each style shown, in the background; the edit is not touched
        waitUntil("thumbnails") { c.l1Styles.state.value.thumbs.isNotEmpty() }
        settle(c)
        waitUntil("thumbnails") { c.l1Styles.state.value.thumbs.isNotEmpty() }
        assertEquals(n0, c.state.value.history.items.size)
        assertEquals(e0, c.state.value.history.end)
        assertEquals(mods0.map { it.key to it.params }, c.state.value.modules.map { it.key to it.params })
        settle(c)
        capture("phone-l1-p8b-31-styles-grid")
        // a folder, and back
        tap("style folder pack, 4 styles")
        compose.onNodeWithContentDescription("back to pack").assertExists()
        compose.onNodeWithContentDescription("style look 01").assertExists()
        settle(c)
        capture("phone-l1-p8b-32-styles-folder")
        // preview: the bar; cancel: the history as it was
        tap("style look 01")
        waitUntil("previewing") { c.l1Styles.state.value.previewing == "pack|look 01" && !c.l1Styles.state.value.busy }
        compose.onNodeWithContentDescription("style preview pack|look 01").assertExists()
        compose.onNodeWithContentDescription("tool styles").assertDoesNotExist()
        settle(c)
        capture("phone-l1-p8b-33-style-preview-bar")
        compose.onNodeWithText("cancel").performClick()
        waitUntil("cancelled") { c.l1Styles.state.value.previewing == null && !c.l1Styles.state.value.busy }
        assertEquals(n0, c.state.value.history.items.size)
        assertEquals(e0, c.state.value.history.end)
        assertEquals(mods0.map { it.key to it.params }, c.state.value.modules.map { it.key to it.params })
        // append: the style's items on top, one undo step
        compose.onNodeWithContentDescription("back to pack").assertExists()
        tap("style look 01")
        waitUntil("previewing") { c.l1Styles.state.value.previewing == "pack|look 01" && !c.l1Styles.state.value.busy }
        compose.onNodeWithText("append").performClick()
        waitUntil("appended") { c.l1Styles.state.value.previewing == null && !c.l1Styles.state.value.busy }
        assertTrue("append added items", c.state.value.history.items.size > n0)
        runBlocking { c.undo() }
        waitUntil("undone") { c.state.value.history.items.size == n0 }
        assertEquals(e0, c.state.value.history.end)
        // the time from the tap to the style on the photo's state, stand-in engine (x86_64, 2 cores; not the phone)
        println("P8b stand-in style preview ms: ${c.l1Styles.state.value.lastPreviewMs}, thumbnail ms: ${c.l1Styles.state.value.lastThumbMs}")
    }
}
