// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Brief P8b: lists the lightcraft-style (l1) panels show, worked out without drawing so they are tested on the JVM.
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
enum class L1MoreItem(val label: String, val tab: L1Tab?) {
    SNAPSHOTS("snapshots", L1Tab.SNAPSHOTS),
    VERSIONS("versions", L1Tab.VERSIONS),
    EXPORT("export", L1Tab.EXPORT),
    INFO("image information", null),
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
    SETTINGS("settings", null),
}

data class L1MoreSection(val title: String, val items: List<L1MoreItem>)

object L1More {
    private val SECTIONS = listOf(
        "this photo" to listOf(L1MoreItem.SNAPSHOTS, L1MoreItem.VERSIONS, L1MoreItem.EXPORT, L1MoreItem.INFO,
            L1MoreItem.HISTORY, L1MoreItem.STYLES, L1MoreItem.MASKS),
        "copy & paste" to listOf(L1MoreItem.COPY, L1MoreItem.SELECTIVE_COPY, L1MoreItem.PASTE, L1MoreItem.SELECTIVE_PASTE, L1MoreItem.PASTE_ONTO),
        "workspace" to listOf(L1MoreItem.LAYOUT, L1MoreItem.QUICK, L1MoreItem.SETTINGS, L1MoreItem.MODULES),
    )

    /** "more": what is not on [bar], in its three sections (a section left empty is left out). */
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
