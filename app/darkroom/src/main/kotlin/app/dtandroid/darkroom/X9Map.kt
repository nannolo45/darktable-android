// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Brief X9: desktop's map view (src/views/map.c) without its drawing: the map settings module's preferences
 * (libs/map_settings.c, plugins/map/...), the web Mercator projection of the slippy map, and the grouping of photos close
 * on the screen into one marker with a count (map.c `_dbscan` and its epsilon). Pure functions, unit-tested.
 */

/** Desktop's "thumbnail display" (plugins/map/images_thumbnail): thumbnails, the count of the group only, nothing. */
enum class MapThumbs(val key: String, val label: String) {
    THUMBNAIL("thumbnail", "thumbnail"), COUNT("count", "count"), NONE("none", "none");

    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: THUMBNAIL }
}

/**
 * The map settings module (desktop's defaults from darktableconfig.xml): show OSD (the map's controls), filtered images
 * (draw only the lighttable's photos; off: every geotagged photo of the library, as desktop draws every image in view),
 * max images, group size factor, min images per group, thumbnail display. The map source is OpenStreetMap only (the other
 * sources of desktop need keys or have other usage terms).
 */
data class MapSettings(
    val showOsd: Boolean = true,
    val filteredImages: Boolean = false,
    val maxImages: Int = 100,
    val groupFactor: Int = 25,
    val minPerGroup: Int = 1,
    val thumbs: MapThumbs = MapThumbs.THUMBNAIL,
) {
    fun clamped() = copy(maxImages = maxImages.coerceIn(1, MAX_IMAGES), groupFactor = groupFactor.coerceIn(10, 100),
        minPerGroup = minPerGroup.coerceIn(1, 100))

    companion object {
        const val MAX_IMAGES = 5000
        /** desktop's thumb_size (map.c): the marker group's epsilon is a share of it */
        const val DESKTOP_THUMB_PX = 128
    }
}

/** Where the map looks: centre in degrees and the slippy map's zoom (0 = the world on one tile). */
data class MapCamera(val latitude: Double = 0.0, val longitude: Double = 0.0, val zoom: Double = 2.0) {
    companion object {
        const val MIN_ZOOM = 2.0
        const val MAX_ZOOM = 19.0
    }
}

/** A point on the screen, in pixels from the map's top left corner. */
data class ScreenPoint(val x: Double, val y: Double)

/** The map's projection between degrees and the screen (the tile view's own, so the markers sit where its tiles put places). */
interface MapProjection {
    fun toScreen(latitude: Double, longitude: Double): ScreenPoint
    fun toGeo(x: Double, y: Double): Pair<Double, Double>
}

/** The web Mercator projection of OpenStreetMap's tiles: [tilePx] pixels per tile, [camera] at the centre of a [width] x [height] view. */
class MercatorProjection(val camera: MapCamera, val width: Double, val height: Double, val tilePx: Double = 256.0) : MapProjection {
    private val world = tilePx * Math.pow(2.0, camera.zoom)
    private val cx = worldX(camera.longitude)
    private val cy = worldY(camera.latitude)

    private fun worldX(lon: Double) = (lon + 180.0) / 360.0 * world
    private fun worldY(lat: Double): Double {
        val l = lat.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180.0
        return (1.0 - ln(tan(l) + 1.0 / kotlin.math.cos(l)) / PI) / 2.0 * world
    }

    override fun toScreen(latitude: Double, longitude: Double): ScreenPoint {
        var dx = worldX(longitude) - cx
        // the nearest copy of the world (the map wraps sideways)
        if (dx > world / 2) dx -= world else if (dx < -world / 2) dx += world
        return ScreenPoint(width / 2 + dx, height / 2 + worldY(latitude) - cy)
    }

    override fun toGeo(x: Double, y: Double): Pair<Double, Double> {
        val wx = cx + x - width / 2
        val wy = cy + y - height / 2
        var lon = wx / world * 360.0 - 180.0
        while (lon < -180) lon += 360.0
        while (lon > 180) lon -= 360.0
        val n = PI - 2.0 * PI * wy / world
        val lat = 180.0 / PI * atan(0.5 * (exp(n) - exp(-n)))
        return lat to lon
    }

    companion object {
        const val MAX_LAT = 85.05112878
        /** web map tiles are 256 px squares (OpenStreetMap's slippy map), scaled by the screen's density on the phone */
        const val TILE_PX = 256.0

        /** the camera that shows every point of [points] (lat, lon) in a [width] x [height] view, [marginPx] kept free at the edges */
        fun fit(points: List<Pair<Double, Double>>, width: Double, height: Double, tilePx: Double = 256.0, marginPx: Double = 48.0): MapCamera {
            if (points.isEmpty()) return MapCamera()
            val lats = points.map { it.first.coerceIn(-MAX_LAT, MAX_LAT) }
            val lons = points.map { it.second }
            val unit = MercatorProjection(MapCamera(0.0, 0.0, 0.0), tilePx, tilePx, tilePx)
            val a = unit.toScreen(lats.max(), lons.min())
            val b = unit.toScreen(lats.min(), lons.max())
            val spanX = max(b.x - a.x, 1e-9)
            val spanY = max(b.y - a.y, 1e-9)
            val zx = log2(max(width - 2 * marginPx, 1.0) / spanX)
            val zy = log2(max(height - 2 * marginPx, 1.0) / spanY)
            val z = min(min(zx, zy), 16.0).coerceIn(MapCamera.MIN_ZOOM, MapCamera.MAX_ZOOM)
            val c = unit.toGeo((a.x + b.x) / 2, (a.y + b.y) / 2)
            return MapCamera(c.first, c.second, z)
        }
    }
}

/** A geotagged photo on the map. */
data class GeoPhoto(val key: String, val latitude: Double, val longitude: Double)

/**
 * One marker: one photo, or a group of photos close on the screen. [latitude] / [longitude]: the group's centre (the mean,
 * as desktop); [sameLocation]: every photo at the same place (desktop then shows the group's count without zooming).
 */
data class MapGroup(val keys: List<String>, val latitude: Double, val longitude: Double, val sameLocation: Boolean) {
    val count: Int get() = keys.size
}

object MapGroups {
    /**
     * Desktop's grouping distance on the screen: `epsilon = thumb_size * factor / 100` desktop pixels (factor 100: about a
     * thumbnail), here in the phone's pixels for a marker of [markerPx].
     */
    fun epsilonPx(markerPx: Double, factor: Int): Double = markerPx * factor.coerceIn(10, 100) / 100.0

    /**
     * The photos as markers: photos within [epsilonPx] of each other on the screen form a group (a simpler stand-in for
     * desktop's binned DBSCAN: each photo not yet grouped, in a fixed order, takes the ungrouped photos within the distance);
     * a group of fewer than [minPerGroup] photos becomes single photos again (desktop's "min images per group"). Only
     * photos on the screen (with a margin of one marker) are grouped; at most [maxShown] markers come back, the biggest
     * groups first. Deterministic for the same input.
     */
    fun group(photos: List<GeoPhoto>, proj: MapProjection, width: Double, height: Double, epsilonPx: Double,
              minPerGroup: Int = 1, maxShown: Int = Int.MAX_VALUE, marginPx: Double = epsilonPx): List<MapGroup> {
        val pts = photos.mapNotNull { p ->
            val s = proj.toScreen(p.latitude, p.longitude)
            if (s.x < -marginPx || s.y < -marginPx || s.x > width + marginPx || s.y > height + marginPx) null else p to s
        }.sortedWith(compareBy({ it.second.y }, { it.second.x }, { it.first.key }))
        val cell = max(epsilonPx, 1.0)
        // a grid of cells of the grouping distance: only the 3 x 3 cells around a photo are looked at
        val grid = HashMap<Long, MutableList<Int>>()
        fun cellOf(s: ScreenPoint) = (Math.floorDiv(s.x.toLong(), cell.toLong().coerceAtLeast(1)) shl 32) xor (Math.floorDiv(s.y.toLong(), cell.toLong().coerceAtLeast(1)) and 0xffffffffL)
        val cx = { s: ScreenPoint -> Math.floorDiv(s.x.toLong(), cell.toLong().coerceAtLeast(1)) }
        val cy = { s: ScreenPoint -> Math.floorDiv(s.y.toLong(), cell.toLong().coerceAtLeast(1)) }
        pts.forEachIndexed { i, (_, s) -> grid.getOrPut(cellOf(s)) { ArrayList() } += i }
        val taken = BooleanArray(pts.size)
        val out = ArrayList<MapGroup>()
        for (i in pts.indices) {
            if (taken[i]) continue
            taken[i] = true
            val members = arrayListOf(i)
            val si = pts[i].second
            for (gx in cx(si) - 1..cx(si) + 1) for (gy in cy(si) - 1..cy(si) + 1) {
                val list = grid[(gx shl 32) xor (gy and 0xffffffffL)] ?: continue
                for (j in list) {
                    if (taken[j]) continue
                    val sj = pts[j].second
                    if (hypot(sj.x - si.x, sj.y - si.y) <= epsilonPx) { taken[j] = true; members += j }
                }
            }
            val ps = members.map { pts[it].first }
            if (ps.size > 1 && ps.size < minPerGroup) for (p in ps) out += MapGroup(listOf(p.key), p.latitude, p.longitude, true)
            else out += MapGroup(ps.map { it.key }, ps.sumOf { it.latitude } / ps.size, ps.sumOf { it.longitude } / ps.size,
                ps.all { it.latitude == ps[0].latitude && it.longitude == ps[0].longitude })
        }
        return out.sortedWith(compareByDescending<MapGroup> { it.count }.thenBy { it.keys.first() }).take(maxShown.coerceAtLeast(0))
    }
}
