// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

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
    /** library: write the XMP next to the photo (`<file>.<ext>.xmp`), as darktable does; default on */
    val writeXmpNextToPhoto: Boolean = true,
    /** library: look for new and changed photos in the folders when the app opens; default on */
    val checkFoldersOnOpen: Boolean = true,
    /** library: the thumbnail cache's size limit, MB */
    val thumbnailCacheMb: Int = THUMBNAIL_CACHE_DEFAULT_MB,
    /** brief P8f item 6: library: add folder, rescan and open photos skip non-raw files (photos already in stay); default off */
    val ignoreNonRaw: Boolean = false,
    /**
     * brief P8h item 6: the LightPhotoLibrary bridge add-on is on; null = never chosen (an install from before P8h: on when a
     * server is set up, see [lplBridgeOn]); a fresh install is off
     */
    val lplBridge: Boolean? = null,
    /**
     * brief P9a-2b: LightPhotoLibrary goes through the LightPhotoLibrary app (the add-on, over IPC) instead of the bridge
     * inside this app; default off until the add-on carries everything (PLAN.md 4.7)
     */
    val lplAddon: Boolean = false,
    /** brief P8h item 2: the thin progress strip under the lighttable header while LightPhotoLibrary transfers run; default on */
    val lplProgressInLighttable: Boolean = true,
    /** brief P8i item 2: what a long press on a photo in the lighttable does; default: select (drag to select more) */
    val longPress: LongPressAction = LongPressAction.SELECT,
) {
    /** brief P8h item 6: whether the bridge is on; [hasServer]: a server is set up (the migration of older installs) */
    fun lplBridgeOn(hasServer: Boolean): Boolean = lplBridge ?: hasServer


    companion object {
        const val THUMBNAIL_CACHE_DEFAULT_MB = 512
        val THUMBNAIL_CACHE_CHOICES_MB = listOf(128, 256, 512, 1024, 2048)
    }
}

/** Brief P8i item 2: settings › interface › lighttable › "long press on a photo". [key] is the stored value. */
enum class LongPressAction(val key: String, val label: String) {
    /** the photo is selected, multi-select starts, and dragging without lifting selects the range (Android's gallery) */
    SELECT("select", "select (drag to select more)"),
    /** the rating, labels and tags sheet (the long press before P8i) */
    QUICK("quick", "quick sheet"),
    /** the photo is selected and the right panel opens on "actions on selection" */
    ACTIONS("actions", "open the actions panel");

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
        return AppPrefs(
            skin = Skin.fromKey(str("interface")),
            theme = app.dtandroid.ui.theme.ThemeMode.fromKey(str("theme")),
            writeXmpNextToPhoto = bool("write_xmp_next_to_photo", true),
            checkFoldersOnOpen = bool("check_folders_on_open", true),
            thumbnailCacheMb = mb ?: AppPrefs.THUMBNAIL_CACHE_DEFAULT_MB,
            ignoreNonRaw = bool("ignore_non_raw", false),
            lplBridge = (o["lpl_bridge"] as? JsonPrimitive)?.booleanOrNull,
            lplAddon = bool("lpl_addon", false),
            lplProgressInLighttable = bool("lpl_progress_in_lighttable", true),
            longPress = LongPressAction.fromKey(str("lighttable_long_press")),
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
                put("write_xmp_next_to_photo", v.writeXmpNextToPhoto)
                put("check_folders_on_open", v.checkFoldersOnOpen)
                put("thumbnail_cache_mb", v.thumbnailCacheMb)
                put("ignore_non_raw", v.ignoreNonRaw)
                v.lplBridge?.let { put("lpl_bridge", it) }
                put("lpl_addon", v.lplAddon)
                put("lpl_progress_in_lighttable", v.lplProgressInLighttable)
                put("lighttable_long_press", v.longPress.key)
            }.toString())
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) throw java.io.IOException("cannot write ${f.name}") }
        }
        _values.value = v
        _skin.value = v.skin
    }

    /** Switch the skin. Throws [java.io.IOException] when it cannot be stored. */
    fun setSkin(skin: Skin) = update { it.copy(skin = skin) }
}
