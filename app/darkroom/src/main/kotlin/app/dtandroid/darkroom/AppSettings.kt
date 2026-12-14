// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.Skin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * The app's own settings (brief PUI2a: the skin, `interface`; brief P8a: the library's). Values the settings page shows
 * and changes; darktable's own settings stay in its darktablerc.
 */
data class AppPrefs(
    val skin: Skin = Skin.DARKTABLE,
    /** brief P8d item 8: dark (default), light or as the system is set; for either skin */
    val theme: app.dtandroid.ui.theme.ThemeMode = app.dtandroid.ui.theme.ThemeMode.DARK,
    /**
     * owner, 13 Dec 2026: the variant of the "original darktable" skin: desktop's GTK theme (desktop's `ui_last/theme`);
     * default desktop's, darktable-elegant-grey. Kept apart from [theme], so each skin keeps its own variant.
     */
    val desktopTheme: app.dtandroid.ui.theme.DesktopTheme = app.dtandroid.ui.theme.DesktopTheme.DEFAULT,
    /**
     * owner, 13 Dec 2026: the LUT 3D root folder (desktop's `plugins/darkroom/lut3d/def_path`), a real path; null = the
     * app's own folder (the default). [LutRoot] decides which folder is used.
     */
    val lutFolder: String? = null,
    /** library: look for new and changed photos in the folders when the app opens; default on */
    val checkFoldersOnOpen: Boolean = true,
    /** library: the thumbnail cache's size limit, MB */
    val thumbnailCacheMb: Int = THUMBNAIL_CACHE_DEFAULT_MB,
    /** brief P8f item 6: library: add folder, rescan and open photos skip non-raw files (photos already in stay); default off */
    val ignoreNonRaw: Boolean = false,
    /** brief P9k: import: a folder added is read with the folders below it (desktop's "recursive directory"); default on */
    val includeSubfolders: Boolean = true,
    /** brief P9l: import's parameters: initial rating, apply metadata, copy & import naming (desktop's import dialog) */
    val import: app.dtandroid.library.ImportParams = app.dtandroid.library.ImportParams(),
    /**
     * brief P8h item 6: the LightPhotoLibrary bridge add-on is on; null = never chosen (an install from before P8h: on when a
     * server is set up, see [lplBridgeOn]); a fresh install is off
     */
    val lplBridge: Boolean? = null,
    /** brief P8h item 2: the thin progress strip under the lighttable header while LightPhotoLibrary transfers run; default on */
    val lplProgressInLighttable: Boolean = true,
    /** brief P8i item 2: what a long press on a photo in the lighttable does; default: select (drag to select more) */
    val longPress: LongPressAction = LongPressAction.SELECT,
    /** brief P10b: settings › AI › "enable AI features" (desktop's plugins/ai/enabled); off by default, as on desktop */
    val aiEnabled: Boolean = false,
    /** brief P10b: model downloads also over mobile data; off: Wi-Fi (or another unmetered network) only */
    val aiMobileData: Boolean = false,
    /** brief ai-tab-parity: the rest of desktop's preferences › AI (update checks, repositories, per-task models, provider) */
    val ai: AiPrefs = AiPrefs(),
    /** brief P9m: the language of the app (and of darktable's own text): the phone's, or one chosen here; default: the phone's */
    val language: AppLanguage = AppLanguage.SYSTEM,
    /** brief P11a: settings › gestures: what each navigation gesture does in the lighttable and the darkroom */
    val gestures: Gestures = Gestures(),
    /**
     * brief P11e: settings › darkroom & processing: darktable's "auto-apply pixel workflow defaults", the tone mapper a
     * photo without an edit starts with ([app.dtandroid.engine.api.PixelWorkflow]); default darktable's, sigmoid
     */
    val workflow: String = app.dtandroid.engine.api.PixelWorkflow.DEFAULT,
    /** brief P11g: settings › look › the lighttable's selection bar: its buttons and their order */
    val selectionBar: SelectionBar = SelectionBar(),
    /**
     * Settings › darkroom & processing: the picked colour's values (mean, min, max in RGB and Lab) under the photo while a
     * module's colour picker is on. Off by default: desktop shows them only in its separate global colour picker module.
     */
    val pickerValues: Boolean = false,
    /**
     * Settings › library › folders: choose folders with PFM (the owner's file manager, package dev.litefiles) when it is
     * installed, instead of Android's folder picker; default on. Without PFM, Android's picker is used either way.
     */
    val pickWithPfm: Boolean = true,
    /** brief X8: desktop's preferences the phone carries (stored under their darktablerc keys, [DesktopPrefs]) */
    val desktop: DesktopPrefs = DesktopPrefs(),
) {
    /** the XMP sits next to the photo (`<file>.<ext>.xmp`), as darktable does, unless "create XMP files" is "never" */
    val writeXmpNextToPhoto: Boolean get() = desktop.createXmp.nextToPhoto
    /** brief P8h item 6: whether the bridge is on; [hasServer]: a server is set up (the migration of older installs) */
    fun lplBridgeOn(hasServer: Boolean): Boolean = lplBridge ?: hasServer


    companion object {
        const val THUMBNAIL_CACHE_DEFAULT_MB = 512
        val THUMBNAIL_CACHE_CHOICES_MB = listOf(128, 256, 512, 1024, 2048)
    }
}

/**
 * Briefs P9m, LANG: settings › look › language: the phone's language, or one of the languages desktop darktable offers
 * (preferences › general › interface language: English and its 37 translations, desktop's names and order). [key] is
 * the stored value (settings/app.json `language`: "system", "en" for English, else darktable's code such as "de",
 * "pt_BR", "sr@latin"); [code] the Android language tag it stands for (null: the phone's language); [dt] the code of
 * darktable's table ([app.dtandroid.schema.Dt10n]); [name] desktop's name of the language, written in that language
 * (never translated), so it can be found whatever the app shows.
 */
class AppLanguage private constructor(val key: String, val code: String?, val dt: String, val name: String) {
    override fun equals(other: Any?) = other is AppLanguage && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = key

    companion object {
        val SYSTEM = AppLanguage("system", null, "", "")

        /** the phone's language first, then desktop's list */
        val entries: List<AppLanguage> by lazy {
            listOf(SYSTEM) + Dt10n.languages.map { l -> if (l.code == "C") AppLanguage("en", "en", "en", l.name) else AppLanguage(l.code, l.tag, l.code, l.name) }
        }

        val ENGLISH: AppLanguage get() = entries.firstOrNull { it.key == "en" } ?: AppLanguage("en", "en", "en", "English")
        val ITALIAN: AppLanguage get() = entries.firstOrNull { it.key == "it" } ?: AppLanguage("it", "it", "it", "Italiano (it)")

        fun fromKey(k: String?): AppLanguage = entries.firstOrNull { it.key == k } ?: SYSTEM

        /** The language of darktable's text for a language tag of the phone (language only): a code of [Dt10n.LANGUAGES]. */
        fun supported(tag: String?): String = Dt10n.resolve(tag, null, null)
    }
}

/** Brief P8i item 2: settings › interface › lighttable › "long press on a photo". [key] is the stored value. */
enum class LongPressAction(val key: String, val label: String) {
    /** the photo is selected, multi-select starts, and dragging without lifting selects the range (Android's gallery) */
    SELECT("select", "select (drag to select more)"),
    /** the rating, labels and tags sheet (the long press before P8i) */
    QUICK("quick", "quick sheet"),
    /** the photo is selected and the right panel opens on "actions on selection" */
    ACTIONS("actions", "open the actions panel"),
    /** P12b: the full-screen preview from the photo */
    PREVIEW("preview", "preview full screen");

    companion object {
        fun fromKey(k: String?): LongPressAction = entries.firstOrNull { it.key == k } ?: SELECT
    }
}

/**
 * Kept in `<file>` as JSON, written whole and atomically; [file] null keeps them in memory (tests). An unknown or
 * unreadable value means its default. Brief PUI2a's file (`{"interface": "..."}`) is read as it is.
 */
class AppSettings(private val file: File?) {
    private val _values = MutableStateFlow(load())

    /** Every setting now; collectors see a change at once. */
    val values: StateFlow<AppPrefs> = _values.asStateFlow()

    private val _skin = MutableStateFlow(_values.value.skin)

    /** The skin now (brief PUI2a). */
    val skin: StateFlow<Skin> = _skin.asStateFlow()

    private fun load(): AppPrefs {
        val f = file?.takeIf { it.isFile } ?: return AppPrefs()
        val o = runCatching { Json.parseToJsonElement(f.readText()) as JsonObject }.getOrNull() ?: return AppPrefs()
        fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
        fun bool(k: String, d: Boolean) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: d
        val mb = (o["thumbnail_cache_mb"] as? JsonPrimitive)?.intOrNull?.takeIf { it in AppPrefs.THUMBNAIL_CACHE_CHOICES_MB }
        fun int(k: String, d: Int) = (o[k] as? JsonPrimitive)?.intOrNull ?: d
        val d = app.dtandroid.library.ImportParams()
        val imp = app.dtandroid.library.ImportParams(
            initialRating = int("import_initial_rating", d.initialRating).coerceIn(0, 5),
            applyMetadata = bool("import_apply_metadata", d.applyMetadata),
            title = str("import_title") ?: d.title, description = str("import_description") ?: d.description,
            creator = str("import_creator") ?: d.creator, publisher = str("import_publisher") ?: d.publisher,
            rights = str("import_rights") ?: d.rights, tags = str("import_tags") ?: d.tags,
            jobName = str("import_job_name") ?: d.jobName,
            overrideDate = bool("import_override_date", d.overrideDate), overrideDateText = str("import_override_date_text") ?: d.overrideDateText,
            filmRollPattern = str("import_film_roll_pattern") ?: d.filmRollPattern,
            keepOriginalName = bool("import_keep_original_name", d.keepOriginalName),
            filePattern = str("import_file_pattern") ?: d.filePattern,
        )
        return AppPrefs(
            import = imp,
            skin = Skin.fromKey(str("interface")),
            theme = app.dtandroid.ui.theme.ThemeMode.fromKey(str("theme")),
            desktopTheme = app.dtandroid.ui.theme.DesktopTheme.fromKey(str("desktop_theme")),
            lutFolder = str("lut_folder")?.takeIf { it.startsWith("/") },
            checkFoldersOnOpen = bool("check_folders_on_open", true),
            thumbnailCacheMb = mb ?: AppPrefs.THUMBNAIL_CACHE_DEFAULT_MB,
            ignoreNonRaw = bool("ignore_non_raw", false),
            includeSubfolders = bool("include_subfolders", true),
            lplBridge = (o["lpl_bridge"] as? JsonPrimitive)?.booleanOrNull,
            lplProgressInLighttable = bool("lpl_progress_in_lighttable", true),
            longPress = LongPressAction.fromKey(str("lighttable_long_press")),
            aiEnabled = bool("ai_enabled", false),
            aiMobileData = bool("ai_mobile_data", false),
            ai = AiPrefs.fromJson(o["ai_prefs"] as? JsonObject),
            pickerValues = bool("picker_values", false),
            pickWithPfm = bool("pick_folders_with_pfm", true),
            desktop = DesktopPrefs.fromJson(o["desktop_prefs"] as? JsonObject).let { d ->
                // the former "write .xmp next to the photo" switch, off: desktop's "never", unless a choice is stored
                val stored = ((o["desktop_prefs"] as? JsonObject)?.get("write_sidecar_files") as? JsonPrimitive)?.contentOrNull
                if (stored == null && !bool("write_xmp_next_to_photo", true)) d.copy(createXmp = CreateXmp.NEVER) else d
            },
            language = AppLanguage.fromKey(str("language")),
            selectionBar = SelectionBar.fromStored((o["selection_bar"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }),
            workflow = str("pixel_workflow")?.takeIf { it in app.dtandroid.engine.api.PixelWorkflow.values } ?: app.dtandroid.engine.api.PixelWorkflow.DEFAULT,
            gestures = (o["gestures"] as? JsonObject)?.let { g ->
                Gestures.fromStored(g.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap())
            } ?: Gestures(),
        )
    }

    /** Change settings. Throws [java.io.IOException] when they cannot be stored (the change is then not made). */
    @Synchronized
    fun update(change: (AppPrefs) -> AppPrefs) {
        val v = change(_values.value)
        file?.let { f ->
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(buildJsonObject {
                put("interface", v.skin.key)
                put("theme", v.theme.key)
                put("desktop_theme", v.desktopTheme.key)
                v.lutFolder?.let { put("lut_folder", it) }
                put("check_folders_on_open", v.checkFoldersOnOpen)
                put("thumbnail_cache_mb", v.thumbnailCacheMb)
                put("ignore_non_raw", v.ignoreNonRaw)
                put("include_subfolders", v.includeSubfolders)
                put("import_initial_rating", v.import.initialRating)
                put("import_apply_metadata", v.import.applyMetadata)
                put("import_title", v.import.title)
                put("import_description", v.import.description)
                put("import_creator", v.import.creator)
                put("import_publisher", v.import.publisher)
                put("import_rights", v.import.rights)
                put("import_tags", v.import.tags)
                put("import_job_name", v.import.jobName)
                put("import_override_date", v.import.overrideDate)
                put("import_override_date_text", v.import.overrideDateText)
                put("import_film_roll_pattern", v.import.filmRollPattern)
                put("import_keep_original_name", v.import.keepOriginalName)
                put("import_file_pattern", v.import.filePattern)
                v.lplBridge?.let { put("lpl_bridge", it) }
                put("lpl_progress_in_lighttable", v.lplProgressInLighttable)
                put("lighttable_long_press", v.longPress.key)
                put("ai_enabled", v.aiEnabled)
                put("ai_mobile_data", v.aiMobileData)
                put("ai_prefs", v.ai.toJson())
                put("picker_values", v.pickerValues)
                put("pick_folders_with_pfm", v.pickWithPfm)
                put("language", v.language.key)
                put("pixel_workflow", v.workflow)
                put("desktop_prefs", v.desktop.toJson())
                put("selection_bar", kotlinx.serialization.json.JsonArray(v.selectionBar.stored().map { JsonPrimitive(it) }))
                put("gestures", buildJsonObject { for ((k, a) in v.gestures.stored()) put(k, a) })
            }.toString())
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("cannot write ${f.name}") }
        }
        _values.value = v
        _skin.value = v.skin
    }

    /** Switch the skin. Throws [java.io.IOException] when it cannot be stored. */
    fun setSkin(skin: Skin) = update { it.copy(skin = skin) }
}
