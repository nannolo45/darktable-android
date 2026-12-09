// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

/**
 * Brief P8f item 4: the lighttable's selection as desktop darktable's: a tap selects only that photo; brief P11h: a tap
 * on the photo already selected deselects it, and only a double tap opens a photo in the darkroom; multi-select is a mode ("select" in the long-press sheet,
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
        // brief P11h (owner): a tap on the photo already selected takes it out; only a double tap opens a photo
        keys == setOf(key) -> LtSelection() to false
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

    /**
     * Brief P8i item 1: a long press on [key] starts a drag selection over the photos in [order] (the order shown). Already
     * in multi-select, the selection so far stays the base; a drag that starts on a selected photo takes the range out.
     */
    fun dragStart(order: List<String>, key: String): LtDrag =
        LtDrag(order, if (multiActive) keys else emptySet(), key, remove = multiActive && key in keys)

    companion object {
        /** back from the darkroom: the darkroom's photo is the selection (brief P8e item 3), a single one */
        fun returnedFromDarkroom(key: String) = LtSelection(setOf(key))
    }
}

/**
 * Brief P8i item 1: drag to select, as Android's gallery apps: from the long-pressed photo [start] to the photo under the
 * finger, every photo in between (in [order]) joins the [base] selection, or with [remove] leaves it. Photos outside the
 * range keep their state from [base], so dragging back shrinks the range. Multi-select stays on, also when the selection
 * becomes empty while the finger is still down.
 */
data class LtDrag(val order: List<String>, val base: Set<String>, val start: String, val remove: Boolean) {
    /** the selection with the finger over [current] (a key not in [order]: just the start photo) */
    fun at(current: String): LtSelection {
        val a = order.indexOf(start)
        val b = order.indexOf(current).takeIf { it >= 0 } ?: a
        val range = if (a < 0) setOf(start) else order.subList(minOf(a, b), maxOf(a, b) + 1).toSet()
        // brief P8j item 4: a drag that takes out the last selected photo ends multi-select, as a tap does
        val k = if (remove) base - range else base + range
        return LtSelection(k, multi = k.isNotEmpty())
    }

    companion object {
        /**
         * P10h: a move of ([dx], [dy]) past the touch slop is a sideways swipe (selects in multi-select) when it goes more
         * across than up or down; otherwise it is a scroll.
         */
        fun isSideways(dx: Float, dy: Float): Boolean = kotlin.math.abs(dx) > kotlin.math.abs(dy)

        /**
         * Auto-scroll near an edge: pixels to scroll this frame (negative: up) with the finger at [y] in a box [height] high;
         * [edge] the band at the top and bottom where it scrolls, faster the closer to (or past) the edge, at most [max].
         */
        fun edgeSpeed(y: Float, height: Float, edge: Float, max: Float): Float {
            val e = edge.coerceAtMost(height / 4f).coerceAtLeast(1f)
            return when {
                y < e -> -max * ((e - y) / e).coerceAtMost(1f)
                y > height - e -> max * ((y - (height - e)) / e).coerceAtMost(1f)
                else -> 0f
            }
        }
    }
}
