// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P6j items 2 and 3, against the stub server's R11: an update reports its progress; a process killed at item k
 * resumes after the restart with only the items after k (none twice); a dropped connection leaves the update waiting
 * and it goes on when the server answers again; an item applied twice (killed between applying and noting it) stays
 * one item.
 */
class P6jSharedUpdateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.r11 = true; it.agentNames["pc-1"] = "Studio PC" }
    private val o get() = stub.origin
    private val now = 1_000_000.0

    /** The process ends here (not an Exception: nothing in the app catches it, as nothing runs after a kill). */
    class Killed : Error("process killed")

    /** The engine's data.db, kept across a "restart"; counts every apply per name. */
    class Db {
        val items = LinkedHashMap<SharedKey, JsonObject>()
        val applies = LinkedHashMap<String, Int>()
    }

    class CountingPort(val db: Db) : SharedPort {
        /** called with the number of applies so far (this process) and the name, before writing */
        var before: (Int, String) -> Unit = { _, _ -> }
        /** called after writing */
        var after: (Int, String) -> Unit = { _, _ -> }
        var n = 0
        override suspend fun engineVersion() = "4.9.0 a"
        override suspend fun snapshot() = db.items.map { (k, b) -> SharedLocal(k, SharedHash.hash(b)!!, b) }
        override suspend fun apply(body: JsonObject): Boolean {
            val k = SharedKey.of(body)!!
            before(n, k.name)
            db.items[k] = body
            db.applies[k.name] = (db.applies[k.name] ?: 0) + 1
            n++
            after(n, k.name)
            return true
        }
        override suspend fun delete(key: SharedKey) { db.items.remove(key) }
    }

    /** One run of the app ("process"): a new agent over the same folders. */
    inner class Device(name: String, db: Db) {
        val servers = ServerStore(File(tmp.root, "$name/lpl"), MemorySecretBox()).also { if (it.get(o) == null) it.put(o, name, null) }
        val agent = LplAgent(
            servers, WorkStore(File(tmp.root, "$name/lpl/work")), FakeEditor(), { "test" },
            clientFor = { origin -> LplClient(origin, { null }, settings = ClientSettings(backoffMs = listOf(1, 1), connectTimeoutMs = 500, readTimeoutMs = 3_000), sleep = {}) },
            clock = { now }, settings = SyncSettings.inMemory(),
            sharedSettings = SharedSettings(null),
        )
        val port = CountingPort(db).also { agent.shared.port = it }
        suspend fun start() { agent.heartbeat(); agent.heartbeat() }
        suspend fun pass() = agent.shared.pass(o, throwing = true)
        val view get() = agent.shared.views.value[o]!!
        fun ids() = view.rows.filter { it.change == SharedRow.Change.NEW }.map { it.meta.id }
    }

    private fun preset(name: String) = buildJsonObject {
        put("kind", "preset")
        putJsonObject("row") {
            put("name", name); put("description", ""); put("operation", "exposure"); put("op_version", 4)
            put("op_params", "0000803f"); put("enabled", 1); put("blendop_params", "67676f64"); put("blendop_version", 14)
        }
    }

    private fun pcPut(body: JsonObject) {
        val k = SharedKey.of(body)!!
        val r = stub.shared.put("pc-1", buildJsonObject {
            put("kind", k.kind.json); put("operation", k.operation); put("op_version", k.opVersion); put("name", k.name)
            put("hash", SharedHash.hash(body)!!); put("changed_at", now); put("base_rev", 0); put("body", body)
        })
        assertEquals(200, r.first)
    }

    private fun names(n: Int) = (1..n).map { "p6j preset %03d".format(it) }

    @After fun stop() = stub.close()

    /** what the stub logged before the phone started (the PC's uploads) */
    private var mark = 0

    private fun uploadsByPhone() = synchronized(stub.shared) { stub.shared.log.drop(mark) }.filter { it.startsWith("PUT") || it.startsWith("DELETE") }

    @Test fun progressIsReported() = runBlocking<Unit> {
        val all = names(9)
        all.forEach { pcPut(preset(it)) }
        mark = stub.shared.log.size
        val db = Db()
        val a = Device("Phone A", db)
        a.start(); a.pass()
        val ids = a.ids()
        assertEquals(9, ids.size)
        val seen = ArrayList<SharedProgress?>()
        a.port.before = { _, _ -> seen += a.view.progress }
        val summary = a.agent.shared.update(o, SharedChoices(take = ids.toSet()))
        assertEquals("9 taken in", summary)
        // before item i is applied, i items are done
        assertEquals((0 until 9).toList(), seen.map { it!!.done })
        assertTrue(seen.all { it!!.total == 9 && !it.waiting })
        assertEquals("Updating 1 of 9", seen.first()!!.words)
        assertEquals("Updating 9 of 9", seen.last()!!.words)
        assertEquals(0.5f, SharedProgress(108, 216).fraction)
        assertEquals("Waiting for LightPhotoLibrary · 36 of 216 done", SharedProgress(36, 216, waiting = true).words)
        // the end: no progress, the summary line, nothing waits
        assertNull(a.view.progress)
        assertEquals("9 taken in", a.view.lastUpdate)
        assertEquals(0, a.view.waiting.size)
        assertTrue(!a.agent.shared.hasJob())
    }

    @Test fun killedAtItemKResumesWithTheRestOnly() = runBlocking<Unit> {
        val all = names(12)
        all.forEach { pcPut(preset(it)) }
        mark = stub.shared.log.size
        val db = Db()
        val k = 5
        val first = Device("Phone A", db)
        first.start(); first.pass()
        val ids = first.ids()
        assertEquals(12, ids.size)
        first.port.before = { n, _ -> if (n == k) throw Killed() }
        try {
            first.agent.shared.update(o, SharedChoices(take = ids.toSet()))
            error("the kill did not happen")
        } catch (e: Killed) { /* the process ends here */ }
        assertEquals(all.take(k).associateWith { 1 }, db.applies)

        // the next start: a new process over the same folders and the same data.db
        val second = Device("Phone A", db)
        second.agent.shared.showStored()
        val pending = second.agent.shared.views.value[o]?.progress
        assertNotNull("the update is still pending after the restart", pending)
        assertEquals(k, pending!!.done)
        assertEquals(12, pending.total)
        assertTrue(second.agent.shared.hasJob())
        second.start(); second.pass()
        // only the items after k were applied, each once; none twice; nothing asked again
        assertEquals(all.associateWith { 1 }, db.applies)
        assertNull(second.view.progress)
        assertEquals("12 taken in", second.view.lastUpdate)
        assertEquals(0, second.view.waiting.size)
        assertTrue(!second.agent.shared.hasJob())
        // the phone's own hashes are noted: the next passes upload nothing (no ping-pong)
        second.pass(); second.pass()
        assertEquals(emptyList<String>(), uploadsByPhone())
    }

    @Test fun anItemAppliedTwiceStaysOneItem() = runBlocking<Unit> {
        val all = names(6)
        all.forEach { pcPut(preset(it)) }
        mark = stub.shared.log.size
        val db = Db()
        val first = Device("Phone A", db)
        first.start(); first.pass()
        val ids = first.ids()
        // killed right after the third item was written, before the phone noted it
        first.port.after = { n, _ -> if (n == 3) throw Killed() }
        try { first.agent.shared.update(o, SharedChoices(take = ids.toSet())) } catch (e: Killed) { }
        val second = Device("Phone A", db)
        second.start(); second.pass()
        assertEquals(2, db.applies[all[2]])
        assertEquals(all.filter { it != all[2] }.associateWith { 1 }, db.applies.filterKeys { it != all[2] })
        // still one preset of that name
        assertEquals(6, db.items.size)
        assertEquals(1, db.items.keys.count { it.name == all[2] })
        assertEquals("6 taken in", second.view.lastUpdate)
        second.pass()
        assertEquals(emptyList<String>(), uploadsByPhone())
    }

    @Test fun droppedConnectionWaitsThenGoesOn() = runBlocking<Unit> {
        val all = names(10)
        all.forEach { pcPut(preset(it)) }
        mark = stub.shared.log.size
        val db = Db()
        val a = Device("Phone A", db)
        a.start(); a.pass()
        val ids = a.ids()
        // the server goes away after the third item
        a.port.after = { n, _ -> if (n == 3) stub.stop() }
        val summary = a.agent.shared.update(o, SharedChoices(take = ids.toSet()))
        assertNull("the update waits instead of failing", summary)
        val p = a.view.progress!!
        assertTrue(p.waiting)
        assertEquals(10, p.total)
        // bodies already fetched (one at a time here, PARALLEL items at once later) are applied before the next fetch fails
        assertTrue("done ${p.done}", p.done in 3..6)
        assertEquals(p.done, db.applies.size)
        assertTrue(a.agent.shared.jobWaiting())
        assertNotNull(a.view.error)
        // while it waits, a pass that cannot reach the server leaves it waiting
        a.agent.shared.pass(o)
        assertTrue(a.view.progress!!.waiting)
        // reconnection: the next pass carries it on without asking again
        stub.start()
        a.pass()
        assertEquals(all.associateWith { 1 }, db.applies)
        assertNull(a.view.progress)
        assertNull(a.view.error)
        assertEquals("10 taken in", a.view.lastUpdate)
        assertTrue(!a.agent.shared.hasJob())
    }
}
