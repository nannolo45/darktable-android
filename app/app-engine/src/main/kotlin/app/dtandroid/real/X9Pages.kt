// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.dtandroid.darkroom.MapCamera
import app.dtandroid.darkroom.MapProjection
import app.dtandroid.darkroom.ScreenPoint
import app.dtandroid.darkroom.ui.LtPreview
import app.dtandroid.darkroom.ui.MapActions
import app.dtandroid.darkroom.ui.MapHandle
import app.dtandroid.darkroom.ui.MapScreen
import app.dtandroid.darkroom.ui.MapTiles
import app.dtandroid.darkroom.ui.MapUi
import app.dtandroid.darkroom.ui.PrintActions
import app.dtandroid.darkroom.ui.PrintScreen
import app.dtandroid.darkroom.ui.PrintUi
import app.dtandroid.darkroom.ui.SlideshowScreen
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.Geo
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.lighttableRows
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import java.io.File

/**
 * Brief X9: the slideshow, the map and the print screen over the lighttable (print also over the darkroom), on the
 * library index; writes go through [X9Host].
 */
@Composable
fun X9HostPages(vm: AppViewModel, screen: Screen, onPrint: (List<LibraryImage>, app.dtandroid.darkroom.PrintSettings) -> Unit) {
    val x9 by X9Host.state.collectAsState()
    val lib by AppLibrary.state.collectAsState()
    val host = AppHost.lighttable
    val st by host.state.collectAsState()
    val all = lib.images
    val byKey = remember(all) { all.associateBy { it.key } }
    val rows = remember(all, st.collection, st.filters, st.sort) { lighttableRows(all, st.collection, st.filters, st.sort) }
    if (x9.map && screen == Screen.GRID) Box(Modifier.fillMaxSize()) {
        val geo = remember(all, rows, x9.mapSettings.filteredImages) {
            (if (x9.mapSettings.filteredImages) rows else all.filter { it.version == 0 }).filter { it.latitude != null && it.longitude != null }
        }
        val ctx = LocalContext.current
        MapScreen(
            MapUi(photos = geo, filmstrip = rows, selection = st.selection.filter { k -> rows.any { it.key == k } }.toSet(),
                settings = x9.mapSettings, camera = x9.mapCamera, message = x9.mapMessage),
            MapActions(
                onLighttable = { X9Host.openMap(false) },
                onDarkroom = { X9Host.openMap(false); vm.openLastLibraryPhoto() },
                onOther = { v -> X9Host.other(v, rows, st.selection, st.tapped) },
                onSettings = { X9Host.mapSettings(it) },
                onCamera = { X9Host.mapCamera(it) },
                onSelect = { s -> host.update(store = false) { it.copy(selection = s, multi = s.size > 1) } },
                onPreview = { keys ->
                    X9Host.openMap(false)
                    host.update(store = false) { it.copy(preview = LtPreview(keys, 0)) }
                },
                onSetLocation = { keys, la, lo -> X9Host.setGeo(all.filter { it.key in keys }, Geo(la, lo)) },
                onAttribution = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OSM_COPYRIGHT)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
            ),
            tiles = { t, m -> OsmTiles(t, m) },
            thumbnail = { r, m -> LibraryThumb(r, m) },
        )
    }
    val print = x9.print
    if (print != null && (screen == Screen.GRID || screen == Screen.DARKROOM)) {
        val photos = print.mapNotNull { byKey[it] }
        val sp by vm.controller.stylesPresets.state.collectAsState()
        PrintScreen(PrintUi(photos, x9.printSettings, sp.styles.orEmpty().map { it.name }, x9.printStatus, x9.printing),
            PrintActions(onClose = { X9Host.closePrint() }, onSettings = { X9Host.printSettings(it) }, onPrint = { onPrint(photos, x9.printSettings) }),
            thumbnail = { r, m -> LibraryThumb(r, m) })
    }
    val show = x9.slideshow
    if (show != null && screen == Screen.GRID) Box(Modifier.fillMaxSize()) {
        SlideshowScreen(show, byKey, picture = { r, m -> FullPicture(r, m) }, onChange = { X9Host.slideshow(it) }, onClose = { X9Host.slideshow(null) })
    }
}

private const val OSM_COPYRIGHT = "https://www.openstreetmap.org/copyright"

/** a photo's thumbnail (the lighttable's cache), fitted and centred */
@Composable
fun LibraryThumb(r: LibraryImage, m: Modifier) {
    var bmp by remember(r.key, r.xmpMtime) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.key, r.xmpMtime) { bmp = AppLibrary.thumbnailResult(r).bitmap }
    bmp?.let { Image(it.asImageBitmap(), r.fileName, m, alignment = Alignment.Center, contentScale = ContentScale.Crop) }
}

/**
 * OpenStreetMap's standard tiles through osmdroid (Apache-2.0): as OpenStreetMap's tile usage policy asks, the requests
 * carry the app's own User-Agent (its name and version, nothing about the user), tiles are kept in the app's cache and
 * downloaded by two threads at most; the attribution is drawn by the map screen at all times.
 */
@Composable
fun OsmTiles(t: MapTiles, modifier: Modifier) {
    val ctx = LocalContext.current
    val lifecycle = (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle
    val tiles by rememberUpdatedState(t)
    val map = remember {
        configureOsm(ctx)
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setTilesScaledToDpi(true)
            setMinZoomLevel(MapCamera.MIN_ZOOM)
            setMaxZoomLevel(MapCamera.MAX_ZOOM)
            setHorizontalMapRepetitionEnabled(true)
            setVerticalMapRepetitionEnabled(false)
            controller.setZoom(t.start.zoom)
            controller.setCenter(GeoPoint(t.start.latitude, t.start.longitude))
        }
    }
    fun report() {
        if (map.width == 0 || map.height == 0) return
        val c = map.mapCenter
        tiles.onView(MapCamera(c.latitude, c.longitude, map.zoomLevelDouble), OsmProjection(map.projection, map.width.toDouble(), map.height.toDouble()))
    }
    DisposableEffect(map) {
        map.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean { p?.let { tiles.onLongPress(it.latitude, it.longitude) }; return p != null }
        }))
        map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean { report(); return false }
            override fun onZoom(event: ZoomEvent?): Boolean { report(); return false }
        })
        map.addOnFirstLayoutListener { _, _, _, _, _ -> report() }
        tiles.onHandle(object : MapHandle {
            override fun zoomBy(delta: Double) { map.controller.setZoom((map.zoomLevelDouble + delta).coerceIn(MapCamera.MIN_ZOOM, MapCamera.MAX_ZOOM)); report() }
            override fun moveTo(camera: MapCamera) {
                map.controller.setZoom(camera.zoom)
                map.controller.setCenter(GeoPoint(camera.latitude, camera.longitude))
                report()
            }
        })
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle?.addObserver(obs)
        map.onResume()
        onDispose {
            lifecycle?.removeObserver(obs)
            map.onPause()
            map.onDetach()
        }
    }
    AndroidView(factory = { map }, modifier = modifier)
}

/** osmdroid's projection of one moment of the view (it is replaced by a new one when the map moves) */
private class OsmProjection(private val p: org.osmdroid.views.Projection, val w: Double, val h: Double) : MapProjection {
    override fun toScreen(latitude: Double, longitude: Double): ScreenPoint {
        val pt = p.toPixels(GeoPoint(latitude, longitude), null)
        return ScreenPoint(pt.x.toDouble(), pt.y.toDouble())
    }

    override fun toGeo(x: Double, y: Double): Pair<Double, Double> {
        val g = p.fromPixels(x.toInt(), y.toInt())
        return g.latitude to g.longitude
    }
}

private var osmConfigured = false

private fun configureOsm(ctx: Context) {
    if (osmConfigured) return
    osmConfigured = true
    val c = Configuration.getInstance()
    val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
    // OpenStreetMap's tile usage policy: an identifying User-Agent (the app, not the user), no bulk downloads, a cache
    c.userAgentValue = "dt-android/$version (${ctx.packageName})"
    val base = File(ctx.cacheDir, "osmdroid")
    c.osmdroidBasePath = base
    c.osmdroidTileCache = File(base, "tiles")
    c.tileDownloadThreads = 2.toShort()
    c.tileFileSystemThreads = 2.toShort()
    c.tileFileSystemCacheMaxBytes = OSM_CACHE_BYTES
    c.tileFileSystemCacheTrimBytes = OSM_CACHE_BYTES * 3 / 4
}

private const val OSM_CACHE_BYTES = 200L * 1024 * 1024
