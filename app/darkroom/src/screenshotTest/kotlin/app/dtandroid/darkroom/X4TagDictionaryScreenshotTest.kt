// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.TagDictionaryActions
import app.dtandroid.darkroom.ui.TagDictionaryPage
import app.dtandroid.darkroom.ui.TagDictionaryUi
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.TagDictionary
import app.dtandroid.library.TagProps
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
 * Brief X4: the tag dictionary page (desktop's tagging module dictionary): list and tree with counts and attach marks,
 * tap to attach / detach, the long-press sheet (properties, rename with its refusals, delete with the photo count),
 * search with "create tag", and the lighttable tagging module's way in. One setContent per test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class X4TagDictionaryScreenshotTest : P8a2LighttableBase() {
    private val outShots = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private val calls = ArrayList<String>()

    private fun photo(i: Int, vararg tags: String) = LibraryImage(path = "/p/IMG_$i.CR2", xmpPath = "/p/IMG_$i.CR2.xmp", folder = "/p",
        fileName = "IMG_$i.CR2", format = "cr2", size = 1, fileMtime = 1, tags = tags.toList())

    private val photos = listOf(
        photo(1, "places|Europe|harbour", "colour test"),
        photo(2, "places|Europe|harbour", "places|Europe"),
        photo(3, "places|Asia"),
    )
    private val dict = TagDictionary.build(photos, mapOf(
        "subjects|boats" to TagProps(private = true, synonyms = listOf("ship", "vessel")),
        "places" to TagProps(category = true),
    ), mapOf("darktable|format|cr2" to 3))
    // two photos acted on: harbour on both, colour test on one
    private val start = TagDictionaryUi(tags = dict, targets = 2, attached = mapOf("places|Europe|harbour" to 2, "colour test" to 1, "places|Europe" to 1))

    private var ui by mutableStateOf(start)

    private fun actions() = TagDictionaryActions(
        onClose = { calls += "close" },
        onTree = { ui = ui.copy(tree = it) }, onByCount = { ui = ui.copy(byCount = it) },
        onShowDarktable = { ui = ui.copy(showDarktable = it) }, onHidePath = { ui = ui.copy(hidePath = it) },
        onToggle = { calls += "toggle $it" }, onCreate = { n, at -> calls += "create $n $at" },
        onRename = { o, n -> calls += "rename $o -> $n" }, onDelete = { p, sub -> calls += "delete $p $sub" },
        onProps = { p, props -> calls += "props $p ${props.category} ${props.private} ${props.synonymText}"
            ui = ui.copy(tags = ui.tags.map { if (it.path == p) it.copy(props = props) else it }) },
        onImport = { calls += "import" }, onExport = { calls += "export" },
        photosWith = { p, sub -> TagDictionary.photosWith(photos, p, sub).size },
    )

    private fun setUp(u: TagDictionaryUi) {
        ui = u
        compose.setContent { DtTheme(DtTokens.load(Skin.DARKTABLE)) { TagDictionaryPage(ui, actions()) } }
        compose.waitForIdle()
    }

    private fun snap(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outShots, "$name.png").path) }
    private fun tag(path: String) = compose.onNodeWithContentDescription("tag $path")

    @Test fun listShowsCountsMarksAndTapAttachesOrDetaches() {
        setUp(start)
        snap("phone-x4-01-list")
        // darktable's own tags only with the toggle
        compose.onNodeWithContentDescription("tag darktable|format|cr2").assertDoesNotExist()
        tag("places|Europe|harbour").assertExists()
        compose.onNodeWithText("(2)").assertExists()
        tag("colour test").performClick(); compose.waitForIdle()
        tag("subjects|boats").performClick(); compose.waitForIdle()
        assertEquals(listOf("toggle colour test", "toggle subjects|boats"), calls)
        compose.onNodeWithContentDescription("darktable tags").performClick(); compose.waitForIdle()
        tag("darktable|format|cr2").performScrollTo().assertExists()
        // a darktable tag is never attached by a tap
        tag("darktable|format|cr2").performClick(); compose.waitForIdle()
        assertEquals(2, calls.size)
        compose.onNodeWithContentDescription("hide path").performClick(); compose.waitForIdle()
        compose.onNodeWithText("harbour").assertExists()
        snap("phone-x4-02-list-darktable-tags-hide-path")
    }

    @Test fun treeFoldsAndCountsThePhotosBelow() {
        setUp(start.copy(tree = true))
        tag("places").assertExists()
        tag("places|Europe").assertDoesNotExist()
        compose.onNodeWithContentDescription("unfold places").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("unfold places|Europe").performClick(); compose.waitForIdle()
        tag("places|Europe|harbour").assertExists()
        // places: Asia 1 + Europe 1 + harbour 2
        compose.onNodeWithText("(4)").assertExists()
        snap("phone-x4-03-tree")
        compose.onNodeWithContentDescription("sort by name").performClick(); compose.waitForIdle()
        assertTrue(ui.byCount)
    }

    @Test fun longPressSheetSetsPropertiesAndSynonyms() {
        setUp(start)
        tag("subjects|boats").performTouchInput { longClick() }; compose.waitForIdle()
        snap("phone-x4-04-tag-sheet")
        compose.onAllNodesWithText("category").onLast().performScrollTo().performClick(); compose.waitForIdle()
        assertEquals("props subjects|boats true true ship, vessel", calls.last())
        compose.onNodeWithText("synonyms…: ship, vessel", substring = true).performScrollTo().performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("ship, vessel")).performTextReplacement("ship; boat ,  dinghy")
        compose.onNodeWithText("set").performClick(); compose.waitForIdle()
        assertEquals("props subjects|boats true true ship; boat, dinghy", calls.last())
    }

    @Test fun renameRefusesATakenNameAndRenamesThePath() {
        setUp(start)
        tag("places|Asia").performTouchInput { longClick() }; compose.waitForIdle()
        compose.onNodeWithText("rename path…").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("places|Asia")).performTextReplacement("colour test")
        compose.onNodeWithText("set").performClick(); compose.waitForIdle()
        compose.onNodeWithText("A tag with that name exists already.").assertExists()
        snap("phone-x4-05-rename-refused")
        compose.onNode(hasSetTextAction() and hasText("colour test")).performTextReplacement("places | Asia | Japan")
        compose.onNodeWithText("set").performClick(); compose.waitForIdle()
        assertEquals("rename places|Asia -> places|Asia|Japan", calls.last())
    }

    @Test fun deleteNodeAsksWithThePhotoCount() {
        setUp(start.copy(tree = true))
        tag("places").performTouchInput { longClick() }; compose.waitForIdle()
        // "places" is a tag (a category) with three sub-tags: delete tag and delete node are both offered
        compose.onNodeWithText("delete tag and its sub-tags").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("Delete \"places\" and its 3 sub-tags?").assertExists()
        compose.onNodeWithText("3 photos", substring = true).assertExists()
        snap("phone-x4-06-delete-node")
        compose.onAllNodesWithText("delete").onLast().performClick(); compose.waitForIdle()
        assertEquals("delete places true", calls.last())
    }

    @Test fun searchFiltersOverSynonymsAndCreatesANewTag() {
        setUp(start)
        compose.onNodeWithContentDescription("search tags").performTextInput("vessel")
        compose.waitForIdle()
        tag("subjects|boats").assertExists()
        tag("places|Asia").assertDoesNotExist()
        compose.onNodeWithContentDescription("search tags").performTextReplacement("trip | 2024")
        compose.waitForIdle()
        snap("phone-x4-07-search-create")
        compose.onNodeWithText("create tag \"trip|2024\" and attach it").performClick(); compose.waitForIdle()
        assertEquals("create trip|2024 true", calls.last())
        compose.onNodeWithText("import…").performClick()
        compose.onNodeWithText("export…").performClick()
        compose.onNodeWithContentDescription("back").performClick()
        assertEquals(listOf("import", "export", "close"), calls.takeLast(3))
    }

    @Test fun lighttableTaggingModuleOpensTheDictionary() {
        var opened = -1
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE)) {
                LighttableScreen(base.copy(rightOpen = true, rightModules = setOf(RightModule.TAGGING), info = rows[0]),
                    LighttableActions(onTagDictionary = { opened = it.size })) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("tag dictionary").performClick(); compose.waitForIdle()
        assertEquals(1, opened)
        opened = -1
        compose.onNodeWithText("tag dictionary…").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(1, opened)
        snap("phone-x4-08-lighttable-tagging-module")
    }
}
