// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.fullName
import app.dtandroid.darkroom.ui.l1.L1Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P8b item 3 on the phone (l1, stand-in engine): the modules tab's header (module layout, view switch) and its
 * three views; a module opened from a grid tile and changed; a long press on a tile switches its module.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP8bModulesScreenshots : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    private fun view(c: DarkroomController, v: L1ModulesView) {
        // brief P8d item 9: the view is chosen in settings › interface (as its choice does); the tab has no switch
        compose.onNodeWithContentDescription("modules as ${v.key}").assertDoesNotExist()
        compose.runOnIdle { c.l1.update { it.copy(modulesView = v) } }
        compose.waitForIdle()
        assertEquals(v, c.l1.prefs.value.modulesView)
    }

    @Test
    fun listGridRail() {
        val c = show(tokens = l1, group = null)
        compose.onNodeWithContentDescription("module layout ${c.state.value.layoutName}").assertExists()
        settle(c)
        capture("phone-l1-p8b-20-modules-list")
        // the sections row belongs to the list
        val g = groupOf(c, "exposure")
        val gName = c.state.value.layout.groups[g.index].name
        compose.onNodeWithContentDescription("group $gName", substring = true).assertExists()
        view(c, L1ModulesView.GRID)
        compose.onNodeWithContentDescription("group $gName", substring = true).assertDoesNotExist()
        // the chips: active, quick (when the layout shows it), then the groups
        assertEquals(GroupTab.Active, L1Model.chips(c.state.value).first().tab)
        compose.onNodeWithContentDescription("chip $gName", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(g, c.state.value.group)
        compose.onNodeWithContentDescription("module exposure").assertExists()
        settle(c)
        capture("phone-l1-p8b-21-modules-grid")
        // a tile opens its module alone, with "‹ group"
        compose.onNodeWithContentDescription("module exposure").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(exposure, c.state.value.forceShow)
        assertEquals(exposure, c.state.value.expanded)
        compose.onNodeWithContentDescription("back to $gName").assertExists()
        compose.onNodeWithContentDescription("Instances of exposure").assertExists()
        settle(c)
        capture("phone-l1-p8b-22-modules-grid-open")
        compose.onNodeWithContentDescription("back to $gName").performClick()
        compose.waitForIdle()
        assertNull(c.state.value.forceShow)
        assertEquals(g, c.state.value.group)
        // long press: power
        val m = c.visibleModules(c.state.value).first { it.canSwitch && it.key != exposure }
        compose.onNodeWithContentDescription("module ${if (m.instanceName.isEmpty() || m.instanceName.startsWith("_builtin_")) m.name else fullName(m)}").performScrollTo().performTouchInput { longClick() }
        waitUntil("${m.name} switched") { c.state.value.modules.first { it.key == m.key }.enabled != m.enabled }
        assertNull("a long press does not open the module", c.state.value.forceShow)
        // rail
        view(c, L1ModulesView.RAIL)
        compose.onNodeWithContentDescription("rail active", substring = true).assertExists()
        settle(c)
        capture("phone-l1-p8b-23-modules-rail")
        compose.onNodeWithContentDescription("rail active", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(GroupTab.Active, c.state.value.group)
        compose.onNodeWithContentDescription("rail $gName", substring = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("module exposure").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(exposure, c.state.value.forceShow)
        compose.onNodeWithContentDescription("back to $gName").assertExists()
        // the view is remembered with the other l1 choices
        assertTrue(c.l1.prefs.value.toJson().contains("\"modules_view\":\"rail\""))
    }
}
