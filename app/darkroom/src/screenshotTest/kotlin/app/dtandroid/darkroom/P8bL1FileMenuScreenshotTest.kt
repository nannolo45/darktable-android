// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import app.dtandroid.darkroom.ui.DarkroomLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P8b section 5 (l1, phone, stand-in engine): the top bar's ⋮ is the file menu, for a LightPhotoLibrary photo
 * (with its section and sync state) and for a local photo (without); "styles…" is no longer in it; "more" is the
 * edit menu (copy & paste, workspace).
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneP8bFileMenuScreenshots : PUI3aL1Screens() {
    override val layout = DarkroomLayout.PHONE

    private val ran = mutableListOf<HostKind>()

    /** the app's entries as MainActivity gives them; [lpl]: the open photo came from LightPhotoLibrary */
    private fun actions(lpl: Boolean) = listOf(
        HostAction("sync now", kind = HostKind.SYNC, value = { "not synced yet" }, shown = { lpl }) { ran += HostKind.SYNC },
        HostAction("open in LightPhotoLibrary", kind = HostKind.OPEN_IN_LPL, shown = { lpl }) { ran += HostKind.OPEN_IN_LPL },
        HostAction("share…", kind = HostKind.SHARE) { ran += HostKind.SHARE },
        HostAction("export JPEG to a file…", kind = HostKind.JPEG_FILE) { ran += HostKind.JPEG_FILE },
        HostAction("save XMP…", kind = HostKind.SAVE_XMP) { ran += HostKind.SAVE_XMP },
    )

    private fun open() {
        compose.onNodeWithContentDescription("more").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("file menu").assertExists()
    }

    @Test
    fun lplPhoto() {
        val c = show(tokens = l1, actions = actions(lpl = true))
        open()
        assertEquals(Overlay.HostMenu, c.state.value.overlay)
        compose.onNodeWithContentDescription("file sync now, not synced yet").assertExists()
        compose.onNodeWithContentDescription("file open in LightPhotoLibrary").assertExists()
        compose.onNodeWithContentDescription("file export…, JPEG · original").assertExists()
        compose.onNodeWithContentDescription("file share…").assertExists()
        compose.onNodeWithContentDescription("file JPEG to a file…").assertExists()
        compose.onNodeWithContentDescription("file save XMP…").assertExists()
        compose.onNodeWithContentDescription("file versions", substring = true).assertExists()
        compose.onNodeWithContentDescription("file image information").assertExists()
        compose.onNodeWithContentDescription("file styles…").assertDoesNotExist()
        settle(c)
        capture("phone-l1-p8b-40-file-menu-lpl")
        // an entry closes the menu and runs the app's action
        compose.onNodeWithContentDescription("file save XMP…").performClick()
        compose.waitForIdle()
        assertEquals(listOf(HostKind.SAVE_XMP), ran)
        assertEquals(null, c.state.value.overlay)
        // export… opens the export screen
        open()
        compose.onNodeWithContentDescription("file export…, JPEG · original").performClick()
        compose.waitForIdle()
        assertEquals(Overlay.Export, c.state.value.overlay)
    }

    @Test
    fun localPhotoAndTheNewMore() {
        val c = show(tokens = l1, actions = actions(lpl = false))
        open()
        compose.onNodeWithContentDescription("file sync now", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("file open in LightPhotoLibrary").assertDoesNotExist()
        settle(c)
        capture("phone-l1-p8b-41-file-menu-local")
        // image information: a page of the panel
        compose.onNodeWithContentDescription("file image information").performClick()
        compose.waitForIdle()
        assertEquals(null, c.state.value.overlay)
        assertEquals(L1Page.INFO, c.l1.page.value)
        compose.onNodeWithContentDescription("back to more").assertExists()
        // "more": the edit menu
        compose.onNodeWithContentDescription("tool more").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("more selective paste…").assertExists()
        compose.onNodeWithContentDescription("more snapshots").assertExists()
        for (gone in listOf("more versions", "more export", "more image information")) compose.onNodeWithContentDescription(gone).assertDoesNotExist()
        settle(c)
        capture("phone-l1-p8b-42-more-edit-menu")
        assertTrue(ran.isEmpty())
    }
}
