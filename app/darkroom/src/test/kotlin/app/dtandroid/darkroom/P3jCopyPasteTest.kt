// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.ParamValue
import app.dtandroid.engine.api.PasteMode
import app.dtandroid.engine.api.HistorySelection
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P3j: the selective copy sheet's defaults (the modules a plain copy takes ticked, those unsafe to copy not),
 * the remembered paste mode, a paste onto the open photo, and a paste onto several photos of the series on the
 * stand-in engine (their XMP written, the photo source told, the darkroom's photo open again).
 */
class P3jCopyPasteTest {
    @get:Rule val tmp = TemporaryFolder()

    private suspend fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) =
        withTimeout(ms) { while (!cond()) delay(10) }.also { assertTrue(what, cond()) }

    private suspend fun exposureOf(c: DarkroomController): Double =
        c.engineRead { e -> (e.modules().first { it.op == "exposure" && it.priority == 0 }.params["exposure"] as JsonPrimitive).doubleOrNull!! }

    @Test fun copySheetTicksWhatAPlainCopyTakes() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root)
        c.engineChange { it.paramSet("exposure", 0, "exposure", ParamValue.of(0.8)) }
        c.copyPaste.openCopySheet()
        val sheet = c.copyPaste.state.value.sheet
        assertNotNull("the sheet opened", sheet)
        val byOp = sheet!!.lines.associateBy { it.item.op }
        assertTrue("exposure is ticked", byOp["exposure"]!!.checked)
        for (op in listOf("temperature", "rawprepare", "flip")) byOp[op]?.let { assertFalse("$op is not ticked", it.checked) }
        assertTrue(sheet.lines.all { it.checked == (it.item.safe && !it.item.inputSpecific) })
        c.copyPaste.selectAll(false)
        // nothing ticked but the module order (on, as desktop's box): the module order alone; with it off, nothing
        assertEquals(HistorySelection(emptyList(), emptyList(), true), c.copyPaste.selectionOf(c.copyPaste.state.value.sheet!!))
        c.copyPaste.toggleModuleOrder()
        assertEquals(null, c.copyPaste.selectionOf(c.copyPaste.state.value.sheet!!))
        c.copyPaste.toggleModuleOrder()
        c.copyPaste.toggle(byOp["exposure"]!!.item.num)
        c.copyPaste.copySelected()
        val cb = c.copyPaste.state.value.clipboard
        assertNotNull(cb)
        assertTrue(cb!!.parts)
        assertEquals(listOf("exposure"), cb.items.filter { it.selected == true }.map { it.op })
    }

    /** Owner (10 Dec 2026): a selective copy of the module order alone; the paste moves modules, not the history. */
    @Test fun moduleOrderAlone() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root)
        c.instanceMove(InstanceKey("exposure", 0), up = true)
        val order = { runBlocking { c.engineRead { e -> e.modules().sortedBy { it.iopOrder }.map { "${it.op}.${it.priority}" } } } }
        val copied = order()
        c.copyPaste.openCopySheet()
        c.copyPaste.selectAll(false)
        c.copyPaste.copySelected()
        assertEquals("module order copied", c.state.value.message)
        val cb = c.copyPaste.state.value.clipboard!!
        assertTrue(cb.orderOnly)
        c.openPhoto(1)
        waitFor("photo 2 open") { c.state.value.info != null && c.state.value.index == 1 }
        val before = order()
        assertTrue("photo 2 starts in another order", before != copied)
        val h0 = c.state.value.history
        c.copyPaste.openPasteSheet()
        val sheet = c.copyPaste.state.value.sheet!!
        assertTrue(sheet.orderOnly)
        assertTrue("paste is offered with no item", sheet.canRun)
        c.copyPaste.closeSheetAndPaste(PasteMode.APPEND)
        waitFor("pasted") { order() == copied }
        assertEquals("the history is left alone", h0.items, c.state.value.history.items)
        c.undo()
        assertEquals(before, order())
    }

    /**
     * Owner (25 Dec 2026): copy in the lighttable said "the history could not be copied" and selective copy opened
     * nothing: a tile that scrolled away while its picture was made left its photo open in the engine.
     */
    @Test fun copyInTheLighttableAfterACancelledThumbnail() = runBlocking<Unit> {
        val (c, engine) = TestSetup.controller(tmp.root)
        c.engineChange { it.paramSet("exposure", 0, "exposure", ParamValue.of(0.8)) }
        val (first, second) = c.state.value.series.items
        c.closePhoto()
        val inside = CompletableDeferred<Unit>()
        val tile = CoroutineScope(Dispatchers.Default).launch {
            c.withPhotoSession(second.rawPath, second.xmpPath) { inside.complete(Unit); awaitCancellation() }
        }
        withTimeout(20_000) { inside.await() }
        tile.cancelAndJoin()
        assertTrue("the cancelled session is closed", runCatching { engine.imageInfo() }.isFailure)

        assertEquals("copied", null, c.copyPaste.copyFrom(first))
        assertNotNull(c.copyPaste.state.value.clipboard)
        assertEquals("the sheet opened", null, c.copyPaste.openCopySheetFor(first))
        assertNotNull(c.copyPaste.state.value.sheet)
        c.copyPaste.copySelected()
        assertEquals(null, c.copyPaste.state.value.sheet)
        assertTrue("the lighttable is told", c.copyPaste.state.value.note!!.endsWith("copied"))
    }

    /** With another photo open nothing is copied, and that is said (it said "copied"). */
    @Test fun copyWhileAnotherPhotoIsOpenSaysSo() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root)
        val other = c.state.value.series.items[1]
        assertNotNull(c.copyPaste.copyFrom(other))
        assertEquals(null, c.copyPaste.state.value.clipboard)
        assertNotNull(c.copyPaste.openCopySheetFor(other))
        assertEquals(null, c.copyPaste.state.value.sheet)
    }

    @Test fun pasteModeIsRemembered() = runBlocking<Unit> {
        val f = File(tmp.root, "settings/paste-mode.txt")
        val (c, _) = TestSetup.controller(File(tmp.root, "a"))
        assertEquals(PasteMode.APPEND, c.copyPaste.state.value.mode)
        c.copyPaste.modeFile = f
        c.copyPaste.setMode(PasteMode.OVERWRITE)
        val (c2, _) = TestSetup.controller(File(tmp.root, "b"))
        c2.copyPaste.modeFile = f
        assertEquals(PasteMode.OVERWRITE, c2.copyPaste.state.value.mode)
    }

    @Test fun pasteOntoTheOpenPhotoAndOntoSeveralPhotos() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root)
        val left = mutableListOf<String>()
        c.source = object : PhotoSource {
            override suspend fun prepare(item: SeriesItem, progress: (String, Float?) -> Unit) = item
            override fun left(item: SeriesItem) { synchronized(left) { left += item.fileName } }
        }
        c.copyPaste.paste()
        assertEquals(CopyPaste.NOTHING_COPIED, c.state.value.message)
        c.engineChange { it.paramSet("exposure", 0, "exposure", ParamValue.of(0.8)) }
        c.copyPaste.copy()
        assertNotNull(c.copyPaste.state.value.clipboard)
        c.copyPaste.paste()
        assertEquals("this is the photo the history was copied from", c.state.value.message)

        // onto the open photo of another index
        val items = c.state.value.series.items
        assertTrue("the series has at least three photos", items.size >= 3)
        c.openPhoto(1)
        waitFor("photo 2 open") { c.state.value.info != null && c.state.value.index == 1 }
        c.copyPaste.paste(PasteMode.APPEND)
        assertEquals(0.8, exposureOf(c), 1e-6)

        // onto photos 3 and 4 while photo 2 stays open in the darkroom (photo 1 is the one copied from: refused, as desktop)
        c.copyPaste.choosePhotos()
        c.copyPaste.togglePhoto(2)
        c.copyPaste.togglePhoto(3)
        c.copyPaste.pasteOntoChosen()
        waitFor("the paste ends") { c.copyPaste.state.value.job?.running == false }
        val job = c.copyPaste.state.value.job!!
        assertEquals(job.message, 2, job.done)
        assertEquals(0, job.failed)
        waitFor("the darkroom's photo is open again") { c.state.value.info != null && c.state.value.index == 1 }
        assertTrue(left.containsAll(listOf(items[2].fileName, items[3].fileName)))

        // each pasted XMP opens with the copied exposure on a fresh engine
        val e = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        e.init(EnginePaths(tmp.root.path, tmp.root.path, tmp.root.path, tmp.root.path, tmp.root.path))
        for (i in listOf(2, 3)) {
            assertTrue("XMP of photo ${i + 1} written", File(items[i].xmpPath).isFile)
            e.open(items[i].rawPath, items[i].xmpPath)
            val v = (e.modules().first { it.op == "exposure" && it.priority == 0 }.params["exposure"] as JsonPrimitive).doubleOrNull!!
            assertEquals(0.8, v, 1e-6)
            e.close()
        }
    }
}
