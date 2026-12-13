// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.schema.PickSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief X6 on the phone: the photo menu's new items, the view sheet, guides and the scope box over the photo (a tap on
 * the scope shows the next one), the engine's clipping and focus peaking marks (the fake engine's stand-ins), colour
 * assessment, and the global colour picker (its sheet with samples, and a tap on the photo picking a point). One
 * setContent per test.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class X6ViewAidsScreenshotTest : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!cond() && System.currentTimeMillis() < end) { compose.waitForIdle(); Thread.sleep(10) }
        assertTrue("timed out: $what", cond())
    }

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test fun photoMenuHasViewAndColourPicker() {
        val c = show { setOverlay(Overlay.HostMenu) }
        assertTrue("view…", has("view…"))
        assertTrue("colour picker…", has("colour picker…"))
        capture("phone-x6-01-photo-menu")
        assertEquals(Overlay.HostMenu, c.state.value.overlay)
    }

    @Test fun viewSheet() {
        show {
            updateViewAids { it.copy(rawOn = true, clipOn = true, guidesOn = true, guide = GuideType.GRID) }
            setOverlay(Overlay.ViewAids)
        }
        for (t in listOf("raw overexposed indicator", "clipping indicator", "guides", "clipping preview mode", "full gamut", "horizontal lines"))
            assertTrue(t, has(t))
        capture("phone-x6-02-view-sheet")
    }

    @Test fun guidesAndScopeOnThePhoto() {
        val c = show { updateViewAids { it.copy(guidesOn = true, guide = GuideType.GOLDEN_MEAN, overlayColor = OverlayColor.YELLOW, scopeOn = true) } }
        waitUntil("clean preview") { c.cleanPreview.value != null }
        settle(c)
        capture("phone-x6-03-guides-histogram")
        compose.onNodeWithContentDescription("scope").performClick()
        waitUntil("waveform") { c.viewAids.prefs.value.scopeMode == ScopeMode.WAVEFORM }
        c.updateViewAids { it.copy(scopeMode = ScopeMode.VECTORSCOPE, vectorType = VectorType.RYB, harmony = Harmony.TRIAD, guide = GuideType.THIRDS) }
        settle(c)
        capture("phone-x6-04-thirds-vectorscope-harmony")
    }

    @Test fun clippingAndFocusPeaking() {
        val c = show { updateViewAids { it.copy(clipOn = true, clipMode = ClipMode.ANY_RGB, clipUpper = 80.0, focusPeaking = true) } }
        assertNotNull(c.state.value.preview)
        capture("phone-x6-05-clipping-focus-peaking")
    }

    @Test fun colourAssessment() {
        show { updateViewAids { it.copy(assessment = true) } }
        capture("phone-x6-06-colour-assessment")
    }

    @Test fun colourPickerSheetAndTap() {
        val c = show {
            updateGlobalPicker {
                it.copy(live = PickSelection(area = listOf(0.2, 0.2, 0.5, 0.6)),
                    samples = listOf(PickSelection(point = listOf(0.7, 0.3)), PickSelection(area = listOf(0.1, 0.6, 0.3, 0.9))))
            }
            updateViewAids { it.copy(pickerMode = PickerMode.LAB) }
            setOverlay(Overlay.ColorPicker)
        }
        waitUntil("clean preview") { c.cleanPreview.value != null }
        settle(c)
        assertTrue(has("add sample"))
        capture("phone-x6-07-colour-picker-sheet")
        // armed with the sheet closed: a tap on the photo picks a point there, the values on top of the photo
        c.setOverlay(null)
        c.updateGlobalPicker { it.copy(armed = true, live = null) }
        settle(c)
        compose.onNodeWithContentDescription("photo").performTouchInput { down(center); up() }
        waitUntil("a point") { c.viewAids.picker.value.live?.point != null }
        settle(c)
        capture("phone-x6-08-colour-picker-armed")
    }
}
