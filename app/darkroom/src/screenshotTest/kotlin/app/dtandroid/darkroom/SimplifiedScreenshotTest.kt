// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.simple.SimpleGroup
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Owner, 13 Dec 2026: simplified mode, chosen in the module layouts menu: Lightroom-style sliders over the modules, with
 * the groups as tabs above the sliders or as a strip beside them, as settings › look › module layout says.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SimplifiedScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun check(skin: Skin, name: String) {
        val c = show(tokens = DtTokens.load(skin), group = null)
        compose.runOnIdle { c.chooseSimplified() }
        settle(c)
        assertTrue(c.l1.prefs.value.simplified)
        compose.onNodeWithContentDescription("module layouts: simplified").assertExists()
        compose.onNodeWithContentDescription("exposure").assertExists()
        capture("simplified-$name-tabs-light")
        compose.onNodeWithContentDescription("group color mixer", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(SimpleGroup.MIXER.ordinal, c.state.value.simpleGroup)
        compose.runOnIdle { c.l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        settle(c)
        capture("simplified-$name-strip-mixer")
        // the name opens the module layouts menu, where simplified is chosen and left
        compose.onNodeWithContentDescription("module layouts: simplified").performClick()
        compose.waitForIdle()
        assertEquals(Overlay.Layouts, c.state.value.overlay)
    }

    @Test
    fun darktable() = check(Skin.DARKTABLE, "darktable")

    /** A layout of one's own: two groups, the sliders in another order; then "manage simplified layouts". */
    @Test
    fun ownLayoutAndItsEditor() {
        val c = show(tokens = DtTokens.load(Skin.DARKTABLE), group = null)
        compose.runOnIdle {
            val ed = c.simpleLayouts
            ed.open()
            assertEquals(null, ed.applyName(app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction.NEW, "mine"))
            // keep light and presence, presence first; dehaze to the top of it
            for (i in listOf(6, 5, 4, 3, 0)) ed.removeGroup(i)
            ed.moveGroup(1, up = true)
            ed.moveSlider(0, "dehaze", up = true); ed.moveSlider(0, "dehaze", up = true)
            ed.renameGroup(0, "look")
            ed.addSlider(0, "grain")
            ed.save()
            c.chooseSimpleLayout("mine")
        }
        settle(c)
        compose.onNodeWithContentDescription("module layouts: mine").assertExists()
        compose.onNodeWithContentDescription("group look", substring = true).assertExists()
        compose.onNodeWithContentDescription("grain").assertExists()
        capture("simplified-own-layout")
        compose.runOnIdle { c.openSimpleLayoutEditor() }
        settle(c)
        compose.onNodeWithContentDescription("close manage simplified layouts").assertExists()
        capture("simplified-layout-editor")
        compose.onNodeWithContentDescription("close manage simplified layouts").performClick()
        compose.waitForIdle()
        assertTrue(!c.state.value.simpleLayoutEditor)
    }

    @Test
    fun sumi() = check(Skin.SUMI, "sumi")
}
