// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.simple.SimpleGroup
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.setupActionsOn
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

// Brief P13b-1: the module groups on the left or the right, wherever they sit beside the list.

private fun assertSide(what: String, element: Rect, root: Rect, right: Boolean) {
    // the strip and the rail are narrow columns: well inside the outer quarter of the screen
    if (right) assertTrue("$what $element is at the right edge of $root", element.left > root.left + root.width * 0.75f)
    else assertTrue("$what $element is at the left edge of $root", element.right < root.left + root.width * 0.25f)
}

/** The darktable and sumi themes' strip, and simplified mode's, on either side (phone). */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP13bStripSideScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun root() = compose.onRoot().fetchSemanticsNode().boundsInRoot

    /** the strip's item of the active modules: its column is the strip */
    private fun stripItem() = compose.onNodeWithContentDescription("active modules").fetchSemanticsNode().boundsInRoot

    private fun strip(skin: Skin) {
        val c = show(tokens = DtTokens.load(skin), group = null)
        // the default, and what an old settings file gives: the strip on the left, as before
        compose.runOnIdle { c.l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        settle(c)
        assertEquals(GroupsSide.LEFT, c.l1.prefs.value.groupsSide)
        assertSide("the strip", stripItem(), root(), right = false)
        capture("phone-${skin.key}-p13b-groups-strip-left")
        compose.runOnIdle { c.l1.update { it.copy(groupsSide = GroupsSide.RIGHT) } }
        settle(c)
        assertSide("the strip", stripItem(), root(), right = true)
        // it works there as it did: a tap opens the group
        compose.onNodeWithContentDescription("active modules").performClick()
        compose.waitForIdle()
        assertEquals(GroupTab.Active, c.state.value.group)
        settle(c)
        capture("phone-${skin.key}-p13b-groups-strip-right")
        // the tabs above the list do not move with the side
        compose.runOnIdle { c.l1.update { it.copy(groupsPlacement = GroupsPlacement.TABS) } }
        settle(c)
        val tab = stripItem()
        assertTrue("the tabs are a row above the list, whatever the side: $tab", tab.left < root().center.x)
    }

    @Test fun darktable() = strip(Skin.DARKTABLE)

    @Test fun sumi() = strip(Skin.SUMI)

    private fun simplified(skin: Skin) {
        val c = show(tokens = DtTokens.load(skin), group = null)
        compose.runOnIdle { c.chooseSimplified(); c.l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP, groupsSide = GroupsSide.RIGHT) } }
        settle(c)
        assertTrue(c.l1.prefs.value.simplified)
        val item = compose.onNodeWithContentDescription("group color mixer", substring = true)
        assertSide("simplified mode's strip", item.fetchSemanticsNode().boundsInRoot, root(), right = true)
        item.performClick()
        compose.waitForIdle()
        assertEquals(SimpleGroup.MIXER.ordinal, c.state.value.simpleGroup)
        settle(c)
        capture("phone-${skin.key}-p13b-simplified-strip-right")
        compose.runOnIdle { c.l1.update { it.copy(groupsSide = GroupsSide.LEFT) } }
        settle(c)
        assertSide("simplified mode's strip", compose.onNodeWithContentDescription("group color mixer", substring = true).fetchSemanticsNode().boundsInRoot, root(), right = false)
    }

    @Test fun simplifiedDarktable() = simplified(Skin.DARKTABLE)

    @Test fun simplifiedSumi() = simplified(Skin.SUMI)
}

/** Modern's and soft's rail on either side, and simplified mode's strip with the rail view (phone darkroom). */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP13bRailSideScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun root() = compose.onRoot().fetchSemanticsNode().boundsInRoot
    private fun railItem() = compose.onNodeWithContentDescription("rail active", substring = true).fetchSemanticsNode().boundsInRoot

    private fun rail(skin: Skin) {
        val c = show(tokens = DtTokens.load(skin), group = null)
        compose.runOnIdle { c.l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }
        settle(c)
        assertEquals(GroupsSide.LEFT, c.l1.prefs.value.groupsSide)
        assertSide("the rail", railItem(), root(), right = false)
        capture("phone-${skin.key}-p13b-groups-rail-left")
        compose.runOnIdle { c.l1.update { it.copy(groupsSide = GroupsSide.RIGHT) } }
        settle(c)
        assertSide("the rail", railItem(), root(), right = true)
        compose.onNodeWithContentDescription("rail active", substring = true).performClick()
        compose.waitForIdle()
        assertEquals(GroupTab.Active, c.state.value.group)
        settle(c)
        capture("phone-${skin.key}-p13b-groups-rail-right")
    }

    @Test fun modern() = rail(Skin.MODERN)

    @Test fun soft() = rail(Skin.SOFT)

    @Test fun simplifiedModernWithTheRailView() {
        val c = show(tokens = DtTokens.load(Skin.MODERN), group = null)
        compose.runOnIdle { c.chooseSimplified(); c.l1.update { it.copy(modulesView = L1ModulesView.RAIL, groupsSide = GroupsSide.RIGHT) } }
        settle(c)
        assertSide("simplified mode's strip", compose.onNodeWithContentDescription("group white balance", substring = true).fetchSemanticsNode().boundsInRoot, root(), right = true)
        capture("phone-modern-p13b-simplified-strip-right")
    }
}

/** The tablet layout: its module panel shows the groups beside the list in simplified mode only. */
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletP13bStripSideScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.TABLET

    @Test fun simplifiedStripOnEitherSideOfTheModulePanel() {
        val c = show(filmstrip = true, group = null)
        compose.runOnIdle { c.chooseSimplified(); c.l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        settle(c)
        fun item() = compose.onNodeWithContentDescription("group color mixer", substring = true).fetchSemanticsNode().boundsInRoot
        val left = item()
        compose.runOnIdle { c.l1.update { it.copy(groupsSide = GroupsSide.RIGHT) } }
        settle(c)
        val right = item()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("the strip moved from the panel's left edge $left to the screen's right edge $right", right.left > left.right && right.left > root.left + root.width * 0.9f)
        capture("tablet-darktable-p13b-simplified-strip-right")
    }
}

/** The setup's darkroom layout step with the side choice, and settings › look › module layout's row. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13bGroupsSideSetupTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private fun shot(name: String) = compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    private fun count(description: String) = compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private fun layoutStep(skin: Skin, beside: (L1Prefs) -> L1Prefs, option: String) {
        val l1 = L1Store()
        var ui by mutableStateOf(setupSample(skin).copy(step = SetupStep.LAYOUT))
        val a = setupActionsOn(AppSettings(null), l1, TutorialStore(null), SetupActions())
        compose.setContent {
            val p by l1.prefs.collectAsState()
            DtTheme(DtTokens.load(skin)) { SetupScreen(ui.copy(l1 = p), a) }
        }
        compose.waitForIdle()
        // groups above the list (or the list view): no side to choose
        assertEquals(0, count("module groups left"))
        assertEquals(0, count("module groups right"))
        // the strip (the rail) chosen on the page itself: the second choice appears, left chosen
        compose.onNodeWithContentDescription(option).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(beside(L1Prefs()), l1.prefs.value)
        compose.onNodeWithContentDescription("module groups left").assertExists()
        compose.onNodeWithContentDescription("module groups right").assertExists()
        compose.onNodeWithText("module groups side").assertExists()
        shot("phone-${skin.key}-p13b-setup-layout-side-left")
        compose.onNodeWithContentDescription("module groups right").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(GroupsSide.RIGHT, l1.prefs.value.groupsSide)
        shot("phone-${skin.key}-p13b-setup-layout-side-right")
        // the last page names the side with the layout
        ui = ui.copy(step = SetupStep.READY)
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("on the right", substring = true).fetchSemanticsNodes().isNotEmpty())
        shot("phone-${skin.key}-p13b-setup-ready-side-right")
    }

    @Test fun setupStripDarktable() = layoutStep(Skin.DARKTABLE, { it.copy(groupsPlacement = GroupsPlacement.STRIP) }, "module groups strip")

    @Test fun setupStripSumi() = layoutStep(Skin.SUMI, { it.copy(groupsPlacement = GroupsPlacement.STRIP) }, "module groups strip")

    @Test fun setupRailModern() = layoutStep(Skin.MODERN, { it.copy(modulesView = L1ModulesView.RAIL) }, "modules as rail")

    private val settingsUi = SettingsUi(appVersion = "0.9.0", engineVersion = "5.7.0", allFilesAccess = true, cacheBytes = 1L shl 20, copiedBytes = 0L)

    private fun settingsRow(skin: Skin, beside: L1Prefs) {
        val l1 = L1Store()
        val nav = SettingsNav(SettingsCategory.LOOK)
        compose.setContent {
            val p by l1.prefs.collectAsState()
            DtTheme(DtTokens.load(skin)) { SettingsScreen(settingsUi.copy(prefs = AppPrefs(skin = skin), l1 = p), SettingsActions(onL1 = { l1.update(it) }), nav = nav) }
        }
        compose.waitForIdle()
        // groups as tabs (the list view): the row is not there
        assertEquals(0, compose.onAllNodesWithText("module groups side").fetchSemanticsNodes().size)
        compose.runOnIdle { l1.update { beside } }
        compose.waitForIdle()
        compose.onNodeWithText("module groups side").performScrollTo()
        shot("phone-${skin.key}-p13b-settings-groups-side")
        compose.onNodeWithText("module groups side").performClick()
        compose.waitForIdle()
        shot("phone-${skin.key}-p13b-settings-groups-side-list")
        compose.onNodeWithText("right").performClick()
        compose.waitForIdle()
        assertEquals(beside.copy(groupsSide = GroupsSide.RIGHT), l1.prefs.value)
    }

    @Test fun settingsRowWithTheStripDarktable() = settingsRow(Skin.DARKTABLE, L1Prefs(groupsPlacement = GroupsPlacement.STRIP))

    @Test fun settingsRowWithTheRailModern() = settingsRow(Skin.MODERN, L1Prefs(modulesView = L1ModulesView.RAIL))

    @Test fun theSearchFindsTheRowOnlyWhileItShows() {
        val l1 = L1Store()
        val nav = SettingsNav()
        nav.query = "groups side"
        compose.setContent {
            val p by l1.prefs.collectAsState()
            DtTheme(DtTokens.load()) { SettingsScreen(settingsUi.copy(l1 = p), SettingsActions(), nav = nav) }
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("module groups side").fetchSemanticsNodes().size)
        compose.runOnIdle { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }
        compose.waitForIdle()
        compose.onNodeWithText("module groups side").assertExists()
        shot("phone-darktable-p13b-settings-search-groups-side")
        compose.onNodeWithText("module groups side").performClick()
        compose.waitForIdle()
        assertEquals(SettingsCategory.LOOK, nav.page)
    }
}

/** Italian on a narrow phone: the new rows of the setup and of settings are not cut off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13bGroupsSideItalianTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun setup(skin: Skin, l1: L1Prefs) {
        Dt10n.use("it")
        var ui by mutableStateOf(setupSample(skin).copy(step = SetupStep.LAYOUT, l1 = l1.copy(groupsSide = GroupsSide.RIGHT)))
        compose.setContent { DtTheme(DtTokens.load(skin)) { SetupScreen(ui, SetupActions()) } }
        compose.waitForIdle()
        compose.onNodeWithText("lato dei gruppi di moduli").assertExists()
        compose.onNodeWithText("a destra").assertExists()
        val name = "phone-it-${skin.key}-p13b-setup-layout-side"
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
        compose.assertNoCutOff(outDir, name)
        ui = ui.copy(step = SetupStep.READY)
        compose.waitForIdle()
        compose.assertNoCutOff(outDir, "phone-it-${skin.key}-p13b-setup-ready-side")
    }

    @Test fun setupStripDarktable() = setup(Skin.DARKTABLE, L1Prefs(groupsPlacement = GroupsPlacement.STRIP))

    @Test fun setupRailModern() = setup(Skin.MODERN, L1Prefs(modulesView = L1ModulesView.RAIL))

    /** the new row's texts that are cut off on settings › look, of all the cut-off texts of the page (written to the overflow file) */
    private fun settings(skin: Skin, l1: L1Prefs): Pair<List<String>, List<String>> {
        Dt10n.use("it")
        val ui = SettingsUi(appVersion = "0.9.0", engineVersion = "5.7.0", allFilesAccess = true, cacheBytes = 1L shl 20, copiedBytes = 0L,
            prefs = AppPrefs(skin = skin), l1 = l1.copy(groupsSide = GroupsSide.RIGHT))
        compose.setContent { DtTheme(DtTokens.load(skin)) { SettingsScreen(ui, SettingsActions(), nav = SettingsNav(SettingsCategory.LOOK)) } }
        compose.waitForIdle()
        compose.onNodeWithText("lato dei gruppi di moduli").performScrollTo()
        compose.onNodeWithText("destra").assertExists()
        val name = "phone-it-${skin.key}-p13b-settings-groups-side"
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
        compose.waitForIdle()
        val cut = compose.cutOffTexts()
        File(outDir, "it-overflow-$name.txt").writeText(cut.joinToString("\n", postfix = "\n"))
        return cut.filter { it == "lato dei gruppi di moduli" || it == "destra" || it == "sinistra" } to cut
    }

    @Test fun settingsStripDarktable() {
        val (row, page) = settings(Skin.DARKTABLE, L1Prefs(groupsPlacement = GroupsPlacement.STRIP))
        assertTrue("cut-off text in Italian on the new row: $row", row.isEmpty())
        // this page had no cut-off text before the row and has none with it
        assertTrue("cut-off text in Italian on settings › look: $page", page.isEmpty())
    }

    /**
     * Modern's page is checked for the new row only: its bottom bar editor, which is not part of this brief, cuts three
     * of its own Italian texts at 360 dp (listed in `it-overflow-phone-it-modern-p13b-settings-groups-side.txt` and in
     * the pull request as an open question).
     */
    @Test fun settingsRailModern() {
        val (row, _) = settings(Skin.MODERN, L1Prefs(modulesView = L1ModulesView.RAIL))
        assertTrue("cut-off text in Italian on the new row: $row", row.isEmpty())
    }
}

/** The darkroom tour's groups stop follows the strip and the rail to the right; its card stays clear of them. */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13bGroupsSideTourTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.PHONE

    private fun stop(skin: Skin, id: String, name: String, right: Boolean, setup: DarkroomController.() -> Unit) {
        val state = tour(skin) { setup(); l1.update { it.copy(groupsSide = if (right) GroupsSide.RIGHT else GroupsSide.LEFT) } }
        // on to the stop; goTo checks that the card is on the screen and does not cover the element
        goTo(state, id)
        val h = probe.highlight() ?: error("$id: nothing is highlighted")
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$id: the highlight $h is a column", h.height > h.width)
        if (right) assertTrue("$id: the highlight $h is at the right of $root", h.left > root.center.x)
        else assertTrue("$id: the highlight $h is at the left of $root", h.right < root.center.x)
        probe.shot("phone-${skin.key}-p13b-tour-$name")
    }

    @Test fun stripRightDarktable() = stop(Skin.DARKTABLE, "dr.groups", "groups-strip-right", true) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }

    @Test fun stripRightSumi() = stop(Skin.SUMI, "dr.groups", "groups-strip-right", true) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }

    @Test fun stripLeftDarktable() = stop(Skin.DARKTABLE, "dr.groups", "groups-strip-left", false) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) } }

    @Test fun railRightModern() = stop(Skin.MODERN, "dr.sections", "groups-rail-right", true) { l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }

    @Test fun railLeftModern() = stop(Skin.MODERN, "dr.sections", "groups-rail-left", false) { l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }

    @Test fun simplifiedStripRightDarktable() = stop(Skin.DARKTABLE, "dr.simple.groups", "simplified-strip-right", true) {
        chooseSimplified(); l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP) }
    }

    /** the whole tour with the strip on the right, every stop's card checked (as `panelsStrip` checks it on the left) */
    @Test fun wholeTourStripRight() {
        val state = tour(Skin.SUMI) { l1.update { it.copy(groupsPlacement = GroupsPlacement.STRIP, groupsSide = GroupsSide.RIGHT) } }
        assertEquals(expected(), walk(state))
    }

    @Test fun wholeTourRailRight() {
        val state = tour(Skin.SOFT) { l1.update { it.copy(modulesView = L1ModulesView.RAIL, groupsSide = GroupsSide.RIGHT) } }
        assertEquals(expected(), walk(state))
    }
}
