// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Brief P8b: lists the modern (l1) panels show, worked out without drawing so they are tested on the JVM.
 */

/** One history step as the history tab needs it: the instance it changed, its name for the list, on or off. */
data class L1Step(val op: String, val priority: Int, val label: String, val enabled: Boolean)

/** A row of the history tab's "by module" list: every step of one module instance, folded. */
data class L1FoldedRow(
    val op: String,
    val priority: Int,
    val label: String,
    /** how many steps of the history changed this instance (×n) */
    val count: Int,
    /** the newest of them, as a history position (1 = the first step): a tap goes there */
    val latest: Int,
    /** the instance is on after its newest step */
    val enabled: Boolean,
)

object L1HistoryFold {
    /**
     * Brief P8b item 2, "by module": consecutive and repeated steps of the same module instance are one row with ×n,
     * named after the newest of them; the rows are ordered newest first, as the steps list.
     */
    fun byModule(steps: List<L1Step>): List<L1FoldedRow> {
        val rows = LinkedHashMap<Pair<String, Int>, L1FoldedRow>()
        steps.forEachIndexed { i, st ->
            val k = st.op to st.priority
            val before = rows[k]
            rows[k] = L1FoldedRow(st.op, st.priority, st.label, (before?.count ?: 0) + 1, i + 1, st.enabled)
        }
        return rows.values.sortedByDescending { it.latest }
    }

    /** The scrubber's position for a finger at [fraction] (0..1) of its width over a history of [n] steps: 0 = original. */
    fun scrubStep(fraction: Float, n: Int): Int = if (n <= 0) 0 else Math.round(fraction.coerceIn(0f, 1f) * n)
}

/** An entry of "more" (brief P8b item 2); [tab] is the bar tab that makes it leave "more" when on the bar. */
enum class L1MoreItem(private val en: String, val tab: L1Tab?) {
    SNAPSHOTS("snapshots", L1Tab.SNAPSHOTS),
    HISTORY("history", L1Tab.HISTORY),
    STYLES("styles", L1Tab.STYLES),
    MASKS("masks", L1Tab.MASKS),
    COPY("copy", L1Tab.COPY_PASTE),
    SELECTIVE_COPY("selective copy…", L1Tab.COPY_PASTE),
    PASTE("paste", L1Tab.COPY_PASTE),
    SELECTIVE_PASTE("selective paste…", L1Tab.COPY_PASTE),
    PASTE_ONTO("paste onto photos…", L1Tab.COPY_PASTE),
    LAYOUT("module layout", L1Tab.LAYOUT),
    QUICK("quick access", L1Tab.QUICK),
    MODULES("modules", L1Tab.MODULES),
    SETTINGS("settings", null);

    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)
}

data class L1MoreSection(val title: String, val items: List<L1MoreItem>)

object L1More {
    // brief P8b section 5: "more" is the edit menu; versions, export and image information are in the file menu (⋮).
    // History, styles, masks and modules are listed in "workspace" only when taken off the bar.
    private val SECTIONS = listOf(
        "copy & paste" to listOf(L1MoreItem.COPY, L1MoreItem.SELECTIVE_COPY, L1MoreItem.PASTE, L1MoreItem.SELECTIVE_PASTE, L1MoreItem.PASTE_ONTO),
        "workspace" to listOf(L1MoreItem.SNAPSHOTS, L1MoreItem.LAYOUT, L1MoreItem.QUICK, L1MoreItem.SETTINGS,
            L1MoreItem.HISTORY, L1MoreItem.STYLES, L1MoreItem.MASKS, L1MoreItem.MODULES),
    )

    /** "more": what is not on [bar], in its sections (a section left empty is left out). */
    fun sections(bar: List<L1Tab>): List<L1MoreSection> = SECTIONS
        .map { (title, items) -> L1MoreSection(title, items.filter { it.tab == null || it.tab !in bar }) }
        .filter { it.items.isNotEmpty() }
}

/** Brief P8b item 2: the settings page's edits of the bottom bar; each returns a valid bar ([L1Tab.normalize]). */
object L1BarEdit {
    /** Tabs (without "more") still free to add. */
    fun addable(bar: List<L1Tab>): List<L1Tab> = if (bar.size >= L1Tab.MAX_SLOTS) emptyList() else L1Tab.CANDIDATES.filter { it !in bar }

    fun add(bar: List<L1Tab>, t: L1Tab): List<L1Tab> = L1Tab.normalize(bar.dropLast(1) + t)

    fun remove(bar: List<L1Tab>, t: L1Tab): List<L1Tab> = L1Tab.normalize(bar - t)

    /** Move [t] one slot up ([by] -1) or down (+1) among the tabs before "more". */
    fun move(bar: List<L1Tab>, t: L1Tab, by: Int): List<L1Tab> {
        val tabs = bar.filter { it != L1Tab.MORE }.toMutableList()
        val i = tabs.indexOf(t)
        val j = i + by
        if (i < 0 || j !in tabs.indices) return L1Tab.normalize(bar)
        tabs[i] = tabs[j].also { tabs[j] = t }
        return L1Tab.normalize(tabs)
    }
}

/** An entry of the styles grid at one folder level (brief P8b item 4). */
sealed interface L1StyleEntry {
    /** A folder: [path] is the stored prefix (raw segments joined with `|`), [count] the styles under it. */
    data class Folder(val path: String, val label: String, val count: Int) : L1StyleEntry

    /** A style: [name] as stored, [label] its last segment. */
    data class Style(val name: String, val label: String, val favorite: Boolean) : L1StyleEntry
}

object L1StyleTree {
    private fun clean(seg: String) = seg.trim().removePrefix("_builtin_").removePrefix("_l10n_")

    /**
     * The entries of folder [path] (raw segments; empty = the top): favourites first (at the top every favourite,
     * inside a folder the favourites in it), then folders with their count and the styles of this level, in name
     * order (case ignored). darktable's `|` separates folders, as in its styles menu. With a [filter] the matching
     * styles of every folder, flat.
     */
    fun entries(names: List<String>, path: List<String>, favorites: Set<String>, filter: String = ""): List<L1StyleEntry> {
        val q = filter.trim().lowercase()
        fun style(n: String) = L1StyleEntry.Style(n, clean(n.split('|').last()), n in favorites)
        if (q.isNotEmpty()) {
            return names.filter { n -> n.split('|').joinToString(" | ") { clean(it) }.lowercase().contains(q) }
                .sortedWith(compareBy({ it !in favorites }, { clean(it.split('|').last()).lowercase() }, { it }))
                .map { style(it) }
        }
        val inside = names.filter { n -> val raw = n.split('|'); raw.size > path.size && raw.subList(0, path.size) == path }
        val favs = (if (path.isEmpty()) names.filter { it in favorites } else inside.filter { it in favorites && it.split('|').size == path.size + 1 })
            .sortedBy { clean(it.split('|').last()).lowercase() }
        val folders = LinkedHashMap<String, Int>()
        val leaves = ArrayList<String>()
        for (n in inside) {
            val raw = n.split('|')
            if (raw.size == path.size + 1) leaves += n
            else folders[raw[path.size]] = (folders[raw[path.size]] ?: 0) + 1
        }
        val rest = folders.entries.map { (seg, count) -> L1StyleEntry.Folder((path + seg).joinToString("|"), clean(seg), count) } +
            leaves.filter { it !in favs }.map { style(it) }
        return favs.map { style(it) } + rest.sortedWith(compareBy({ entryLabel(it).lowercase() }, { entryLabel(it) }))
    }

    private fun entryLabel(e: L1StyleEntry) = when (e) { is L1StyleEntry.Folder -> e.label; is L1StyleEntry.Style -> e.label }

    /** The raw segments of a folder's [L1StyleEntry.Folder.path]. */
    fun segments(path: String): List<String> = if (path.isEmpty()) emptyList() else path.split('|')
}

/** Brief P8b item 4: the style thumbnails' cache key: the style, the photo, and the state of its edit. */
object L1StyleKeys {
    /**
     * [photo]: the photo's file (and version); [edit]: a hash of the edit's state (history end, items, every
     * module's parameters): a change of any of them asks for a new thumbnail.
     */
    fun key(style: String, photo: String, edit: Int): String = "$photo\u0000$style\u0000${Integer.toHexString(edit)}"

    /** The edit's state as a number: the history's end and items and the modules (with their parameters). */
    fun editHash(historyEnd: Int, items: List<Any>, modules: List<Any>): Int = 31 * (31 * historyEnd + items.hashCode()) + modules.hashCode()
}
