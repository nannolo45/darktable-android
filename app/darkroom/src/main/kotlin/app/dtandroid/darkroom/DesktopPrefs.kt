// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.ImageInfo
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.Locale

/**
 * Desktop's "create XMP files" (preferences › storage, `write_sidecar_files`): never, after edit, on import, in desktop's
 * order, default "on import" as desktop. The phone's edits are XMP files, so "never" writes none next to the photos and keeps
 * the edits in the app's own folder instead (it replaces the former "write .xmp next to the photo" switch).
 */
enum class CreateXmp(val key: String) {
    NEVER("never"), AFTER_EDIT("after edit"), ON_IMPORT("on import");

    /** the sidecar sits next to the photo (`<file>.<ext>.xmp`); with [NEVER] it is kept inside the app */
    val nextToPhoto: Boolean get() = this != NEVER

    companion object { fun fromKey(k: String?) = entries.firstOrNull { it.key == k } }
}

/**
 * Desktop's "position of the image information line" (`plugins/darkroom/image_infos_position`): its five choices in its
 * order, default bottom. Bottom is the line under the photo (also the handle that resizes the photo); the top positions
 * put the line over the top of the photo's area, at its left, right or centre, as desktop draws it over the centre view.
 */
enum class InfoLinePosition(val key: String) {
    TOP_LEFT("top left"), TOP_RIGHT("top right"), TOP_CENTER("top center"), BOTTOM("bottom"), HIDDEN("hidden");

    val top: Boolean get() = this == TOP_LEFT || this == TOP_RIGHT || this == TOP_CENTER

    companion object { fun fromKey(k: String?) = entries.firstOrNull { it.key == k } ?: BOTTOM }
}

/**
 * Desktop's "OpenCL scheduling profile" (`opencl_scheduling_profile`, common/opencl.c _opencl_apply_scheduling_profile):
 * its three choices in its order, default "default". The engine applies it (dtb_conf_set, then dt_opencl_update_settings).
 */
object OpenclProfile {
    val CHOICES = listOf("default", "multiple GPUs", "very fast GPU")
    const val DEFAULT = "default"
}

/**
 * Desktop's "use system font size" and "font size in points" (preferences › general; gui/gtk.c dt_gui_load_theme,
 * gui/preferences.c): with the switch on the text follows the system's size (Android's font size setting); off, the
 * points set the size, 12 points being the skin's own sizes. Desktop's entry takes 5 to 30 points in steps of 0.2 and
 * reads a stored value outside 5 to 20 as 12.
 */
object FontPoints {
    const val DEFAULT = 12f
    const val MIN = 5f
    const val MAX = 30f
    const val STEP = 0.2f

    /** the text scale for the app: Android's own ([system]) with the switch on, else points / 12 */
    fun scale(useSystem: Boolean, points: Float, system: Float): Float = if (useSystem) system else points / DEFAULT

    /** a stored value as desktop reads it (gui/preferences.c: below 5 or above 20 becomes 12) */
    fun read(v: Float?): Float = v?.takeIf { it in MIN..20f } ?: DEFAULT

    /** a typed value: in desktop's range, on its 0.2 steps; null when it is not a number in range */
    fun parse(text: String): Float? {
        val v = text.trim().replace(',', '.').toFloatOrNull() ?: return null
        if (v < MIN || v > MAX) return null
        return Math.round(v / STEP) * STEP
    }
}

/**
 * Desktop's "expand a single processing module at a time" and "only collapse modules in current group" (darkroom
 * preferences; libs/lib.c / develop/imageop.c dt_iop_request_focus, _gui_set_single_expanded): which modules stay open
 * when one is opened. [focused] is the module whose panel has the focus (its tools on the photo), [also] the other open
 * ones. Desktop's shift-click (the other behaviour for one click) has no counterpart on a touch screen.
 */
object ModuleExpand {
    data class Open(val focused: InstanceKey?, val also: Set<InstanceKey>)

    /**
     * A tap on [key]'s header. Open: it closes (and loses the focus). Closed: it opens with the focus; the others close
     * with [single] on, except, with [groupOnly] on, those not in the group shown ([inGroup]).
     */
    fun toggle(now: Open, key: InstanceKey, single: Boolean, groupOnly: Boolean, inGroup: (InstanceKey) -> Boolean): Open {
        val open = setOfNotNull(now.focused) + now.also
        if (key in open) {
            val focused = now.focused?.takeIf { it != key }
            return Open(focused, open - key - setOfNotNull(focused))
        }
        val kept = when {
            !single -> open
            groupOnly -> open.filterNot(inGroup).toSet()
            else -> emptySet()
        }
        return Open(key, kept - key)
    }

    /** the lighttable's utility modules (`lighttable/ui/single_module`): a tap on [m] with [single] on leaves it alone open */
    fun <T> toggleUtility(open: Set<T>, m: T, single: Boolean): Set<T> = when {
        m in open -> open - m
        single -> setOf(m)
        else -> open + m
    }
}

/** Brief X8: desktop's preferences › security, "ask before …" (each on by default, as desktop, except none). */
data class AskBefore(
    val remove: Boolean = true,
    val delete: Boolean = true,
    val discard: Boolean = true,
    val move: Boolean = true,
    val copy: Boolean = true,
    val deleteTag: Boolean = true,
    val deleteStyle: Boolean = true,
    val deletePreset: Boolean = true,
    val exportOverwrite: Boolean = true,
)

/**
 * Brief X8: desktop's preferences the phone carries (docs/inventory/preferences-mapping.md, rows "a"). The names of the
 * stored values are darktable's own darktablerc keys. [engineConf] lists those the engine reads (dtb_conf_set); the
 * others are honoured by the app.
 */
data class DesktopPrefs(
    // processing (engine)
    val pixelInterpolatorWarp: String = "bicubic",
    val pixelInterpolatorScaling: String = "lanczos3",
    val forceLcms2: Boolean = false,
    val basecurvePerCamera: Boolean = false,
    val detectMonochrome: Boolean = false,
    val autoModuleName: Boolean = true,
    // storage
    val createXmp: CreateXmp = CreateXmp.ON_IMPORT,
    val compressXmp: String = "only large entries",
    val omitTagHierarchy: Boolean = false,
    // security
    val ask: AskBefore = AskBefore(),
    // lighttable
    val ratingOneDoubleTap: Boolean = false,
    // darkroom
    val maskIndicator: Boolean = true,
    val hideBuiltinPresets: Boolean = false,
    val builtinPresetsFirst: Boolean = true,
    val infoPattern: String = DEFAULT_INFO_PATTERN,
    val infoPosition: InfoLinePosition = InfoLinePosition.BOTTOM,
    // brief X8b: desktop's choices the phone had fixed or merged
    /** general: "use system font size" (gui/gtk.c: on when never set) and "font size in points" */
    val useSystemFont: Boolean = true,
    val fontSize: Float = FontPoints.DEFAULT,
    /** lighttable: "enable disk backend for thumbnail cache" (on) and "… for full preview cache" (off) */
    val diskBackend: Boolean = true,
    val diskBackendFull: Boolean = false,
    /** lighttable: "expand a single utility module at a time" (off), "scroll utility modules to the top when expanded" (off) */
    val utilitySingle: Boolean = false,
    val utilityScroll: Boolean = false,
    /** darkroom: "expand a single processing module at a time" (on), "only collapse modules in current group" (on) */
    val singleModule: Boolean = true,
    val singleModuleGroupOnly: Boolean = true,
    /** darkroom: "expand the module when it is activated, and collapse it when disabled" (off) */
    val activateExpand: Boolean = false,
    /** darkroom: "scroll processing modules to the top when expanded" (on) */
    val scrollToModule: Boolean = true,
    /** darkroom: "show loading screen between images" (on) */
    val loadingScreen: Boolean = true,
    /** processing (engine): "OpenCL scheduling profile" (default) and "OpenCL fast mode" (off, used when OpenCL starts) */
    val openclProfile: String = OpenclProfile.DEFAULT,
    val openclFast: Boolean = false,
    /** storage: "look for updated XMP files on startup" (off) */
    val runCrawlerOnStart: Boolean = false,
) {
    /** the darktablerc keys and values the engine reads (each through dtb_conf_set) */
    fun engineConf(): List<Pair<String, String>> = listOf(
        WARP to pixelInterpolatorWarp,
        SCALING to pixelInterpolatorScaling,
        LCMS2 to forceLcms2.toString(),
        BASECURVE to basecurvePerCamera.toString(),
        MONO to detectMonochrome.toString(),
        MODULE_NAME to autoModuleName.toString(),
        COMPRESS to compressXmp,
        OMIT to omitTagHierarchy.toString(),
        OPENCL_PROFILE to openclProfile,
        OPENCL_FAST to openclFast.toString(),
    )

    fun toJson(): JsonObject = buildJsonObject {
        for ((k, v) in engineConf()) put(k, v)
        put("write_sidecar_files", createXmp.key)
        put("ask_before_remove", ask.remove)
        put("ask_before_delete", ask.delete)
        put("ask_before_discard", ask.discard)
        put("ask_before_move", ask.move)
        put("ask_before_copy", ask.copy)
        put("plugins/lighttable/tagging/ask_before_delete_tag", ask.deleteTag)
        put("plugins/lighttable/style/ask_before_delete_style", ask.deleteStyle)
        put("plugins/lighttable/preset/ask_before_delete_preset", ask.deletePreset)
        put("plugins/lighttable/export/ask_before_export_overwrite", ask.exportOverwrite)
        put("rating_one_double_tap", ratingOneDoubleTap)
        put("darkroom/ui/show_mask_indicator", maskIndicator)
        put("plugins/darkroom/hide_default_presets", hideBuiltinPresets)
        put("modules/default_presets_first", builtinPresetsFirst)
        put("plugins/darkroom/image_infos_pattern", infoPattern)
        put("plugins/darkroom/image_infos_position", infoPosition.key)
        put(USE_SYSTEM_FONT, useSystemFont)
        put(FONT_SIZE, fontSize)
        put(DISK, diskBackend)
        put(DISK_FULL, diskBackendFull)
        put(UTILITY_SINGLE, utilitySingle)
        put(UTILITY_SCROLL, utilityScroll)
        put(SINGLE, singleModule)
        put(SINGLE_GROUP, singleModuleGroupOnly)
        put(ACTIVATE_EXPAND, activateExpand)
        put(SCROLL, scrollToModule)
        put(LOADING, loadingScreen)
        put(CRAWLER, runCrawlerOnStart)
    }

    companion object {
        const val WARP = "plugins/lighttable/export/pixel_interpolator_warp"
        const val SCALING = "plugins/lighttable/export/pixel_interpolator"
        const val LCMS2 = "plugins/lighttable/export/force_lcms2"
        const val BASECURVE = "plugins/darkroom/basecurve/auto_apply_percamera_presets"
        const val MONO = "ui/detect_mono_exif"
        const val MODULE_NAME = "darkroom/ui/auto_module_name_update"
        const val COMPRESS = "compress_xmp_tags"
        const val OMIT = "omit_tag_hierarchy"
        const val OPENCL_PROFILE = "opencl_scheduling_profile"
        const val OPENCL_FAST = "opencl_fast"
        const val USE_SYSTEM_FONT = "use_system_font"
        const val FONT_SIZE = "font_size"
        const val DISK = "cache_disk_backend"
        const val DISK_FULL = "cache_disk_backend_full"
        const val UTILITY_SINGLE = "lighttable/ui/single_module"
        const val UTILITY_SCROLL = "lighttable/ui/scroll_to_module"
        const val SINGLE = "darkroom/ui/single_module"
        const val SINGLE_GROUP = "darkroom/ui/single_module_group_only"
        const val ACTIVATE_EXPAND = "darkroom/ui/activate_expand"
        const val SCROLL = "darkroom/ui/scroll_to_module"
        const val LOADING = "darkroom/ui/loading_screen"
        const val CRAWLER = "run_crawler_on_start"

        /** darktableconfig.xml.in's choices */
        val WARP_CHOICES = listOf("bilinear", "bicubic", "lanczos2")
        val SCALING_CHOICES = listOf("bilinear", "bicubic", "lanczos2", "lanczos3")
        val COMPRESS_CHOICES = listOf("never", "always", "only large entries")

        /** desktop's default of `plugins/darkroom/image_infos_pattern` */
        const val DEFAULT_INFO_PATTERN =
            "\$(EXIF.EXPOSURE) • f/\$(EXIF.APERTURE) • \$(EXIF.FOCAL.LENGTH) mm • ISO \$(EXIF.ISO) \$(GPS.LOCATION.ICON) \$(EXIF.FLASH.ICON)"

        /** read back from settings; an unknown or missing value is its default */
        fun fromJson(o: JsonObject?): DesktopPrefs {
            val d = DesktopPrefs()
            if (o == null) return d
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun bool(k: String, def: Boolean) = (o[k] as? JsonPrimitive)?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() } ?: def
            fun choice(k: String, all: List<String>, def: String) = str(k)?.takeIf { it in all } ?: def
            val a = d.ask
            return DesktopPrefs(
                pixelInterpolatorWarp = choice(WARP, WARP_CHOICES, d.pixelInterpolatorWarp),
                pixelInterpolatorScaling = choice(SCALING, SCALING_CHOICES, d.pixelInterpolatorScaling),
                forceLcms2 = bool(LCMS2, d.forceLcms2),
                basecurvePerCamera = bool(BASECURVE, d.basecurvePerCamera),
                detectMonochrome = bool(MONO, d.detectMonochrome),
                autoModuleName = bool(MODULE_NAME, d.autoModuleName),
                createXmp = CreateXmp.fromKey(str("write_sidecar_files")) ?: d.createXmp,
                compressXmp = choice(COMPRESS, COMPRESS_CHOICES, d.compressXmp),
                omitTagHierarchy = bool(OMIT, d.omitTagHierarchy),
                ask = AskBefore(
                    remove = bool("ask_before_remove", a.remove), delete = bool("ask_before_delete", a.delete),
                    discard = bool("ask_before_discard", a.discard), move = bool("ask_before_move", a.move),
                    copy = bool("ask_before_copy", a.copy),
                    deleteTag = bool("plugins/lighttable/tagging/ask_before_delete_tag", a.deleteTag),
                    deleteStyle = bool("plugins/lighttable/style/ask_before_delete_style", a.deleteStyle),
                    deletePreset = bool("plugins/lighttable/preset/ask_before_delete_preset", a.deletePreset),
                    exportOverwrite = bool("plugins/lighttable/export/ask_before_export_overwrite", a.exportOverwrite),
                ),
                ratingOneDoubleTap = bool("rating_one_double_tap", d.ratingOneDoubleTap),
                maskIndicator = bool("darkroom/ui/show_mask_indicator", d.maskIndicator),
                hideBuiltinPresets = bool("plugins/darkroom/hide_default_presets", d.hideBuiltinPresets),
                builtinPresetsFirst = bool("modules/default_presets_first", d.builtinPresetsFirst),
                infoPattern = str("plugins/darkroom/image_infos_pattern") ?: d.infoPattern,
                infoPosition = InfoLinePosition.fromKey(str("plugins/darkroom/image_infos_position")),
                useSystemFont = bool(USE_SYSTEM_FONT, d.useSystemFont),
                fontSize = FontPoints.read((o[FONT_SIZE] as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()),
                diskBackend = bool(DISK, d.diskBackend),
                diskBackendFull = bool(DISK_FULL, d.diskBackendFull),
                utilitySingle = bool(UTILITY_SINGLE, d.utilitySingle),
                utilityScroll = bool(UTILITY_SCROLL, d.utilityScroll),
                singleModule = bool(SINGLE, d.singleModule),
                singleModuleGroupOnly = bool(SINGLE_GROUP, d.singleModuleGroupOnly),
                activateExpand = bool(ACTIVATE_EXPAND, d.activateExpand),
                scrollToModule = bool(SCROLL, d.scrollToModule),
                loadingScreen = bool(LOADING, d.loadingScreen),
                openclProfile = choice(OPENCL_PROFILE, OpenclProfile.CHOICES, d.openclProfile),
                openclFast = bool(OPENCL_FAST, d.openclFast),
                runCrawlerOnStart = bool(CRAWLER, d.runCrawlerOnStart),
            )
        }
    }
}

/**
 * A star tapped on photos that all have that rating, as desktop (common/ratings.c): one star tapped again clears the rating,
 * unless "rating an image one star twice will not zero out the rating" is on; any other star stays as it is. Reject keeps
 * toggling.
 */
object RatingTap {
    fun next(current: List<Int>, stars: Int, keep: Boolean): Int =
        if (!keep && stars == 1 && current.isNotEmpty() && current.all { it == stars }) 0 else stars
}

/**
 * Brief X8: desktop's image information line (`plugins/darkroom/image_infos_pattern`, common/variables.c with job "infos").
 * The phone knows the variables of the photo's image information: $(EXIF.EXPOSURE) (with "/"), $(EXIF.APERTURE),
 * $(EXIF.FOCAL.LENGTH), $(EXIF.ISO), $(EXIF.MAKER), $(EXIF.MODEL), $(EXIF.LENS), $(EXIF.DATE…) parts, $(FILE_NAME),
 * $(FILE_EXTENSION), $(FILE_FOLDER), $(STARS), $(LABELS), $(WIDTH.SENSOR), $(HEIGHT.SENSOR); $(NL) is a space. An
 * unknown variable (the GPS and flash icons among them: the engine does not give them) becomes nothing, as desktop.
 */
object InfoPattern {
    private val VAR = Regex("""\$\(([A-Z_.]+)\)""")
    private val EXIF_DATE = Regex("""(\d{4})[:\-](\d{2})[:\-](\d{2})[ T](\d{2}):(\d{2}):(\d{2})""")
    private val LABEL_NAMES = listOf("red", "yellow", "green", "blue", "purple")

    fun expand(pattern: String, info: ImageInfo?, path: String?): String {
        if (info == null) return ""
        val e = info.exif
        val name = path?.substringAfterLast('/') ?: ""
        val taken = EXIF_DATE.find(e.datetime)?.groupValues
        val out = VAR.replace(pattern) { m ->
            when (m.groupValues[1]) {
                "EXIF.EXPOSURE", "EXIF_EXPOSURE" -> e.exposure?.takeIf { it > 0 }?.let { ExportNames.exposureText(it) } ?: ""
                "EXIF.APERTURE", "EXIF_APERTURE" -> e.aperture?.let { String.format(Locale.ROOT, "%.1f", it) } ?: ""
                "EXIF.FOCAL.LENGTH", "EXIF_FOCAL_LENGTH" -> e.focalLength?.let { String.format(Locale.ROOT, "%.1f", it) } ?: ""
                "EXIF.ISO", "EXIF_ISO" -> e.iso?.let { String.format(Locale.ROOT, "%d", it.toInt()) } ?: ""
                "EXIF.MAKER", "MAKER" -> e.maker
                "EXIF.MODEL", "MODEL" -> e.model
                "EXIF.LENS", "LENS" -> e.lens
                "EXIF.YEAR", "EXIF_YEAR" -> taken?.get(1) ?: ""
                "EXIF.MONTH", "EXIF_MONTH" -> taken?.get(2) ?: ""
                "EXIF.DAY", "EXIF_DAY" -> taken?.get(3) ?: ""
                "EXIF.HOUR", "EXIF_HOUR" -> taken?.get(4) ?: ""
                "EXIF.MINUTE", "EXIF_MINUTE" -> taken?.get(5) ?: ""
                "EXIF.SECOND", "EXIF_SECOND" -> taken?.get(6) ?: ""
                "EXIF.DATE.REGIONAL" -> taken?.let { "${it[1]}-${it[2]}-${it[3]}" } ?: ""
                "EXIF.TIME.REGIONAL" -> taken?.let { "${it[4]}:${it[5]}:${it[6]}" } ?: ""
                "FILE_NAME", "FILE.NAME" -> name.substringBeforeLast('.')
                "FILE_EXTENSION", "FILE.EXTENSION" -> name.substringAfterLast('.', "")
                "FILE_FOLDER", "FILE.FOLDER" -> path?.substringBeforeLast('/', "")?.substringAfterLast('/') ?: ""
                "STARS" -> info.rating.toString()
                "LABELS" -> info.colorLabels.mapNotNull { LABEL_NAMES.getOrNull(it) }.joinToString(",")
                "WIDTH.SENSOR", "SENSOR_WIDTH" -> info.rawWidth.toString()
                "HEIGHT.SENSOR", "SENSOR_HEIGHT" -> info.rawHeight.toString()
                "NL" -> " "
                else -> ""
            }
        }
        return out.replace(Regex("\\s+"), " ").trim()
    }
}
