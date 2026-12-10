// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Owner, 10 Dec 2026: modern's darkroom workspace in the darktable and sumi themes (phone): the module layout's name
 * over the groups, which sit as tabs above the list (default) or as a narrow strip beside it (settings).
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneWorkspaceScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun check(skin: Skin, name: String) {
        val c = show(tokens = DtTokens.load(skin), group = null)
        compose.onNodeWithContentDescription("module layouts: ${c.state.value.layoutName}").assertExists()
        compose.onNodeWithContentDescription("active modules").assertExists()
        assertEquals(GroupsPlacement.TABS, c.l1.prefs.value.groupsPlacement)
        capture("phone-workspace-$name-tabs")
        compose.runOnIdle { c.l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        settle(c)
        compose.onNodeWithContentDescription("active modules").performClick()
        compose.waitForIdle()
        assertEquals(GroupTab.Active, c.state.value.group)
        settle(c)
        capture("phone-workspace-$name-strip")
        // the header opens darktable's layouts menu
        compose.onNodeWithContentDescription("module layouts: ${c.state.value.layoutName}").performClick()
        compose.waitForIdle()
        assertEquals(Overlay.Layouts, c.state.value.overlay)
    }

    @Test
    fun darktable() = check(Skin.DARKTABLE, "darktable")

    @Test
    fun sumi() = check(Skin.SUMI, "sumi")
}
