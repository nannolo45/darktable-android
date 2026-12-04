// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P8h item 3: photos from LightPhotoLibrary appeared in the lighttable only after a rescan (the app's start). The
 * agent now says when a photo's original is on the phone ([LplAgent.arrivals]), for a batch and a single download alike,
 * so the app indexes it at once. Brief P8h item 4: a removed photo's folder is gone, and nothing brings it back.
 */
class P8hArrivalsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.batch = true }
    private val editor = FakeEditor()
    private lateinit var servers: ServerStore
    private lateinit var agent: LplAgent
    private val o get() = stub.origin
    private val id get() = servers.installId

    @Before fun setUp() {
        servers = ServerStore(File(tmp.root, "lpl"), MemorySecretBox())
        servers.put(o, "Phone", null)
        agent = LplAgent(servers, WorkStore(File(tmp.root, "work")), editor, { "test / darktable test" },
            clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) })
        for (n in 11L..13L) stub.add(StubLpl.Photo(n, "DSCF00$n.RAF", fakeRaw(250_000, n.toInt())))
    }

    @After fun stop() = stub.close()

    @Test fun eachPhotoOfABatchIsAnnouncedWhenItsOriginalIsThere() = runBlocking {
        agent.take(o, 12)                          // already on the phone: not announced again by the batch
        val seen = async(Dispatchers.IO) { withTimeout(10_000) { agent.arrivals.take(2).toList() } }
        yield(); Thread.sleep(50)
        val j = stub.queueJob(id, "edit", listOf(11L, 12L, 13L), open = false)
        val job = agent.heartbeat().first { it.second.id == j.id }.second
        agent.runEditJob(o, job)
        val got = seen.await()
        assertEquals(listOf(o to 11L, o to 13L), got)
        for ((_, n) in got) assertTrue(agent.work.hasRaw(agent.record(o, n)!!))
    }

    @Test fun aSingleDownloadIsAnnouncedToo() = runBlocking {
        val seen = async(Dispatchers.IO) { withTimeout(10_000) { agent.arrivals.take(1).toList() } }
        yield(); Thread.sleep(50)
        agent.take(o, 11)
        assertEquals(listOf(o to 11L), seen.await())
    }

    @Test fun aRemovedPhotoLeavesNoFolderBehind() = runBlocking {
        agent.take(o, 11)
        val dir = agent.work.folder(o, 11)
        assertTrue(dir.isDirectory)
        assertEquals(LplAgent.RemoveResult.Removed, agent.remove(o, 11))
        assertFalse(dir.exists())
        assertTrue(agent.record(o, 11) == null)
        // the app opening again reads the work folder: the photo is not there
        val again = LplAgent(servers, WorkStore(File(tmp.root, "work")), editor, { "test / darktable test" })
        assertTrue(again.photos.value.none { it.id == 11L })
    }
}
