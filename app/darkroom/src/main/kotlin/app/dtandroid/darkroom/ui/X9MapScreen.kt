// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import app.dtandroid.darkroom.GeoPhoto
import app.dtandroid.darkroom.MapCamera
import app.dtandroid.darkroom.MapGroup
import app.dtandroid.darkroom.MapGroups
import app.dtandroid.darkroom.MapProjection
import app.dtandroid.darkroom.MapSettings
import app.dtandroid.darkroom.MapThumbs
import app.dtandroid.darkroom.MercatorProjection
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.library.LibraryImage
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlin.math.roundToInt

/** Brief X9: what the map view shows. [photos]: the geotagged photos drawn; [filmstrip]: the lighttable's photos (drag one onto the map). */
data class MapUi(
    val photos: List<LibraryImage> = emptyList(),
    val filmstrip: List<LibraryImage> = emptyList(),
    val selection: Set<String> = emptySet(),
    val settings: MapSettings = MapSettings(),
    /** where the map looked last; null: framed on the photos */
    val camera: MapCamera? = null,
    val message: String? = null,
)

/** Brief X9: what the map's controls do; the app fills them. */
class MapActions(
    val onLighttable: () -> Unit = {},
    val onDarkroom: () -> Unit = {},
    /** desktop's other views from the map's view switch: print, slideshow (map: stays) */
    val onOther: (OtherView) -> Unit = {},
    val onSettings: (MapSettings) -> Unit = {},
    val onCamera: (MapCamera) -> Unit = {},
    val onSelect: (Set<String>) -> Unit = {},
    /** the full-screen preview over these photos, opened on the first */
    val onPreview: (List<String>) -> Unit = {},
    /** desktop's drag and drop from the filmstrip: these photos get this place */
    val onSetLocation: (Set<String>, Double, Double) -> Unit = { _, _, _ -> },
    /** the attribution's link (OpenStreetMap's copyright page) */
    val onAttribution: () -> Unit = {},
)

/** The tile view's handle: the map's own zoom and moves (the OSD buttons, a tap on a group). */
interface MapHandle {
    fun zoomBy(delta: Double)
    fun moveTo(camera: MapCamera)
}

/**
 * What the map screen gives the tile view: where to start, and what to call when the view moves ([onView]: the camera and
 * the view's projection, so markers sit on its tiles), on a long press (a place) and once it has a [MapHandle].
 */
class MapTiles(
    val start: MapCamera,
    val onView: (MapCamera, MapProjection) -> Unit,
    val onLongPress: (Double, Double) -> Unit,
    val onHandle: (MapHandle) -> Unit,
)

/** The text OpenStreetMap's tile usage policy asks for, on the map at all times. */
const val OSM_ATTRIBUTION = "© OpenStreetMap contributors"

/**
 * Brief X9: desktop's map view (views/map.c) on the phone: the header's view switch with "map", the map with the photos as
 * thumbnails (or counts) grouped when close (count badge), the OSD (zoom, show all), the attribution, and the lighttable's
 * photos as a filmstrip below. A tap on a marker opens the preview (a group in different places zooms in first); a long
 * press on a marker selects its photos; a long press on the map, or a photo dragged from the filmstrip onto it, sets the
 * location of the selected photos (desktop: drag and drop). [tiles] is the tile view (OpenStreetMap in the app; a plain
 * Mercator stand-in by default and in tests); [thumbnail] draws a photo.
 */
@Composable
fun MapScreen(
    ui: MapUi,
    a: MapActions,
    modifier: Modifier = Modifier,
    tiles: @Composable (MapTiles, Modifier) -> Unit = { t, m -> PlainMapTiles(t, m) },
    thumbnail: @Composable (LibraryImage, Modifier) -> Unit = { _, _ -> },
    /** tests: open on the settings sheet */
    settingsOpen: Boolean = false,
) {
    ProvideAppText()
    val c = DtTheme.colors
    val density = LocalDensity.current
    var settings by remember { mutableStateOf(settingsOpen) }
    var others by remember { mutableStateOf(false) }
    var placeAt by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var view by remember { mutableStateOf<Pair<MapCamera, MapProjection>?>(null) }
    var handle by remember { mutableStateOf<MapHandle?>(null) }
    var mapBounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    var ghost by remember { mutableStateOf<Pair<LibraryImage, Offset>?>(null) }
    val byKey = remember(ui.photos, ui.filmstrip) { (ui.filmstrip + ui.photos).associateBy { it.key } }
    val geo = remember(ui.photos) { ui.photos.mapNotNull { p -> if (p.latitude != null && p.longitude != null) GeoPhoto(p.key, p.latitude!!, p.longitude!!) else null } }
    val markerPx = with(density) { DtTheme.sizes.listThumb.toPx() }
    Box(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.lighttableHeader).padding(horizontal = DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically) {
                DtViewSwitch(darkroom = false, onLighttable = a.onLighttable, onDarkroom = a.onDarkroom, Modifier.weight(1f),
                    other = Dt10n.tr("map"), onOther = { others = true })
                DtIconButton(DtIcon.Settings, Dt10n.tr("map settings"), c.text, { settings = true })
            }
            Divider()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { mapBounds = it.boundsInRoot() }) {
                val w = constraints.maxWidth.toDouble()
                val h = constraints.maxHeight.toDouble()
                val start = remember(w > 0) {
                    ui.camera ?: MercatorProjection.fit(geo.map { it.latitude to it.longitude }, w, h, MercatorProjection.TILE_PX * density.density, markerPx.toDouble())
                }
                val onCam by rememberUpdatedState(a.onCamera)
                tiles(MapTiles(start, onView = { cam, p -> view = cam to p; onCam(cam) },
                    onLongPress = { la, lo -> placeAt = la to lo }, onHandle = { handle = it }), Modifier.fillMaxSize())
                val proj = view?.second
                if (proj != null) {
                    val s = ui.settings.clamped()
                    val groups = remember(geo, proj, s, w, h) {
                        MapGroups.group(geo, proj, w, h, MapGroups.epsilonPx(markerPx.toDouble(), s.groupFactor), s.minPerGroup, s.maxImages, markerPx.toDouble())
                    }
                    for (g in groups) Marker(g, proj, markerPx, ui, s.thumbs, byKey, thumbnail,
                        onTap = {
                            val cam = view?.first
                            if (g.count == 1 || g.sameLocation || cam == null || cam.zoom >= MapCamera.MAX_ZOOM - 1) a.onPreview(g.keys)
                            else handle?.moveTo(MapCamera(g.latitude, g.longitude, (cam.zoom + 2).coerceAtMost(MapCamera.MAX_ZOOM)))
                        },
                        onLong = { a.onSelect(if (g.keys.all { it in ui.selection }) ui.selection - g.keys.toSet() else ui.selection + g.keys) })
                }
                if (ui.settings.showOsd) Column(Modifier.align(Alignment.TopEnd).padding(DtTheme.space.s2)
                    .clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.thumbOverlay)) {
                    DtIconButton(DtIcon.Add, "zoom in", c.textStrong, { handle?.zoomBy(1.0) })
                    DtIconButton(DtIcon.Remove, "zoom out", c.textStrong, { handle?.zoomBy(-1.0) })
                    DtIconButton(DtIcon.FitBoth, "show all photos", c.textStrong, {
                        handle?.moveTo(MercatorProjection.fit(geo.map { it.latitude to it.longitude }, w, h, MercatorProjection.TILE_PX * density.density, markerPx.toDouble()))
                    }, enabled = geo.isNotEmpty())
                }
                DtText(OSM_ATTRIBUTION, DtTheme.type.small, c.textStrong, Modifier.align(Alignment.BottomEnd).background(c.thumbOverlay)
                    .clickable(role = Role.Button, onClick = a.onAttribution).padding(horizontal = DtTheme.space.s1, vertical = DtTheme.space.hair)
                    .semantics { contentDescription = "map attribution" })
                if (geo.isEmpty()) DtText(stringResource(R.string.x9_map_none), DtTheme.type.label, c.textStrong,
                    Modifier.align(Alignment.TopCenter).padding(top = DtTheme.space.s2).background(c.thumbOverlay).padding(DtTheme.space.s2), maxLines = 3)
            }
            Divider()
            Filmstrip(ui, a, thumbnail, onGhost = { ghost = it }, onDrop = { r, at ->
                ghost = null
                val p = view?.second
                if (p != null && mapBounds.contains(at)) {
                    val (la, lo) = p.toGeo((at.x - mapBounds.left).toDouble(), (at.y - mapBounds.top).toDouble())
                    a.onSetLocation(if (r.key in ui.selection) ui.selection else setOf(r.key), la, lo)
                }
            })
            DtText(ui.message ?: stringResource(R.string.x9_map_hint), DtTheme.type.small, c.textMuted,
                Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1).semantics { contentDescription = "map hint" }, maxLines = 2)
        }
        ghost?.let { (r, at) ->
            val half = markerPx / 2
            Box(Modifier.offset { IntOffset((at.x - half).roundToInt(), (at.y - half - markerPx).roundToInt()) }.size(DtTheme.sizes.listThumb)
                .border(DtTheme.sizes.tabIndicator, c.accent).semantics { contentDescription = "dragged photo" }) { thumbnail(r, Modifier.fillMaxSize()) }
        }
        placeAt?.let { (la, lo) ->
            val n = ui.selection.size
            Sheet(stringResource(R.string.x9_set_location), { placeAt = null }, DtTheme.sizes.formMaxWidth) {
                DtText(formatGeo(app.dtandroid.library.Geo(la, lo)), DtTheme.type.label, c.textStrong)
                if (n == 0) DtNote(stringResource(R.string.x9_set_location_none))
                SheetItem(stringResource(R.string.x9_set_location_n, n), n > 0) { a.onSetLocation(ui.selection, la, lo); placeAt = null }
            }
        }
        if (settings) MapSettingsSheet(ui.settings, a.onSettings) { settings = false }
        if (others) OtherViewsSheet({ it != OtherView.MAP && ui.filmstrip.isNotEmpty() }, a.onOther) { others = false }
    }
}

/** one marker on the map: a thumbnail (or the count, or a pin) with the group's count, at its place */
@Composable
private fun Marker(g: MapGroup, proj: MapProjection, markerPx: Float, ui: MapUi, thumbs: MapThumbs, byKey: Map<String, LibraryImage>,
                   thumbnail: @Composable (LibraryImage, Modifier) -> Unit, onTap: () -> Unit, onLong: () -> Unit) {
    val c = DtTheme.colors
    val s = proj.toScreen(g.latitude, g.longitude)
    val selected = g.keys.any { it in ui.selection }
    val half = markerPx / 2
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLong)
    val first = byKey[g.keys.first()]
    Box(Modifier.offset { IntOffset((s.x - half).roundToInt(), (s.y - half).roundToInt()) }.size(DtTheme.sizes.listThumb)
        .pointerInput(g.keys) { detectTapGestures(onTap = { tap() }, onLongPress = { long() }) }
        .semantics { contentDescription = "map marker ${g.count}" + (first?.let { " ${it.fileName}" } ?: "") }) {
        when (thumbs) {
            MapThumbs.THUMBNAIL -> Box(Modifier.fillMaxSize().background(c.thumbCell)
                .border(DtTheme.sizes.tabIndicator, if (selected) c.accent else c.textBright)) {
                first?.let { thumbnail(it, Modifier.fillMaxSize()) }
            }
            MapThumbs.COUNT -> Box(Modifier.align(Alignment.Center).size(DtTheme.sizes.button).clip(CircleShape).background(c.thumbOverlay)
                .border(DtTheme.sizes.tabIndicator, if (selected) c.accent else c.textBright, CircleShape), contentAlignment = Alignment.Center) {
                DtText("${g.count}", DtTheme.type.label, c.textBright)
            }
            MapThumbs.NONE -> DtIconImage(DtIcon.MapPin, null, if (selected) c.accent else c.textBright, DtTheme.sizes.iconLarge, Modifier.align(Alignment.Center))
        }
        if (g.count > 1 && thumbs != MapThumbs.COUNT) DtText("${g.count}", DtTheme.type.small, c.textBright,
            Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).background(c.thumbOverlay)
                .padding(horizontal = DtTheme.space.s1).semantics { contentDescription = "group count ${g.count}" })
    }
}

/** the lighttable's photos below the map: a tap selects, a long press drags the photo (and the selection with it) onto the map */
@Composable
private fun Filmstrip(ui: MapUi, a: MapActions, thumbnail: @Composable (LibraryImage, Modifier) -> Unit,
                      onGhost: (Pair<LibraryImage, Offset>?) -> Unit, onDrop: (LibraryImage, Offset) -> Unit) {
    val c = DtTheme.colors
    LazyRow(Modifier.fillMaxWidth().height(DtTheme.sizes.filmstripPhone).background(c.filmstrip).semantics { contentDescription = "map filmstrip" },
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        items(ui.filmstrip, key = { it.key }) { r ->
            var origin by remember { mutableStateOf(Offset.Zero) }
            var at by remember { mutableStateOf(Offset.Zero) }
            val sel = r.key in ui.selection
            val selNow by rememberUpdatedState(ui.selection)
            Box(Modifier.size(DtTheme.sizes.filmstripPhone).padding(DtTheme.space.hair)
                .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
                .then(if (sel) Modifier.border(DtTheme.sizes.tabIndicator, c.accent) else Modifier)
                .pointerInput(r.key) {
                    detectTapGestures(onTap = { a.onSelect(if (r.key in selNow) selNow - r.key else selNow + r.key) })
                }
                .pointerInput(r.key) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { p -> at = origin + p; onGhost(r to at) },
                        onDrag = { ch, d -> ch.consume(); at += d; onGhost(r to at) },
                        onDragEnd = { onDrop(r, at) },
                        onDragCancel = { onGhost(null) },
                    )
                }
                .semantics { contentDescription = "filmstrip ${r.fileName}" + if (sel) " selected" else "" }) {
                thumbnail(r, Modifier.fillMaxSize())
                if (r.latitude != null) DtIconImage(DtIcon.MapPin, null, c.textBright, DtTheme.sizes.badgeIcon, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

/**
 * The tile view used by tests and the interface preview: a plain ground (no network), web Mercator at 256 px tiles scaled
 * to the screen's density, moved by a drag, zoomed by [MapHandle]; a long press reports its place.
 */
@Composable
fun PlainMapTiles(t: MapTiles, modifier: Modifier) {
    val c = DtTheme.colors
    val density = LocalDensity.current.density
    var cam by remember { mutableStateOf(t.start) }
    var size by remember { mutableStateOf(0.0 to 0.0) }
    val proj = MercatorProjection(cam, size.first, size.second, MercatorProjection.TILE_PX * density)
    LaunchedEffect(cam, size) { if (size.first > 0) t.onView(cam, proj) }
    LaunchedEffect(Unit) {
        t.onHandle(object : MapHandle {
            override fun zoomBy(delta: Double) { cam = cam.copy(zoom = (cam.zoom + delta).coerceIn(MapCamera.MIN_ZOOM, MapCamera.MAX_ZOOM)) }
            override fun moveTo(camera: MapCamera) { cam = camera }
        })
    }
    val now by rememberUpdatedState(proj)
    Box(modifier.background(c.surround)
        .onGloballyPositioned { size = it.size.width.toDouble() to it.size.height.toDouble() }
        .pointerInput(Unit) { detectTapGestures(onLongPress = { p -> val (la, lo) = now.toGeo(p.x.toDouble(), p.y.toDouble()); t.onLongPress(la, lo) }) }
        .pointerInput(Unit) {
            detectDragGestures { ch, d ->
                ch.consume()
                val (la, lo) = now.toGeo(now.width / 2 - d.x, now.height / 2 - d.y)
                cam = cam.copy(latitude = la, longitude = lo)
            }
        }
        .semantics { contentDescription = "map tiles" })
}

/** Brief X9: desktop's map settings module as a sheet. */
@Composable
fun BoxScope.MapSettingsSheet(s: MapSettings, onChange: (MapSettings) -> Unit, close: () -> Unit) {
    val c = DtTheme.colors
    Sheet(Dt10n.tr("map settings"), close, DtTheme.sizes.formMaxWidth) {
        PanelChoice(Dt10n.tr("map source"), "OpenStreetMap", enabled = false, description = "map source") { }
        PanelToggle(Dt10n.tr("show OSD"), s.showOsd) { onChange(s.copy(showOsd = !s.showOsd)) }
        PanelToggle(Dt10n.tr("filtered images"), s.filteredImages) { onChange(s.copy(filteredImages = !s.filteredImages)) }
        Stepper(Dt10n.tr("max images"), s.maxImages, "max images") { onChange(s.copy(maxImages = maxStep(s.maxImages, it)).clamped()) }
        Stepper(Dt10n.tr("group size factor"), s.groupFactor, "group size factor") { onChange(s.copy(groupFactor = s.groupFactor + 5 * it).clamped()) }
        Stepper(Dt10n.tr("min images per group"), s.minPerGroup, "min images per group") { onChange(s.copy(minPerGroup = s.minPerGroup + it).clamped()) }
        SheetSection(Dt10n.tr("thumbnail display"))
        for (t in MapThumbs.entries) SheetItem(if (t == MapThumbs.THUMBNAIL) stringResource(R.string.x9_map_thumbnail) else Dt10n.tr(t.label), true, selected = s.thumbs == t) { onChange(s.copy(thumbs = t)) }
        DtNote(stringResource(R.string.x9_map_note))
    }
}

/** desktop's spin for max images in useful steps: 10, 50, 100, 200, 500, 1000, 2000, 5000 */
internal fun maxStep(v: Int, dir: Int): Int {
    val steps = listOf(10, 50, 100, 200, 500, 1000, 2000, 5000)
    return if (dir > 0) steps.firstOrNull { it > v } ?: 5000 else steps.lastOrNull { it < v } ?: 1
}

@Composable
private fun Stepper(label: String, value: Int, description: String, onStep: (Int) -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).semantics(mergeDescendants = false) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically) {
        DtText(label, DtTheme.type.label, c.text, Modifier.weight(1f))
        DtIconButton(DtIcon.Remove, "less $description", c.textStrong, { onStep(-1) })
        DtText("$value", DtTheme.type.label, c.textStrong, Modifier.padding(horizontal = DtTheme.space.s2).semantics { contentDescription = "$description value" })
        DtIconButton(DtIcon.Add, "more $description", c.textStrong, { onStep(1) })
    }
}
