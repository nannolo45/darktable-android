// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.lplui.SharedBanner
import app.dtandroid.lplui.SharedReviewSheet
import app.dtandroid.lplui.SharedUi
import app.dtandroid.lpl.SharedConflict
import app.dtandroid.lpl.SharedKey
import app.dtandroid.lpl.SharedKind
import app.dtandroid.lpl.SharedMeta
import app.dtandroid.lpl.SharedProgress
import app.dtandroid.lpl.SharedRow
import app.dtandroid.lpl.SharedView
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P6j items 1 and 2: the review sheet with 216 waiting updates from two devices (as in the owner's screenshot of
 * 30 Nov 2026): groups closed at first, one opened, the footer always visible; the progress while an update runs, in the
 * sheet and in the list's banner; in the three skins (phone). Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P6jSharedScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val t = 1_764_000_000.0

    private fun meta(id: Long, kind: SharedKind, name: String, device: String, deleted: Boolean = false) =
        SharedMeta(id, SharedKey(kind, if (kind == SharedKind.STYLE) "" else if (kind == SharedKind.LAYOUT) "modulegroups" else "exposure",
            if (kind == SharedKind.STYLE) 0 else 1, name), 2, id, "h$id", t - id * 600, "pc-$device", device, deleted, 900)

    /** 216 lines: 150 styles, 50 presets (2 in conflict), 10 layouts, 6 deleted elsewhere */
    private val rows: List<SharedRow> = buildList {
        for (i in 1..150) add(SharedRow(meta(i.toLong(), SharedKind.STYLE, "film | stock ${"%03d".format(i)}" + if (i % 7 == 0) " with a rather long name for a style" else "",
            if (i % 2 == 0) "Desktop" else "Laptop"), if (i % 3 == 0) SharedRow.Change.CHANGED else SharedRow.Change.NEW))
        for (i in 1..50) {
            val id = 1000L + i
            add(if (i <= 2) SharedRow(meta(id, SharedKind.PRESET, "exposure preset $i", "Desktop"), SharedRow.Change.CONFLICT, SharedConflict(id, t - 60, false))
                else SharedRow(meta(id, SharedKind.PRESET, "exposure preset $i", "Laptop"), SharedRow.Change.NEW))
        }
        for (i in 1..10) add(SharedRow(meta(2000L + i, SharedKind.LAYOUT, "layout $i", "Desktop"), SharedRow.Change.NEW))
        for (i in 1..6) add(SharedRow(meta(3000L + i, SharedKind.STYLE, "old style $i", "Desktop", deleted = true), SharedRow.Change.DELETED))
    }
    private val take = rows.filter { it.change == SharedRow.Change.NEW || it.change == SharedRow.Change.CHANGED }.map { it.meta.id }.toSet()

    private val skinState = mutableStateOf(Skin.DARKTABLE)
    private val contentState = mutableStateOf<(@Composable BoxScope.() -> Unit)?>(null)
    private var contentSet = false

    private fun skinned(skin: Skin, content: @Composable BoxScope.() -> Unit) {
        skinState.value = skin
        contentState.value = content
        if (!contentSet) {
            contentSet = true
            compose.setContent {
                val k by skinState
                val tokens = remember(k) { DtTokens.load(k) }
                DtTheme(tokens) { Box(Modifier.fillMaxSize().background(DtTheme.colors.bg)) { contentState.value?.invoke(this) } }
            }
        }
        compose.waitForIdle()
    }

    @Test fun compactSheetCollapsedThenExpanded() {
        assertEquals(216, rows.size)
        for (skin in Skin.entries) {
            var review by mutableStateOf(SharedUi.Review(rows, take))
            var updated = 0
            // a new sheet per skin (its open groups are its own state)
            skinned(skin) {
                androidx.compose.runtime.key(skin) {
                    SharedReviewSheet(review, { id -> review = review.copy(take = if (id in review.take) review.take - id else review.take + id) },
                        {}, {}, {}, { updated++ }, { review = SharedUi.toggleGroup(it, review) })
                }
            }
            // more than 20 lines: every group closed, with its count; the groups holding conflicts or deletions say so
            compose.onNodeWithContentDescription("group Styles").assertIsDisplayed()
            compose.onNodeWithText("150").assertExists()
            compose.onNodeWithText("2 need a choice").assertExists()
            compose.onNodeWithText("6 need a choice").assertExists()
            compose.onNodeWithContentDescription("shared film | stock 001", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Update ${take.size}").assertIsDisplayed()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-01-collapsed-${skin.key}.png").path)
            // the group tick: all styles off, then on again
            compose.onNodeWithContentDescription("choose all of Styles: all").performClick()
            compose.onNodeWithText("Update ${take.size - 150}").assertExists()
            compose.onNodeWithContentDescription("choose all of Styles: none").performClick()
            compose.onNodeWithText("Update ${take.size}").assertExists()
            // opened: compact lines; the footer stays on the screen
            compose.onNodeWithContentDescription("group Styles").performClick()
            compose.onNodeWithContentDescription("shared film | stock 001", substring = true).assertIsDisplayed()
            compose.onNodeWithContentDescription("shared film | stock 001", substring = true).performClick()
            compose.onNodeWithContentDescription("choose all of Styles: some").assertExists()
            compose.onNodeWithText("Update ${take.size - 1}").assertIsDisplayed()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-02-expanded-${skin.key}.png").path)
            compose.onNodeWithText("Update ${take.size - 1}").performClick()
            assertEquals(1, updated)
        }
    }

    @Test fun progressInTheSheetAndTheBanner() {
        val running = SharedProgress(36, 216, "film | stock 037")
        val waiting = SharedProgress(36, 216, waiting = true)
        for (skin in Skin.entries) {
            var hidden = 0
            skinned(skin) {
                androidx.compose.runtime.key(skin) {
                    SharedReviewSheet(SharedUi.Review(rows, take, busy = true, progress = running), {}, {}, {}, { hidden++ }, {})
                }
            }
            compose.onNodeWithText("Updating 37 of 216").assertIsDisplayed()
            compose.onNodeWithText("film | stock 037").assertIsDisplayed()
            compose.onNodeWithText("Updating…").assertIsDisplayed()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-04-progress-sheet-${skin.key}.png").path)
            compose.onNodeWithText("Hide").performClick()
            assertEquals(1, hidden)
            val view = SharedView(rows, t, active = true, progress = running)
            assertEquals("Updating styles, presets and layouts · 37 of 216", SharedUi.banner(view))
            skinned(skin) {
                // brief P8d item 1: the banner sits on the lighttable (the photo list is gone)
                app.dtandroid.darkroom.ui.LighttableScreen(
                    app.dtandroid.darkroom.ui.LighttableUi(lpl = app.dtandroid.darkroom.ui.LplLine("this phone is \"Phone\" · connected", null)),
                    app.dtandroid.darkroom.ui.LighttableActions(),
                    banner = { SharedBanner(SharedUi.banner(view)!!, {}, progress = running, onHide = { hidden++ }) },
                )
            }
            compose.onNodeWithContentDescription("shared update progress 36 of 216").assertExists()
            compose.onNodeWithContentDescription("Hide").performClick()
            assertEquals(2, hidden)
            assertEquals(null, SharedUi.banner(view.copy(hidden = true)))
            compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-05-progress-banner-${skin.key}.png").path)
        }
        val w = SharedView(rows, t, active = true, progress = waiting)
        assertEquals("Styles, presets and layouts: waiting for LightPhotoLibrary · 36 of 216 done", SharedUi.banner(w))
        skinned(Skin.DARKTABLE) { androidx.compose.runtime.key("waiting") { SharedReviewSheet(SharedUi.Review(rows, take, busy = true, progress = waiting), {}, {}, {}, {}, {}) } }
        compose.onNodeWithText("Waiting for LightPhotoLibrary · 36 of 216 done").assertIsDisplayed()
        compose.onNodeWithText("It goes on by itself when LightPhotoLibrary answers.").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-06-progress-waiting.png").path)
    }

    @Test fun fewLinesStartOpen() {
        val few = rows.take(5) + rows.last()
        skinned(Skin.DARKTABLE) { SharedReviewSheet(SharedUi.Review(few, setOf(1L)), {}, {}, {}, {}, {}) }
        compose.onNodeWithContentDescription("shared film | stock 001", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Decide ›").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p6j-03-few-open.png").path)
    }
}
