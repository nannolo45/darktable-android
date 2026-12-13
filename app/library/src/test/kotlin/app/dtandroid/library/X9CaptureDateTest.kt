// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Brief X9: a date/time changed by geotagging (darktable's sidecar) wins over the file's EXIF in the library index. */
class X9CaptureDateTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = JdbcSql()
    private val index = LibraryIndex(db)
    private val exif = ExifReader { _ -> ExifData("2024:05:18 10:21:07", "Canon EOS 5D", "EF 50mm", 50.0, 1.8, 0.004, 200, 6000, 4000) }
    private val scanner = LibraryScanner(index, exif, now = { 1_000L })

    @After fun close() = db.close()

    private fun desktopXmp() = String(javaClass.getResourceAsStream("/xmp/desktop-5x-metadata.xmp")!!.readBytes())

    @Test
    fun darktableFormOnly() {
        assertEquals("2021:03:04 05:06:07", darktableDate("2021:03:04 05:06:07"))
        assertEquals("2021:03:04 05:06:07", darktableDate(" 2021:03:04 05:06:07.250 "))
        assertNull(darktableDate("2021-03-04T05:06:07"))
        assertNull(darktableDate("2021:03:04"))
        assertNull(darktableDate(null))
    }

    @Test
    fun sidecarDateComesFirst() {
        val root = tmp.newFolder("photos")
        File(root, "A.CR2").writeBytes(ByteArray(16) { 1 })
        File(root, "B.CR2").writeBytes(ByteArray(16) { 1 })
        File(root, "C.CR2").writeBytes(ByteArray(16) { 1 })
        File(root, "A.CR2.xmp").writeText(desktopXmp().replace("2024:05:18 10:21:07.250", "2021:03:04 05:06:07"))
        // another program's sidecar (ISO form): the file's EXIF stays
        File(root, "B.CR2.xmp").writeText(desktopXmp().replace("2024:05:18 10:21:07.250", "2021-03-04T05:06:07"))
        scanner.scan(root, PhotoSourceKind.Folder)
        assertEquals("2021:03:04 05:06:07", index.get(File(root, "A.CR2").path, 0)!!.dateTaken)
        assertEquals("2024:05:18 10:21:07", index.get(File(root, "B.CR2").path, 0)!!.dateTaken)
        assertEquals("2024:05:18 10:21:07", index.get(File(root, "C.CR2").path, 0)!!.dateTaken)
    }
}
