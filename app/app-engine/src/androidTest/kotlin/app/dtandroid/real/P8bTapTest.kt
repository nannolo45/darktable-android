// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.printToString
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Stop
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.Series
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.key
import app.dtandroid.ui.theme.Skin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Brief P8b's emulator scenario, on the real engine, in the modern skin, by taps where the brief names a
 * gesture: open a photo; the handle to "tools" (its screen-reader action) and pulled down to "full photo", a tap on
 * the photo back; the history tab: the scrubber to step 1 and back to the end (the photo changes, the history stays);
 * the modules grid: exposure opened from its tile and changed; the styles grid: a style previewed and cancelled
 * (history unchanged), previewed again and applied (history changed); settings: "snapshots" put on the bar shows
 * there and leaves "more"; the ⋮ file menu opens versions and export (section 5). Results (with the style preview time, x86_64 emulator) go to files/p2b-test/p8b-results.txt;
 * a missing node leaves the semantic tree in files/p2b-test/p8b-tree-<step>.txt.
 */
@RunWith(AndroidJUnit4::class)
class P8bTapTest {
    private val res = "p8b-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null
    private var skin0: Skin? = null
    private val failures = mutableListOf<String>()

    @get:Rule(order = 0) val guard = HangGuard.rule(15)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.l1Styles.cancel() } }
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
        runCatching { AppHost.controller.l1.update { L1Prefs() } }
        runCatching { AppHost.controller.l1.back() }
        skin0?.let { runCatching { AppHost.settings.setSkin(it) } }
    }

    private fun dump(tag: String) {
        runCatching { File(TestFiles.out, "p8b-tree-$tag.txt").writeText(compose.onRoot().printToString()) }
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

    private fun node(desc: String, substring: Boolean = false) = compose.onAllNodesWithContentDescription(desc, substring = substring)[0]

    private fun tap(tag: String, desc: String, substring: Boolean = false) {
        until(tag, "\"$desc\"") { has(desc, substring) }
        node(desc, substring).let { runCatching { it.performScrollTo() }; it.performClick() }
        compose.waitForIdle()
    }

    /**
     * The top bar's ⋮ by its click action: touches at the top of this small emulator window were lost twice
     * (p2b 46555931958: no menu, the styles tab unchanged), while the menu itself is what is tested here.
     */
    private fun menu(tag: String) {
        until(tag, "the ⋮ button") { has("more") }
        node("more").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openPhoto(): DarkroomController = runBlocking {
        TestFiles.engine()
        skin0 = AppHost.settings.skin.value
        AppHost.settings.setSkin(Skin.MODERN)
        AppHost.controller.l1.update { L1Prefs() }
        val dir = File(TestFiles.ctx.filesDir, "p8b").apply { deleteRecursively(); mkdirs() }
        val raw = File(dir, TestFiles.raw.name).also { TestFiles.raw.copyTo(it); it.setWritable(false, false) }
        val item = SeriesItem(raw.name, raw.path, File(dir, raw.name + ".xmp").path)
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario!!.moveToState(Lifecycle.State.RESUMED)
        scenario!!.onActivity { it.vm.show(Screen.DARKROOM) }
        val c = AppHost.controller
        c.start(Series("p8b", listOf(item)), 0, filmstrip = false, thumbnails = false)
        val end = System.currentTimeMillis() + 180_000
        while (c.state.value.preview == null) {
            if (System.currentTimeMillis() > end) throw AssertionError("no preview; message ${c.state.value.message}")
            Thread.sleep(20)
        }
        c
    }

    private fun pixels(c: DarkroomController): ByteArray? = c.state.value.preview?.image?.rgba?.copyOf()

    private fun waitPreviewChange(tag: String, c: DarkroomController, before: ByteArray?, what: String) =
        until(tag, what) { val p = pixels(c); p != null && before != null && !p.contentEquals(before) }

    @Test
    fun scenario() {
        val c = openPhoto()
        val tag = "p8b"
        until(tag, "the l1 darkroom") { has("panel handle") }

        // 1. the handle: "tools" (screen-reader action), then pulled far down: full photo; a tap on the photo: back
        val acts = node("panel handle").fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { acts.first { it.label == "tools" }.action() }
        until(tag, "tools") { c.l1.prefs.value.stop == L1Stop.TOOLS }
        // pulled down to the bottom of the window (inside it: events outside the app's window are not the app's)
        val hb = node("panel handle").fetchSemanticsNode().boundsInRoot
        val rootBottom = compose.onRoot().fetchSemanticsNode().boundsInRoot.bottom
        node("panel handle").performTouchInput {
            down(center)
            val target = rootBottom - 2f - hb.top
            for (i in 1..12) moveTo(Offset(center.x, center.y + (target - center.y) * i / 12f))
            up()
        }
        until(tag, "full photo") { c.l1.fullPhoto.value == L1Stop.TOOLS }
        until(tag, "the handle hidden") { !has("panel handle") }
        TestFiles.record(res, "full_photo", "photo open ${c.state.value.info != null}, preview ${c.state.value.preview != null}")
        compose.waitForIdle()
        val photoBounds = node("photo").fetchSemanticsNode().boundsInRoot
        node("photo").performTouchInput { click(center) }
        val tapEnd = System.currentTimeMillis() + 5_000
        while (c.l1.fullPhoto.value != null && System.currentTimeMillis() < tapEnd) { compose.waitForIdle(); Thread.sleep(50) }
        val tapped = c.l1.fullPhoto.value == null
        TestFiles.record(res, "full_photo_tap", "back by a tap: $tapped, touches seen by the full photo ${c.l1.fullPhotoTouches}, taken as taps ${c.l1.fullPhotoTaps} (photo node $photoBounds, roots ${runCatching { compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size }.getOrNull()})")
        if (!tapped) {
            // the rest of the scenario still runs (and is reported); the missing tap fails the test at the end
            failures += "a tap on the photo did not leave full photo"
            dump("fullphoto")
            scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        }
        until(tag, "back from full photo") { c.l1.fullPhoto.value == null && has("panel handle") }
        TestFiles.record(res, "divider", "tools by action, full photo by a pull, back ${if (tapped) "by a tap" else "by system back (tap NOT taken)"}")

        // 2. history tab: the scrubber to step 1 and back to the end
        tap(tag, "tool history")
        until(tag, "the scrubber") { has("history scrubber") }
        val n = c.state.value.history.items.size
        val end0 = c.state.value.history.end
        assertTrue("the photo has a history of 2 steps or more: $n", n >= 2)
        val p0 = pixels(c)
        node("history scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        until(tag, "step 1") { c.state.value.history.end == 1 }
        waitPreviewChange(tag, c, p0, "the photo at step 1")
        val p1 = pixels(c)
        node("history scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(n.toFloat()) }
        until(tag, "the end") { c.state.value.history.end == end0 }
        waitPreviewChange(tag, c, p1, "the photo back at the end")
        assertEquals("the history stays", n, c.state.value.history.items.size)
        TestFiles.record(res, "history", "scrubbed 0..$n: step 1 and back, photo changed both times, $n items kept")

        // 3. modules grid: exposure from its tile, changed
        tap(tag, "tool modules")
        // earlier tests in this process leave a module search; the grid shows the search's modules then
        compose.runOnIdle { c.setSearch("") }
        // brief P8d item 9: the view is a setting (settings › interface), set as that choice sets it
        compose.runOnIdle { c.l1.update { it.copy(modulesView = app.dtandroid.darkroom.L1ModulesView.GRID) } }
        val exposure = InstanceKey("exposure", 0)
        val gi = c.state.value.layout.groups.indexOfFirst { "exposure" in it.modules }
        assertTrue("a group holds exposure", gi >= 0)
        tap(tag, "chip ${c.state.value.layout.groups[gi].name}", substring = true)
        tap(tag, "module exposure")
        until(tag, "exposure open alone") { c.state.value.forceShow == exposure && c.state.value.expanded == exposure }
        val h0 = c.state.value.history.items.size
        val e0 = (c.state.value.modules.first { it.key == exposure }.params["exposure"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        until(tag, "exposure's slider") { has("exposure bar") }
        node("exposure bar").let { runCatching { it.performScrollTo() }; it.performTouchInput { down(center); moveBy(Offset(width / 6f, 0f)); moveBy(Offset(width / 6f, 0f)); up() } }
        until(tag, "exposure changed") {
            (c.state.value.modules.first { it.key == exposure }.params["exposure"] as? kotlinx.serialization.json.JsonPrimitive)?.content != e0
        }
        TestFiles.record(res, "modules", "exposure opened from its grid tile and changed: $e0 -> " +
            "${c.state.value.modules.first { it.key == exposure }.params["exposure"]}; history $h0 -> ${c.state.value.history.items.size}")
        tap(tag, "back to", substring = true)

        // 4. styles grid: preview, cancel (history unchanged), preview, apply (history changed)
        tap(tag, "tool styles")
        compose.runOnIdle { c.l1.update { it.copy(stylesView = app.dtandroid.darkroom.L1StylesView.GRID) } }
        until(tag, "the styles") { c.stylesPresets.state.value.styles?.isNotEmpty() == true }
        var guard = 0
        while (!hasStyleTile() && guard++ < 6) tap(tag, "style folder", substring = true)
        until(tag, "a style tile") { hasStyleTile() }
        val tileDesc = styleTiles().first()
        // the thumbnails come in the background; the first of this level within the wait
        until(tag, "a thumbnail", 180_000) { c.l1Styles.state.value.thumbs.isNotEmpty() }
        TestFiles.record(res, "style_thumbnail_ms", "${c.l1Styles.state.value.lastThumbMs} (x86_64 emulator, not the phone)")
        val hist = c.state.value.history
        val pBefore = pixels(c)
        val t0 = System.nanoTime()
        tap(tag, tileDesc)
        until(tag, "previewing") { c.l1Styles.state.value.previewing != null && !c.l1Styles.state.value.busy }
        waitPreviewChange(tag, c, pBefore, "the photo with the style")
        val previewMs = (System.nanoTime() - t0) / 1_000_000
        val name = c.l1Styles.state.value.previewing
        TestFiles.record(res, "style_preview_ms", "$previewMs tap to photo (engine part ${c.l1Styles.state.value.lastPreviewMs}), style $name; " +
            "x86_64 emulator; brief limit 1500: ${if (previewMs <= 1500) "within" else "OVER"}")
        tapText(tag, "cancel")
        until(tag, "cancelled") { c.l1Styles.state.value.previewing == null && !c.l1Styles.state.value.busy }
        assertEquals("cancel leaves the history", hist.items, c.state.value.history.items)
        assertEquals(hist.end, c.state.value.history.end)
        tap(tag, tileDesc)
        until(tag, "previewing again") { c.l1Styles.state.value.previewing != null && !c.l1Styles.state.value.busy }
        tapText(tag, "apply")
        until(tag, "applied") { c.l1Styles.state.value.previewing == null && !c.l1Styles.state.value.busy }
        until(tag, "the history changed") { c.state.value.history.items != hist.items }
        TestFiles.record(res, "styles", "preview + cancel: history unchanged (${hist.items.size} items); apply: ${hist.items.size} -> " +
            "${c.state.value.history.items.size} items")

        // 5. the file menu (⋮, brief P8b section 5): versions, then export
        menu(tag)
        until(tag, "the file menu") { has("file menu") }
        if (c.state.value.versionsAvailable) {
            tap(tag, "file versions", substring = true)
            until(tag, "the versions sheet") { c.state.value.overlay == app.dtandroid.darkroom.Overlay.Versions }
            TestFiles.record(res, "file_menu_versions", "the versions sheet opened from ⋮")
        } else {
            TestFiles.record(res, "file_menu_versions", "versions not offered for this photo (no version host): row disabled")
        }
        compose.runOnIdle { c.setOverlay(null) }
        menu(tag)
        tap(tag, "file export…", substring = true)
        until(tag, "the export screen") { c.state.value.overlay == app.dtandroid.darkroom.Overlay.Export }
        TestFiles.record(res, "file_menu_export", "the export screen opened from ⋮")
        compose.runOnIdle { c.setOverlay(null) }

        // 6. settings: snapshots on the bar (masks off it), shown on the bar and gone from "more"
        scenario!!.onActivity { it.vm.show(Screen.SETTINGS) }
        tap(tag, "remove masks from the bar")
        tap(tag, "add snapshots to the bar")
        until(tag, "snapshots on the bar") { L1Tab.SNAPSHOTS in c.l1.prefs.value.bar }
        scenario!!.onActivity { it.vm.show(Screen.DARKROOM) }
        until(tag, "the snapshots tab") { has("tool snapshots") }
        tap(tag, "tool more")
        until(tag, "more") { has("more module layout", substring = true) }
        assertTrue("snapshots still in more", !has("more snapshots"))
        TestFiles.record(res, "settings", "snapshots on the bar, not in more: ok; bar ${c.l1.prefs.value.bar.map { it.key }}")
        assertTrue("failures: $failures", failures.isEmpty())
    }

    /** the descriptions of the style tiles shown (not folders, not the preview bar) */
    private fun styleTiles(): List<String> = compose.onAllNodesWithContentDescription("style ", substring = true).fetchSemanticsNodes()
        .mapNotNull { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { it.startsWith("style ") && !it.startsWith("style folder") && !it.startsWith("style preview") }

    private fun hasStyleTile(): Boolean = styleTiles().isNotEmpty()

    private fun tapText(tag: String, text: String) {
        until(tag, "the text \"$text\"") { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(text)[0].performClick()
        compose.waitForIdle()
    }
}
