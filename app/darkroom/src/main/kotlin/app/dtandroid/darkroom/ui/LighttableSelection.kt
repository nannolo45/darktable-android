// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

/**
 * Brief P8f item 4: the lighttable's selection as desktop darktable's: a tap selects only that photo, a tap on the photo
 * already selected (or a double tap) opens it in the darkroom; multi-select is a mode ("select" in the long-press sheet,
 * select all / invert) in which a tap adds or removes a photo, left with "done". [multi] is the mode the user entered;
 * [multiActive] is also true while more than one photo is selected.
 */
data class LtSelection(val keys: Set<String> = emptySet(), val multi: Boolean = false) {
    val multiActive: Boolean get() = multi || keys.size > 1

    /** what a tap on [key] does: the new selection, and whether the photo opens in the darkroom */
    fun tap(key: String): Pair<LtSelection, Boolean> = when {
        multiActive -> {
            val k = if (key in keys) keys - key else keys + key
            // the last photo taken out of a multi-selection ends the mode
            LtSelection(k, multi = k.isNotEmpty()) to false
        }
        keys == setOf(key) -> this to true
        else -> LtSelection(setOf(key)) to false
    }

    /** a double tap: that photo alone, opened */
    fun doubleTap(key: String): Pair<LtSelection, Boolean> = LtSelection(setOf(key)) to true

    /** "select" in the long-press sheet: multi-select with [key] in it (and what was selected while already in the mode) */
    fun enterMulti(key: String) = LtSelection(if (multiActive) keys + key else setOf(key), multi = true)

    /** brief P8h item 5: "select" in the bottom bar: multi-select, keeping what is selected */
    fun enterMulti() = LtSelection(keys, multi = true)

    fun selectAll(all: Collection<String>) = LtSelection(all.toSet(), multi = all.size > 1 || multi)
    fun invert(all: Collection<String>) = (all.toSet() - keys).let { LtSelection(it, multi = it.isNotEmpty() && (it.size > 1 || multi)) }
    fun none() = LtSelection()

    /** "done" in the "n selected" header: the mode ends, nothing stays selected */
    fun done() = LtSelection()

    companion object {
        /** back from the darkroom: the darkroom's photo is the selection (brief P8e item 3), a single one */
        fun returnedFromDarkroom(key: String) = LtSelection(setOf(key))
    }
}
