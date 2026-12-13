// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.GeoUi
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.MapActions
import app.dtandroid.darkroom.ui.MapScreen
import app.dtandroid.darkroom.ui.MapUi
import app.dtandroid.darkroom.ui.PrintActions
import app.dtandroid.darkroom.ui.PrintScreen
import app.dtandroid.darkroom.ui.PrintUi
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.SlideshowScreen
import app.dtandroid.darkroom.ui.X9Actions
import app.dtandroid.darkroom.ui.X9Ui
import app.dtandroid.darkroom.ui.key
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
 * Brief X9: the slideshow's controls, the map (markers, settings sheet, set location), the geotagging module of the
 * lighttable's right panel (with a GPX file's matches) and the print screen. The map's tiles are the plain stand-in (no
 * network in tests). One setContent per test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class X9ScreenshotTest : P8a2LighttableBase() {
    private val calls = ArrayList<String>()
    private val tokens get() = DtTokens.load(Skin.DARKTABLE)
    private fun snap(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }
    private val swatch: @androidx.compose.runtime.Composable (app.dtandroid.library.LibraryImage, Modifier) -> Unit =
        { r, m -> Box(m.background(if (r.version > 0) DtTheme.colors.surround else DtTheme.colors.sliderTrack)) }

    // three photos in Lugano's harbour, one in Zurich
    private val located = rows.take(6).mapIndexed { i, r ->
        when (i) {
            0 -> r.copy(latitude = 46.0037, longitude = 8.9511)
            1 -> r.copy(latitude = 46.0039, longitude = 8.9514)
            2 -> r.copy(latitude = 46.0041, longitude = 8.9509)
            3 -> r.copy(latitude = 47.3769, longitude = 8.5417)
            else -> r
        }
    }

    @Test fun slideshowControlsStepPauseAndDelay() {
        var show by mutableStateOf(Slideshow(rows.take(5).map { it.key }, index = 1, playing = false))
        compose.setContent {
            DtTheme(tokens) {
                Box(Modifier.fillMaxSize()) {
                    SlideshowScreen(show, rows.associateBy { it.key }, swatch, onChange = { show = it }, onClose = { calls += "close" }, controls = true)
                }
            }
        }
        compose.onNodeWithContentDescription("step forward").performClick()
        compose.waitForIdle()
        assertEquals(2, show.index)
        compose.onNodeWithContentDescription("slow down").performClick()
        compose.onNodeWithContentDescription("slow down").performClick()
        compose.waitForIdle()
        assertEquals(7, show.delay)
        compose.onNodeWithContentDescription("speed up").performClick()
        compose.waitForIdle()
        assertEquals(6, show.delay)
        snap("x9_slideshow_controls")
        compose.onNodeWithContentDescription("exit slideshow").performClick()
        assertEquals(listOf("close"), calls)
    }

    @Test fun mapMarkersGroupAndSettingsSheet() {
        var ui by mutableStateOf(MapUi(photos = located.take(4), filmstrip = located, selection = setOf(located[4].key)))
        compose.setContent {
            DtTheme(tokens) {
                MapScreen(ui, MapActions(onSettings = { s -> ui = ui.copy(settings = s); calls += "settings ${s.showOsd}" }),
                    thumbnail = swatch, settingsOpen = true)
            }
        }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithContentDescription("map marker", substring = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText(app.dtandroid.schema.Dt10n.tr("show OSD")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("settings false"), calls)
        compose.onNodeWithContentDescription("map attribution").assertExists()
        snap("x9_map_settings")
    }

    @Test fun mapLongPressSetsTheLocationOfTheSelection() {
        val ui = MapUi(photos = located.take(4), filmstrip = located, selection = setOf(located[4].key, located[5].key))
        compose.setContent {
            DtTheme(tokens) {
                MapScreen(ui, MapActions(onSetLocation = { keys, la, lo -> calls += "set ${keys.size} ${la in -90.0..90.0 && lo in -180.0..180.0}" }), thumbnail = swatch)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("map tiles").performTouchInput { longClick(center) }
        compose.waitForIdle()
        compose.onNodeWithText(AppTextFor.x9SetN(2)).performClick()
        compose.waitForIdle()
        assertEquals(listOf("set 2 true"), calls)
        snap("x9_map_markers")
    }

    @Test fun geotaggingPanelAndGpxMatches() {
        val gpx = Gpx.parse("""<?xml version="1.0"?><gpx version="1.1" creator="test"><trk><name>harbour walk</name><trkseg>
            <trkpt lat="46.0" lon="8.95"><time>2024-05-18T08:00:00Z</time></trkpt>
            <trkpt lat="46.01" lon="8.96"><time>2024-05-18T09:00:00Z</time></trkpt>
            </trkseg></trk></gpx>""")!!
        val ui = base.copy(rightOpen = true, rightModules = setOf(RightModule.GEOTAGGING), info = rows[0], selection = setOf(rows[0].key, rows[1].key),
            x9 = X9Ui(GeoUi(zone = "Europe/Zurich", gpxName = "harbour.gpx", gpx = gpx)))
        compose.setContent {
            DtTheme(tokens) {
                LighttableScreen(ui, LighttableActions(x9 = X9Actions(onPickGpx = { calls += "pick" },
                    onApplyGpx = { list, _ -> calls += "gpx ${list.size}" })), thumbnail = swatch)
            }
        }
        compose.onNodeWithContentDescription("apply GPX").performScrollTo().performClick()
        assertEquals(listOf("pick"), calls)
        compose.onNodeWithContentDescription("geo date time").performScrollTo()
        snap("x9_geotagging_panel")
        compose.onNodeWithContentDescription("GPX matches").performScrollTo().performClick()
        compose.waitForIdle()
        // 10:01 and 10:02 in Zurich (summer time, UTC+2) are 08:01 and 08:02 UTC: both on the track
        compose.onNode(hasContentDescription("gpx matched")).assertExists()
        snap("x9_geotagging_gpx")
        compose.onNodeWithText(app.dtandroid.schema.Dt10n.tr("apply geo-location")).performClick()
        compose.waitForIdle()
        assertEquals(listOf("pick", "gpx 2"), calls)
    }

    @Test fun printScreenLayoutAndPrint() {
        var ui by mutableStateOf(PrintUi(photos = rows.take(1), styles = listOf("film|warm")))
        compose.setContent {
            DtTheme(tokens) {
                PrintScreen(ui, PrintActions(onSettings = { ui = ui.copy(settings = it) }, onPrint = { calls += "print ${ui.settings.landscape} ${ui.settings.align}" }),
                    thumbnail = swatch)
            }
        }
        compose.onNodeWithContentDescription("orientation").performScrollTo().performClick()
        compose.onNodeWithContentDescription("alignment 1").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(ui.settings.landscape)
        assertEquals(0, ui.settings.align)
        compose.onNodeWithContentDescription("print page").performScrollTo()
        snap("x9_print_screen")
        compose.onNodeWithText(app.dtandroid.schema.Dt10n.tr("print")).performClick()
        assertEquals(listOf("print true 0"), calls)
    }
}

/** the set-location button's text as the screen builds it (English resources in tests) */
private object AppTextFor {
    fun x9SetN(n: Int) = "set the location of $n selected photos"
}
