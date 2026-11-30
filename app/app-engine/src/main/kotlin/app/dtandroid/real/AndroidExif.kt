// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import app.dtandroid.library.ExifData
import app.dtandroid.library.ExifReader
import java.io.File

/**
 * Brief P8a: EXIF for the library index from androidx ExifInterface (it reads RAF, NEF, CR2, ARW, DNG, ORF, RW2, PEF,
 * SRW and the usual image formats). A file it cannot read gets nothing here; the engine's image information fills the
 * row when the photo is first opened ([AppLibrary.fromEngine]).
 */
object AndroidExif : ExifReader {
    override fun read(file: File): ExifData? {
        val e = runCatching { ExifInterface(file.path) }.getOrNull() ?: return null
        fun s(tag: String) = e.getAttribute(tag)?.trim()?.ifEmpty { null }
        fun d(tag: String) = e.getAttributeDouble(tag, Double.NaN).takeIf { !it.isNaN() && it > 0 }
        fun i(tag: String) = e.getAttributeInt(tag, 0).takeIf { it > 0 }
        val make = s(ExifInterface.TAG_MAKE)
        val model = s(ExifInterface.TAG_MODEL)
        val camera = listOfNotNull(make, model?.removePrefix(make ?: "\u0000")?.trim()).joinToString(" ").ifEmpty { null }
        val data = ExifData(
            dateTaken = s(ExifInterface.TAG_DATETIME_ORIGINAL) ?: s(ExifInterface.TAG_DATETIME),
            camera = camera,
            lens = s(ExifInterface.TAG_LENS_MODEL),
            focalLength = d(ExifInterface.TAG_FOCAL_LENGTH),
            aperture = d(ExifInterface.TAG_F_NUMBER),
            exposureTime = d(ExifInterface.TAG_EXPOSURE_TIME),
            iso = i(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY),
            width = i(ExifInterface.TAG_IMAGE_WIDTH) ?: i(ExifInterface.TAG_PIXEL_X_DIMENSION),
            height = i(ExifInterface.TAG_IMAGE_LENGTH) ?: i(ExifInterface.TAG_PIXEL_Y_DIMENSION),
        )
        return data.takeIf { it != ExifData() }
    }

    /** Brief P8c: the file's EXIF orientation tag (1 to 8; 1 when it has none or it cannot be read). */
    fun orientation(file: File): Int =
        runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
            .getOrNull()?.takeIf { it in 1..8 } ?: ExifInterface.ORIENTATION_NORMAL

    /** Brief P8c: [bmp] (stored pixels) turned and mirrored as EXIF orientation [o] says; [bmp] itself for 1. */
    fun upright(bmp: Bitmap, o: Int): Bitmap {
        val m = Matrix()
        when (o) {
            2 -> m.setScale(-1f, 1f)
            3 -> m.setRotate(180f)
            4 -> m.setScale(1f, -1f)
            5 -> { m.setRotate(90f); m.postScale(-1f, 1f) }
            6 -> m.setRotate(90f)
            7 -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
            8 -> m.setRotate(-90f)
            else -> return bmp
        }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (out !== bmp) bmp.recycle()
        return out
    }

    /** The embedded preview (JPEG) of a photo, for thumbnails of photos without history; null when there is none. */
    fun embeddedPreview(file: File): ByteArray? = runCatching { ExifInterface(file.path).thumbnailBytes }.getOrNull()
}
