// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.ui.theme.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Brief P8a: the settings page's values survive a restart (the app's settings file and the export defaults). */
class P8aSettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun appSettingsKeepEveryValue() {
        val f = File(tmp.root, "settings/app.json")
        val a = AppSettings(f)
        assertEquals(AppPrefs(), a.values.value)
        assertTrue(a.values.value.writeXmpNextToPhoto)
        assertTrue(a.values.value.checkFoldersOnOpen)
        a.update { it.copy(skin = Skin.MODERN, desktop = it.desktop.copy(createXmp = CreateXmp.NEVER), checkFoldersOnOpen = false, thumbnailCacheMb = 2048) }
        val b = AppSettings(f)
        assertEquals(AppPrefs(Skin.MODERN, desktop = DesktopPrefs(createXmp = CreateXmp.NEVER), checkFoldersOnOpen = false, thumbnailCacheMb = 2048), b.values.value)
        assertEquals(Skin.MODERN, b.skin.value)
        b.setSkin(Skin.MODERN)
        assertEquals(Skin.MODERN, AppSettings(f).skin.value)
        assertFalse("other values are kept by a skin change", AppSettings(f).values.value.writeXmpNextToPhoto)
    }

    @Test
    fun appSettingsReadTheOldFileAndBadValues() {
        val f = File(tmp.root, "app.json")
        f.writeText("""{"interface":"modern"}""")
        assertEquals(AppPrefs(skin = Skin.MODERN), AppSettings(f).values.value)
        // brief P8d item 8: the first modern skin's and the l1 skin's stored values both open modern; the theme
        f.writeText("""{"interface":"l1"}""")
        assertEquals(AppPrefs(skin = Skin.MODERN), AppSettings(f).values.value)
        AppSettings(f).update { it.copy(theme = app.dtandroid.ui.theme.ThemeMode.SYSTEM) }
        assertEquals(app.dtandroid.ui.theme.ThemeMode.SYSTEM, AppSettings(f).values.value.theme)
        assertEquals(Skin.MODERN, AppSettings(f).values.value.skin)
        f.writeText("""{"interface":"nope","write_xmp_next_to_photo":"x","thumbnail_cache_mb":3}""")
        assertEquals(AppPrefs(), AppSettings(f).values.value)
        // the former "write .xmp next to the photo" switch, off and with no stored choice, reads as desktop's "never"
        f.writeText("""{"write_xmp_next_to_photo":false}""")
        assertEquals(CreateXmp.NEVER, AppSettings(f).values.value.desktop.createXmp)
        assertFalse(AppSettings(f).values.value.writeXmpNextToPhoto)
        f.writeText("""{"write_xmp_next_to_photo":false,"desktop_prefs":{"write_sidecar_files":"after edit"}}""")
        assertEquals(CreateXmp.AFTER_EDIT, AppSettings(f).values.value.desktop.createXmp)
        f.writeText("not json")
        assertEquals(AppPrefs(), AppSettings(f).values.value)
        assertEquals(AppPrefs(), AppSettings(null).values.value)
    }

    @Test
    fun exportDefaultsRoundTrip() {
        val f = File(tmp.root, "settings/export-defaults.json")
        assertNull(ExportDefaults.load(f))
        val s = ExportSettings().withFormat(ExportFormat.TIFF).withSize(ExportSize.E2048).copy(bitDepth = 16, profile = ExportProfile.ADOBERGB,
            target = ExportTarget.SHARE, highQuality = true).withQuality(80)
        ExportDefaults.store(f, s)
        assertEquals(s, ExportDefaults.load(f))
        // LightPhotoLibrary depends on the photo: stored as this device
        ExportDefaults.store(f, s.copy(target = ExportTarget.LPL))
        assertEquals(ExportTarget.DEVICE, ExportDefaults.load(f)!!.target)
        // a bit depth the format cannot hold falls back
        f.writeText("""{"format":"JPEG","bit_depth":32,"quality":500}""")
        val j = ExportDefaults.load(f)!!
        assertEquals(8, j.bitDepth)
        assertEquals(ExportSettings.QUALITY_MAX, j.quality)
        f.writeText("{")
        assertNull(ExportDefaults.load(f))
    }
}
