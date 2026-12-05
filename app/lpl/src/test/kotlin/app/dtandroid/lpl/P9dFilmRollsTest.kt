// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P9d: LPL photos are film rolls named after their NAS folder. The folder comes from `relpath` of the checkout answer
 * and is kept with the photo's state; photos taken before get it later; the files stay where they are.
 */
class P9dFilmRollsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl()
    private lateinit var servers: ServerStore
    private lateinit var work: WorkStore
    private lateinit var agent: LplAgent
    private val o get() = stub.origin

    @Before fun setUp() {
        servers = ServerStore(File(tmp.root, "lpl"), MemorySecretBox())
        servers.put(o, "Phone", null)
        work = WorkStore(File(tmp.root, "work"))
        agent = LplAgent(servers, work, FakeEditor(), { "test / darktable test" },
            clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) })
        stub.add(StubLpl.Photo(11, "DSCF0011.RAF", fakeRaw(50_000, 11)))
    }

    @After fun down() { stub.close() }

    @Test
    fun nasFolderIsTheRelpathWithoutTheFileName() {
        assertEquals("2026/2026-11-28_Safelight", Checkout.nasDirOf("2026/2026-11-28_Safelight/DSCF0011.RAF"))
        assertEquals("2026-11-28_Safelight", Checkout.nasDirOf("2026-11-28_Safelight/DSCF0011.RAF"))
        assertEquals("a/b", Checkout.nasDirOf("""a\b\x.raf"""))
        assertEquals("a/b", Checkout.nasDirOf("/a//b/./x.raf"))
        // a photo at the top level: an empty folder (the app shows the server's name), not unknown
        assertEquals("", Checkout.nasDirOf("x.raf"))
        assertNull(Checkout.nasDirOf(null))
        assertNull(Checkout.nasDirOf(""))
    }

    @Test
    fun aTakenPhotoKeepsItsNasFolderAndItsFilesStayInTheIdFolder() = runBlocking {
        val r = agent.take(o, 11)
        assertEquals("2024", r.nasDir)
        // the on-disk layout is unchanged: <server key>/<id>/<file>
        assertEquals(File(File(File(tmp.root, "work"), o.key), "11"), work.folder(o, 11))
        assertEquals(true, work.raw(r).isFile)
        // the folder survives a restart (state.json)
        assertEquals("2024", work.loadAll().single().nasDir)
        assertEquals("2024", agent.nasFolderOf(work.folder(o, 11)))
        assertNull(agent.nasFolderOf(File(File(File(tmp.root, "work"), o.key), "99")))
    }

    @Test
    fun aPhotoTakenBeforeGetsItsFolderFromTheServerLater() = runBlocking {
        val r = agent.take(o, 11)
        // as a state file written by the app before P9d: no folder
        work.save(r.copy(nasDir = null))
        val old = LplAgent(servers, work, FakeEditor(), { "test / darktable test" },
            clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) })
        assertNull(old.nasFolderOf(work.folder(o, 11)))
        assertEquals(1, old.backfillNasDirs(o))
        assertEquals("2024", old.nasFolderOf(work.folder(o, 11)))
        assertEquals("2024", work.loadAll().single().nasDir)
        // nothing left to ask
        assertEquals(0, old.backfillNasDirs(o))
    }

    // ------------------------------------------------------------------ R21: the place a photo was sent from

    @Test
    fun placeNamesAreSafeFileNames() {
        assertEquals("Grecia/Athens/Bnw/02", Place.join(listOf("Grecia", "Athens", "Bnw", "02")))
        assertEquals("a_b/c_d/e_", Place.join(listOf("a/b", "c:d", "..", "", ".", "e?")))
        assertNull(Place.join(listOf("..", " ")))
        assertNull(Place.join(null))
        assertEquals(Place.MAX_PARTS, Place.join(List(40) { "x" })!!.split('/').size)
        assertEquals("Grecia/Athens/Bnw/02", Place.fromLink("Grecia/Athens//Bnw/02"))
    }

    @Test
    fun theLinkAndTheJobCarryThePlace() {
        val link = "lpldt://edit?server=http%3A%2F%2F192.0.2.10%3A8080&ids=1,2&start=1&title=Grecia%2FAthens%2FBnw%2F02&place=Grecia%2FAthens%2FBnw%2F02"
        val h = (HandOff.parse(link) as HandOffResult.Ok).handOff
        assertEquals("Grecia/Athens/Bnw/02", h.place)
        assertNull((HandOff.parse("lpldt://edit?server=http%3A%2F%2F192.0.2.10%3A8080&ids=1") as HandOffResult.Ok).handOff.place)
        assertEquals(true, LplClient.CAPS.contains("place"))
    }

    @Test
    fun theLatestSendWithAPlaceDecidesAndAnUnplacedSendKeepsIt() = runBlocking {
        // sent before the photo is on the phone: kept until it arrives
        agent.notePlace(o, listOf(11), "Grecia/Athens/Bnw/02")
        val r = agent.take(o, 11)
        assertEquals("Grecia/Athens/Bnw/02", r.place)
        assertEquals("Grecia/Athens/Bnw/02", agent.nasFolderOf(work.folder(o, 11)))
        assertEquals("Grecia/Athens/Bnw/02", work.loadAll().single().place)
        // sent again from another place: the latest wins
        agent.notePlace(o, listOf(11), "2026/2026-11-28_Safelight")
        assertEquals("2026/2026-11-28_Safelight", agent.nasFolderOf(work.folder(o, 11)))
        // P9g (rule of P9e reverted): a send that named no place keeps the place the photo has
        agent.notePlace(o, listOf(11), null)
        assertEquals("2026/2026-11-28_Safelight", agent.record(o, 11)!!.place)
        assertEquals("2026/2026-11-28_Safelight", agent.nasFolderOf(work.folder(o, 11)))
        agent.notePlace(o, listOf(11), "2026/2026-11-28_Safelight")
        // the files did not move
        assertEquals(true, work.raw(agent.record(o, 11)!!).isFile)
    }

    @Test
    fun theFolderComesFromTheStateFileWhenTheAgentDoesNotHoldTheRecord() = runBlocking {
        val r = agent.take(o, 11)
        // an agent that was built before the record was written (or lost it): the state file on disk still answers
        val dir = work.folder(o, 11)
        val late = LplAgent(servers, WorkStore(File(tmp.root, "work2")), FakeEditor(), { "t" })
        assertEquals("2024", late.nasFolderOf(dir))  // not in its memory: read from the state file
        val same = LplAgent(servers, work, FakeEditor(), { "t" })
        same.notePlace(o, listOf(11), "Grecia/Athens/Bnw/02")
        work.save(r.copy(place = "Grecia/Athens/Bnw/02"))
        val fresh = LplAgent(servers, WorkStore(File(tmp.root, "work")), FakeEditor(), { "t" })
        assertEquals("Grecia/Athens/Bnw/02", fresh.nasFolderOf(dir))
    }

    @Test
    fun everyChangeOfPlaceOrFolderTicksSoTheLibraryScansAgain() = runBlocking {
        var ticks = 0
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { agent.foldersChanged.collect { ticks++ } }
        agent.notePlace(o, listOf(11), "Grecia/Athens/Bnw/02")   // not on the phone yet: nothing to name
        val before = ticks
        agent.take(o, 11)                                         // arrives: record, NAS folder, place
        assertEquals(true, ticks > before)
        val t1 = ticks
        agent.notePlace(o, listOf(11), "2026/2026-11-28_Safelight")
        assertEquals(t1 + 1, ticks)
        agent.notePlace(o, listOf(11), "2026/2026-11-28_Safelight")  // same place again: nothing changed
        assertEquals(t1 + 1, ticks)
        job.cancel()
    }
}
