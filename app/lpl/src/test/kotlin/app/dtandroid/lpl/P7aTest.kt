// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P7a. Part A (R20): every queued export has its own `upload_id`, kept on disk and sent on every attempt to a
 * server that lists `upload_id`; a lost answer or a restart mid-upload then gives one export, without listing the
 * photo's exports to guess. Part B (R7): with a server that lists `device_tokens` the phone pairs, keeps its own key in
 * the sealed slot and forgets the password; a revoked key marks the server "key revoked" until the password is given.
 */
class P7aTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.r18 = true; it.r20 = true }
    private val editor = FakeEditor()
    private val box = MemorySecretBox()
    private lateinit var servers: ServerStore
    private lateinit var agent: LplAgent
    private val o get() = stub.origin
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(30_000) { (it % 251).toByte() }

    private fun newAgent() = LplAgent(
        servers, WorkStore(File(tmp.root, "lpl/work")), editor, { "test" },
        clientFor = { origin -> LplClient(origin, { servers.password(origin) }, settings = ClientSettings(backoffMs = listOf(1, 1), retries = 2), sleep = {}) },
    )

    @Before fun setUp() {
        servers = ServerStore(File(tmp.root, "lpl"), box)
        servers.put(o, "Phone", null)
        agent = newAgent()
        stub.add(StubLpl.Photo(21, "IMG_01.RAF", fakeRaw(100_000, 21), rating = 3))
    }

    @After fun stop() = stub.close()

    private fun file(name: String = "x.jpg") = File(tmp.root, name).apply { writeBytes(jpeg) }
    private fun uploadIds() = stub.seen("POST", "/api/photos/21/exports").map { Regex("upload_id=([^&]+)").find(it.path)?.groupValues?.get(1) }

    // ------------------------------------------------------------------ part A: upload_id (R20)

    @Test fun lostAnswerThenRetryGivesOneExport() = runBlocking<Unit> {
        agent.heartbeat()
        stub.loseAnswers += "POST" to "/api/photos/21/exports"
        val r = agent.sendExport(o, 21, 0, "IMG_01.jpg", file())
        assertTrue(r is LplAgent.ExportOutcome.Sent)
        val ex = stub.photos[21]!!.exports
        assertEquals("one export on the server", 1, ex.size)
        assertEquals((r as LplAgent.ExportOutcome.Sent).exportId, ex.single().id)
        val ids = uploadIds()
        assertEquals("sent, the answer lost, sent again", 2, ids.size)
        assertNotNull(ids[0]); assertEquals("the same upload_id both times", ids[0], ids[1])
        assertTrue("no list read to guess", stub.seen("GET", "/api/photos/21/exports").isEmpty())
        assertEquals(0, agent.queuedExports())
    }

    @Test fun restartMidUploadThenRetryGivesOneExport() = runBlocking<Unit> {
        agent.heartbeat()
        // the export is queued (with its upload_id) and its upload reaches the server; the app is killed before the answer
        val q = agent.exports.queue(o, 21, 2, "IMG_01_02.jpg", file())
        assertNotNull(q.uploadId)
        val c = LplClient(o, { null }, settings = ClientSettings(backoffMs = listOf(1, 1), retries = 0), sleep = {})
        stub.loseAnswers += "POST" to "/api/photos/21/exports"
        try { c.postExport(21, servers.installId, 2, "IMG_01_02.jpg", q.file, uploadId = q.uploadId); throw AssertionError("expected no answer") } catch (e: LplException) { assertTrue(e.transient) }
        assertEquals(1, stub.photos[21]!!.exports.size)
        // a new run: the queue is read from disk, with the same upload_id
        val again = newAgent()
        assertEquals(q.uploadId, again.exports.list().single().uploadId)
        again.heartbeat()
        assertEquals(1, again.sendQueuedExports())
        assertEquals("still one export", 1, stub.photos[21]!!.exports.size)
        assertEquals(listOf(q.uploadId, q.uploadId), uploadIds())
        assertTrue("no list read to guess", stub.seen("GET", "/api/photos/21/exports").isEmpty())
        assertEquals(0, again.queuedExports())
    }

    @Test fun theUploadIdIsKeptOnDisk() {
        val q = agent.exports.queue(o, 21, 0, "a.jpg", file())
        val reread = ExportBook(File(tmp.root, "lpl/exports")).list().single()
        assertEquals(q.uploadId, reread.uploadId)
        assertTrue(ExportBook.UPLOAD_ID.matches(q.uploadId!!))
        assertNotEquals(q.uploadId, agent.exports.queue(o, 21, 0, "b.jpg", file("b.jpg")).uploadId)
    }

    @Test fun anOlderServerGetsNoUploadIdAndTheOldWayStays() = runBlocking<Unit> {
        stub.r20 = false
        agent.heartbeat()
        stub.loseAnswers += "POST" to "/api/photos/21/exports"
        val r = agent.sendExport(o, 21, 0, "IMG_01.jpg", file())
        assertTrue(r is LplAgent.ExportOutcome.Sent)
        assertEquals(1, stub.photos[21]!!.exports.size)
        assertEquals(listOf<String?>(null), uploadIds())
        assertFalse("the list is read, as before", stub.seen("GET", "/api/photos/21/exports").isEmpty())
    }

    // ------------------------------------------------------------------ part B: per-device keys (R7)

    private fun withPassword() {
        stub.password = "pw-test"
        stub.r7 = true
        stub.r14 = true
        servers.put(o, "Phone", "pw-test")
    }

    @Test fun pairsAndForgetsThePassword() = runBlocking<Unit> {
        withPassword()
        agent.heartbeat()
        val e = servers.get(o)!!
        assertTrue(e.hasKey); assertFalse(e.hasPassword); assertFalse(e.keyRevoked)
        val key = servers.password(o)!!
        assertNotEquals("pw-test", key)
        assertEquals(1, stub.seen("POST", "/api/agents/pair").size)
        assertEquals("paired with the password", "pw-test", stub.seen("POST", "/api/agents/pair").single().token)
        agent.heartbeat()
        assertEquals("the next heartbeat signs in with the key", key, stub.seen("POST", "/api/agents/heartbeat").last().token)
        assertEquals("paired once", 1, stub.seen("POST", "/api/agents/pair").size)
        // kept sealed across a restart, and the password is not on disk any more
        val reread = ServerStore(File(tmp.root, "lpl"), box)
        assertTrue(reread.get(o)!!.hasKey)
        assertEquals(key, reread.password(o))
        val onDisk = File(tmp.root, "lpl/servers.json").readText()
        assertFalse(onDisk.contains("pw-test")); assertFalse(onDisk.contains(key))
        // R14 check with the key: LPL says it is a device key
        assertEquals(LplClient(o, { key }).check(key), ServerCheckResult.Lpl(true, true, null))
    }

    @Test fun aRevokedKeyAsksForThePasswordAndPairsAgain() = runBlocking<Unit> {
        withPassword()
        agent.heartbeat()
        val first = servers.password(o)!!
        stub.revokeKeys(servers.installId)
        agent.heartbeat()
        val e = servers.get(o)!!
        assertTrue("marked key revoked", e.keyRevoked)
        assertFalse(e.hasKey); assertNull(servers.password(o))
        assertTrue(ServerStore(File(tmp.root, "lpl"), box).get(o)!!.keyRevoked)
        // the user types the password on the server screen: stored, then the next heartbeat pairs again
        servers.put(o, "Phone", "pw-test")
        agent.resetClients()
        assertFalse(servers.get(o)!!.keyRevoked)
        agent.heartbeat()
        assertTrue(servers.get(o)!!.hasKey)
        assertNotEquals(first, servers.password(o))
        assertEquals(2, stub.seen("POST", "/api/agents/pair").size)
    }

    @Test fun anOlderServerKeepsThePassword() = runBlocking<Unit> {
        withPassword()
        stub.r7 = false
        agent.heartbeat()
        agent.heartbeat()
        assertTrue(servers.get(o)!!.hasPassword)
        assertFalse(servers.get(o)!!.hasKey)
        assertEquals("pw-test", servers.password(o))
        assertTrue(stub.seen("POST", "/api/agents/pair").isEmpty())
    }

    @Test fun aServerWithoutPasswordIsNotPaired() = runBlocking<Unit> {
        stub.r7 = true
        agent.heartbeat()
        assertFalse(servers.get(o)!!.hasKey)
        assertTrue(stub.seen("POST", "/api/agents/pair").isEmpty())
    }
}
