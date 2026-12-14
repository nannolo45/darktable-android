// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * Brief P8b: the modern (l1) darkroom's own choices: where the divider between photo and panel stands, the
 * bottom bar's tabs, how "more", the modules and the styles are shown. Kept by [L1Store]; the other skins ignore them.
 */

/** The divider's stops, from the photo filling the screen to the panel filling it (brief P8b item 1). */
enum class L1Stop(val key: String, private val en: String) {
    FULL_PHOTO("full_photo", "full photo"),
    PHOTO("photo", "photo"),
    SPLIT("split", "split"),
    TOOLS("tools", "tools"),
    FULL_TOOLS("full_tools", "full tools");
    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)


    companion object {
        fun fromKey(k: String?): L1Stop? = entries.firstOrNull { it.key == k }
    }
}

/** A tab of the bottom bar, or an item that is in "more" while it is not on the bar (brief P8b item 2). */
enum class L1Tab(val key: String, private val en: String) {
    STYLES("styles", "styles"),
    MODULES("modules", "modules"),
    MASKS("masks", "masks"),
    HISTORY("history", "history"),
    SNAPSHOTS("snapshots", "snapshots"),
    QUICK("quick", "quick access"),
    COPY_PASTE("copy_paste", "copy & paste"),
    EXPORT("export", "export"),
    VERSIONS("versions", "versions"),
    LAYOUT("layout", "module layout"),
    MORE("more", "more");
    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)


    companion object {
        fun fromKey(k: String?): L1Tab? = entries.firstOrNull { it.key == k }
        /** "more" is always the last slot; the bar has at most this many slots with it */
        const val MAX_SLOTS = 5
        val DEFAULT_BAR = listOf(STYLES, MODULES, MASKS, HISTORY, MORE)
        /** what may be put on the bar besides "more", in the settings page's order */
        val CANDIDATES = listOf(STYLES, MODULES, MASKS, HISTORY, SNAPSHOTS, QUICK, COPY_PASTE, EXPORT, VERSIONS, LAYOUT)

        /** A bar as stored, made valid: known candidates once each, at most four of them, "more" last. */
        fun normalize(bar: List<L1Tab>): List<L1Tab> = bar.filter { it in CANDIDATES }.distinct().take(MAX_SLOTS - 1) + MORE
    }
}

/**
 * Brief P8b: what the l1 panel shows while the darkroom's view is [BottomView.HISTORY] (l1 shows every panel but the
 * modules, the masks and the styles in that view): a bar tab's content, "more", or a page opened from "more".
 */
enum class L1Page { HISTORY, SNAPSHOTS, COPY_PASTE, MORE, INFO, SETTINGS }

/** Labels under the bar's icons. */
enum class L1Labels(val key: String, private val en: String) {
    ALWAYS("always", "always"), SELECTED("selected", "selected tab only"), NEVER("never", "never");
    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)


    companion object {
        fun fromKey(k: String?): L1Labels = entries.firstOrNull { it.key == k } ?: ALWAYS
    }
}

/** The modules tab's views (brief P8b item 3). */
enum class L1ModulesView(val key: String) {
    LIST("list"), GRID("grid"), RAIL("rail");

    companion object {
        fun fromKey(k: String?): L1ModulesView = entries.firstOrNull { it.key == k } ?: LIST
    }
}

/**
 * Owner, 10 Dec 2026: where the module groups sit in the darkroom of the darktable and sumi themes: as tabs between
 * the photo and the module list (the default, as before), or as a narrow strip beside the list (as modern's rail).
 */
enum class GroupsPlacement(val key: String) {
    TABS("tabs"), STRIP("strip");

    companion object {
        fun fromKey(k: String?): GroupsPlacement = entries.firstOrNull { it.key == k } ?: TABS
    }
}

/**
 * Brief P13b-1: the side the module groups are on wherever they sit beside the list: the strip of the darktable and
 * sumi themes, the rail of modern and soft, simplified mode's group strip. Left is where they always were (the default,
 * also for a file written before this choice existed). It does nothing for tabs above the list.
 */
enum class GroupsSide(val key: String) {
    LEFT("left"), RIGHT("right");

    companion object {
        fun fromKey(k: String?): GroupsSide = entries.firstOrNull { it.key == k } ?: LEFT
    }
}

/** The styles tab's views (brief P8b item 4). */
enum class L1StylesView(val key: String) {
    LIST("list"), GRID("grid");

    companion object {
        fun fromKey(k: String?): L1StylesView = entries.firstOrNull { it.key == k } ?: LIST
    }
}

data class L1Prefs(
    /** the bottom bar, "more" last */
    val bar: List<L1Tab> = L1Tab.DEFAULT_BAR,
    val labels: L1Labels = L1Labels.ALWAYS,
    /** false: one divider stop for every tab (default); true: each tab remembers its own */
    val stopPerTab: Boolean = false,
    /** the divider's stop for every tab ([stopPerTab] off) */
    val stop: L1Stop = L1Stop.SPLIT,
    /** the stop of each tab, by [L1Tab.key] ([stopPerTab] on); a tab not in it uses [stop] */
    val stops: Map<String, L1Stop> = emptyMap(),
    /** "more" as a sectioned list instead of the icon grid */
    val moreAsList: Boolean = false,
    val modulesView: L1ModulesView = L1ModulesView.LIST,
    val stylesView: L1StylesView = L1StylesView.LIST,
    /** owner, 10 Dec 2026: the module groups as tabs or a strip, in the darktable and sumi themes' darkroom */
    val groupsPlacement: GroupsPlacement = GroupsPlacement.TABS,
    /** brief P13b-1: the side of the groups' strip or rail (and of simplified mode's group strip) */
    val groupsSide: GroupsSide = GroupsSide.LEFT,
    /** owner, 13 Dec 2026: "simplified" chosen in the module layouts menu (sliders in place of the module list) */
    val simplified: Boolean = false,
    /** owner, 13 Dec 2026: the user's simplified layouts (the built-in one is not stored) and the one shown */
    val simpleLayouts: List<app.dtandroid.darkroom.simple.SimpleLayout> = emptyList(),
    val simpleLayout: String = app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME,
    /**
     * Owner, 13 Dec 2026: simplified masks not pinned as chips, by photo (its XMP path): a new mask is pinned, the
     * masks tab unpins it. Kept here, not in the XMP: it only chooses what the panel shows.
     */
    val simpleMasksUnpinned: Map<String, List<String>> = emptyMap(),
    /** owner, 14 Dec 2026: the order of a photo's masks in the masks tab (and the simplified chips), by its XMP path */
    val simpleMaskOrder: Map<String, List<String>> = emptyMap(),
    /**
     * owner, 13 Dec 2026: the phone darkroom's info line, last edit line and filmstrip under the photo folded away (one
     * tap on the info line folds them, one on the slim bar left brings them back)
     */
    val underPhotoFolded: Boolean = false,
) {
    /**
     * Brief P13b-1: whether the module groups sit beside the list, so that [groupsSide] shows: in the panels layout
     * (darktable, sumi) when the strip is chosen; in the phone darkroom ([l1Layout]: modern, soft) with the rail view,
     * and in simplified mode there also when the strip is chosen (its sliders follow either).
     */
    fun groupsBeside(l1Layout: Boolean): Boolean =
        if (l1Layout) modulesView == L1ModulesView.RAIL || (simplified && groupsPlacement == GroupsPlacement.STRIP)
        else groupsPlacement == GroupsPlacement.STRIP

    /** The stop [tab] opens at. */
    fun stopFor(tab: String): L1Stop = if (stopPerTab) stops[tab] ?: stop else stop

    /** Remember [s] for [tab] (as the shared stop when [stopPerTab] is off). Full photo is never remembered. */
    fun withStop(tab: String, s: L1Stop): L1Prefs = when {
        s == L1Stop.FULL_PHOTO -> this
        stopPerTab -> copy(stops = stops + (tab to s))
        else -> copy(stop = s)
    }

    companion object {
        /** A JSON object of string lists (by photo), empty lists left out. */
        private fun lists(e: kotlinx.serialization.json.JsonElement?): Map<String, List<String>> = (e as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.takeIf { it.isNotEmpty() }?.let { k to it }
        }?.toMap().orEmpty()

        fun fromJson(text: String?): L1Prefs {
            val o = text?.let { t -> runCatching { Json.parseToJsonElement(t) as JsonObject }.getOrNull() } ?: return L1Prefs()
            fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            fun bool(k: String, d: Boolean) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: d
            val bar = (o["bar"] as? JsonArray)?.mapNotNull { L1Tab.fromKey((it as? JsonPrimitive)?.contentOrNull) }
            val stops = (o["stops"] as? JsonObject)?.mapNotNull { (k, v) ->
                L1Stop.fromKey((v as? JsonPrimitive)?.contentOrNull)?.takeIf { it != L1Stop.FULL_PHOTO }?.let { k to it }
            }?.toMap().orEmpty()
            return L1Prefs(
                bar = bar?.let { L1Tab.normalize(it) } ?: L1Tab.DEFAULT_BAR,
                labels = L1Labels.fromKey(str("labels")),
                stopPerTab = bool("stop_per_tab", false),
                stop = L1Stop.fromKey(str("stop"))?.takeIf { it != L1Stop.FULL_PHOTO } ?: L1Stop.SPLIT,
                stops = stops,
                moreAsList = bool("more_as_list", false),
                modulesView = L1ModulesView.fromKey(str("modules_view")),
                stylesView = L1StylesView.fromKey(str("styles_view")),
                groupsPlacement = GroupsPlacement.fromKey(str("groups_placement")),
                groupsSide = GroupsSide.fromKey(str("groups_side")),
                simplified = bool("simplified", false),
                simpleLayouts = (o["simple_layouts"] as? JsonArray)?.mapNotNull { app.dtandroid.darkroom.simple.SimpleLayouts.fromJson(it) }
                    ?.filter { it.name != app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME }?.distinctBy { it.name }.orEmpty(),
                simpleLayout = str("simple_layout") ?: app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME,
                simpleMasksUnpinned = lists(o["simple_masks_unpinned"]),
                simpleMaskOrder = lists(o["simple_mask_order"]),
                underPhotoFolded = bool("under_photo_folded", false),
            )
        }
    }

    fun toJson(): String = buildJsonObject {
        putJsonArray("bar") { for (t in bar) add(JsonPrimitive(t.key)) }
        put("labels", labels.key)
        put("stop_per_tab", stopPerTab)
        put("stop", stop.key)
        putJsonObject("stops") { for ((k, v) in stops) put(k, v.key) }
        put("more_as_list", moreAsList)
        put("modules_view", modulesView.key)
        put("styles_view", stylesView.key)
        put("groups_placement", groupsPlacement.key)
        put("groups_side", groupsSide.key)
        put("simplified", simplified)
        put("simple_layouts", JsonArray(simpleLayouts.map { app.dtandroid.darkroom.simple.SimpleLayouts.toJson(it) }))
        put("simple_layout", simpleLayout)
        putJsonObject("simple_masks_unpinned") { for ((k, v) in simpleMasksUnpinned) put(k, JsonArray(v.map { JsonPrimitive(it) })) }
        putJsonObject("simple_mask_order") { for ((k, v) in simpleMaskOrder) put(k, JsonArray(v.map { JsonPrimitive(it) })) }
        put("under_photo_folded", underPhotoFolded)
    }.toString()
}

/**
 * Brief P8b: the l1 choices, in `<file>` (set by the app; null keeps them in memory, as in tests), and the state that
 * is not kept: whether the photo fills the screen ("full photo") and the stop it returns to.
 */
class L1Store {
    private val _prefs = MutableStateFlow(L1Prefs())
    val prefs: StateFlow<L1Prefs> = _prefs.asStateFlow()

    private val _fullPhoto = MutableStateFlow<L1Stop?>(null)

    /** While the photo fills the screen: the stop a tap on the photo or system back returns to; else null. */
    val fullPhoto: StateFlow<L1Stop?> = _fullPhoto.asStateFlow()

    private val _page = MutableStateFlow(L1Page.MORE)

    /** The page the panel shows in the darkroom's history view. */
    val page: StateFlow<L1Page> = _page.asStateFlow()

    fun setPage(p: L1Page) { _page.value = p }

    private val _stylesFolder = MutableStateFlow("")

    /** Brief P8b: the styles grid's open folder (raw segments joined with `|`; "" = the top), kept while a preview shows. */
    val stylesFolder: StateFlow<String> = _stylesFolder.asStateFlow()

    fun setStylesFolder(path: String) { _stylesFolder.value = path }

    @Volatile var file: File? = null
        set(value) {
            field = value
            _prefs.value = L1Prefs.fromJson(value?.takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull() })
        }

    /** Change the choices; they are written at once (a write that fails keeps them for this session). */
    @Synchronized
    fun update(change: (L1Prefs) -> L1Prefs) {
        val v = change(_prefs.value).let { it.copy(bar = L1Tab.normalize(it.bar)) }
        _prefs.value = v
        file?.let { f ->
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.path + ".tmp")
                tmp.writeText(v.toJson())
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
    }

    /** The divider was released at [s] while [tab] was shown. Full photo remembers the stop it came from. */
    fun setStop(tab: String, s: L1Stop) {
        if (s == L1Stop.FULL_PHOTO) {
            if (_fullPhoto.value == null) _fullPhoto.value = _prefs.value.stopFor(tab)
            return
        }
        _fullPhoto.value = null
        update { it.withStop(tab, s) }
    }

    /** Touches seen on the full photo since the start (for the emulator scenario's report). */
    @Volatile var fullPhotoTouches = 0

    /** Of those, the ones taken as a single tap (for the same report). */
    @Volatile var fullPhotoTaps = 0

    /** Leave full photo (a tap on the photo, system back). False when the photo was not full screen. */
    fun back(): Boolean {
        if (_fullPhoto.value == null) return false
        _fullPhoto.update { null }
        return true
    }
}

/** The panel's height (dp) at each stop but full photo, for one screen. */
data class L1Heights(val photo: Float, val split: Float, val tools: Float, val fullTools: Float) {
    operator fun get(s: L1Stop): Float = when (s) {
        L1Stop.FULL_PHOTO, L1Stop.PHOTO -> photo
        L1Stop.SPLIT -> split
        L1Stop.TOOLS -> tools
        L1Stop.FULL_TOOLS -> fullTools
    }
}

/**
 * Brief P8b item 1: the divider's arithmetic, in dp, without drawing. [room] is the height the photo and the panel
 * share (the screen less the bottom rows and the handle row); the panel's height is measured below the handle.
 */
object L1Divider {
    /** The stops the handle snaps to by distance (full photo is reached by pulling below "photo"). */
    val SNAP_STOPS = listOf(L1Stop.PHOTO, L1Stop.SPLIT, L1Stop.TOOLS, L1Stop.FULL_TOOLS)

    /**
     * photo: no panel under the handle; split: [split] (today's height); tools: [toolsShare] of the space under the top
     * bar ([topBar]); full tools: all but a strip of [photoStrip] for the photo. Each stop is at least the one before.
     */
    fun heights(room: Float, topBar: Float, split: Float, toolsShare: Float, photoStrip: Float): L1Heights {
        val full = (room - photoStrip).coerceAtLeast(0f)
        val tools = (toolsShare * (room - topBar)).coerceIn(0f, full)
        return L1Heights(0f, split.coerceIn(0f, tools), tools, full)
    }

    /** The stop nearest to [raw] (ties: the lower stop). */
    fun nearest(raw: Float, h: L1Heights): L1Stop = SNAP_STOPS.minBy { kotlin.math.abs(raw - h[it]) }

    /**
     * Where the handle lands when the finger lifts with the panel at [raw] dp (the finger's position, not clamped: it
     * is negative when pulled below "photo"). Pulled [fullPhotoPull] or more below "photo": full photo. Less than
     * [hysteresis] away from the stop the drag began at: that stop. Otherwise the nearest stop.
     */
    fun snap(from: L1Stop, raw: Float, h: L1Heights, hysteresis: Float, fullPhotoPull: Float): L1Stop = when {
        raw <= h.photo - fullPhotoPull -> L1Stop.FULL_PHOTO
        from != L1Stop.FULL_PHOTO && kotlin.math.abs(raw - h[from]) < hysteresis -> from
        else -> nearest(raw, h)
    }

    /** Double tap on the handle: split ↔ tools (from any other stop: tools). */
    fun toggle(s: L1Stop): L1Stop = if (s == L1Stop.TOOLS) L1Stop.SPLIT else L1Stop.TOOLS

    /** The panel shown while the finger is at [raw]: between "photo" and "full tools". */
    fun shown(raw: Float, h: L1Heights): Float = raw.coerceIn(h.photo, h.fullTools)

    /** The filmstrip shows only while the photo keeps [need] dp beside the panel. */
    fun filmstripFits(room: Float, panel: Float, need: Float): Boolean = room - panel >= need
}
