// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
import app.dtandroid.library.Filters
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.library.folderTree
import app.dtandroid.schema.Control
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.ChoiceState
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.choiceOf
import app.dtandroid.darkroom.ui.fullName
import app.dtandroid.darkroom.ui.filterWords
import app.dtandroid.darkroom.ui.listedMask
import app.dtandroid.ui.theme.ThemeMode

/**
 * Brief P8d on the phone: the lighttable as the start screen with the new toolbar (both skins, dark and light), the
 * selection rim and "n selected" header, both drawers with a single and a mixed selection, styles grouped by folder,
 * the list view and the filter sheet. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8dLighttableScreenshotTest : P8a2LighttableBase() {
    // the test rule takes one setContent per test: tokens, content and actions are states it shows
    private val tokensState = mutableStateOf(DtTokens.load())
    private val uiState = mutableStateOf(LighttableUi())
    private val actionsState = mutableStateOf(LighttableActions())
    private var started = false

    private fun snap(tokens: DtTokens, name: String, ui: LighttableUi, actions: LighttableActions = LighttableActions()) {
        tokensState.value = tokens; uiState.value = ui; actionsState.value = actions
        if (!started) {
            started = true
            compose.setContent {
                DtTheme(tokensState.value) {
                    LighttableScreen(uiState.value, actionsState.value) { r, m -> Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack)) }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    private val lpl = LplLine("this phone is \"Phone\" · connected · 1 photo waiting to sync", HostAction("sync now") {})

    @Test fun startScreenBothSkinsBothModes() {
        for (skin in Skin.entries) for (light in listOf(false, true)) {
            snap(DtTokens.load(skin, light), "phone-p8d-01-lighttable-${skin.key}-${if (light) "light" else "dark"}", base.copy(lpl = lpl))
            compose.onNodeWithContentDescription("filter all + rejected").assertExists()
            compose.onNodeWithContentDescription("sort", substring = true).assertExists()
            compose.onNodeWithContentDescription("show as list").assertExists()
            compose.onNodeWithContentDescription("columns 4").assertExists()
            compose.onNodeWithContentDescription("not synced yet IMG_0015.CR2").assertExists()
        }
        assertEquals("★3+ · red, blue", filterWords(Filters(RatingFilter.AtLeast(3), labels = 0b1001)))
        assertEquals("all", filterWords(Filters()))
    }

    @Test fun selectionRimHeaderAndHint() {
        var selection = setOf(rows[0].key, rows[3].key, rows[4].key)
        val a = LighttableActions(onSelection = { selection = it })
        snap(DtTokens.load(Skin.MODERN), "phone-p8d-02-selection-modern", base.copy(selection = selection), a)
        compose.onNodeWithText("3 selected").assertExists()
        // brief P8j item 4: select all is in the action bar's "more"; ✕ ("done") in the header ends multi-select
        compose.onNodeWithContentDescription("more actions on the selection").performClick()
        compose.onNodeWithText("select all").performClick()
        assertEquals(rows.map { it.key }.toSet(), selection)
        compose.onNodeWithContentDescription("done").performClick()
        assertEquals(emptySet<String>(), selection)
        snap(DtTokens.load(), "phone-p8d-03-selection-hint-darktable", base.copy(selection = setOf(rows[1].key), multiSelect = true, selectHint = true))
        compose.onNodeWithContentDescription("selection hint").assertExists()
    }

    @Test fun drawersSingleAndMixed() {
        val styles = listOf("_l10n_darktable|_l10n_camera styles|Canon|EOS R6", "_l10n_darktable|_l10n_camera styles|Canon|EOS 40D",
            "_l10n_darktable|_l10n_basic|contrast", "film|warm", "bw")
        for (skin in Skin.entries) {
            snap(DtTokens.load(skin), "phone-p8d-04-left-${skin.key}", base.copy(leftOpen = true, lpl = lpl))
            compose.onNodeWithText("copy & import…").assertExists()
            compose.onNodeWithContentDescription("LightPhotoLibrary status").assertExists()
            // one photo: its rating and labels are on
            snap(DtTokens.load(skin), "phone-p8d-05-right-single-${skin.key}", base.copy(rightOpen = true, selection = setOf(rows[2].key)))
            // brief P8g: rating and labels are in the "metadata" tab of "actions on selection"
            compose.onNodeWithText("metadata").performClick()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p8d-05-right-single-${skin.key}-metadata.png").path)
            compose.onNodeWithContentDescription("rate ${rows[2].rating}").assertExists()
            // two photos with different ratings and labels: mixed
            val sel = setOf(rows[1].key, rows[2].key)
            snap(DtTokens.load(skin), "phone-p8d-06-right-mixed-${skin.key}", base.copy(rightOpen = true, selection = sel))
            snap(DtTokens.load(skin), "phone-p8d-07-right-styles-${skin.key}",
                base.copy(rightOpen = true, selection = sel, rightModules = setOf(RightModule.STYLES), styles = styles))
            compose.onNodeWithContentDescription("style folder darktable closed").assertExists()
            compose.onNodeWithContentDescription("style folder film closed").assertExists()
            compose.onNodeWithText("EOS R6").assertDoesNotExist()
        }
        compose.onNodeWithContentDescription("style folder darktable closed").performScrollTo().performClick()
        compose.onNodeWithContentDescription("style folder camera styles closed").performScrollTo().performClick()
        compose.onNodeWithContentDescription("style folder Canon closed").performScrollTo().performClick()
        compose.onNodeWithText("EOS R6").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8d-07b-right-styles-open.png").path)
        val two = listOf(rows[1], rows[2])
        assertEquals(ChoiceState.MIXED, choiceOf(two) { it.rating == rows[1].rating })
        assertEquals(ChoiceState.ON, choiceOf(listOf(rows[2])) { it.rating == rows[2].rating })
        assertEquals(ChoiceState.OFF, choiceOf(two) { it.rating == 9 })
    }

    /** P12: the styles panel: search line, folders as cards before the loose styles, list / grid switch. */
    @Test fun stylesSearchFoldersAndGrid() {
        val styles = listOf("_l10n_darktable|_l10n_camera styles|Canon|EOS R6", "_l10n_darktable|_l10n_basic|contrast",
            "_l10n_darktable|_l10n_basic|vivid", "film|warm", "film|cold", "AgX OFF", "Exp +2", "Frame", "bw")
        var applied: String? = null
        val sel = setOf(rows[1].key, rows[2].key)
        snap(DtTokens.load(), "phone-p12-styles-01-list", base.copy(rightOpen = true, selection = sel, rightModules = setOf(RightModule.STYLES),
            styles = styles), LighttableActions(onApplyStyle = { _, n -> applied = n }))
        compose.onNodeWithText("folders · 2").assertExists()
        compose.onNodeWithText("styles · 4").assertExists()
        compose.onNodeWithContentDescription("style folder film closed").performScrollTo().performClick()
        compose.onNodeWithContentDescription("apply style film|warm").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p12-styles-02-folder-open.png").path)
        // grid: the same styles as tiles, still applied by a tap
        compose.onNodeWithContentDescription("styles as grid").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p12-styles-03-grid.png").path)
        compose.onNodeWithContentDescription("apply style Frame").performScrollTo().performClick()
        assertEquals("Frame", applied)
        // search: matches inside folders open them; others are hidden
        compose.onNodeWithContentDescription("search styles").performScrollTo().performTextInput("vivid")
        compose.waitForIdle()
        compose.onNodeWithContentDescription("apply style _l10n_darktable|_l10n_basic|vivid").assertExists()
        compose.onNodeWithContentDescription("apply style Frame").assertDoesNotExist()
        compose.onNodeWithContentDescription("style folder film closed").assertDoesNotExist()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p12-styles-04-search.png").path)
        compose.onNodeWithContentDescription("clear search").performClick()
        compose.onNodeWithContentDescription("search styles").performTextInput("zzz")
        compose.onNodeWithText("no style matches").assertExists()
    }

    @Test fun listViewAndFilterSheet() {
        var filters: Filters? = null
        var list: Boolean? = null
        val a = LighttableActions(onFilters = { filters = it }, onListView = { list = it })
        // brief P8f item 1: the colour labels are a rule of their own (here with no label chosen yet)
        val withLabels = Filters(listOf(FilterRule(FilterProp.RATING), FilterRule(FilterProp.COLOR_LABEL)))
        // P9g: no selection here (a selected photo replaces the tab bar with the selection's action bar)
        snap(DtTokens.load(Skin.MODERN), "phone-p8d-08-list-modern", base.copy(listView = true, selection = emptySet(), filters = withLabels), a)
        compose.onNodeWithContentDescription("lighttable list").assertExists()
        compose.onNodeWithContentDescription("columns 4").assertDoesNotExist()
        compose.onNodeWithContentDescription("show as grid").performClick()
        assertEquals(false, list)
        compose.onNodeWithContentDescription("filter all + rejected").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8d-09-filter-sheet-modern.png").path)
        compose.onNodeWithContentDescription("label filter blue").performClick()
        assertEquals(0b1000, filters!!.labels)
    }

    @Test fun settingsThemeAndTabs() {
        val tok = mutableStateOf(DtTokens.load())
        val prefs = mutableStateOf(app.dtandroid.darkroom.AppPrefs())
        var theme: ThemeMode? = null
        compose.setContent { DtTheme(tok.value) { SettingsScreen(SettingsUi(prefs = prefs.value), SettingsActions(onPrefs = { f -> theme = f(prefs.value).theme }),
            initiallyOpen = setOf(app.dtandroid.darkroom.ui.SettingsGroup.INTERFACE)) } }
        // owner, 13 Dec 2026: "original darktable" has desktop's themes instead of dark / light / follow system
        // (TlThemeOriginalScreenshotTest checks its settings page)
        for (skin in Skin.entries.filter { !it.desktopThemes }) for (light in listOf(false, true)) {
            tok.value = DtTokens.load(skin, light)
            prefs.value = app.dtandroid.darkroom.AppPrefs(skin = skin, theme = if (light) ThemeMode.LIGHT else ThemeMode.DARK)
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p8d-10-settings-${skin.key}-${if (light) "light" else "dark"}.png").path)
            compose.onNodeWithContentDescription("theme follow system").performScrollTo().performClick()
            assertEquals(ThemeMode.SYSTEM, theme)
        }
    }
}

/**
 * Brief P8d items 6 and 7 on the phone (stand-in engine): a module row's power tap switches without opening, the mask
 * circle shows the mask, and the masks tab as a list (empty, two masks) with a mask's detail.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P8dDarkroomScreenshotTest : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    @Test fun powerTapTogglesAndDoesNotOpen() {
        val c = show(tokens = l1, group = null)
        compose.runOnIdle { c.l1.update { it.copy(modulesView = L1ModulesView.RAIL) } }
        compose.waitForIdle()
        val m = c.visibleModules(c.state.value).first { it.canSwitch }
        val name = if (m.instanceName.isEmpty() || m.instanceName.startsWith("_builtin_")) m.name else fullName(m)
        compose.onNodeWithContentDescription((if (m.enabled) "turn off " else "turn on ") + name).performClick()
        waitUntil("${m.name} switched") { c.state.value.modules.first { it.key == m.key }.enabled != m.enabled }
        assertNull("a tap on power does not open the module", c.state.value.forceShow)
        settle(c)
        capture("phone-p8d-11-modules-power-tap")
    }

    @Test fun masksListEmptyTwoAndDetail() {
        val c = show(tokens = DtTokens.load()) { setView(BottomView.MASKS) }
        compose.onNodeWithText("no masks in this edit yet").assertExists()
        compose.onNodeWithContentDescription("new mask").assertExists()
        settle(c)
        capture("phone-p8d-12-masks-empty")
        val other = c.masks.blendingModules().first { it.key != exposure }.key
        kotlinx.coroutines.runBlocking {
            c.masks.newMask(exposure, ShapeType.CIRCLE)
            c.masks.touchDown(0.35, 0.45); c.masks.touchUp()
            c.masks.finishDraw()
            c.masks.newMask(other, null)
        }
        waitUntil("two masks") { c.state.value.modules.count { it.supportsBlending && listedMask(c.state.value.maskModes[it.key]) } == 2 }
        compose.runOnIdle { c.masks.deselect() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("mask of exposure").assertExists()
        compose.onNodeWithContentDescription("mask of ${fullName(c.state.value.modules.first { it.key == other })}").assertExists()
        settle(c)
        capture("phone-p8d-13-masks-two")
        // the eye shows exposure's mask on the photo
        compose.onNodeWithContentDescription("display mask of exposure").performClick()
        waitUntil("mask shown") { c.state.value.showMask == exposure }
        compose.onNodeWithContentDescription("display mask of exposure").performClick()
        waitUntil("mask hidden") { c.state.value.showMask == null }
        // owner, 14 Dec 2026: a tap opens the row (its shapes and "edit mask"); "edit mask" opens the detail
        compose.onNodeWithContentDescription("mask of exposure").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("mask of exposure, open").assertExists()
        compose.onNodeWithText("edit mask").performClick()
        waitUntil("detail") { c.masks.state.value.key == exposure }
        compose.onNodeWithContentDescription("back to the masks").assertExists()
        settle(c)
        capture("phone-p8d-14-masks-detail")
        compose.onNodeWithContentDescription("back to the masks").performClick()
        waitUntil("list again") { c.masks.state.value.key == null }
    }

    @Test fun maskIconOpensThenShows() {
        val c = show(tokens = DtTokens.load()) {
            setView(BottomView.MASKS)
            masks.newMask(exposure, ShapeType.CIRCLE)
            masks.touchDown(0.4, 0.4); masks.touchUp()
            masks.finishDraw()
            setView(BottomView.MODULES)
        }
        waitUntil("drawn") { listedMask(c.state.value.maskModes[exposure]) }
        // not the focused module: the masks tab opens on it
        compose.runOnIdle { c.showModule(null); c.maskIconTap(exposure) }
        waitUntil("masks tab on exposure") { c.masks.state.value.key == exposure && c.state.value.view == BottomView.MASKS }
        // the focused module: the mask display switches
        compose.runOnIdle { c.setView(BottomView.MODULES); c.showModule(exposure) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("display mask of exposure", substring = true).performClick()
        waitUntil("mask shown") { c.state.value.showMask == exposure }
        settle(c)
        capture("phone-p8d-15-mask-icon-shown")
    }
}
