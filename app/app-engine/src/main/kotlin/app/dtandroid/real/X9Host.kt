// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.GeoTime
import app.dtandroid.darkroom.Gpx
import app.dtandroid.darkroom.MapCamera
import app.dtandroid.darkroom.MapSettings
import app.dtandroid.darkroom.MapThumbs
import app.dtandroid.darkroom.PrintSettings
import app.dtandroid.darkroom.PrintUnit
import app.dtandroid.darkroom.Slideshow
import app.dtandroid.darkroom.ui.GeoUi
import app.dtandroid.darkroom.ui.X9Ui
import app.dtandroid.darkroom.ui.key
import app.dtandroid.engine.api.DarktableEngine
import app.dtandroid.library.Geo
import app.dtandroid.library.LibraryImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Duration

/**
 * Brief X9: the app's slideshow, map, geotagging and print: which of those views is open, their preferences (kept in the
 * library index's settings, as desktop keeps them in darktablerc: slideshow_delay, plugins/map/…, the geotagging time
 * zone, plugins/print/…), the GPX file chosen, the location copied, and the writes (through [AppLibrary.metadataEach]:
 * darktable's XMP writer, never the RAW).
 */
object X9Host {
    data class State(
        val slideshow: Slideshow? = null,
        val map: Boolean = false,
        /** the photos of the print screen (keys); null: closed */
        val print: List<String>? = null,
        val delay: Int = Slideshow.DEFAULT_DELAY,
        val mapSettings: MapSettings = MapSettings(),
        val mapCamera: MapCamera? = null,
        val printSettings: PrintSettings = PrintSettings(),
        val geo: GeoUi = GeoUi(),
        val mapMessage: String? = null,
        val printStatus: String? = null,
        val printing: Boolean = false,
    ) {
        val ui: X9Ui get() = X9Ui(geo, delay)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var started = false
    private val index get() = AppLibrary.index

    fun update(f: (State) -> State) = _state.update(f)

    fun start() {
        if (started) return
        started = true
        AppEngine.scope.launch(Dispatchers.IO) { loadPrefs() }
    }

    // ------------------------------------------------------------------ views

    fun startSlideshow(s: Slideshow) = _state.update { it.copy(slideshow = s.withDelay(it.delay)) }

    fun slideshow(s: Slideshow?) {
        val d = s?.delay
        _state.update { it.copy(slideshow = s, delay = d ?: it.delay) }
        if (d != null) savePrefs()
    }

    /** desktop's other views ("other" of the view switch) on the lighttable's photos: [rows] as shown, the selection, the photo tapped */
    fun other(v: app.dtandroid.darkroom.ui.OtherView, rows: List<LibraryImage>, selection: Set<String>, tapped: String?) {
        when (v) {
            app.dtandroid.darkroom.ui.OtherView.MAP -> openMap(true)
            app.dtandroid.darkroom.ui.OtherView.PRINT -> openPrint(
                rows.filter { it.key in selection }.ifEmpty { listOfNotNull(rows.firstOrNull { it.key == tapped } ?: rows.firstOrNull()) })
            app.dtandroid.darkroom.ui.OtherView.SLIDESHOW ->
                Slideshow.start(rows.map { it.key }, selection, tapped, _state.value.delay)?.let { startSlideshow(it) }
        }
    }

    fun openMap(on: Boolean) = _state.update { it.copy(map = on, mapMessage = null) }

    fun openPrint(list: List<LibraryImage>) = _state.update { it.copy(print = list.map { r -> r.key }.takeIf { k -> k.isNotEmpty() }, printStatus = null) }

    fun closePrint() = _state.update { it.copy(print = null, printStatus = null) }

    /** system back: the topmost X9 view closes; false when none is open */
    fun back(): Boolean {
        val s = _state.value
        when {
            s.slideshow != null -> slideshow(null)
            s.print != null -> if (!s.printing) closePrint()
            s.map -> openMap(false)
            else -> return false
        }
        return true
    }

    val anyOpen: Boolean get() = _state.value.let { it.slideshow != null || it.print != null || it.map }

    fun mapSettings(m: MapSettings) { _state.update { it.copy(mapSettings = m.clamped()) }; savePrefs() }

    fun mapCamera(c: MapCamera) = _state.update { it.copy(mapCamera = c) }

    fun printSettings(p: PrintSettings) { _state.update { it.copy(printSettings = p) }; savePrefs() }

    fun zone(z: String) { _state.update { it.copy(geo = it.geo.copy(zone = z)) }; savePrefs() }

    fun printStatus(text: String?, busy: Boolean) = _state.update { it.copy(printStatus = text, printing = busy) }

    // ------------------------------------------------------------------ geotagging

    /** a GPX file read by the activity: its track, or a note when it has none */
    fun gpx(name: String, text: String?) {
        val g = text?.let { Gpx.parse(it) }
        if (g == null || g.points.isEmpty()) {
            AppLibrary.note(AppText.get(R.string.x9h_gpx_unreadable, name))
            return
        }
        _state.update { it.copy(geo = it.geo.copy(gpx = g, gpxName = name)) }
    }

    fun closeGpx() = _state.update { it.copy(geo = it.geo.copy(gpx = null, gpxName = null)) }

    fun copyGeo(r: LibraryImage) {
        val la = r.latitude ?: return
        val lo = r.longitude ?: return
        _state.update { it.copy(geo = it.geo.copy(clipboard = Geo(la, lo))) }
    }

    private fun geoJson(g: Geo?) = if (g == null) JsonNull else buildJsonObject {
        put("latitude", g.latitude); put("longitude", g.longitude)
        val ele = g.elevation
        if (ele != null) put("elevation", ele) else put("elevation", JsonNull)
    }

    /** the photo's capture date/time as darktable holds it (its sidecar's), else the library's */
    private suspend fun dateOf(e: DarktableEngine, r: LibraryImage): String? =
        runCatching { e.metadataGet(r.path, r.xmpPath)["datetime"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: r.dateTaken

    private fun run(f: suspend () -> String?) = AppEngine.scope.launch { f()?.let { AppLibrary.note(it) } }

    /** desktop's map drag and drop, "paste" of a location, "remove" (null) */
    fun setGeo(list: List<LibraryImage>, g: Geo?) = run {
        AppLibrary.metadataEach(list) { _, _ -> buildJsonObject { put("geo", geoJson(g)) } }
    }

    /** desktop's "apply geo-location" / "apply offset and geo-location" of a GPX file */
    fun applyGpx(matches: List<Pair<LibraryImage, Geo>>, offset: Duration) = run {
        val byKey = matches.associate { it.first.key to it.second }
        AppLibrary.metadataEach(matches.map { it.first }) { e, r ->
            buildJsonObject {
                put("geo", geoJson(byKey[r.key]))
                if (!offset.isZero) GeoTime.shifted(dateOf(e, r), offset)?.let { put("datetime", it) }
            }
        }
    }

    /** desktop's "apply offset": each photo's date/time moves by [offset] (photos without one are left) */
    fun applyOffset(list: List<LibraryImage>, offset: Duration) = run {
        AppLibrary.metadataEach(list) { e, r -> GeoTime.shifted(dateOf(e, r), offset)?.let { d -> buildJsonObject { put("datetime", d) } } }
    }

    /** desktop's "apply date/time": one date/time for every photo */
    fun applyDatetime(list: List<LibraryImage>, datetime: String) = run {
        AppLibrary.metadataEach(list) { _, _ -> buildJsonObject { put("datetime", datetime) } }
    }

    // ------------------------------------------------------------------ preferences

    private fun loadPrefs() {
        val o = runCatching { index.setting(PREFS)?.let { Json.parseToJsonElement(it) as? JsonObject } }.getOrNull() ?: return
        fun i(k: String) = (o[k] as? JsonPrimitive)?.intOrNull
        fun d(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull
        fun b(k: String) = (o[k] as? JsonPrimitive)?.booleanOrNull
        fun s(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val m = MapSettings()
        val p = PrintSettings()
        _state.update { st ->
            st.copy(
                delay = Slideshow.clampDelay(i("slideshow_delay") ?: st.delay),
                mapSettings = MapSettings(
                    showOsd = b("map_osd") ?: m.showOsd, filteredImages = b("map_filtered") ?: m.filteredImages,
                    maxImages = i("map_max") ?: m.maxImages, groupFactor = i("map_factor") ?: m.groupFactor,
                    minPerGroup = i("map_min") ?: m.minPerGroup, thumbs = MapThumbs.of(s("map_thumbs")),
                ).clamped(),
                geo = st.geo.copy(zone = s("tz") ?: st.geo.zone),
                printSettings = PrintSettings(
                    paper = s("paper") ?: p.paper, landscape = b("landscape") ?: p.landscape, unit = PrintUnit.of(s("unit")),
                    top = d("top") ?: p.top, bottom = d("bottom") ?: p.bottom, left = d("left") ?: p.left, right = d("right") ?: p.right,
                    lockMargins = b("lock") ?: p.lockMargins, align = i("align") ?: p.align, fill = b("fill") ?: p.fill,
                    profile = s("profile") ?: p.profile, intent = s("intent") ?: p.intent, style = s("style"),
                    styleAppend = b("style_append") ?: p.styleAppend, dpi = i("dpi") ?: p.dpi,
                ),
            )
        }
    }

    private fun savePrefs() {
        val st = _state.value
        val m = st.mapSettings
        val p = st.printSettings
        val o = buildJsonObject {
            put("slideshow_delay", st.delay)
            put("map_osd", m.showOsd); put("map_filtered", m.filteredImages); put("map_max", m.maxImages)
            put("map_factor", m.groupFactor); put("map_min", m.minPerGroup); put("map_thumbs", m.thumbs.key)
            put("tz", st.geo.zone)
            put("paper", p.paper); put("landscape", p.landscape); put("unit", p.unit.key)
            put("top", p.top); put("bottom", p.bottom); put("left", p.left); put("right", p.right)
            put("lock", p.lockMargins); put("align", p.align); put("fill", p.fill)
            put("profile", p.profile); put("intent", p.intent); p.style?.let { put("style", it) }
            put("style_append", p.styleAppend); put("dpi", p.dpi)
        }
        AppEngine.scope.launch(Dispatchers.IO) { runCatching { index.setSetting(PREFS, o.toString()) } }
    }

    private const val PREFS = "x9.prefs"

    /** the GPX text read on the IO dispatcher (files up to [MAX_GPX_BYTES]) */
    suspend fun readText(read: () -> ByteArray?): String? = withContext(Dispatchers.IO) { runCatching { read()?.decodeToString() }.getOrNull() }

    const val MAX_GPX_BYTES = 64 * 1024 * 1024
}
