// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.SettingsActions
import app.dtandroid.darkroom.ui.SettingsGroup
import app.dtandroid.darkroom.ui.SettingsScreen
import app.dtandroid.darkroom.ui.SettingsUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DesktopTheme
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode
import app.dtandroid.ui.theme.Variant
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Owner, 13 Dec 2026: the "original darktable" skin, whose variants are desktop's themes. The lighttable, the darkroom and
 * settings › look in each of them (one setContent per test, as P13a's theme screenshots). Example data only.
 */

private fun tokens(t: DesktopTheme) = DtTokens.load(Skin.ORIGINAL, Variant.DARK, t)
private fun tag(t: DesktopTheme) = "original-${t.key}"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class TlThemeOriginalLighttableTest : P8a2LighttableBase() {
    private fun grid(t: DesktopTheme) {
        val ui = base.copy(selection = setOf(rows[0].key), rightOpen = false)
        compose.setContent {
            DtTheme(tokens(t)) { LighttableScreen(ui, LighttableActions()) { _, m -> Box(m.background(DtTheme.colors.sliderTrack)) } }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-${tag(t)}-theme-lighttable.png").path)
    }

    @Test fun darktable() = grid(DesktopTheme.DARKTABLE)
    @Test fun elegantDark() = grid(DesktopTheme.ELEGANT_DARK)
    @Test fun elegantDarker() = grid(DesktopTheme.ELEGANT_DARKER)
    @Test fun elegantGrey() = grid(DesktopTheme.ELEGANT_GREY)
    @Test fun elegantHighContrast() = grid(DesktopTheme.ELEGANT_HIGHCONTRAST)
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TlThemeOriginalDarkroomTest : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun darkroom(t: DesktopTheme) {
        show(tokens = tokens(t), group = null)
        capture("phone-${tag(t)}-theme-darkroom")
    }

    @Test fun darktable() = darkroom(DesktopTheme.DARKTABLE)
    @Test fun elegantDark() = darkroom(DesktopTheme.ELEGANT_DARK)
    @Test fun elegantDarker() = darkroom(DesktopTheme.ELEGANT_DARKER)
    @Test fun elegantGrey() = darkroom(DesktopTheme.ELEGANT_GREY)
    @Test fun elegantHighContrast() = darkroom(DesktopTheme.ELEGANT_HIGHCONTRAST)
}

/** Settings › look: with "original darktable" the variant row lists desktop's themes, not dark / mid grey / light. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h1100dp-port-xhdpi")
class TlThemeOriginalSettingsTest : P8a2LighttableBase() {
    private fun look(t: DesktopTheme) {
        val prefs = AppPrefs(skin = Skin.ORIGINAL, desktopTheme = t, theme = ThemeMode.MID)
        var changed: AppPrefs? = null
        compose.setContent {
            DtTheme(tokens(t)) {
                SettingsScreen(SettingsUi(prefs = prefs), SettingsActions(onPrefs = { f -> changed = f(prefs) }), initiallyOpen = setOf(SettingsGroup.INTERFACE))
            }
        }
        compose.waitForIdle()
        for (d in DesktopTheme.entries) compose.onNodeWithContentDescription("desktop theme ${d.key}").assertExists()
        compose.onNodeWithContentDescription("theme follow system").assertDoesNotExist()
        compose.onRoot().captureRoboImage(File(outDir, "phone-${tag(t)}-theme-settings.png").path)
        // choosing another desktop theme stores it and leaves the other skins' variant alone
        val other = DesktopTheme.entries.first { it != t }
        compose.onNodeWithContentDescription("desktop theme ${other.key}").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(other, changed?.desktopTheme)
        assertEquals(ThemeMode.MID, changed?.theme)
        assertEquals(Skin.ORIGINAL, changed?.skin)
    }

    @Test fun darktable() = look(DesktopTheme.DARKTABLE)
    @Test fun elegantDark() = look(DesktopTheme.ELEGANT_DARK)
    @Test fun elegantDarker() = look(DesktopTheme.ELEGANT_DARKER)
    @Test fun elegantGrey() = look(DesktopTheme.ELEGANT_GREY)
    @Test fun elegantHighContrast() = look(DesktopTheme.ELEGANT_HIGHCONTRAST)

    /** another skin keeps its dark / mid grey / light / follow system row */
    @Test fun otherSkinsKeepTheirVariants() {
        compose.setContent {
            DtTheme(DtTokens.load(Skin.SUMI, Variant.DARK)) {
                SettingsScreen(SettingsUi(prefs = AppPrefs(skin = Skin.SUMI)), SettingsActions(), initiallyOpen = setOf(SettingsGroup.INTERFACE))
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("theme follow system").assertExists()
        compose.onNodeWithContentDescription("desktop theme darktable-elegant-grey").assertDoesNotExist()
    }
}
