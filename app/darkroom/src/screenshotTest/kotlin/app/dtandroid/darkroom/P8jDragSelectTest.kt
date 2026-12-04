// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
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
 * Brief P8j item 1: drag to select as the phone's touch pipeline delivers it: down, the finger held (with the small
 * moves a real finger makes) past the long-press time WITHOUT lifting, then moves in small steps, then up; on the real
 * screen composable, hosted as the app hosts it (new actions at every recomposition, the tap stored in the state).
 *
 * [aDragSurvivesAHandlerRestart]: Compose restarts a pointer handler mid-gesture when the density or the view
 * configuration changes (SuspendingPointerInputModifierNodeImpl.onViewConfigurationChange / onDensityChange); a
 * restarted handler sees only moves. P8i's handler then ignored the finger until it was lifted: the long press selected
 * the first photo and the drag selected nothing, as on the phone. Run against P8i's Lighttable.kt it fails (log in
 * docs/experiments/p8j-results/).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8jDragSelectTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(base)
    private var tapped: String? = null
    private var leftOpened = false
    /** bumped at every selection change when [restartOnSelect]: a new view configuration, so every handler restarts */
    private var generation by mutableIntStateOf(0)
    private var restartOnSelect = false

    private fun setUp() {
        compose.setContent {
            DtTheme(DtTokens.load()) {
                val base = LocalViewConfiguration.current
                val vc = remember(generation) { object : ViewConfiguration by base {} }
                CompositionLocalProvider(LocalViewConfiguration provides vc) {
                    // as LighttablePage: a new LighttableActions at each recomposition; the tap is stored in the state
                    LighttableScreen(ui, LighttableActions(
                        onTap = { r -> tapped = r.key; ui = ui.copy(message = null) },
                        onSelect = { s, m -> ui = ui.copy(selection = s, multiSelect = m); if (restartOnSelect) generation++ },
                        onLeft = { if (it) leftOpened = true },
                    )) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun centre(r: DpRect, grid: DpRect) = with(compose.density) {
        Offset(((r.left + r.right) / 2 - grid.left).toPx(), ((r.top + r.bottom) / 2 - grid.top).toPx())
    }

    /** down on [from], held with small moves past the long press, then [steps] small moves to [to]; no up */
    private fun holdAndDrag(from: String, to: String, steps: Int = 12) {
        val grid = compose.onNodeWithContentDescription("lighttable grid").getBoundsInRoot()
        val a = centre(compose.onNodeWithContentDescription("photo $from").getBoundsInRoot(), grid)
        val b = centre(compose.onNodeWithContentDescription("photo $to").getBoundsInRoot(), grid)
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(a)
            val hold = viewConfiguration.longPressTimeoutMillis + 100
            var t = 0L
            var k = 0
            while (t < hold) { advanceEventTime(40); t += 40; moveTo(a + Offset(if (k++ % 2 == 0) 1f else -1f, 0.5f)) }
            for (i in 1..steps) { advanceEventTime(16); moveTo(a + (b - a) * (i / steps.toFloat())) }
        }
        compose.waitForIdle()
    }

    private fun up() {
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput { up() }
        compose.waitForIdle()
    }

    private fun keys(vararg n: Int) = n.map { rows[it - 1].key }.toSet()

    @Test fun aRealTouchSequenceSelectsTheRange() {
        setUp()
        holdAndDrag("IMG_0001.CR2", "IMG_0006.CR2")
        assertEquals(rows[0].key, tapped)
        assertEquals(keys(1, 2, 3, 4, 5, 6), ui.selection)
        up()
        assertEquals(keys(1, 2, 3, 4, 5, 6), ui.selection)
        assertTrue(ui.multiSelect)
        assertEquals("a drag to select from the left column never opens the left drawer", false, leftOpened)
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8j-01-drag-real-sequence.png").path)
    }

    @Test fun aDragSurvivesAHandlerRestart() {
        restartOnSelect = true
        setUp()
        holdAndDrag("IMG_0002.CR2", "IMG_0007.CR2")
        assertEquals("the drag goes on after the handler restarted", keys(2, 3, 4, 5, 6, 7), ui.selection)
        up()
        assertEquals(keys(2, 3, 4, 5, 6, 7), ui.selection)
        // the next gesture starts afresh: a tap toggles (multi-select)
        restartOnSelect = false
        holdAndDrag("IMG_0009.CR2", "IMG_0010.CR2", steps = 4)
        up()
        assertEquals(keys(2, 3, 4, 5, 6, 7, 9, 10), ui.selection)
    }

    @Test fun aQuickSwipeStillScrollsAndSelectsNothing() {
        setUp()
        val grid = compose.onNodeWithContentDescription("lighttable grid").getBoundsInRoot()
        val a = centre(compose.onNodeWithContentDescription("photo IMG_0010.CR2").getBoundsInRoot(), grid)
        compose.onNodeWithContentDescription("lighttable grid").performTouchInput {
            down(a); for (i in 1..10) { advanceEventTime(16); moveTo(a + Offset(0f, -30f * i)) }; up()
        }
        compose.waitForIdle()
        assertEquals(emptySet<String>(), ui.selection)
    }
}
