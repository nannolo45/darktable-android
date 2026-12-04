// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.lpl.SharedHash
import app.dtandroid.lpl.SharedKey
import app.dtandroid.lpl.SharedKind
import app.dtandroid.lpl.SharedLayout
import app.dtandroid.lpl.StubLpl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * Brief P6j item 5, on the real engine:
 *  t1 a group of 40 presets updated by taps (banner Review, the Styles group unticked by its group tick, Update 40):
 *     "Updating n of 40" shows while it runs; every preset arrives once;
 *  t2 the app goes to the background in the middle of an update of 40 presets: the sync service carries it on (its
 *     notification says "Updating styles and presets"), every preset arrives once;
 *  t3 the bridge and the layout store with the same body applied twice: one preset, one style, one layout.
 * Results go to files/p2b-test/p6j-results.txt; when a node is missing the semantic tree is kept in p6j-tree-<test>.txt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class P6jTapTest {
    private val res = "p6j-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null
    private var stub: StubLpl? = null
    private val cleanup = ArrayList<SharedKey>()

    @get:Rule(order = 0) val guard = HangGuard.rule(10)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        scenario?.close()
        runBlocking { for (k in cleanup) runCatching { LplLocal.SharedItems.delete(k) } }
        stub?.let { s -> runCatching { LplLocal.servers.remove(s.origin) }; s.close() }
    }

    private fun dump(tag: String) {
        runCatching { File(TestFiles.out, "p6j-tree-$tag.txt").writeText(compose.onRoot().printToString()) }
    }

    private fun until(tag: String, what: String, ms: Long = 120_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!runCatching(cond).getOrDefault(false)) {
            if (System.currentTimeMillis() > end) { dump(tag); throw AssertionError("timed out: $what") }
            runCatching { compose.waitForIdle() }
            Thread.sleep(50)
        }
    }

    private fun has(desc: String) = compose.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty()
    private fun hasTextNode(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    private fun tap(node: androidx.compose.ui.test.SemanticsNodeInteraction) {
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun tapDesc(tag: String, desc: String) {
        until(tag, "a node described \"$desc\"") { has(desc) }
        tap(compose.onAllNodesWithContentDescription(desc)[0])
    }

    private fun tapText(tag: String, text: String, substring: Boolean = false) {
        until(tag, "a node with the text \"$text\"") { hasTextNode(text, substring) }
        tap(compose.onAllNodes(hasText(text, substring = substring))[0])
    }

    private fun preset(name: String) = buildJsonObject {
        put("kind", "preset")
        putJsonObject("row") {
            put("name", name); put("description", "shared by the P6j test"); put("operation", "channelmixerrgb"); put("op_version", 3)
            put("op_params", "00000000cdcc4c3e0000803f"); put("enabled", 1); put("blendop_params", JsonNull); put("blendop_version", 14)
            put("multi_priority", 0); put("multi_name", ""); put("multi_name_hand_edited", 0); put("model", "%"); put("maker", "%"); put("lens", "%")
            put("iso_min", SharedHash.real(0.0)); put("iso_max", SharedHash.real(Float.MAX_VALUE.toDouble()))
            put("exposure_min", SharedHash.real(0.0)); put("exposure_max", SharedHash.real(1e8)); put("aperture_min", SharedHash.real(0.0))
            put("aperture_max", SharedHash.real(1e8)); put("focal_length_min", SharedHash.real(0.0)); put("focal_length_max", SharedHash.real(1000.0))
            put("autoapply", 0); put("filter", 0); put("def", 0); put("format", 0)
        }
    }

    private fun style(name: String) = buildJsonObject {
        put("kind", "style")
        putJsonObject("style") { put("name", name); put("description", "shared by the P6j test"); put("iop_list", JsonNull) }
        putJsonArray("items") {
            add(buildJsonObject {
                put("num", 0); put("module", 1); put("operation", "exposure"); put("op_params", "0000003f"); put("enabled", 1)
                put("blendop_params", JsonNull); put("blendop_version", 14); put("multi_priority", 0); put("multi_name", "")
                put("multi_name_hand_edited", 0)
            })
        }
    }

    private fun pcPut(s: StubLpl, body: JsonObject) {
        val k = SharedKey.of(body)!!
        cleanup += k
        val r = s.shared.put("pc-1", buildJsonObject {
            put("kind", k.kind.json); put("operation", k.operation); put("op_version", k.opVersion); put("name", k.name)
            put("hash", SharedHash.hash(body)!!); put("changed_at", System.currentTimeMillis() / 1000.0); put("base_rev", 0); put("body", body)
        })
        assertEquals("PC put ${k.name}: ${r.second}", 200, r.first)
    }

    /** A stub with [presets] presets and [styles] styles from "Desktop"; the phone has listed them. */
    private fun setUp(tag: String, presets: Int, styles: Int): StubLpl {
        val s = StubLpl().also { it.r11 = true; it.agentNames["pc-1"] = "Desktop" }
        stub = s
        LplLocal.servers.put(s.origin, "Phone", null)
        TestFiles.engine()
        runBlocking {
            LplLocal.agent.heartbeat(); LplLocal.agent.heartbeat()
            for (i in 1..presets) pcPut(s, preset("p6j $tag preset %02d".format(i)))
            for (i in 1..styles) pcPut(s, style("p6j $tag style %02d".format(i)))
            LplLocal.agent.shared.pass(s.origin, throwing = true)
        }
        assertEquals(presets + styles, LplLocal.agent.shared.views.value[s.origin]!!.waiting.size)
        return s
    }

    private fun counts(prefix: String): Map<String, Int> = runBlocking {
        LplLocal.SharedItems.snapshot().filter { it.key.name.startsWith(prefix) }.groupingBy { it.key.name }.eachCount()
    }

    private fun launch(): AppViewModel {
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        var vm: AppViewModel? = null
        scenario!!.onActivity { it.vm.show(Screen.GRID); vm = it.vm }
        return vm!!
    }

    @Test fun t1_groupOfManyWithProgress() {
        val s = setUp("t1", 40, 5)
        // slow enough to see the progress (every answer waits 150 ms; 4 bodies are fetched together)
        s.delayMs = 150
        val vm = launch()
        tapText("t1", "Review")
        // 45 lines: the groups start closed; the Styles group's tick takes the 5 styles out
        until("t1", "the closed groups") { has("group Presets") && !hasTextNode("p6j t1 preset 01", substring = true) }
        tapDesc("t1", "choose all of Styles: all")
        tapText("t1", "Update 40")
        until("t1", "the progress \"Updating n of 40\"") { hasTextNode("Updating ", substring = true) && hasTextNode(" of 40", substring = true) }
        val shown = compose.onAllNodes(hasText(" of 40", substring = true)).fetchSemanticsNodes().size
        until("t1", "the sheet closed after the update") { vm.lpl.sharedReview.value == null }
        val c = counts("p6j t1 ")
        TestFiles.record(res, "t1_counts", c.size)
        TestFiles.record(res, "t1_summary", LplLocal.agent.shared.views.value[s.origin]!!.lastUpdate.toString())
        assertEquals("every preset once", (1..40).associate { "p6j t1 preset %02d".format(it) to 1 }, c)
        assertTrue("progress was shown: $shown", shown > 0)
        assertEquals("40 taken in · 5 still waiting", LplLocal.agent.shared.views.value[s.origin]!!.lastUpdate)
        TestFiles.record(res, "t1", "passed")
    }

    @Test fun t2_appToTheBackgroundMidUpdate() {
        val s = setUp("t2", 40, 0)
        s.delayMs = 400
        val agent = LplLocal.agent
        val vm = launch()
        tapText("t2", "Review")
        tapText("t2", "Update 40")
        until("t2", "a few items done") { (agent.shared.views.value[s.origin]?.progress?.done ?: 0) >= 4 }
        val doneBefore = agent.shared.views.value[s.origin]!!.progress!!.done
        // the app leaves the screen (onPause, onStop): the update goes on under the sync service
        scenario!!.moveToState(Lifecycle.State.CREATED)
        until("t2", "the sync service running") { SyncService.running }
        until("t2", "the update finished in the background", 180_000) { !agent.shared.hasJob() }
        val titles = synchronized(SyncService.titles) { SyncService.titles.filter { it.startsWith("Updating styles and presets") } }
        TestFiles.record(res, "t2_done_before_background", doneBefore)
        TestFiles.record(res, "t2_service_titles", titles.take(3))
        assertTrue("the service's notification showed the update: ${SyncService.titles}", titles.isNotEmpty())
        assertTrue("it was not finished when the app left the screen ($doneBefore)", doneBefore < 40)
        assertEquals("every preset once", (1..40).associate { "p6j t2 preset %02d".format(it) to 1 }, counts("p6j t2 "))
        assertEquals("40 taken in", agent.shared.views.value[s.origin]!!.lastUpdate)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        until("t2", "the sheet closed") { vm.lpl.sharedReview.value == null }
        TestFiles.record(res, "t2", "passed")
    }

    @Test fun t3_sameBodyTwiceStaysOneItem() = runBlocking<Unit> {
        TestFiles.engine()
        val layout = SharedLayout.body("p6j t3 layout", "1|0ꬹ1|||exposure/exposureꬹp6j group|basic||exposure|colorbalancergb")
        val bodies = listOf(preset("p6j t3 preset"), style("p6j t3 style"), layout)
        for (b in bodies) {
            cleanup += SharedKey.of(b)!!
            assertTrue(LplLocal.SharedItems.apply(b)); assertTrue(LplLocal.SharedItems.apply(b))
        }
        val c = counts("p6j t3 ")
        TestFiles.record(res, "t3_counts", c)
        assertEquals(mapOf("p6j t3 preset" to 1, "p6j t3 style" to 1, "p6j t3 layout" to 1), c)
        val styles = TestFiles.engine().styles().count { it.name == "p6j t3 style" }
        assertEquals("one style row", 1, styles)
        val kinds = LplLocal.SharedItems.snapshot().filter { it.key.name.startsWith("p6j t3 ") }.map { it.key.kind }.toSet()
        assertEquals(setOf(SharedKind.PRESET, SharedKind.STYLE, SharedKind.LAYOUT), kinds)
        TestFiles.record(res, "t3", "passed")
    }
}
