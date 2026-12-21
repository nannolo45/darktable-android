// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportMetadata
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.engine.api.ExportProgress
import app.dtandroid.engine.api.ExportStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import kotlin.math.roundToInt

/*
 * Brief P3g: the export screen's settings and the export under way (mockup B3-Export, ui-spec.md "export").
 * The engine reports its steps and "module n of N" (engine-api.md section 7); this adds the photos of a series,
 * the hand-off to the destination, and a cancel. The job runs in the darkroom's scope, so it goes on when the
 * export screen is closed (the darkroom's top bar shows it) and while the app is in the foreground elsewhere;
 * brief P3i: a series no longer opens each photo in the darkroom: it runs on engine sessions of its own and
 * does not stop when the darkroom is left.
 */

enum class ExportScope(private val en: String) { PHOTO("this image"), SERIES("whole series");

    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)
}

/** Where the files go. LightPhotoLibrary (brief P3i): the photo's own server, request R18; offered only when [ExportDelivery.lplOffer] says so. */
enum class ExportTarget(val label: String, val note: String, val done: String, val delivering: String) {
    DEVICE("this device", "Saved on this device, in Pictures/darktable.", "exported to Pictures/darktable on this device", "saving to this device"),
    SHARE("share to an app", "Opens the Android share sheet when the export is done.", "exported · choose an app to share to", "getting it ready to share"),
    LPL("LightPhotoLibrary", "Sent to the server this photo came from, with its version; if the server cannot be reached the export waits and is sent with the next sync.",
        "sent to LightPhotoLibrary", ExportJob.STEP_LPL),
}

/** darktable's "set size: in pixels" with a few choices; 0 = no limit, darktable's default (manual: max size). */
enum class ExportSize(private val en: String, val longEdge: Int) {
    ORIGINAL("original size", 0), E2048("long edge 2048 px", 2048), E3840("long edge 3840 px", 3840);

    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)
}

/**
 * The export module's options the engine takes, with darktable's defaults: JPEG, quality 95 (manual), 8 bit,
 * no size limit, no upscaling, high quality resampling "no" and profile "image settings"
 * (data/darktableconfig.xml.in: plugins/lighttable/export/high_quality_processing false, icctype -1).
 * X1: set size in pixels / percent / print size, allow upscaling, intent, style and its mode, metadata flags, the format
 * options and "on conflict" with darktable's defaults (darktableconfig.xml.in, imageio/format/<name>.c, disk.c).
 */
data class ExportSettings(
    val scope: ExportScope = ExportScope.PHOTO,
    val target: ExportTarget = ExportTarget.DEVICE,
    val format: ExportFormat = ExportFormat.JPEG,
    val quality: Int = QUALITY_DEFAULT,
    val bitDepth: Int = 8,
    val highQuality: Boolean = false,
    val profile: ExportProfile = ExportProfile.IMAGE,
    /** P10h: "this device"'s folder, an Android folder (tree) address the user picked; null: Pictures/darktable */
    val folder: String? = null,
    /** P10h: desktop's file name pattern with its variables ([ExportNames]); a "/" makes subfolders */
    val namePattern: String = ExportNames.DEFAULT_PATTERN,
    /** X1: desktop's "set size"; in pixels [width] × [height] (0 = no limit) */
    val sizeMode: ExportSizeMode = ExportSizeMode.PIXELS,
    val width: Int = 0,
    val height: Int = 0,
    /** X1: "by scale", in percent */
    val percent: Int = 100,
    /** X1: print size in cm or inch ([sizeMode]) and its dpi (darktable's default 300) */
    val printWidth: Double = 0.0,
    val printHeight: Double = 0.0,
    val dpi: Int = DPI_DEFAULT,
    /** X1: allow upscaling (darktable's default no) */
    val upscale: Boolean = false,
    val intent: ExportIntent = ExportIntent.IMAGE,
    /** X1: style applied at export (full name; null: none) and its mode (false: replace history, desktop's default) */
    val style: String? = null,
    val styleAppend: Boolean = false,
    /** X1: [ExportMetadata] flags, darktable's default exif, metadata, geo tags, tags, develop history */
    val metadataFlags: Int = ExportMetadata.DEFAULT,
    /**
     * 5.8 parity: desktop's "calculated metadata" list of the metadata dialog (libs/export_metadata.c): a tag
     * (Xmp./Iptc./Exif.) and its formula of variables, in order; empty by default as on desktop
     */
    val metadataFormulas: List<Pair<String, String>> = emptyList(),
    /** X1: JPEG chroma subsampling 0 auto .. 4 4:2:0 */
    val jpegSubsample: Int = 0,
    /** X1: PNG compression 0..9, default 5 */
    val pngCompression: Int = PNG_COMPRESSION_DEFAULT,
    /** X1: TIFF compression 0 uncompressed, 1 deflate, 2 deflate with predictor (default); level 1..9 (6); B&W as grayscale */
    val tiffCompression: Int = 2,
    val tiffCompressionLevel: Int = TIFF_LEVEL_DEFAULT,
    val tiffGrayscale: Boolean = false,
    /** X1: WebP lossless (default lossy) and image hint 0 default .. 3 graphic */
    val webpLossless: Boolean = false,
    val webpHint: Int = 0,
    /** 16-bit TIFF and JPEG XL as half floats (desktop's "pixel type": floating point; default unsigned integers) */
    val tiffFloat: Boolean = false,
    val jxlFloat: Boolean = false,
    /** AVIF lossless (default lossy); JPEG XL encoding effort 1..9 (7); EXR compression 0..9 (4, PIZ) */
    val avifLossless: Boolean = false,
    val jxlEffort: Int = JXL_EFFORT_DEFAULT,
    val exrCompression: Int = EXR_COMPRESSION_DEFAULT,
    /** X1: "this device": what happens when the folder holds a file of the same name */
    val onConflict: ExportConflict = ExportConflict.UNIQUE,
) {
    /** the format has a quality slider in this setting */
    val lossy: Boolean get() = when (format) {
        ExportFormat.JPEG, ExportFormat.JXL, ExportFormat.J2K -> true
        ExportFormat.WEBP -> !webpLossless
        ExportFormat.AVIF -> !avifLossless
        ExportFormat.PNG, ExportFormat.TIFF, ExportFormat.EXR -> false
    }
    /** the format modules' extension() (imageio/format/<name>.c) */
    val extension: String get() = when (format) {
        ExportFormat.JPEG -> "jpg"; ExportFormat.PNG -> "png"; ExportFormat.TIFF -> "tif"; ExportFormat.WEBP -> "webp"
        ExportFormat.AVIF -> "avif"; ExportFormat.JXL -> "jxl"; ExportFormat.EXR -> "exr"; ExportFormat.J2K -> "jp2"
    }
    val mime: String get() = when (format) {
        ExportFormat.JPEG -> "image/jpeg"; ExportFormat.PNG -> "image/png"; ExportFormat.TIFF -> "image/tiff"; ExportFormat.WEBP -> "image/webp"
        ExportFormat.AVIF -> "image/avif"; ExportFormat.JXL -> "image/jxl"; ExportFormat.EXR -> "image/x-exr"; ExportFormat.J2K -> "image/jp2"
    }
    /** 16-bit samples can be written as half floats (TIFF, JPEG XL) */
    val floatChoice: Boolean get() = bitDepth == 16 && (format == ExportFormat.TIFF || format == ExportFormat.JXL)

    /** the quick choice this size is, if any (original, long edge 2048 / 3840) */
    val size: ExportSize? get() =
        if (sizeMode != ExportSizeMode.PIXELS || width != height) null else ExportSize.entries.firstOrNull { it.longEdge == width }

    /** X1: the size limits the engine gets, in pixels (0 = no limit); "by scale" has none */
    val maxPixels: Pair<Int, Int> get() = when (sizeMode) {
        ExportSizeMode.PIXELS -> width to height
        ExportSizeMode.PERCENT -> 0 to 0
        ExportSizeMode.CM, ExportSizeMode.INCH -> printPixels(printWidth, sizeMode, dpi) to printPixels(printHeight, sizeMode, dpi)
    }

    fun withSize(s: ExportSize) = copy(sizeMode = ExportSizeMode.PIXELS, width = s.longEdge, height = s.longEdge)

    fun options(): ExportOptions {
        val (mw, mh) = maxPixels
        val print = sizeMode == ExportSizeMode.CM || sizeMode == ExportSizeMode.INCH
        // the format's own options only for that format, and only when not darktable's default (an older engine knows none of them)
        return ExportOptions(
            format = format, quality = quality, bitDepth = bitDepth, maxWidth = mw, maxHeight = mh,
            upscale = upscale, highQuality = highQuality, profile = profile, intent = intent,
            scale = if (sizeMode == ExportSizeMode.PERCENT) percent / 100.0 else null,
            dpi = if (print) dpi else null,
            style = style?.takeIf { it.isNotEmpty() }, styleAppend = styleAppend,
            metadataFlags = metadataFlags.takeIf { it != ExportMetadata.DEFAULT },
            metadataList = metadataFormulas,
            jpegSubsample = jpegSubsample.takeIf { format == ExportFormat.JPEG && it != 0 },
            pngCompression = pngCompression.takeIf { format == ExportFormat.PNG && it != PNG_COMPRESSION_DEFAULT },
            tiffCompression = tiffCompression.takeIf { format == ExportFormat.TIFF && it != 2 },
            tiffCompressionLevel = tiffCompressionLevel.takeIf { format == ExportFormat.TIFF && it != TIFF_LEVEL_DEFAULT },
            tiffGrayscale = true.takeIf { format == ExportFormat.TIFF && tiffGrayscale },
            webpLossless = true.takeIf { format == ExportFormat.WEBP && webpLossless },
            webpHint = webpHint.takeIf { format == ExportFormat.WEBP && it != 0 },
            tiffFloat = true.takeIf { format == ExportFormat.TIFF && bitDepth == 16 && tiffFloat },
            avifLossless = true.takeIf { format == ExportFormat.AVIF && avifLossless },
            jxlEffort = jxlEffort.takeIf { format == ExportFormat.JXL && it != JXL_EFFORT_DEFAULT },
            jxlFloat = true.takeIf { format == ExportFormat.JXL && bitDepth == 16 && jxlFloat },
            exrCompression = exrCompression.takeIf { format == ExportFormat.EXR && it != EXR_COMPRESSION_DEFAULT },
        )
    }

    /** X1: the size row's value: "original size", "long edge 2048 px", "1600 × 1200 px", "50 %", "20 × 30 cm · 300 dpi" */
    val sizeLabel: String get() {
        size?.let { return it.label }
        fun lim(v: Int) = if (v > 0) v.toString() else "∞"
        fun num(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')
        return when (sizeMode) {
            ExportSizeMode.PIXELS -> "${lim(width)} × ${lim(height)} px"
            ExportSizeMode.PERCENT -> "$percent %"
            ExportSizeMode.CM -> "${num(printWidth)} × ${num(printHeight)} cm · $dpi dpi"
            ExportSizeMode.INCH -> "${num(printWidth)} × ${num(printHeight)} in · $dpi dpi"
        }
    }

    /** brief P3i: quality as desktop's slider, 5..100 (whole numbers) */
    fun withQuality(q: Int) = copy(quality = q.coerceIn(QUALITY_MIN, QUALITY_MAX))

    /** another format: the bit depth falls back to 8 where the format cannot hold it */
    fun withFormat(f: ExportFormat) = copy(format = f, bitDepth = if (bitDepth in bitDepths(f)) bitDepth else defaultBitDepth(f))

    companion object {
        const val QUALITY_MIN = 5
        const val QUALITY_MAX = 100
        /** darktable's default (manual: export, JPEG quality) */
        const val QUALITY_DEFAULT = 95
        const val DPI_DEFAULT = 300
        const val PNG_COMPRESSION_DEFAULT = 5
        const val TIFF_LEVEL_DEFAULT = 6
        const val PERCENT_MIN = 1
        const val PERCENT_MAX = 1000
        const val JXL_EFFORT_DEFAULT = 7
        const val EXR_COMPRESSION_DEFAULT = 4
        /** darktableconfig.xml.in's bpp enums; JPEG 2000 always writes 12 bits (j2k.c), shown as no choice */
        fun bitDepths(f: ExportFormat): List<Int> = when (f) {
            ExportFormat.JPEG, ExportFormat.WEBP, ExportFormat.J2K -> listOf(8)
            ExportFormat.PNG -> listOf(8, 16)
            ExportFormat.TIFF -> listOf(8, 16, 32)
            ExportFormat.AVIF -> listOf(8, 10, 12)
            ExportFormat.JXL -> listOf(8, 10, 12, 16, 32)
            ExportFormat.EXR -> listOf(16, 32)
        }
        /** darktable's default bit depth of the format (EXR 32-bit float, else 8) */
        fun defaultBitDepth(f: ExportFormat) = if (f == ExportFormat.EXR) 32 else 8
        /** the bit depth list's text: 32 bit is always float, EXR's 16 bit is half float (desktop's labels) */
        fun bitDepthLabel(f: ExportFormat, b: Int) = when {
            b == 32 -> "32 bit (float)"
            b == 16 && f == ExportFormat.EXR -> "16 bit (float)"
            else -> "$b bit"
        }
        fun formatLabel(f: ExportFormat) = when (f) {
            ExportFormat.JPEG -> "JPEG"; ExportFormat.PNG -> "PNG"; ExportFormat.TIFF -> "TIFF"; ExportFormat.WEBP -> "WebP"
            ExportFormat.AVIF -> "AVIF"; ExportFormat.JXL -> "JPEG XL"; ExportFormat.EXR -> "OpenEXR"; ExportFormat.J2K -> "JPEG 2000 (12-bit)"
        }
        fun profileLabel(p: ExportProfile) = ExportChoices.profileLabel(p)
    }
}

/** Brief P3i: what the export's notification says. [percent] is the whole job's share done. */
data class ExportNotice(val title: String, val text: String, val percent: Int, val ongoing: Boolean)

enum class ExportPhase { RUNNING, DONE, CANCELLED, FAILED }

/** The export under way or just ended. [finished] counts photos exported and delivered, exactly. */
data class ExportJob(
    val phase: ExportPhase,
    val target: ExportTarget,
    val total: Int,
    val finished: Int = 0,
    val failed: Int = 0,
    /** 1-based: the photo being exported now */
    val number: Int = 1,
    val fileName: String = "",
    /** the current step in plain words */
    val step: String = STEP_PREPARING,
    /** share of the current photo done, 0..1 */
    val photoFraction: Double = 0.0,
    val message: String? = null,
    /** brief P3i: photos handed to the LightPhotoLibrary queue instead of sent (the server could not be reached) */
    val queued: Int = 0,
    /** P10h: "this device"'s picked folder as shown ("DCIM/Exports"); null: Pictures/darktable */
    val where: String? = null,
    /** X1: photos left out by "on conflict" (skip, overwrite if changed) */
    val skipped: Int = 0,
    /** the sidecars (xmp paths) of the photos the job is for; empty: not known (shown for every photo) */
    val photos: Set<String> = emptySet(),
) {
    /**
     * Whether the job belongs with [current]: one under way always shows; an ended one only for a photo it was for, so
     * another photo opened afterwards does not say "exported" or "export again".
     */
    fun concerns(current: SeriesItem?): Boolean = running || photos.isEmpty() || current?.xmpPath in photos

    /** the whole job's share done */
    val overall: Float get() {
        val current = if (phase == ExportPhase.RUNNING) photoFraction else 0.0
        return ((finished + failed + skipped + current) / total.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
    }
    val percent: Int get() = (overall * 100).roundToInt()
    val running: Boolean get() = phase == ExportPhase.RUNNING
    val series: Boolean get() = total > 1

    /** BatchProgress's label: "photo 3 of 12" for a series, the file name for one photo; the end state after */
    val label: String get() = when (phase) {
        ExportPhase.RUNNING -> if (series) AppText.or(R.string.exj_photo_n, "photo %1\$s of %2\$s", number, total) else AppText.or(R.string.exj_exporting_file, "exporting %1\$s", fileName)
        ExportPhase.DONE -> if (failed == 0) doneText else AppText.or(R.string.exj_n_of_total_failed, "%1\$s of %2\$s exported · %3\$s failed", finished, total, failed)
        ExportPhase.CANCELLED -> "cancelled · " + if (series) "$finished of $total exported" else "nothing written"
        ExportPhase.FAILED -> AppText.or(R.string.exj_export_failed, "export failed")
    }

    /** the end line of a good job; for LightPhotoLibrary it says when photos wait for the server */
    val doneText: String get() = when {
        target == ExportTarget.LPL && queued > 0 && queued >= finished -> AppText.or(R.string.exj_waiting_lpl, "waiting for LightPhotoLibrary · sent with the next sync")
        target == ExportTarget.LPL && queued > 0 -> AppText.or(R.string.exj_sent_waiting, "%1\$s sent to LightPhotoLibrary · %2\$s waiting for the next sync", finished - queued, queued)
        target == ExportTarget.DEVICE && where != null -> AppText.or(R.string.p10h_exported_to, "exported to %1\$s", where)
        else -> target.done
    }

    val photoPercent: Int get() = (photoFraction * 100).roundToInt()

    /** the line under the main bar: one photo: its step and percent; a series: photos finished and the overall percent */
    val stepLine: String get() = when (phase) {
        ExportPhase.RUNNING -> if (series) AppText.or(R.string.exj_finished_pct, "%1\$s finished · %2\$s %%", finished, percent) else "$step · $percent %"
        else -> message ?: ""
    }

    /** a series: the line under the current photo's bar */
    val photoLine: String get() = "$step · $photoPercent %"

    /** brief P3i: the Android notification of the job (the foreground service shows it): title, text and the bar */
    val notice: ExportNotice get() = when (phase) {
        ExportPhase.RUNNING -> ExportNotice(
            title = if (series) AppText.or(R.string.exj_title_series, "Exporting photo %1\$s of %2\$s", number, total) else AppText.or(R.string.exj_title_file, "Exporting %1\$s", fileName),
            text = if (series) "$fileName · $step" else "$step · $percent %",
            percent = percent, ongoing = true)
        else -> ExportNotice(title = label, text = message ?: "", percent = 100, ongoing = false)
    }

    /** the darkroom's top-bar indicator */
    val short: String get() = when (phase) {
        ExportPhase.RUNNING -> if (series) AppText.or(R.string.exj_chip_series, "export %1\$s/%2\$s · %3\$s %%", number, total, percent) else AppText.or(R.string.exj_chip_pct, "export %1\$s %%", percent)
        ExportPhase.DONE -> if (failed == 0) "exported" else AppText.or(R.string.exj_chip_failed, "export: %1\$s failed", failed)
        ExportPhase.CANCELLED -> AppText.or(R.string.exj_chip_cancelled, "export cancelled")
        ExportPhase.FAILED -> AppText.or(R.string.exj_export_failed, "export failed")
    }

    /** the phone's top bar, where the photo's name needs the room: the numbers only */
    val compact: String get() = when (phase) {
        ExportPhase.RUNNING -> if (series) "$number/$total · $percent %" else "$percent %"
        ExportPhase.DONE -> if (failed == 0) "exported" else AppText.or(R.string.exj_short_failed, "%1\$s failed", failed)
        ExportPhase.CANCELLED -> "cancelled"
        ExportPhase.FAILED -> "failed"
    }

    companion object {
        const val STEP_PREPARING = "preparing"
        const val STEP_WRITING = "writing the file"
        const val STEP_CANCELLING = "cancelling…"
        const val STEP_LPL = "sending to LightPhotoLibrary"

        /** The engine's step in plain words (engine-api.md section 7). */
        fun words(p: ExportProgress): String = when (p.step) {
            ExportStep.PREPARING -> STEP_PREPARING
            ExportStep.PROCESSING -> if (p.modules > 0) AppText.or(R.string.exj_processing_mod, "processing · module %1\$s of %2\$s", p.module, p.modules) else "processing"
            ExportStep.WRITING, ExportStep.DONE -> STEP_WRITING
        }
    }
}

/** Brief P3i: whether the LightPhotoLibrary destination is on offer for a photo, and if not, why (one line). */
sealed interface LplOffer {
    data object Available : LplOffer
    data class Unavailable(val reason: String) : LplOffer
    /** brief P9a: no LightPhotoLibrary bridge (add-on absent or switched off): the destination is not listed at all */
    data object Hidden : LplOffer
}

/** What [ExportDelivery.deliver] hands back: where the file went, and whether it only waits to be sent ([queued]). */
data class Delivered(val ref: String, val queued: Boolean = false)

/**
 * The host's side of an export: a folder for the engine's file, and the hand-off of each file to the chosen
 * [ExportTarget]. [deliver] runs off the main thread and throws when the file cannot be delivered; what it
 * returns (a content URI, a path) is passed to [finished] after the whole job, for the share sheet.
 */
interface ExportDelivery {
    val scratch: File
    /** [item] is the photo exported (its LightPhotoLibrary id and version are found from it); [progress] takes the share sent, 0..1 */
    suspend fun deliver(file: File, name: String, mime: String, target: ExportTarget, item: SeriesItem, replace: Boolean, progress: (Float) -> Unit): Delivered

    /**
     * X1: for "on conflict": when [target] already holds a file [name] (with its subfolders), its last change in ms since
     * 1970 (0 when unknown); null when there is none. Blocking; called off the main thread. By default nothing is there.
     */
    fun existing(name: String, target: ExportTarget): Long? = null
    fun finished(target: ExportTarget, mime: String, delivered: List<String>) {}

    /** brief P3i: the LightPhotoLibrary destination for [item]; by default not on offer */
    fun lplOffer(item: SeriesItem?): LplOffer = LplOffer.Unavailable("this build cannot send to LightPhotoLibrary")

    /** brief P3i: a new number whenever the answer of [lplOffer] may have changed (a heartbeat answered) */
    val lplOfferChanges: kotlinx.coroutines.flow.Flow<Int> get() = kotlinx.coroutines.flow.emptyFlow()

    /** P10h: "this device"'s folder for the job about to run (an Android folder address; null: the default folder) */
    var folder: String?
        get() = null
        set(@Suppress("UNUSED_PARAMETER") v) {}
}

class Exports internal constructor(private val c: DarkroomController) {
    /** set by the app; null (screenshots, tests without one) = the export button says so */
    @Volatile var delivery: ExportDelivery? = null

    private val _settings = MutableStateFlow(ExportSettings())
    val settings: StateFlow<ExportSettings> = _settings.asStateFlow()

    private val _defaults = MutableStateFlow(ExportSettings())
    val defaults: StateFlow<ExportSettings> = _defaults.asStateFlow()

    private val _job = MutableStateFlow<ExportJob?>(null)
    val job: StateFlow<ExportJob?> = _job.asStateFlow()

    @Volatile private var cancelled = false

    fun set(change: (ExportSettings) -> ExportSettings) = _settings.update(change)

    /**
     * Brief P8a: Settings › export: the defaults the export screen starts from, kept in [file] (JSON). Reading them also
     * makes them the current settings. An unreadable file means darktable's defaults.
     */
    var defaultsFile: java.io.File? = null
        set(value) {
            field = value
            val d = ExportDefaults.load(value)
            _defaults.value = d ?: ExportSettings()
            if (d != null) _settings.value = d
        }


    /** Change the defaults (and the current settings with them). Throws [java.io.IOException] when they cannot be stored. */
    fun setDefaults(change: (ExportSettings) -> ExportSettings) {
        val d = change(_defaults.value).copy(scope = ExportScope.PHOTO)
        defaultsFile?.let { ExportDefaults.store(it, d) }
        _defaults.value = d
        _settings.update { d.copy(scope = it.scope) }
    }

    /** The export screen. */
    fun open() = c.setOverlay(Overlay.Export)

    /** For screenshots and tests: show a job as it would be. */
    fun showJob(j: ExportJob?) { _job.value = j }

    /** Start the export with the current settings; false when one runs, no photo is open or there is no destination. */
    fun start(): Boolean {
        if (_job.value?.running == true) return false
        val st = c.state.value
        if (st.info == null) return false
        val d = delivery
        val s = _settings.value
        if (d == null) {
            _job.value = ExportJob(ExportPhase.FAILED, s.target, 1, message = "this build has no place to export to")
            return false
        }
        val series = st.series
        val home = st.index
        val here = setOfNotNull(st.current?.xmpPath)
        if (s.target == ExportTarget.LPL) {
            val offer = d.lplOffer(st.current)
            if (offer is LplOffer.Unavailable) {
                _job.value = ExportJob(ExportPhase.FAILED, s.target, 1, message = offer.reason, photos = here)
                return false
            }
            if (offer is LplOffer.Hidden) {
                _job.value = ExportJob(ExportPhase.FAILED, s.target, 1, message = "LightPhotoLibrary is not available (settings › add-ons)", photos = here)
                return false
            }
        }
        val indices = if (s.scope == ExportScope.SERIES && series.items.size > 1) series.items.indices.toList() else listOf(home)
        cancelled = false
        d.folder = s.folder
        _job.value = ExportJob(ExportPhase.RUNNING, s.target, indices.size, fileName = series.items.getOrNull(indices[0])?.fileName ?: "",
            where = s.folder?.let { ExportNames.folderLabel(it) },
            photos = indices.mapNotNull { series.items.getOrNull(it)?.xmpPath }.toSet().ifEmpty { here })
        if (indices.size > 1) c.launch { runSeries(s, d, indices.map { series.items[it] }) }
        else c.launch { runJob(s, d) }
        return true
    }

    /**
     * P10h: the file's names for [item] (the [sequence]th of the job) as delivered to [ExportSettings.target]; one, except
     * for darktable 5.8's list variables ($(CATEGORY_EACH[n,category]): one file per value, [EngineNames.multi]).
     */
    private fun deliveredNames(s: ExportSettings, item: SeriesItem, sequence: Int, info: app.dtandroid.engine.api.ImageInfo? = null,
                               engine: EngineNames = EngineNames()): List<String> {
        val (mw, mh) = s.maxPixels
        val names = engine.multi?.takeIf { it.isNotEmpty() }?.map { ExportNames.finish(it, item, s.extension) }?.distinct()
            ?: listOf(ExportNames.name(s.namePattern, item, sequence, s.extension, info = info, maxWidth = mw, maxHeight = mh, engine = engine.values))
        return if (s.target == ExportTarget.DEVICE) names else names.map { it.substringAfterLast('/') }.distinct()
    }

    /** 5.8 parity: what darktable expands for the name pattern: single variables, or the whole names of a list pattern */
    private class EngineNames(val values: Map<String, String> = emptyMap(), val multi: List<String>? = null)

    /** "on conflict" for every name of the photo: the ones to write (the first gets the engine's file), none = skipped */
    private suspend fun resolveNames(s: ExportSettings, d: ExportDelivery, item: SeriesItem, names: List<String>, t: Tally): List<ConflictDecision.Write> =
        names.mapNotNull { resolveName(s, d, item, it, t) }

    /**
     * 5.8 parity: the variables of the name pattern as darktable expands them for the open photo
     * (dtb_variables_expand): [ExportNames.name] takes the ones it does not compute itself from them ($(TITLE), $(TAGS),
     * the GPS ones…). An engine that cannot expand gives none (they become nothing, as before).
     */
    private suspend fun engineValues(e: app.dtandroid.engine.api.DarktableEngine, s: ExportSettings, sequence: Int): EngineNames {
        val (mw, mh) = s.maxPixels
        if (ExportNames.isList(s.namePattern)) {
            val all = try { e.fileNamesExpand(s.namePattern, sequence, mw, mh, s.metadataFlags, s.extension) } catch (x: EngineException) { null }
            if (!all.isNullOrEmpty()) return EngineNames(multi = all)
        }
        val out = HashMap<String, String>()
        for (v in ExportNames.variablesOf(s.namePattern)) {
            if (v in out) continue
            val r = try { e.variablesExpand("\$($v)", sequence, mw, mh, s.metadataFlags, s.extension) }
                    catch (x: EngineException) { return EngineNames(out) }
            out[v] = r
        }
        return EngineNames(out)
    }

    /**
     * X1: "on conflict" for "this device" (desktop's storage "file on disk", disk.c): the name to write and whether over
     * an existing file, or null to skip the photo (counted in [t]). Other destinations keep the name.
     */
    private suspend fun resolveName(s: ExportSettings, d: ExportDelivery, item: SeriesItem, name: String, t: Tally): ConflictDecision.Write? {
        if (s.target != ExportTarget.DEVICE) return ConflictDecision.Write(name, replace = false)
        val known = HashMap<String, Long?>()
        val changedAt = if (s.onConflict == ExportConflict.OVERWRITE_IF_CHANGED) ExportConflicts.changeStamp(File(item.xmpPath)) else null
        // the delivery's answer per name, asked once; reserved names of this job count as taken (a series with one pattern)
        val decision = ExportConflicts.decide(s.onConflict, name, changedAt) { n ->
            if (n in t.written) 0L else known.getOrPut(n) { d.existing(n, s.target) }
        }
        return when (decision) {
            is ConflictDecision.Write -> { t.written += decision.name; decision }
            ConflictDecision.Skip, ConflictDecision.Unchanged -> {
                t.skipped++
                _job.update { it?.copy(skipped = t.skipped) }
                t.lastSkip = AppText.or(if (decision == ConflictDecision.Skip) R.string.x1_skipped else R.string.x1_skipped_unchanged,
                    if (decision == ConflictDecision.Skip) "skipping %1\$s" else "skipping (not modified since export) %1\$s", name)
                null
            }
        }
    }

    /** X1: the export settings that belong with the destination ("on conflict", metadata), kept with the defaults as the folder is */
    fun setKept(change: (ExportSettings) -> ExportSettings) { _settings.update(change); keep(change) }

    /** P10h: the folder picker of "this device" (the app sets it: Android's folder picker); null: not offered */
    @Volatile var pickFolder: (() -> Unit)? = null

    /** P10h: "this device"'s folder (null: Pictures/darktable) and the file name pattern; kept with the defaults */
    fun setFolder(uri: String?) { _settings.update { it.copy(folder = uri) }; keep { it.copy(folder = uri) } }
    fun setNamePattern(p: String) {
        val v = p.trim().ifEmpty { ExportNames.DEFAULT_PATTERN }
        _settings.update { it.copy(namePattern = v) }; keep { it.copy(namePattern = v) }
    }
    private fun keep(change: (ExportSettings) -> ExportSettings) {
        val d = change(_defaults.value)
        _defaults.value = d
        defaultsFile?.let { f -> runCatching { ExportDefaults.store(f, d) } }
    }

    /** Stop the export: the engine stops between modules and writes nothing; a series stops there too. */
    fun cancel() {
        if (_job.value?.running != true) return
        cancelled = true
        _job.update { it?.copy(step = ExportJob.STEP_CANCELLING) }
        c.exportCancel()
    }

    /** Forget an ended job (the indicator goes away). */
    fun dismiss() { if (_job.value?.running != true) _job.value = null }

    /** What a job has done so far, exactly. */
    private class Tally {
        var finished = 0
        var failed = 0
        var queued = 0
        var lastError: String? = null
        val delivered = ArrayList<String>()
        /** X1: photos left out by "on conflict" (skip, overwrite if changed) */
        var skipped = 0
        var lastSkip: String? = null
        /** X1: names this job writes ("create unique filename" never gives two photos one name) */
        val written = HashSet<String>()
    }

    /**
     * Export one photo with [engineExport] and hand the file to the destination. True when the job must stop
     * (a cancel). The photo's share of the bar starts again from 0 in the same update that counts it, so the bar
     * never goes back.
     */
    private suspend fun one(
        s: ExportSettings, d: ExportDelivery, item: SeriesItem, t: Tally,
        engineExport: suspend (String, app.dtandroid.engine.api.ExportOptions, (ExportProgress) -> Unit) -> Unit,
    ): Boolean {
        val share = engineShare(s.target)
        // P10h: the name from the pattern (it may hold subfolders: only "this device" keeps them); X1: "on conflict"
        if (s.onConflict == ExportConflict.OVERWRITE_IF_CHANGED) c.saveIfOpen(item.rawPath)  // its XMP holds the last change
        val values = runCatching { c.engineRead { e -> engineValues(e, s, 1) } }.getOrDefault(EngineNames())
        val all = resolveNames(s, d, item, deliveredNames(s, item, 1, c.state.value.info, values), t)
        val resolved = all.firstOrNull() ?: run { _job.update { it?.copy(photoFraction = 0.0) }; return false }
        val name = resolved.name
        val tmp = File(d.scratch, name.substringAfterLast('/'))
        var stop = false
        try {
            d.scratch.mkdirs()
            engineExport(tmp.path, s.options()) { p ->
                _job.update { j -> if (j == null || cancelled) j else j.copy(step = ExportJob.words(p), photoFraction = p.fraction * share) }
            }
            if (cancelled) {
                stop = true
            } else {
                _job.update { it?.copy(step = s.target.delivering, photoFraction = share) }
                val r = d.deliver(tmp, name, s.mime, s.target, item, resolved.replace) { f ->
                    _job.update { j -> if (j == null || cancelled) j else j.copy(photoFraction = share + (1 - share) * f.coerceIn(0f, 1f)) }
                }
                t.delivered += r.ref
                if (r.queued) t.queued++
                t.finished++
                deliverCopies(s, d, item, tmp, all.drop(1), t)
            }
        } catch (e: EngineException) {
            if (e.error == EngineError.CANCELLED || cancelled) stop = true
            else { t.failed++; t.lastError = "${item.fileName}: ${e.detail}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            t.failed++
            t.lastError = "${item.fileName}: ${deliveryProblem(s.target, e)}"
        } finally {
            tmp.delete()
        }
        _job.update { it?.copy(finished = t.finished, failed = t.failed, queued = t.queued, photoFraction = 0.0) }
        return stop
    }

    private fun deliveryProblem(target: ExportTarget, e: Exception) =
        if (target == ExportTarget.LPL) "could not be sent to LightPhotoLibrary (${e.message})" else "the file could not be saved (${e.message})"

    /** One photo: the open photo, through the darkroom's own session. */
    private suspend fun runJob(s: ExportSettings, d: ExportDelivery) {
        val t = Tally()
        val item = c.state.value.current
        if (item == null || c.state.value.info == null) {
            t.failed++
            t.lastError = "no photo is open"
            _job.update { it?.copy(failed = t.failed) }
        } else {
            one(s, d, item, t) { path, o, p -> c.export(path, o, p) }
        }
        end(s, d, t, null)
    }

    /**
     * Brief P3i: a series. The photos are fetched first when they are not on the phone (outside the engine's lock),
     * then each is opened, exported and closed on an engine session of its own ([DarkroomController.withExportSessions]):
     * nothing is shown in the darkroom, no activity is needed, and the job lives in the controller's scope, so it
     * goes on with the app in the background (the foreground service keeps the process).
     */
    private suspend fun runSeries(s: ExportSettings, d: ExportDelivery, items: List<SeriesItem>) {
        val t = Tally()
        val ready = arrayOfNulls<SeriesItem>(items.size)
        for ((k, item) in items.withIndex()) {
            if (cancelled) break
            if (!c.needsFetch(item)) { ready[k] = item; continue }
            _job.update { it?.copy(number = k + 1, fileName = item.fileName, step = ExportJob.STEP_PREPARING, photoFraction = 0.0) }
            try {
                ready[k] = c.fetchForExport(item) { text, _ -> _job.update { j -> if (j == null || cancelled) j else j.copy(step = text) } }
            } catch (e: PhotoSourceException) {
                t.failed++
                t.lastError = "${item.fileName}: ${e.message}"
                _job.update { it?.copy(failed = t.failed) }
            }
        }
        var stopped: String? = null
        val pending = ArrayList<Pending>()
        if (!cancelled && ready.any { it != null }) {
            try {
                // brief P3i: under the engine's lock the files are only made; they are handed over after it is released,
                // so the darkroom's actions never wait for a network ([deliverPending])
                c.withExportSessions { run ->
                    for ((k, item) in ready.withIndex()) {
                        if (item == null) continue
                        if (cancelled) break
                        _job.update { it?.copy(number = k + 1, fileName = item.fileName, step = ExportJob.STEP_PREPARING, photoFraction = 0.0) }
                        // X1: the name once the photo is open (its EXIF for the variables), then "on conflict"
                        var resolved: ConflictDecision.Write? = null
                        var copies: List<ConflictDecision.Write> = emptyList()
                        var tmp: File? = null
                        var stop = false
                        try {
                            val share = engineShare(s.target)
                            val made = run.exportAs(item, s.options(), { info, e ->
                                val all = resolveNames(s, d, item, deliveredNames(s, item, k + 1, info, engineValues(e, s, k + 1)), t)
                                copies = all.drop(1)
                                all.firstOrNull()?.let { r ->
                                    resolved = r
                                    File(File(d.scratch, "s$k"), r.name.substringAfterLast('/')).also { f -> tmp = f; f.parentFile?.mkdirs() }.path
                                }
                            }) { p ->
                                _job.update { j -> if (j == null || cancelled) j else j.copy(step = ExportJob.words(p), photoFraction = p.fraction * share) }
                            }
                            val r = resolved
                            val f = tmp
                            if (!made || r == null || f == null) { /* skipped by "on conflict" */ }
                            else if (cancelled) { f.delete(); stop = true } else {
                                // provisional: counted as done now so the bar never goes back; [deliverPending] corrects a failed hand-over
                                t.finished++
                                pending += Pending(item, r.name, f, r.replace, copies)
                            }
                        } catch (e: EngineException) {
                            tmp?.delete()
                            if (e.error == EngineError.CANCELLED || cancelled) stop = true
                            else { t.failed++; t.lastError = "${item.fileName}: ${e.detail}" }
                        }
                        _job.update { it?.copy(finished = t.finished, failed = t.failed, photoFraction = 0.0) }
                        if (stop) break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                stopped = "stopped: ${e.message} · ${t.finished} of ${items.size} exported"
            }
        }
        deliverPending(s, d, t, pending)
        end(s, d, t, stopped)
    }

    private class Pending(val item: SeriesItem, val name: String, val tmp: File, val replace: Boolean,
                          val copies: List<ConflictDecision.Write> = emptyList())

    /**
     * 5.8 parity: the other names of a list pattern ($(CATEGORY_EACH…)) get the same file, as disk.c writes one file per
     * name. A failed copy is reported; the photo stays counted.
     */
    private suspend fun deliverCopies(s: ExportSettings, d: ExportDelivery, item: SeriesItem, file: File, copies: List<ConflictDecision.Write>, t: Tally) {
        for (w in copies) {
            try {
                val r = d.deliver(file, w.name, s.mime, s.target, item, w.replace) { }
                t.delivered += r.ref
                if (r.queued) t.queued++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                t.lastError = "${item.fileName} (${w.name}): ${deliveryProblem(s.target, e)}"
            }
        }
    }

    /** Hand the series' files to the destination, after the engine's lock is released. A failure or a cancel un-counts the photo. */
    private suspend fun deliverPending(s: ExportSettings, d: ExportDelivery, t: Tally, pending: List<Pending>) {
        val share = engineShare(s.target)
        // photos made before a cancel are still handed over (as before); a cancel during the hand-over drops the rest
        val cancelledBefore = cancelled
        try {
            for (p in pending) {
                if (cancelled && !cancelledBefore) { t.finished--; continue }
                _job.update { it?.copy(fileName = p.item.fileName, step = s.target.delivering, photoFraction = share) }
                try {
                    val r = d.deliver(p.tmp, p.name, s.mime, s.target, p.item, p.replace) { f ->
                        _job.update { j -> if (j == null || cancelled) j else j.copy(photoFraction = share + (1 - share) * f.coerceIn(0f, 1f)) }
                    }
                    t.delivered += r.ref
                    if (r.queued) t.queued++
                    deliverCopies(s, d, p.item, p.tmp, p.copies, t)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    t.finished--
                    t.failed++
                    t.lastError = "${p.item.fileName}: ${deliveryProblem(s.target, e)}"
                }
                _job.update { it?.copy(finished = t.finished, failed = t.failed, queued = t.queued, photoFraction = 0.0) }
            }
        } finally {
            for (p in pending) p.tmp.delete()
        }
    }

    private fun end(s: ExportSettings, d: ExportDelivery, t: Tally, stopped: String?) {
        val phase = when {
            cancelled -> ExportPhase.CANCELLED
            stopped != null -> ExportPhase.CANCELLED
            t.finished == 0 && t.skipped == 0 -> ExportPhase.FAILED
            else -> ExportPhase.DONE
        }
        // X1: what "on conflict" left out (desktop logs "skipping `name'")
        val skips = when {
            t.skipped == 0 -> null
            t.skipped == 1 && t.lastSkip != null -> t.lastSkip
            else -> AppText.or(R.string.x1_n_skipped, "%1\$s skipped (on conflict)", t.skipped)
        }
        _job.update { j ->
            if (j == null) null
            else j.copy(phase = phase, finished = t.finished, failed = t.failed, queued = t.queued, skipped = t.skipped, photoFraction = 0.0,
                message = stopped ?: t.lastError ?: if (phase == ExportPhase.DONE) {
                    if (t.finished == 0) skips else listOfNotNull("${Words.count(t.finished, "photo")} · ${j.doneText}", skips).joinToString(" · ")
                } else null)
        }
        if (phase != ExportPhase.FAILED && t.delivered.isNotEmpty() && !cancelled) d.finished(s.target, s.mime, t.delivered)
    }

    companion object {
        /** the engine's part of one photo; the hand-off to the destination is the rest */
        const val ENGINE_SHARE = 0.95

        /** sending to a server takes a larger share of the bar than a copy on the phone */
        fun engineShare(target: ExportTarget) = if (target == ExportTarget.LPL) 0.7 else ENGINE_SHARE
    }
}

/** A delivery into a plain folder, whatever the target: the stand-in app and tests. */
class FolderExportDelivery(override val scratch: File, private val dir: File) : ExportDelivery {
    val finishedWith = java.util.concurrent.CopyOnWriteArrayList<Pair<ExportTarget, List<String>>>()
    override suspend fun deliver(file: File, name: String, mime: String, target: ExportTarget, item: SeriesItem, replace: Boolean, progress: (Float) -> Unit): Delivered {
        val out = File(dir, name)
        out.parentFile?.mkdirs()
        file.copyTo(out, overwrite = true)
        return Delivered(out.path)
    }
    override fun existing(name: String, target: ExportTarget): Long? =
        if (target != ExportTarget.DEVICE) null else File(dir, name).takeIf { it.exists() }?.lastModified()
    override fun finished(target: ExportTarget, mime: String, delivered: List<String>) { finishedWith += target to delivered }
}

/** Brief P8a: the export defaults as a small JSON file (format, quality, bit depth, size, profile, destination). */
object ExportDefaults {
    fun load(f: java.io.File?): ExportSettings? {
        if (f == null || !f.isFile) return null
        val o = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(f.readText()) as kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        fun str(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        fun int(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        val d = ExportSettings()
        val format = ExportFormat.entries.firstOrNull { it.name == str("format") } ?: d.format
        var s = d.withFormat(format)
        s = s.withQuality(int("quality") ?: d.quality)
        int("bit_depth")?.takeIf { it in ExportSettings.bitDepths(format) }?.let { s = s.copy(bitDepth = it) }
        // before X1 only the quick choices were kept ("size")
        ExportSize.entries.firstOrNull { it.name == str("size") }?.let { s = s.withSize(it) }
        app.dtandroid.engine.api.ExportProfile.entries.firstOrNull { it.name == str("profile") }?.let { s = s.copy(profile = it) }
        // LightPhotoLibrary depends on the photo: never a default
        ExportTarget.entries.firstOrNull { it.name == str("target") && it != ExportTarget.LPL }?.let { s = s.copy(target = it) }
        (o["high_quality"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()?.let { s = s.copy(highQuality = it) }
        // P10h: the folder and the file name pattern
        str("folder")?.takeIf { it.isNotEmpty() }?.let { s = s.copy(folder = it) }
        str("name_pattern")?.takeIf { it.isNotBlank() }?.let { s = s.copy(namePattern = it) }
        // X1
        fun dbl(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
        fun bool(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()
        ExportSizeMode.entries.firstOrNull { it.name == str("size_mode") }?.let { s = s.copy(sizeMode = it) }
        int("width")?.takeIf { it >= 0 }?.let { s = s.copy(width = it) }
        int("height")?.takeIf { it >= 0 }?.let { s = s.copy(height = it) }
        int("percent")?.let { s = s.copy(percent = it.coerceIn(ExportSettings.PERCENT_MIN, ExportSettings.PERCENT_MAX)) }
        dbl("print_width")?.takeIf { it >= 0 }?.let { s = s.copy(printWidth = it) }
        dbl("print_height")?.takeIf { it >= 0 }?.let { s = s.copy(printHeight = it) }
        int("dpi")?.takeIf { it in 1..9600 }?.let { s = s.copy(dpi = it) }
        bool("upscale")?.let { s = s.copy(upscale = it) }
        ExportIntent.entries.firstOrNull { it.name == str("intent") }?.let { s = s.copy(intent = it) }
        str("style")?.takeIf { it.isNotEmpty() }?.let { s = s.copy(style = it) }
        bool("style_append")?.let { s = s.copy(styleAppend = it) }
        int("metadata_flags")?.takeIf { it >= 0 }?.let { s = s.copy(metadataFlags = it) }
        (o["metadata_formulas"] as? kotlinx.serialization.json.JsonArray)?.let { a ->
            s = s.copy(metadataFormulas = a.mapNotNull { e ->
                val p = e as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                if (p.size != 2) return@mapNotNull null
                val t = (p[0] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                t to ((p[1] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "")
            })
        }
        int("jpeg_subsample")?.takeIf { it in 0..4 }?.let { s = s.copy(jpegSubsample = it) }
        int("png_compression")?.takeIf { it in 0..9 }?.let { s = s.copy(pngCompression = it) }
        int("tiff_compression")?.takeIf { it in 0..2 }?.let { s = s.copy(tiffCompression = it) }
        int("tiff_compression_level")?.takeIf { it in 1..9 }?.let { s = s.copy(tiffCompressionLevel = it) }
        bool("tiff_grayscale")?.let { s = s.copy(tiffGrayscale = it) }
        bool("webp_lossless")?.let { s = s.copy(webpLossless = it) }
        int("webp_hint")?.takeIf { it in 0..3 }?.let { s = s.copy(webpHint = it) }
        bool("tiff_float")?.let { s = s.copy(tiffFloat = it) }
        bool("jxl_float")?.let { s = s.copy(jxlFloat = it) }
        bool("avif_lossless")?.let { s = s.copy(avifLossless = it) }
        int("jxl_effort")?.takeIf { it in 1..9 }?.let { s = s.copy(jxlEffort = it) }
        int("exr_compression")?.takeIf { it in 0..9 }?.let { s = s.copy(exrCompression = it) }
        ExportConflict.entries.firstOrNull { it.name == str("on_conflict") }?.let { s = s.copy(onConflict = it) }
        return s
    }

    fun store(f: java.io.File, s: ExportSettings) {
        f.parentFile?.mkdirs()
        val text = kotlinx.serialization.json.buildJsonObject {
            put("format", kotlinx.serialization.json.JsonPrimitive(s.format.name))
            put("quality", kotlinx.serialization.json.JsonPrimitive(s.quality))
            put("bit_depth", kotlinx.serialization.json.JsonPrimitive(s.bitDepth))
            put("profile", kotlinx.serialization.json.JsonPrimitive(s.profile.name))
            put("target", kotlinx.serialization.json.JsonPrimitive(if (s.target == ExportTarget.LPL) ExportTarget.DEVICE.name else s.target.name))
            put("high_quality", kotlinx.serialization.json.JsonPrimitive(s.highQuality))
            s.folder?.let { put("folder", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("name_pattern", kotlinx.serialization.json.JsonPrimitive(s.namePattern))
            // X1
            s.size?.let { put("size", kotlinx.serialization.json.JsonPrimitive(it.name)) }
            put("size_mode", kotlinx.serialization.json.JsonPrimitive(s.sizeMode.name))
            put("width", kotlinx.serialization.json.JsonPrimitive(s.width))
            put("height", kotlinx.serialization.json.JsonPrimitive(s.height))
            put("percent", kotlinx.serialization.json.JsonPrimitive(s.percent))
            put("print_width", kotlinx.serialization.json.JsonPrimitive(s.printWidth))
            put("print_height", kotlinx.serialization.json.JsonPrimitive(s.printHeight))
            put("dpi", kotlinx.serialization.json.JsonPrimitive(s.dpi))
            put("upscale", kotlinx.serialization.json.JsonPrimitive(s.upscale))
            put("intent", kotlinx.serialization.json.JsonPrimitive(s.intent.name))
            s.style?.let { put("style", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("style_append", kotlinx.serialization.json.JsonPrimitive(s.styleAppend))
            put("metadata_flags", kotlinx.serialization.json.JsonPrimitive(s.metadataFlags))
            put("metadata_formulas", kotlinx.serialization.json.JsonArray(s.metadataFormulas.map { (t, f) ->
                kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive(t), kotlinx.serialization.json.JsonPrimitive(f))) }))
            put("jpeg_subsample", kotlinx.serialization.json.JsonPrimitive(s.jpegSubsample))
            put("png_compression", kotlinx.serialization.json.JsonPrimitive(s.pngCompression))
            put("tiff_compression", kotlinx.serialization.json.JsonPrimitive(s.tiffCompression))
            put("tiff_compression_level", kotlinx.serialization.json.JsonPrimitive(s.tiffCompressionLevel))
            put("tiff_grayscale", kotlinx.serialization.json.JsonPrimitive(s.tiffGrayscale))
            put("webp_lossless", kotlinx.serialization.json.JsonPrimitive(s.webpLossless))
            put("webp_hint", kotlinx.serialization.json.JsonPrimitive(s.webpHint))
            put("tiff_float", kotlinx.serialization.json.JsonPrimitive(s.tiffFloat))
            put("jxl_float", kotlinx.serialization.json.JsonPrimitive(s.jxlFloat))
            put("avif_lossless", kotlinx.serialization.json.JsonPrimitive(s.avifLossless))
            put("jxl_effort", kotlinx.serialization.json.JsonPrimitive(s.jxlEffort))
            put("exr_compression", kotlinx.serialization.json.JsonPrimitive(s.exrCompression))
            put("on_conflict", kotlinx.serialization.json.JsonPrimitive(s.onConflict.name))
        }.toString()
        val tmp = java.io.File(f.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("cannot write ${f.name}") }
    }
}

/**
 * P10h: desktop's export file name (manual: "variables"; storage "file on disk": a pattern of text and variables, "/" makes
 * folders). The phone knows: $(FILE_NAME) (the photo's name without extension), $(FILE_EXTENSION) (the photo's own
 * extension), $(FILE_FOLDER) (the name of the photo's folder), $(VERSION) (0 for the photo's own edit), $(SEQUENCE) (the
 * photo's number in the job, 4 digits), $(YEAR), $(MONTH), $(DAY), $(HOUR), $(MINUTE), $(SECOND) (the time of the export).
 * X1: also desktop's dotted names ($(FILE.NAME) …), $(ROLL.NAME), $(YEAR.SHORT), $(MONTH.SHORT), $(MONTH.LONG), $(MSEC),
 * $(JOBCODE), $(DARKTABLE.NAME), $(WIDTH.MAX), $(HEIGHT.MAX) and, from the photo's image info, $(EXIF.YEAR) … $(EXIF.SECOND),
 * $(EXIF.ISO), $(EXIF.EXPOSURE), $(EXIF.APERTURE), $(EXIF.FOCAL.LENGTH), $(EXIF.MAKER), $(EXIF.MODEL), $(EXIF.LENS),
 * $(STARS), $(LABELS), $(WIDTH.SENSOR), $(HEIGHT.SENSOR) (common/variables.c).
 * An unknown variable becomes nothing, as desktop. Characters a file name cannot hold become "_"; the export's extension is
 * added.
 */
object ExportNames {
    const val DEFAULT_PATTERN = "\$(FILE_NAME)"
    /** the variables of the name sheet, by group (P10h's eleven first, as before) */
    val VARIABLES = listOf("FILE_NAME", "FILE_FOLDER", "SEQUENCE", "VERSION", "YEAR", "MONTH", "DAY", "FILE_EXTENSION", "HOUR", "MINUTE", "SECOND")
    /** X1: the variable groups of the sheet: the photo's file, the date of the export, the photo's EXIF, the rest */
    val GROUPS: List<Pair<Int, List<String>>> = listOf(
        R.string.x1_vars_file to listOf("FILE_NAME", "FILE.BASE_NAME", "FILE_EXTENSION", "EXPORT.EXTENSION", "FILE_FOLDER", "ROLL.NAME", "VERSION", "SEQUENCE"),
        R.string.x1_vars_date to listOf("YEAR", "YEAR.SHORT", "MONTH", "MONTH.SHORT", "MONTH.LONG", "DAY", "HOUR", "MINUTE", "SECOND", "MSEC"),
        R.string.x1_vars_exif to listOf("EXIF.YEAR", "EXIF.MONTH", "EXIF.DAY", "EXIF.HOUR", "EXIF.MINUTE", "EXIF.SECOND",
            "EXIF.ISO", "EXIF.EXPOSURE", "EXIF.APERTURE", "EXIF.FOCAL.LENGTH", "EXIF.MAKER", "EXIF.MODEL", "EXIF.LENS"),
        R.string.x1_vars_other to listOf("STARS", "LABELS", "WIDTH.MAX", "HEIGHT.MAX", "WIDTH.SENSOR", "HEIGHT.SENSOR", "JOBCODE", "DARKTABLE.NAME"),
        // 5.8 parity: what only darktable's library knows, expanded by the engine (common/variables.c)
        R.string.x58_vars_metadata to listOf("TITLE", "DESCRIPTION", "CREATOR", "PUBLISHER", "RIGHTS", "TAGS", "IMAGE.TAGS.HIERARCHY", "CATEGORY_EACH[0,category]"),
        R.string.x58_vars_gps to listOf("GPS.LATITUDE", "GPS.LONGITUDE", "GPS.ELEVATION", "GPS.LOCATION"),
    )

    /** 5.8 parity: the variable names of [pattern] (without "$(" and ")"), in order */
    fun variablesOf(pattern: String): List<String> = VAR.findAll(pattern.ifBlank { DEFAULT_PATTERN }).map { it.groupValues[1] }.toList()

    /** 5.8: a pattern with a list variable gives one file per value (variables.c dt_variables_expand_path_multi) */
    fun isList(pattern: String): Boolean = pattern.contains("\$(CATEGORY_EACH")
    /** a variable with darktable's modifiers ($(EXPORT.EXTENSION^^), $(TITLE/a/b), $(CATEGORY_EACH[0,c])…), not nested */
    private val VAR = Regex("""\$\(([^()$]+)\)""")
    private val BAD = Regex("""[\\:*?"<>|\u0000-\u001f]""")
    private val EXIF_DATE = Regex("""(\d{4})[:\-](\d{2})[:\-](\d{2})[ T](\d{2}):(\d{2}):(\d{2})""")
    private val LABEL_NAMES = listOf("red", "yellow", "green", "blue", "purple")

    /**
     * The picked folder as people know it: Android's address `content://…/tree/primary%3ADCIM%2FExports` is "DCIM/Exports"
     * (the phone's storage); on a memory card the card's id leads ("1A2B-3C4D/Photos").
     */
    fun folderLabel(uri: String): String {
        val id = java.net.URLDecoder.decode(uri.substringAfter("/tree/").substringBefore("/document/"), "UTF-8")
        val vol = id.substringBefore(':', "")
        val path = id.substringAfter(':')
        return when {
            vol == "primary" -> path.ifEmpty { AppText.or(R.string.p10h_phone_storage, "phone storage") }
            vol.isNotEmpty() -> if (path.isEmpty()) vol else "$vol/$path"
            else -> id
        }
    }

    /** darktable's exposure time words (common/utility.c dt_util_format_exposure), "/" as "_" in a file name */
    fun exposure(t: Double): String = exposureText(t).replace("/", "_")

    /** X8: darktable's exposure time words as its image information line shows them ("1/250", "2″") */
    fun exposureText(t: Double): String {
        val f = t.toFloat()
        val r = when {
            f >= 1f -> if (Math.rint(f.toDouble()).toFloat() == f) "%.0f″".format(java.util.Locale.ROOT, t) else "%.1f″".format(java.util.Locale.ROOT, t)
            f < 0.29f -> "1/%.0f".format(java.util.Locale.ROOT, 1.0 / t)
            Math.rint(1.0 / f).toFloat() == 1f / f -> "1/%.0f".format(java.util.Locale.ROOT, 1.0 / t)
            10 * Math.rint(10.0 / f).toFloat() == Math.rint(100.0 / f).toFloat() -> "1/%.1f".format(java.util.Locale.ROOT, 1.0 / t)
            else -> "%.1f″".format(java.util.Locale.ROOT, t)
        }
        return r
    }

    fun name(pattern: String, item: SeriesItem, sequence: Int, extension: String,
             now: java.time.LocalDateTime = java.time.LocalDateTime.now(),
             info: app.dtandroid.engine.api.ImageInfo? = null, maxWidth: Int = 0, maxHeight: Int = 0,
             /** 5.8 parity: darktable's own values of the variables the phone does not compute ([variablesOf]) */
             engine: Map<String, String> = emptyMap()): String {
        val base = item.fileName.substringBeforeLast('.')
        val exif = info?.exif
        val taken = exif?.datetime?.let { EXIF_DATE.find(it) }?.groupValues
        fun two(v: Int) = "%02d".format(java.util.Locale.ROOT, v)
        fun one(v: Double?) = v?.let { "%.1f".format(java.util.Locale.ROOT, it) } ?: ""
        val raw = VAR.replace(pattern.ifBlank { DEFAULT_PATTERN }) { m ->
            when (m.groupValues[1]) {
                "FILE_NAME", "FILE.NAME", "FILE.BASE_NAME", "IMAGE.BASENAME" -> base
                "EXPORT.EXTENSION" -> extension
                "FILE_EXTENSION", "FILE.EXTENSION" -> item.fileName.substringAfterLast('.', "")
                "FILE_FOLDER", "FILE.FOLDER", "ROLL.NAME", "ROLL_NAME" -> item.rawPath.substringBeforeLast('/', "").substringAfterLast('/')
                "VERSION" -> item.version.toString()
                "SEQUENCE" -> "%04d".format(java.util.Locale.ROOT, sequence)
                "YEAR", "DATE.LONG_YEAR" -> "%04d".format(java.util.Locale.ROOT, now.year)
                "YEAR.SHORT", "SHORT_YEAR", "DATE.SHORT_YEAR" -> two(now.year % 100)
                "MONTH", "DATE.MONTH" -> two(now.monthValue)
                "MONTH.SHORT", "DATE.SHORT_MONTH" -> now.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                "MONTH.LONG", "DATE.LONG_MONTH" -> now.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
                "DAY", "DATE.DAY" -> two(now.dayOfMonth)
                "HOUR", "DATE.HOUR" -> two(now.hour)
                "MINUTE", "DATE.MINUTE" -> two(now.minute)
                "SECOND", "DATE.SECOND" -> two(now.second)
                "MSEC" -> "%03d".format(java.util.Locale.ROOT, now.nano / 1_000_000)
                "EXIF.YEAR", "EXIF_YEAR" -> taken?.get(1) ?: ""
                "EXIF.YEAR.SHORT" -> taken?.get(1)?.takeLast(2) ?: ""
                "EXIF.MONTH", "EXIF_MONTH" -> taken?.get(2) ?: ""
                "EXIF.DAY", "EXIF_DAY" -> taken?.get(3) ?: ""
                "EXIF.HOUR", "EXIF_HOUR" -> taken?.get(4) ?: ""
                "EXIF.MINUTE", "EXIF_MINUTE" -> taken?.get(5) ?: ""
                "EXIF.SECOND", "EXIF_SECOND" -> taken?.get(6) ?: ""
                "EXIF.ISO", "EXIF_ISO" -> exif?.iso?.let { "%d".format(java.util.Locale.ROOT, it.toInt()) } ?: ""
                "EXIF.EXPOSURE", "EXIF_EXPOSURE" -> exif?.exposure?.takeIf { it > 0 }?.let { exposure(it) } ?: ""
                "EXIF.APERTURE", "EXIF_APERTURE" -> one(exif?.aperture)
                "EXIF.FOCAL.LENGTH", "EXIF_FOCAL_LENGTH" -> one(exif?.focalLength)
                "EXIF.MAKER", "MAKER" -> exif?.maker ?: ""
                "EXIF.MODEL", "MODEL" -> exif?.model ?: ""
                "EXIF.LENS", "LENS" -> exif?.lens ?: ""
                "STARS" -> info?.rating?.toString() ?: ""
                "LABELS" -> info?.colorLabels?.mapNotNull { LABEL_NAMES.getOrNull(it) }?.joinToString(",") ?: ""
                "WIDTH.MAX", "MAX_WIDTH" -> maxWidth.toString()
                "HEIGHT.MAX", "MAX_HEIGHT" -> maxHeight.toString()
                "WIDTH.SENSOR", "SENSOR_WIDTH" -> info?.rawWidth?.toString() ?: ""
                "HEIGHT.SENSOR", "SENSOR_HEIGHT" -> info?.rawHeight?.toString() ?: ""
                "JOBCODE" -> "export"
                "DARKTABLE.NAME", "DARKTABLE_NAME" -> "darktable"
                else -> engine[m.groupValues[1]] ?: ""
            }
        }
        return finish(raw, item, extension)
    }

    /**
     * A pattern's expansion made a file name: each folder part cleaned; no empty, "." or ".." parts (nothing can leave the
     * chosen folder); a name ending in a folder gets the photo's own name; the export's extension added unless the name
     * already ends with it, case ignored (darktable 5.8 disk.c dt_util_strcase_ends_with_extension).
     */
    fun finish(raw: String, item: SeriesItem, extension: String): String {
        val base = item.fileName.substringBeforeLast('.')
        val parts = raw.split('/').map { BAD.replace(it, "_").trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }
        val all = if (parts.isEmpty() || raw.trimEnd().endsWith('/')) parts + base else parts
        val last = all.last()
        val file = if (last.endsWith(".$extension", ignoreCase = true) && last.length > extension.length + 1) last else "$last.$extension"
        return (all.dropLast(1) + file).joinToString("/")
    }
}
