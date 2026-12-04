// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.lpl.StubLpl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder

/**
 * Brief P8c: photos whose EXIF orientation is not 1 (a JPEG made here, and a copy of the public test RAW with its
 * IFD0 orientation tag set) must render upright everywhere the app renders them: the darkroom, the LightPhotoLibrary
 * preview (also as stored by the stub server), the export, and the library's thumbnails. Results go to
 * files/p2b-test/p8c-results.txt; the pictures to files/p2b-test/p8c-*.jpg.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class P8cScenarioTest {
    private val res = "p8c-results.txt"
    private val stubs = ArrayList<StubLpl>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @get:org.junit.Rule val guard = HangGuard.rule(10)

    @After fun tearDown() {
        scenario?.let { sc -> runCatching { sc.onActivity { it.vm.leaveDarkroom() } }; Thread.sleep(500); sc.close() }
        stubs.forEach { it.close() }
    }

    private val dir: File by lazy { File(TestFiles.ctx.filesDir, "p8c-input").apply { mkdirs() } }

    /**
     * A landscape JPEG (600 x 400 stored pixels) with a red block in the stored top-left corner and a blue one in
     * the stored bottom-right, tagged with EXIF orientation [o].
     */
    private fun jpeg(o: Int): File {
        val f = File(dir, "P8C_ORIENT_$o.jpg")
        if (f.isFile) return f
        val bmp = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(128, 128, 128))
        c.drawRect(0f, 0f, 150f, 100f, Paint().apply { color = Color.rgb(230, 20, 20) })
        c.drawRect(450f, 300f, 600f, 400f, Paint().apply { color = Color.rgb(20, 20, 230) })
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        bmp.recycle()
        ExifInterface(f.path).apply {
            setAttribute(ExifInterface.TAG_MAKE, "P8C test")
            setAttribute(ExifInterface.TAG_ORIENTATION, o.toString())
            saveAttributes()
        }
        assertEquals("orientation written", o, ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        return f
    }

    /** A copy of the public test RAW (a CR2, TIFF-based) with its IFD0 orientation tag (274) set to [o]. */
    private fun raw(o: Int): File {
        val f = File(dir, "P8C_ORIENT_$o.${TestFiles.raw.extension}")
        if (f.isFile) return f
        val b = TestFiles.raw.readBytes()
        val le = b[0] == 'I'.code.toByte()
        fun u16(p: Int) = if (le) (b[p].toInt() and 0xff) or ((b[p + 1].toInt() and 0xff) shl 8) else ((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff)
        fun u32(p: Int) = if (le) u16(p) or (u16(p + 2) shl 16) else (u16(p) shl 16) or u16(p + 2)
        val ifd0 = u32(4)
        val n = u16(ifd0)
        val e = (0 until n).map { ifd0 + 2 + 12 * it }.firstOrNull { u16(it) == 274 } ?: error("the test RAW has no IFD0 orientation tag")
        assertEquals("orientation is a SHORT", 3, u16(e + 2))
        if (le) { b[e + 8] = o.toByte(); b[e + 9] = 0 } else { b[e + 8] = 0; b[e + 9] = o.toByte() }
        f.writeBytes(b)
        return f
    }

    private fun portrait(w: Int, h: Int) = h > w

    /** The colour at a fraction of the picture, as "r,g,b". */
    private fun rgbAt(img: RenderedImage, fx: Double, fy: Double): IntArray {
        val x = (fx * (img.width - 1)).toInt(); val y = (fy * (img.height - 1)).toInt()
        val i = (y * img.width + x) * 4
        return intArrayOf(img.rgba[i].toInt() and 0xff, img.rgba[i + 1].toInt() and 0xff, img.rgba[i + 2].toInt() and 0xff)
    }

    private fun red(p: IntArray) = p[0] > 150 && p[1] < 100 && p[2] < 100
    private fun blue(p: IntArray) = p[2] > 150 && p[0] < 100 && p[1] < 100

    /**
     * Where the stored top-left corner (red) is shown for each EXIF orientation (darktable's flip of the tag, as
     * every viewer): 1 top-left, 6 (turn 90 clockwise) top-right, 8 (turn 90 counter-clockwise) bottom-left.
     */
    private val redCorner = mapOf(1 to (0.05 to 0.05), 6 to (0.95 to 0.05), 8 to (0.05 to 0.95), 3 to (0.95 to 0.95))

    private fun bitmapOf(img: RenderedImage): Bitmap {
        val f = File.createTempFile("p8c", ".jpg", dir)
        PreviewJpeg.write(img, f, 95)
        return BitmapFactory.decodeFile(f.path).also { f.delete() }
    }

    /**
     * o1: through the engine the app uses: image_info, render size, the darkroom's preview render, the
     * LightPhotoLibrary preview (full pipe) and the export are upright; the export's orientation tag is 1 or absent.
     */
    @Test
    fun o1_engineRendersRotatedFilesUpright() = runBlocking<Unit> {
        TestFiles.engine()
        AppHost.controller.closePhoto()
        val cases = listOf("jpeg1" to jpeg(1), "jpeg6" to jpeg(6), "jpeg8" to jpeg(8), "jpeg3" to jpeg(3), "raw6" to raw(6), "raw8" to raw(8))
        val problems = ArrayList<String>()
        AppHost.controller.withEngine { e ->
            for ((name, f) in cases) {
                val o = name.last().digitToInt()
                runCatching { e.close() }
                File(f.path + ".xmp").delete()
                e.open(f.path, null)
                try {
                    val info = e.imageInfo()
                    val full = e.renderSize(1.0)
                    val prev = e.renderPreview(400)
                    val lpl = AppHost.previewPicture(e)
                    val pv = File(TestFiles.out, "p8c-o1-$name-lpl.jpg").apply { delete() }
                    PreviewJpeg.write(lpl, pv, AppHost.PREVIEW_QUALITY)
                    val ex = File(TestFiles.out, "p8c-o1-$name-export.jpg").apply { delete() }
                    e.export(ex.path, ExportOptions(quality = 90, maxWidth = 800, maxHeight = 800, profile = ExportProfile.SRGB))
                    val eo = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(ex.path, eo)
                    val exTag = ExifInterface(ex.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
                    val pvTag = ExifInterface(pv.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
                    val line = "info ${info.width}x${info.height} raw ${info.rawWidth}x${info.rawHeight}; size ${full.w}x${full.h}; " +
                        "preview ${prev.width}x${prev.height}; lpl ${lpl.width}x${lpl.height} tag $pvTag; export ${eo.outWidth}x${eo.outHeight} tag $exTag"
                    TestFiles.record(res, "o1_$name", line)
                    val wantPortrait = o in setOf(5, 6, 7, 8)
                    // the stored pixels are landscape in every fixture
                    if (portrait(full.w, full.h) != wantPortrait) problems += "$name render size ${full.w}x${full.h}"
                    if (portrait(prev.width, prev.height) != wantPortrait) problems += "$name darkroom preview ${prev.width}x${prev.height}"
                    if (portrait(lpl.width, lpl.height) != wantPortrait) problems += "$name LPL preview ${lpl.width}x${lpl.height}"
                    if (portrait(eo.outWidth, eo.outHeight) != wantPortrait) problems += "$name export ${eo.outWidth}x${eo.outHeight}"
                    if (exTag !in setOf(0, 1)) problems += "$name export carries orientation tag $exTag"
                    if (pvTag !in setOf(0, 1)) problems += "$name LPL preview carries orientation tag $pvTag"
                    if (name.startsWith("jpeg")) {
                        val (fx, fy) = redCorner.getValue(o)
                        for ((what, img) in listOf("darkroom preview" to prev, "LPL preview" to lpl)) {
                            val p = rgbAt(img, fx, fy)
                            if (!red(p)) problems += "$name $what: no red at ($fx, $fy), found ${p.joinToString(",")}"
                            val q = rgbAt(img, 1 - fx, 1 - fy)
                            if (!blue(q)) problems += "$name $what: no blue at (${1 - fx}, ${1 - fy}), found ${q.joinToString(",")}"
                        }
                    }
                } finally {
                    runCatching { e.close() }
                }
            }
        }
        TestFiles.record(res, "o1_problems", problems.joinToString("; ").ifEmpty { "none" })
        assertTrue(problems.joinToString("; "), problems.isEmpty())
        TestFiles.record(res, "o1", "passed")
    }

    private fun waitFor(what: String, ms: Long = 180_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out: $what")
            Thread.sleep(50)
        }
    }

    private fun handOff(s: StubLpl, id: Long) = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("lpldt://edit?server=${URLEncoder.encode(s.url, "UTF-8")}&ids=$id&start=$id&title=P8c")
    ).addCategory(Intent.CATEGORY_BROWSABLE).setPackage("app.dtandroid").setClassName(TestFiles.ctx, MainActivity::class.java.name)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * o2: the whole LightPhotoLibrary round: the rotated JPEG (orientation 6) and RAW (orientation 8) handed off from
     * the stub server, opened in the darkroom (its picture portrait), changed, "done"; the preview the stub stores is
     * portrait, upright and carries no orientation tag that would turn it again.
     */
    @Test
    fun o2_lplPreviewOfRotatedPhotosIsUpright() {
        TestFiles.engine()
        for ((id, f) in listOf(81L to jpeg(6), 82L to raw(8))) {
            val s = StubLpl().also { stubs += it }
            s.add(StubLpl.Photo(id, f.name, f.readBytes(), rating = 1))
            LplLocal.servers.put(s.origin, "Phone", null)
            scenario = ActivityScenario.launch(handOff(s, id))
            var vm: AppViewModel? = null
            scenario!!.onActivity { vm = it.vm }
            val v = vm!!
            waitFor("darkroom with ${f.name} open", 300_000) { v.screen.value == Screen.DARKROOM && v.controller.state.value.info != null }
            waitFor("darkroom picture") { v.controller.state.value.preview != null }
            val dp = v.controller.state.value.preview!!.image
            TestFiles.record(res, "o2_${f.name}_darkroom", "${dp.width}x${dp.height}")
            assertTrue("${f.name}: darkroom picture ${dp.width}x${dp.height} is not portrait", portrait(dp.width, dp.height))
            val j = v.controller.launch { setParam(InstanceKey("exposure", 0), "exposure", JsonPrimitive(0.4)) }
            waitFor("change applied") { j.isCompleted }
            scenario!!.onActivity { it.vm.leaveDarkroom() }
            waitFor("XMP and preview at LPL for ${f.name}") { s.photos[id]!!.xmpPosts >= 1 && s.photos[id]!!.previewPosts >= 1 }
            val pv = s.photos[id]!!.preview!!
            File(TestFiles.out, "p8c-o2-${f.name}-stored-preview.jpg").writeBytes(pv)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(pv, 0, pv.size, o)
            val tag = ExifInterface(ByteArrayInputStream(pv)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
            val q = s.seen.filter { it.method == "POST" && it.path.startsWith("/api/photos/$id/preview") }.map { it.path }
            TestFiles.record(res, "o2_${f.name}_stored", "${o.outWidth}x${o.outHeight} tag $tag posts $q")
            assertTrue("${f.name}: stored preview ${o.outWidth}x${o.outHeight} is not portrait", portrait(o.outWidth, o.outHeight))
            assertTrue("${f.name}: stored preview carries orientation tag $tag", tag in setOf(0, 1))
            assertTrue("${f.name}: the render is upright, so no oriented=0: $q", q.none { it.contains("oriented=0") })
            if (f.extension == "jpg") {
                val bmp = BitmapFactory.decodeByteArray(pv, 0, pv.size)
                val tr = bmp.getPixel((bmp.width * 0.95).toInt(), (bmp.height * 0.05).toInt())
                TestFiles.record(res, "o2_${f.name}_top_right", "${Color.red(tr)},${Color.green(tr)},${Color.blue(tr)}")
                assertTrue("${f.name}: the stored top-left (red) is not at the top right", Color.red(tr) > 150 && Color.green(tr) < 100 && Color.blue(tr) < 100)
            }
            scenario!!.close(); scenario = null
        }
        TestFiles.record(res, "o2", "passed")
    }

    /** o3: the library's thumbnail of a photo without history (embedded preview, or the decoded JPEG) is upright. */
    @Test
    fun o3_libraryThumbnailOfRotatedPhotoIsUpright() = runBlocking<Unit> {
        TestFiles.engine()
        for (o in listOf(6, 8)) {
            val f = jpeg(o)
            val bmp = AppLibrary.uprightThumbnail(f) ?: error("no thumbnail for ${f.name}")
            TestFiles.record(res, "o3_jpeg$o", "${bmp.width}x${bmp.height}")
            assertTrue("thumbnail of orientation $o is ${bmp.width}x${bmp.height}", portrait(bmp.width, bmp.height))
            val (fx, fy) = redCorner.getValue(o)
            val p = bmp.getPixel((fx * (bmp.width - 1)).toInt(), (fy * (bmp.height - 1)).toInt())
            assertTrue("thumbnail of orientation $o: no red at ($fx, $fy)", Color.red(p) > 150 && Color.green(p) < 100 && Color.blue(p) < 100)
        }
        val r = AppLibrary.uprightThumbnail(raw(8))
        if (r != null) {
            TestFiles.record(res, "o3_raw8", "${r.width}x${r.height}")
            assertTrue("thumbnail of the RAW with orientation 8 is ${r.width}x${r.height}", portrait(r.width, r.height))
        }
        TestFiles.record(res, "o3", "passed")
    }
}
