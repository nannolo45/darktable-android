// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.ui.theme.DesktopTheme
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Owner, 13 Dec 2026: the "original darktable" skin's desktop theme and the LUT 3D root folder are stored, read back and
 * migrated (older files have neither: desktop's default theme and the app's own folder); and how a picked folder
 * becomes the LUT folder ([LutRoot]).
 */
class TlThemeLutFolderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val app = File("/data/user/0/app.dtandroid/files/lpl/luts")
    private val private = listOf(File("/data/user/0/app.dtandroid/files"), File("/storage/emulated/0/Android/data/app.dtandroid/files"))
    private val dirs = setOf("/storage/emulated/0/LUTs", "/storage/1A2B-3C4D/luts", "/storage/emulated/0/Android/data/app.dtandroid/files/luts")
    private fun isDir(f: File) = f.path in dirs

    @Test fun desktopThemeAndLutFolderAreKept() {
        val f = File(tmp.root, "settings/app.json")
        val a = AppSettings(f)
        assertEquals(DesktopTheme.ELEGANT_GREY, a.values.value.desktopTheme)
        assertEquals(null, a.values.value.lutFolder)
        a.update { it.copy(skin = Skin.ORIGINAL, desktopTheme = DesktopTheme.ELEGANT_DARKER, theme = ThemeMode.MID, lutFolder = "/storage/emulated/0/LUTs") }
        val b = AppSettings(f).values.value
        assertEquals(Skin.ORIGINAL, b.skin)
        assertEquals(DesktopTheme.ELEGANT_DARKER, b.desktopTheme)
        assertEquals("each skin keeps its own variant", ThemeMode.MID, b.theme)
        assertEquals("/storage/emulated/0/LUTs", b.lutFolder)
        assertEquals(Skin.ORIGINAL, AppSettings(f).skin.value)
        // back to the default: the key is gone, the app folder is used
        AppSettings(f).update { it.copy(lutFolder = null) }
        assertEquals(null, AppSettings(f).values.value.lutFolder)
        assertEquals(false, f.readText().contains("lut_folder"))
    }

    @Test fun olderAndBadFilesMigrate() {
        val f = File(tmp.root, "app.json")
        f.writeText("""{"interface":"sumi","theme":"light"}""")
        val p = AppSettings(f).values.value
        assertEquals(Skin.SUMI, p.skin)
        assertEquals(ThemeMode.LIGHT, p.theme)
        assertEquals(DesktopTheme.DEFAULT, p.desktopTheme)
        assertEquals(null, p.lutFolder)
        f.writeText("""{"interface":"original","desktop_theme":"darktable-icons-dark","lut_folder":"content://x/tree/y"}""")
        val q = AppSettings(f).values.value
        assertEquals(Skin.ORIGINAL, q.skin)
        assertEquals("desktop's icons theme opens its colour twin", DesktopTheme.ELEGANT_DARK, q.desktopTheme)
        assertEquals("not a path: the app folder", null, q.lutFolder)
        f.writeText("""{"desktop_theme":"nope"}""")
        assertEquals(DesktopTheme.ELEGANT_GREY, AppSettings(f).values.value.desktopTheme)
    }

    @Test fun aPickedFolderOfThePhonesStorageNeedsAllFilesAccess() {
        assertEquals(LutRootPick.Use("/storage/emulated/0/LUTs"), LutRoot.resolve("/storage/emulated/0/LUTs", true, app, private, ::isDir))
        assertEquals(LutRootPick.Use("/storage/emulated/0/LUTs"), LutRoot.resolve("/storage/emulated/0/LUTs/", true, app, private, ::isDir))
        assertEquals(LutRootPick.Use("/storage/1A2B-3C4D/luts"), LutRoot.resolve("/storage/1A2B-3C4D/luts", true, app, private, ::isDir))
        assertEquals(LutRootPick.Refused(LutRootProblem.NEEDS_ACCESS, "/storage/emulated/0/LUTs"),
            LutRoot.resolve("/storage/emulated/0/LUTs", false, app, private, ::isDir))
        // the app's own storage needs no permission
        assertEquals(LutRootPick.Use("/storage/emulated/0/Android/data/app.dtandroid/files/luts"),
            LutRoot.resolve("/storage/emulated/0/Android/data/app.dtandroid/files/luts", false, app, private, ::isDir))
        // the app folder itself is "the default"
        assertEquals(LutRootPick.Use(null), LutRoot.resolve(app.path, false, app, private, ::isDir))
    }

    @Test fun aFolderWithoutAPathOrUnreadableIsRefused() {
        assertEquals(LutRootPick.Refused(LutRootProblem.NO_PATH, null), LutRoot.resolve(null, true, app, private, ::isDir))
        assertEquals(LutRootPick.Refused(LutRootProblem.NO_PATH, null), LutRoot.resolve("primary:LUTs", true, app, private, ::isDir))
        assertEquals(LutRootPick.Refused(LutRootProblem.NOT_READABLE, "/storage/9999-0000/gone"),
            LutRoot.resolve("/storage/9999-0000/gone", true, app, private, ::isDir))
    }

    @Test fun theFolderInUseFallsBackToTheAppFolderWithoutForgettingTheChoice() {
        assertEquals(app to null, LutRoot.effective(null, false, app, private, ::isDir))
        assertEquals(File("/storage/emulated/0/LUTs") to null, LutRoot.effective("/storage/emulated/0/LUTs", true, app, private, ::isDir))
        // the access was taken back, or the card is out: the app folder, and why
        assertEquals(app to LutRootProblem.NEEDS_ACCESS, LutRoot.effective("/storage/emulated/0/LUTs", false, app, private, ::isDir))
        assertEquals(app to LutRootProblem.NOT_READABLE, LutRoot.effective("/storage/9999-0000/gone", true, app, private, ::isDir))
    }
}
