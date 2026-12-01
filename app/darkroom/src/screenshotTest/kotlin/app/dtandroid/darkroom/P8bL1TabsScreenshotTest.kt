// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.schema.Control
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P8b item 2 on the phone (l1, stand-in engine): the history tab (steps, by module, the scrubber), "more" as
 * grid and as list with a page opened from it, a tab chosen in the settings showing on the bar and leaving "more".
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP8bTabsScreenshots : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    /** exposure, a module switched on, exposure again: three steps, two of them exposure's */
    private fun edited(): DarkroomController = show(tokens = l1, group = null) {
        val e = TestSetup.schema.modules.getValue("exposure").allControls().filterIsInstance<Control.Slider>().first { it.label == "exposure" }
        setSlider(exposure, e.binding, 0.8, false)
        val off = state.value.modules.first { it.canSwitch && !it.enabled && !it.hidden && schema.modules[it.op]?.hasPanel != false }
        setEnabled(off.key, true)
        setSlider(exposure, e.binding, 1.4, false)
    }

    private fun tap(desc: String) {
        // entries in a scrolling list are brought into view first; tabs and rows outside one are tapped as they are
        compose.onNodeWithContentDescription(desc).let { n -> runCatching { n.performScrollTo() }; n.performClick() }
        compose.waitForIdle()
    }

    @Test
    fun historyTab() {
        val c = edited()
        val n = c.state.value.history.items.size
        assertTrue("three steps or more: $n", n >= 3)
        tap("tool history")
        assertEquals(BottomView.HISTORY, c.state.value.view)
        compose.onNodeWithText("take snapshot").assertExists()
        compose.onNodeWithContentDescription("history scrubber").assertExists()
        compose.onNodeWithContentDescription("history 0 original").assertExists()
        settle(c)
        capture("phone-l1-p8b-10-history-steps")
        compose.onNodeWithText("by module").performClick()
        compose.waitForIdle()
        val rows = L1HistoryFold.byModule(c.state.value.history.items.map { L1Step(it.op, it.priority, it.name, it.enabled) })
        assertTrue("exposure folded", rows.any { it.op == "exposure" && it.count >= 2 })
        compose.onNode(hasText("×", substring = true)).assertExists()
        settle(c)
        capture("phone-l1-p8b-11-history-by-module")
        // the scrubber: to step 1 and back to the end; navigation only, the steps stay
        compose.onNodeWithContentDescription("history scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        waitUntil("at step 1") { c.state.value.history.end == 1 }
        assertEquals(n, c.state.value.history.items.size)
        compose.onNodeWithContentDescription("history scrubber").performSemanticsAction(SemanticsActions.SetProgress) { it(n.toFloat()) }
        waitUntil("at the end") { c.state.value.history.end == n }
        assertEquals(n, c.state.value.history.items.size)
    }

    @Test
    fun moreGridAndList() {
        val c = show(tokens = l1)
        tap("tool more")
        assertEquals(L1Tab.MORE, L1TabNow.tab(c))
        // the items on the bar are not in "more"
        compose.onNodeWithContentDescription("more snapshots").assertExists()
        compose.onNodeWithContentDescription("more history").assertDoesNotExist()
        compose.onNodeWithContentDescription("more styles").assertDoesNotExist()
        compose.onNodeWithContentDescription("more module layout · ${c.state.value.layoutName}").assertExists()
        settle(c)
        capture("phone-l1-p8b-12-more-grid")
        compose.runOnIdle { c.l1.update { it.copy(moreAsList = true) } }
        settle(c)
        compose.onNodeWithContentDescription("more snapshots").assertExists()
        capture("phone-l1-p8b-13-more-list")
        // a page of "more": "‹ more" leads back
        // brief P8b section 5: image information moved to the file menu; "more › settings" is a page of "more"
        compose.onNodeWithContentDescription("more image information").assertDoesNotExist()
        tap("more settings")
        compose.onNodeWithContentDescription("back to more").assertExists()
        compose.onNodeWithText("labels under icons").assertExists()
        assertEquals(L1Tab.MORE, L1TabNow.tab(c))
        tap("back to more")
        compose.onNodeWithContentDescription("back to more").assertDoesNotExist()
        compose.onNodeWithContentDescription("more snapshots").assertExists()
        // snapshots from "more": its page, with the full list
        tap("more snapshots")
        compose.onNodeWithText("take snapshot").assertExists()
        compose.onNodeWithContentDescription("back to more").assertExists()
    }

    @Test
    fun snapshotsPutOnTheBar() {
        val c = show(tokens = l1)
        compose.runOnIdle { c.l1.update { it.copy(bar = L1BarEdit.add(L1BarEdit.remove(it.bar, L1Tab.MASKS), L1Tab.SNAPSHOTS)) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("tool masks").assertDoesNotExist()
        tap("tool snapshots")
        assertEquals(L1Tab.SNAPSHOTS, L1TabNow.tab(c))
        compose.onNodeWithText("take snapshot").assertExists()
        compose.onNodeWithContentDescription("back to more").assertDoesNotExist()
        tap("tool more")
        compose.onNodeWithContentDescription("more snapshots").assertDoesNotExist()
        compose.onNodeWithContentDescription("more masks").assertExists()
        settle(c)
        capture("phone-l1-p8b-14-bar-with-snapshots")
        // labels only under the chosen tab
        compose.runOnIdle { c.l1.update { it.copy(labels = L1Labels.SELECTED) } }
        settle(c)
        capture("phone-l1-p8b-15-labels-selected")
    }
}

/** the bar's chosen tab now */
private object L1TabNow {
    fun tab(c: DarkroomController): L1Tab = app.dtandroid.darkroom.ui.l1.L1Model.selectedTab(c.state.value, c.l1.page.value, c.l1.prefs.value.bar)
}

/** Brief P8b item 2: settings › interface › "darkroom bottom bar" with the modern skin. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8bBarSettingsScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    @Test
    fun bottomBarPage() {
        val store = L1Store()
        var prefs by mutableStateOf(store.prefs.value)
        val actions = SettingsActions(onL1 = { change -> store.update(change); prefs = store.prefs.value })
        compose.setContent {
            DtTheme(DtTokens.load(Skin.MODERN)) {
                SettingsScreen(SettingsUi(prefs = AppPrefs(skin = Skin.MODERN), l1 = prefs), actions, initiallyOpen = setOf(SettingsGroup.INTERFACE))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("bar preview: styles, modules, masks, history, more").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-l1-p8b-16-settings-bar.png").path)
        // remove masks, add snapshots, move it up: the preview follows
        compose.onNodeWithContentDescription("remove masks from the bar").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("add snapshots to the bar").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("move snapshots up").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf(L1Tab.STYLES, L1Tab.MODULES, L1Tab.SNAPSHOTS, L1Tab.HISTORY, L1Tab.MORE), store.prefs.value.bar)
        compose.onNode(hasContentDescription("bar preview: styles, modules, snapshots, history, more")).assertExists()
        // the bar is full: nothing to add
        compose.onNodeWithText("The bar is full: remove a tab to add another.").assertExists()
        compose.onNodeWithText("remembered per tab").performScrollTo().performClick()
        // brief P8d item 9: "list" is also a modules and styles view now; the first is "more" as list
        compose.onAllNodesWithText("list")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(store.prefs.value.stopPerTab)
        assertTrue(store.prefs.value.moreAsList)
        compose.onRoot().captureRoboImage(File(outDir, "phone-l1-p8b-17-settings-bar-changed.png").path)
    }
}
