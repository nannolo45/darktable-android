// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.dtandroid.darkroom.speed.PhoneProfile
import app.dtandroid.darkroom.speed.ProcessingResources.Choice
import app.dtandroid.darkroom.ui.ProcessingUi
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupGpu
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.SetupUi
import app.dtandroid.darkroom.ui.setupActionsOn
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private val out = File(System.getProperty("dta.screenshots") ?: "build/outputs/screenshots").apply { mkdirs() }

/** a 4 GB phone (3.6 GiB reported) without an OpenCL driver, 5 GB free */
internal val smallPhone = PhoneProfile(totalRam = 3_860_000_000L, cores = 8, abi = "arm64-v8a", soc = null,
    freeBytes = 5L shl 30, smallestWidthDp = 360, powerSave = false, gpuDriver = false)

/** The "your phone" step's states (brief P13c-1). */
internal enum class PhoneCase(val key: String) { BIG("12gb-driver"), SMALL("4gb-no-driver"), TESTING("gpu-testing"), ON("gpu-on"), OFF("gpu-off"), SAVER("battery-saver") }

internal fun phoneUi(case: PhoneCase, skin: Skin = Skin.DARKTABLE): SetupUi {
    val base = setupSample(skin).copy(step = SetupStep.PHONE)
    return when (case) {
        PhoneCase.BIG -> base
        PhoneCase.SMALL -> base.copy(phone = smallPhone, allFilesAccess = false)
        PhoneCase.TESTING -> base.copy(processing = ProcessingUi(gpuBusy = "rendering the test photo on the GPU"))
        PhoneCase.ON -> base.copy(prefs = base.prefs.copy(thumbnailCacheMb = 1024),
            processing = ProcessingUi(gpu = true, gpuNote = "GPU on: the pictures agree, GPU 1.8 s, CPU 4.2 s"))
        PhoneCase.OFF -> base.copy(processing = ProcessingUi(gpuNote = "GPU off: the GPU's picture differs from the processor's (largest difference 0.21)"))
        PhoneCase.SAVER -> base.copy(phone = samplePhone.copy(powerSave = true), processing = ProcessingUi(memory = Choice.MORE, memoryPending = true))
    }.let { it.copy(gpu = SetupGpu.of(it.phone, it.processing)) }
}

/**
 * Brief P13c-1: the setup's "your phone" step: a 12 GB phone with a GPU driver, a 4 GB phone without, the GPU test
 * running, finished on and off with its reason, battery saver on; in darktable, modern and sumi. Each is shot at its top
 * and scrolled to its end. And its buttons: the GPU test, a choice, "use the recommended settings".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
class P13cPhoneScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(skin: Skin, case: PhoneCase) {
        compose.setContent { DtTheme(DtTokens.load(skin)) { StillSetup(phoneUi(case, skin)) } }
        compose.settleSetup(null)
        compose.onNodeWithContentDescription("setup step phone").assertExists()
        compose.onNodeWithText("step 4 of 10").assertExists()
        val name = "a-p13c-phone-${skin.key}-${case.key}"
        compose.onRoot().captureRoboImage(File(out, "$name-1.png").path)
        when (case) {
            PhoneCase.SMALL -> compose.onNodeWithContentDescription("gpu unavailable").assertExists()
            PhoneCase.TESTING -> compose.onNodeWithContentDescription("gpu testing").assertExists()
            PhoneCase.ON -> compose.onNodeWithContentDescription("gpu on").assertExists()
            PhoneCase.OFF -> { compose.onNodeWithContentDescription("gpu off").assertExists(); compose.onNodeWithContentDescription("gpu test again").assertExists() }
            PhoneCase.SAVER -> compose.onNodeWithContentDescription("memory pending", substring = true).assertExists()
            PhoneCase.BIG -> compose.onNodeWithContentDescription("gpu test").assertExists()
        }
        compose.onNodeWithContentDescription("picture memory share", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("phone screen").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(out, "$name-2.png").path)
        if (case == PhoneCase.SAVER) compose.onNodeWithContentDescription("phone battery saver").assertExists()
        else compose.onNodeWithContentDescription("phone battery saver").assertDoesNotExist()
    }

    @Test fun bigDarktable() = shot(Skin.DARKTABLE, PhoneCase.BIG)
    @Test fun bigModern() = shot(Skin.MODERN, PhoneCase.BIG)
    @Test fun bigSumi() = shot(Skin.SUMI, PhoneCase.BIG)
    @Test fun smallDarktable() = shot(Skin.DARKTABLE, PhoneCase.SMALL)
    @Test fun smallModern() = shot(Skin.MODERN, PhoneCase.SMALL)
    @Test fun smallSumi() = shot(Skin.SUMI, PhoneCase.SMALL)
    @Test fun testingDarktable() = shot(Skin.DARKTABLE, PhoneCase.TESTING)
    @Test fun testingModern() = shot(Skin.MODERN, PhoneCase.TESTING)
    @Test fun testingSumi() = shot(Skin.SUMI, PhoneCase.TESTING)
    @Test fun onDarktable() = shot(Skin.DARKTABLE, PhoneCase.ON)
    @Test fun onModern() = shot(Skin.MODERN, PhoneCase.ON)
    @Test fun onSumi() = shot(Skin.SUMI, PhoneCase.ON)
    @Test fun offDarktable() = shot(Skin.DARKTABLE, PhoneCase.OFF)
    @Test fun offModern() = shot(Skin.MODERN, PhoneCase.OFF)
    @Test fun offSumi() = shot(Skin.SUMI, PhoneCase.OFF)
    @Test fun saverDarktable() = shot(Skin.DARKTABLE, PhoneCase.SAVER)
    @Test fun saverModern() = shot(Skin.MODERN, PhoneCase.SAVER)
    @Test fun saverSumi() = shot(Skin.SUMI, PhoneCase.SAVER)

    /** the phone not read yet: one line, no rows */
    @Test fun whileReading() {
        compose.setContent { DtTheme(DtTokens.load()) { StillSetup(setupSample().copy(step = SetupStep.PHONE, phone = null)) } }
        compose.settleSetup(null)
        compose.onNodeWithText("Reading the phone…").assertExists()
        compose.onNodeWithContentDescription("phone memory").assertDoesNotExist()
    }

    /** the GPU test, the memory list and "use the recommended settings", through the setup's actions */
    @Test fun buttons() {
        val settings = AppSettings(null)
        var memory: Choice? = null
        var tests = 0
        val a = setupActionsOn(settings, L1Store(), TutorialStore(null), SetupActions(onMemory = { memory = it }, onGpuTest = { tests++ }))
        compose.setContent { DtTheme(DtTokens.load()) { StillSetup(phoneUi(PhoneCase.BIG).copy(prefs = settings.values.value), a) } }
        compose.settleSetup(null)
        compose.onNodeWithContentDescription("gpu test").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(1, tests)
        compose.onNodeWithContentDescription("phone memory").performScrollTo().performClick(); compose.waitForIdle()
        compose.onNodeWithText("large").performClick(); compose.waitForIdle()
        assertEquals(Choice.MORE, memory)
        // the 12 GB phone with 48 GB free: 1 GB of thumbnails and the GPU test are what is not followed yet
        compose.onNodeWithText("Changes: thumbnails cache: 1 GB · test the GPU").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("use recommended").performScrollTo().performClick(); compose.waitForIdle()
        assertEquals(1024, settings.values.value.thumbnailCacheMb)
        assertEquals(2, tests)
    }

    /** every recommendation followed: the button says so instead */
    @Test fun allRecommended() {
        val ui = phoneUi(PhoneCase.ON)
        compose.setContent { DtTheme(DtTokens.load()) { StillSetup(ui) } }
        compose.settleSetup(null)
        compose.onNodeWithContentDescription("all recommended").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("use recommended").assertDoesNotExist()
    }

    /** the ready page's "phone" row goes back to this step */
    @Test fun readyPagePhoneRow() {
        var step: SetupStep? = null
        compose.setContent { DtTheme(DtTokens.load()) { StillSetup(phoneUi(PhoneCase.ON).copy(step = SetupStep.READY), SetupActions(onStep = { step = it })) } }
        compose.settleSetup(null)
        compose.onNodeWithText("memory default · GPU on · thumbnails 1 GB").performScrollTo().assertExists()
        compose.onNodeWithContentDescription("summary phone").performClick(); compose.waitForIdle()
        assertEquals(SetupStep.PHONE, step)
        compose.onRoot().captureRoboImage(File(out, "a-p13c-ready-phone-row.png").path)
    }
}

/** Brief P13c-1: the step in Italian on a narrow phone, with the longest texts (no driver, battery saver, memory pending). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "it-w360dp-h740dp-port-xhdpi")
class P13cPhoneItalianTest {
    @get:Rule val compose = createComposeRule()

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    private fun italian(name: String, ui: SetupUi) {
        Dt10n.use("it")
        compose.setContent { DtTheme(DtTokens.load(Skin.SUMI)) { StillSetup(ui) } }
        compose.settleSetup(null)
        compose.onRoot().captureRoboImage(File(out, "$name-1.png").path)
        compose.onNodeWithContentDescription("phone screen").performScrollTo()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(out, "$name-2.png").path)
        compose.assertNoCutOff(out, name)
    }

    @Test fun noDriverBatterySaver() = italian("phone-it-sumi-p13c-phone-small",
        phoneUi(PhoneCase.SMALL, Skin.SUMI).let { it.copy(phone = it.phone!!.copy(powerSave = true), processing = ProcessingUi(memory = Choice.MORE, memoryPending = true)) })

    @Test fun gpuOffWithReason() = italian("phone-it-sumi-p13c-phone-gpu-off", phoneUi(PhoneCase.OFF, Skin.SUMI))
}
