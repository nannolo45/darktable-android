// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.key
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.schema.Dt10n
import app.dtandroid.schema.SchemaLoader
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P9m: the lighttable with its drawers and the import parameters sheet in Italian, each checked for cut-off text
 * (the test fails with the list of texts that do not fit).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w390dp-h844dp-port-xhdpi")
class P9mItalianLighttableTest : P8a2LighttableBase() {
    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun show(name: String, ui: app.dtandroid.darkroom.ui.LighttableUi, steps: () -> Unit = {}) {
        Dt10n.use("it")
        compose.setContent {
            DtTheme(DtTokens.load()) { LighttableScreen(ui, LighttableActions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } }
        }
        compose.waitForIdle()
        steps()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
        compose.assertNoCutOff(outDir, name)
    }

    @Test fun gridAndLeftDrawer() = show("phone-it-p9m-03-lighttable-left",
        base.copy(leftOpen = true, leftModules = setOf(LeftModule.COLLECTIONS, LeftModule.RECENT, LeftModule.IMPORT)))

    @Test fun rightDrawer() = show("phone-it-p9m-04-lighttable-right",
        base.copy(rightOpen = true, selection = setOf(rows[0].key, rows[1].key), rightModules = setOf(RightModule.ACTIONS, RightModule.HISTORY, RightModule.STYLES, RightModule.TAGGING)))

    @Test fun importParametersSheet() = show("phone-it-p9m-05-import-parameters",
        base.copy(leftOpen = true, leftModules = setOf(LeftModule.IMPORT))) {
        compose.onNodeWithText("parametri…").performClick()
    }
}

/** Brief P9m: a darkroom module in Italian: darktable's own labels from its translation table, the app's from `values-it`. */
@Config(sdk = [35], qualifiers = "it-w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P9mItalianDarkroomTest : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE
    @After fun english() { Dt10n.use("en"); AppText.clear() }

    @Test fun expandedExposure() {
        Dt10n.use("it")
        val itSchema = SchemaLoader.fromResources()
        val c = show { schema = itSchema; toggleExpanded(InstanceKey("exposure", 0)) }
        settle(c)
        assertTrue(compose.onAllNodesWithText("Esposizione").fetchSemanticsNodes().isNotEmpty())
        capture("phone-it-p9m-06-darkroom-exposure")
        compose.assertNoCutOff(File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots"), "darkroom-exposure")
    }
}
