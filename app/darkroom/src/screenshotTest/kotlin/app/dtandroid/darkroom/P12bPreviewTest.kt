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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LtPreview
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * P12b: the lighttable's full-screen preview: "preview full screen" in the selection's "more" menu opens it on the
 * selected photo over the whole collection; it shows the name and "n / total", a swipe goes to the next photo, a star
 * rates the photo shown, ✕ closes it. With several photos selected it moves through those only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P12bPreviewTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private var rated: Pair<String, Int>? = null

    private fun setUp(skin: Skin, selection: Set<String>) {
        ui = base.copy(selection = selection, multiSelect = selection.size > 1, rightModules = emptySet())
        compose.setContent {
            DtTheme(DtTokens.load(skin)) {
                LighttableScreen(ui, LighttableActions(
                    onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m) },
                    onPreview = { p -> ui = ui.copy(preview = p) },
                    onRate = { l, n -> rated = l.single().key to n },
                )) { r, m -> Box(m.background(if (r.rating % 2 == 0) DtTheme.colors.sliderTrack else DtTheme.colors.accent)) }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    private fun fromTheMenu(skin: Skin) {
        setUp(skin, setOf(rows[2].key))
        compose.onNodeWithContentDescription("more actions on the selection").performClick(); compose.waitForIdle()
        compose.onNodeWithText("preview full screen").performClick(); compose.waitForIdle()
        assertEquals(LtPreview(rows.map { it.key }, 2), ui.preview)
        compose.onNodeWithContentDescription("full preview").assertExists()
        compose.onNodeWithText("IMG_0003.CR2").assertExists()
        compose.onNodeWithText("3 / ${rows.size}").assertExists()
        shot("phone-p12b-${skin.key}-01-preview")
        // a swipe: the next photo
        compose.onNodeWithContentDescription("full preview").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNodeWithText("4 / ${rows.size}").assertExists()
        compose.onNodeWithText("IMG_0004.CR2").assertExists()
        // a star rates the photo shown
        compose.onNodeWithContentDescription("preview rate 2").performClick(); compose.waitForIdle()
        assertEquals(rows[3].key to (if (rows[3].rating == 2) 0 else 2), rated)
        // ✕ closes
        compose.onNodeWithContentDescription("close preview").performClick(); compose.waitForIdle()
        assertNull(ui.preview)
        compose.onNodeWithContentDescription("full preview").assertDoesNotExist()
    }

    @Test fun fromTheMenuDarktableSkin() = fromTheMenu(Skin.DARKTABLE)
    @Test fun fromTheMenuModernSkin() = fromTheMenu(Skin.MODERN)

    @Test fun severalSelectedMovesThroughTheSelectionOnly() {
        setUp(Skin.DARKTABLE, setOf(rows[1].key, rows[5].key, rows[8].key))
        compose.onNodeWithContentDescription("more actions on the selection").performClick(); compose.waitForIdle()
        compose.onNodeWithText("preview full screen").performClick(); compose.waitForIdle()
        val p = ui.preview!!
        assertEquals(listOf(rows[1].key, rows[5].key, rows[8].key), p.keys)
        compose.onNodeWithText("1 / 3").assertExists()
        shot("phone-p12b-darktable-02-selection")
    }
}
