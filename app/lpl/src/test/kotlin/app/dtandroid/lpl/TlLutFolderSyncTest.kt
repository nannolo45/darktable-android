// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import app.dtandroid.sidecars.LutImport
import app.dtandroid.sidecars.LutSyncState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Owner, 13 Dec 2026 (X8b question 3): the LUT 3D root folder is choosable and LightPhotoLibrary's LUT sync and the
 * import follow it. The same agent and folder as P6b, pointed at another folder with [app.dtandroid.sidecars.LutFolder.moveTo]:
 * downloads and imports land there, its files go up, the files of the folder left behind are not read as removed, each
 * folder keeps its own removal marks, and "back to the default" finds the app folder's files as they were.
 */
class TlLutFolderSyncTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.r19 = true; it.agentNames["pc-1"] = "Studio PC" }
    private val o get() = stub.origin

    @After fun stop() = stub.close()

    private val cubeA = "TITLE \"a\"\nLUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n".toByteArray()
    private val cubeB = String(cubeA).replace("\"a\"", "\"b\"").toByteArray()
    private fun sha(b: ByteArray) = StubLuts.sha256(b)

    private val servers by lazy { ServerStore(File(tmp.root, "Phone/lpl"), MemorySecretBox()).also { it.put(o, "Phone", null) } }
    private val settings = SyncSettings.inMemory().also { it.setLutAutoDownload(true) }
    private val agent by lazy {
        LplAgent(servers, WorkStore(File(tmp.root, "Phone/lpl/work")), FakeEditor(), { "test" },
            clientFor = { origin -> LplClient(origin, { null }, settings = ClientSettings(backoffMs = listOf(1, 1), connectTimeoutMs = 500, readTimeoutMs = 3_000), sleep = {}) },
            settings = settings)
    }
    private val folder get() = agent.luts.folder
    private suspend fun start() { agent.heartbeat(); agent.heartbeat() }
    private suspend fun pass() = agent.luts.pass(o, transfer = true, throwing = true)
    private val chosen by lazy { File(tmp.root, "storage/emulated/0/LUTs").apply { mkdirs() } }

    @Test fun syncAndImportWriteIntoTheChosenFolder() = runBlocking {
        start()
        val appFolder = folder.root
        assertTrue(folder.isDefault)
        folder.moveTo(chosen)
        assertEquals(chosen, folder.root)
        assertFalse(folder.isDefault)
        // LPL's file is downloaded into the chosen folder, not the app's
        stub.luts.put("pc-1", "film/warm.cube", cubeA, sha(cubeA), null)
        pass()
        assertTrue(File(chosen, "film/warm.cube").readBytes().contentEquals(cubeA))
        assertFalse(File(appFolder, "film/warm.cube").exists())
        // no temporary file is left in the folder or beside it
        assertEquals(emptyList<String>(), chosen.walk().filter { it.isFile && it.name.startsWith(".lut-") }.map { it.name }.toList())
        // "Add from phone…" imports there too, and the next pass sends it
        assertEquals(LutImport.Added("mine.cube"), folder.import("mine.cube", "", { cubeB.inputStream() }))
        assertTrue(File(chosen, "mine.cube").isFile)
        pass()
        assertEquals(sha(cubeB), stub.luts.get("mine.cube")!!.sha)
        assertEquals(LutSyncState.SYNCED, agent.luts.views.value[o]!!.states["mine.cube"])
        assertEquals(chosen.absolutePath, agent.luts.bookOf(o).first)
    }

    @Test fun theFolderLeftBehindIsNotReadAsRemoved() = runBlocking {
        start()
        val appFolder = folder.root
        folder.import("old.cube", "", { cubeA.inputStream() })
        pass()
        assertNotNull(stub.luts.get("old.cube"))
        // another folder, without old.cube: LPL still has it, the phone did not "remove" it
        folder.moveTo(chosen)
        pass()
        assertEquals(emptySet<String>(), folder.removed())
        assertTrue("downloaded into the new folder (download option on)", File(chosen, "old.cube").isFile)
        assertFalse(stub.luts.get("old.cube")!!.deleted)
        // back to the default: the app folder's file is where it was and still in sync
        folder.moveTo(null)
        assertEquals(appFolder, folder.root)
        pass()
        assertTrue(File(appFolder, "old.cube").isFile)
        assertEquals(LutSyncState.SYNCED, agent.luts.views.value[o]!!.states["old.cube"])
    }

    @Test fun eachFolderKeepsItsOwnRemovalMarks() = runBlocking {
        start()
        stub.luts.put("pc-1", "a.cube", cubeA, sha(cubeA), null)
        pass()
        assertTrue(agent.luts.remove("a.cube"))
        assertEquals(setOf("a.cube"), folder.removed())
        val appMarks = folder.marksFor(folder.root)
        folder.moveTo(chosen)
        assertNotEquals(appMarks, folder.marksFor(chosen))
        assertEquals(emptySet<String>(), folder.removed())
        pass()
        assertTrue("not removed in this folder: downloaded", File(chosen, "a.cube").isFile)
        folder.moveTo(null)
        assertEquals(setOf("a.cube"), folder.removed())
        pass()
        assertFalse("still removed in the app folder", folder.has("a.cube"))
    }

    @Test fun movingTellsTheFolderWatchers() {
        val before = folder.version.value
        folder.moveTo(chosen)
        assertTrue(folder.version.value > before)
        val again = folder.version.value
        folder.moveTo(chosen)
        assertEquals("the same folder again changes nothing", again, folder.version.value)
    }
}
