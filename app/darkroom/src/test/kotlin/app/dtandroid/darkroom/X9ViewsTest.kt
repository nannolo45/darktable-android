// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * Brief X9: the pure parts of the slideshow, the map and geotagging, and print: GPX reading and matching with offsets and
 * time zones (desktop's gpx.c and geotagging.c), the offset text, marker grouping and the Mercator projection (map.c),
 * the print page layout (print_settings.c's margins, alignment, plus fit / fill).
 */
class X9ViewsTest {
    private val gpxText = """<?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
          <metadata><name>not a track name</name><time>2024-05-18T00:00:00Z</time></metadata>
          <wpt lat="1" lon="1"><time>2024-05-18T09:00:00Z</time></wpt>
          <trk><name>morning walk</name>
            <trkseg>
              <trkpt lat="45.0" lon="7.0"><ele>200</ele><time>2024-05-18T08:00:00Z</time></trkpt>
              <trkpt lat="45.1" lon="7.2"><ele>300</ele><time>2024-05-18T09:00:00Z</time></trkpt>
              <trkpt lat="45.2" lon="7.4"><time>2024-05-18T10:00:00Z</time></trkpt>
              <trkpt lat="45.3" lon="7.5"></trkpt>
            </trkseg>
            <trkseg>
              <trkpt lat="46.0" lon="8.0"><ele>500</ele><time>2024-05-18T12:00:00+02:00</time></trkpt>
              <trkpt lat="46.0" lon="8.2"><ele>520</ele><time>2024-05-18T10:30:00Z</time></trkpt>
            </trkseg>
          </trk>
        </gpx>"""

    @Test fun gpxReadsTracksOnlySortedWithSegments() {
        val g = Gpx.parse(gpxText)!!
        // the waypoint, the metadata time and the point without a time are left out
        assertEquals(5, g.points.size)
        assertEquals(Instant.parse("2024-05-18T08:00:00Z"), g.start)
        // 12:00+02:00 = 10:00Z, before 10:30Z: sorted by time across the segments, as desktop
        assertEquals(Instant.parse("2024-05-18T10:30:00Z"), g.end)
        assertEquals(2, g.segments.size)
        assertEquals("morning walk", g.segments[0].name)
        assertEquals(3, g.segments[0].points)
        assertEquals(2, g.segments[1].points)
        assertNull(Gpx.parse("not xml"))
        assertNull(Gpx.parse("<gpx><wpt lat='1' lon='2'/></gpx>"))
        assertNotNull(Gpx.parse("﻿" + gpxText))
    }

    @Test fun locateInterpolatesAndRefusesOutsideTheTrack() {
        val g = Gpx.parse(gpxText)!!
        val half = g.locate(Instant.parse("2024-05-18T08:30:00Z"))!!
        assertTrue(half.inTrack)
        assertEquals(45.05, half.latitude, 1e-9)
        assertEquals(7.1, half.longitude, 1e-9)
        assertEquals(250.0, half.elevation!!, 1e-9)
        // no elevation on one side: none
        assertNull(g.locate(Instant.parse("2024-05-18T09:30:00Z"))!!.elevation)
        val exact = g.locate(Instant.parse("2024-05-18T09:00:00Z"))!!
        assertEquals(45.1, exact.latitude, 1e-12)
        assertFalse(g.locate(Instant.parse("2024-05-18T07:59:59Z"))!!.inTrack)
        assertFalse(g.locate(Instant.parse("2024-05-18T11:00:00Z"))!!.inTrack)
        assertTrue(g.locate(Instant.parse("2024-05-18T08:00:00Z"))!!.inTrack)
    }

    @Test fun farPointsFollowTheGreatCircle() {
        // two points 40° of longitude apart on the 60th parallel: the great circle's middle is north of 60°
        val (lat, lon) = Gpx.intermediate(60.0, -20.0, 60.0, 20.0, 0.5)
        assertEquals(0.0, lon, 1e-9)
        // on the great circle through both, the vertex latitude is atan(tan 60° / cos 20°)
        assertEquals(Math.toDegrees(Math.atan(Math.tan(Math.toRadians(60.0)) / Math.cos(Math.toRadians(20.0)))), lat, 1e-9)
        val (lat0, lon0) = Gpx.intermediate(10.0, 10.0, 30.0, 40.0, 0.0)
        assertEquals(10.0, lat0, 1e-9); assertEquals(10.0, lon0, 1e-9)
        val (lat1, lon1) = Gpx.intermediate(10.0, 10.0, 30.0, 40.0, 1.0)
        assertEquals(30.0, lat1, 1e-9); assertEquals(40.0, lon1, 1e-9)
    }

    @Test fun matchingUsesTheCameraTimeZoneAndTheOffset() {
        val g = Gpx.parse(gpxText)!!
        val photos = listOf("a" to "2024:05:18 10:30:00", "b" to "2024:05:18 06:00:00", "c" to null, "d" to "2024:05:18 08:30:00.500")
        // a camera on Rome's summer time (UTC+2): 10:30 local = 08:30 UTC
        val rome = GeoTime.match(g, photos, "Europe/Rome", Duration.ZERO)
        assertTrue(rome[0].matched)
        assertEquals(45.05, rome[0].fix!!.latitude, 1e-9)
        assertFalse(rome[1].matched)          // 04:00 UTC: before the track
        assertNull(rome[2].utc)                // no date
        assertFalse(rome[3].matched)           // 06:30:00.5 UTC
        // the same photos with the camera on UTC: a is outside (10:30 UTC is in the gap? no: inside, 10:00 .. 10:30)
        val utc = GeoTime.match(g, photos, "UTC", Duration.ZERO)
        assertEquals(Instant.parse("2024-05-18T10:30:00Z"), utc[0].utc)
        assertTrue(utc[3].matched)
        assertEquals(Instant.parse("2024-05-18T08:30:00.500Z"), utc[3].utc)
        // a camera clock 2 h 30 min fast on UTC: the offset brings b (06:00) to 08:30
        val off = GeoTime.match(g, photos, "UTC", Duration.ofHours(2).plusMinutes(30))
        assertTrue(off[1].matched)
        assertEquals(45.05, off[1].fix!!.latitude, 1e-9)
        assertEquals(1, GeoTime.imagesIn(g.segments[0], off.filterIndexed { i, _ -> i == 1 }))
        // an unknown zone matches nothing
        assertNull(GeoTime.utc("2024:05:18 10:30:00", "Mars/Olympus"))
    }

    @Test fun offsetAndDateTexts() {
        assertEquals(Duration.ofHours(2).plusMinutes(30), GeoTime.parseOffset("00 02:30:00"))
        assertEquals(Duration.ofDays(-1).minusSeconds(5), GeoTime.parseOffset("-1 00:00:05"))
        assertEquals(Duration.ofDays(1234).plusMillis(250), GeoTime.parseOffset("1234 00:00:00.25"))
        assertNull(GeoTime.parseOffset("00 24:00:00"))
        assertNull(GeoTime.parseOffset("2:30"))
        assertEquals("00 02:30:00", GeoTime.formatOffset(Duration.ofMinutes(150)))
        assertEquals("-01 00:00:05", GeoTime.formatOffset(Duration.ofDays(-1).minusSeconds(5)))
        assertEquals("00 00:00:01.250", GeoTime.formatOffset(Duration.ofMillis(1250)))
        assertEquals("2021:03:04 07:36:07", GeoTime.shifted("2021:03:04 05:06:07", Duration.ofMinutes(150)))
        assertEquals("2021:03:03 23:59:59.500", GeoTime.shifted("2021:03:04 00:00:00", Duration.ofMillis(-500)))
        assertEquals("2021:03:04 05:06:07.250", GeoTime.format(GeoTime.parse("2021:03:04 05:06:07.250")!!))
        assertNull(GeoTime.parse("yesterday"))
        assertNull(GeoTime.parse("2021:13:04 05:06:07"))
    }

    @Test fun mercatorRoundTripsAndFits() {
        val p = MercatorProjection(MapCamera(45.0, 7.0, 10.0), 1080.0, 1920.0)
        val c = p.toScreen(45.0, 7.0)
        assertEquals(540.0, c.x, 1e-6); assertEquals(960.0, c.y, 1e-6)
        val s = p.toScreen(45.1, 7.2)
        val (lat, lon) = p.toGeo(s.x, s.y)
        assertEquals(45.1, lat, 1e-9); assertEquals(7.2, lon, 1e-9)
        assertTrue("north is up", s.y < c.y)
        // zoom +1 doubles distances
        val p2 = MercatorProjection(MapCamera(45.0, 7.0, 11.0), 1080.0, 1920.0)
        assertEquals((s.x - c.x) * 2, p2.toScreen(45.1, 7.2).x - 540.0, 1e-6)
        // the date line: the nearest copy of the world
        val pac = MercatorProjection(MapCamera(0.0, 179.0, 5.0), 1000.0, 1000.0)
        assertTrue(pac.toScreen(0.0, -179.0).x > 500.0)
        val pts = listOf(45.0 to 7.0, 46.0 to 8.0, 45.5 to 7.4)
        val fit = MercatorProjection.fit(pts, 1080.0, 1920.0)
        val fp = MercatorProjection(fit, 1080.0, 1920.0)
        for ((la, lo) in pts) { val q = fp.toScreen(la, lo); assertTrue(q.x in 0.0..1080.0 && q.y in 0.0..1920.0) }
        assertEquals(MapCamera(), MercatorProjection.fit(emptyList(), 100.0, 100.0))
        // one photo: not past zoom 16
        assertEquals(16.0, MercatorProjection.fit(listOf(45.0 to 7.0), 1080.0, 1920.0).zoom, 1e-9)
    }

    @Test fun markersGroupCloseOnesWithCounts() {
        val proj = MercatorProjection(MapCamera(45.0, 7.0, 14.0), 1000.0, 1000.0)
        fun near(key: String, dx: Double, dy: Double): GeoPhoto { val (la, lo) = proj.toGeo(500 + dx, 500 + dy); return GeoPhoto(key, la, lo) }
        val photos = listOf(near("a", 0.0, 0.0), near("b", 10.0, 0.0), near("c", 0.0, 12.0), near("d", 200.0, 200.0),
            near("e", 205.0, 200.0), near("far", 5000.0, 0.0), GeoPhoto("same1", 45.0, 7.01), GeoPhoto("same2", 45.0, 7.01))
        val eps = MapGroups.epsilonPx(128.0, 25)
        assertEquals(32.0, eps, 1e-9)
        val g = MapGroups.group(photos, proj, 1000.0, 1000.0, eps)
        val counts = g.associate { it.keys.sorted().joinToString(",") to it.count }
        assertEquals(mapOf("a,b,c" to 3, "d,e" to 2, "same1,same2" to 2), counts)
        assertTrue(g.first { it.count == 2 && "same1" in it.keys }.sameLocation)
        assertFalse(g.first { it.count == 3 }.sameLocation)
        // biggest group first; the centre is the mean
        assertEquals(3, g.first().count)
        assertEquals(photos.take(3).sumOf { it.latitude } / 3, g.first().latitude, 1e-12)
        // min images per group 3: the pairs become single photos
        val min3 = MapGroups.group(photos, proj, 1000.0, 1000.0, eps, minPerGroup = 3)
        assertEquals(listOf(3, 1, 1, 1, 1), min3.map { it.count })
        // max images
        assertEquals(2, MapGroups.group(photos, proj, 1000.0, 1000.0, eps, maxShown = 2).size)
        // a smaller distance splits more (a, b and c are 10 and 12 px apart)
        assertEquals(12.8, MapGroups.epsilonPx(128.0, 10), 1e-9)
        assertTrue(MapGroups.group(photos, proj, 1000.0, 1000.0, 8.0).size > g.size)
        // deterministic
        assertEquals(g, MapGroups.group(photos.reversed(), proj, 1000.0, 1000.0, eps))
    }

    @Test fun printLayoutFitsAlignsAndFills() {
        val s = PrintSettings()
        // A4 portrait, 17 mm margins: area 176 x 263; a 3:2 landscape photo fits the width
        val l = PrintPage.layout(s, 3000.0, 2000.0)
        assertEquals(210.0, l.pageW, 1e-9); assertEquals(297.0, l.pageH, 1e-9)
        assertEquals(MmRect(17.0, 17.0, 176.0, 263.0), l.area)
        assertEquals(176.0, l.image.w, 1e-9)
        assertEquals(176.0 / 1.5, l.image.h, 1e-9)
        assertEquals(17.0 + (263.0 - 176.0 / 1.5) / 2, l.image.y, 1e-9)   // centred
        assertEquals(PrintPage.pixels(176.0, 300), l.pixelsW)
        assertEquals(2079, l.pixelsW)                                       // 176 mm at 300 dpi
        // top left and bottom right
        assertEquals(17.0, PrintPage.layout(s.copy(align = 0), 3000.0, 2000.0).image.y, 1e-9)
        val br = PrintPage.layout(s.copy(align = 8), 2000.0, 3000.0)
        assertEquals(297.0 - 17.0, br.image.bottom, 1e-9)
        assertEquals(210.0 - 17.0, br.image.right, 1e-9)
        // fill: the area covered, the photo cut; what is visible is the area
        val f = PrintPage.layout(s.copy(fill = true), 3000.0, 2000.0)
        assertEquals(263.0, f.image.h, 1e-9)
        assertEquals(263.0 * 1.5, f.image.w, 1e-9)
        assertEquals(f.area, f.visible)
        // landscape turns the page
        val land = PrintPage.layout(s.copy(landscape = true), 3000.0, 2000.0)
        assertEquals(297.0, land.pageW, 1e-9)
        // margins too wide for the page are shrunk
        val wide = PrintPage.layout(s.copy(left = 150.0, right = 150.0), 1.0, 1.0)
        assertEquals(1.0, wide.area.w, 1e-9)
        // units and the render size cap
        assertEquals("1.7", PrintPage.show(17.0, PrintUnit.CM))
        assertEquals("0.67", PrintPage.show(17.0, PrintUnit.INCH))
        assertEquals(25.4, PrintPage.parse("1", PrintUnit.INCH)!!, 1e-9)
        assertEquals(15.0, PrintPage.parse("1,5", PrintUnit.CM)!!, 1e-9)
        assertNull(PrintPage.parse("-3", PrintUnit.MM))
        assertEquals(8000, PrintPage.renderSize(PrintPage.layout(s.copy(paper = "a3", dpi = 600, fill = true), 3.0, 2.0)).first)
        assertEquals(210.0, PrintPage.milsToMm(8268), 0.01)
        assertEquals(595.0, PrintPage.mmToPoints(210.0), 0.5)
    }

    @Test fun slideshowStepsStopsAtTheEndAndClampsTheDelay() {
        val order = listOf("a", "b", "c", "d")
        var s = Slideshow.start(order, emptySet(), focus = "c")!!
        assertEquals("c", s.key)
        assertTrue(s.playing)
        s = s.next()
        assertEquals("d", s.key)
        s = s.next()
        assertTrue(s.ended); assertFalse(s.playing); assertEquals("d", s.key)
        s = s.toggle()
        assertEquals("a", s.key); assertTrue(s.playing)
        s = s.previous()
        assertFalse(s.playing); assertEquals("a", s.key)
        assertEquals(listOf("b", "d"), Slideshow.start(order, setOf("d", "b"))!!.keys)
        assertEquals(0, Slideshow.start(order, setOf("d", "b"))!!.index)
        assertEquals(1, Slideshow.start(order, setOf("d", "b"), focus = "d")!!.index)
        assertNull(Slideshow.start(emptyList(), emptySet()))
        assertEquals(60, s.withDelay(99).delay)
        assertEquals(1, s.withDelay(0).delay)
        assertEquals(5, Slideshow.DEFAULT_DELAY)
    }
}
