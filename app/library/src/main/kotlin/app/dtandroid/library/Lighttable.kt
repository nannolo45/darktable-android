// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.util.Locale

/**
 * Brief P8a-2: the lighttable's collection, filters and sort, as darktable's collections module, top bar filters and
 * sort (user manual: lighttable › collections, collection filters). Pure functions over the index's rows, so every rule
 * is unit-tested without Android.
 */

/** darktable's collection properties the phone offers (manual: collections module), one rule each. */
enum class CollectionKind(val key: String, val label: String) {
    FOLDER("folder", "folder"),
    DATE_TAKEN("date", "date taken"),
    CAMERA("camera", "camera"),
    LENS("lens", "lens"),
    TAG("tag", "tag"),
    RATING("rating", "rating"),
    COLOR_LABEL("label", "color label"),
    FORMAT("format", "format"),
    LPL("lpl", "LightPhotoLibrary");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/**
 * One rule: [kind] and [value]. Values: FOLDER a path (the folder and those below it, as darktable's folder tree); DATE_TAKEN
 * `YYYY`, `YYYY:MM` or `YYYY:MM:DD` (EXIF form); TAG a hierarchical name (`a|b` matches `a|b` and `a|b|c`); RATING `-1`..`5`
 * (exactly); COLOR_LABEL `0`..`4`; FORMAT an extension; LPL a server key, or [LPL_ANY] for every LightPhotoLibrary photo.
 * An empty value matches every photo that has the property (and, for FOLDER, every photo).
 */
data class CollectionRule(val kind: CollectionKind, val value: String = "") {
    fun matches(img: LibraryImage): Boolean = when (kind) {
        CollectionKind.FOLDER -> value.isEmpty() || img.folder == value || img.folder.startsWith("$value/")
        CollectionKind.DATE_TAKEN -> img.dateTaken?.let { d -> value.isEmpty() || d == value || d.startsWith(value) && d.getOrNull(value.length) in DATE_SEPARATORS } == true
        CollectionKind.CAMERA -> img.camera != null && (value.isEmpty() || img.camera == value)
        CollectionKind.LENS -> img.lens != null && (value.isEmpty() || img.lens == value)
        CollectionKind.TAG -> if (value.isEmpty()) img.tags.isNotEmpty() else img.tags.any { it == value || it.startsWith("$value|") }
        CollectionKind.RATING -> value.isEmpty() || img.rating == value.toIntOrNull()
        CollectionKind.COLOR_LABEL -> value.toIntOrNull()?.let { img.colorLabels and (1 shl it) != 0 } ?: (img.colorLabels != 0)
        CollectionKind.FORMAT -> value.isEmpty() || img.format.equals(value, ignoreCase = true)
        CollectionKind.LPL -> (img.source as? PhotoSourceKind.Lpl)?.let { value.isEmpty() || value == LPL_ANY || it.server == value } == true
    }

    /** Text for the recent collections list ("folder DCIM/Camera"). */
    fun describe(): String = if (value.isEmpty()) kind.label else "${kind.label} ${if (kind == CollectionKind.FOLDER) value.substringAfterLast('/') else value}"

    companion object {
        const val LPL_ANY = "*"
        private val DATE_SEPARATORS = setOf(':', ' ', '-', 'T')
    }
}

/** The collection: one rule and up to two "narrow down" rules, combined with and (brief P8a-2). */
data class Collection(val rule: CollectionRule = CollectionRule(CollectionKind.FOLDER), val narrow: List<CollectionRule> = emptyList()) {
    init { require(narrow.size <= MAX_NARROW) { "at most $MAX_NARROW narrowing rules" } }

    fun matches(img: LibraryImage) = rule.matches(img) && narrow.all { it.matches(img) }

    fun describe() = (listOf(rule) + narrow).joinToString(" · ") { it.describe() }

    companion object { const val MAX_NARROW = 2 }
}

/** darktable's rating filter of the top bar (manual: collection filters › rating). */
sealed interface RatingFilter {
    fun matches(rating: Int): Boolean
    val label: String

    data object All : RatingFilter { override fun matches(rating: Int) = true; override val label = "all" }
    data object AllExceptRejected : RatingFilter { override fun matches(rating: Int) = rating >= 0; override val label = "all except rejected" }
    data object RejectedOnly : RatingFilter { override fun matches(rating: Int) = rating < 0; override val label = "rejected only" }
    data object UnstarredOnly : RatingFilter { override fun matches(rating: Int) = rating == 0; override val label = "not rated only" }
    /** ★n and better */
    data class AtLeast(val stars: Int) : RatingFilter {
        init { require(stars in 1..5) }
        override fun matches(rating: Int) = rating >= stars
        override val label get() = "★".repeat(stars) + if (stars < 5) "+" else ""
    }

    companion object {
        val CHOICES: List<RatingFilter> = listOf(All, AllExceptRejected, RejectedOnly, UnstarredOnly) + (1..5).map { AtLeast(it) }
    }
}

/**
 * The top bar's filters: rating and colour labels. [labels] is the set of labels switched on (bit set, 0 red .. 4
 * purple); none = no label filter. [allLabels]: the photo must carry every label switched on (darktable's "and"), else
 * any of them ("or").
 */
data class Filters(val rating: RatingFilter = RatingFilter.AllExceptRejected, val labels: Int = 0, val allLabels: Boolean = false) {
    fun matches(img: LibraryImage): Boolean {
        if (!rating.matches(img.rating)) return false
        if (labels == 0) return true
        return if (allLabels) img.colorLabels and labels == labels else img.colorLabels and labels != 0
    }

    fun toggleLabel(label: Int) = copy(labels = labels xor (1 shl label))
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
data class FolderNode(val path: String, val name: String, val count: Int, val children: List<FolderNode>)

fun folderTree(rows: List<LibraryImage>, roots: List<String>): List<FolderNode> {
    val counts = HashMap<String, Int>()
    for (r in rows) if (r.version == 0) counts[r.folder] = (counts[r.folder] ?: 0) + 1
    fun node(path: String): FolderNode {
        val prefix = "$path/"
        val direct = counts.keys.filter { it.startsWith(prefix) }.map { prefix + it.removePrefix(prefix).substringBefore('/') }.distinct().sorted()
        val kids = direct.map { node(it) }
        return FolderNode(path, path.substringAfterLast('/'), (counts[path] ?: 0) + kids.sumOf { it.count }, kids)
    }
    return roots.sorted().map { node(it) }
}
