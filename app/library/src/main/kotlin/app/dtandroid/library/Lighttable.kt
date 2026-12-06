// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.util.Locale

/**
 * Brief P8a-2: the lighttable's collection, filters and sort, as darktable's collections module, top bar filters and
 * sort (user manual: lighttable › collections, collection filters). Pure functions over the index's rows, so every rule
 * is unit-tested without Android.
 */

/** Brief P8f item 2: the groups of darktable's collections module property list (manual: collections module). */
enum class CollectionGroup(val label: String) {
    FILES("files"), METADATA("metadata"), TIMES("times"), CAPTURE("capture details"), DARKTABLE("darktable"), SOURCES("sources"),
}

/**
 * darktable's collection properties (manual: collections module), one rule each, in desktop's groups. Brief P8f item 2
 * added film roll, filename, title, description, import and modification date, aperture, exposure, focal length, ISO,
 * history and grouping. [key] is what a saved collection stores: never change one.
 */
enum class CollectionKind(val key: String, val label: String, val group: CollectionGroup) {
    FILM_ROLL("filmroll", "film roll", CollectionGroup.FILES),
    FOLDER("folder", "folder", CollectionGroup.FILES),
    FILENAME("filename", "filename", CollectionGroup.FILES),
    FORMAT("format", "format", CollectionGroup.FILES),
    TAG("tag", "tag", CollectionGroup.METADATA),
    COLOR_LABEL("label", "color label", CollectionGroup.METADATA),
    RATING("rating", "rating", CollectionGroup.METADATA),
    TITLE("title", "title", CollectionGroup.METADATA),
    DESCRIPTION("description", "description", CollectionGroup.METADATA),
    DATE_TAKEN("date", "capture date", CollectionGroup.TIMES),
    IMPORT_DATE("import", "import date", CollectionGroup.TIMES),
    MODIFIED("modified", "modification date", CollectionGroup.TIMES),
    CAMERA("camera", "camera", CollectionGroup.CAPTURE),
    LENS("lens", "lens", CollectionGroup.CAPTURE),
    APERTURE("aperture", "aperture", CollectionGroup.CAPTURE),
    EXPOSURE("exposure", "exposure", CollectionGroup.CAPTURE),
    FOCAL_LENGTH("focal", "focal length", CollectionGroup.CAPTURE),
    ISO("iso", "ISO", CollectionGroup.CAPTURE),
    HISTORY("history", "history", CollectionGroup.DARKTABLE),
    GROUPING("grouping", "grouping", CollectionGroup.DARKTABLE),
    LPL("lpl", "LightPhotoLibrary", CollectionGroup.SOURCES);

    /** dates: the value list is a year › month › day tree */
    val isDate get() = this == DATE_TAKEN || this == IMPORT_DATE || this == MODIFIED

    /** The values a photo has for this property (what the value list counts; dates as `YYYY:MM:DD`). */
    fun valuesOf(img: LibraryImage): List<String> = when (this) {
        FILM_ROLL, FOLDER -> listOf(img.rollFolder)
        FILENAME -> listOf(img.fileName)
        FORMAT -> listOf(img.format)
        TAG -> img.tags
        COLOR_LABEL -> (0..4).filter { img.colorLabels and (1 shl it) != 0 }.map { it.toString() }
        RATING -> listOf(img.rating.toString())
        TITLE -> listOfNotNull(img.title?.takeIf { it.isNotBlank() })
        DESCRIPTION -> listOfNotNull(img.description?.takeIf { it.isNotBlank() })
        DATE_TAKEN -> listOfNotNull(img.dateTaken?.take(10))
        IMPORT_DATE -> listOfNotNull(dayOf(img.added))
        MODIFIED -> listOfNotNull(dayOf(maxOf(img.xmpMtime, img.fileMtime)))
        CAMERA -> listOfNotNull(img.camera)
        LENS -> listOfNotNull(img.lens)
        APERTURE -> listOfNotNull(img.aperture?.let { String.format(Locale.ROOT, "f/%.1f", it) })
        EXPOSURE -> listOfNotNull(img.exposureTime?.let { exposureWords(it) })
        FOCAL_LENGTH -> listOfNotNull(img.focalLength?.let { String.format(Locale.ROOT, "%.0f mm", it) })
        ISO -> listOfNotNull(img.iso?.toString())
        HISTORY -> listOf(if (img.edited) HISTORY_ALTERED else HISTORY_BASIC)
        GROUPING -> listOf(if (img.version == 0) GROUP_ORIGINAL else GROUP_DUPLICATE)
        LPL -> listOfNotNull((img.source as? PhotoSourceKind.Lpl)?.server)
    }

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }

        const val HISTORY_BASIC = "basic"
        const val HISTORY_ALTERED = "altered"
        const val GROUP_ORIGINAL = "original"
        const val GROUP_DUPLICATE = "duplicate"

        /** a time (ms since 1970) as the day `YYYY:MM:DD` in the phone's time zone; null for 0 (not known) */
        fun dayOf(ms: Long): String? = if (ms <= 0) null else
            java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .let { String.format(Locale.ROOT, "%04d:%02d:%02d", it.year, it.monthValue, it.dayOfMonth) }

        fun exposureWords(s: Double): String = if (s < 1.0) "1/${Math.round(1.0 / s)}" else String.format(Locale.ROOT, "%.1f″", s)
    }
}

/**
 * Brief P8f item 2: how a rule combines with the rules above it, as darktable's collections module: narrow down the search
 * (and), add more images (or), exclude images (except). The first rule's mode is not used.
 */
enum class RuleMode(val key: String, val label: String, val word: String) {
    AND("and", "narrow down search", "and"),
    OR("or", "add more images", "or"),
    EXCEPT("except", "exclude images", "except");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: AND }
}

/**
 * One rule: [kind] and [value], combined with the rules above by [mode]. Values: FOLDER a path (the folder and those below
 * it, as darktable's folder tree); FILM_ROLL a folder (that folder only); FILENAME a name, `%` matching any text; dates
 * `YYYY`, `YYYY:MM` or `YYYY:MM:DD` (EXIF form); TAG a hierarchical name (`a|b` matches `a|b` and `a|b|c`); RATING `-1`..`5`
 * (exactly); COLOR_LABEL `0`..`4`; FORMAT an extension; LPL a server key, or [LPL_ANY] for every LightPhotoLibrary photo;
 * the others one of [CollectionKind.valuesOf]. An empty value matches every photo that has the property (and, for FOLDER,
 * every photo).
 */
data class CollectionRule(val kind: CollectionKind, val value: String = "", val mode: RuleMode = RuleMode.AND) {
    fun matches(img: LibraryImage): Boolean = when (kind) {
        // brief P9d: a collection saved before it holds the photo's directory on the phone: still found
        CollectionKind.FOLDER -> value.isEmpty() || img.rollFolder.let { it == value || it.startsWith("$value/") } || img.folder == value || img.folder.startsWith("$value/")
        CollectionKind.FILM_ROLL -> value.isEmpty() || img.rollFolder == value || img.folder == value
        CollectionKind.DATE_TAKEN -> img.dateTaken?.let { dateMatches(it, value) } == true
        CollectionKind.IMPORT_DATE, CollectionKind.MODIFIED -> kind.valuesOf(img).firstOrNull()?.let { dateMatches(it, value) } == true
        CollectionKind.TAG -> if (value.isEmpty()) img.tags.isNotEmpty() else img.tags.any { it == value || it.startsWith("$value|") }
        CollectionKind.RATING -> value.isEmpty() || img.rating == value.toIntOrNull()
        CollectionKind.COLOR_LABEL -> value.toIntOrNull()?.let { img.colorLabels and (1 shl it) != 0 } ?: (img.colorLabels != 0)
        CollectionKind.FORMAT -> value.isEmpty() || img.format.equals(value, ignoreCase = true)
        CollectionKind.FILENAME -> value.isEmpty() || wildcard(value).matches(img.fileName)
        CollectionKind.LPL -> (img.source as? PhotoSourceKind.Lpl)?.let { value.isEmpty() || value == LPL_ANY || it.server == value } == true
        else -> kind.valuesOf(img).let { v -> if (value.isEmpty()) v.isNotEmpty() else value in v }
    }

    /** Text for the recent collections list ("folder DCIM/Camera", "or camera Fuji"). */
    fun describe(): String = (if (mode == RuleMode.AND) "" else "${mode.word} ") +
        if (value.isEmpty()) kind.label else "${kind.label} ${if (kind == CollectionKind.FOLDER || kind == CollectionKind.FILM_ROLL) value.substringAfterLast('/') else value}"

    companion object {
        const val LPL_ANY = "*"
        private val DATE_SEPARATORS = setOf(':', ' ', '-', 'T')

        private fun dateMatches(d: String, value: String) = value.isEmpty() || d == value || d.startsWith(value) && d.getOrNull(value.length) in DATE_SEPARATORS

        private fun wildcard(v: String) = Regex(v.split('%').joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    }
}

/**
 * The collection: the first [rule] and up to [MAX_NARROW] more rules ([narrow]), each combined with what the rules above
 * give by its [CollectionRule.mode], from the top down, as darktable's collections module (brief P8f item 2; P8a-2 had
 * "narrow down" only).
 */
data class Collection(val rule: CollectionRule = CollectionRule(CollectionKind.FOLDER), val narrow: List<CollectionRule> = emptyList()) {
    init { require(narrow.size <= MAX_NARROW) { "at most ${MAX_NARROW + 1} rules" } }

    val rules: List<CollectionRule> get() = listOf(rule) + narrow

    fun matches(img: LibraryImage): Boolean {
        var m = rule.matches(img)
        for (r in narrow) m = when (r.mode) {
            RuleMode.AND -> m && r.matches(img)
            RuleMode.OR -> m || r.matches(img)
            RuleMode.EXCEPT -> m && !r.matches(img)
        }
        return m
    }

    fun describe() = rules.joinToString(" · ") { it.describe() }

    companion object {
        /** darktable allows 10 rules */
        const val MAX_NARROW = 9

        /**
         * A stored collection: its rules as (kind key, value, mode key). A rule without a mode (saved before brief P8f) is
         * "narrow down" (and), as it was then; unknown kinds are dropped; null when no rule is left.
         */
        fun fromSaved(rules: List<Triple<String?, String?, String?>>): Collection? {
            val r = rules.mapNotNull { (k, v, m) -> CollectionKind.of(k ?: return@mapNotNull null)?.let { CollectionRule(it, v.orEmpty(), RuleMode.of(m)) } }
            if (r.isEmpty()) return null
            return Collection(r[0], r.drop(1).take(MAX_NARROW))
        }
    }
}

/** Brief P8f item 2: dates as darktable's year › month › day tree, with counts. [value] is the rule value (`YYYY:MM`). */
data class DateNode(val value: String, val label: String, val count: Int, val children: List<DateNode>)

/** The tree of `YYYY:MM:DD` values with their counts (other values are left out). */
fun dateTree(values: List<Pair<String, Int>>): List<DateNode> {
    val days = values.filter { it.first.length >= 10 }
    return days.groupBy { it.first.take(4) }.toSortedMap().map { (y, ys) ->
        val months = ys.groupBy { it.first.take(7) }.toSortedMap().map { (m, ms) ->
            val d = ms.groupBy { it.first.take(10) }.toSortedMap().map { (day, ds) -> DateNode(day, day.substring(8, 10), ds.sumOf { it.second }, emptyList()) }
            DateNode(m, m.substring(5, 7), ms.sumOf { it.second }, d)
        }
        DateNode(y, y, ys.sumOf { it.second }, months)
    }
}

/**
 * darktable's rating filter (manual: collection filters › rating): a range over rejected (-1), not rated (0) and 1..5
 * stars, both ends included. The named ranges are desktop's presets; brief P8f item 1 added any other range ([Range]).
 */
sealed interface RatingFilter {
    val min: Int
    val max: Int
    fun matches(rating: Int): Boolean = rating in min..max
    val label: String

    data object All : RatingFilter { override val min = -1; override val max = 5; override val label = "all" }
    data object AllExceptRejected : RatingFilter { override val min = 0; override val max = 5; override val label = "all except rejected" }
    data object RejectedOnly : RatingFilter { override val min = -1; override val max = -1; override val label = "rejected only" }
    data object UnstarredOnly : RatingFilter { override val min = 0; override val max = 0; override val label = "not rated only" }
    /** ★n and better */
    data class AtLeast(val stars: Int) : RatingFilter {
        init { require(stars in 1..5) }
        override val min get() = stars
        override val max get() = 5
        override val label get() = "★".repeat(stars) + if (stars < 5) "+" else ""
    }
    /** any other range (drawn across the range widget) */
    data class Range(override val min: Int, override val max: Int) : RatingFilter {
        init { require(min in -1..5 && max in min..5) }
        override val label get() = if (min == max) word(min) else "${word(min)} – ${word(max)}"
    }

    companion object {
        // brief P9a: lazy. Built eagerly, the list could hold null: when a nested object (All, …) is the first class touched,
        // its initialisation starts this companion's before the object itself is set (it depended on which test ran first;
        // with the shared-review tests moved to :lpl-ui, 50 lighttable screenshot tests met it: NullPointerException in [of])
        val CHOICES: List<RatingFilter> by lazy { listOf(All, AllExceptRejected, RejectedOnly, UnstarredOnly) + (1..5).map { AtLeast(it) } }

        /** the preset for [min]..[max] when there is one, else a [Range] (the ends in either order) */
        fun of(min: Int, max: Int): RatingFilter {
            val lo = minOf(min, max).coerceIn(-1, 5); val hi = maxOf(min, max).coerceIn(-1, 5)
            return CHOICES.firstOrNull { it.min == lo && it.max == hi } ?: Range(lo, hi)
        }

        fun word(r: Int) = when { r < 0 -> "rejected"; r == 0 -> "not rated"; else -> "★$r" }
    }
}

/** Brief P8f item 1: the properties a rule of the collection filters can have (manual: collection filters). */
enum class FilterProp(val key: String, val label: String) {
    RATING("rating", "rating"),
    COLOR_LABEL("labels", "color label"),
    FILE_TYPE("filetype", "file type"),
    TEXT("search", "text search"),
    DATE_TAKEN("date", "date taken"),
    CAMERA("camera", "camera"),
    LENS("lens", "lens"),
    TAG("tag", "tag"),
    ISO("iso", "ISO");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } }
}

/**
 * Brief P8f item 1: one rule of darktable's collection filters, switched [on] or off. RATING: [min]..[max] (see
 * [RatingFilter]); COLOR_LABEL: [labels] (bit set, 0 red .. 4 purple; none = no filter), [allLabels] darktable's "and"
 * (every label), else "or" (any); FILE_TYPE: [value] [FILE_RAW], [FILE_NON_RAW] or an extension; TEXT: words found in the
 * file name, folder, tags, title, description, camera or lens; DATE_TAKEN: `YYYY`, `YYYY:MM` or `YYYY:MM:DD`; CAMERA, LENS,
 * ISO: one value; TAG: a tag and those below it. An empty [value] lets every photo through.
 */
data class FilterRule(
    val prop: FilterProp,
    val on: Boolean = true,
    val value: String = "",
    val min: Int = -1,
    val max: Int = 5,
    val labels: Int = 0,
    val allLabels: Boolean = false,
) {
    val rating: RatingFilter get() = RatingFilter.of(min, max)

    fun matches(img: LibraryImage): Boolean = !on || when (prop) {
        FilterProp.RATING -> img.rating in min..max
        FilterProp.COLOR_LABEL -> labels == 0 || if (allLabels) img.colorLabels and labels == labels else img.colorLabels and labels != 0
        FilterProp.FILE_TYPE -> when (value) {
            "" -> true
            FILE_RAW -> RawFormats.isRaw(img.format)
            FILE_NON_RAW -> !RawFormats.isRaw(img.format)
            else -> img.format.equals(value, ignoreCase = true)
        }
        FilterProp.TEXT -> value.isBlank() || value.trim().split(Regex("\\s+")).all { w ->
            listOfNotNull(img.fileName, img.rollFolder, img.title, img.description, img.camera, img.lens).any { it.contains(w, ignoreCase = true) } ||
                img.tags.any { it.contains(w, ignoreCase = true) }
        }
        FilterProp.DATE_TAKEN -> value.isEmpty() || CollectionRule(CollectionKind.DATE_TAKEN, value).matches(img)
        FilterProp.CAMERA -> value.isEmpty() || img.camera == value
        FilterProp.LENS -> value.isEmpty() || img.lens == value
        FilterProp.TAG -> value.isEmpty() || CollectionRule(CollectionKind.TAG, value).matches(img)
        FilterProp.ISO -> value.isEmpty() || img.iso?.toString() == value
    }

    companion object {
        const val FILE_RAW = "raw"
        const val FILE_NON_RAW = "nonraw"

        /** a new rule of [p] as desktop adds it: rating "all except rejected", the others letting everything through */
        fun new(p: FilterProp) = if (p == FilterProp.RATING) FilterRule(p, min = 0, max = 5) else FilterRule(p)
    }
}

/**
 * The collection filters (brief P8f item 1: desktop's rules; P8a-2/P8d had a fixed rating and label filter): a photo
 * passes when it passes every rule that is on. Default: one rating rule, "all except rejected", as desktop's.
 */
data class Filters(val rules: List<FilterRule> = DEFAULT_RULES) {
    /** The P8a-2 form: a rating filter and colour labels. */
    constructor(rating: RatingFilter, labels: Int = 0, allLabels: Boolean = false) : this(
        listOf(FilterRule(FilterProp.RATING, min = rating.min, max = rating.max)) +
            if (labels != 0) listOf(FilterRule(FilterProp.COLOR_LABEL, labels = labels, allLabels = allLabels)) else emptyList(),
    )

    fun matches(img: LibraryImage): Boolean = rules.all { it.matches(img) }

    /** the rating of the first rating rule that is on; [RatingFilter.All] without one */
    val rating: RatingFilter get() = rules.firstOrNull { it.on && it.prop == FilterProp.RATING }?.rating ?: RatingFilter.All
    /** the labels of the first colour label rule that is on (0: none) */
    val labels: Int get() = rules.firstOrNull { it.on && it.prop == FilterProp.COLOR_LABEL }?.labels ?: 0
    val allLabels: Boolean get() = rules.firstOrNull { it.on && it.prop == FilterProp.COLOR_LABEL }?.allLabels ?: false

    fun set(i: Int, r: FilterRule) = copy(rules = rules.mapIndexed { j, o -> if (j == i) r else o })
    fun remove(i: Int) = copy(rules = rules.filterIndexed { j, _ -> j != i })
    fun add(r: FilterRule) = if (rules.size >= MAX_RULES) this else copy(rules = rules + r)

    /** the first rating rule set to [r] (one is added when there is none) */
    fun withRating(r: RatingFilter): Filters {
        val i = rules.indexOfFirst { it.prop == FilterProp.RATING }
        return if (i < 0) add(FilterRule(FilterProp.RATING, min = r.min, max = r.max)) else set(i, rules[i].copy(on = true, min = r.min, max = r.max))
    }

    /** [label] switched in the first colour label rule (one is added when there is none) */
    fun toggleLabel(label: Int): Filters {
        val i = rules.indexOfFirst { it.prop == FilterProp.COLOR_LABEL }
        return if (i < 0) add(FilterRule(FilterProp.COLOR_LABEL, labels = 1 shl label)) else set(i, rules[i].copy(labels = rules[i].labels xor (1 shl label)))
    }

    companion object {
        val DEFAULT_RULES = listOf(FilterRule(FilterProp.RATING, min = 0, max = 5))
        const val MAX_RULES = 10
    }
}

/**
 * Brief P8f item 6: raw or not, as darktable's `dt_imageio_is_raw` sees it by extension: the image formats the app
 * imports ([LibraryScanner.IMAGE_EXTENSIONS]) other than the non-raw ones (JPEG, PNG, TIFF, WebP, AVIF, HEIF, JPEG XL,
 * OpenEXR, PFM, Radiance HDR, JPEG 2000). Used by "ignore non-raw files" and the "file type" filter.
 */
object RawFormats {
    val NON_RAW = setOf("jpg", "jpeg", "png", "tif", "tiff", "webp", "avif", "heic", "heif", "jxl", "exr", "pfm", "hdr", "j2k", "jp2")

    /** [nameOrExtension]: a file name (`IMG_1.CR2`) or its extension (`cr2`) */
    fun isRaw(nameOrExtension: String): Boolean {
        val e = nameOrExtension.substringAfterLast('.').lowercase(Locale.ROOT)
        return e in LibraryScanner.IMAGE_EXTENSIONS && e !in NON_RAW
    }
}

/** darktable's sort keys (manual: lighttable › sort). */
enum class SortKey(val key: String, val label: String) {
    FILENAME("filename", "filename"),
    CAPTURE_TIME("capture", "capture time"),
    IMPORT_TIME("import", "import time"),
    MODIFIED("modified", "last modification"),
    RATING("rating", "rating"),
    COLOR_LABEL("label", "color label"),
    CAMERA("camera", "camera"),
    LENS("lens", "lens"),
    APERTURE("aperture", "aperture"),
    EXPOSURE("exposure", "exposure"),
    FOCAL_LENGTH("focal", "focal length"),
    ISO("iso", "ISO"),
    ASPECT_RATIO("aspect", "aspect ratio"),
    GROUP("group", "group"),
    TAG("tag", "tag");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

data class SortLevel(val key: SortKey, val descending: Boolean = false)

/**
 * The sort: up to three levels, each ascending or descending; ties keep the index's order (the sort is stable). Photos
 * without a value for a key come last in either direction, as darktable puts empty values at the end. [groupDuplicates]:
 * versions are shown right after their original (version 0), whatever the sort says about them.
 */
data class Sort(val levels: List<SortLevel> = listOf(SortLevel(SortKey.FILENAME)), val groupDuplicates: Boolean = false) {
    init { require(levels.size in 1..MAX_LEVELS) { "1 to $MAX_LEVELS sort levels" } }

    fun apply(rows: List<LibraryImage>): List<LibraryImage> {
        val sorted = rows.sortedWith(comparator())
        if (!groupDuplicates) return sorted
        // versions follow their original in the position the original took
        val byPath = sorted.groupBy { it.path }
        val out = ArrayList<LibraryImage>(sorted.size)
        val done = HashSet<String>()
        for (r in sorted) {
            if (!done.add(r.path)) continue
            val group = byPath.getValue(r.path)
            out += group.sortedBy { it.version }
        }
        return out
    }

    fun comparator(): Comparator<LibraryImage> = Comparator { a, b ->
        for (l in levels) {
            val c = compareKey(l.key, a, b, l.descending)
            if (c != 0) return@Comparator c
        }
        0
    }

    fun describe() = levels.joinToString(", ") { it.key.label + if (it.descending) " ↓" else " ↑" }

    companion object {
        const val MAX_LEVELS = 3

        private fun <T : Comparable<T>> nullsLast(x: T?, y: T?, desc: Boolean): Int = when {
            x == null && y == null -> 0
            x == null -> 1
            y == null -> -1
            else -> if (desc) y.compareTo(x) else x.compareTo(y)
        }

        private fun lower(s: String?) = s?.lowercase(Locale.ROOT)

        /** darktable sorts colour labels by the lowest label carried; unlabelled photos last */
        private fun firstLabel(m: Int): Int? = (0..4).firstOrNull { m and (1 shl it) != 0 }

        private fun aspect(i: LibraryImage): Double? {
            val w = i.width ?: return null; val h = i.height ?: return null
            return if (w > 0 && h > 0) w.toDouble() / h else null
        }

        fun compareKey(k: SortKey, a: LibraryImage, b: LibraryImage, desc: Boolean): Int = when (k) {
            SortKey.FILENAME -> nullsLast(lower(a.fileName), lower(b.fileName), desc).let { if (it != 0) it else nullsLast(a.version, b.version, desc) }
            SortKey.CAPTURE_TIME -> nullsLast(a.dateTaken, b.dateTaken, desc)
            SortKey.IMPORT_TIME -> nullsLast(a.added, b.added, desc)
            SortKey.MODIFIED -> nullsLast(maxOf(a.xmpMtime, a.fileMtime), maxOf(b.xmpMtime, b.fileMtime), desc)
            SortKey.RATING -> nullsLast(a.rating, b.rating, desc)
            SortKey.COLOR_LABEL -> nullsLast(firstLabel(a.colorLabels), firstLabel(b.colorLabels), desc)
            SortKey.CAMERA -> nullsLast(lower(a.camera), lower(b.camera), desc)
            SortKey.LENS -> nullsLast(lower(a.lens), lower(b.lens), desc)
            SortKey.APERTURE -> nullsLast(a.aperture, b.aperture, desc)
            SortKey.EXPOSURE -> nullsLast(a.exposureTime, b.exposureTime, desc)
            SortKey.FOCAL_LENGTH -> nullsLast(a.focalLength, b.focalLength, desc)
            SortKey.ISO -> nullsLast(a.iso, b.iso, desc)
            SortKey.ASPECT_RATIO -> nullsLast(aspect(a), aspect(b), desc)
            // the phone groups only duplicates (versions): the group is the photo's file
            SortKey.GROUP -> nullsLast(a.path, b.path, desc)
            SortKey.TAG -> nullsLast(a.tags.minOrNull()?.lowercase(Locale.ROOT), b.tags.minOrNull()?.lowercase(Locale.ROOT), desc)
        }
    }
}

/** What the lighttable shows: [collection] filtered by [filters], ordered by [sort]. */
fun lighttableRows(rows: List<LibraryImage>, collection: Collection, filters: Filters, sort: Sort): List<LibraryImage> =
    sort.apply(rows.filter { collection.matches(it) && filters.matches(it) })

/** darktable's "recently used collections": the last [max], newest first, each once (with its sort). */
data class RecentCollection(val collection: Collection, val sort: Sort)

class RecentCollections(val max: Int = 10) {
    private val list = ArrayList<RecentCollection>()

    val items: List<RecentCollection> get() = list.toList()

    fun use(c: RecentCollection) {
        list.removeAll { it.collection == c.collection }
        list.add(0, c)
        while (list.size > max) list.removeAt(list.size - 1)
    }

    fun restore(items: List<RecentCollection>) { list.clear(); items.take(max).forEach { list += it } }
}

/** The folder tree of darktable's folder collection: every folder with photos and those above it, with counts below. */
data class FolderNode(val path: String, val name: String, val count: Int, val children: List<FolderNode>,
                      /** brief P9i: the photos of the folder and below by file format ("dng" to 12), for the folder's sheet */
                      val formats: Map<String, Int> = emptyMap()) {
    /** "12 dng · 35 jpg": raw formats first, then by name */
    val formatLine: String get() = formats.entries.sortedWith(compareBy({ !RawFormats.isRaw("x." + it.key) }, { it.key })).joinToString(" · ") { "${it.value} ${it.key}" }
}

fun folderTree(rows: List<LibraryImage>, roots: List<String>): List<FolderNode> {
    val counts = HashMap<String, Int>()
    val formats = HashMap<String, HashMap<String, Int>>()
    for (r in rows) if (r.version == 0) {
        counts[r.rollFolder] = (counts[r.rollFolder] ?: 0) + 1
        formats.getOrPut(r.rollFolder) { HashMap() }.merge(r.format, 1, Int::plus)
    }
    fun node(path: String): FolderNode {
        val prefix = "$path/"
        val direct = counts.keys.filter { it.startsWith(prefix) }.map { prefix + it.removePrefix(prefix).substringBefore('/') }.distinct().sorted()
        val kids = direct.map { node(it) }
        val f = HashMap<String, Int>(formats[path].orEmpty())
        for (k in kids) for ((ext, n) in k.formats) f.merge(ext, n, Int::plus)
        return FolderNode(path, path.substringAfterLast('/'), (counts[path] ?: 0) + kids.sumOf { it.count }, kids, f)
    }
    return roots.sorted().map { node(it) }
}
