// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** P9f: the second strip of a series was not filed under its place: a job kept for the screen lost it; a resend must re-file held photos. */
class P9fPlacesTest {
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
        for (i in 11L..14L) stub.add(StubLpl.Photo(i, "DSCF00$i.RAF", fakeRaw(50_000, i.toInt())))
    }

    @After fun down() { stub.close() }

    @Test
    fun aKeptJobKeepsItsPlace() {
        val j = Job(7, "edit", listOf(11, 12), false, open = false, place = "Grecia/Athens/Bnw/01 (a b)")
        val back = KeptJob.parse(KeptJob.line(o, j))!!
        assertEquals(j, back.second); assertEquals(o, back.first)
        // lines written before P9f still parse, without a place
        val old = KeptJob.parse("${o.url} 8 edit 11,12 open")!!.second
        assertNull(old.place); assertEquals(listOf(11L, 12L), old.ids)
        assertEquals(Job(9, "edit", emptyList(), true, true, null), KeptJob.parse(KeptJob.line(o, Job(9, "edit", emptyList(), true)))!!.second)
    }

    @Test
    fun resendingAStripRefilesItsPhotosAlreadyHeldAndSiblingsStaySeparate() = runBlocking {
        // strip 01 was sent before places existed: held, no place; then strip 02 with its place
        agent.take(o, 11); agent.take(o, 12)
        agent.runEditJob(o, Job(1, "edit", listOf(13, 14), false, open = false, place = "Grecia/Athens/Bnw/02"))
        assertNull(agent.nasFolderOf(work.folder(o, 11))?.takeIf { it.endsWith("/01") })
        // 01 sent again, photos all held: the job's place is applied, 02 stays
        agent.runEditJob(o, Job(2, "edit", listOf(11, 12), false, open = false, place = "Grecia/Athens/Bnw/01"))
        assertEquals("Grecia/Athens/Bnw/01", agent.nasFolderOf(work.folder(o, 11)))
        assertEquals("Grecia/Athens/Bnw/01", agent.nasFolderOf(work.folder(o, 12)))
        assertEquals("Grecia/Athens/Bnw/02", agent.nasFolderOf(work.folder(o, 13)))
        assertEquals("Grecia/Athens/Bnw/01", work.loadAll().first { it.id == 11L }.place)
    }
}
