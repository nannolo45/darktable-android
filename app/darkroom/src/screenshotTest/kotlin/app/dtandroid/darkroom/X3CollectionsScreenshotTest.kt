// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
import app.dtandroid.library.Filters
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief X3 at 360 dp: the new collection properties in the property menu, the range editor of a numeric rule (two-thumb
 * slider over the value histogram), the range filter, the sort menu's groups with shuffle and custom sort, and drag and drop
 * in custom sort. One setContent per test; the screen shows a state the test changes. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
class X3CollectionsScreenshotTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(LighttableUi())
    private var actions by mutableStateOf(LighttableActions())
    private var started = false

    private val numbers = mapOf(
        CollectionKind.ISO to listOf(100.0 to 3, 200.0 to 9, 400.0 to 5, 800.0 to 2, 1600.0 to 1),
        CollectionKind.APERTURE to listOf(1.8 to 6, 2.8 to 4, 4.0 to 2, 8.0 to 3, 16.0 to 1),
    )

    private fun snap(name: String, u: LighttableUi, a: LighttableActions = LighttableActions()) {
        ui = u; actions = a
        if (!started) {
            started = true
            compose.setContent { DtTheme(DtTokens.load()) { LighttableScreen(ui, actions) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        }
        compose.waitForIdle()
        shot(name)
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    @Test fun propertyMenuHasTheNewProperties() {
        snap("phone-x3-01-collections", base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS)))
        compose.onNodeWithContentDescription("rule 1 property folder").performClick()
        shot("phone-x3-02-property-menu")
        for (k in listOf("geotagging", "creator", "publisher", "rights", "notes", "version name", "export time", "print time", "exposure bias",
            "aspect ratio", "white balance", "flash", "exposure program", "metering mode", "image id", "module", "module order"))
            compose.onNodeWithText(k).performScrollTo().assertExistsCompat()
        compose.onNodeWithText("module order").performScrollTo()
        shot("phone-x3-03-property-menu-darktable")
    }

    @Test fun rangeEditorOfANumberRule() {
        var changed: Collection? = null
        val col = Collection(CollectionRule(CollectionKind.ISO, "[200;800]"))
        snap("phone-x3-04-iso-rule", base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS), collection = col, numbers = numbers,
            values = mapOf(CollectionKind.ISO to listOf("100" to 3, "200" to 9, "400" to 5, "800" to 2, "1600" to 1))),
            LighttableActions(onCollection = { changed = it; ui = ui.copy(collection = it) }))
        compose.onNodeWithContentDescription("rule 1 value", substring = true).performClick()
        compose.onNodeWithText("range…").performScrollTo().performClick()
        shot("phone-x3-05-iso-range-editor")
        compose.onNodeWithContentDescription("ISO range 200 – 800").assertExistsCompat()
        // a tap near the left end moves the nearer thumb (the low one) there
        compose.onNodeWithContentDescription("ISO slider", useUnmergedTree = true).performTouchInput { click(Offset(width * 0.02f, centerY)) }
        compose.waitForIdle()
        assertEquals("[100;800]", changed!!.rule.value)
        shot("phone-x3-06-iso-range-moved")
        // typed text in desktop's form
        compose.onNodeWithText("type a value…").performScrollTo().performClick()
        shot("phone-x3-07-iso-typed")
    }

    @Test fun rangeFilterSlider() {
        var filters: Filters? = null
        val f = Filters(listOf(FilterRule(FilterProp.APERTURE, value = "[2.8;8.0]")))
        snap("phone-x3-08-aperture-filter", base.copy(filters = f, numbers = numbers), LighttableActions(onFilters = { filters = it; ui = ui.copy(filters = it) }))
        compose.onNodeWithContentDescription("filter ", substring = true).performClick()
        shot("phone-x3-08-aperture-filter-sheet")
        compose.onNodeWithContentDescription("aperture range f/2.8 – f/8.0").assertExistsCompat()
        compose.onNodeWithContentDescription("aperture slider", useUnmergedTree = true).performTouchInput { click(Offset(width * 0.98f, centerY)) }
        compose.waitForIdle()
        assertEquals("[2.8;16.0]", filters!!.rules[0].value)
        // the whole range is no restriction
        compose.onNodeWithContentDescription("aperture slider", useUnmergedTree = true).performTouchInput { click(Offset(width * 0.02f, centerY)) }
        compose.waitForIdle()
        assertEquals("", filters!!.rules[0].value)
        // the new filter rules are offered
        compose.onNodeWithContentDescription("add filter rule").performClick()
        for (p in listOf("aperture", "exposure", "focal length", "history", "grouping", "module")) compose.onNodeWithText(p).performScrollTo().assertExistsCompat()
        shot("phone-x3-09-add-filter-rule")
    }

    @Test fun sortMenuGroupsShuffleAndCustom() {
        var sort: Sort? = null
        snap("phone-x3-10-sort", base, LighttableActions(onSort = { sort = it; ui = ui.copy(sort = it) }))
        compose.onNodeWithContentDescription("sort ", substring = true).performClick()
        compose.onNodeWithContentDescription("sort level 1", substring = true).performClick()
        shot("phone-x3-10-sort-keys")
        for (k in listOf("full path", "film roll", "export time", "print time", "title", "description", "creator", "publisher", "rights", "id",
            "version", "custom sort", "shuffle")) compose.onNodeWithText(k).performScrollTo().assertExistsCompat()
        compose.onNodeWithText("shuffle").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(SortKey.SHUFFLE, sort!!.levels[0].key)
        assertNotEquals(0L, sort!!.seed)
        val first = sort!!.seed
        compose.onNodeWithText("shuffle again").performClick()
        compose.waitForIdle()
        assertNotEquals(first, sort!!.seed)
        shot("phone-x3-11-sort-shuffle")
    }

    @Test fun dragAndDropInCustomSort() {
        var moved: Pair<Set<String>, String?>? = null
        snap("phone-x3-12-custom-sort", base.copy(sort = Sort(listOf(SortLevel(SortKey.CUSTOM)))),
            LighttableActions(onReorder = { m, b -> moved = m to b }))
        val grid = compose.onNodeWithContentDescription("lighttable grid").getBoundsInRoot()
        fun centre(r: DpRect) = with(compose.density) { Offset(((r.left + r.right) / 2 - grid.left).toPx(), ((r.top + r.bottom) / 2 - grid.top).toPx()) }
        val a = centre(compose.onNodeWithContentDescription("photo IMG_0001.CR2").getBoundsInRoot())
        val b = centre(compose.onNodeWithContentDescription("photo IMG_0003.CR2").getBoundsInRoot())
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(a)
            var t = 0L
            while (t < viewConfiguration.longPressTimeoutMillis + 100) { advanceEventTime(40); t += 40; moveTo(a + Offset(if (t % 80 == 0L) 1f else -1f, 0.5f)) }
            for (i in 1..10) { advanceEventTime(16); moveTo(a + (b - a) * (i / 10f)) }
        }
        compose.waitForIdle()
        // while dragging: the drop mark on the photo under the finger (dragged forwards: after it)
        compose.onNodeWithContentDescription("drop after here", useUnmergedTree = true).assertExistsCompat()
        shot("phone-x3-13-custom-sort-dragging")
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput { up() }
        compose.waitForIdle()
        assertNotNull("dropped", moved)
        assertEquals(setOf(rows[0].key), moved!!.first)
        // after IMG_0003: before the photo that follows it
        assertEquals(rows[3].key, moved!!.second)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsCompat() = assertExists()
}
