// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.PrintPage
import app.dtandroid.darkroom.PrintSettings
import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.library.LibraryImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Brief X9: print. Each photo is rendered by darktable's export (dtb_export: the photo's edit, the chosen profile,
 * intent and style) at the size its place on the page needs at the chosen resolution, then laid out on one PDF page per
 * photo ([PrintPage.layout]) and handed to Android's print service. The print dialog may change the paper: the pages
 * are laid out again for the paper it picks.
 */
object X9Printing {
    /** a rendered photo: its file and pixel size */
    private class Rendered(val file: File, val w: Int, val h: Int)

    fun print(activity: Activity, photos: List<LibraryImage>, s: PrintSettings) {
        if (photos.isEmpty()) return
        AppEngine.scope.launch {
            X9Host.printStatus(AppText.get(R.string.x9h_print_rendering, 0, photos.size), true)
            val dir = File(activity.cacheDir, "print").apply { deleteRecursively(); mkdirs() }
            val out = ArrayList<Rendered>()
            var error: String? = null
            for ((i, r) in photos.withIndex()) {
                X9Host.printStatus(AppText.get(R.string.x9h_print_rendering, i + 1, photos.size), true)
                try {
                    out += render(r, s, File(dir, "page-$i.jpg"))
                } catch (e: Exception) {
                    error = AppText.get(R.string.x9h_print_failed, r.fileName, e.message ?: e.javaClass.simpleName)
                    break
                }
            }
            if (error != null || out.isEmpty()) { X9Host.printStatus(error, false); return@launch }
            withContext(Dispatchers.Main) {
                val pm = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                if (pm == null) { X9Host.printStatus(AppText.get(R.string.x9h_print_no_service), false); return@withContext }
                val name = if (photos.size == 1) photos[0].fileName.substringBeforeLast('.') else "darktable ${photos.size}"
                runCatching { pm.print(name, Adapter(out, s), attributes(s)) }
                    .onSuccess { X9Host.printStatus(AppText.get(R.string.x9h_print_sent), false) }
                    .onFailure { X9Host.printStatus(AppText.get(R.string.x9h_print_failed, name, it.message ?: it.javaClass.simpleName), false) }
            }
        }
    }

    /** the photo rendered so its longer side has the pixels the image rectangle needs on the page, either way round */
    private suspend fun render(r: LibraryImage, s: PrintSettings, file: File): Rendered {
        val w = (r.width ?: 3).toDouble()
        val h = (r.height ?: 2).toDouble()
        // the photo may be turned by its edit: the box is the larger of both ways round
        val a = PrintPage.renderSize(PrintPage.layout(s, w, h))
        val b = PrintPage.renderSize(PrintPage.layout(s, h, w))
        val side = maxOf(a.first, a.second, b.first, b.second)
        val opts = ExportOptions(
            maxWidth = side, maxHeight = side, upscale = true, quality = 95,
            profile = ExportProfile.entries.firstOrNull { it.json == s.profile } ?: ExportProfile.IMAGE,
            intent = ExportIntent.entries.firstOrNull { it.json == s.intent } ?: ExportIntent.IMAGE,
            dpi = s.dpi, style = s.style, styleAppend = s.styleAppend,
        )
        if (AppHost.engineReady(30_000) == null) throw IllegalStateException(AppText.get(R.string.lib_engine_not_started))
        AppHost.controller.withPhotoSession(r.path, r.xmpPath) { e -> e.export(file.path, opts) }
            ?: throw IllegalStateException(AppText.get(R.string.x9h_print_not_rendered))
        val o = withContext(Dispatchers.IO) { BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) } }
        if (o.outWidth <= 0) throw IllegalStateException(AppText.get(R.string.x9h_print_not_rendered))
        return Rendered(file, o.outWidth, o.outHeight)
    }

    /** the print dialog's first paper and orientation: the screen's (a size Android does not know keeps the dialog's own) */
    private fun attributes(s: PrintSettings): PrintAttributes {
        val b = PrintAttributes.Builder().setColorMode(PrintAttributes.COLOR_MODE_COLOR).setMinMargins(PrintAttributes.Margins.NO_MARGINS)
        mediaSize(s.paperSize.android)?.let { m -> b.setMediaSize(if (s.landscape) m.asLandscape() else m.asPortrait()) }
        return b.build()
    }

    private fun mediaSize(name: String?): PrintAttributes.MediaSize? = when (name) {
        "ISO_A3" -> PrintAttributes.MediaSize.ISO_A3
        "ISO_A4" -> PrintAttributes.MediaSize.ISO_A4
        "ISO_A5" -> PrintAttributes.MediaSize.ISO_A5
        "ISO_A6" -> PrintAttributes.MediaSize.ISO_A6
        "NA_LETTER" -> PrintAttributes.MediaSize.NA_LETTER
        "NA_LEGAL" -> PrintAttributes.MediaSize.NA_LEGAL
        "NA_INDEX_4X6" -> PrintAttributes.MediaSize.NA_INDEX_4X6
        "NA_GOVT_LETTER" -> PrintAttributes.MediaSize.NA_GOVT_LETTER
        else -> null
    }

    /** one page per photo, laid out for the paper the dialog has chosen */
    private class Adapter(private val pages: List<Rendered>, private val s: PrintSettings) : PrintDocumentAdapter() {
        private var pageMm = s.pageMm

        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
            val m = new.mediaSize
            val was = pageMm
            if (m != null) {
                val a = PrintPage.milsToMm(m.widthMils); val b = PrintPage.milsToMm(m.heightMils)
                pageMm = if (m.isPortrait) minOf(a, b) to maxOf(a, b) else maxOf(a, b) to minOf(a, b)
            }
            val info = PrintDocumentInfo.Builder("darktable-print.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                .setPageCount(pages.size).build()
            callback.onLayoutFinished(info, was != pageMm || old == null)
        }

        override fun onWrite(ranges: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal?, callback: WriteResultCallback) {
            val doc = PdfDocument()
            try {
                val (pw, ph) = pageMm
                val wPt = PrintPage.mmToPoints(pw); val hPt = PrintPage.mmToPoints(ph)
                val k = wPt / pw
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                val written = ArrayList<PageRange>()
                for ((i, r) in pages.withIndex()) {
                    if (cancel?.isCanceled == true) { callback.onWriteCancelled(); return }
                    if (ranges.none { i >= it.start && i <= it.end } && ranges.none { it == PageRange.ALL_PAGES }) continue
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(wPt.toInt(), hPt.toInt(), i).create())
                    val lay = PrintPage.layout(s, r.w.toDouble(), r.h.toDouble(), pw, ph)
                    // the PDF page is in points; the bitmap keeps its own pixels in the PDF (it is scaled, not resampled)
                    val bmp = BitmapFactory.decodeFile(r.file.path)
                    if (bmp != null) {
                        val c: Canvas = page.canvas
                        c.save()
                        c.clipRect(RectF((lay.area.x * k).toFloat(), (lay.area.y * k).toFloat(), (lay.area.right * k).toFloat(), (lay.area.bottom * k).toFloat()))
                        c.drawBitmap(bmp, null, RectF((lay.image.x * k).toFloat(), (lay.image.y * k).toFloat(), (lay.image.right * k).toFloat(), (lay.image.bottom * k).toFloat()), paint)
                        c.restore()
                        bmp.recycle()
                    }
                    doc.finishPage(page)
                    written += PageRange(i, i)
                }
                FileOutputStream(dest.fileDescriptor).use { doc.writeTo(it) }
                callback.onWriteFinished(if (written.size == pages.size) arrayOf(PageRange.ALL_PAGES) else written.toTypedArray())
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            } finally {
                doc.close()
            }
        }
    }
}
