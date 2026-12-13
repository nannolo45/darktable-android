// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.filterShort
import app.dtandroid.darkroom.ui.filterWords
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
import app.dtandroid.library.Filters
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RuleMode
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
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
 * Brief P8f at 360 and 411 dp: the filter sheet with three rules (fits without scrolling), the collections module with its
 * property menu open, the left drawer's sections, the long-press sheet, the grid / list control. Example data only.
 */
abstract class P8fBase(private val widthDp: Int) : P8a2LighttableBase() {
    // one setContent per test: tokens, content and actions are states it shows (as P8eBase)
    private val tokensState = mutableStateOf(DtTokens.load())
    private val uiState = mutableStateOf(LighttableUi())
    private val actionsState = mutableStateOf(LighttableActions())
    private var started = false

    protected fun snap(name: String, ui: LighttableUi, actions: LighttableActions = LighttableActions(), tokens: DtTokens = DtTokens.load()) {
        tokensState.value = tokens; uiState.value = ui; actionsState.value = actions
        if (!started) {
            started = true
            compose.setContent {
                DtTheme(tokensState.value) {
                    LighttableScreen(uiState.value, actionsState.value) { r, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    /**
     * the drawers and sheets merge their content into one node (they are clickable): a part's own bounds are in the unmerged
     * tree
     */
    private fun bounds(description: String, unmerged: Boolean = false) =
        compose.onNodeWithContentDescription(description, substring = true, useUnmergedTree = unmerged).getBoundsInRoot()

    /** the bar's tabs left to right inside the screen (brief P8g: layout, filter, sort, n / row) */
    private fun assertBarFits(list: Boolean) {
        val root = compose.onRoot().getBoundsInRoot()
        assertEquals(widthDp.toFloat(), (root.right - root.left).value, 1f)
        val parts = listOf(if (list) "show as grid" else "show as list", "filter ", "sort ", if (list) "per row" else "columns ")
        val boxes = parts.map { bounds(it) }
        for ((p, b) in parts.zip(boxes)) assertTrue("$p inside the screen: $b", b.left >= root.left && b.right <= root.right)
        for (i in 1 until boxes.size) assertTrue("${parts[i - 1]} before ${parts[i]}", boxes[i - 1].right <= boxes[i].left)
    }
    private val threeRules = Filters(listOf(
        FilterRule(FilterProp.RATING, min = 2, max = 5),
        FilterRule(FilterProp.COLOR_LABEL, labels = 0b101, allLabels = true),
        FilterRule(FilterProp.FILE_TYPE, value = FilterRule.FILE_RAW),
    ))
    private val lpl = LplLine("this phone is \"Phone\" · connected · 1 photo waiting to sync", HostAction("sync now") {})
    private val values = mapOf(
        CollectionKind.CAMERA to listOf("Canon EOS 40D" to 14, "Fuji X-T3" to 2),
        CollectionKind.DATE_TAKEN to listOf("2024:05:18" to 12, "2024:06:01" to 3, "2023:12:24" to 1),
        CollectionKind.FORMAT to listOf("cr2" to 15, "jpg" to 1),
    )

    @Test fun filterSheetThreeRules() {
        var filters: Filters? = null
        snap("phone-p8f-01-filter-three-rules-${widthDp}dp", base.copy(filters = threeRules), LighttableActions(onFilters = { filters = it }))
        compose.onNodeWithContentDescription("filter ", substring = true).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8f-01-filter-three-rules-${widthDp}dp-sheet.png").path)
        // the three rules and "+ add rule" are on the screen without scrolling (360 x 780 dp and up)
        val root = compose.onRoot().getBoundsInRoot()
        for (d in listOf("filter rule rating", "filter rule color label", "filter rule file type", "add filter rule")) {
            val b = bounds(d, unmerged = true)
            assertTrue("$d on the screen: $b", b.top >= root.top && b.bottom <= root.bottom)
        }
        compose.onNodeWithContentDescription("rating range ★★+").assertExists()
        // one tap on a cell: that rating alone
        compose.onNodeWithContentDescription("rating cell ★4", useUnmergedTree = true).performClick()
        assertEquals(RatingFilter.Range(4, 4), filters!!.rating)
        compose.onNodeWithContentDescription("switch off file type").performClick()
        assertEquals(false, filters!!.rules[2].on)
        compose.onNodeWithContentDescription("remove color label").performClick()
        assertEquals(listOf(FilterProp.RATING, FilterProp.FILE_TYPE), filters!!.rules.map { it.prop })
        assertEquals("★2+ · red & green · raw", filterWords(threeRules))
        assertEquals("★2+ · red & green · raw", filterShort(threeRules))
    }

    @Test fun collectionsPropertyMenu() {
        val col = Collection(CollectionRule(CollectionKind.FOLDER, "/storage/emulated/0/DCIM/trip"),
            listOf(CollectionRule(CollectionKind.CAMERA, "Canon EOS 40D", RuleMode.OR), CollectionRule(CollectionKind.RATING, "-1", RuleMode.EXCEPT)))
        var changed: Collection? = null
        snap("phone-p8f-02-collections-${widthDp}dp", base.copy(leftOpen = true, collection = col, values = values,
            leftModules = setOf(LeftModule.COLLECTIONS)), LighttableActions(onCollection = { changed = it }))
        compose.onNodeWithContentDescription("rule 2 mode add more images").assertExists()
        compose.onNodeWithContentDescription("rule 3 mode exclude images").assertExists()
        compose.onNodeWithContentDescription("rule 2 property camera").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8f-03-collections-property-menu-${widthDp}dp.png").path)
        // desktop's groups
        for (g in listOf("files", "metadata", "times", "capture details", "darktable")) compose.onNodeWithText(g).assertExists()
        compose.onNodeWithText("close").performClick()
        compose.onNodeWithContentDescription("rule 2 mode add more images").performClick()
        compose.onNodeWithText("exclude images").performClick()
        assertEquals(RuleMode.EXCEPT, changed!!.narrow[0].mode)
        compose.onNodeWithContentDescription("remove rule 1").performClick()
        assertEquals(CollectionKind.CAMERA, changed!!.rule.kind)
        // the date value list is a year › month › day tree
        snap("phone-p8f-04-collections-dates-${widthDp}dp", base.copy(leftOpen = true, values = values,
            collection = Collection(CollectionRule(CollectionKind.DATE_TAKEN, "2024:05"))))
        compose.onNodeWithText("2024:05").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8f-04-collections-dates-${widthDp}dp-sheet.png").path)
        compose.onNodeWithContentDescription("date 2024 15").assertExists()
        compose.onNodeWithContentDescription("date 2024:05 12").assertExists()
    }

    @Test fun leftDrawerSections() {
        for (skin in Skin.entries) {
            snap("phone-p8f-05-left-drawer-${skin.key}-${widthDp}dp", base.copy(leftOpen = true, lpl = lpl, ignoreNonRaw = true,
                leftModules = setOf(LeftModule.IMPORT, LeftModule.LPL, LeftModule.COLLECTIONS)), tokens = DtTokens.load(skin))
            // brief P8g: everything in the drawer is a module ("open photos" is import's "copy & import…")
            compose.onNodeWithText("copy & import…").assertExists()
            compose.onNodeWithContentDescription("module LightPhotoLibrary content").assertExists()
            compose.onNodeWithContentDescription("module import content").assertExists()
            // the module's content is indented under its band
            val band = bounds("module import open", unmerged = true)
            val content = bounds("module import content", unmerged = true)
            assertTrue("content indented: $band / $content", content.left > band.left)
        }
        var ignore: Boolean? = null
        snap("phone-p8f-06-right-drawer-${widthDp}dp", base.copy(rightOpen = true, selection = setOf(rows[0].key),
            rightModules = setOf(RightModule.SELECTED, RightModule.ACTIONS)), LighttableActions(onIgnoreNonRaw = { ignore = it }))
        compose.onNodeWithContentDescription("module actions on selection content").assertExists()
        snap("phone-p8f-05-left-drawer-off-${widthDp}dp", base.copy(leftOpen = true), LighttableActions(onIgnoreNonRaw = { ignore = it }))
        // brief P9j: "ignore non-raw files" is back in import (for what comes in next); "rescan" stays in the folder's sheet
        compose.onNodeWithText("ignore non-raw files").performClick()
        assertEquals(true, ignore)
        compose.onNodeWithText("rescan folders").assertDoesNotExist()
    }

    @Test fun longPressSheet() {
        var rated: Pair<List<String>, Int>? = null
        var selected: Pair<Set<String>, Boolean>? = null
        var opened = 0
        val a = LighttableActions(onRate = { l, n -> rated = l.map { it.fileName } to n }, onSelect = { s, m -> selected = s to m }, onOpen = { opened++ })
        // brief P8i: the long press set to the quick sheet (the default now selects)
        snap("phone-p8f-07-long-press-${widthDp}dp", base.copy(longPress = LongPressAction.QUICK), a)
        // photo 3 has three stars: tapping ★3 again keeps 3, as desktop (common/ratings.c: only one star toggles off)
        compose.onNodeWithContentDescription("photo IMG_0003.CR2").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8f-07-long-press-${widthDp}dp-sheet.png").path)
        assertEquals(0, opened)
        compose.onNodeWithContentDescription("rate 3").performClick()
        assertEquals(listOf("IMG_0003.CR2") to 3, rated)
        compose.onNodeWithContentDescription("rate 5").performClick()
        assertEquals(listOf("IMG_0003.CR2") to 5, rated)
        compose.onNodeWithContentDescription("tag subjects|boats").assertExists()
        compose.onNodeWithContentDescription("select IMG_0003.CR2").performClick()
        assertEquals(setOf(rows[2].key) to true, selected)
        // part of a multi-selection: the sheet acts on the selection
        snap("phone-p8f-08-long-press-selection-${widthDp}dp", base.copy(selection = setOf(rows[0].key, rows[3].key), multiSelect = true, longPress = LongPressAction.QUICK), a)
        compose.onNodeWithContentDescription("photo IMG_0004.CR2 selected").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("2 selected photos").assertExists()
        compose.onNodeWithContentDescription("reject").performClick()
        assertEquals(listOf("IMG_0001.CR2", "IMG_0004.CR2") to -1, rated)
    }

    @Test fun gridListControl() {
        var list: Boolean? = null
        snap("phone-p8f-09-grid-list-${widthDp}dp-grid", base, LighttableActions(onListView = { list = it }))
        assertBarFits(list = false)
        compose.onNodeWithContentDescription("show as list").performClick()
        assertEquals(true, list)
        snap("phone-p8f-09-grid-list-${widthDp}dp-list", base.copy(listView = true))
        assertBarFits(list = true)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
class P8f360ScreenshotTest : P8fBase(360) {
    /** the two icons large, side by side with the old stripes' place: they must not read as a hamburger menu */
    @Test fun gridListIconsLarge() {
        compose.setContent {
            DtTheme(DtTokens.load()) {
                Row(Modifier.background(DtTheme.colors.bg), verticalAlignment = Alignment.CenterVertically) {
                    DtIconImage(DtIcon.ViewGrid, "grid large", DtTheme.colors.textStrong, 96.dp)
                    Box(Modifier.size(16.dp))
                    DtIconImage(DtIcon.ViewList, "list large", DtTheme.colors.textStrong, 96.dp)
                    Box(Modifier.size(16.dp))
                    DtIconImage(DtIcon.ViewGrid, "grid", DtTheme.colors.text, DtTheme.sizes.icon)
                    DtIconImage(DtIcon.ViewList, "list", DtTheme.colors.text, DtTheme.sizes.icon)
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8f-10-grid-list-icons.png").path)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xhdpi")
class P8f411ScreenshotTest : P8fBase(411)
