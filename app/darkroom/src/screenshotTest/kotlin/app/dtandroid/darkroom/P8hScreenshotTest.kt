// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.ArrivingTile
import app.dtandroid.darkroom.ui.DeleteLeft
import app.dtandroid.darkroom.ui.DeleteResult
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.LplOutgoing
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.LplStrip
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P8h: the LightPhotoLibrary module as the one place (incoming, outgoing, selected), the activity strip, the arrival
 * banner, tiles still arriving, the delete result, multi-select from the bar and the add-ons settings. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8hScreenshotTest : P8a2LighttableBase() {
    private val lpl = LplLine("this phone is \"Phone\" · connected · sync automatically", null, LplState.WAITING,
        incoming = LplIncoming(done = 3, total = 12, fraction = 0.3f, running = true, file = "DSCF0042.RAF",
            bytesDone = 12_300_000, bytesTotal = 25_100_000, etaSeconds = 95),
        outgoing = listOf(LplOutgoing("IMG_0007.CR2", "rendering preview", 0.5f)), notSynced = 2)

    private fun show(name: String, ui: LighttableUi, a: LighttableActions = LighttableActions()) {
        compose.setContent { DtTheme(DtTokens.load()) { LighttableScreen(ui, a) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test fun lplModuleIsTheOnePlace() {
        var stop = 0; var shown = 0; var synced: Int? = null
        show("phone-p8h-01-lpl-module", base.copy(leftOpen = true, leftModules = setOf(LeftModule.LPL), lpl = lpl,
            selection = setOf(rows.last().key)),
            LighttableActions(onLplStop = { stop++ }, onLplShowArrived = { shown++ }, onSyncPhotos = { synced = it.size }))
        compose.onNodeWithText("↓ 3 of 12 photos").assertExists()
        compose.onNodeWithText("DSCF0042.RAF · 12.3 / 25.1 MB · about 2 min left").assertExists()
        compose.onNodeWithText("IMG_0007.CR2 · rendering preview").assertExists()
        compose.onNodeWithText("2 edits not synced yet").assertExists()
        compose.onNodeWithText("add-on").assertExists()
        compose.onNodeWithText("stop all").performScrollTo().performClick()
        compose.onNodeWithText("show them").performScrollTo().performClick()
        compose.onNodeWithText("sync selected").performScrollTo().performClick()
        assertEquals(1, stop); assertEquals(1, shown); assertEquals(1, synced)
    }

    @Test fun rightPanelHasNoLplSection() {
        show("phone-p8h-02-right-panel", base.copy(rightOpen = true, lpl = lpl, selection = setOf(rows.last().key)))
        compose.onNodeWithContentDescription("module LightPhotoLibrary", substring = true).assertDoesNotExist()
    }

    @Test fun stripBannerAndArrivingTiles() {
        var strip = 0; var dismissed = 0
        show("phone-p8h-03-strip-banner-arriving", base.copy(lpl = lpl,
            lplStrip = LplStrip("↓ 3 of 12 from LPL · ↑ 1 edit sending", 0.3f),
            arrivedBanner = "3 photos arrived from LightPhotoLibrary · they aren't in the current collection",
            arriving = listOf(ArrivingTile("DSCF0042.RAF", 0.5f), ArrivingTile("8 more", null))),
            LighttableActions(onLplStrip = { strip++ }, onArrivedDismiss = { dismissed++ }))
        compose.onNodeWithContentDescription("LightPhotoLibrary activity").performClick()
        compose.onNodeWithText("not now").performClick()
        assertEquals(1, strip); assertEquals(1, dismissed)
    }

    @Test fun deleteResultOffersSyncFirstOrDeleteAnyway() {
        // brief P8i item 4: the result is a sheet now (P8iScreenshotTest has more); "delete anyway" asks once more
        var anyway = 0; var first = 0
        val left = listOf(DeleteLeft(rows[1], "edits not synced yet", unsynced = true), DeleteLeft(rows[2], "edits not synced yet", unsynced = true))
        show("phone-p8h-04-delete-result", base.copy(deleteResult = DeleteResult(5, left)),
            LighttableActions(onDeleteAnyway = { anyway++ }, onDeleteSyncFirst = { first++ }))
        compose.onNodeWithText("Deleted 5 photos. 2 were not deleted:").assertExists()
        compose.onNodeWithText("delete anyway").performClick()
        assertEquals(0, anyway)
        compose.onNodeWithText("delete anyway").performClick()
        compose.onNodeWithText("sync them first").performClick()
        assertEquals(1, anyway); assertEquals(1, first)
    }

    @Test fun selectFromTheBarAndMultiHeader() {
        var sel: Pair<Set<String>, Boolean>? = null
        show("phone-p8h-05-select-tab", base, LighttableActions(onSelect = { s, m -> sel = s to m }))
        compose.onNodeWithContentDescription("select photos").performClick()
        assertEquals(emptySet<String>() to true, sel)
    }

    @Test fun multiHeader() {
        var right: Boolean? = null; var deleted = 0
        show("phone-p8h-06-multi-header", base.copy(multiSelect = true, selection = setOf(rows[0].key, rows[2].key)),
            LighttableActions(onRight = { right = it }, onDelete = { deleted = it.size }))
        compose.onNodeWithText("2 selected").assertExists()
        compose.onAllNodesWithContentDescription("checked", useUnmergedTree = true).assertCountEquals(2)
        // brief P8j item 4: the action bar's "more" opens the actions panel; delete is in the action bar
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.onNodeWithText("actions on selection…").performClick()
        assertEquals(true, right)
        compose.onNodeWithText("delete…").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8h-06-multi-header-confirm.png").path)
        compose.onNodeWithText("delete").performClick()
        assertEquals(2, deleted)
    }

    @Test fun addonsSettings() {
        var bridge: Boolean? = null
        val ui = SettingsUi(prefs = AppPrefs(lplBridge = false))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(onLplBridge = { bridge = it }), initiallyOpen = setOf(SettingsGroup.ADDONS)) } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8h-07-settings-addons-off.png").path)
        compose.onNodeWithContentDescription("group LightPhotoLibrary", substring = true).assertDoesNotExist()
        compose.onNodeWithText("bridge settings…").assertDoesNotExist()
        compose.onNodeWithText("LightPhotoLibrary bridge").performClick()
        assertEquals(true, bridge)
    }

    @Test fun addonsSettingsOn() {
        val ui = SettingsUi(prefs = AppPrefs(lplBridge = true))
        compose.setContent { DtTheme(DtTokens.load()) { SettingsScreen(ui, SettingsActions(), initiallyOpen = setOf(SettingsGroup.ADDONS)) } }
        compose.onNodeWithText("bridge settings…").performScrollTo().performClick()
        compose.onNodeWithText("show LightPhotoLibrary progress in the lighttable").performScrollTo().assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8h-08-settings-addons-on.png").path)
    }
}
