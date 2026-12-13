// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/*
 * Brief P11a: navigation gestures the owner sets in settings › gestures. Each view (lighttable, darkroom) has its own
 * gestures; each gesture does one action of that view, or nothing. The model is plain Kotlin so it can be tested
 * without a screen; the screens only report which gesture happened ([NavGesture]) and the app does the action.
 */

/** Which way a gesture moves the finger (an edge swipe from the left edge moves right); a tap has none. */
enum class SwipeDir {
    LEFT, RIGHT, UP, DOWN, NONE;

    val opposite: SwipeDir get() = when (this) { LEFT -> RIGHT; RIGHT -> LEFT; UP -> DOWN; DOWN -> UP; NONE -> NONE }
}

/**
 * Brief P11b: which swipe closes a panel (or the darkroom's filmstrip) that a swipe opens: the swipe the other way (as
 * pushing it back), the same swipe again (a toggle), or either.
 */
enum class PanelClose(val key: String) {
    OPPOSITE("opposite"), SAME("same"), EITHER("either");

    companion object { fun fromKey(k: String?): PanelClose = entries.firstOrNull { it.key == k } ?: OPPOSITE }
}

/** Where a gesture is made. */
enum class NavView(val key: String) { LIGHTTABLE("lighttable"), DARKROOM("darkroom") }

/**
 * A gesture. [views]: where it exists. Edge swipes start a little in from the screen's edge (Android's back gesture owns
 * the edge itself); one-finger swipes are on the darkroom's photo while it is not zoomed in (zoomed in, one finger pans).
 */
enum class NavGesture(val key: String, val views: Set<NavView>, val dir: SwipeDir) {
    EDGE_LEFT("edge_left", setOf(NavView.LIGHTTABLE), SwipeDir.RIGHT),
    EDGE_RIGHT("edge_right", setOf(NavView.LIGHTTABLE), SwipeDir.LEFT),
    /** brief P11b: one finger across the top bar (the header), left or right; and across the lighttable's bottom bar */
    TOP_LEFT("top_left", NavView.entries.toSet(), SwipeDir.LEFT),
    TOP_RIGHT("top_right", NavView.entries.toSet(), SwipeDir.RIGHT),
    BOTTOM_LEFT("bottom_left", setOf(NavView.LIGHTTABLE), SwipeDir.LEFT),
    BOTTOM_RIGHT("bottom_right", setOf(NavView.LIGHTTABLE), SwipeDir.RIGHT),
    SWIPE_LEFT("swipe_left", setOf(NavView.DARKROOM), SwipeDir.LEFT),
    SWIPE_RIGHT("swipe_right", setOf(NavView.DARKROOM), SwipeDir.RIGHT),
    TWO_LEFT("two_left", NavView.entries.toSet(), SwipeDir.LEFT),
    TWO_RIGHT("two_right", NavView.entries.toSet(), SwipeDir.RIGHT),
    TWO_UP("two_up", NavView.entries.toSet(), SwipeDir.UP),
    TWO_DOWN("two_down", NavView.entries.toSet(), SwipeDir.DOWN),
    TWO_TAP("two_tap", NavView.entries.toSet(), SwipeDir.NONE);

    companion object {
        fun of(view: NavView): List<NavGesture> = entries.filter { view in it.views }

        /**
         * The direction of a two-finger swipe that moved ([dx], [dy]) in total, or null when it moved less than [min]
         * or not clearly along one axis (the larger move must be at least twice the smaller one).
         */
        fun twoFingerSwipe(dx: Float, dy: Float, min: Float): NavGesture? {
            val ax = kotlin.math.abs(dx); val ay = kotlin.math.abs(dy)
            return when {
                ax >= min && ax >= 2 * ay -> if (dx < 0) TWO_LEFT else TWO_RIGHT
                ay >= min && ay >= 2 * ax -> if (dy < 0) TWO_UP else TWO_DOWN
                else -> null
            }
        }

        /** A one-finger swipe across the darkroom's photo: as [twoFingerSwipe], horizontal only. */
        fun oneFingerSwipe(dx: Float, dy: Float, min: Float): NavGesture? {
            val ax = kotlin.math.abs(dx); val ay = kotlin.math.abs(dy)
            return if (ax >= min && ax >= 2 * ay) (if (dx < 0) SWIPE_LEFT else SWIPE_RIGHT) else null
        }
    }
}

/** What a gesture does. [views]: where the action exists. */
enum class NavAction(val key: String, val views: Set<NavView>) {
    NONE("none", NavView.entries.toSet()),
    /** lighttable: open the left panel (collections, import, ...) */
    LEFT_PANEL("left_panel", setOf(NavView.LIGHTTABLE)),
    /** lighttable: open the right panel (image information, actions, ...) */
    RIGHT_PANEL("right_panel", setOf(NavView.LIGHTTABLE)),
    /** lighttable: the darkroom (the last photo); darkroom: back to the lighttable */
    SWITCH_VIEW("switch_view", NavView.entries.toSet()),
    SETTINGS("settings", NavView.entries.toSet()),
    /** lighttable: select every photo shown; clear the selection */
    SELECT_ALL("select_all", setOf(NavView.LIGHTTABLE)),
    SELECT_NONE("select_none", setOf(NavView.LIGHTTABLE)),
    /** lighttable: grid or list */
    GRID_LIST("grid_list", setOf(NavView.LIGHTTABLE)),
    /** P12b: lighttable: the full-screen preview (of the selection, else of the photo last tapped) */
    FULL_PREVIEW("full_preview", setOf(NavView.LIGHTTABLE)),
    /** darkroom: the next or previous photo of the series */
    NEXT_PHOTO("next_photo", setOf(NavView.DARKROOM)),
    PREVIOUS_PHOTO("previous_photo", setOf(NavView.DARKROOM)),
    UNDO("undo", setOf(NavView.DARKROOM)),
    REDO("redo", setOf(NavView.DARKROOM)),
    /** darkroom: show or hide the filmstrip */
    FILMSTRIP("filmstrip", setOf(NavView.DARKROOM)),
    /** brief X6: darkroom: the view sheet; the scope over the photo on or off */
    VIEW_AIDS("view_aids", setOf(NavView.DARKROOM)),
    SCOPE("scope", setOf(NavView.DARKROOM));

    companion object {
        fun of(view: NavView): List<NavAction> = entries.filter { view in it.views }
        fun fromKey(k: String?): NavAction? = entries.firstOrNull { it.key == k }
    }
}

/**
 * The gestures as set: only the ones changed from [defaultFor] are kept in [chosen] (by `<view>_<gesture>`), so a default
 * that changes in a later version reaches everyone who did not change it.
 */
data class Gestures(val chosen: Map<String, NavAction> = emptyMap(), val close: PanelClose = PanelClose.OPPOSITE) {
    fun action(view: NavView, g: NavGesture): NavAction =
        if (view !in g.views) NavAction.NONE else chosen[key(view, g)]?.takeIf { view in it.views } ?: defaultFor(view, g)

    fun set(view: NavView, g: NavGesture, a: NavAction): Gestures {
        val k = key(view, g)
        return copy(chosen = if (a == defaultFor(view, g)) chosen - k else chosen + (k to a))
    }

    /**
     * Brief P11b: whether a swipe that moves the finger [dir] closes [panel] (open now) in [view]: some gesture opens
     * [panel] and, by [close], the swipe is the other way, the same way, or either. A tap never closes.
     */
    fun closes(view: NavView, panel: NavAction, dir: SwipeDir): Boolean {
        if (dir == SwipeDir.NONE || panel == NavAction.NONE) return false
        return NavGesture.of(view).any { g ->
            g.dir != SwipeDir.NONE && action(view, g) == panel && when (close) {
                PanelClose.OPPOSITE -> g.dir == dir.opposite
                PanelClose.SAME -> g.dir == dir
                PanelClose.EITHER -> g.dir == dir || g.dir == dir.opposite
            }
        }
    }

    /** whether [g] does anything in [view] (a screen skips watching for a gesture that does nothing) */
    fun on(view: NavView, g: NavGesture) = action(view, g) != NavAction.NONE

    companion object {
        fun key(view: NavView, g: NavGesture) = "${view.key}_${g.key}"

        /** brief P11b: [close]'s key in the stored form (no gesture has it) */
        const val CLOSE_KEY = "close"

        /**
         * The defaults: the edge swipes open the lighttable's panels and a two-finger tap on the darkroom's photo undoes
         * (both as before P11a). New in P11a: one finger across the darkroom's photo goes to the next or previous photo,
         * and a two-finger swipe left goes from the lighttable to the darkroom and right comes back, as turning a page.
         */
        fun defaultFor(view: NavView, g: NavGesture): NavAction = when (view) {
            NavView.LIGHTTABLE -> when (g) {
                NavGesture.EDGE_LEFT -> NavAction.LEFT_PANEL
                NavGesture.EDGE_RIGHT -> NavAction.RIGHT_PANEL
                NavGesture.TWO_LEFT -> NavAction.SWITCH_VIEW
                // brief P11b: across a bar, right pulls the left panel in and left the right one (as the edge swipes)
                NavGesture.TOP_RIGHT, NavGesture.BOTTOM_RIGHT -> NavAction.LEFT_PANEL
                NavGesture.TOP_LEFT, NavGesture.BOTTOM_LEFT -> NavAction.RIGHT_PANEL
                // P12b: a two-finger tap on the grid opens the full-screen preview
                NavGesture.TWO_TAP -> NavAction.FULL_PREVIEW
                else -> NavAction.NONE
            }
            NavView.DARKROOM -> when (g) {
                NavGesture.SWIPE_LEFT -> NavAction.NEXT_PHOTO
                NavGesture.SWIPE_RIGHT -> NavAction.PREVIOUS_PHOTO
                NavGesture.TWO_RIGHT -> NavAction.SWITCH_VIEW
                NavGesture.TWO_TAP -> NavAction.UNDO
                // brief P11b: right across the top bar goes back to the lighttable (as two fingers to the right)
                NavGesture.TOP_RIGHT -> NavAction.SWITCH_VIEW
                else -> NavAction.NONE
            }
        }

        /** the stored form: `{"<view>_<gesture>": "<action>"}` read back; unknown keys and actions are left out */
        fun fromStored(m: Map<String, String>): Gestures {
            val valid = NavView.entries.flatMap { v -> NavGesture.of(v).map { key(v, it) to v } }.toMap()
            return Gestures(close = PanelClose.fromKey(m[CLOSE_KEY]), chosen = m.mapNotNull { (k, v) ->
                val view = valid[k] ?: return@mapNotNull null
                val a = NavAction.fromKey(v)?.takeIf { view in it.views } ?: return@mapNotNull null
                k to a
            }.toMap())
        }
    }

    fun stored(): Map<String, String> = chosen.mapValues { it.value.key } +
        (if (close != PanelClose.OPPOSITE) mapOf(CLOSE_KEY to close.key) else emptyMap())
}
