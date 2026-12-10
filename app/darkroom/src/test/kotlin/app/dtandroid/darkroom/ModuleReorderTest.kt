// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.ModuleReorder
import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Owner (10 Dec 2026): a long press on a module, then a drag, moves it in the pipeline, as desktop's drag and drop of
 * module headers; and the module order is a choice when a style is made, as in desktop's styles dialog.
 */
class ModuleReorderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun controller(): DarkroomController {
        val dir = tmp.root
        val engine = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir),
            CoroutineScope(SupervisorJob() + Dispatchers.Default), previewMaxSize = 900)
        c.stylesPresets.settings = MemoryStyleSettings()
        runBlocking { c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = false) }
        return c
    }

    /** The pipeline, first to last, of the modules that are not hidden. */
    private fun DarkroomController.pipe() = state.value.modules.filter { !it.hidden }.sortedBy { it.iopOrder }.map { it.key }

    @Test fun dropSideFollowsTheListAsDesktop() {
        val a = InstanceKey("a", 0); val b = InstanceKey("b", 0); val c = InstanceKey("c", 0)
        val list = listOf(a, b, c) // top to bottom: a is last in the pipeline
        assertNull(ModuleReorder.drop(list, b, b))
        assertNull(ModuleReorder.drop(list, b, null))
        assertEquals(ModuleReorder.Drop(a, above = true), ModuleReorder.drop(list, c, a))
        assertEquals(ModuleReorder.Drop(c, above = false), ModuleReorder.drop(list, a, c))
        assertTrue(ModuleReorder.allowed(ModuleReorder.Drop(a, true), null))
        assertFalse(ModuleReorder.allowed(ModuleReorder.Drop(a, true), setOf(c)))
    }

    @Test fun moveToGoesNextToTheDestinationInOneUndoStep() = runBlocking<Unit> {
        val c = controller()
        val before = c.pipe()
        val ex = InstanceKey("exposure", 0)
        val targets = c.moveTargets(ex)!!
        assertFalse(ex in targets)
        // the farthest later module: exposure goes right after it (above it in the list)
        val i = before.indexOf(ex)
        val later = before.drop(i + 1).last { it in targets }
        val n0 = c.state.value.history.items.size
        c.instanceMoveTo(ex, later)
        val after = c.pipe()
        assertEquals(after.indexOf(later) + 1, after.indexOf(ex))
        assertEquals("one history item", n0 + 1, c.state.value.history.items.size)
        assertTrue("moving switches the module on, as desktop", c.state.value.modules.first { it.key == ex }.enabled)
        c.undo()
        assertEquals(before, c.pipe())
        // an earlier module: right before it (below it in the list)
        val earlier = before.take(i).first { it in targets }
        c.instanceMoveTo(ex, earlier)
        val after2 = c.pipe()
        assertEquals(after2.indexOf(earlier) - 1, after2.indexOf(ex))
    }

    @Test fun styleWithAndWithoutTheModuleOrder() = runBlocking<Unit> {
        val c = controller()
        val sp = c.stylesPresets
        sp.loadStyles()
        c.instanceMove(InstanceKey("exposure", 0), up = true)
        assertTrue(sp.createStyle("with order", "", null))
        assertTrue(sp.style("with order")!!.hasModuleOrder)
        assertTrue(sp.createStyle("without order", "", null, moduleOrder = false))
        assertFalse(sp.style("without order")!!.hasModuleOrder)
        // the overwrite question keeps the choice
        assertFalse(sp.createStyle("without order", "", null, moduleOrder = false))
        assertEquals(SpPage.StyleOverwrite("without order", "", null, moduleOrder = false), sp.state.value.page)
    }
}
