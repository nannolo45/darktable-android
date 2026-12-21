// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportMetadata
import app.dtandroid.engine.api.ExportProfile
import kotlin.math.ceil

/*
 * Work package X1 (export parity): the parts of desktop darktable's export module the phone lacked (docs/inventory/
 * gap-list.md X1): "on conflict" of storage "file on disk" (imageio/storage/disk.c), "set size" in pixels, by scale and
 * in print size (libs/export.c), allow upscaling, rendering intent, the built-in profiles, style at export with its mode,
 * the format options and the metadata flags. The labels are darktable's (manual: "export").
 */

/** Desktop's "set size" (libs/export.c dt_dimensions_type_t): in pixels (0 = no limit), by scale (the phone: percent), in cm or inch for print. */
enum class ExportSizeMode { PIXELS, PERCENT, CM, INCH }

/** Desktop's "on conflict" of storage "file on disk" (disk.c dt_disk_onconflict_actions_t), default "create unique filename". */
enum class ExportConflict(private val en: String, private val id: Int) {
    UNIQUE("create unique filename", R.string.x1_conflict_unique),
    OVERWRITE("overwrite", R.string.x1_conflict_overwrite),
    OVERWRITE_IF_CHANGED("overwrite if changed", R.string.x1_conflict_if_changed),
    SKIP("skip", R.string.x1_conflict_skip);

    val label: String get() = AppText.or(id, en)
}

/** What to do with one file when the folder may already hold one of its name ([ExportConflicts.decide]). */
sealed interface ConflictDecision {
    /** write the file as [name]; [replace]: over the file of that name */
    data class Write(val name: String, val replace: Boolean) : ConflictDecision
    /** "skip": a file of that name is there */
    data object Skip : ConflictDecision
    /** "overwrite if changed": the file there is newer than the photo's last change */
    data object Unchanged : ConflictDecision
}

object ExportConflicts {
    /**
     * Desktop's unique name (disk.c): `name.ext` when free, else `name_01.ext`, `name_02.ext`, … (the number has at least
     * two digits). Only the file's own name changes; the folders of [name] stay. [exists] says whether a name is taken.
     */
    fun uniqueName(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dir = name.substringBeforeLast('/', "")
        val file = name.substringAfterLast('/')
        val dot = file.lastIndexOf('.')
        val stem = if (dot > 0) file.substring(0, dot) else file
        val ext = if (dot > 0) file.substring(dot) else ""
        var seq = 1
        while (true) {
            val n = (if (dir.isEmpty()) "" else "$dir/") + stem + "_" + "%02d".format(java.util.Locale.ROOT, seq) + ext
            if (!exists(n)) return n
            seq++
        }
    }

    /**
     * Desktop's conflict handling for one file (disk.c). [modified] gives the last change (ms since 1970) of the file of a
     * name in the folder, or null when there is none. [changedAt] is the photo's last edit (ms since 1970; null: never
     * changed, darktable's 0): "overwrite if changed" skips a file that is newer than it, as desktop compares the file's
     * time with the image's change timestamp.
     */
    fun decide(policy: ExportConflict, name: String, changedAt: Long?, modified: (String) -> Long?): ConflictDecision {
        val there = modified(name)
        return when (policy) {
            ExportConflict.UNIQUE -> ConflictDecision.Write(uniqueName(name) { modified(it) != null }, replace = false)
            ExportConflict.OVERWRITE -> ConflictDecision.Write(name, replace = there != null)
            ExportConflict.SKIP -> if (there != null) ConflictDecision.Skip else ConflictDecision.Write(name, replace = false)
            ExportConflict.OVERWRITE_IF_CHANGED -> when {
                there == null -> ConflictDecision.Write(name, replace = false)
                there > (changedAt ?: 0L) -> ConflictDecision.Unchanged
                else -> ConflictDecision.Write(name, replace = true)
            }
        }
    }

    /** darktable's time stamps (GTimeSpan) count microseconds from 0001-01-01 00:00 UTC (common/datetime.c) */
    private const val ORIGIN_TO_EPOCH_US = 62_135_596_800_000_000L

    private val STAMP_ATTR = Regex("""darktable:change_timestamp\s*=\s*"(-?\d+)"""")
    private val STAMP_ELEM = Regex("""<darktable:change_timestamp>\s*(-?\d+)\s*</darktable:change_timestamp>""")
    private val XMP_VERSION = Regex("""darktable:xmp_version\s*=\s*"(\d+)"""")

    /**
     * The photo's last edit as darktable keeps it: `darktable:change_timestamp` of its XMP (exif.cc writes it from the
     * library; xmp_version 6 and later in GTimeSpan, older ones in seconds since 1970), in ms since 1970; null when the
     * sidecar has none (never changed) or cannot be read.
     */
    fun changeStamp(xmpText: String): Long? {
        val v = (STAMP_ATTR.find(xmpText) ?: STAMP_ELEM.find(xmpText))?.groupValues?.get(1)?.toLongOrNull() ?: return null
        if (v <= 0) return null
        val version = XMP_VERSION.find(xmpText)?.groupValues?.get(1)?.toIntOrNull() ?: 6
        return if (version > 5) (v - ORIGIN_TO_EPOCH_US) / 1000 else v * 1000
    }

    fun changeStamp(xmp: java.io.File): Long? = runCatching { if (xmp.isFile) changeStamp(xmp.readText()) else null }.getOrNull()
}

/** X1: desktop's choices with their words. */
object ExportChoices {
    /** desktop's profile list (libs/export.c), without BRG (for testing) and the ICC files of the profile folders */
    val PROFILES = listOf(
        ExportProfile.IMAGE, ExportProfile.SRGB, ExportProfile.ADOBERGB, ExportProfile.LIN_REC709, ExportProfile.REC709,
        ExportProfile.LIN_REC2020, ExportProfile.PQ_REC2020, ExportProfile.HLG_REC2020, ExportProfile.PQ_P3, ExportProfile.HLG_P3,
        ExportProfile.DISPLAYP3, ExportProfile.LIN_PROPHOTO,
    )

    fun profileLabel(p: ExportProfile): String = when (p) {
        ExportProfile.IMAGE -> AppText.or(R.string.profile_image, "image settings")
        ExportProfile.SRGB -> AppText.or(R.string.x1_profile_srgb, "sRGB (web-safe)")
        ExportProfile.ADOBERGB -> AppText.or(R.string.x1_profile_adobe, "Adobe RGB (compatible)")
        ExportProfile.LIN_REC709 -> AppText.or(R.string.x1_profile_lin709, "linear Rec709 RGB")
        ExportProfile.REC709 -> "Rec709 RGB"
        ExportProfile.LIN_REC2020 -> AppText.or(R.string.x1_profile_lin2020, "linear Rec2020 RGB")
        ExportProfile.PQ_REC2020 -> "PQ Rec2020 RGB"
        ExportProfile.HLG_REC2020 -> "HLG Rec2020 RGB"
        ExportProfile.PQ_P3 -> "PQ P3 RGB"
        ExportProfile.HLG_P3 -> "HLG P3 RGB"
        ExportProfile.DISPLAYP3 -> "Display P3 RGB"
        ExportProfile.LIN_PROPHOTO -> AppText.or(R.string.x1_profile_linprophoto, "linear ProPhoto RGB")
    }

    fun intentLabel(i: ExportIntent): String = when (i) {
        ExportIntent.IMAGE -> AppText.or(R.string.profile_image, "image settings")
        ExportIntent.PERCEPTUAL -> AppText.or(R.string.x1_intent_perceptual, "perceptual")
        ExportIntent.RELATIVE -> AppText.or(R.string.x1_intent_relative, "relative colorimetric")
        ExportIntent.SATURATION -> AppText.or(R.string.x1_intent_saturation, "saturation")
        ExportIntent.ABSOLUTE -> AppText.or(R.string.x1_intent_absolute, "absolute colorimetric")
    }

    /** JPEG chroma subsampling (jpeg.c), 0..4 */
    fun subsampleLabels() = listOf(AppText.or(R.string.x1_auto, "auto"), "4:4:4", "4:4:0", "4:2:2", "4:2:0")

    /** TIFF compression (tiff.c), 0..2 */
    fun tiffCompressionLabels() = listOf(AppText.or(R.string.x1_uncompressed, "uncompressed"), AppText.or(R.string.x1_deflate, "deflate"),
        AppText.or(R.string.x1_deflate_predictor, "deflate with predictor"))

    /** 16-bit pixel type of TIFF and JPEG XL (tiff.c, jxl.c) */
    fun pixelTypeLabels() = listOf(AppText.or(R.string.x1_uint, "unsigned integers"), AppText.or(R.string.x1_float, "floating point"))

    /** EXR compression (exr.cc), 0..9; the method names are not translated on desktop either */
    fun exrCompressionLabels() = listOf(AppText.or(R.string.x1_uncompressed, "uncompressed"), "RLE", "ZIPS", "ZIP", "PIZ", "PXR24", "B44", "B44A", "DWAA", "DWAB")

    /** WebP image hint (webp.c), 0..3 */
    fun webpHintLabels() = listOf(AppText.or(R.string.x1_hint_default, "default"), AppText.or(R.string.x1_hint_picture, "picture"),
        AppText.or(R.string.x1_hint_photo, "photo"), AppText.or(R.string.x1_hint_graphic, "graphic"))

    fun styleModeLabels() = listOf(AppText.or(R.string.x1_style_replace, "replace history"), AppText.or(R.string.x1_style_append, "append history"))

    /** desktop's metadata dialog (libs/export_metadata.c), in its order; private, synonyms and omit hierarchy go with tags */
    val METADATA = listOf(
        ExportMetadata.EXIF, ExportMetadata.METADATA, ExportMetadata.GEOTAG, ExportMetadata.TAG, ExportMetadata.PRIVATE_TAG,
        ExportMetadata.SYNONYMS_TAG, ExportMetadata.OMIT_HIERARCHY, ExportMetadata.HIERARCHICAL_TAG, ExportMetadata.DT_HISTORY,
    )

    fun metadataLabel(flag: Int): String = when (flag) {
        ExportMetadata.EXIF -> AppText.or(R.string.x1_meta_exif, "EXIF data")
        ExportMetadata.METADATA -> AppText.or(R.string.x1_meta_metadata, "metadata")
        ExportMetadata.GEOTAG -> AppText.or(R.string.x1_meta_geotags, "geo tags")
        ExportMetadata.TAG -> AppText.or(R.string.x1_meta_tags, "tags")
        ExportMetadata.PRIVATE_TAG -> AppText.or(R.string.x1_meta_private, "private tags")
        ExportMetadata.SYNONYMS_TAG -> AppText.or(R.string.x1_meta_synonyms, "synonyms")
        ExportMetadata.OMIT_HIERARCHY -> AppText.or(R.string.x1_meta_omit, "omit hierarchy")
        ExportMetadata.HIERARCHICAL_TAG -> AppText.or(R.string.x1_meta_hierarchical, "hierarchical tags")
        ExportMetadata.DT_HISTORY -> AppText.or(R.string.x1_meta_history, "develop history")
        else -> flag.toString()
    }

    /** the flags that only mean something with "tags" on (desktop greys them out) */
    fun needsTags(flag: Int) = flag == ExportMetadata.PRIVATE_TAG || flag == ExportMetadata.SYNONYMS_TAG || flag == ExportMetadata.OMIT_HIERARCHY
}

/** X1: desktop's print size to pixels (libs/export.c cm2pixels / inch2pixels): ceil(size × dpi / 2.54) for cm, ceil(size × dpi) for inch. */
fun printPixels(size: Double, mode: ExportSizeMode, dpi: Int): Int {
    if (size <= 0.0 || dpi <= 0) return 0
    val px = when (mode) {
        ExportSizeMode.CM -> ceil((size.toFloat() * dpi) / 2.54f)
        ExportSizeMode.INCH -> ceil(size.toFloat() * dpi)
        else -> return 0
    }
    return px.toInt()
}
