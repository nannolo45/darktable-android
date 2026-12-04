// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P8k: the key screens of the UI consistency pass, in both skins (dark), so the same names can be compared before
 * and after (docs/design/ui-consistency.md lists them). Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8kLighttableScreenshotTest : P8a2LighttableBase() {
    private val tokensState = mutableStateOf(DtTokens.load())
    private val uiState = mutableStateOf(LighttableUi())
    private var started = false

    private fun snap(tokens: DtTokens, name: String, ui: LighttableUi) {
        tokensState.value = tokens; uiState.value = ui
        if (!started) {
            started = true
            compose.setContent {
                DtTheme(tokensState.value) {
                    LighttableScreen(uiState.value, LighttableActions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    @Test fun keyLighttableScreens() {
        for (skin in Skin.entries) {
            val t = DtTokens.load(skin)
            val k = skin.key
            snap(t, "phone-p8k-01-grid-$k", base)
            snap(t, "phone-p8k-02-selection-$k", base.copy(selection = setOf(rows[0].key, rows[3].key), multiSelect = true))
            snap(t, "phone-p8k-03-left-drawer-$k", base.copy(leftOpen = true))
            snap(t, "phone-p8k-04-right-drawer-$k", base.copy(rightOpen = true, selection = setOf(rows[2].key)))
            snap(t, "phone-p8k-05-sheet-base-$k", base.copy(selection = setOf(rows[0].key, rows[3].key), multiSelect = true))
            compose.onNodeWithContentDescription("more actions on the selection").performClick()
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p8k-05-sheet-$k.png").path)
            compose.onNodeWithText("close").performClick()
            compose.waitForIdle()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P8kSettingsScreenshotTest : P8a2LighttableBase() {
    @Test fun settingsBothSkins() {
        val tok = mutableStateOf(DtTokens.load())
        compose.setContent { DtTheme(tok.value) { SettingsScreen(SettingsUi(prefs = AppPrefs()), SettingsActions()) } }
        for (skin in Skin.entries) {
            tok.value = DtTokens.load(skin)
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p8k-06-settings-${skin.key}.png").path)
        }
    }
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P8kDarkroomScreenshotTest : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    @Test fun darktableModuleOpen() {
        val c = show { toggleExpanded(exposure) }
        settle(c)
        capture("phone-p8k-07-darkroom-module-darktable")
    }

    @Test fun darktableMoreMenu() {
        val c = show { setOverlay(Overlay.HostMenu) }
        settle(c)
        capture("phone-p8k-08-darkroom-more-darktable")
    }

    @Test fun modernModuleOpen() {
        val c = show(tokens = l1, group = null)
        val g = groupOf(c, "exposure")
        compose.onNodeWithContentDescription("group ${c.state.value.layout.groups[g.index].name}", substring = true).performClick()
        compose.waitForIdle()
        row("exposure").performClick()
        settle(c)
        capture("phone-p8k-07-darkroom-module-modern")
    }

    @Test fun modernMoreMenu() {
        val c = show(tokens = l1, group = null) { setOverlay(Overlay.HostMenu) }
        settle(c)
        capture("phone-p8k-08-darkroom-more-modern")
    }
}
