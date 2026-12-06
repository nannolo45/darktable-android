// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * Brief P9l: darktable's variables for copy & import naming (`src/common/variables.c`), the documented subset that
 * import's film roll name and file naming pattern use. darktable's own expansion is not reachable from the app without
 * a new bridge call; this is Kotlin and is tested against the cases of darktable's manual.
 *
 * Supported: $(YEAR) $(YEAR.SHORT) $(MONTH) $(MONTH.SHORT) $(MONTH.LONG) $(DAY) $(HOUR) $(HOUR.AMPM) $(MINUTE) $(SECOND)
 * $(MSEC); the same with the EXIF prefix ($(EXIF.YEAR) ...: the photo's own time); $(EXIF.ISO) $(EXIF.APERTURE)
 * $(EXIF.FOCAL.LENGTH) $(EXIF.MAKER) $(EXIF.MODEL) $(EXIF.LENS) and MAKER, MODEL, LENS; $(JOBCODE); $(SEQUENCE),
 * $(SEQUENCE4) and $(SEQUENCE[n,m]); $(FILE_NAME) $(FILE.NAME) (without extension); $(FILE_EXTENSION) $(FILE.EXTENSION);
 * $(CONFLICT) and $(CONFLICT[n]). The underscore forms of darktable ($(FILE_NAME), $(EXIF_ISO)) are the same as the dotted ones.
 * Not supported (expand to nothing, [Expansion.unknown] lists them): GPS and location, the other EXIF values (exposure,
 * flash, metering, white balance, program, bias, crop factor, focus distance), $(ID) $(VERSION...) $(ROLL.NAME)
 * $(FILE.FOLDER) $(STARS) $(LABELS) $(TAGS...) $(CATEGORY...) $(USERNAME) the home, pictures and desktop folders, $(NL),
 * metadata tags, and darktable's `~` / `$(...)` base-directory forms (the base film roll directory is the app's copy folder).
 */
object ImportNaming {
    /** the values a pattern is expanded with */
    data class Context(
        /** "today": the current time, or the override date */
        val now: LocalDateTime,
        /** the photo's EXIF time, or its file time when the EXIF has none (darktable's fallback); null = [now] */
        val photoTime: LocalDateTime? = null,
        val jobcode: String = ImportParams.DEFAULT_JOB,
        /** the number of this photo in the import, 1 for the first (files in the order of their names, as darktable) */
        val sequence: Int = 1,
        /** the original file name with its extension */
        val fileName: String = "",
        val conflict: Int = 0,
        val exif: ExifData? = null,
    )

    data class Expansion(val text: String, val unknown: Set<String>)

    private fun pad(n: Int, width: Int) = n.toString().padStart(width, '0')

    private val TOKEN = Regex("""\$\(([^()]*)\)""")

    /** [pattern] with every variable replaced; a variable that is not supported becomes empty and is listed */
    fun expand(pattern: String, c: Context): Expansion {
        val unknown = LinkedHashSet<String>()
        val text = TOKEN.replace(pattern) { m ->
            val raw = m.groupValues[1]
            value(raw, c) ?: run { unknown += raw; "" }
        }
        return Expansion(text, unknown)
    }

    /** the variables of [pattern] that [expand] does not know (for the sheet's warning) */
    fun unknownIn(pattern: String): Set<String> = expand(pattern, Context(LocalDateTime.of(2000, 1, 1, 0, 0))).unknown

    private fun value(raw: String, c: Context): String? {
        var name = raw.trim().uppercase(Locale.ROOT)
        var arg: String? = null
        val br = name.indexOf('[')
        if (br > 0 && name.endsWith("]")) { arg = name.substring(br + 1, name.length - 1); name = name.substring(0, br) }
        // darktable's old $(SEQUENCEn)
        if (name.length == 9 && name.startsWith("SEQUENCE") && name[8].isDigit()) { arg = name.substring(8); name = "SEQUENCE" }
        name = name.replace('_', '.')
        val now = c.now
        val photo = c.photoTime ?: c.now
        fun date(t: LocalDateTime, v: String): String? = when (v) {
            "YEAR.SHORT", "SHORT.YEAR" -> pad(t.year % 100, 2)
            "YEAR" -> pad(t.year, 4)
            "MONTH.SHORT" -> t.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            "MONTH.LONG" -> t.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            "MONTH" -> pad(t.monthValue, 2)
            "DAY" -> pad(t.dayOfMonth, 2)
            "HOUR.AMPM" -> pad(if (t.hour % 12 == 0) 12 else t.hour % 12, 2) + (if (t.hour < 12) " AM" else " PM")
            "HOUR" -> pad(t.hour, 2)
            "MINUTE" -> pad(t.minute, 2)
            "SECOND" -> pad(t.second, 2)
            "MSEC" -> pad(t.nano / 1_000_000, 3)
            else -> null
        }
        if (name.startsWith("EXIF.")) {
            date(photo, name.removePrefix("EXIF."))?.let { return it }
            val e = c.exif
            return when (name) {
                "EXIF.ISO" -> e?.iso?.toString().orEmpty()
                "EXIF.APERTURE" -> e?.aperture?.let { "%.1f".format(Locale.ROOT, it) }.orEmpty()
                "EXIF.FOCAL.LENGTH" -> e?.focalLength?.let { "%.0f".format(Locale.ROOT, it) }.orEmpty()
                "EXIF.MAKER" -> e?.camera?.substringBefore(' ').orEmpty()
                "EXIF.MODEL" -> e?.camera?.substringAfter(' ', "").orEmpty()
                "EXIF.LENS" -> e?.lens.orEmpty()
                else -> null
            }
        }
        date(now, name)?.let { return it }
        return when (name) {
            "JOBCODE" -> c.jobcode
            "MAKER" -> c.exif?.camera?.substringBefore(' ').orEmpty()
            "MODEL" -> c.exif?.camera?.substringAfter(' ', "").orEmpty()
            "LENS" -> c.exif?.lens.orEmpty()
            "FILE.NAME", "IMAGE.BASENAME" -> c.fileName.substringBeforeLast('.', c.fileName)
            "FILE.EXTENSION" -> c.fileName.substringAfterLast('.', "")
            "SEQUENCE" -> {
                val parts = arg?.split(',')?.map { it.trim() }.orEmpty()
                val digits = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it > 0 } ?: 4
                val shift = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: 1
                (c.sequence + shift - 1).toString().padStart(digits, '0')
            }
            "CONFLICT" -> if (c.conflict > 0) c.conflict.toString().padStart(arg?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 2, '0') else ""
            else -> null
        }
    }

    /**
     * The film roll's folder for a photo, relative to the app's copy folder: the pattern expanded, with `/` kept as a
     * folder separator. A name that cannot be a folder (empty, `..`, a hidden folder, a path leaving the copy folder)
     * becomes `no_name`, the characters a file name cannot hold become `_`.
     */
    fun rollFolder(pattern: String, c: Context): String {
        val parts = expand(pattern, c).text.split('/', '\\').map { cleanPart(it) }.filter { it.isNotEmpty() && it != "." && it != ".." }
        return parts.joinToString("/").ifEmpty { ImportParams.DEFAULT_JOB }
    }

    /**
     * The name a copied photo gets: its own (keep original filename) or the file pattern's, for [conflict] = 0, 1, 2 ...
     * when the name before it is taken by a different file. A pattern without $(CONFLICT) gets `_2`, `_3` after its name
     * (desktop refuses such an import; a copy here is never refused for a name). A result without an extension gets the
     * original's, as darktable needs it.
     */
    fun fileName(p: ImportParams, c: Context, conflict: Int): String {
        val original = cleanPart(c.fileName).ifEmpty { "photo" }
        if (p.keepOriginalName) return if (conflict == 0) original else numbered(original, conflict + 1)
        val usesConflict = Regex("""\$\(\s*CONFLICT""", RegexOption.IGNORE_CASE).containsMatchIn(p.filePattern)
        var name = cleanPart(expand(p.filePattern, c.copy(conflict = if (usesConflict) conflict else 0)).text)
        if (name.isEmpty()) name = original
        val ext = original.substringAfterLast('.', "")
        if (!name.contains('.') && ext.isNotEmpty()) name = "$name.$ext"
        return if (conflict > 0 && !usesConflict) numbered(name, conflict + 1) else name
    }

    /** `IMG_1.RAF`, 2 gives `IMG_1_2.RAF` */
    fun numbered(name: String, n: Int): String {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) "${name}_$n" else name.substring(0, dot) + "_$n" + name.substring(dot)
    }

    private fun cleanPart(s: String): String =
        s.map { ch -> if (ch == '/' || ch == '\\' || ch == ':' || ch == '*' || ch == '?' || ch == '"' || ch == '<' || ch == '>' || ch == '|' || ch < ' ') '_' else ch }
            .joinToString("").trim().trimStart('.')

    /** the date of the "override today's date" field: `2026-12-06`, `2026-12-06 14:30:00` or EXIF's `2026:12:06 14:30:00`; null when not a date */
    fun parseDate(text: String): LocalDateTime? {
        val m = Regex("""^\s*(\d{4})[-:/.](\d{1,2})[-:/.](\d{1,2})(?:[T\s]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?\s*$""").matchEntire(text) ?: return null
        val g = m.groupValues
        return runCatching {
            LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].ifEmpty { "0" }.toInt(), g[5].ifEmpty { "0" }.toInt(), g[6].ifEmpty { "0" }.toInt())
        }.getOrNull()
    }

    /** a photo's time from EXIF's `2026:12:06 14:30:00` (or ISO `2026-12-06T14:30:00`); null when not a time */
    fun parsePhotoTime(text: String?): LocalDateTime? = text?.let { parseDate(it) }

    /** the time "today" stands for in [p]'s patterns: the override date, or [today] */
    fun today(p: ImportParams, today: LocalDateTime): LocalDateTime =
        if (p.overrideDate) parseDate(p.overrideDateText) ?: today else today
}
