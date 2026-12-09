// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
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
import app.dtandroid.library.Filters
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.library.folderTree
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

/** Brief P8a-2: the lighttable's test photos and the shot helper, shared by the phone and the wide tests. */
abstract class P8a2LighttableBase {
    @get:Rule val compose = createComposeRule()

    // P12: the styles panel keeps its view and open folders while the app runs: every test starts from a closed list
    @org.junit.Before fun closeStyleFolders() = app.dtandroid.darkroom.ui.StylePanelState.reset()

    protected val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    private fun img(i: Int, rating: Int = i % 6, labels: Int = if (i % 3 == 0) 0b101 else 0, version: Int = 0, edited: Boolean = i % 2 == 0,
                    source: PhotoSourceKind = PhotoSourceKind.Folder) = LibraryImage(
        path = "/storage/emulated/0/DCIM/trip/IMG_%04d.CR2".format(i), version = version,
        xmpPath = "/storage/emulated/0/DCIM/trip/IMG_%04d.CR2.xmp".format(i), folder = if (i < 10) "/storage/emulated/0/DCIM/trip" else "/storage/emulated/0/DCIM/trip/day2",
        fileName = "IMG_%04d.CR2".format(i), format = "cr2", size = 1, fileMtime = 1, dateTaken = "2024:05:18 10:%02d:00".format(i),
        camera = "Canon EOS 40D", lens = "EF 50mm f/1.8", aperture = 1.8, exposureTime = 0.004, focalLength = 50.0, iso = 200, width = 3888, height = 2592,
        rating = if (i == 7) -1 else rating, colorLabels = labels, edited = edited, source = source, tags = if (i == 1) listOf("places|Europe|harbour") else emptyList(),
    )

    protected val rows = (1..14).map { img(it) } + img(2, version = 1, edited = true) + img(15, source = PhotoSourceKind.Lpl("192.0.2.10_8080"))
    protected val base = LighttableUi(
        rows = rows, inCollection = rows.size,
        collection = Collection(CollectionRule(CollectionKind.FOLDER, "/storage/emulated/0/DCIM/trip")),
        filters = Filters(rating = RatingFilter.All),
        folders = folderTree(rows, listOf("/storage/emulated/0/DCIM")),
        recent = listOf(RecentCollection(Collection(CollectionRule(CollectionKind.CAMERA, "Canon EOS 40D")), Sort())),
        info = rows[0], canDarkroom = true,
        lplWaiting = setOf(rows.last().key),
        attachedTags = listOf("places|Europe|harbour" to 1), tagSuggestions = listOf("subjects|boats", "places|Europe|harbour"),
        metadata = mapOf("title" to "harbour at dawn", "description" to null),
        styles = listOf("darktable|basic|contrast", "film|warm"), canPaste = true,
    )

    protected fun shot(tokens: DtTokens, name: String, ui: LighttableUi, actions: LighttableActions = LighttableActions()) {
        compose.setContent {
            DtTheme(tokens) {
                LighttableScreen(ui, actions) { r, m -> Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

}

/** Brief P8a-2: the lighttable (direction B) in the three skins: grid, both panels, sort sheet, filters, selection. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8a2LighttableScreenshotTest : P8a2LighttableBase() {
    @Test fun gridDarktable() = shot(DtTokens.load(), "phone-darktable-p8a2-01-grid", base)
    @Test fun leftDarktable() = shot(DtTokens.load(), "phone-darktable-p8a2-02-left", base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS, LeftModule.RECENT)))
    @Test fun rightDarktable() = shot(DtTokens.load(), "phone-darktable-p8a2-03-right", base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key)))
    @Test fun selectionDarktable() = shot(DtTokens.load(), "phone-darktable-p8a2-04-selection", selecting)
    @Test fun sortDarktable() {
        shot(DtTokens.load(), "phone-darktable-p8a2-06-sort", base.copy(sort = Sort(listOf(SortLevel(SortKey.RATING, true), SortLevel(SortKey.FILENAME)))))
        compose.onNodeWithContentDescription("sort", substring = true).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-darktable-p8a2-06-sort-sheet.png").path)
    }
    @Test fun gridModern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-01-grid", base)
    @Test fun leftModern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-02-left", base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS, LeftModule.RECENT)))
    @Test fun rightModern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-03-right", base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key)))
    @Test fun selectionModern() = shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-04-selection", selecting)
    @Test fun sortModern() {
        shot(DtTokens.load(Skin.MODERN), "phone-modern-p8a2-06-sort", base.copy(sort = Sort(listOf(SortLevel(SortKey.RATING, true), SortLevel(SortKey.FILENAME)))))
        compose.onNodeWithContentDescription("sort", substring = true).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-modern-p8a2-06-sort-sheet.png").path)
    }
    @Test fun gridL1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-01-grid", base)
    @Test fun leftL1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-02-left", base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS, LeftModule.RECENT)))
    @Test fun rightL1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-03-right", base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key)))
    @Test fun selectionL1() = shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-04-selection", selecting)
    @Test fun sortL1() {
        shot(DtTokens.load(Skin.MODERN), "phone-l1-p8a2-06-sort", base.copy(sort = Sort(listOf(SortLevel(SortKey.RATING, true), SortLevel(SortKey.FILENAME)))))
        compose.onNodeWithContentDescription("sort", substring = true).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-l1-p8a2-06-sort-sheet.png").path)
    }
    private val selecting get() = base.copy(selection = setOf(rows[0].key, rows[3].key, rows[4].key),
        filters = Filters(RatingFilter.AtLeast(2), labels = 0b101, allLabels = true),
        sort = Sort(listOf(SortLevel(SortKey.RATING, true), SortLevel(SortKey.CAPTURE_TIME)), groupDuplicates = true), columns = 3)
    @Test fun leftInfo() = shot(DtTokens.load(), "phone-darktable-p8a2-02b-left-info", base.copy(leftOpen = true, leftModules = setOf(LeftModule.IMPORT, LeftModule.INFO)))
    @Test fun rightTagsMetadata() = shot(DtTokens.load(), "phone-darktable-p8a2-03b-right-tags-metadata",
        base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key), rightModules = setOf(RightModule.HISTORY, RightModule.STYLES, RightModule.TAGGING)))
    @Test fun rightMetadata() = shot(DtTokens.load(), "phone-darktable-p8a2-03c-right-metadata",
        base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key), rightModules = setOf(RightModule.METADATA)))
    @Test fun empty() = shot(DtTokens.load(), "phone-darktable-p8a2-05-empty", base.copy(rows = emptyList(), inCollection = 16, filters = Filters(RatingFilter.RejectedOnly)))

    /**
     * Brief P8f item 4 (replaces P8a-2's "tap opens, long press selects"): a tap on the selected photo opens it, a tap on
     * another selects only that one, a long press opens the quick sheet; the filter sheet's rating presets and "+ add rule".
     */
    @Test fun tapSelectsTapAgainOpensAndToolbar() {
        var opened: String? = null
        var selection = emptySet<String>()
        var multi: Boolean? = null
        var columns = 0
        var filters: Filters? = null
        val a = LighttableActions(onOpen = { opened = it.fileName }, onSelect = { s, m -> selection = s; multi = m }, onColumns = { columns = it },
            onFilters = { filters = it })
        // brief P8i: the long press below opens the quick sheet (its setting; the default now selects)
        shot(DtTokens.load(), "phone-darktable-p8a2-07-actions", base.copy(selection = setOf(rows[0].key), longPress = LongPressAction.QUICK), a)
        compose.onNodeWithContentDescription("photo IMG_0002.CR2").performClick()
        // a single tap is known once the double tap's time has passed
        compose.mainClock.advanceTimeBy(DOUBLE_TAP_WAIT_MS)
        compose.waitForIdle()
        assertEquals("a tap on another photo selects only it", setOf(rows[1].key), selection)
        assertEquals(false, multi)
        assertEquals(null, opened)
        compose.onNodeWithContentDescription("photo IMG_0001.CR2 selected").performClick()
        compose.mainClock.advanceTimeBy(DOUBLE_TAP_WAIT_MS)
        compose.waitForIdle()
        // brief P11h: a tap on the selected photo deselects it; only a double tap opens
        assertEquals("a tap on the selected photo does not open it", null, opened)
        assertEquals("a tap on the selected photo deselects it", emptySet<String>(), selection)
        compose.onNodeWithContentDescription("photo IMG_0003.CR2").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("quick rating").assertExists()
        compose.onNodeWithText("close").performClick()
        // P9g: a selected photo shows the action bar (not the tab bar); its ✕ clears the selection
        compose.onNodeWithContentDescription("done").performClick()
        compose.waitForIdle()
        assertEquals(emptySet<String>(), selection)
    }

    /** the tab bar without a selection (P9g: with one, the action bar takes its place) */
    @Test fun toolbarWithoutSelection() {
        var columns = 0
        var filters: Filters? = null
        val a = LighttableActions(onColumns = { columns = it }, onFilters = { filters = it })
        shot(DtTokens.load(), "phone-darktable-p8a2-07b-toolbar", base.copy(selection = emptySet()), a)
        // brief P8g: "n / row" opens a small − n + popup
        compose.onNodeWithContentDescription("columns 4").performClick()
        compose.onNodeWithText("+").performClick()
        assertEquals(5, columns)
        // brief P8f item 1: rating presets from the rating rule's menu, "+ add rule"
        compose.onNodeWithContentDescription("filter all + rejected").performClick()
        compose.onNodeWithContentDescription("rating presets").performClick()
        compose.onNodeWithText("★★+").performClick()
        assertEquals(RatingFilter.AtLeast(2), filters!!.rating)
        compose.onNodeWithContentDescription("add filter rule").performClick()
        compose.onNodeWithText("color label").performClick()
        assertEquals(listOf(FilterProp.RATING, FilterProp.COLOR_LABEL), filters!!.rules.map { it.prop })
    }

    @Test fun selectingTapToggles() {
        var selection = setOf(rows[0].key)
        var opened = 0
        val a = LighttableActions(onOpen = { opened++ }, onSelection = { selection = it })
        shot(DtTokens.load(), "phone-darktable-p8a2-08-selecting", base.copy(selection = selection, multiSelect = true), a)
        compose.onNodeWithContentDescription("photo IMG_0002.CR2").performClick()
        compose.waitForIdle()
        assertEquals(setOf(rows[0].key, rows[1].key), selection)
        assertEquals("a tap while selecting does not open", 0, opened)
    }
}

/** longer than Android's double tap timeout (300 ms) */
const val DOUBLE_TAP_WAIT_MS = 1000L

/** Brief P8a-2: the wide layout (tablet, 840 dp and wider): both panels pinned beside the grid. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-mdpi")
class P8a2LighttableWideScreenshotTest : P8a2LighttableBase() {
    private val wideUi get() = base.copy(selection = setOf(rows[0].key))
    @Test fun wideDarktable() = shot(DtTokens.load(), "tablet-darktable-p8a2-09-wide", wideUi)
    @Test fun wideModern() = shot(DtTokens.load(Skin.MODERN), "tablet-modern-p8a2-09-wide", wideUi)
    @Test fun wideL1() = shot(DtTokens.load(Skin.MODERN), "tablet-l1-p8a2-09-wide", wideUi)
}
