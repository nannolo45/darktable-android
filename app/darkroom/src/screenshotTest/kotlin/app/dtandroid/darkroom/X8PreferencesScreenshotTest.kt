// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.TagDictionaryActions
import app.dtandroid.darkroom.ui.TagDictionaryPage
import app.dtandroid.darkroom.ui.TagDictionaryUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.TagDictionary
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
 * Brief X8: desktop's preferences on the settings pages (editing: image processing, modules, image information line;
 * library: XMP sidecar files, lighttable, security), what their rows change, and the "ask before" switches honoured by
 * the lighttable and the tag dictionary. One setContent per test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class X8PreferencesScreenshotTest : P8a2LighttableBase() {
    private val shots = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }
    private var prefs by mutableStateOf(AppPrefs())

    private fun settings(page: SettingsCategory) {
        val nav = SettingsNav(page)
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE)) {
                SettingsScreen(SettingsUi(prefs = prefs, allFilesAccess = true), SettingsActions(onPrefs = { prefs = it(prefs) }), nav = nav)
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(shots, "$name.png").path) }

    private fun SemanticsNodeInteraction.scrollAndClick() {
        runCatching { performScrollTo() }
        performClick(); compose.waitForIdle()
    }

    private fun text(t: String) = compose.onNodeWithText(t)

    @Test fun editingPageSetsProcessingAndModuleOptions() {
        settings(SettingsCategory.EDITING)
        text("image processing").performScrollTo()
        shot("phone-x8-01-editing-image-processing")
        // a choice from darktable's list
        text("pixel interpolator (warp)").scrollAndClick()
        compose.onAllNodesWithText("lanczos2").onLast().performClick(); compose.waitForIdle()
        assertEquals("lanczos2", prefs.desktop.pixelInterpolatorWarp)
        text("pixel interpolator (scaling)").scrollAndClick()
        compose.onAllNodesWithText("bilinear").onLast().performClick(); compose.waitForIdle()
        assertEquals("bilinear", prefs.desktop.pixelInterpolatorScaling)
        text("always use LittleCMS 2 to apply output color profile").scrollAndClick()
        text("detect monochrome previews").scrollAndClick()
        // owner, 20 Dec 2026: the mask indicator is no longer a setting, and the built-in presets' order is chosen in the
        // presets menu
        for (gone in listOf("show mask indicator in module headers", "sort built-in presets first", "hide built-in presets for processing modules"))
            assertTrue(gone, compose.onAllNodesWithText(gone).fetchSemanticsNodes().isEmpty())
        val d = prefs.desktop
        assertTrue(d.forceLcms2 && d.detectMonochrome)
        // what darktable gets
        val conf = d.engineConf().toMap()
        assertEquals("lanczos2", conf[DesktopPrefs.WARP])
        assertEquals("bilinear", conf[DesktopPrefs.SCALING])
        assertEquals("true", conf[DesktopPrefs.LCMS2])
        text("image information line").performScrollTo()
        shot("phone-x8-02-editing-modules-info-line")
        text("position of the image information line").scrollAndClick()
        compose.onAllNodesWithText("hidden").onLast().performClick(); compose.waitForIdle()
        assertEquals(InfoLinePosition.HIDDEN, prefs.desktop.infoPosition)
    }

    @Test fun libraryPageSetsSidecarsRatingAndSecurity() {
        settings(SettingsCategory.LIBRARY)
        text("XMP sidecar files").performScrollTo()
        shot("phone-x8-03-library-xmp")
        text("create XMP files").scrollAndClick()
        compose.onAllNodesWithText("on import").onLast().performClick(); compose.waitForIdle()
        assertEquals(CreateXmp.ON_IMPORT, prefs.desktop.createXmp)
        text("store XMP tags in compressed format").scrollAndClick()
        compose.onAllNodesWithText("never").onLast().performClick(); compose.waitForIdle()
        assertEquals("never", prefs.desktop.compressXmp)
        text("rating an image one star twice will not zero out the rating").scrollAndClick()
        assertTrue(prefs.desktop.ratingOneDoubleTap)
        text("ask before deleting a tag").scrollAndClick()
        text("ask before exporting in overwrite mode").scrollAndClick()
        assertEquals(AskBefore(deleteTag = false, exportOverwrite = false), prefs.desktop.ask)
        text("ask before removing images from the library").performScrollTo()
        shot("phone-x8-04-library-security")
    }

    @Test fun searchFindsDesktopPreferences() {
        val nav = SettingsNav()
        nav.query = "interpolator"
        compose.setContent { DtTheme(DtTokens.load(Skin.DARKTABLE)) { SettingsScreen(SettingsUi(prefs = prefs), SettingsActions(), nav = nav) } }
        compose.waitForIdle()
        text("pixel interpolator (warp)").assertExists()
        text("pixel interpolator (scaling)").assertExists()
        shot("phone-x8-05-search")
    }

    // ------------------------------------------------------------------ the lighttable honours "ask before"

    private var lt by mutableStateOf(base)
    private val calls = ArrayList<String>()

    private fun lighttable(start: LighttableUi) {
        lt = start
        val a = LighttableActions(
            onSelect = { s, m -> lt = lt.copy(selection = s, multiSelect = m) },
            onRemove = { l -> calls += "remove ${l.size}" },
            onCopyFiles = { l -> calls += "copy ${l.size}" },
            onMoveFiles = { l -> calls += "move ${l.size}" },
        )
        compose.setContent {
            DtTheme(DtTokens.load(Skin.DARKTABLE)) { LighttableScreen(lt, a) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } }
        }
        compose.waitForIdle()
    }

    private val two get() = setOf(rows[0].key, rows[1].key)

    @Test fun removeAsksByDefault() {
        lighttable(base.copy(rightOpen = true, rightModules = setOf(RightModule.ACTIONS), selection = two, multiSelect = true))
        compose.onAllNodesWithText("remove").onFirst().scrollAndClick()
        text("remove 2 photos from the library?").assertExists()
        assertTrue(calls.isEmpty())
        shot("phone-x8-06-remove-question")
        compose.onAllNodesWithText("remove").onLast().performClick(); compose.waitForIdle()
        assertEquals(listOf("remove 2"), calls)
    }

    @Test fun askBeforeOffRunsAtOnce() {
        lighttable(base.copy(rightOpen = true, rightModules = setOf(RightModule.ACTIONS), selection = two, multiSelect = true,
            ask = AskBefore(remove = false, copy = false, move = false)))
        compose.onAllNodesWithText("remove").onFirst().scrollAndClick()
        text("copy...").scrollAndClick()
        text("move...").scrollAndClick()
        compose.waitForIdle()
        assertEquals(listOf("remove 2", "copy 2", "move 2"), calls)
        assertTrue("no question shown", compose.onAllNodesWithText("Move 2 photos?").fetchSemanticsNodes().isEmpty())
    }

    // ------------------------------------------------------------------ the tag dictionary

    @Test fun tagDeleteWithoutQuestion() {
        val photos = listOf(LibraryImage(path = "/p/IMG_1.CR2", xmpPath = "/p/IMG_1.CR2.xmp", folder = "/p", fileName = "IMG_1.CR2",
            format = "cr2", size = 1, fileMtime = 1, tags = listOf("places|Asia")))
        val ui = TagDictionaryUi(tags = TagDictionary.build(photos, emptyMap(), emptyMap()), askDelete = false)
        val a = TagDictionaryActions(onDelete = { p, sub -> calls += "delete $p $sub" }, photosWith = { _, _ -> 1 })
        compose.setContent { DtTheme(DtTokens.load(Skin.DARKTABLE)) { TagDictionaryPage(ui, a) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("tag places|Asia").performTouchInput { longClick() }; compose.waitForIdle()
        text("delete tag").scrollAndClick()
        assertEquals(listOf("delete places|Asia false"), calls)
        assertTrue(compose.onAllNodesWithText("delete tag").fetchSemanticsNodes().isEmpty())
    }
}
