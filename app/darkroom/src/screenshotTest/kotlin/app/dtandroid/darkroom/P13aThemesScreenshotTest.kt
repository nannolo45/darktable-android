// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode
import app.dtandroid.ui.theme.Variant
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/*
 * Owner, 13 Dec 2026: the setup and the tours follow every theme and variant. Screenshots of a setup step, the
 * lighttable tour's first stop and the darkroom tour's "a module" stop in darktable, modern, sumi and soft, each in
 * dark, mid grey and light (the tour's card placement is checked in each).
 */

private fun mode(v: Variant) = when (v) { Variant.DARK -> ThemeMode.DARK; Variant.MID -> ThemeMode.MID; Variant.LIGHT -> ThemeMode.LIGHT }
private fun tag(skin: Skin, v: Variant) = "${skin.key}-${v.name.lowercase()}"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13aThemesSetupTest {
    @get:Rule val compose = createComposeRule()
    private val outDir = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

    private fun step(skin: Skin, v: Variant) {
        val ui = setupSample(skin).let { it.copy(prefs = it.prefs.copy(theme = mode(v)), step = SetupStep.LAYOUT) }
        compose.setContent { DtTheme(DtTokens.load(skin, v)) { SetupScreen(ui, app.dtandroid.darkroom.ui.SetupActions()) } }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("setup step ${SetupStep.LAYOUT.key}").assertExists()
        compose.onRoot().captureRoboImage(File(outDir, "phone-${tag(skin, v)}-p13a-themes-setup-layout.png").path)
    }

    @Test fun darktableDark() = step(Skin.DARKTABLE, Variant.DARK)
    @Test fun darktableMid() = step(Skin.DARKTABLE, Variant.MID)
    @Test fun darktableLight() = step(Skin.DARKTABLE, Variant.LIGHT)
    @Test fun modernDark() = step(Skin.MODERN, Variant.DARK)
    @Test fun modernMid() = step(Skin.MODERN, Variant.MID)
    @Test fun modernLight() = step(Skin.MODERN, Variant.LIGHT)
    @Test fun sumiDark() = step(Skin.SUMI, Variant.DARK)
    @Test fun sumiMid() = step(Skin.SUMI, Variant.MID)
    @Test fun sumiLight() = step(Skin.SUMI, Variant.LIGHT)
    @Test fun softDark() = step(Skin.SOFT, Variant.DARK)
    @Test fun softMid() = step(Skin.SOFT, Variant.MID)
    @Test fun softLight() = step(Skin.SOFT, Variant.LIGHT)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13aThemesLighttableTourTest : P13aLighttableTourBase() {
    private fun stop(skin: Skin, v: Variant) {
        show(skin, { base }, variant = v)
        assertEquals("lt.views", probe.stop())
        probe.checkPlacement(tag(skin, v))
        probe.shot("phone-${tag(skin, v)}-p13a-themes-tour-lighttable")
    }

    @Test fun darktableDark() = stop(Skin.DARKTABLE, Variant.DARK)
    @Test fun darktableMid() = stop(Skin.DARKTABLE, Variant.MID)
    @Test fun darktableLight() = stop(Skin.DARKTABLE, Variant.LIGHT)
    @Test fun modernDark() = stop(Skin.MODERN, Variant.DARK)
    @Test fun modernMid() = stop(Skin.MODERN, Variant.MID)
    @Test fun modernLight() = stop(Skin.MODERN, Variant.LIGHT)
    @Test fun sumiDark() = stop(Skin.SUMI, Variant.DARK)
    @Test fun sumiMid() = stop(Skin.SUMI, Variant.MID)
    @Test fun sumiLight() = stop(Skin.SUMI, Variant.LIGHT)
    @Test fun softDark() = stop(Skin.SOFT, Variant.DARK)
    @Test fun softMid() = stop(Skin.SOFT, Variant.MID)
    @Test fun softLight() = stop(Skin.SOFT, Variant.LIGHT)
}

@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class P13aThemesDarkroomTourTest : P13aDarkroomTourBase() {
    override val layout = DarkroomLayout.PHONE

    private fun stop(skin: Skin, v: Variant) {
        val state = tour(skin, variant = v)
        goTo(state, "dr.module")
        probe.shot("phone-${tag(skin, v)}-p13a-themes-tour-darkroom")
    }

    @Test fun darktableDark() = stop(Skin.DARKTABLE, Variant.DARK)
    @Test fun darktableMid() = stop(Skin.DARKTABLE, Variant.MID)
    @Test fun darktableLight() = stop(Skin.DARKTABLE, Variant.LIGHT)
    @Test fun modernDark() = stop(Skin.MODERN, Variant.DARK)
    @Test fun modernMid() = stop(Skin.MODERN, Variant.MID)
    @Test fun modernLight() = stop(Skin.MODERN, Variant.LIGHT)
    @Test fun sumiDark() = stop(Skin.SUMI, Variant.DARK)
    @Test fun sumiMid() = stop(Skin.SUMI, Variant.MID)
    @Test fun sumiLight() = stop(Skin.SUMI, Variant.LIGHT)
    @Test fun softDark() = stop(Skin.SOFT, Variant.DARK)
    @Test fun softMid() = stop(Skin.SOFT, Variant.MID)
    @Test fun softLight() = stop(Skin.SOFT, Variant.LIGHT)
}
