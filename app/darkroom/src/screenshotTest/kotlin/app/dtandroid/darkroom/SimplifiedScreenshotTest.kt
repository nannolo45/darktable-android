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
        assertEquals(SimpleGroup.MIXER, c.state.value.simpleGroup)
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

    @Test
    fun sumi() = check(Skin.SUMI, "sumi")
}
