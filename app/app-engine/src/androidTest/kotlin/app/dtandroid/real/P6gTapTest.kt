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
 * Brief P6g: taps on the real screens (the module found by its search field, the keyboard closed, opened by a tap):
 *  t1 levels: switched on, then a tap on "auto": the levels leave 0 / 0.5 / 1 (desktop's
 *     dt_iop_levels_autoadjust_callback on the histogram of the module's input), one history item, the preview changes;
 *  t2 graduated density: switched on with some density, its line on the photo; a finger on the line's right end
 *     dragged down: one history item, the rotation leaves 0 (desktop's _set_grad_from_points), the preview changes.
 * Every wait is on a real condition (the history, the parameters, the preview's pixels). Results go to
 * files/p2b-test/p6g-results.txt; a missing node leaves the semantic tree in files/p2b-test/p6g-tree-<test>.txt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class P6gTapTest {
    private val res = "p6g-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule(order = 0) val guard = HangGuard.rule(12)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
    }

    private fun dump(tag: String) {
        runCatching { File(TestFiles.out, "p6g-tree-$tag.txt").writeText(compose.onRoot().printToString()) }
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
        val dir = File(TestFiles.ctx.filesDir, "p6g-$name").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, TestFiles.raw.name).also { TestFiles.raw.copyTo(it); it.setWritable(false, false) }
        val item = SeriesItem(raw.name, raw.path, File(dir, raw.name + ".xmp").path)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        scenario!!.onActivity { it.vm.show(Screen.DARKROOM) }
        val c = AppHost.controller
        c.start(Series("p6g $name", listOf(item)), 0, filmstrip = false, thumbnails = false)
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
            while (!has(name) && System.currentTimeMillis() < shown) { hideKeyboard(); compose.waitForIdle(); Thread.sleep(200) }
            until(tag, "a node described \"$name\"") { has(name) }
            compose.onAllNodesWithContentDescription(name)[0].let { runCatching { it.performScrollTo() }; it.performClick() }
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

    @Test fun t1_levelsAutoByTap() {
        val c = openPhoto("levels")
        val key = InstanceKey("levels", 0)
        runBlocking { c.setEnabled(key, true) }
        openModule("t1", c, "levels", key)
        until("t1", "levels on") { c.state.value.modules.first { it.key == key }.enabled }
        until("t1", "a preview") { c.state.value.preview != null && c.state.value.working == null }
        val n0 = items(c)
        val l0 = (0..2).map { (mod(c, key).params.paramAt("levels[$it]") as JsonPrimitive).doubleOrNull }
        val p0 = c.state.value.preview!!.image
        until("t1", "the auto button") { compose.onAllNodes(hasText("auto", substring = false)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("auto", substring = false))[0].let { runCatching { it.performScrollTo() }; it.performClick() }
        until("t1", "levels changed by auto") { (0..2).map { (mod(c, key).params.paramAt("levels[$it]") as JsonPrimitive).doubleOrNull } != l0 }
        until("t1", "one history item") { items(c) == n0 + 1 }
        until("t1", "the preview changes") { previewChanged(c, p0) }
        val l1 = (0..2).map { (mod(c, key).params.paramAt("levels[$it]") as JsonPrimitive).doubleOrNull }
        TestFiles.record(res, "t1_levels", "history items $n0 -> ${items(c)}; levels $l0 -> $l1; preview changed")
        TestFiles.record(res, "t1", "passed")
    }

    @Test fun t2_graduatedLineDrag() {
        val c = openPhoto("graduated")
        val key = InstanceKey("graduatednd", 0)
        runBlocking { c.setEnabled(key, true); c.setParam(key, "density", JsonPrimitive(2.0)) }
        openModule("t2", c, "graduated density", key)
        until("t2", "the line on the photo") { c.gradLine.active(c.state.value) }
        until("t2", "a preview") { c.state.value.preview != null && c.state.value.working == null }
        val n0 = items(c)
        val r0 = (mod(c, key).params["rotation"] as JsonPrimitive).doubleOrNull
        val line = c.gradLine.state.value.line!!
        val p0 = c.state.value.preview!!.image
        val info = c.state.value.info!!
        val photo = compose.onAllNodesWithContentDescription("photo")[0]
        val box = photo.fetchSemanticsNode().size
        TestFiles.record(res, "t2_geometry", "photo node ${box.width} x ${box.height} px, picture ${info.width} x ${info.height}")
        photo.performTouchInput {
            // the picture at fit, centred in the photo's box (Photo.kt: fit = min(width / iw, height / ih))
            val fit = minOf(width.toFloat() / info.width, height.toFloat() / info.height)
            fun at(fx: Double, fy: Double) = Offset(width / 2f + ((fx - 0.5) * info.width * fit).toFloat(), height / 2f + ((fy - 0.5) * info.height * fit).toFloat())
            val from = at(line[2], line[3])
            val to = at(line[2], (line[3] + 0.2).coerceAtMost(0.95))
            down(from)
            advanceEventTime(100)
            for (i in 1..12) { moveTo(from + (to - from) * (i / 12f)); advanceEventTime(30) }
            up()
        }
        compose.waitForIdle()
        val g = c.gradLine.state.value
        TestFiles.record(res, "t2_after_drag", "dragging ${g.dragging}, live ${g.live}, line ${g.line}, note ${g.note}, last down ${g.lastDown}, " +
            "history items ${items(c)}, message ${c.state.value.message}")
        until("t2", "one history item") { items(c) == n0 + 1 }
        until("t2", "the rotation changed") { (mod(c, key).params["rotation"] as JsonPrimitive).doubleOrNull != r0 }
        until("t2", "the preview changes") { previewChanged(c, p0) }
        TestFiles.record(res, "t2_line", "line $line; history items $n0 -> ${items(c)}; rotation $r0 -> ${mod(c, key).params["rotation"]}, " +
            "offset ${mod(c, key).params["offset"]}; line now ${c.gradLine.state.value.line}; preview changed")
        TestFiles.record(res, "t2", "passed")
    }
}
