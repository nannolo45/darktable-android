// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import app.dtandroid.darkroom.ui.DeleteLeft
import app.dtandroid.darkroom.ui.DeleteResult
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P8i: drag to select in the grid, the long-press setting, the "n selected" header's trash and ⋮, and the delete
 * result as a sheet. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8iScreenshotTest : P8a2LighttableBase() {
    private val ui = mutableStateOf(base)
    private val acts = mutableStateOf(LighttableActions())
    private var started = false

    /** the content is set once per test (Compose allows one setContent); a second show() swaps the state */
    private fun show(name: String, start: LighttableUi, a: LighttableActions = LighttableActions()) {
        ui.value = start; acts.value = a
        if (!started) {
            started = true
            compose.setContent { DtTheme(DtTokens.load()) { LighttableScreen(ui.value, acts.value) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private fun centre(r: DpRect, grid: DpRect) = with(compose.density) {
        Offset(((r.left + r.right) / 2 - grid.left).toPx(), ((r.top + r.bottom) / 2 - grid.top).toPx())
    }

    @Test fun dragSelectsARange() {
        var multi: Boolean? = null
        val a = LighttableActions(onSelect = { s, m -> ui.value = ui.value.copy(selection = s, multiSelect = m); multi = m })
        show("phone-p8i-01-grid", base, a)
        val grid = compose.onNodeWithContentDescription("lighttable grid").getBoundsInRoot()
        val p2 = compose.onNodeWithContentDescription("photo IMG_0002.CR2").getBoundsInRoot()
        val p7 = compose.onNodeWithContentDescription("photo IMG_0007.CR2").getBoundsInRoot()
        val p4 = compose.onNodeWithContentDescription("photo IMG_0004.CR2").getBoundsInRoot()
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(centre(p2, grid))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(centre(p4, grid))
            moveTo(centre(p7, grid))
        }
        compose.waitForIdle()
        assertEquals(setOf(2, 3, 4, 5, 6, 7).map { rows[it - 1].key }.toSet(), ui.value.selection)
        assertEquals(true, multi)
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-02-dragging.png").path)
        // dragging back shrinks the range; lifting keeps multi-select on
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput { moveTo(centre(p4, grid)); up() }
        compose.waitForIdle()
        assertEquals(setOf(2, 3, 4).map { rows[it - 1].key }.toSet(), ui.value.selection)
        compose.onNodeWithText("3 selected").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-03-after-drag.png").path)
        // a drag starting on a selected photo takes the range out
        val p3 = compose.onNodeWithContentDescription("photo IMG_0003.CR2", substring = true).getBoundsInRoot()
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(centre(p3, grid)); advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100); moveTo(centre(p4, grid)); up()
        }
        compose.waitForIdle()
        assertEquals(setOf(rows[1].key), ui.value.selection)
        // a tap toggles in multi-select
        compose.onNodeWithContentDescription("photo IMG_0005.CR2").performClick()
        compose.waitForIdle()
        assertEquals(setOf(rows[1].key, rows[4].key), ui.value.selection)
    }

    @Test fun aSwipeStillScrollsAndSelectsNothing() {
        var selected = 0
        show("phone-p8i-04-swipe", base, LighttableActions(onSelect = { _, _ -> selected++ }))
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(Offset(centerX, bottom - 10f)); moveBy(Offset(0f, -200f)); moveBy(Offset(0f, -200f)); up()
        }
        compose.waitForIdle()
        assertEquals(0, selected)
    }

    @Test fun longPressOpensTheActionsPanelWhenSetSo() {
        var right: Boolean? = null; var module: RightModule? = null; var sel: Set<String>? = null
        show("phone-p8i-05-long-press-actions", base.copy(longPress = LongPressAction.ACTIONS, rightModules = emptySet()),
            LighttableActions(onRight = { right = it }, onRightModule = { module = it }, onSelect = { s, _ -> sel = s }))
        compose.onNodeWithContentDescription("photo IMG_0003.CR2").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals(true, right); assertEquals(RightModule.ACTIONS, module); assertEquals(setOf(rows[2].key), sel)
    }

    @Test fun multiHeaderTrashAndMenu() {
        var right: Boolean? = null
        show("phone-p8i-06-multi-header", base.copy(multiSelect = true, selection = setOf(rows[0].key)), LighttableActions(onRight = { right = it }))
        compose.onNodeWithText("1 selected").assertExists()
        // brief P8j item 4: the action bar replaced the header's trash and ⋮
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-07-selection-menu.png").path)
        compose.onNodeWithText("close").performClick()
        compose.onNodeWithContentDescription("rating and tags of the selection").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("quick rating").assertExists()
        compose.onNodeWithText("select more").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-08-quick-from-menu.png").path)
        assertEquals(null, right)
    }

    @Test fun deleteResultSheet() {
        var anyway = 0; var first = 0; var kept = 0
        val left = listOf(DeleteLeft(rows[1], "edits not synced yet", unsynced = true), DeleteLeft(rows[15], "edits not synced yet", unsynced = true),
            DeleteLeft(rows[4], "open in the darkroom"))
        show("phone-p8i-09-delete-result", base.copy(deleteResult = DeleteResult(5, left)),
            LighttableActions(onDeleteAnyway = { anyway++ }, onDeleteSyncFirst = { first++ }, onDeleteResultDismiss = { kept++ }))
        compose.onNodeWithText("Deleted 5 photos. 3 were not deleted:").assertExists()
        compose.onNodeWithContentDescription("not deleted IMG_0005.CR2", substring = true).assertExists()
        compose.onNodeWithText("delete anyway").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-10-delete-anyway-confirm.png").path)
        assertEquals(0, anyway)
        compose.onNodeWithText("cancel").performClick()
        compose.onNodeWithText("sync them first").performClick()
        compose.onNodeWithText("keep them").performClick()
        assertEquals(0, anyway); assertEquals(1, first); assertEquals(1, kept)
    }

    @Test fun syncedAgainAndSnackbar() {
        var again = 0
        show("phone-p8i-11-synced-again", base.copy(deleteResult = DeleteResult(0, listOf(DeleteLeft(rows[1], "synced")), syncedAgain = true)),
            LighttableActions(onDeleteAgain = { again++ }))
        compose.onNodeWithText("1 photo synced. Delete it now?").assertExists()
        compose.onNodeWithText("delete it").performClick()
        assertEquals(1, again)
        var gone = 0
        show("phone-p8i-12-snackbar", base.copy(snackbar = "Deleted 5 photos"), LighttableActions(onSnackbarDone = { gone++ }))
        compose.onNodeWithText("Deleted 5 photos").assertExists()
        compose.onNodeWithText("undo").assertDoesNotExist()
        // owner (25 Dec 2026): what "copy" did is seen with the right drawer open
        show("phone-p8i-14-copied-over-drawer", base.copy(snackbar = "history of IMG_0002.JPG copied", rightOpen = true,
            selection = setOf(rows[1].key), rightModules = setOf(RightModule.HISTORY)))
        compose.onNodeWithText("history of IMG_0002.JPG copied").assertExists()
    }

    @Test fun longPressSetting() {
        var p = AppPrefs()
        val s = mutableStateOf(SettingsUi(prefs = p))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(s.value, SettingsActions(onPrefs = { f -> p = f(p); s.value = s.value.copy(prefs = p) }),
            // brief P11b: the long press moved to settings › gestures & touch
            initiallyOpen = setOf(app.dtandroid.darkroom.ui.SettingsGroup.GESTURES)) } }
        compose.waitForIdle()
        compose.onNodeWithText("long press on a photo", substring = true).performScrollTo()
        compose.onNodeWithText("select (drag to select more)", substring = true).assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8i-13-settings-long-press.png").path)
        compose.onNodeWithText("long press on a photo", substring = true).performClick()
        compose.onNodeWithText("quick sheet").performClick()
        assertEquals(LongPressAction.QUICK, p.longPress)
        assertTrue(s.value.prefs.longPress == LongPressAction.QUICK)
    }
}
