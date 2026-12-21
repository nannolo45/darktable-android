// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.LocalDateTime

/** P10h: the export's file name pattern (desktop's variables), the picked folder's label, both kept with the defaults. */
class P10hExportNamesTest {
    private val item = SeriesItem("IMG_0042.CR2", "/storage/emulated/0/DCIM/trip/IMG_0042.CR2", "/storage/emulated/0/DCIM/trip/IMG_0042.CR2.xmp", version = 2)
    private val now = LocalDateTime.of(2026, 12, 8, 9, 5, 7)

    @Test
    fun theDefaultIsThePhotosName() {
        assertEquals("IMG_0042.jpg", ExportNames.name(ExportNames.DEFAULT_PATTERN, item, 1, "jpg", now))
        assertEquals("IMG_0042.jpg", ExportNames.name("", item, 1, "jpg", now))
    }

    @Test
    fun variablesAndSubfolders() {
        assertEquals("2026/12/trip_IMG_0042_0003.tif",
            ExportNames.name("\$(YEAR)/\$(MONTH)/\$(FILE_FOLDER)_\$(FILE_NAME)_\$(SEQUENCE)", item, 3, "tif", now))
        assertEquals("IMG_0042_v2_CR2_090507.jpg", ExportNames.name("\$(FILE_NAME)_v\$(VERSION)_\$(FILE_EXTENSION)_\$(HOUR)\$(MINUTE)\$(SECOND)", item, 1, "jpg", now))
        // an unknown variable is nothing, as desktop
        assertEquals("IMG_0042-.jpg", ExportNames.name("\$(FILE_NAME)-\$(NOT_A_VARIABLE)", item, 1, "jpg", now))
    }

    @Test
    fun darktablesOwnValuesForTheLibraryVariables() {
        // 5.8 parity: $(TITLE), $(TAGS), GPS… come from the engine (dtb_variables_expand); the phone's own stay its own
        val pattern = "\$(TITLE)_\$(GPS.LATITUDE)_\$(FILE_NAME)"
        assertEquals(listOf("TITLE", "GPS.LATITUDE", "FILE_NAME"), ExportNames.variablesOf(pattern))
        assertEquals("Sunset_N 43_IMG_0042.jpg", ExportNames.name(pattern, item, 1, "jpg", now,
            engine = mapOf("TITLE" to "Sunset", "GPS.LATITUDE" to "N 43", "FILE_NAME" to "ignored")))
        // without the engine's values they are nothing, as before
        assertEquals("__IMG_0042.jpg", ExportNames.name(pattern, item, 1, "jpg", now))
        // darktable 5.8: $(FILE.BASE_NAME), $(EXPORT.EXTENSION); no second extension when the name ends with it (any case)
        assertEquals("IMG_0042.jpg", ExportNames.name("\$(FILE.BASE_NAME).\$(EXPORT.EXTENSION)", item, 1, "jpg", now))
        assertEquals("IMG_0042.JPG", ExportNames.name("\$(FILE_NAME).\$(EXPORT.EXTENSION^^)", item, 1, "jpg", now, engine = mapOf("EXPORT.EXTENSION^^" to "JPG")))
        assertEquals("a/x.jpg", ExportNames.finish("a/x", item, "jpg"))
        assertTrue(ExportNames.isList("\$(CATEGORY_EACH[0,places])/\$(FILE_NAME)"))
    }

    @Test
    fun calculatedMetadataKeptAndSent() {
        val f = Files.createTempFile("x58", ".json").toFile()
        val s = ExportSettings(metadataFormulas = listOf("Xmp.dc.rights" to "by \$(CREATOR)", "Iptc.Application2.Caption" to ""))
        ExportDefaults.store(f, s)
        assertEquals(s.metadataFormulas, ExportDefaults.load(f)!!.metadataFormulas)
        assertEquals(s.metadataFormulas, s.options().metadataList)
        assertEquals(s.metadataFormulas, app.dtandroid.engine.api.ExportOptions.fromJson(s.options().toJson()).metadataList)
        f.delete()
    }

    @Test
    fun nothingLeavesTheFolder() {
        assertEquals("a/b/IMG_0042_.jpg", ExportNames.name("/../a//./b/\$(FILE_NAME)?", item, 1, "jpg", now))
        assertEquals("x_y.jpg", ExportNames.name("x:y", item, 1, "jpg", now))
        // a pattern ending in "/" falls back to the photo's name as the file
        assertEquals("out/IMG_0042.jpg", ExportNames.name("out/", item, 1, "jpg", now))
    }

    @Test
    fun folderLabels() {
        assertEquals("DCIM/Exports", ExportNames.folderLabel("content://com.android.externalstorage.documents/tree/primary%3ADCIM%2FExports"))
        assertEquals("1A2B-3C4D/Photos", ExportNames.folderLabel("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3APhotos"))
        assertEquals("phone storage", ExportNames.folderLabel("content://com.android.externalstorage.documents/tree/primary%3A"))
    }

    @Test
    fun folderAndPatternAreKept() {
        val f = Files.createTempDirectory("p10h").resolve("export-defaults.json").toFile()
        val s = ExportSettings(folder = "content://x/tree/primary%3ADCIM", namePattern = "\$(YEAR)/\$(FILE_NAME)")
        ExportDefaults.store(f, s)
        val back = ExportDefaults.load(f)!!
        assertEquals(s.folder, back.folder)
        assertEquals(s.namePattern, back.namePattern)
        // an older file without them: the defaults
        f.writeText("""{"format":"JPEG"}""")
        assertEquals(null, ExportDefaults.load(f)!!.folder)
        assertEquals(ExportNames.DEFAULT_PATTERN, ExportDefaults.load(f)!!.namePattern)
    }
}
