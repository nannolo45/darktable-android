// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P9g: the R21 place, end to end. `p9g/lpl-jobs.json` holds the jobs and hand-off links a real LightPhotoLibrary
 * (main 230f1ad + P9g) handed to a phone when its web UI was driven in headless Chrome (LPL `web/tests/place-e2e-check.py`,
 * log in LPL `docs/experiments/p9g-place-e2e.log`). Each captured payload is served again, byte for byte, to the app's real
 * client and agent, and the place is followed to the photo's state and to the folder the lighttable shows.
 *
 * Where it was lost: after a batch job had copied its photos, the app opened them with a hand-off of its own
 * (LplVm.onOpenRequest -> startHandOff(HandOff(origin, ids, start))), which carries no place, and startHandOff called
 * notePlace(ids, null): since P9e a send without a place dropped the place. So the job set the place and the app's own
 * opening erased it a moment later; the photos showed their NAS folder. [theAppsOwnOpeningKeepsThePlace] replays that call.
 */
class P9gPlaceE2eTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl()
    private lateinit var servers: ServerStore
    private lateinit var work: WorkStore
    private lateinit var agent: LplAgent
    private val o get() = stub.origin
    private val capture: JsonObject = Json.parseToJsonElement(javaClass.getResource("/p9g/lpl-jobs.json")!!.readText()).jsonObject
    private val strip = "Grecia/Athens/Bnw/02"

    @Before fun setUp() {
        servers = ServerStore(File(tmp.root, "lpl"), MemorySecretBox())
        servers.put(o, "Phone", null)
        work = WorkStore(File(tmp.root, "work"))
        agent = newAgent()
        for (i in 1L..8L) stub.add(StubLpl.Photo(i, "IMG_000$i.RAF", fakeRaw(30_000, i.toInt())))
    }

    private fun newAgent() = LplAgent(servers, work, FakeEditor(), { "test / darktable test" },
        clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) })

    @After fun down() { stub.close() }

    private fun captured(case: String): String =
        capture["jobs"]!!.jsonArray.map { it.jsonObject }.first { it["case"]!!.jsonPrimitive.content == case }["job"]!!.jsonObject["payload"]!!.toString()

    /** The captured payload of [case], handed out by a heartbeat as LPL does; the job as the app's client reads it. */
    private fun handOut(case: String): Job = runBlocking {
        stub.queueRawJob(servers.installId, "edit", captured(case))
        agent.heartbeat().single().second
    }

    private fun shown(id: Long) = agent.nasFolderOf(work.folder(o, id))

    @Test
    fun theAppAnnouncesPlaceInEveryHeartbeat() = runBlocking {
        agent.heartbeat()
        assertTrue(stub.heartbeats[servers.installId]!!.contains("\"place\""))
    }

    @Test
    fun aStripSentToAPhoneThatHoldsNoneOfItsPhotos() = runBlocking {
        val job = handOut("phone:strip-lane-02")
        assertEquals(strip, job.place)
        agent.runEditJob(o, job)
        for (id in job.ids) assertEquals(strip, shown(id))
        assertEquals(strip, work.loadAll().first { it.id == job.ids[0] }.place)  // state.json keeps it
        assertTrue(agent.sendNoteOf(work.folder(o, job.ids[0]))!!.let { it.startsWith("place: $strip · last send: ") && it.endsWith("from job ${job.id}, place given: yes") })
    }

    @Test
    fun theAppsOwnOpeningKeepsThePlace() = runBlocking {
        // the photos arrive with the job, then the app opens them: P9f's startHandOff noted the hand-off's empty place
        val job = handOut("phone:strip-lane-02")
        agent.runEditJob(o, job)
        agent.notePlace(o, job.ids, null, from = "link")
        for (id in job.ids) assertEquals(strip, shown(id))
        // also after a restart (state files only)
        val again = newAgent()
        for (id in job.ids) assertEquals(strip, again.nasFolderOf(work.folder(o, id)))
    }

    @Test
    fun theStripSentAgainWhileItsPhotosAreHeld() = runBlocking {
        val first = handOut("phone:strip-lane-02")
        agent.runEditJob(o, first)
        // as owner's photo: filed under its NAS folder by an earlier send that lost the place
        agent.runEditJob(o, Job(99, "edit", first.ids, false, open = false, place = null))
        val again = handOut("phone:strip-lane-02-again")
        assertEquals(strip, again.place)
        agent.runEditJob(o, again)
        for (id in again.ids) assertEquals(strip, shown(id))
        // a job kept for the screen while the app was in the background keeps it too
        assertEquals(strip, KeptJob.parse(KeptJob.line(o, again))!!.second.place)
    }

    @Test
    fun theSelectionBarAndTheFolderAndThePhotoPage() = runBlocking {
        val sel = handOut("phone:strip-select-02")
        assertEquals(strip, sel.place)
        val folder = handOut("phone:folder-select")
        assertEquals("2026/2026-05-11_Acropoli (su film)_Noel Rojo", folder.place)
        val page = handOut("phone:photo-page")
        assertEquals("2026/2026-05-11_Acropoli (su film)_Noel Rojo", page.place)
        val desk = handOut("desktop:strip-lane-02")
        assertEquals(strip, desk.place)
    }

    @Test
    fun theHandOffLinksTheWebPageOffered() {
        for (l in capture["links"]!!.jsonArray.map { it.jsonObject }) {
            val href = l["link"]!!.jsonPrimitive.content
            // what the LPL shell and Android pass on: lpldt://edit?<the query of the intent link>
            val query = href.removePrefix("intent://edit?").substringBefore("#Intent;")
            val h = (HandOff.parse("lpldt://edit?$query") as HandOffResult.Ok).handOff
            val want = if ("strip" in l["case"]!!.jsonPrimitive.content) strip else "2026/2026-05-11_Acropoli (su film)_Noel Rojo"
            assertEquals(l["case"]!!.jsonPrimitive.content, want, h.place)
        }
    }

    @Test
    fun aFolderSendStillMovesAPhotoAndASendWithoutPlaceKeepsIt() = runBlocking {
        val strip02 = handOut("phone:strip-lane-02")
        agent.runEditJob(o, strip02)
        val folder = handOut("phone:folder-select")  // photo 1 of the NAS folder: in no strip yet
        agent.runEditJob(o, folder)
        assertEquals("2026/2026-05-11_Acropoli (su film)_Noel Rojo", shown(folder.ids.single()))
        // an older server (no place at all): the place stays; the note says the send named none
        agent.runEditJob(o, Job(77, "edit", strip02.ids, false, open = false, place = null))
        assertEquals(strip, shown(strip02.ids[0]))
        assertTrue(agent.sendNoteOf(work.folder(o, strip02.ids[0]))!!.endsWith("from job 77, place given: no"))
    }
}
