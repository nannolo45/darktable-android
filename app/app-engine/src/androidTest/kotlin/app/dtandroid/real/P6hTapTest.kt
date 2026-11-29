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
 * Brief P6h: taps on the real screens (the module found by its search field, the keyboard closed, opened by a tap):
 *  t1 graduated density: a long press away from the line, then a drag: a new line from the press to the lift (desktop's
 *     right-button drag), one history item, the rotation from the new line, the preview changes;
 *  t2 retouch: an ellipse placed and selected, then two fingers turned on the photo by 40 degrees: one history item,
 *     the ellipse's rotation changed by the turn (desktop's ellipse.c rule; that a circle ignores it: JVM P6hTest);
 *  t3 color calibration: the section "calibrate with a color checker" opened, its "chart frame on the photo" switched
 *     on by taps, "recompute" tapped: desktop's report appears, the box kept (one item); "accept": one more item and
 *     the matrix written.
 * Every wait is on a real condition (the history, the parameters, the preview's pixels). Results go to
 * files/p2b-test/p6h-results.txt; a missing node leaves the semantic tree in files/p2b-test/p6h-tree-<test>.txt.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class P6hTapTest {
    private val res = "p6h-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule(order = 0) val guard = HangGuard.rule(12)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
    }

    private fun dump(tag: String) {
        runCatching { File(TestFiles.out, "p6h-tree-$tag.txt").writeText(compose.onRoot().printToString()) }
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
        val dir = File(TestFiles.ctx.filesDir, "p6h-$name").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, TestFiles.raw.name).also { TestFiles.raw.copyTo(it); it.setWritable(false, false) }
        val item = SeriesItem(raw.name, raw.path, File(dir, raw.name + ".xmp").path)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        scenario!!.onActivity { it.vm.show(Screen.DARKROOM) }
        val c = AppHost.controller
        c.start(Series("p6h $name", listOf(item)), 0, filmstrip = false, thumbnails = false)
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

    @Test fun t1_graduatedNewLineByLongPress() {
        val c = openPhoto("graduated")
        val key = InstanceKey("graduatednd", 0)
        runBlocking { c.setEnabled(key, true); c.setParam(key, "density", JsonPrimitive(2.0)) }
        openModule("t1", c, "graduated density", key)
        until("t1", "the line on the photo") { c.gradLine.active(c.state.value) }
        until("t1", "a preview") { c.state.value.preview != null && c.state.value.working == null }
        val n0 = items(c)
        val r0 = (mod(c, key).params["rotation"] as JsonPrimitive).doubleOrNull
        val p0 = c.state.value.preview!!.image
        // the search field's keyboard gone before touches are injected (a window above the app refuses them:
        // "Failed to inject touch input", p2b 46292118905)
        settleKeyboard()
        val photo = compose.onAllNodesWithContentDescription("photo")[0]
        photo.performTouchInput {
            // away from the default line (0.1 .. 0.9 at half the height): held for the long-press time, then dragged
            val from = photoAt(c, width, height, 0.3, 0.2)
            val to = photoAt(c, width, height, 0.7, 0.75)
            down(from)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 200)
            moveTo(from + Offset(1f, 0f))
            for (i in 1..12) { advanceEventTime(30); moveTo(from + (to - from) * (i / 12f)) }
            up()
        }
        compose.waitForIdle()
        val g = c.gradLine.state.value
        TestFiles.record(res, "t1_after", "dragging ${g.dragging}, live ${g.live}, line ${g.line}, last down ${g.lastDown}, items ${items(c)}")
        until("t1", "one history item") { items(c) == n0 + 1 }
        until("t1", "the rotation changed") { (mod(c, key).params["rotation"] as JsonPrimitive).doubleOrNull != r0 }
        until("t1", "the preview changes") { previewChanged(c, p0) }
        val r1 = (mod(c, key).params["rotation"] as JsonPrimitive).doubleOrNull ?: 0.0
        assertTrue("a line falling to the right turns clockwise: $r1", r1 < -1.0)
        TestFiles.record(res, "t1_line", "history items $n0 -> ${items(c)}; rotation $r0 -> $r1, offset ${mod(c, key).params["offset"]}; line now ${c.gradLine.state.value.line}; preview changed")
        TestFiles.record(res, "t1", "passed")
    }

    private fun settleKeyboard() {
        for (i in 0 until 5) { hideKeyboard(); compose.waitForIdle(); Thread.sleep(200) }
    }

    private fun turnOnPhoto(c: DarkroomController, cx: Double, cy: Double, degrees: Float) {
        settleKeyboard()
        compose.onAllNodesWithContentDescription("photo")[0].performTouchInput {
            val centre = photoAt(c, width, height, cx, cy)
            val r = minOf(width, height) * 0.2f
            fun p(a: Float, s: Float) = centre + Offset(kotlin.math.cos(Math.toRadians((a + s).toDouble())).toFloat() * r, kotlin.math.sin(Math.toRadians((a + s).toDouble())).toFloat() * r)
            down(0, p(0f, 0f)); down(1, p(0f, 180f))
            for (i in 1..12) { advanceEventTime(30); val a = degrees * i / 12f; moveTo(0, p(a, 0f)); moveTo(1, p(a, 180f)) }
            up(0); up(1)
        }
        compose.waitForIdle()
    }

    @Test fun t2_retouchEllipseTurnedByTwoFingers() {
        val c = openPhoto("retouch")
        val key = InstanceKey("retouch", 0)
        openModule("t2", c, "retouch", key)
        until("t2", "retouch read") { c.retouch.state.value.st != null }
        c.retouch.setTool(app.dtandroid.darkroom.RetouchTool.ELLIPSE)
        assertTrue(c.retouch.touchDown(0.6, 0.5, 0.01, 0.01)); c.retouch.touchUp(0.6, 0.5, 0.01, 0.01)
        until("t2", "ellipse placed and selected") { c.retouch.state.value.st!!.shapes.size == 1 && c.retouch.state.value.selectedShape?.type == "ellipse" }
        until("t2", "a preview") { c.state.value.preview != null && c.state.value.working == null }
        val id = c.retouch.state.value.selected!!
        fun rot() = (c.retouch.state.value.st!!.shapes.first { it.id == id }.geometry["rotation"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val r0 = rot()
        val n0 = items(c)
        turnOnPhoto(c, 0.6, 0.5, 40f)
        until("t2", "one history item") { items(c) == n0 + 1 }
        until("t2", "the rotation changed") { kotlin.math.abs(rot() - r0) > 10.0 }
        TestFiles.record(res, "t2_turn", "ellipse rotation $r0 -> ${rot()} for a 40 degree turn on the screen; history items $n0 -> ${items(c)}")
        TestFiles.record(res, "t2", "passed")
    }

    @Test fun t3_colorCheckerRecomputeAccept() {
        val c = openPhoto("checker")
        val key = InstanceKey("channelmixerrgb", 0)
        runBlocking { c.setEnabled(key, true) }
        openModule("t3", c, "color calibration", key)
        tapText("t3", "calibrate with a color checker")
        tapText("t3", "chart frame on the photo")
        until("t3", "the frame on the photo") { c.checker.active(c.state.value) && c.checker.state.value.patches.isNotEmpty() }
        until("t3", "a preview") { c.state.value.preview != null && c.state.value.working == null }
        val n0 = items(c)
        tapText("t3", "recompute")
        until("t3", "the report") { c.checker.state.value.report != null }
        until("t3", "the box kept: one item") { items(c) == n0 + 1 }
        val rep = c.checker.state.value.report!!
        tapText("t3", "accept")
        until("t3", "accept: one more item") { items(c) == n0 + 2 }
        val red = (0..2).map { (mod(c, key).params.paramAt("red[$it]") as? JsonPrimitive)?.doubleOrNull }
        TestFiles.record(res, "t3_checker", "history items $n0 -> ${items(c)}; report: ${rep.lines().firstOrNull { it.contains("output") }}; red row $red")
        TestFiles.record(res, "t3", "passed")
    }
}
