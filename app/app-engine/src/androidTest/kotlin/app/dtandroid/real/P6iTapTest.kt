// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.Series
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.key
import app.dtandroid.darkroom.LiquifyTool
import app.dtandroid.engine.api.paramAt
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File

/**
 * Brief P6i (emulator, real engine): liquify on the photo through injected touches.
 *  t1 the "draw points" tool tapped, then a finger pressed on the photo and dragged: one history item (add_point),
 *     one node whose strength handle is where the finger lifted, the node tool on, the preview changes;
 *  t2 a point placed, then its strength handle dragged with the node tool: one history item (move), the handle where
 *     the finger lifted, the preview changes;
 *  t3 a point placed, then a long press on its centre: the node deleted (one history item), the count "0 | 0".
 * Every wait is on a real condition (the history, the engine's node list, the preview's pixels). Results go to
 * files/p2b-test/p6i-results.txt; a missing node leaves the semantic tree in files/p2b-test/p6i-tree-<test>.txt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class P6iTapTest {
    private val res = "p6i-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule(order = 0) val guard = HangGuard.rule(12)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
    }

    private fun dump(tag: String) {
        runCatching { File(TestFiles.out, "p6i-tree-$tag.txt").writeText(compose.onRoot().printToString()) }
    }

    private fun until(tag: String, what: String, ms: Long = 90_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!runCatching(cond).getOrDefault(false)) {
            if (System.currentTimeMillis() > end) { dump(tag); throw AssertionError("timed out: $what") }
            compose.waitForIdle()
            Thread.sleep(50)
        }
    }

    private fun has(desc: String, substring: Boolean = false) =
        compose.onAllNodesWithContentDescription(desc, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun items(c: DarkroomController) = c.state.value.history.items.size
    private fun mod(c: DarkroomController, key: InstanceKey) = c.state.value.modules.first { it.key == key }
    private fun num(c: DarkroomController, key: InstanceKey, path: String) = (mod(c, key).params.paramAt(path) as? JsonPrimitive)?.doubleOrNull

    private fun openPhoto(name: String): DarkroomController = runBlocking {
        TestFiles.engine()
        val dir = File(TestFiles.ctx.filesDir, "p6i-$name").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, TestFiles.raw.name).also { TestFiles.raw.copyTo(it); it.setWritable(false, false) }
        val item = SeriesItem(raw.name, raw.path, File(dir, raw.name + ".xmp").path)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        scenario!!.onActivity { it.vm.show(Screen.DARKROOM) }
        val c = AppHost.controller
        c.start(Series("p6i $name", listOf(item)), 0, filmstrip = false, thumbnails = false)
        val end = System.currentTimeMillis() + 180_000
        while (c.state.value.preview == null) {
            if (System.currentTimeMillis() > end) throw AssertionError("no preview; message ${c.state.value.message}")
            Thread.sleep(20)
        }
        c
    }

    private fun hideKeyboard() {
        scenario?.onActivity {
            it.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                .hideSoftInputFromWindow(it.window.decorView.windowToken, 0)
        }
    }

    /** P6eTapTest's way: the "modules" tab, the search field, the keyboard closed, a tap on the module's header. */
    private fun openModule(tag: String, c: DarkroomController, name: String, key: InstanceKey) {
        until(tag, "the darkroom") { has("photo") }
        val modulesTab = hasText("modules") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        until(tag, "the modules tab") { compose.onAllNodes(modulesTab).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(modulesTab)[0].performClick()
        val end = System.currentTimeMillis() + 10_000
        while (!has("search modules") && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(50) }
        if (has("search modules")) {
            compose.onAllNodesWithContentDescription("search modules")[0].performTextReplacement(name)
            TestFiles.record(res, "${tag}_module", "found by search")
            val shown = System.currentTimeMillis() + 90_000
            // the module's row: described by its name, or its name and the instance's label (color calibration on a
            // raw carries "_builtin_scene-referred default"); not its power button ("Turn off ...")
            val row = SemanticsMatcher("described \"$name...\"") { n ->
                n.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.any { it == name || it.startsWith("$name ") } == true
            }
            fun hasRow() = compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()
            while (!hasRow() && System.currentTimeMillis() < shown) { hideKeyboard(); compose.waitForIdle(); Thread.sleep(200) }
            until(tag, "a node described \"$name\"") { hasRow() }
            compose.onAllNodes(row)[0].let { runCatching { it.performScrollTo() }; it.performClick() }
        } else {
            TestFiles.record(res, "${tag}_module", "no search field in this layout: controller.goToModule")
            c.goToModule(key)
        }
        until(tag, "$name expanded") { c.state.value.expanded == key }
    }

    /**
     * A finger put down on the graph described [desc] at ([fx0], [fy0]) and moved to ([fx1], [fy1]) (fractions of the
     * node, y down) in steps, then lifted.
     */
    private fun dragOn(tag: String, desc: String, fx0: Float, fy0: Float, fx1: Float, fy1: Float) {
        until(tag, "the graph \"$desc\"") { has(desc, substring = true) }
        val node = compose.onAllNodesWithContentDescription(desc, substring = true)[0]
        runCatching { node.performScrollTo() }
        compose.waitForIdle()
        node.performTouchInput {
            val from = Offset(width * fx0, height * fy0)
            val to = Offset(width * fx1, height * fy1)
            down(from)
            for (i in 1..12) moveTo(from + (to - from) * (i / 12f))
            up()
        }
    }

    private fun previewChanged(c: DarkroomController, p0: app.dtandroid.engine.api.RenderedImage): Boolean {
        val p = c.state.value.preview?.image ?: return false
        return p !== p0 && (p.width != p0.width || p.height != p0.height || !p.rgba.contentEquals(p0.rgba))
    }

    private fun tapText(tag: String, text: String) {
        until(tag, "\"$text\"") { compose.onAllNodes(hasText(text, substring = false)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText(text, substring = false))[0].let { runCatching { it.performScrollTo() }; it.performClick() }
    }

    /** the photo's point of picture fractions ([fx], [fy]) at fit, in the photo node's pixels */
    private fun photoAt(c: DarkroomController, w: Int, h: Int, fx: Double, fy: Double): Offset {
        val info = c.state.value.info!!
        val fit = minOf(w.toFloat() / info.width, h.toFloat() / info.height)
        return Offset(w / 2f + ((fx - 0.5) * info.width * fit).toFloat(), h / 2f + ((fy - 0.5) * info.height * fit).toFloat())
    }

    private fun settleKeyboard() {
        for (i in 0 until 5) { hideKeyboard(); compose.waitForIdle(); Thread.sleep(200) }
    }


    private val lk = InstanceKey("liquify", 0)

    /** the photo opened, liquify's panel open, a preview without work pending */
    private fun liquifyOpen(tag: String, name: String): DarkroomController {
        val c = openPhoto(name)
        openModule(tag, c, "liquify", lk)
        until(tag, "liquify read") { c.liquify.state.value.key == lk }
        until(tag, "a preview") { c.state.value.preview != null && c.state.value.working == null }
        return c
    }

    private fun tapDesc(tag: String, desc: String) {
        until(tag, "\"$desc\"") { has(desc) }
        compose.onAllNodesWithContentDescription(desc)[0].let { runCatching { it.performScrollTo() }; it.performClick() }
    }

    private fun dragOnPhoto(c: DarkroomController, fx0: Double, fy0: Double, fx1: Double, fy1: Double) {
        settleKeyboard()
        compose.onAllNodesWithContentDescription("photo")[0].performTouchInput {
            val from = photoAt(c, width, height, fx0, fy0)
            val to = photoAt(c, width, height, fx1, fy1)
            down(from)
            for (i in 1..12) { advanceEventTime(30); moveTo(from + (to - from) * (i / 12f)) }
            up()
        }
        compose.waitForIdle()
    }

    /** a point placed through the controller (the gesture of t1 without touches), the node tool on */
    private fun placePoint(tag: String, c: DarkroomController, x: Double, y: Double) {
        val n0 = items(c)
        c.liquify.setTool(LiquifyTool.POINT)
        c.liquify.touchDown(x, y, 0.02, 0.02)
        c.liquify.touchMove(x + 0.08, y, 0.001)
        c.liquify.touchUp(x + 0.08, y, moved = true)
        until(tag, "the point: one item") { items(c) == n0 + 1 && c.liquify.state.value.nodes.size == 1 }
        until(tag, "the node tool") { c.liquify.state.value.tool == LiquifyTool.NODE && !c.liquify.state.value.busy }
        until(tag, "a preview") { c.state.value.preview != null && c.state.value.working == null }
    }

    @Test fun t1_pointByTouch() {
        val c = liquifyOpen("t1", "point")
        val n0 = items(c)
        val p0 = c.state.value.preview!!.image
        tapDesc("t1", "draw points")
        until("t1", "the point tool") { c.liquify.state.value.tool == LiquifyTool.POINT && c.liquify.active(c.state.value) }
        dragOnPhoto(c, 0.5, 0.5, 0.6, 0.45)
        until("t1", "one history item") { items(c) == n0 + 1 }
        until("t1", "one node") { c.liquify.state.value.nodes.size == 1 }
        val n = c.liquify.state.value.nodes[0]
        TestFiles.record(res, "t1_point", "history $n0 -> ${items(c)}; centre ${n.center}, strength ${n.strength}, label ${c.liquify.state.value.label}")
        assertTrue("centre ${n.center}", kotlin.math.abs(n.center.first - 0.5) < 0.02 && kotlin.math.abs(n.center.second - 0.5) < 0.02)
        assertTrue("strength ${n.strength}", kotlin.math.abs(n.strength.first - 0.6) < 0.02 && kotlin.math.abs(n.strength.second - 0.45) < 0.02)
        until("t1", "the node tool") { c.liquify.state.value.tool == LiquifyTool.NODE }
        until("t1", "the preview changed") { previewChanged(c, p0) }
        TestFiles.record(res, "t1", "passed")
    }

    @Test fun t2_strengthHandleDragged() {
        val c = liquifyOpen("t2", "strength")
        placePoint("t2", c, 0.45, 0.5)
        val n0 = items(c)
        val p0 = c.state.value.preview!!.image
        val s0 = c.liquify.state.value.nodes[0].strength
        dragOnPhoto(c, s0.first, s0.second, 0.45, 0.65)
        until("t2", "one history item") { items(c) == n0 + 1 }
        until("t2", "the handle moved") {
            val s = c.liquify.state.value.nodes.getOrNull(0)?.strength
            s != null && kotlin.math.abs(s.first - 0.45) < 0.02 && kotlin.math.abs(s.second - 0.65) < 0.02
        }
        until("t2", "the preview changed") { previewChanged(c, p0) }
        TestFiles.record(res, "t2_strength", "history $n0 -> ${items(c)}; strength $s0 -> ${c.liquify.state.value.nodes[0].strength}")
        TestFiles.record(res, "t2", "passed")
    }

    @Test fun t3_longPressDeletes() {
        val c = liquifyOpen("t3", "delete")
        placePoint("t3", c, 0.5, 0.4)
        val n0 = items(c)
        val ctr = c.liquify.state.value.nodes[0].center
        settleKeyboard()
        compose.onAllNodesWithContentDescription("photo")[0].performTouchInput {
            val at = photoAt(c, width, height, ctr.first, ctr.second)
            down(at)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            moveTo(at + Offset(1f, 0f))
            up()
        }
        compose.waitForIdle()
        until("t3", "one history item") { items(c) == n0 + 1 }
        until("t3", "no nodes") { c.liquify.state.value.nodes.isEmpty() && c.liquify.state.value.label == "0 | 0" }
        TestFiles.record(res, "t3_delete", "history $n0 -> ${items(c)}; label ${c.liquify.state.value.label}")
        TestFiles.record(res, "t3", "passed")
    }
}
