// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.MetaFieldPref
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.infoRows
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.MetaMode
import app.dtandroid.library.MetaWhat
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
 * Brief X2: the lighttable's new actions on selection (rotation, copy / move with its question, group / ungroup), the
 * metadata tab's copy / paste / clear with "what" and mode, refresh EXIF and monochrome / colour, the history stack's
 * load / write sidecar, the metadata editor's preferences sheet and fields, image information's engine rows and the
 * new selection-bar choices.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class X2LighttableActionsTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private val calls = ArrayList<String>()

    private fun actions() = LighttableActions(
        onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) },
        onRightModule = { m -> ui = ui.copy(rightModules = if (m in ui.rightModules) ui.rightModules - m else ui.rightModules + m) },
        onRotate = { l, cw -> calls += "rotate $cw ${l.size}" },
        onGroup = { l -> calls += "group ${l.size}" },
        onUngroup = { l -> calls += "ungroup ${l.size}" },
        onCopyFiles = { l -> calls += "copy ${l.size}" },
        onMoveFiles = { l -> calls += "move ${l.size}" },
        onCopyMeta = { r -> calls += "copymeta ${r.fileName}" },
        onPasteMeta = { l -> calls += "pastemeta ${l.size}" },
        onClearMeta = { l -> calls += "clearmeta ${l.size}" },
        onMetaWhat = { w -> ui = ui.copy(metaWhat = w); calls += "what" },
        onMetaMode = { m -> ui = ui.copy(metaMode = m); calls += "mode ${m.key}" },
        onRefreshExif = { l -> calls += "exif ${l.size}" },
        onMonochrome = { l, on -> calls += "mono $on ${l.size}" },
        onLoadSidecar = { l -> calls += "loadsidecar ${l.size}" },
        onWriteSidecars = { l -> calls += "writesidecars ${l.size}" },
        onMetadataPref = { k, p -> ui = ui.copy(metadataPrefs = ui.metadataPrefs + (k to p)); calls += "pref $k ${p.visible} ${p.private}" },
    )

    private fun setUp(start: LighttableUi) {
        ui = start
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE)) {
                LighttableScreen(ui, actions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    /** scrolled into view where it is in a scrolling column (the panel, a sheet), then tapped */
    private fun SemanticsNodeInteraction.scrollAndClick() {
        runCatching { performScrollTo() }
        performClick(); compose.waitForIdle()
    }

    private fun tap(description: String) = compose.onNodeWithContentDescription(description).scrollAndClick()

    private fun tapText(text: String) = compose.onNodeWithText(text).scrollAndClick()

    private val two get() = setOf(rows[0].key, rows[1].key)

    @Test fun imagesTabRotatesGroupsCopiesAndAsksBeforeMoving() {
        setUp(base.copy(rightOpen = true, rightModules = setOf(RightModule.ACTIONS), selection = two, multiSelect = true))
        shot("phone-x2-01-images-tab")
        tap("rotate ccw"); tap("rotate cw"); tapText("reset rotation")
        tapText("group"); tapText("ungroup"); tapText("copy...")
        // brief X8: copy asks first too (desktop's "ask before copying images to new film roll folder", on by default)
        compose.onNodeWithText("copy 2 photos to another folder?").assertExists()
        compose.onAllNodesWithText("copy...").onLast().performClick(); compose.waitForIdle()
        assertEquals(listOf("rotate 0 2", "rotate 1 2", "rotate 2 2", "group 2", "ungroup 2", "copy 2"), calls)
        // move asks first, as delete does
        tapText("move...")
        compose.onNodeWithText("Move 2 photos?").assertExists()
        shot("phone-x2-02-move-question")
        compose.onAllNodesWithText("move...").onLast().performClick(); compose.waitForIdle()
        assertEquals("move 2", calls.last())
    }

    @Test fun metadataTabCopiesPastesAndClearsWhatIsChosen() {
        setUp(base.copy(rightOpen = true, rightModules = setOf(RightModule.ACTIONS), info = rows[0], canPasteMeta = true))
        tapText("metadata")
        tap("copy metadata")
        assertEquals("copymeta ${rows[0].fileName}", calls.last())
        tap("paste metadata")
        assertEquals("pastemeta 1", calls.last())
        tapText("geo tags")
        assertEquals(MetaWhat(geo = false), ui.metaWhat)
        tap("metadata mode")
        assertEquals(MetaMode.OVERWRITE, ui.metaMode)
        tapText("refresh EXIF"); tapText("monochrome"); tapText("color")
        assertEquals(listOf("exif 1", "mono true 1", "mono false 1"), calls.takeLast(3))
        shot("phone-x2-03-metadata-tab")
        // clear asks first and says what it clears (geo tags off: not named)
        tap("clear metadata")
        compose.onNodeWithText("Clear the metadata of 1 photo?").assertExists()
        compose.onNodeWithText("ratings, colors, tags, metadata", substring = true).assertExists()
        compose.onAllNodesWithText("clear").onLast().performClick(); compose.waitForIdle()
        assertEquals("clearmeta 1", calls.last())
    }

    @Test fun historyStackLoadsAndWritesSidecars() {
        setUp(base.copy(rightOpen = true, rightModules = setOf(RightModule.HISTORY), info = rows[0]))
        tapText("load sidecar file...")
        tapText("write sidecar files")
        assertEquals(listOf("loadsidecar 1", "writesidecars 1"), calls)
    }

    @Test fun metadataEditorShowsTheVisibleFieldsAndItsPreferences() {
        setUp(base.copy(rightOpen = true, rightModules = setOf(RightModule.METADATA), info = rows[0],
            metadata = mapOf("title" to "harbour", "version_name" to "print")))
        compose.onNodeWithContentDescription("field version_name").assertExists()
        compose.onNodeWithContentDescription("field preserved_filename").assertExists()
        tap("preferences metadata editor")
        shot("phone-x2-04-metadata-preferences")
        // version name: hidden; creator: private
        compose.onAllNodesWithText("visible")[6].scrollAndClick()
        assertEquals("pref version_name false false", calls.last())
        compose.onAllNodesWithText("private")[2].scrollAndClick()
        assertEquals("pref creator true true", calls.last())
        assertEquals(MetaFieldPref(visible = false), ui.metadataPrefs["version_name"])
        assertTrue(ui.visibleFields.none { it == "version_name" })
    }

    @Test fun selectionBarOffersTheNewActions() {
        setUp(base.copy(selection = two, multiSelect = true, rightModules = emptySet(),
            selectionBar = SelectionBar(listOf(SelectionAction.ROTATE_CW, SelectionAction.GROUP, SelectionAction.MOVE_FILES))))
        tap("selection rotate cw")
        tap("selection group")
        assertEquals(listOf("rotate 1 2", "group 2"), calls)
        tap("selection move files")
        compose.onNodeWithText("Move 2 photos?").assertExists()
        shot("phone-x2-05-selection-bar")
    }

    @Test fun imageInformationPlacesTheEngineFieldsAsDesktop() {
        val rowsOf = infoRows(rows[0], mapOf("image id" to "12", "group id" to "12", "flash" to "did not fire", "latitude" to "45.000000°",
            "export timestamp" to null, "creator" to "me"))
        val names = rowsOf.map { it.first }
        assertEquals(names.indexOf("filmroll") + 1, names.indexOf("image id"))
        assertEquals(names.indexOf("image id") + 1, names.indexOf("group id"))
        assertTrue(names.indexOf("flash") > names.indexOf("exposure"))
        assertTrue(names.indexOf("latitude") > names.indexOf("height"))
        assertTrue(names.indexOf("creator") > names.indexOf("description"))
        assertTrue("export timestamp" in names)
        // without details: the rows of before
        assertEquals(infoRows(rows[0]).size + 6, rowsOf.size)
    }
}
