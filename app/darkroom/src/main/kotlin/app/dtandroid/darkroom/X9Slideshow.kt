// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Brief X9: desktop's slideshow view (src/views/slideshow.c): the photos in the lighttable's order, one at a time, full
 * screen; "start and stop" auto-advances every `slideshow_delay` seconds (preference, default 5, 1 .. 60 with "speed up"
 * / "slow down"); step forward / back; at the last photo it stops ("end of images"), it does not loop and has no random
 * order (desktop's collection sort "shuffle" gives a random order). Pure model, unit-tested.
 */
data class Slideshow(
    val keys: List<String>,
    val index: Int = 0,
    val playing: Boolean = true,
    val delay: Int = DEFAULT_DELAY,
    /** desktop's "end of images": the last photo was reached while playing */
    val ended: Boolean = false,
) {
    val key: String? get() = keys.getOrNull(index)
    val atEnd: Boolean get() = index >= keys.size - 1
    val atStart: Boolean get() = index <= 0

    /** step forward; at the end it stops (desktop: "end of images", auto-advance off) */
    fun next(): Slideshow = if (atEnd) copy(playing = false, ended = true) else copy(index = index + 1, ended = false)

    fun previous(): Slideshow = if (atStart) copy(playing = false) else copy(index = index - 1, ended = false)

    /** desktop's "start and stop"; starting again at the end starts from the first photo */
    fun toggle(): Slideshow = if (playing) copy(playing = false) else if (atEnd) copy(index = 0, playing = true, ended = false) else copy(playing = true, ended = false)

    fun goTo(i: Int): Slideshow = copy(index = i.coerceIn(0, (keys.size - 1).coerceAtLeast(0)), ended = false)

    /** desktop's "speed up" (-1 s) and "slow down" (+1 s) */
    fun withDelay(d: Int): Slideshow = copy(delay = clampDelay(d))

    companion object {
        const val DEFAULT_DELAY = 5
        const val MIN_DELAY = 1
        const val MAX_DELAY = 60

        fun clampDelay(d: Int) = d.coerceIn(MIN_DELAY, MAX_DELAY)

        /**
         * The slideshow over the photos in [order] (as the lighttable shows them): with more than one photo selected only
         * those, else the whole collection; it starts on [focus], else the first selected photo, else the first one
         * (desktop: the image acted on, else the lighttable's position). Null when there is nothing to show.
         */
        fun start(order: List<String>, selection: Set<String>, focus: String? = null, delay: Int = DEFAULT_DELAY): Slideshow? {
            val keys = if (selection.size > 1) order.filter { it in selection } else order
            if (keys.isEmpty()) return null
            val at = focus?.let { keys.indexOf(it) }?.takeIf { it >= 0 } ?: keys.indexOfFirst { it in selection }.takeIf { it >= 0 } ?: 0
            return Slideshow(keys, at, playing = true, delay = clampDelay(delay))
        }
    }
}
