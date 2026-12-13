// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Brief X3: the text of a collection rule as darktable's collections module reads it (upstream src/common/collection.c,
 * `dt_collection_split_operator_number`, `..._exposure`, `..._datetime` and `get_query_string`): numbers and dates take a
 * range `[a;b]` or a comparison `=`, `<`, `>`, `<=`, `>=`, `<>`; text takes a comma separated list of patterns, `%` matching
 * any text, a pattern in quotes matching the whole value. Pure functions, unit-tested without Android.
 */

/** A number rule's text: a range, a comparison or one value (desktop's `[100;400]`, `>=2.8`, `1/250`). */
sealed interface NumberQuery {
    data class Between(val lo: Double, val hi: Double) : NumberQuery
    data class Compare(val op: String, val n: Double) : NumberQuery
    data class Exact(val n: Double) : NumberQuery

    companion object {
        /** one number: desktop's `1/` (exposure fractions) and `"` (seconds); the phone also accepts a sign, `f/`, `mm`, `EV`, `″` */
        private const val NUM = """([+-]?)(1/)?(\d+\.?\d*)\s*(?:"|″|mm|ev)?"""
        private val RANGE = Regex("""^\s*\[\s*$NUM\s*;\s*$NUM\s*]\s*$""", RegexOption.IGNORE_CASE)
        private val COMPARE = Regex("""^\s*(<=|>=|<>|=|<|>)?\s*$NUM\s*$""", RegexOption.IGNORE_CASE)

        private fun num(sign: String, inv: String, digits: String): Double? {
            val v = digits.toDoubleOrNull() ?: return null
            val n = if (inv.isNotEmpty()) { if (v == 0.0) return null; 1.0 / v } else v
            return if (sign == "-") -n else n
        }

        /** null when the text is not a number rule (then it matches nothing, as desktop's LIKE on a number column rarely does) */
        fun parse(text: String): NumberQuery? {
            val t = text.trim().replace(Regex("""(?i)f/"""), "")
            RANGE.matchEntire(t)?.let { m ->
                val g = m.groupValues
                val a = num(g[1], g[2], g[3]) ?: return null
                val b = num(g[4], g[5], g[6]) ?: return null
                return Between(minOf(a, b), maxOf(a, b))
            }
            COMPARE.matchEntire(t)?.let { m ->
                val g = m.groupValues
                val n = num(g[2], g[3], g[4]) ?: return null
                return if (g[1].isEmpty() || g[1] == "=") Exact(n) else Compare(g[1], n)
            }
            return null
        }

        /** desktop's text for a range ([lo]..[hi] as [format] writes a value); one value alone when both ends are the same */
        fun rangeText(lo: Double, hi: Double, format: (Double) -> String): String =
            if (format(lo) == format(hi)) format(lo) else "[${format(lo)};${format(hi)}]"
    }
}

/**
 * Brief X3: the number of a photo a numeric rule compares, rounded as desktop's query rounds it (aperture to 0.1, exposure
 * bias and aspect ratio to 0.01, focal length to whole mm for one value), and the value list's text of it.
 */
object NumberRules {
    private fun round(v: Double, places: Int): Double { val f = Math.pow(10.0, places.toDouble()); return (v * f).roundToLong() / f }

    /** does [v] (the photo's number for [kind]) pass [q]? */
    fun matches(kind: CollectionKind, q: NumberQuery, v: Double): Boolean {
        val x = when (kind) {
            CollectionKind.APERTURE -> round(v, 1)
            CollectionKind.EXPOSURE_BIAS -> round(v, 2)
            else -> v
        }
        return when (q) {
            is NumberQuery.Between -> if (kind == CollectionKind.EXPOSURE) x >= q.lo - EXPOSURE_EPS && x <= q.hi + EXPOSURE_EPS else x >= q.lo && x <= q.hi
            is NumberQuery.Compare -> when (q.op) {
                "<" -> x < q.n; ">" -> x > q.n; "<=" -> x <= q.n; ">=" -> x >= q.n; "<>" -> x != q.n; else -> x == q.n
            }
            is NumberQuery.Exact -> when (kind) {
                CollectionKind.FOCAL_LENGTH -> x.toLong() == q.n.toLong()
                CollectionKind.ASPECT_RATIO -> round(x, 2) == round(q.n, 2)
                // desktop: within 1/100000 s below 0.4 s, else rounded to 0.01 s; the phone also takes the value list's 1/n
                CollectionKind.EXPOSURE -> if (x < 0.4) abs(x - q.n) <= EXPOSURE_EPS || CollectionKind.exposureWords(x) == CollectionKind.exposureWords(q.n)
                    else abs(round(x, 2) - q.n) <= EXPOSURE_EPS
                else -> x == q.n
            }
        }
    }

    /** desktop's value list text: `2.8`, `1/250`, `2.5"`, `-0.7`, `1.50`, `50`, `400` (no unit, as the rule's text takes it) */
    fun text(kind: CollectionKind, v: Double): String = when (kind) {
        CollectionKind.APERTURE -> String.format(Locale.ROOT, "%.1f", round(v, 1))
        CollectionKind.EXPOSURE -> if (v < 0.4) "1/${(1.0 / v + 0.9).toLong()}" else java.math.BigDecimal.valueOf(round(v, 2)).stripTrailingZeros().toPlainString() + "\""
        CollectionKind.EXPOSURE_BIAS -> String.format(Locale.ROOT, "%.2f", round(v, 2)).let { if (it == "-0.00") "0.00" else it }
        CollectionKind.ASPECT_RATIO -> String.format(Locale.ROOT, "%.2f", round(v, 2))
        else -> v.toLong().toString()
    }

    private const val EXPOSURE_EPS = 1.0 / 100000
}

/**
 * A date rule's text as desktop's (`dt_collection_split_operator_datetime`): `YYYY[:MM[:DD[ hh[:mm[:ss]]]]]` alone (that
 * period), with a comparison, or a range `[from;to]` where `to` may be `now`, `from` may be `-` and a span before `to`
 * (`[-0000:00:07;now]`: the last 7 days) and `to` may be `+` and a span after `from`. [matches] takes a photo's date as
 * `YYYY:MM:DD hh:mm:ss` (EXIF form; `-` and `T` separators are read too).
 */
class DateQuery private constructor(private val test: (String) -> Boolean) {
    fun matches(stamp: String): Boolean = canonical(stamp)?.let(test) ?: false

    companion object {
        private val RANGE = Regex("""^\s*\[\s*([+-]?\d{4}[:.\d\s]*)\s*;\s*(now|[+-]?\d{4}[:.\d\s]*)\s*]\s*$""")
        private val COMPARE = Regex("""^\s*(<=|>=|<>|=|<|>)?\s*(\d{4}[:.\d\s]*)?\s*%?\s*$""")
        private val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)

        /** null when the text is not a date rule; an empty text (or `%`) lets every photo with a date through */
        fun parse(text: String, now: LocalDateTime = LocalDateTime.now()): DateQuery? {
            RANGE.matchEntire(text)?.let { m ->
                val a = m.groupValues[1].trim(); val b = m.groupValues[2].trim()
                val hi = if (b == "now") now.format(FMT) else if (b.startsWith("+")) null else upper(b) ?: return null
                val lo = if (a.startsWith("-")) null else if (a.startsWith("+")) return null else lower(a) ?: return null
                val loF = lo ?: hi?.let { shift(it, a.removePrefix("-"), -1) } ?: return null
                val hiF = hi ?: shift(loF, b.removePrefix("+"), +1) ?: return null
                return DateQuery { it >= loF && it <= hiF }
            }
            COMPARE.matchEntire(text)?.let { m ->
                val op = m.groupValues[1]; val d = m.groupValues[2].trim()
                if (d.isEmpty()) return DateQuery { true }
                val lo = lower(d) ?: return null; val hi = upper(d) ?: return null
                return DateQuery(when (op) {
                    "", "=" -> { s -> s >= lo && s <= hi }
                    "<>" -> { s -> s < lo || s > hi }
                    ">" -> { s -> s > hi }
                    ">=" -> { s -> s >= lo }
                    "<" -> { s -> s < lo }
                    else -> { s -> s <= hi }
                })
            }
            return null
        }

        /** the numbers of an entry: year, month, day, hour, minute, second (as many as written) */
        private fun parts(entry: String): List<Int>? {
            val p = entry.trim().split(Regex("[:.\\s]+")).filter { it.isNotEmpty() }
            if (p.isEmpty() || p[0].length != 4) return null
            return p.take(6).map { it.toIntOrNull() ?: return null }
        }

        private fun stamp(p: List<Int>) = String.format(Locale.ROOT, "%04d:%02d:%02d %02d:%02d:%02d", p[0], p[1], p[2], p[3], p[4], p[5])

        /** the first second of the period an entry names (`2024:05` -> `2024:05:01 00:00:00`) */
        fun lower(entry: String): String? {
            val p = parts(entry) ?: return null
            val full = p + listOf(1, 1, 0, 0, 0).drop(p.size - 1)
            return stamp(full.take(6))
        }

        /** the last second of the period an entry names (`2024:02` -> `2024:02:29 23:59:59`) */
        fun upper(entry: String): String? {
            val p = parts(entry) ?: return null
            val y = p[0]
            val mo = p.getOrNull(1) ?: 12
            val lastDay = runCatching { java.time.YearMonth.of(y, mo.coerceIn(1, 12)).lengthOfMonth() }.getOrDefault(31)
            val full = listOf(y, mo, p.getOrNull(2) ?: lastDay, p.getOrNull(3) ?: 23, p.getOrNull(4) ?: 59, p.getOrNull(5) ?: 59)
            return stamp(full)
        }

        /** [stamp] moved by a span `YYYY:MM:DD hh:mm:ss` (as many parts as written) times [sign] */
        private fun shift(stamp: String, span: String, sign: Int): String? {
            val p = parts(span) ?: return null
            var t = runCatching { LocalDateTime.parse(stamp, FMT) }.getOrNull() ?: return null
            val units = listOf<(LocalDateTime, Long) -> LocalDateTime>(
                { d, n -> d.plusYears(n) }, { d, n -> d.plusMonths(n) }, { d, n -> d.plusDays(n) },
                { d, n -> d.plusHours(n) }, { d, n -> d.plusMinutes(n) }, { d, n -> d.plusSeconds(n) })
            for ((i, n) in p.withIndex()) t = units[i](t, sign * n.toLong())
            return t.format(FMT)
        }

        /** a photo's date as `YYYY:MM:DD hh:mm:ss`; a date without time is its first second */
        fun canonical(s: String): String? {
            val d = s.trim().replace('-', ':').replace('T', ' ')
            if (d.length < 10 || !d[0].isDigit()) return null
            val day = d.take(10)
            val time = d.drop(11).take(8)
            return day + " " + (time + "00:00:00".drop(time.length))
        }

        /** a time (ms since 1970) as `YYYY:MM:DD hh:mm:ss` in [zone]; null for 0 (not known) */
        fun stampOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String? =
            if (ms <= 0) null else Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().format(FMT)
    }
}

/**
 * Desktop's text patterns (`get_query_string` with `_strsplit_quotes` and `_add_wildcards`): a comma separated list, a
 * value matching any of its patterns; a pattern matches a value that contains it (`%` for any text, letters in either
 * case), a pattern in quotes the whole value; `unnamed` matches a photo without a value.
 */
object TextPattern {
    const val UNNAMED = "unnamed"

    /** the patterns of a rule's text, quotes kept (`"a,b",c` -> `"a,b"`, `c`) */
    fun split(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            if (text[i] == '"') {
                val end = text.indexOf('"', i + 1)
                if (end < 0) { out += text.substring(i); break }
                out += text.substring(i, end + 1)
                i = end + 1
                if (i < text.length && text[i] == ',') i++
            } else {
                val end = text.indexOf(',', i).let { if (it < 0) text.length else it }
                out += text.substring(i, end)
                i = end + 1
            }
        }
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun regex(p: String, whole: Boolean): Regex {
        val body = p.split('%').joinToString(".*") { Regex.escape(it) }
        return Regex(if (whole) body else ".*$body.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    }

    /** does a photo with [values] (empty: none) pass the rule text [text]? */
    fun matches(text: String, values: List<String>): Boolean = split(text).any { p ->
        when {
            p.equals(UNNAMED, ignoreCase = true) -> values.none { it.isNotBlank() }
            p.length >= 2 && p.startsWith("\"") && p.endsWith("\"") -> regex(p.substring(1, p.length - 1), true).let { r -> values.any { r.matches(it) } }
            else -> regex(p.removePrefix("\""), false).let { r -> values.any { r.matches(it) } }
        }
    }

    /** a value picked from the list as a rule's text: in quotes (the whole value) when it holds a comma or would match more */
    fun exact(value: String): String = if (value.contains(',') || value.contains('%')) "\"$value\"" else value
}

/**
 * Brief X3: EXIF numbers as exiv2 prints them, which is what desktop darktable stores and lists for flash, exposure program,
 * metering mode and white balance (src/common/exif.cc `_exif_decode_exif_data`; 0 means "not set" for program and metering
 * and "no flash" for flash, which desktop leaves empty). The phone reads the EXIF tags only: the maker notes desktop
 * prefers for white balance (`Exiv2::whiteBalance`, "Daylight", "Cloudy"...) are not read, so white balance is Auto or Manual.
 */
object ExifWords {
    fun flash(v: Int?): String? = when (v) {
        null, 0 -> null
        0x01 -> "Fired"; 0x05 -> "Fired, return light not detected"; 0x07 -> "Fired, return light detected"
        0x08 -> "Yes, did not fire"; 0x09 -> "Yes, compulsory"; 0x0d -> "Yes, compulsory, return light not detected"
        0x0f -> "Yes, compulsory, return light detected"; 0x10 -> "No, compulsory"; 0x14 -> "No, did not fire, return light not detected"
        0x18 -> "No, auto"; 0x19 -> "Yes, auto"; 0x1d -> "Yes, auto, return light not detected"; 0x1f -> "Yes, auto, return light detected"
        0x20 -> "No flash function"; 0x30 -> "No, no flash function"; 0x41 -> "Yes, red-eye reduction"
        0x45 -> "Yes, red-eye reduction, return light not detected"; 0x47 -> "Yes, red-eye reduction, return light detected"
        0x49 -> "Yes, compulsory, red-eye reduction"; 0x4d -> "Yes, compulsory, red-eye reduction, return light not detected"
        0x4f -> "Yes, compulsory, red-eye reduction, return light detected"; 0x50 -> "No, red-eye reduction"
        0x58 -> "No, auto, red-eye reduction"; 0x59 -> "Yes, auto, red-eye reduction"
        0x5d -> "Yes, auto, red-eye reduction, return light not detected"; 0x5f -> "Yes, auto, red-eye reduction, return light detected"
        else -> "($v)"
    }

    fun exposureProgram(v: Int?): String? = when (v) {
        null, 0 -> null
        1 -> "Manual"; 2 -> "Auto"; 3 -> "Aperture priority"; 4 -> "Shutter priority"; 5 -> "Creative program"
        6 -> "Action program"; 7 -> "Portrait mode"; 8 -> "Landscape mode"
        else -> null
    }

    fun meteringMode(v: Int?): String? = when (v) {
        null, 0 -> null
        1 -> "Average"; 2 -> "Center weighted average"; 3 -> "Spot"; 4 -> "Multi-spot"; 5 -> "Multi-segment"; 6 -> "Partial"; 255 -> "Other"
        else -> null
    }

    fun whiteBalance(v: Int?): String? = when (v) { 0 -> "Auto"; 1 -> "Manual"; else -> null }
}

/**
 * Brief X3: darktable's module order versions (src/common/iop_order.c `iop_order_string`, the sidecar's
 * `darktable:iop_order_version`), and "none" for a photo without one (no sidecar yet), as desktop's module order rule.
 */
object ModuleOrders {
    val NAMES = listOf("custom", "legacy", "v3.0 RAW", "v3.0 JPEG", "v5.0 RAW", "v5.0 JPEG")
    const val NONE = "none"

    fun name(version: Int?): String = version?.let { NAMES.getOrNull(it) } ?: NONE

    /** a rule's text (a name, or desktop's `$n`) as a version; -1 for "none"; null when it names none */
    fun parse(text: String): Int? {
        if (text.length > 1 && text.startsWith("$")) return text.drop(1).toIntOrNull()
        if (text == NONE) return -1
        return NAMES.indexOf(text).takeIf { it >= 0 }
    }
}

/**
 * Brief X3: darktable's sidecar timestamps (`darktable:export_timestamp`, `print_timestamp`, `change_timestamp`): since
 * sidecar version 6 microseconds since 0001-01-01 (`GTimeSpan` of src/common/datetime.c), before that seconds since 1970
 * (src/common/exif.cc `_read_xmp_timestamps`). As ms since 1970; 0 = not set.
 */
object DtTimestamps {
    /** seconds from 0001-01-01 to 1970-01-01 (proleptic Gregorian, as GLib) */
    private const val ORIGIN_TO_UNIX_S = 62135596800L

    fun toMs(value: Long, xmpVersion: Int?): Long = when {
        value <= 0 -> 0
        (xmpVersion ?: 6) > 5 -> (value / 1000 - ORIGIN_TO_UNIX_S * 1000).coerceAtLeast(0)
        else -> value * 1000
    }
}
