// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.ModuleViews
import app.dtandroid.engine.api.ModuleViewNames
import app.dtandroid.schema.Control
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * P12d (JVM): the modules' own "display mask" views. The table's schema nodes are the desktop buttons and slider quads it
 * names, each view is one the engine knows; a tap on a module that is off switches it on and shows the view; one view at
 * a time with "show mask"; collapsing the module ends it, as desktop's gui_focus does.
 */
class P12dModuleViewsTest {
    @get:Rule val tmp = TemporaryFolder()

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    @Test fun theTableNamesDesktopsButtonsAndQuads() {
        val schema = TestSetup.schema
        for ((k, view) in ModuleViews.buttons) {
            val c = schema.modules.getValue(k.first).control(k.second)
            assertTrue("${k.first} ${k.second} is desktop's toggle button: $c", c is Control.Unsupported && c.kind == "togglebutton")
            assertTrue("${k.first} has the view $view", ModuleViewNames.of(k.first)?.contains(view) == true)
        }
        for ((k, view) in ModuleViews.quads) {
            val c = schema.modules.getValue(k.first).control(k.second)
            assertTrue("${k.first} ${k.second} is a slider: $c", c is Control.Slider)
            assertTrue("${k.first} has the view $view", ModuleViewNames.of(k.first)?.contains(view) == true)
        }
        assertEquals(4, ModuleViews.buttons.size)
        assertEquals(10, ModuleViews.quads.size)
    }

    @Test fun aViewSwitchesItsModuleOnAndEndsWithTheFocus() = runBlocking {
        val (c, _) = TestSetup.controller(tmp.root)
        val te = InstanceKey("toneequal", 0)
        c.toggleExpanded(te)
        c.toggleModuleView(te, "mask")
        waitFor("view on") { c.state.value.moduleView == ModuleView(te, "mask") }
        waitFor("module on") { c.state.value.modules.first { it.key == te }.enabled }
        // a second tap ends it
        c.toggleModuleView(te, "mask")
        waitFor("view off") { c.state.value.moduleView == null }
        // "show mask" and a view: one at a time
        c.toggleModuleView(te, "mask")
        waitFor("view on again") { c.state.value.moduleView != null }
        c.setShowMask(te)
        assertNull("show mask ends the view", c.state.value.moduleView)
        c.setShowMask(null)
        c.toggleModuleView(te, "mask")
        waitFor("view on a third time") { c.state.value.moduleView != null }
        // the module collapsed: the view goes
        c.toggleExpanded(te)
        assertNull("collapsing ends the view", c.state.value.moduleView)
    }
}
