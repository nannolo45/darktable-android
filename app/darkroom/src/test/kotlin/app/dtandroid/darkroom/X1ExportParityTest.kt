// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.Exif
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportMetadata
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.engine.api.ImageClass
import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.engine.fake.FakeEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

/**
 * X1 (export parity): desktop's "on conflict" (unique names as disk.c, overwrite, overwrite if changed, skip), the set size
 * modes and their pixels (libs/export.c), the options the engine gets, the defaults file, and the new name variables.
 */
class X1ExportParityTest {
    @get:Rule val tmp = TemporaryFolder()

    // ---------------------------------------------------------------- on conflict

    @Test fun uniqueNameIsDesktops() {
        val taken = mutableSetOf("IMG_1.jpg")
        assertEquals("free.jpg", ExportConflicts.uniqueName("free.jpg") { it in taken })
        assertEquals("IMG_1_01.jpg", ExportConflicts.uniqueName("IMG_1.jpg") { it in taken })
        taken += listOf("IMG_1_01.jpg", "IMG_1_02.jpg")
        assertEquals("IMG_1_03.jpg", ExportConflicts.uniqueName("IMG_1.jpg") { it in taken })
        // the folders stay, only the file's name gets the number; a dot in a folder is not an extension
        val inDir = setOf("2026/a.b/x.tif")
        assertEquals("2026/a.b/x_01.tif", ExportConflicts.uniqueName("2026/a.b/x.tif") { it in inDir })
        // past 99: three digits (desktop's "%.2d")
        val many = (1..99).map { "p_%02d.png".format(it) }.toSet() + "p.png"
        assertEquals("p_100.png", ExportConflicts.uniqueName("p.png") { it in many })
    }

    @Test fun conflictPolicies() {
        val there = mapOf("a.jpg" to 5_000L)
        val mod = { n: String -> there[n] }
        assertEquals(ConflictDecision.Write("a_01.jpg", false), ExportConflicts.decide(ExportConflict.UNIQUE, "a.jpg", null, mod))
        assertEquals(ConflictDecision.Write("b.jpg", false), ExportConflicts.decide(ExportConflict.UNIQUE, "b.jpg", null, mod))
        assertEquals(ConflictDecision.Write("a.jpg", true), ExportConflicts.decide(ExportConflict.OVERWRITE, "a.jpg", null, mod))
        assertEquals(ConflictDecision.Write("b.jpg", false), ExportConflicts.decide(ExportConflict.OVERWRITE, "b.jpg", null, mod))
        assertEquals(ConflictDecision.Skip, ExportConflicts.decide(ExportConflict.SKIP, "a.jpg", null, mod))
        assertEquals(ConflictDecision.Write("b.jpg", false), ExportConflicts.decide(ExportConflict.SKIP, "b.jpg", null, mod))
        // overwrite if changed: the file there is newer than the edit -> left; older -> written over; none -> written
        assertEquals(ConflictDecision.Unchanged, ExportConflicts.decide(ExportConflict.OVERWRITE_IF_CHANGED, "a.jpg", 4_000L, mod))
        assertEquals(ConflictDecision.Write("a.jpg", true), ExportConflicts.decide(ExportConflict.OVERWRITE_IF_CHANGED, "a.jpg", 6_000L, mod))
        assertEquals(ConflictDecision.Write("b.jpg", false), ExportConflicts.decide(ExportConflict.OVERWRITE_IF_CHANGED, "b.jpg", 6_000L, mod))
        // never changed (darktable's change timestamp 0): an existing file is newer, as desktop
        assertEquals(ConflictDecision.Unchanged, ExportConflicts.decide(ExportConflict.OVERWRITE_IF_CHANGED, "a.jpg", null, mod))
    }

    @Test fun changeStampFromTheXmp() {
        // 2026-01-01T00:00:00Z as darktable's GTimeSpan (µs since 0001-01-01 UTC) and as ms since 1970
        val ms = java.time.Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
        val span = (ms + 62_135_596_800_000L) * 1000
        assertEquals(ms, ExportConflicts.changeStamp("""<rdf:Description darktable:xmp_version="5" darktable:change_timestamp="${ms / 1000}"/>"""))
        assertEquals(ms, ExportConflicts.changeStamp("""<rdf:Description darktable:xmp_version="6" darktable:change_timestamp="$span"/>"""))
        assertEquals(ms, ExportConflicts.changeStamp("""<x darktable:xmp_version="7"><darktable:change_timestamp>$span</darktable:change_timestamp></x>"""))
        assertNull(ExportConflicts.changeStamp("""<rdf:Description darktable:xmp_version="6"/>"""))
        assertNull(ExportConflicts.changeStamp(File(tmp.root, "missing.xmp")))
    }

    // ---------------------------------------------------------------- set size and options

    @Test fun printSizeInPixelsAsDesktop() {
        // libs/export.c: ceilf(cm * dpi / 2.54), ceilf(inch * dpi)
        assertEquals(2363, printPixels(20.0, ExportSizeMode.CM, 300)) // 2362.2 up
        assertEquals(3000, printPixels(10.0, ExportSizeMode.INCH, 300))
        assertEquals(0, printPixels(0.0, ExportSizeMode.CM, 300))
        assertEquals(1191, printPixels(10.08, ExportSizeMode.CM, 300))
    }

    @Test fun sizeModesMapToTheEngine() {
        val d = ExportSettings()
        assertEquals(ExportSize.ORIGINAL, d.size)
        assertEquals(0 to 0, d.maxPixels)
        val px = d.copy(width = 1600, height = 0)
        assertNull(px.size)
        assertEquals(1600, px.options().maxWidth)
        assertEquals(0, px.options().maxHeight)
        assertNull(px.options().scale)
        val pc = d.copy(sizeMode = ExportSizeMode.PERCENT, percent = 50, width = 900, height = 900)
        assertEquals(0.5, pc.options().scale!!, 1e-9)
        assertEquals(0, pc.options().maxWidth) // by scale: no size limit
        val print = d.copy(sizeMode = ExportSizeMode.INCH, printWidth = 4.0, printHeight = 6.0, dpi = 240)
        assertEquals(960, print.options().maxWidth)
        assertEquals(1440, print.options().maxHeight)
        assertEquals(240, print.options().dpi)
        assertNull(d.options().dpi)
        assertEquals(ExportSize.E2048, d.withSize(ExportSize.E2048).size)
        assertEquals("50 %", pc.sizeLabel)
        assertEquals("4 × 6 in · 240 dpi", print.sizeLabel)
        assertEquals("1600 × ∞ px", px.sizeLabel)
    }

    @Test fun formatOptionsOnlyForTheirFormatAndWhenNotDefault() {
        val d = ExportSettings()
        val o = d.options()
        // darktable's defaults send nothing new: an engine built before X1 takes them
        assertEquals(setOf("format", "quality", "bit_depth", "max_width", "max_height", "upscale", "high_quality", "profile"), o.toJson().keys)
        val j = d.copy(jpegSubsample = 1, pngCompression = 9, intent = ExportIntent.RELATIVE, upscale = true, style = "s|t", styleAppend = true,
            metadataFlags = ExportMetadata.EXIF, profile = ExportProfile.LIN_PROPHOTO).options()
        assertEquals(1, j.jpegSubsample)
        assertNull(j.pngCompression) // not PNG
        assertEquals(ExportIntent.RELATIVE, j.intent)
        assertTrue(j.upscale)
        assertEquals("s|t", j.style)
        assertEquals(ExportMetadata.EXIF, j.metadataFlags)
        val json = j.toJson()
        assertEquals("relative", json["intent"].toString().trim('"'))
        assertEquals("linprophoto", json["profile"].toString().trim('"'))
        assertEquals("true", json["style_append"].toString())
        assertEquals(j, ExportOptions.fromJson(json))
        val t = d.withFormat(ExportFormat.TIFF).copy(tiffCompression = 1, tiffCompressionLevel = 9, tiffGrayscale = true).options()
        assertEquals(1, t.tiffCompression); assertEquals(9, t.tiffCompressionLevel); assertEquals(true, t.tiffGrayscale)
        val w = d.withFormat(ExportFormat.WEBP).copy(webpLossless = true, webpHint = 2).options()
        assertEquals(true, w.webpLossless); assertEquals(2, w.webpHint)
        assertTrue(!d.withFormat(ExportFormat.WEBP).copy(webpLossless = true).lossy)
    }

    @Test fun formatsOfDarktable58() {
        val d = ExportSettings()
        // EXR starts at darktable's 32-bit float; J2K has no bit depth choice; extensions as the format modules
        assertEquals(32, d.withFormat(ExportFormat.EXR).bitDepth)
        assertEquals(listOf(8), ExportSettings.bitDepths(ExportFormat.J2K))
        assertEquals("jp2", d.withFormat(ExportFormat.J2K).extension)
        assertEquals("16 bit (float)", ExportSettings.bitDepthLabel(ExportFormat.EXR, 16))
        val tf = d.withFormat(ExportFormat.TIFF).copy(bitDepth = 16, tiffFloat = true)
        assertTrue(tf.floatChoice); assertEquals(true, tf.options().tiffFloat)
        assertNull(tf.copy(bitDepth = 8).options().tiffFloat)
        val a = d.withFormat(ExportFormat.AVIF).copy(bitDepth = 12, avifLossless = true)
        assertTrue(!a.lossy); assertEquals(true, a.options().avifLossless); assertEquals(12, a.options().bitDepth)
        val j = d.withFormat(ExportFormat.JXL).copy(bitDepth = 16, jxlFloat = true, jxlEffort = 3).options()
        assertEquals(true, j.jxlFloat); assertEquals(3, j.jxlEffort)
        assertNull(d.withFormat(ExportFormat.JXL).options().jxlEffort) // darktable's default not sent
        val e = d.withFormat(ExportFormat.EXR).copy(exrCompression = 9).options()
        assertEquals(9, e.exrCompression); assertNull(e.webpHint)
        for (o in listOf(tf.options(), a.options(), j, e)) assertEquals(o, ExportOptions.fromJson(o.toJson()))
    }

    @Test fun defaultsFileKeepsTheNewChoices() {
        val f = File(tmp.root, "export-defaults.json")
        val s = ExportSettings().withFormat(ExportFormat.TIFF).copy(sizeMode = ExportSizeMode.CM, printWidth = 20.5, printHeight = 30.0, dpi = 360,
            upscale = true, intent = ExportIntent.ABSOLUTE, style = "folder|mine", styleAppend = true, metadataFlags = ExportMetadata.EXIF or ExportMetadata.TAG,
            tiffCompression = 0, tiffCompressionLevel = 3, tiffGrayscale = true, webpLossless = true, webpHint = 3, jpegSubsample = 4, pngCompression = 1,
            onConflict = ExportConflict.OVERWRITE_IF_CHANGED, percent = 35, width = 10, height = 20, profile = ExportProfile.PQ_P3,
            tiffFloat = true, jxlFloat = true, avifLossless = true, jxlEffort = 2, exrCompression = 8)
        ExportDefaults.store(f, s)
        assertEquals(s, ExportDefaults.load(f))
        // a file from before X1: the quick size is read, the rest is darktable's
        f.writeText("""{"format":"JPEG","size":"E3840"}""")
        val old = ExportDefaults.load(f)!!
        assertEquals(ExportSize.E3840, old.size)
        assertEquals(ExportConflict.UNIQUE, old.onConflict)
        assertEquals(ExportMetadata.DEFAULT, old.metadataFlags)
    }

    // ---------------------------------------------------------------- variables

    @Test fun exifAndMoreVariables() {
        val item = SeriesItem("IMG_7.CR2", "/sdcard/DCIM/trip/IMG_7.CR2", "/sdcard/DCIM/trip/IMG_7.CR2.xmp")
        val info = ImageInfo(6000, 4000, 6024, 4020, ImageClass.BAYER, false,
            Exif("Canon", "EOS R", "RF 24-105", 400.0, 4.0, 1.0 / 250, 50.0, "2025:07:14 18:30:05"), 3, listOf(0, 2))
        val now = LocalDateTime.of(2026, 12, 8, 9, 5, 7)
        assertEquals("2025-07-14_183005_IMG_7.jpg",
            ExportNames.name("\$(EXIF.YEAR)-\$(EXIF.MONTH)-\$(EXIF.DAY)_\$(EXIF.HOUR)\$(EXIF.MINUTE)\$(EXIF.SECOND)_\$(FILE.NAME)", item, 1, "jpg", now, info))
        assertEquals("ISO400_1_250_f4.0_50.0mm_Canon_EOS R_RF 24-105.jpg",
            ExportNames.name("ISO\$(EXIF.ISO)_\$(EXIF.EXPOSURE)_f\$(EXIF.APERTURE)_\$(EXIF.FOCAL.LENGTH)mm_\$(EXIF.MAKER)_\$(EXIF.MODEL)_\$(EXIF.LENS)", item, 1, "jpg", now, info))
        assertEquals("3_red,green_trip_26_export_darktable_2048.jpg",
            ExportNames.name("\$(STARS)_\$(LABELS)_\$(ROLL.NAME)_\$(YEAR.SHORT)_\$(JOBCODE)_\$(DARKTABLE.NAME)_\$(WIDTH.MAX)", item, 1, "jpg", now, info, 2048, 2048))
        // without the image info the EXIF variables are empty, as desktop with no data
        assertEquals("_IMG_7.jpg", ExportNames.name("\$(EXIF.ISO)_\$(FILE_NAME)", item, 1, "jpg", now))
        // every variable of the sheet expands to something or nothing, never stays as text
        for ((_, vars) in ExportNames.GROUPS) for (v in vars)
            assertTrue(v, !ExportNames.name("x\$($v)", item, 1, "jpg", now, info).contains("$("))
    }

    @Test fun exposureWordsAsDarktable() {
        assertEquals("1_250", ExportNames.exposure(1.0 / 250))
        assertEquals("1_2", ExportNames.exposure(0.5))
        assertEquals("1_1.3", ExportNames.exposure(1 / 1.3))
        assertEquals("2″", ExportNames.exposure(2.0))
        assertEquals("2.5″", ExportNames.exposure(2.5))
    }

    // ---------------------------------------------------------------- whole exports on the stand-in engine

    private fun controller(): Pair<DarkroomController, File> {
        val dir = tmp.root
        val engine = InterfacePreview.engine(TestSetup.schemaText, FakeEngine.Timing.NONE)
        runBlocking { engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path)) }
        val c = DarkroomController(engine, TestSetup.schema, TestSetup.builtins, TestSetup.layouts(dir), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val full = InterfacePreview.series(File(dir, "series"))
        runBlocking { c.start(full.copy(items = full.items.take(2)), 0, filmstrip = false, thumbnails = false) }
        val out = File(dir, "delivered")
        c.exports.delivery = FolderExportDelivery(File(dir, "scratch"), out)
        c.exports.set { it.withFormat(ExportFormat.PNG).copy(width = 300, height = 300) }
        return c to out
    }

    private fun run(c: DarkroomController): ExportJob = runBlocking {
        assertTrue(c.exports.start())
        withTimeout(30_000) { while (c.exports.job.value?.running != false) delay(5) }
        c.exports.job.value!!
    }

    private fun files(d: File) = d.listFiles()?.filter { it.isFile }?.map { it.name }?.sorted() ?: emptyList()

    @Test fun exportTwiceMakesUniqueNamesThenSkipsThenOverwrites() {
        val (c, out) = controller()
        val base = c.state.value.current!!.fileName.substringBeforeLast('.')
        run(c)
        assertEquals(ExportPhase.DONE, run(c).phase)
        assertEquals(listOf("$base.png", "${base}_01.png"), files(out))
        c.exports.set { it.copy(onConflict = ExportConflict.SKIP) }
        val skipped = run(c)
        assertEquals(ExportPhase.DONE, skipped.phase)
        assertEquals(0, skipped.finished)
        assertEquals(1, skipped.skipped)
        assertEquals("skipping $base.png", skipped.message)
        assertEquals(2, files(out).size)
        File(out, "$base.png").writeText("old")
        c.exports.set { it.copy(onConflict = ExportConflict.OVERWRITE) }
        assertEquals(1, run(c).finished)
        assertEquals(2, files(out).size)
        assertTrue("written over", File(out, "$base.png").length() > 3)
    }

    @Test fun seriesWithOnePatternGetsUniqueNames() {
        val (c, out) = controller()
        c.exports.set { it.copy(scope = ExportScope.SERIES, namePattern = "same") }
        val j = run(c)
        assertEquals(2, j.finished)
        assertEquals(listOf("same.png", "same_01.png"), files(out))
    }

    @Test fun overwriteIfChangedLeavesAFileNewerThanTheEdit() {
        val (c, out) = controller()
        val item = c.state.value.current!!
        val base = item.fileName.substringBeforeLast('.')
        c.exports.set { it.copy(onConflict = ExportConflict.OVERWRITE_IF_CHANGED) }
        assertEquals(1, run(c).finished) // nothing there: written
        val f = File(out, "$base.png")
        f.writeText("kept")
        // the file is newer than the photo's last change (the stand-in's sidecar has no change timestamp: darktable's 0,
        // "never changed"), so it is left, as desktop does; the comparison itself: conflictPolicies
        f.setLastModified((ExportConflicts.changeStamp(File(item.xmpPath)) ?: 0L) + 60_000)
        val second = run(c)
        assertEquals(1, second.skipped)
        assertEquals(0, second.finished)
        assertEquals("kept", f.readText())
    }
}
