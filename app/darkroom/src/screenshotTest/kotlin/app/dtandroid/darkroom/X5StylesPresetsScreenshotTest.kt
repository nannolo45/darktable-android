// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.key
import app.dtandroid.engine.api.Style
import app.dtandroid.engine.api.StyleItem
import app.dtandroid.schema.Control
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
 * Brief X5 in the lighttable at 360 dp: the styles module with "create duplicate" and "export…", a style's page opened by
 * a long press (content, preview switch, apply, edit, duplicate, export), the edit and export sheets. One setContent per
 * test; the screen shows a state the test changes. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
class X5LighttableStylesScreenshotTest : P8a2LighttableBase() {
    private var ui by mutableStateOf(LighttableUi())
    private var actions by mutableStateOf(LighttableActions())
    private var started = false

    private fun item(num: Int, op: String, enabled: Boolean = true) = StyleItem(num, op, 0, "", enabled, 1, 14, null)
    private val details = listOf(
        Style("film|warm", "a warm look", true, listOf(item(0, "exposure"), item(1, "colorbalancergb"), item(2, "vignette", enabled = false)), true),
        Style("film|cold", "", false, listOf(item(0, "temperature")), true),
        Style("bw", "black and white", true, listOf(item(0, "colorbalancergb")), true),
    )

    private fun snap(name: String, u: LighttableUi, a: LighttableActions = actions) {
        ui = u; actions = a
        if (!started) {
            started = true
            compose.setContent { DtTheme(DtTokens.load()) { LighttableScreen(ui, actions) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } } }
        }
        shot(name)
    }

    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage(File(outDir, "$name.png").path) }

    private val stylesUi get() = base.copy(rightOpen = true, selection = setOf(rows[1].key, rows[2].key), rightModules = setOf(RightModule.STYLES),
        styles = details.map { it.name }, styleDetails = details)

    @Test fun duplicateToggleAndStylePage() {
        var dup = 0
        var preview: String? = null
        var applied: Pair<Int, String>? = null
        snap("phone-x5-01-styles-module", stylesUi, LighttableActions(onStyleDuplicate = { dup++ }, onStylePreview = { n, _ -> preview = n },
            onApplyStyle = { l, n -> applied = l.size to n }))
        compose.onNodeWithText("create duplicate").performScrollTo().performClick()
        assertEquals(1, dup)
        snap("phone-x5-02-duplicate-on", stylesUi.copy(styleDuplicate = true))
        compose.onNodeWithText("bw").assertExists()
        // a long press opens the style's page; the preview is asked for the first photo acted on
        compose.onNodeWithContentDescription("apply style bw").performScrollTo().performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("apply to 2").assertExists()
        compose.onNodeWithText("edit…").assertExists()
        compose.onNodeWithContentDescription("style preview").assertExists()
        assertEquals("bw", preview)
        shot("phone-x5-03-style-page")
        compose.onNodeWithText("apply to 2").performScrollTo().performClick()
        assertEquals(2 to "bw", applied)
    }

    @Test fun editAndExportSheets() {
        var exported: List<String>? = null
        snap("phone-x5-04-styles", stylesUi, LighttableActions(onExportStyles = { exported = it }))
        compose.onNodeWithContentDescription("style folder film closed").performScrollTo().performClick()
        compose.onNodeWithContentDescription("apply style film|warm").performScrollTo().performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("edit…").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("edit style film | warm").assertExists()
        compose.onNodeWithText("module order").assertExists()
        shot("phone-x5-05-edit-style")
        compose.onNodeWithText("create duplicate (save as a new style)").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("a new style is made from the ticked modules; this style stays as it is").assertExists()
        shot("phone-x5-06-edit-style-duplicate")
        compose.onNodeWithText("cancel").performScrollTo().performClick()
        compose.waitForIdle()
        // the module's "export…": every style can be ticked
        compose.onNodeWithText("close").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("export…").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("export styles").assertExists()
        compose.onNodeWithText("select all").performClick()
        compose.waitForIdle()
        shot("phone-x5-07-export-styles")
        compose.onNodeWithText("export 3").performScrollTo().performClick()
        assertEquals(details.map { it.name }, exported)
    }
}

/** Brief X5 in the darkroom: the edit preset sheet, the edit and export style sheets, a style's page with its preview. */
abstract class X5DarkroomScreens : ScreenshotBase() {
    private val exposure = InstanceKey("exposure", 0)

    protected fun presetEdit(name: String) {
        val c = show {
            toggleExpanded(exposure)
            stylesPresets.loadPresets(exposure)
            stylesPresets.storePreset(exposure, "soft", "a test preset")
            stylesPresets.setNote(null)
            setOverlay(Overlay.Presets(exposure))
            stylesPresets.setPage(SpPage.PresetEdit("soft"))
        }
        settle(c)
        compose.onNodeWithText("edit preset soft").assertExists()
        compose.onNodeWithText("auto apply this preset to matching images").assertExists()
        compose.onNodeWithText("model").assertDoesNotExist()
        capture("$name-x5-01-edit-preset")
        // desktop's dialog shows the conditions once auto apply or "only show" is ticked
        compose.onNodeWithText("only show this preset for matching images").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("model").assertExists()
        compose.onNode(hasText("format") and hasAnyAncestor(hasScrollAction()), useUnmergedTree = true).performScrollTo()
        compose.waitForIdle()
        capture("$name-x5-02-edit-preset-format")
    }

    protected fun styleSheets(name: String) {
        val c = show(filmstrip = layout == DarkroomLayout.TABLET) {
            val slider = TestSetup.schema.modules.getValue("exposure").allControls().filterIsInstance<Control.Slider>().first { it.label == "exposure" }
            setSlider(exposure, slider.binding, 0.9, false)
            stylesPresets.loadStyles()
            stylesPresets.createStyle("film|warm", "a warm look", null)
            stylesPresets.createStyle("bw", "", null)
            stylesPresets.setNote(null)
            setOverlay(Overlay.Styles)
            stylesPresets.setPage(SpPage.StyleDetail("film|warm"))
        }
        settle(c)
        compose.onNodeWithContentDescription("style preview").assertExists()
        val end = System.currentTimeMillis() + 10_000
        while (c.l1Styles.state.value.thumbs.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(10)
        settle(c)
        capture("$name-x5-03-style-detail-preview")
        c.stylesPresets.setPage(SpPage.StyleEdit("film|warm"))
        settle(c)
        compose.onNodeWithText("edit style film | warm").assertExists()
        capture("$name-x5-04-edit-style")
        c.stylesPresets.setPage(SpPage.StyleExport())
        settle(c)
        compose.onNodeWithText("export styles").assertExists()
        assertTrue(c.stylesPresets.state.value.page is SpPage.StyleExport)
        capture("$name-x5-05-export-styles")
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneX5Screenshots : X5DarkroomScreens() {
    override val layout = DarkroomLayout.PHONE

    @Test fun presetEdit() = presetEdit("phone")
    @Test fun styleSheets() = styleSheets("phone")
}

@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletX5Screenshots : X5DarkroomScreens() {
    override val layout = DarkroomLayout.TABLET

    @Test fun presetEdit() = presetEdit("tablet")
    @Test fun styleSheets() = styleSheets("tablet")
}
