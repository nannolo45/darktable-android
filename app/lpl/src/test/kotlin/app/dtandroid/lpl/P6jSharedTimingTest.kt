// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief P6j item 4: an update of 200 items against the stub server, bodies fetched one after the other (before P6j)
 * and 4 at a time (after), with no added latency and with 20 ms per answer (a network); and the same with the book
 * kept in memory only, to see what saving it after every item costs. Prints `P6J_TIMING` lines (kept in the test's
 * XML report); the only assertion on time is that 4 at a time is clearly faster with 20 ms per answer.
 */
class P6jSharedTimingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val stub = StubLpl().also { it.r11 = true; it.agentNames["pc-1"] = "Desktop" }
    private val n = 200

    class Port : SharedPort {
        val items = LinkedHashMap<SharedKey, JsonObject>()
        override suspend fun snapshot() = items.map { (k, b) -> SharedLocal(k, SharedHash.hash(b)!!, b) }
        override suspend fun apply(body: JsonObject): Boolean { items[SharedKey.of(body)!!] = body; return true }
        override suspend fun delete(key: SharedKey) { items.remove(key) }
    }

    private fun preset(i: Int) = buildJsonObject {
        put("kind", "preset")
        putJsonObject("row") {
            put("name", "p6j timing %03d".format(i)); put("description", "x".repeat(200)); put("operation", "exposure"); put("op_version", 6)
            put("op_params", "0000803f".repeat(16)); put("enabled", 1); put("blendop_params", "67676f64".repeat(64)); put("blendop_version", 14)
        }
    }

    @After fun stop() = stub.close()

    /** Milliseconds of one update of every item, with a new phone. */
    private fun run(label: String, parallel: Int, delayMs: Long, onDisk: Boolean): Long = runBlocking {
        stub.delayMs = 0
        val servers = ServerStore(File(tmp.root, "$label/lpl"), MemorySecretBox()).also { it.put(stub.origin, label, null) }
        val sync = SharedSync(servers, if (onDisk) File(tmp.root, "$label/shared") else null,
            { o -> LplClient(o, { null }, settings = ClientSettings(backoffMs = listOf(1, 1)), sleep = {}) }, { setOf("shared") }, { true })
        val port = Port()
        sync.port = port
        sync.parallel = parallel
        sync.pass(stub.origin, throwing = true)
        val ids = sync.views.value[stub.origin]!!.waiting.map { it.meta.id }.toSet()
        assertEquals(n, ids.size)
        stub.delayMs = delayMs
        val t0 = System.nanoTime()
        val summary = sync.update(stub.origin, SharedChoices(take = ids))
        val ms = (System.nanoTime() - t0) / 1_000_000
        stub.delayMs = 0
        assertEquals("$n taken in", summary)
        assertEquals(n, port.items.size)
        val book = File(tmp.root, "$label/shared").listFiles()?.firstOrNull()?.length() ?: 0
        println("P6J_TIMING items=$n parallel=$parallel delay_ms=$delayMs book_on_disk=$onDisk book_bytes=$book total_ms=$ms per_item_ms=${"%.2f".format(ms.toDouble() / n)}")
        ms
    }

    @Test fun twoHundredItems() {
        for (i in 1..n) {
            val b = preset(i)
            val k = SharedKey.of(b)!!
            val r = stub.shared.put("pc-1", buildJsonObject {
                put("kind", k.kind.json); put("operation", k.operation); put("op_version", k.opVersion); put("name", k.name)
                put("hash", SharedHash.hash(b)!!); put("changed_at", 1_000_000.0); put("base_rev", 0); put("body", b)
            })
            assertEquals(200, r.first)
        }
        println("P6J_TIMING cores=${Runtime.getRuntime().availableProcessors()} arch=${System.getProperty("os.arch")}")
        // a first run warms the JVM up (not counted)
        run("warm", 4, 0, true)
        val seq0 = run("seq0", 1, 0, true)
        val par0 = run("par0", SharedSync.PARALLEL, 0, true)
        run("par0mem", SharedSync.PARALLEL, 0, false)
        val seq20 = run("seq20", 1, 20, true)
        val par20 = run("par20", SharedSync.PARALLEL, 20, true)
        run("par20mem", SharedSync.PARALLEL, 20, false)
        println("P6J_TIMING speedup_0ms=${"%.2f".format(seq0.toDouble() / par0)} speedup_20ms=${"%.2f".format(seq20.toDouble() / par20)}")
        assertTrue("4 at a time with 20 ms per answer: $par20 ms vs $seq20 ms one after the other", par20 * 4 < seq20 * 3)
    }
}
