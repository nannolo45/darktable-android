// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P8j item 3: a batch stopped on the phone, then the app updated (a new process) before the stop was reported:
 * LightPhotoLibrary hands the job out again (R13) and the app must report it stopped, never copy it.
 */
class P8jStoppedJobsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.batch = true }
    private lateinit var servers: ServerStore
    private val o get() = stub.origin
    private val id get() = servers.installId

    /** a new agent on the same files: the app after an update or a restart */
    private fun newAgent() = LplAgent(servers, WorkStore(File(tmp.root, "work")), FakeEditor(), { "test / darktable test" },
        clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) })

    @Before fun setUp() {
        servers = ServerStore(File(tmp.root, "lpl"), MemorySecretBox())
        servers.put(o, "Phone", null)
        for (n in 11L..13L) stub.add(StubLpl.Photo(n, "DSCF00$n.RAF", fakeRaw(250_000, n.toInt())))
    }

    @After fun stop() = stub.close()

    private fun originals() = stub.seen("GET", "/api/photos/").count { it.path.endsWith("/original") || it.path.endsWith("/checkout") }

    /** handed out, stopped on the phone, the app gone before it ran or reported the job */
    private fun stoppedThenGone(): Pair<StubLpl.JobRec, Job> = runBlocking {
        val first = newAgent()
        val rec = stub.queueJob(id, "edit", listOf(11, 12, 13))
        val job = first.heartbeat().first { it.second.id == rec.id }.second
        first.stopBatches()
        rec.status = "queued"   // never reported: LightPhotoLibrary hands it out again (R13)
        rec to job
    }

    /** Uses only what the app had before P8j: run against P8i's code it fails (the job is copied again). */
    @Test fun aJobStoppedBeforeAnUpdateIsNotCopiedWhenHandedOutAgain() = runBlocking {
        val (rec, _) = stoppedThenGone()
        val after = newAgent()
        val again = after.heartbeat().first { it.second.id == rec.id }.second
        assertNotNull("the stop is remembered across the update", after.ranBefore(o, again))
        assertEquals(TransferState.STOPPED, after.runEditJob(o, again).state)
        assertEquals("nothing copied", 0, originals())
        assertEquals("stopped", rec.status)
    }

    @Test fun handedOutAgainItIsReportedStoppedAndNotListedAsQueued() = runBlocking {
        val (rec, _) = stoppedThenGone()
        val after = newAgent()
        val again = after.heartbeat().first { it.second.id == rec.id }.second
        assertEquals(TransferState.STOPPED, after.endedBefore(o, again))
        after.heartbeat()
        val hb = Json.parseToJsonElement(stub.heartbeats[id]!!).jsonObject
        assertTrue("not entered as a queued transfer", hb["transfers"]!!.jsonArray.none { it.jsonObject["job"]!!.jsonPrimitive.content.toLong() == rec.id })
        assertTrue("nothing for the strip", after.batches.value.isEmpty())
        after.reportStopped(o, again)   // what AppHost.runJob does with it
        assertEquals("stopped", rec.status)
        assertEquals(0, originals())
    }

    @Test fun aJobKeptForLaterThatIsMarkedStoppedIsNeverRun() = runBlocking {
        val agent = newAgent()
        val rec = stub.queueJob(id, "edit", listOf(11))
        agent.markStopped(o, rec.id)
        val job = agent.heartbeat().first { it.second.id == rec.id }.second
        assertEquals(TransferState.STOPPED, agent.endedBefore(o, job))
        assertEquals(TransferState.STOPPED, agent.runEditJob(o, job).state)
        assertEquals(0, originals())
        assertEquals("stopped", rec.status)
    }

    @Test fun aStopFromLplIsRememberedToo() = runBlocking {
        val agent = newAgent()
        val rec = stub.queueJob(id, "edit", listOf(11, 12))
        agent.heartbeat()
        stub.cancelJobs += rec.id
        agent.heartbeat()
        rec.status = "queued"
        val after = newAgent()
        val again = after.heartbeat().first { it.second.id == rec.id }.second
        assertEquals(TransferState.STOPPED, after.endedBefore(o, again))
    }

    @Test fun dismissClearsWhatEnded() = runBlocking {
        val agent = newAgent()
        val rec = stub.queueJob(id, "edit", listOf(11, 12))
        val job = agent.heartbeat().first { it.second.id == rec.id }.second
        agent.stopBatches()
        assertEquals(TransferState.STOPPED, agent.runEditJob(o, job).state)
        assertNotNull(agent.batches.value[o]?.stoppedLine)
        agent.dismissBatches()
        assertTrue(agent.batches.value.isEmpty())
    }

    @Test fun oldRanJobsFilesStillRead() {
        val f = File(tmp.root, "ran.txt")
        f.writeText("${o.key} 5 ok\n${o.key} 6 failed\n")
        val r = RanJobs(f)
        assertEquals(TransferState.DONE, r.state(o, 5))
        assertEquals(TransferState.FAILED, r.state(o, 6))
        r.remember(o, 7, TransferState.STOPPED)
        assertEquals(TransferState.STOPPED, RanJobs(f).state(o, 7))
        assertEquals(false, RanJobs(f).result(o, 7))
    }
}
