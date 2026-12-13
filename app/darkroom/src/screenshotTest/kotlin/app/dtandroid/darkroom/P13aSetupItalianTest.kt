// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P13a-1 (2.12): the whole setup in Italian on a narrow phone, each step checked for cut-off text (the test fails
 * with the list of texts that do not fit), in the panels layout (darktable) and in the phone darkroom's (modern).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13aSetupItalianTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = org.junit.rules.TemporaryFolder()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun flow(skin: Skin) {
        Dt10n.use("it")
        var ui by mutableStateOf(setupSample(skin))
        // brief P13b-2: with the pictures (their texts are pictures, not checked; the captions and sentences are)
        val dr = TestSetup.controller(tmp.root).first
        compose.setContent { DtTheme(DtTokens.load(skin)) { StillSetup(ui, SetupActions(), dr) } }
        for ((i, s) in SetupStep.list().withIndex()) {
            ui = ui.copy(step = s)
            compose.settleSetup(dr)
            compose.onNodeWithContentDescription("setup step ${s.key}").assertExists()
            val name = "phone-it-${skin.key}-p13a-setup-${i + 1}-${s.key}"
            compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
            compose.assertNoCutOff(outDir, name)
        }
    }

    @Test fun wholeFlowDarktable() {
        flow(Skin.DARKTABLE)
        // the last page, in Italian
        compose.onNodeWithText("fammi fare un giro").assertExists()
        compose.onNodeWithText("salta il giro").assertExists()
    }

    @Test fun wholeFlowModern() = flow(Skin.MODERN)
}
