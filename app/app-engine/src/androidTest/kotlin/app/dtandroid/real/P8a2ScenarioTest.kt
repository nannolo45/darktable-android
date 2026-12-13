// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.os.Environment
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.key
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.schema.Control
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Brief P8a-2 emulator scenario (reduced, see the PR): first run shown on a fresh state and finished; a folder with two
 * public test RAWs (added through the index: Android's folder picker cannot be driven from a test); both rated from the
 * right panel; filter ★2+; sort by rating; open in the darkroom from the grid; change exposure; back to the lighttable
 * with the collection, sort and filter kept; the cell shows "edited"; select two; paste the history onto both through
 * the right panel's history stack; apply a style to both; export both to this device.
 */
@RunWith(AndroidJUnit4::class)
class P8a2ScenarioTest {
    private val res = "p8a2-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule(order = 0) val guard = HangGuard.rule(15)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
    }

    private fun waitFor(what: String, ms: Long = 180_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timed out: $what"); Thread.sleep(20) }
    }

    private fun tap(desc: String) {
        compose.waitForIdle()
        val n = compose.onAllNodesWithContentDescription(desc)[0]
        // only nodes inside a scrolling panel can be scrolled to (the header's icons cannot)
        runCatching { n.performScrollTo() }
        n.performClick()
        compose.waitForIdle()
    }

    @Test
    fun firstRunFolderFilterSortDarkroomBackSelectPaste() {
        val ctx = TestFiles.ctx
        TestFiles.shell("appops set ${ctx.packageName} MANAGE_EXTERNAL_STORAGE allow")
        waitFor("all files access", 10_000) { AppLibrary.allFilesAccess() }
        TestFiles.engine()
        // the first run, as on a fresh install (HangGuard marked it done for the other tests)
        FirstRun.reset(ctx)
        for (f in AppLibrary.index.folders()) AppLibrary.index.removeFolder(f)
        File(ctx.filesDir, "settings/lighttable.json").delete()
        val folder = File(Environment.getExternalStorageDirectory(), "Pictures/p8a2-test").apply { deleteRecursively(); mkdirs() }
        val a = File(folder, "a_" + TestFiles.raw.name).also { TestFiles.raw.copyTo(it, overwrite = true) }
        val b = File(folder, "b_" + TestFiles.raw.name).also { TestFiles.raw.copyTo(it, overwrite = true) }

        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("engine ready") { AppEngine.status.value is AppEngine.Status.Ready }
        // earlier tests of the run leave LightPhotoLibrary servers behind, which would keep the first run away: started here
        scenario!!.onActivity { it.vm.startFirstRun() }
        waitFor("first run shown") { var s: Screen? = null; scenario!!.onActivity { s = it.vm.screen.value }; s == Screen.FIRST_RUN }
        compose.waitForIdle()
        compose.onAllNodesWithText("next")[0].performClick()
        // the photos step's "add folder…" opens Android's picker, which a test cannot drive: the folder goes in through the index
        AppLibrary.index.addFolder(folder.path)
        AppLibrary.scanner.scanAll()
        // brief P13a: the setup's steps 2 to 8 (theme, layout, photos, storage, new edits, gestures, extras), then "ready"
        repeat(7) { compose.onAllNodesWithText("next")[0].performClick(); compose.waitForIdle() }
        assertTrue("the setup is still due before its last button", FirstRun.due(ctx))
        compose.onAllNodesWithText("skip the tour")[0].performClick()
        waitFor("lighttable") { AppLibrary.state.value.images.count { it.folder == folder.path } == 2 }
        assertTrue("setup done", File(ctx.filesDir, "settings/tutorial.json").readText().contains("\"setup\":\"done\""))
        assertTrue("setup not due again", !FirstRun.due(ctx))
        TestFiles.record(res, "first_run", "passed")

        // rate a 3 and b 2 from the right panel (long press selects, the panel acts on the selection)
        fun rate(f: File, n: Int) {
            compose.onAllNodesWithContentDescription("photo ${f.name}")[0].performTouchInput { click() }
            compose.waitForIdle()
            tap("right panel")
            tap("rate $n")
            waitFor("${f.name} rated $n") { AppLibrary.index.get(f.path, 0)?.rating == n }
            scenario!!.onActivity { AppHost.lighttable.update(store = false) { it.copy(selection = emptySet(), rightOpen = false) } }
        }
        rate(a, 3); rate(b, 2)
        // filter ★2+ and sort by rating (descending): a first
        tap("rating filter all except rejected")
        compose.onAllNodesWithText("★★+")[0].performClick()
        scenario!!.onActivity { AppHost.lighttable.update { it.copy(sort = it.sort.copy(levels = listOf(SortLevel(SortKey.RATING, true)))) } }
        compose.waitForIdle()
        assertEquals(RatingFilter.AtLeast(2), AppHost.lighttable.state.value.filters.rating)
        TestFiles.record(res, "filter_sort", "passed")

        // open a in the darkroom, change exposure, back
        tap("photo ${a.name}")
        val c = AppHost.controller
        waitFor("darkroom open") { c.state.value.info != null }
        val before = c.state.value.history.items.size
        runBlocking {
            val s = AppHost.schema.modules.getValue("exposure").allControls().filterIsInstance<Control.Slider>().first { it.label == "exposure" }
            c.setSlider(InstanceKey("exposure", 0), s.binding, 1.4, false)  // not 0.7: the scene-referred default already is +0.7 EV
        }
        // darktable merges a change into the top history item when it is the same module: wait for the value itself
        waitFor("exposure changed") {
            c.state.value.modules.firstOrNull { it.key == InstanceKey("exposure", 0) }?.params?.get("exposure")
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() }?.let { kotlin.math.abs(it - 1.4) < 1e-3 } == true
        }
        TestFiles.record(res, "history_items", "$before -> ${c.state.value.history.items.size}")
        scenario!!.onActivity { it.vm.leaveDarkroom() }
        waitFor("back in the lighttable") { var s: Screen? = null; scenario!!.onActivity { s = it.vm.screen.value }; s == Screen.GRID }
        waitFor("a edited in the index") { AppLibrary.index.get(a.path, 0)?.edited == true }
        assertEquals("filter kept", RatingFilter.AtLeast(2), AppHost.lighttable.state.value.filters.rating)
        compose.waitForIdle()
        assertTrue("the cell shows edited", compose.onAllNodesWithContentDescription("edited ${a.name}").fetchSemanticsNodes().isNotEmpty())
        TestFiles.record(res, "darkroom_and_back", "passed")

        // copy a's history and paste it onto both (select two, right panel › history stack)
        compose.onAllNodesWithContentDescription("photo ${a.name}")[0].performTouchInput { click() }
        compose.waitForIdle()
        tap("right panel")
        tap("module history stack closed")
        compose.onAllNodesWithText("copy")[0].let { n -> runCatching { n.performScrollTo() }; n.performClick() }
        waitFor("clipboard") { c.copyPaste.state.value.clipboard != null }
        compose.waitForIdle()
        scenario!!.onActivity { AppHost.lighttable.update(store = false) { it.copy(selection = AppLibrary.state.value.images.filter { r -> r.folder == folder.path }.map { r -> "${r.path}#${r.version}" }.toSet()) } }
        compose.waitForIdle()
        compose.onAllNodesWithText("paste")[0].let { n -> runCatching { n.performScrollTo() }; n.performClick() }
        waitFor("b edited", 300_000) { AppLibrary.index.get(b.path, 0)?.edited == true }
        TestFiles.record(res, "select_two_paste", "passed")

        // apply a style to both (the styles module of the right panel; darktable's shipped styles are in the engine)
        waitFor("styles listed") { c.stylesPresets.state.value.styles?.isNotEmpty() == true }
        val style = c.stylesPresets.state.value.styles!!.first().name
        val before2 = File(b.path + ".xmp").readText().length
        scenario!!.onActivity { AppHost.lighttable.update(store = false) { it.copy(rightOpen = true) } }
        tap("module styles closed")
        tap("apply style $style")
        waitFor("style job done", 300_000) { c.lighttableBatch.job.value?.running == false }
        val job = c.lighttableBatch.job.value!!
        assertEquals(job.message, 2, job.done)
        assertTrue("b's sidecar changed by the style", File(b.path + ".xmp").readText().length != before2)
        TestFiles.record(res, "style_on_two", "${job.message}")

        // export both to this device (the export screen of the darkroom, its series = the two photos)
        val two = AppLibrary.state.value.images.filter { it.folder == folder.path && it.version == 0 }
        scenario!!.onActivity { it.vm.exportFromLighttable(two) }
        waitFor("export screen") { c.state.value.overlay is app.dtandroid.darkroom.Overlay.Export }
        assertTrue("export started", c.exports.start())
        waitFor("exported", 600_000) { c.exports.job.value?.running == false }
        val ex = c.exports.job.value!!
        assertEquals("both exported", 2, ex.finished)
        TestFiles.record(res, "export_both", "${ex.finished} of ${ex.total}")
        scenario!!.onActivity { it.vm.leaveDarkroom() }

        for (f in AppLibrary.index.folders()) AppLibrary.index.removeFolder(f)
        folder.deleteRecursively()
    }
}
