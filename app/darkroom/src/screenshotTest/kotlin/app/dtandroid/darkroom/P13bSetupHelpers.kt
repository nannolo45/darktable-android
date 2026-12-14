// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import app.dtandroid.darkroom.ui.LocalTutorialMotion
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupScreen
import app.dtandroid.darkroom.ui.SetupUi
import kotlinx.coroutines.runBlocking

/**
 * Brief P13b-2: the setup as the screenshot tests draw it: motion off (each picture shows its result frame, or the
 * [progress] given), with the pictures' darkroom on the stand-in engine ([darkroom], as the app's host makes it).
 */
@Composable
internal fun StillSetup(ui: SetupUi, a: SetupActions = SetupActions(), darkroom: DarkroomController? = null, progress: Float? = null) {
    CompositionLocalProvider(LocalTutorialMotion provides false) { SetupScreen(ui, a, darkroom = darkroom, progress = progress) }
}

/** the pictures' darkroom renders its photo, and the screen settles */
internal fun ComposeContentTestRule.settleSetup(darkroom: DarkroomController?) {
    waitForIdle()
    if (darkroom != null) runBlocking { darkroom.renderNow() }
    mainClock.advanceTimeBy(1000)
    waitForIdle()
}
