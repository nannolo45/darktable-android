// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodes
import androidx.compose.ui.test.onFirst
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.recentShown
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.Sort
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
 * Owner (phone screenshots, 9 Dec 2026): collections' "add rule" is a + in the module header (not a row between the rule
 * and the folder tree); the rule's property is a chip with its icon; recently used collections show each rule as its
 * property's icon and value, once; the bottom bar has no "select" tab.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class CollectionsHeaderIconsScreenshotTest : P8a2LighttableBase() {
    private val recent = listOf(
        RecentCollection(Collection(CollectionRule(CollectionKind.FOLDER, "/storage/emulated/0/DCIM/Safelight")), Sort()),
        RecentCollection(Collection(CollectionRule(CollectionKind.FOLDER, "")), Sort()),
        RecentCollection(Collection(CollectionRule(CollectionKind.LPL, CollectionRule.LPL_ANY)), Sort()),
        RecentCollection(Collection(CollectionRule(CollectionKind.FOLDER, "Safelight")), Sort()),
        RecentCollection(Collection(CollectionRule(CollectionKind.FILM_ROLL, "/storage/emulated/0/DCIM/trip"),
            listOf(CollectionRule(CollectionKind.TAG, "places|Europe"))), Sort()),
    )
    private var ui by mutableStateOf(base)

    private fun show(name: String) {
        compose.setContent { DtTheme(DtTokens.load()) { LighttableScreen(ui, LighttableActions(onLeftModule = { m ->
            ui = ui.copy(leftModules = if (m in ui.leftModules) ui.leftModules - m else ui.leftModules + m) })) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test fun addRuleInTheHeaderAndPropertyChip() {
        ui = base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS, LeftModule.RECENT), recent = recent)
        show("phone-collections-01-header-add-icons")
        compose.onNodeWithText("+ add rule").assertDoesNotExist()
        compose.onNodeWithContentDescription("rule 1 property folder").assertExists()
        compose.onNodeWithContentDescription("add rule").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("film roll").assertExists() // the property list opened
        compose.onRoot().captureRoboImage(File(outDir, "phone-collections-02-property-list-icons.png").path)
    }

    @Test fun recentShowsEachCollectionOnce() {
        val shown = recentShown(recent)
        assertEquals("the second \"Safelight\" folder reads the same and is left out", 4, shown.size)
        ui = base.copy(leftOpen = true, leftModules = setOf(LeftModule.RECENT), recent = recent)
        show("phone-collections-03-recent-icons")
        compose.onNodeWithText("all folders").assertExists()
        compose.onNodeWithText("all servers").assertExists()
    }

    @Test fun noSelectTab() {
        ui = base.copy(selection = emptySet(), multiSelect = false)
        show("phone-collections-04-bar-without-select")
        compose.onNodeWithContentDescription("select photos").assertDoesNotExist()
        compose.onNodeWithContentDescription("lighttable bottom bar").assertExists()
    }

    /** Owner, 10 Dec 2026: a double tap on a folder's name opens or closes it (its subfolders show or hide). */
    @Test fun doubleTapOpensAndClosesAFolder() {
        ui = base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS))
        show("phone-collections-05-before-double-tap")
        fun day2Shown() = compose.onAllNodes(hasContentDescription("folder day2", substring = true)).fetchSemanticsNodes().isNotEmpty()
        val before = day2Shown()
        compose.onAllNodes(hasContentDescription("folder trip ", substring = true)).onFirst().performScrollTo().performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals("a double tap flips the folder", !before, day2Shown())
        compose.onRoot().captureRoboImage(File(outDir, "phone-collections-06-after-double-tap.png").path)
        compose.onAllNodes(hasContentDescription("folder trip ", substring = true)).onFirst().performTouchInput { doubleClick() }
        compose.waitForIdle()
        assertEquals("a second double tap flips it back", before, day2Shown())
    }
}
