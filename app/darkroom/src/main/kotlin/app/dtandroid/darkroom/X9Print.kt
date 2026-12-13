// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Brief X9: desktop's print view (src/libs/print_settings.c, src/common/printing.c) as far as Android's print service can
 * take it: paper and orientation, unit and margins, the image area's alignment (3 x 3), fit or fill, the rendered
 * image's profile and intent, a style. The page is laid out here (pure maths, unit-tested); the app renders the photo
 * with darktable's export at the size this asks for and hands one PDF page per photo to Android's print service.
 * Desktop's printer profile, printer intent, black point compensation and media need a CUPS printer driver: Android's
 * print service takes a PDF and does its own colour handling, so they are not offered.
 */

/** Desktop's measurement units (plugins/print/print/unit). */
enum class PrintUnit(val key: String, val mm: Double) {
    MM("mm", 1.0), CM("cm", 10.0), INCH("inch", 25.4);

    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: MM }
}

/**
 * A paper size; [android] names Android's `PrintAttributes.MediaSize` constant the app picks for it (null: a custom size; the print dialog's
 * first choice; the user can change the paper there, and the page is laid out again for it).
 */
data class PaperSize(val key: String, val label: String, val widthMm: Double, val heightMm: Double, val android: String?) {
    companion object {
        val ALL = listOf(
            PaperSize("a4", "A4", 210.0, 297.0, "ISO_A4"),
            PaperSize("a3", "A3", 297.0, 420.0, "ISO_A3"),
            PaperSize("a5", "A5", 148.0, 210.0, "ISO_A5"),
            PaperSize("a6", "A6", 105.0, 148.0, "ISO_A6"),
            PaperSize("letter", "Letter", 215.9, 279.4, "NA_LETTER"),
            PaperSize("legal", "Legal", 215.9, 355.6, "NA_LEGAL"),
            PaperSize("4x6", "4 × 6 in", 101.6, 152.4, "NA_INDEX_4X6"),
            PaperSize("5x7", "5 × 7 in", 127.0, 177.8, null),
            PaperSize("8x10", "8 × 10 in", 203.2, 254.0, "NA_GOVT_LETTER"),
        )
        fun of(k: String?) = ALL.firstOrNull { it.key == k } ?: ALL[0]
    }
}

/** Desktop's image layout alignment: the 3 x 3 grid, 0 top left .. 4 centre .. 8 bottom right. */
object PrintAlign {
    const val CENTER = 4
    fun column(a: Int) = a.coerceIn(0, 8) % 3
    fun row(a: Int) = a.coerceIn(0, 8) / 3
}

/** What the print screen sets; desktop's defaults (17 mm margins, centre, portrait, mm, image settings, append history). */
data class PrintSettings(
    val paper: String = "a4",
    val landscape: Boolean = false,
    val unit: PrintUnit = PrintUnit.MM,
    /** millimetres */
    val top: Double = 17.0, val bottom: Double = 17.0, val left: Double = 17.0, val right: Double = 17.0,
    /** desktop's margins lock: one value for all four */
    val lockMargins: Boolean = false,
    val align: Int = PrintAlign.CENTER,
    /** false: the whole photo inside the area (desktop's layout); true: the area filled, the photo cut at its edges */
    val fill: Boolean = false,
    /** export profile key ("image" = image settings, "srgb", "adobergb", "displayp3") and intent ("image", "perceptual", ...) */
    val profile: String = "image",
    val intent: String = "image",
    /** a style applied for the print only (null: none) and its mode (desktop: append history) */
    val style: String? = null,
    val styleAppend: Boolean = true,
    /** the rendered photo's resolution on paper */
    val dpi: Int = 300,
) {
    val paperSize: PaperSize get() = PaperSize.of(paper)

    /** the page in millimetres as it is turned */
    val pageMm: Pair<Double, Double> get() = paperSize.let { p ->
        val w = min(p.widthMm, p.heightMm); val h = max(p.widthMm, p.heightMm)
        if (landscape) h to w else w to h
    }

    companion object {
        val DPIS = listOf(150, 240, 300, 360, 600)
        const val MAX_MARGIN_MM = 100.0
    }
}

/** A rectangle in millimetres from the page's top left corner. */
data class MmRect(val x: Double, val y: Double, val w: Double, val h: Double) {
    val right: Double get() = x + w
    val bottom: Double get() = y + h
}

/**
 * The page: its size, the image area (the page less the margins), where the photo goes ([image]: may reach outside the
 * area with fill; the area clips it) and the pixels to render for it at the settings' dpi ([pixelsW] x [pixelsH]).
 */
data class PrintLayout(val pageW: Double, val pageH: Double, val area: MmRect, val image: MmRect, val pixelsW: Int, val pixelsH: Int) {
    /** the part of the photo on paper (the image within the area) */
    val visible: MmRect get() {
        val x = max(image.x, area.x); val y = max(image.y, area.y)
        return MmRect(x, y, max(0.0, min(image.right, area.right) - x), max(0.0, min(image.bottom, area.bottom) - y))
    }
}

object PrintPage {
    const val MM_PER_INCH = 25.4

    /**
     * Lay out a photo of [photoW] x [photoH] (any unit: only the ratio counts) on a [pageW] x [pageH] mm page with the
     * settings' margins (they are shrunk together when they leave no room), alignment and fit / fill.
     */
    fun layout(s: PrintSettings, photoW: Double, photoH: Double, pageW: Double = s.pageMm.first, pageH: Double = s.pageMm.second): PrintLayout {
        var l = s.left.coerceAtLeast(0.0); var r = s.right.coerceAtLeast(0.0)
        var t = s.top.coerceAtLeast(0.0); var b = s.bottom.coerceAtLeast(0.0)
        // margins wider than the page leave a 1 mm area: shrink them in proportion
        if (l + r > pageW - 1) { val k = (pageW - 1) / (l + r); l *= k; r *= k }
        if (t + b > pageH - 1) { val k = (pageH - 1) / (t + b); t *= k; b *= k }
        val area = MmRect(l, t, pageW - l - r, pageH - t - b)
        val ratio = if (photoW > 0 && photoH > 0) photoW / photoH else 1.0
        val scaleFit = min(area.w / ratio, area.h)
        val scaleFill = max(area.w / ratio, area.h)
        val h = if (s.fill) scaleFill else scaleFit
        val w = h * ratio
        val col = PrintAlign.column(s.align); val row = PrintAlign.row(s.align)
        val x = area.x + (area.w - w) * col / 2.0
        val y = area.y + (area.h - h) * row / 2.0
        val image = MmRect(x, y, w, h)
        return PrintLayout(pageW, pageH, area, image, pixels(w, s.dpi), pixels(h, s.dpi))
    }

    /** pixels for [mm] at [dpi] */
    fun pixels(mm: Double, dpi: Int): Int = max(1, (mm / MM_PER_INCH * dpi).roundToInt())

    /** [mm] in [unit], rounded as desktop shows it (mm 0, cm 1, inch 2 decimals) */
    fun show(mm: Double, unit: PrintUnit): String {
        val v = mm / unit.mm
        return when (unit) {
            PrintUnit.MM -> String.format(java.util.Locale.ROOT, "%.0f", v)
            PrintUnit.CM -> String.format(java.util.Locale.ROOT, "%.1f", v)
            PrintUnit.INCH -> String.format(java.util.Locale.ROOT, "%.2f", v)
        }
    }

    /** a typed value in [unit] as millimetres (comma or point), clamped to 0 .. [PrintSettings.MAX_MARGIN_MM]; null when it does not read */
    fun parse(text: String, unit: PrintUnit): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }?.let { (it * unit.mm).coerceAtMost(PrintSettings.MAX_MARGIN_MM) }

    /** Android media sizes are in mils (1/1000 inch): a page in millimetres */
    fun milsToMm(mils: Int): Double = mils / 1000.0 * MM_PER_INCH

    /** points (1/72 inch) for a PDF page */
    fun mmToPoints(mm: Double): Double = mm / MM_PER_INCH * 72.0

    /**
     * Desktop's export size for the print: the longest side the photo must have so the image rectangle gets its pixels
     * (the engine keeps the ratio). Capped at [maxPx] (memory on a phone).
     */
    fun renderSize(layout: PrintLayout, maxPx: Int = 8000): Pair<Int, Int> {
        val k = min(1.0, maxPx.toDouble() / max(layout.pixelsW, layout.pixelsH))
        return max(1, (layout.pixelsW * k).roundToInt()) to max(1, (layout.pixelsH * k).roundToInt())
    }
}
