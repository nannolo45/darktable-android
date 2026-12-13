// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.exportAsks
import app.dtandroid.engine.api.Exif
import app.dtandroid.engine.api.ImageClass
import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.library.ImportParams
import app.dtandroid.library.LibraryImage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief X8: desktop's preferences in the app's settings (defaults as darktableconfig.xml.in, stored under their
 * darktablerc keys and read back, unknown values fall back), the keys darktable gets, the rating rule, the image
 * information line, "create XMP files: on import" and the export's overwrite question.
 */
class X8PreferencesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun defaultsAreDarktables() {
        val d = DesktopPrefs()
        val conf = d.engineConf().toMap()
        assertEquals("bicubic", conf["plugins/lighttable/export/pixel_interpolator_warp"])
        assertEquals("lanczos3", conf["plugins/lighttable/export/pixel_interpolator"])
        assertEquals("false", conf["plugins/lighttable/export/force_lcms2"])
        assertEquals("false", conf["plugins/darkroom/basecurve/auto_apply_percamera_presets"])
        assertEquals("false", conf["ui/detect_mono_exif"])
        assertEquals("true", conf["darkroom/ui/auto_module_name_update"])
        assertEquals("only large entries", conf["compress_xmp_tags"])
        assertEquals("false", conf["omit_tag_hierarchy"])
        // brief X8b: the OpenCL scheduling profile and fast mode, desktop's defaults
        assertEquals("default", conf["opencl_scheduling_profile"])
        assertEquals("false", conf["opencl_fast"])
        assertEquals(10, conf.size)
        // every "ask before" on, as desktop; the rest
        assertEquals(AskBefore(true, true, true, true, true, true, true, true, true), d.ask)
        assertFalse(d.ratingOneDoubleTap)
        assertTrue(d.maskIndicator && d.builtinPresetsFirst && !d.hideBuiltinPresets)
        assertEquals(InfoLinePosition.BOTTOM, d.infoPosition)
        assertTrue(d.infoPattern.startsWith("\$(EXIF.EXPOSURE) • f/\$(EXIF.APERTURE)"))
    }

    @Test fun storedUnderDarktableKeysAndReadBack() {
        val f = File(tmp.root, "app.json")
        val s = AppSettings(f)
        val changed = DesktopPrefs(pixelInterpolatorWarp = "lanczos2", pixelInterpolatorScaling = "bilinear", forceLcms2 = true,
            basecurvePerCamera = true, detectMonochrome = true, autoModuleName = false, createXmp = CreateXmp.ON_IMPORT,
            compressXmp = "always", omitTagHierarchy = true, ask = AskBefore(remove = false, exportOverwrite = false),
            ratingOneDoubleTap = true, maskIndicator = false, hideBuiltinPresets = true, builtinPresetsFirst = false,
            infoPattern = "\$(FILE_NAME)", infoPosition = InfoLinePosition.HIDDEN)
        s.update { it.copy(desktop = changed) }
        assertEquals(changed, AppSettings(f).values.value.desktop)
        val text = f.readText()
        for (k in listOf("\"plugins/lighttable/export/pixel_interpolator_warp\":\"lanczos2\"", "\"write_sidecar_files\":\"on import\"",
                         "\"ask_before_remove\":false", "\"rating_one_double_tap\":true", "\"darkroom/ui/show_mask_indicator\":false"))
            assertTrue("$k in $text", text.contains(k))
    }

    @Test fun unknownValuesFallBack() {
        val o = JsonObject(mapOf(
            DesktopPrefs.WARP to JsonPrimitive("lanczos3"), // not offered for warping
            DesktopPrefs.COMPRESS to JsonPrimitive("sometimes"),
            "write_sidecar_files" to JsonPrimitive("always"), // not one of desktop's choices
            "ask_before_delete" to JsonPrimitive("FALSE"),
            // brief X8b: "top left" is one of desktop's five positions now; a value desktop does not have falls back
            "plugins/darkroom/image_infos_position" to JsonPrimitive("middle"),
        ))
        val d = DesktopPrefs.fromJson(o)
        assertEquals("bicubic", d.pixelInterpolatorWarp)
        assertEquals("only large entries", d.compressXmp)
        assertEquals(CreateXmp.ON_IMPORT, d.createXmp) // desktop's default
        assertFalse(d.ask.delete)
        assertEquals(InfoLinePosition.BOTTOM, d.infoPosition)
        assertEquals(DesktopPrefs(), DesktopPrefs.fromJson(null))
        // an app.json from before X8 has no desktop_prefs
        val f = File(tmp.root, "old.json").apply { writeText("{\"interface\":\"darktable\"}") }
        assertEquals(DesktopPrefs(), AppSettings(f).values.value.desktop)
    }

    @Test fun ratingTap() {
        // one star tapped again clears the rating, as desktop; desktop's preference keeps it
        assertEquals(0, RatingTap.next(listOf(1), 1, keep = false))
        assertEquals(1, RatingTap.next(listOf(1), 1, keep = true))
        assertEquals(3, RatingTap.next(listOf(3, 3), 3, keep = false)) // as desktop: only one star clears
        assertEquals(3, RatingTap.next(listOf(3, 3), 3, keep = true))
        // photos with different ratings all get it
        assertEquals(3, RatingTap.next(listOf(3, 2), 3, keep = false))
        assertEquals(2, RatingTap.next(listOf(5), 2, keep = false))
        // reject is not a star (the callers keep toggling it themselves)
        assertEquals(-1, RatingTap.next(listOf(-1), -1, keep = false))
    }

    private fun info(exif: Exif) = ImageInfo(width = 3000, height = 2000, rawWidth = 3888, rawHeight = 2592, imageClass = ImageClass.BAYER,
        readOnly = false, exif = exif, rating = 3, colorLabels = listOf(0, 3))

    @Test fun infoLineExpandsDesktopsPattern() {
        val e = Exif("Canon", "EOS 40D", "EF 50mm f/1.8", 200.0, 1.8, 0.004, 50.0, "2024:05:18 10:07:00")
        val i = info(e)
        assertEquals("1/250 • f/1.8 • 50.0 mm • ISO 200", InfoPattern.expand(DesktopPrefs.DEFAULT_INFO_PATTERN, i, "/p/IMG_1.CR2"))
        assertEquals("IMG_1.CR2 Canon EOS 40D 3 red,blue 3888x2592 2024-05-18",
            InfoPattern.expand("\$(FILE_NAME).\$(FILE_EXTENSION) \$(EXIF.MAKER) \$(EXIF.MODEL) \$(STARS) \$(LABELS) \$(WIDTH.SENSOR)x\$(HEIGHT.SENSOR) \$(EXIF.DATE.REGIONAL)",
                i, "/p/IMG_1.CR2"))
        assertEquals("2″ ISO", InfoPattern.expand("\$(EXIF.EXPOSURE) \$(UNKNOWN) ISO", info(e.copy(exposure = 2.0)), null))
        assertEquals("", InfoPattern.expand(DesktopPrefs.DEFAULT_INFO_PATTERN, null, "/p/x.CR2"))
        // the export file name keeps its "_" for "/"
        assertEquals("1_250", ExportNames.exposure(0.004))
    }

    @Test fun createXmpOnImportWritesEveryNewPhoto() {
        fun row(rating: Int) = LibraryImage(path = "/p/a.raf", version = 0, xmpPath = "/p/a.raf.xmp", folder = "/p", fileName = "a.raf",
            format = "raf", size = 1, fileMtime = 1, rating = rating)
        val p = ImportParams()
        val r = row(ImportApply.ENGINE_DEFAULT_RATING)
        // after edit: nothing to write for a photo with the engine's own rating
        assertNull(ImportApply.values(p, r.rating))
        assertTrue(ImportApply.pending(p, listOf(r), hasSidecar = { false }).isEmpty())
        // on import: its sidecar is written with the rating
        val v = ImportApply.values(p, r.rating, always = true)
        assertNotNull(v)
        assertEquals(ImportApply.ENGINE_DEFAULT_RATING, v!!["rating"]!!.jsonPrimitive.int)
        assertEquals(listOf(r), ImportApply.pending(p, listOf(r), hasSidecar = { false }, always = true))
        // a photo with a sidecar is never touched
        assertTrue(ImportApply.pending(p, listOf(r), hasSidecar = { true }, always = true).isEmpty())
    }

    @Test fun exportAsksInOverwriteMode() {
        val d = DesktopPrefs()
        val dev = ExportSettings(target = ExportTarget.DEVICE, onConflict = ExportConflict.OVERWRITE)
        assertTrue(exportAsks(dev, d))
        assertFalse(exportAsks(dev.copy(onConflict = ExportConflict.UNIQUE), d))
        assertFalse(exportAsks(dev.copy(target = ExportTarget.SHARE), d))
        assertFalse(exportAsks(dev, d.copy(ask = AskBefore(exportOverwrite = false))))
    }
}
