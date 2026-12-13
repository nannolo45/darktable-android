// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import java.io.StringReader
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Brief X9: desktop's geotagging module (src/libs/geotagging.c) without its interface: GPX tracks (src/common/gpx.c
 * `dt_gpx_new`, `dt_gpx_get_location`), the camera's date/time with an offset and a time zone matched against a track
 * (control/jobs/control_jobs.c `_control_gpx_apply_job_run`), and the "[-]dd hh:mm:ss[.sss]" offset of the date/time
 * lines. Pure functions, unit-tested without Android.
 */

/** One track point: its time (UTC), place in degrees and elevation in metres (null: none in the file). */
data class GpxPoint(val time: Instant, val latitude: Double, val longitude: Double, val elevation: Double? = null)

/** One track segment as desktop's "GPX file track segments" list shows it: name, first and last time, points. */
data class GpxSegment(val name: String?, val start: Instant, val end: Instant, val points: Int)

/** A place found for a time: [inTrack] false = outside the track's time range ([geo] is then the nearest end, unused). */
data class GpxFix(val latitude: Double, val longitude: Double, val elevation: Double?, val inTrack: Boolean)

/** A parsed GPX file: every timed track point of every `<trk>`, sorted by time (desktop merges the segments), and its segments. */
class Gpx(points: List<GpxPoint>, val segments: List<GpxSegment>) {
    val points: List<GpxPoint> = points.sortedBy { it.time }

    /**
     * Desktop's `dt_gpx_get_location`: the place at [t], interpolated between the two points around it (straight between
     * close points, along the great circle when they are a degree or more apart), elevation linear; null with fewer than
     * two points. Outside the track's time range the nearest end comes back with [GpxFix.inTrack] false.
     */
    fun locate(t: Instant): GpxFix? {
        if (points.size < 2) return null
        // lower bound: the first point not before t
        var lo = 0
        var hi = points.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].time < t) lo = mid + 1 else hi = mid
        }
        if (lo == 0) return points[0].let { GpxFix(it.latitude, it.longitude, it.elevation, inTrack = t == it.time) }
        if (lo == points.size) return points.last().let { GpxFix(it.latitude, it.longitude, it.elevation, inTrack = false) }
        val a = points[lo - 1]
        val b = points[lo]
        val seg = Duration.between(a.time, b.time).toNanos()
        val diff = Duration.between(a.time, t).toNanos()
        if (seg == 0L || diff == 0L) return GpxFix(a.latitude, a.longitude, a.elevation, true)
        val f = diff.toDouble() / seg.toDouble()
        val (lat, lon) = if (abs(b.latitude - a.latitude) < GEODESIC_DEGREES && abs(b.longitude - a.longitude) < GEODESIC_DEGREES)
            (a.latitude + (b.latitude - a.latitude) * f) to (a.longitude + (b.longitude - a.longitude) * f)
        else intermediate(a.latitude, a.longitude, b.latitude, b.longitude, f)
        val ele = if (a.elevation == null || b.elevation == null) null else a.elevation + (b.elevation - a.elevation) * f
        return GpxFix(lat, lon, ele, true)
    }

    val start: Instant? get() = points.firstOrNull()?.time
    val end: Instant? get() = points.lastOrNull()?.time

    companion object {
        /** gpx.h DT_MINIMUM_ANGULAR_DELTA_FOR_GEODESIC */
        const val GEODESIC_DEGREES = 1.0

        /** gpx.c `dt_gpx_geodesic_distance` and `dt_gpx_geodesic_intermediate_point` (the movable-type.co.uk formulas) */
        fun intermediate(lat1: Double, lon1: Double, lat2: Double, lon2: Double, f: Double): Pair<Double, Double> {
            val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
            val l1 = Math.toRadians(lon1); val l2 = Math.toRadians(lon2)
            val sdLat = sin((p2 - p1) / 2); val sdLon = sin((l2 - l1) / 2)
            val h = sdLat * sdLat + cos(p1) * cos(p2) * sdLon * sdLon
            val delta = 2 * atan2(sqrt(h), sqrt(1 - h))
            val sDelta = sin(delta)
            val a = sin((1 - f) * delta) / sDelta
            val b = sin(f * delta) / sDelta
            val x = a * cos(p1) * cos(l1) + b * cos(p2) * cos(l2)
            val y = a * cos(p1) * sin(l1) + b * cos(p2) * sin(l2)
            val z = a * sin(p1) + b * sin(p2)
            return Math.toDegrees(atan2(z, sqrt(x * x + y * y))) to Math.toDegrees(atan2(y, x))
        }

        /**
         * Desktop's parser: only `<trk>` elements are read; each `<trkseg>` starts a segment named after the `<name>` read
         * last; a `<trkpt>` needs `lat` and `lon`; its `<time>` (ISO 8601) and `<ele>`. Points without a time are left out
         * (desktop cannot sort them); a time without a zone is taken as UTC. Null when the file is not XML or has no point.
         */
        fun parse(text: String): Gpx? {
            val points = ArrayList<GpxPoint>()
            val segments = ArrayList<GpxSegment>()
            var inTrk = false
            var name: String? = null
            var segName: String? = null
            var segOpen = false
            var segStart: Instant? = null
            var segEnd: Instant? = null
            var segCount = 0
            var lat = Double.NaN
            var lon = Double.NaN
            var ele: Double? = null
            var time: Instant? = null
            var inPt = false
            val buf = StringBuilder()
            fun closeSeg() {
                if (segOpen && segStart != null) segments += GpxSegment(segName, segStart!!, segEnd!!, segCount)
                segOpen = false; segStart = null; segEnd = null; segCount = 0
            }
            val handler = object : org.xml.sax.helpers.DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String?, attrs: org.xml.sax.Attributes?) {
                    val n = local(qName, localName)
                    buf.setLength(0)
                    if (!inTrk) { if (n == "trk") inTrk = true; return }
                    when (n) {
                        "trkseg" -> { closeSeg(); segOpen = true; segName = name }
                        "trkpt" -> {
                            inPt = true
                            lat = attrs?.getValue("lat")?.toDoubleOrNull() ?: Double.NaN
                            lon = attrs?.getValue("lon")?.toDoubleOrNull() ?: Double.NaN
                            ele = null; time = null
                        }
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    val n = local(qName, localName)
                    val t = buf.toString().trim()
                    buf.setLength(0)
                    if (!inTrk) return
                    when (n) {
                        "trk" -> { closeSeg(); inTrk = false }
                        "trkseg" -> closeSeg()
                        "name" -> if (!inPt) name = t.ifEmpty { null }
                        "time" -> if (inPt) time = isoInstant(t)
                        "ele" -> if (inPt) ele = t.toDoubleOrNull()
                        "trkpt" -> {
                            inPt = false
                            val tm = time
                            if (tm != null && !lat.isNaN() && !lon.isNaN() && abs(lat) <= 90.0 && abs(lon) <= 180.0) {
                                points += GpxPoint(tm, lat, lon, ele)
                                if (segOpen) {
                                    segCount++
                                    if (segStart == null) segStart = tm
                                    segEnd = tm
                                }
                            }
                        }
                    }
                }

                override fun characters(ch: CharArray?, start: Int, length: Int) { if (ch != null) buf.appendRange(ch, start, start + length) }
            }
            return runCatching {
                val f = SAXParserFactory.newInstance().apply { isNamespaceAware = false }
                runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                f.newSAXParser().parse(org.xml.sax.InputSource(StringReader(text.removePrefix("﻿"))), handler)
                if (points.isEmpty()) null else Gpx(points, segments.sortedBy { it.start })
            }.getOrNull()
        }

        private fun local(q: String?, l: String?): String = (l?.takeIf { it.isNotEmpty() } ?: q.orEmpty()).substringAfter(':')

        /** an ISO 8601 time ("2024-05-18T10:21:07Z", "+02:00", fractions); without a zone: UTC */
        fun isoInstant(s: String): Instant? = try { OffsetDateTime.parse(s).toInstant() } catch (_: DateTimeParseException) {
            try { Instant.parse(s) } catch (_: DateTimeParseException) {
                try { LocalDateTime.parse(s).toInstant(ZoneOffset.UTC) } catch (_: DateTimeParseException) { null }
            }
        }
    }
}

/** A photo's capture time and where a track puts it (null: outside the track or no date). */
data class GpxMatch(val key: String, val utc: Instant?, val fix: GpxFix?) {
    val matched: Boolean get() = fix?.inTrack == true
}

object GeoTime {
    private val EXIF = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)

    /** darktable's EXIF date/time "YYYY:MM:DD hh:mm:ss[.sss]" (also "YYYY-MM-DD", "T"), as a local time; null otherwise */
    fun parse(s: String?): LocalDateTime? {
        val t = s?.trim() ?: return null
        val m = Regex("^(\\d{4})[:-](\\d{2})[:-](\\d{2})[ T](\\d{2}):(\\d{2}):(\\d{2})(?:[.,](\\d{1,6}))?").find(t) ?: return null
        val g = m.groupValues
        val nanos = g[7].takeIf { it.isNotEmpty() }?.padEnd(9, '0')?.take(9)?.toInt() ?: 0
        return runCatching { LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt(), nanos) }.getOrNull()
    }

    /** darktable's form, with milliseconds only when there are some ("2021:03:04 05:06:07" / "…07.250") */
    fun format(t: LocalDateTime): String {
        val ms = t.nano / 1_000_000
        return EXIF.format(t) + if (ms != 0) String.format(Locale.ROOT, ".%03d", ms) else ""
    }

    /**
     * Desktop's `_localtime_text_to_utc_timeval`: the camera's local [dateTaken] in [zone], plus [offset], as UTC; null
     * when the date cannot be read or the zone is unknown.
     */
    fun utc(dateTaken: String?, zone: String, offset: Duration = Duration.ZERO): Instant? {
        val local = parse(dateTaken) ?: return null
        val z = zoneOf(zone) ?: return null
        return local.atZone(z).toInstant().plus(offset)
    }

    fun zoneOf(id: String): ZoneId? = runCatching { ZoneId.of(id.ifBlank { "UTC" }) }.getOrNull()

    /** Desktop's offset text "[-]dd hh:mm:ss[.sss]" (days may run to four digits); null when it does not read */
    fun parseOffset(s: String): Duration? {
        val m = Regex("\\s*(-)?\\s*(\\d{1,4})\\s+(\\d{1,2}):(\\d{1,2}):(\\d{1,2})(?:[.,](\\d{1,3}))?\\s*").matchEntire(s) ?: return null
        val g = m.groupValues
        val (h, mi, se) = Triple(g[3].toLong(), g[4].toLong(), g[5].toLong())
        if (h > 23 || mi > 59 || se > 59) return null
        val ms = g[6].takeIf { it.isNotEmpty() }?.padEnd(3, '0')?.toLong() ?: 0
        val d = Duration.ofDays(g[2].toLong()).plusHours(h).plusMinutes(mi).plusSeconds(se).plusMillis(ms)
        return if (g[1] == "-") d.negated() else d
    }

    /** "[-]dd hh:mm:ss" as desktop shows it (milliseconds when there are some) */
    fun formatOffset(d: Duration): String {
        val neg = d.isNegative
        // by hand: Duration's toHoursPart and friends need Android 12
        val total = d.abs().toMillis()
        val ms = (total % 1000).toInt()
        val sec = total / 1000
        return (if (neg) "-" else "") + String.format(Locale.ROOT, "%02d %02d:%02d:%02d", sec / 86400, (sec / 3600) % 24, (sec / 60) % 60, sec % 60) +
            if (ms != 0) String.format(Locale.ROOT, ".%03d", ms) else ""
    }

    /** the date/time [dateTaken] moved by [offset] in darktable's form (desktop's "apply offset"); null when it cannot be read */
    fun shifted(dateTaken: String?, offset: Duration): String? = parse(dateTaken)?.plus(offset)?.let { format(it) }

    /**
     * Desktop's preview of the matches: each photo's capture time in [zone] plus [offset], and where [gpx] puts it.
     */
    fun match(gpx: Gpx, photos: List<Pair<String, String?>>, zone: String, offset: Duration): List<GpxMatch> = photos.map { (key, date) ->
        val t = utc(date, zone, offset)
        GpxMatch(key, t, t?.let { gpx.locate(it) })
    }

    /** how many of a segment's photos fall inside it (desktop's "images" column) */
    fun imagesIn(seg: GpxSegment, matches: List<GpxMatch>): Int =
        matches.count { m -> m.matched && m.utc != null && m.utc >= seg.start && m.utc <= seg.end }
}
