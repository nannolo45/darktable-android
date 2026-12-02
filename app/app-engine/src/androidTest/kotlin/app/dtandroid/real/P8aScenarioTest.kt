// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.os.Environment
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.XmpReader
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Brief P8a-1 acceptance (emulator): a library folder with two public test RAWs is read in place (all files access
 * granted through appops, as the user does on Android's page); one photo is rated from the plain grid; its sidecar
 * appears next to the RAW (`<file>.<ext>.xmp`) with the rating, darktable's engine re-reads it (dtb_metadata_get and a
 * session's image_info), the index row follows, and the RAWs are unchanged. Results in files/p2b-test/p8a-results.txt.
 */
@RunWith(AndroidJUnit4::class)
class P8aScenarioTest {
    private val res = "p8a-results.txt"
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:Rule(order = 0) val guard = HangGuard.rule(10)
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @After fun tearDown() {
        runBlocking { runCatching { AppHost.controller.closePhoto() } }
        scenario?.close()
    }

    private fun waitFor(what: String, ms: Long = 120_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timed out: $what (library: ${AppLibrary.state.value.note}; darkroom: ${AppHost.controller.schedulerState()})"); Thread.sleep(20) }
    }

    @Test
    fun addFolderRateFromTheGridAndTheEngineReadsItBack() {
        val pkg = TestFiles.ctx.packageName
        TestFiles.shell("appops set $pkg MANAGE_EXTERNAL_STORAGE allow")
        waitFor("all files access", 10_000) { AppLibrary.allFilesAccess() }
        TestFiles.engine()
        val folder = File(Environment.getExternalStorageDirectory(), "Pictures/p8a-test").apply { deleteRecursively(); mkdirs() }
        val a = File(folder, TestFiles.raw.name).also { TestFiles.raw.copyTo(it, overwrite = true) }
        val second = TestFiles.spektrafilm?.first
        val b = if (second != null) File(folder, second.name).also { second.copyTo(it, overwrite = true) }
                else File(folder, "second_" + TestFiles.raw.name).also { TestFiles.raw.copyTo(it, overwrite = true) }
        val md5a = TestFiles.md5(a); val md5b = TestFiles.md5(b)
        AppLibrary.index.addFolder(folder.path)
        val scan = AppLibrary.scanner.scanAll()
        TestFiles.record(res, "scan", "${scan.files} files, ${scan.added} rows, ${scan.ms} ms (emulator)")
        assertEquals(2, AppLibrary.index.under(folder.path).size)
        val rowA = AppLibrary.index.get(a.path, 0)!!
        assertEquals(PhotoSourceKind.Folder, rowA.source)
        assertEquals(File(folder, a.name + ".xmp").path, rowA.xmpPath)
        assertTrue("no sidecar before the rating", !File(rowA.xmpPath).exists())

        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitFor("engine ready") { AppEngine.status.value is AppEngine.Status.Ready }
        scenario!!.onActivity { it.vm.openGrid() }
        waitFor("grid rows") { AppLibrary.state.value.images.any { it.path == a.path } }
        compose.waitForIdle()
        val t0 = System.nanoTime()
        // brief P8a-2: the lighttable: long press selects, the right panel rates the selection
        compose.onAllNodesWithContentDescription("photo ${a.name}")[0].performTouchInput { click() }
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("right panel")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("rate 3")[0].performScrollTo().performClick()
        waitFor("rating in the index") { AppLibrary.index.get(a.path, 0)?.rating == 3 }
        val ms = (System.nanoTime() - t0) / 1e6
        TestFiles.record(res, "rate_from_grid_ms_emulator", "%.0f".format(java.util.Locale.ROOT, ms))

        // the sidecar next to the RAW, darktable's name, with the rating; read by the app's own reader
        val xmp = File(folder, a.name + ".xmp")
        assertTrue("sidecar next to the RAW", xmp.isFile)
        assertEquals(3, XmpReader.read(xmp)!!.rating)
        // darktable's engine re-reads it: without a session, and in a session's image information
        val meta = runBlocking { AppHost.controller.bg("p8a test") { e -> e.metadataGet(a.path, xmp.path) } }
        assertEquals(3, meta["rating"]!!.jsonPrimitive.int)
        val info = runBlocking { AppHost.controller.withPhotoSession(a.path, xmp.path) { e -> e.imageInfo() } }
        assertEquals(3, info!!.rating)
        // the grid shows it; the other photo is untouched (no sidecar); the RAWs are unchanged
        compose.waitForIdle()
        scenario!!.onActivity { AppHost.lighttable.update(store = false) { it.copy(rightOpen = false, selection = emptySet()) } }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription("rating 3 of ${a.name}").fetchSemanticsNodes().isNotEmpty())
        assertTrue("the other photo has no sidecar", !File(folder, b.name + ".xmp").exists())
        assertEquals(md5a, TestFiles.md5(a))
        assertEquals(md5b, TestFiles.md5(b))
        TestFiles.record(res, "rate_and_reread", "passed")

        AppLibrary.index.removeFolder(folder.path)
        folder.deleteRecursively()
    }
}
