// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.onRoot
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode
import app.dtandroid.ui.theme.Variant
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Brief P12a: the sumi and soft themes and the dark / mid grey / light variants of every theme. The settings
 * interface page (theme and variant chosen apart) and the lighttable grid, once per theme and variant. Example data only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P12aLighttableThemesScreenshotTest : P8a2LighttableBase() {
    @Test fun gridEveryThemeAndVariant() {
        val tok = mutableStateOf(DtTokens.load())
        val ui = mutableStateOf(LighttableUi())
        compose.setContent {
            DtTheme(tok.value) { LighttableScreen(ui.value, LighttableActions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } }
        }
        for (skin in Skin.entries) for (v in Variant.entries) {
            tok.value = DtTokens.load(skin, v)
            ui.value = base.copy(selection = setOf(rows[0].key), rightOpen = false)
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p12a-grid-${skin.key}-${v.name.lowercase()}.png").path)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1100dp-port-xhdpi")
class P12aSettingsThemesScreenshotTest : P8a2LighttableBase() {
    @Test fun interfacePageEveryThemeAndVariant() {
        val tok = mutableStateOf(DtTokens.load())
        val ui = mutableStateOf(SettingsUi(prefs = AppPrefs()))
        compose.setContent {
            DtTheme(tok.value) { SettingsScreen(ui.value, SettingsActions(), initiallyOpen = setOf(SettingsGroup.INTERFACE)) }
        }
        val modes = listOf(ThemeMode.DARK to Variant.DARK, ThemeMode.MID to Variant.MID, ThemeMode.LIGHT to Variant.LIGHT)
        for (skin in Skin.entries) for ((mode, v) in modes) {
            tok.value = DtTokens.load(skin, v)
            ui.value = SettingsUi(prefs = AppPrefs(skin = skin, theme = mode))
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(outDir, "phone-p12a-settings-${skin.key}-${v.name.lowercase()}.png").path)
        }
    }
}
