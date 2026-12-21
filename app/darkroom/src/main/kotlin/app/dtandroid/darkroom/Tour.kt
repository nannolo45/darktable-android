// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.SettingsCategory

/*
 * Brief P13a part B (3.1): the guided tour's model, plain Kotlin. A tour is a list of stops over a real screen; each
 * stop names the element it explains ([TourStop.anchor], attached in the screen with `Modifier.tourAnchor`) and its
 * text as string resources with typed arguments ([TourText]), so the same stop reads right in every language and the
 * sentences about gestures follow settings › gestures. [tourStops] picks the stops by the layout the person chose;
 * the overlay (ui/Tour.kt) leaves out a stop whose element is not on screen.
 */

/** Which screen a tour runs over; [part] is its key in the tutorial's store, [key] its name under `stop_at` (brief P13c-2). */
enum class TourView(val part: TutorialPart, val key: String) {
    LIGHTTABLE(TutorialPart.TOUR_LIGHTTABLE, "lighttable"), DARKROOM(TutorialPart.TOUR_DARKROOM, "darkroom")
}

/**
 * What a tour's stops and sentences depend on: the layout ([l1Layout]: the modern and soft themes' phone darkroom),
 * where the module groups sit, how the modules show, simplified mode, the bottom bar, the gestures and the long press
 * as set, [tablet] (the lighttable's wide layout with pinned panels; the darkroom's tablet layout, which every theme
 * shares), whether LightPhotoLibrary's module shows in the left panel, whether the lighttable shows any photo, and
 * whether its sort is the custom one (a long press then moves a photo).
 */
data class TourContext(
    val l1Layout: Boolean = false,
    val groups: GroupsPlacement = GroupsPlacement.TABS,
    val modulesView: L1ModulesView = L1ModulesView.LIST,
    val simplified: Boolean = false,
    val bar: List<L1Tab> = L1Tab.DEFAULT_BAR,
    val gestures: Gestures = Gestures(),
    val longPress: LongPressAction = LongPressAction.SELECT,
    val tablet: Boolean = false,
    val lplBridge: Boolean = false,
    val hasPhotos: Boolean = true,
    val customSort: Boolean = false,
    /** brief P13c-2: the walk after the setup's "show me around": the tours end with action stops ([walkStops]) */
    val walk: Boolean = false,
)

/** An argument of a [TourLine]: turned into text where the line is shown, in the language in use. */
sealed interface TourArg {
    /** another line, as a part of this one */
    data class Line(val line: TourLine) : TourArg
    /** a gesture's name, as settings › gestures lists it */
    data class Gesture(val gesture: NavGesture) : TourArg
    /** what a long press on a photo does, as settings names it */
    data class LongPress(val action: LongPressAction) : TourArg
    /** a settings page's name */
    data class Settings(val category: SettingsCategory) : TourArg
    /** the names of bottom bar tabs, as a list */
    data class Tabs(val tabs: List<L1Tab>) : TourArg
}

/** One line of a stop's text: a string resource and its arguments (`%1$s`, `%2$s`). */
data class TourLine(val res: Int, val args: List<TourArg> = emptyList()) {
    /** every gesture this line names, also inside its parts */
    val gestures: List<NavGesture> get() = args.flatMap { a ->
        when (a) { is TourArg.Gesture -> listOf(a.gesture); is TourArg.Line -> a.line.gestures; else -> emptyList() }
    }

    /** every string resource of this line, also of its parts */
    val resources: List<Int> get() = listOf(res) + args.flatMap { a -> if (a is TourArg.Line) a.line.resources else emptyList() }
}

/** A stop's text under its title: two lines at most. */
data class TourText(val lines: List<TourLine>) {
    constructor(vararg lines: TourLine) : this(lines.toList())

    init { require(lines.size in 1..MAX_LINES) { "a tour stop has one or two lines" } }

    val gestures: List<NavGesture> get() = lines.flatMap { it.gestures }
    val resources: List<Int> get() = lines.flatMap { it.resources }

    companion object { const val MAX_LINES = 2 }
}

/**
 * One stop of a tour. [anchor]: the id of the element it explains; while that element is not on screen the stop is left
 * out, except a [floating] stop, which is then shown as a card without a highlight (the selection bar while nothing is
 * selected). [title] is a string resource. Brief P13b-2: [cue] is the gesture shown on the real screen over the element
 * (a finger mark that taps, holds, swipes or drags), built from the same context as the text; null: none.
 */
data class TourStop(val id: String, val anchor: String, val title: Int, val floating: Boolean = false,
                    val cue: (TourContext) -> TourCue? = { null }, val body: (TourContext) -> TourText,
                    /**
                     * Brief P13c-2: an action stop waits for the person to do this ([TourEvent], reported by the app) in
                     * place of a "next" button; [optional]: it shows "next" as well. An action stop shows also while its
                     * element is not on screen (a card without a highlight), and leaves the screen usable around its card.
                     */
                    val waitFor: TourEvent? = null, val optional: Boolean = false) {
    val action: Boolean get() = waitFor != null
}

/** Brief P13b-2: what a finger does in a picture or a tour cue. */
enum class CueKind {
    TAP, DOUBLE_TAP, HOLD,
    /** a long press, then a drag (select several, move a module) */
    HOLD_DRAG,
    /** one finger across (a swipe), or a drag of a handle */
    SWIPE, DRAG,
    TWO_SWIPE, TWO_TAP;

    val moves: Boolean get() = this == HOLD_DRAG || this == SWIPE || this == DRAG || this == TWO_SWIPE
    val fingers: Int get() = if (this == TWO_SWIPE || this == TWO_TAP) 2 else 1
}

/** Brief P13b-2: a gesture to show: its kind, the direction it moves, and the navigation gesture it is (null: a tap, a hold, a drag). */
data class TourCue(val kind: CueKind, val dir: SwipeDir = SwipeDir.NONE, val gesture: NavGesture? = null)

/** The cue that shows [this] gesture as settings › gestures names it. */
fun NavGesture.cue(): TourCue = when (this) {
    NavGesture.TWO_TAP -> TourCue(CueKind.TWO_TAP, SwipeDir.NONE, this)
    NavGesture.TWO_LEFT, NavGesture.TWO_RIGHT, NavGesture.TWO_UP, NavGesture.TWO_DOWN -> TourCue(CueKind.TWO_SWIPE, dir, this)
    else -> TourCue(CueKind.SWIPE, dir, this)
}

/** The ids of the elements the tours point at; the screens attach them with `Modifier.tourAnchor`. */
object TourAnchor {
    const val LT_SWITCH = "lt.switch"
    /** the first photo shown (a tile of the grid, a row of the list) */
    const val LT_PHOTO = "lt.photo"
    /** the left panel's button; on a wide screen the pinned panel itself */
    const val LT_LEFT = "lt.left"
    const val LT_RIGHT = "lt.right"
    /** the bottom bar's tabs: grid or list, filter, sort, photos per row */
    const val LT_BAR = "lt.bar"
    /** the bar of actions that replaces the bottom bar while photos are selected */
    const val LT_SELECTION = "lt.selection"
    const val LT_SETTINGS = "lt.settings"

    const val DR_PHOTO = "dr.photo"
    /** the photo menu's button (⋮) */
    const val DR_MENU = "dr.menu"
    /** what leaves the darkroom: the view switch, or the phone darkroom's back arrow */
    const val DR_LEAVE = "dr.leave"
    /** the phone darkroom's compare and export buttons */
    const val DR_COMPARE = "dr.compare"
    const val DR_EXPORT = "dr.export"
    /** the bottom tabs (modules, masks, history, versions) or the phone darkroom's bottom bar */
    const val DR_TABS = "dr.tabs"
    /** what resizes the photo: the info line, or the phone darkroom's handle */
    const val DR_SPLIT = "dr.split"
    /** the module groups of the panels layout: the tabs, or the strip */
    const val DR_GROUPS = "dr.groups"
    /** the phone darkroom's groups: the row (list), the chips (grid), the rail */
    const val DR_SECTIONS = "dr.sections"
    const val DR_CHIPS = "dr.chips"
    const val DR_RAIL = "dr.rail"
    /** the module layout's name ▾ (or "simplified ▾") */
    const val DR_LAYOUTS = "dr.layouts"
    /** owner, 20 Dec 2026: the modules | sliders switch and its (i) */
    const val DR_SETTINGS = "dr.settings"
    const val DR_SEARCH = "dr.search"
    /** the first module shown: its header, tile or row */
    const val DR_MODULE = "dr.module"
    /** simplified mode: the slider groups, and the sliders */
    const val DR_SIMPLE_GROUPS = "dr.simple.groups"
    const val DR_SLIDERS = "dr.sliders"
    /** the tablet's left panel (history, masks) */
    const val DR_TABLET_LEFT = "dr.tablet.left"

    /** brief P13c-2: the exposure module (header and, when open, its sliders), or simplified mode's exposure slider */
    const val DR_EXPOSURE = "dr.exposure"
    /** brief P13c-2: the undo button of the phone darkroom's top bar and of the tablet's */
    const val DR_UNDO = "dr.undo"

    /** a tab of the phone darkroom's bottom bar */
    fun tab(t: L1Tab) = "dr.tab.${t.key}"
}

/**
 * The gesture that does [action] in [view] as the gestures are set, or null when none does (the tour then names the
 * button). With several, the first in settings › gestures' order.
 */
fun TourContext.gestureFor(view: NavView, action: NavAction): NavGesture? =
    NavGesture.of(view).firstOrNull { gestures.action(view, it) == action }

/**
 * The stops of [view]'s tour for [ctx], in order. Pure: which stops, in which order and with which sentences depends
 * only on [ctx]; whether each stop's element is on screen is the overlay's question.
 */
fun tourStops(view: TourView, ctx: TourContext): List<TourStop> {
    val stops = when (view) {
        TourView.LIGHTTABLE -> lighttableStops(ctx)
        TourView.DARKROOM -> when {
            ctx.tablet -> tabletDarkroomStops(ctx)
            ctx.l1Layout -> l1DarkroomStops(ctx)
            else -> panelsDarkroomStops(ctx)
        }
    }
    return if (ctx.walk) walkStops(view, ctx, stops) else stops
}

private fun stop(id: String, anchor: String, title: Int, floating: Boolean = false, cue: (TourContext) -> TourCue? = { null },
                 body: (TourContext) -> TourText) = TourStop(id, anchor, title, floating, cue, body)

private val tap: (TourContext) -> TourCue? = { TourCue(CueKind.TAP) }
private val dragUpDown: (TourContext) -> TourCue? = { TourCue(CueKind.DRAG, SwipeDir.DOWN) }

private fun line(res: Int, vararg args: TourArg) = TourLine(res, args.toList())
private fun part(res: Int, vararg args: TourArg): TourArg = TourArg.Line(TourLine(res, args.toList()))
private fun settings(c: SettingsCategory): TourArg = part(R.string.setup_settings_path, TourArg.Settings(c))

// ------------------------------------------------------------------ lighttable (3.2)

/** How a side panel of the lighttable opens: pinned on a wide screen, else its button and the gesture set for it (if any). */
private fun panelOpens(ctx: TourContext, action: NavAction): TourLine = when {
    ctx.tablet -> line(R.string.tour_open_pinned)
    else -> ctx.gestureFor(NavView.LIGHTTABLE, action)?.let { line(R.string.tour_open_gesture, TourArg.Gesture(it)) }
        ?: line(R.string.tour_open_button)
}

/** Brief P13b-2: the cue of a side panel's stop: the gesture its sentence names, else a tap on the button (pinned: none). */
private fun panelCue(ctx: TourContext, action: NavAction): TourCue? = when {
    ctx.tablet -> null
    else -> ctx.gestureFor(NavView.LIGHTTABLE, action)?.cue() ?: TourCue(CueKind.TAP)
}

private fun lighttableStops(ctx: TourContext): List<TourStop> = buildList {
    add(stop("lt.views", TourAnchor.LT_SWITCH, R.string.tour_lt_views_title, cue = tap) {
        TourText(line(R.string.tour_lt_views_1), line(R.string.tour_lt_views_2))
    })
    // the cue: a double tap opens the photo; with the custom sort the long press that picks it up
    if (ctx.hasPhotos) add(stop("lt.photos", TourAnchor.LT_PHOTO, R.string.tour_lt_photos_title,
        cue = { c -> if (c.customSort) TourCue(CueKind.HOLD_DRAG, SwipeDir.RIGHT) else TourCue(CueKind.DOUBLE_TAP) }) { c ->
        TourText(
            line(R.string.tour_lt_photos_1),
            // with the custom sort a long press picks the photo up; else it does what settings say
            if (c.customSort) line(R.string.tour_lt_photos_long_sort) else line(R.string.tour_lt_photos_long, TourArg.LongPress(c.longPress)),
        )
    })
    // no photo in the library: the way to add some, at the left panel
    else add(stop("lt.empty", TourAnchor.LT_LEFT, R.string.tour_lt_empty_title, cue = tap) { TourText(line(R.string.tour_lt_empty_1)) })
    add(stop("lt.left", TourAnchor.LT_LEFT, R.string.tour_lt_left_title, cue = { c -> panelCue(c, NavAction.LEFT_PANEL) }) { c ->
        TourText(line(if (c.lplBridge) R.string.tour_lt_left_1_lpl else R.string.tour_lt_left_1), panelOpens(c, NavAction.LEFT_PANEL))
    })
    add(stop("lt.right", TourAnchor.LT_RIGHT, R.string.tour_lt_right_title, cue = { c -> panelCue(c, NavAction.RIGHT_PANEL) }) { c ->
        TourText(line(R.string.tour_lt_right_1), panelOpens(c, NavAction.RIGHT_PANEL))
    })
    if (ctx.hasPhotos) {
        add(stop("lt.bar", TourAnchor.LT_BAR, R.string.tour_lt_bar_title, cue = tap) {
            TourText(line(R.string.tour_lt_bar_1), line(R.string.tour_lt_bar_2))
        })
        add(stop("lt.selection", TourAnchor.LT_SELECTION, R.string.tour_lt_selection_title, floating = true) {
            TourText(line(R.string.tour_lt_selection_1), line(R.string.tour_lt_selection_2, settings(SettingsCategory.LOOK)))
        })
    }
    add(stop("lt.settings", TourAnchor.LT_SETTINGS, R.string.tour_lt_settings_title, cue = tap) {
        TourText(line(R.string.tour_lt_settings_1), line(R.string.tour_lt_settings_2, settings(SettingsCategory.ABOUT)))
    })
}

// ------------------------------------------------------------------ darkroom (3.3)

/** Where the darkroom's gestures are made: the phone layouts. The tablet layout has none (its photo only zooms and pans). */
private fun darkroomGesture(ctx: TourContext, action: NavAction): NavGesture? =
    if (ctx.tablet) null else ctx.gestureFor(NavView.DARKROOM, action)

/** Brief P13b-2: leaving the darkroom: the gesture the text names, else a tap on the view switch or the arrow. */
private fun leaveCue(ctx: TourContext): TourCue = darkroomGesture(ctx, NavAction.SWITCH_VIEW)?.cue() ?: TourCue(CueKind.TAP)

/** The photo: zoom, and how to reach the next photo and undo (the gestures as set, else the buttons of this layout). */
private fun photoStop(ctx: TourContext) = stop("dr.photo", TourAnchor.DR_PHOTO, R.string.tour_dr_photo_title, cue = { c ->
    // the first gesture the text names (next photo, else undo); without one, the double tap of the first line
    (darkroomGesture(c, NavAction.NEXT_PHOTO) ?: darkroomGesture(c, NavAction.UNDO))?.cue() ?: TourCue(CueKind.DOUBLE_TAP)
}) { c ->
    val next = darkroomGesture(c, NavAction.NEXT_PHOTO)?.let { part(R.string.tour_g_next, TourArg.Gesture(it)) }
        ?: part(when { c.tablet -> R.string.tour_b_next_tablet; c.l1Layout -> R.string.tour_b_next_l1; else -> R.string.tour_b_next_panels })
    val undo = darkroomGesture(c, NavAction.UNDO)?.let { part(R.string.tour_g_undo, TourArg.Gesture(it)) }
        ?: part(if (c.tablet || c.l1Layout) R.string.tour_b_undo_bar else R.string.tour_b_undo_history)
    TourText(line(R.string.tour_dr_photo_1), line(R.string.tour_dr_photo_2, next, undo))
}

/**
 * Owner, 20 Dec 2026: settings from the darkroom, where modules or sliders is chosen (darkroom & processing) with what
 * the difference is. The phone's panels layout and the tablet have the cog; the modern layout's bar has none.
 */
private fun settingsStop() = stop("dr.settings", TourAnchor.DR_SETTINGS, R.string.tour_dr_edit_mode_title, cue = tap) {
    TourText(line(R.string.tour_dr_edit_mode_1, settings(SettingsCategory.EDITING)), line(R.string.tour_dr_edit_mode_2))
}

/** Simplified mode's stops (either layout): the slider groups, "simplified ▾", the sliders, reset, and where styles are made (the ⋮ menu or styles tab, as in the full modules). */
private fun simplifiedStops(): List<TourStop> = listOf(
    stop("dr.simple.groups", TourAnchor.DR_SIMPLE_GROUPS, R.string.tour_dr_simple_groups_title, cue = tap) { TourText(line(R.string.tour_dr_simple_groups_1)) },
    stop("dr.layouts", TourAnchor.DR_LAYOUTS, R.string.tour_dr_layouts_title) { TourText(line(R.string.tour_dr_layouts_simplified)) },
    stop("dr.simple", TourAnchor.DR_SLIDERS, R.string.tour_dr_simple_title) {
        TourText(line(R.string.tour_dr_simple_1), line(R.string.tour_dr_simple_2))
    },
    stop("dr.simple.more", TourAnchor.DR_SLIDERS, R.string.tour_dr_simple_more_title, cue = { TourCue(CueKind.DOUBLE_TAP) }) {
        TourText(line(R.string.tour_dr_simple_more_1), line(R.string.tour_dr_simple_more_2))
    },
)

private fun layoutsStop() = stop("dr.layouts", TourAnchor.DR_LAYOUTS, R.string.tour_dr_layouts_title, cue = tap) { TourText(line(R.string.tour_dr_layouts_1)) }
private fun searchStop() = stop("dr.search", TourAnchor.DR_SEARCH, R.string.tour_dr_search_title, cue = tap) { TourText(line(R.string.tour_dr_search_1)) }

/** A module in a list (the panels layout, the tablet, the phone darkroom's list). */
// the cue: a long press on the header and a drag down, the reordering its second line tells
private fun moduleListStop() = stop("dr.module", TourAnchor.DR_MODULE, R.string.tour_dr_module_title, cue = { TourCue(CueKind.HOLD_DRAG, SwipeDir.DOWN) }) {
    TourText(line(R.string.tour_dr_module_1), line(R.string.tour_dr_module_2))
}

/** The darktable and sumi themes on a phone: the desktop's panels. */
private fun panelsDarkroomStops(ctx: TourContext): List<TourStop> = buildList {
    add(photoStop(ctx))
    add(stop("dr.menu", TourAnchor.DR_MENU, R.string.tour_dr_menu_title, cue = tap) { TourText(line(R.string.tour_dr_menu_1), line(R.string.tour_dr_menu_2)) })
    add(stop("dr.leave", TourAnchor.DR_LEAVE, R.string.tour_dr_leave_title, cue = { c -> leaveCue(c) }) { c ->
        TourText(
            darkroomGesture(c, NavAction.SWITCH_VIEW)?.let { line(R.string.tour_dr_leave_switch_g, TourArg.Gesture(it)) } ?: line(R.string.tour_dr_leave_switch),
            line(R.string.tour_dr_leave_saved),
        )
    })
    add(stop("dr.tabs", TourAnchor.DR_TABS, R.string.tour_dr_tabs_title, cue = tap) { TourText(line(R.string.tour_dr_tabs_1), line(R.string.tour_dr_tabs_2)) })
    add(settingsStop())
    if (ctx.simplified) addAll(simplifiedStops())
    else {
        add(stop("dr.groups", TourAnchor.DR_GROUPS, R.string.tour_dr_groups_title, cue = tap) { c ->
            TourText(
                line(if (c.groups == GroupsPlacement.STRIP) R.string.tour_dr_groups_strip else R.string.tour_dr_groups_tabs),
                line(R.string.tour_dr_groups_setting, settings(SettingsCategory.LOOK)),
            )
        })
        add(layoutsStop())
        add(searchStop())
        add(moduleListStop())
    }
    add(stop("dr.split", TourAnchor.DR_SPLIT, R.string.tour_dr_split_title, cue = dragUpDown) { c ->
        TourText(
            line(R.string.tour_dr_split_1),
            // the layout's name always takes the drag too; the group tabs while they are tabs
            line(if (c.groups == GroupsPlacement.STRIP) R.string.tour_dr_split_name else R.string.tour_dr_split_tabs),
        )
    })
}

/** The modern and soft themes on a phone: the phone darkroom (bottom bar, handle, list / grid / rail). */
private fun l1DarkroomStops(ctx: TourContext): List<TourStop> = buildList {
    add(photoStop(ctx))
    add(stop("dr.compare", TourAnchor.DR_COMPARE, R.string.tour_dr_compare_title, cue = tap) { TourText(line(R.string.tour_dr_compare_1), line(R.string.tour_dr_compare_2)) })
    add(stop("dr.menu", TourAnchor.DR_MENU, R.string.tour_dr_menu_title, cue = tap) { TourText(line(R.string.tour_dr_filemenu_1)) })
    add(stop("dr.export", TourAnchor.DR_EXPORT, R.string.tour_dr_export_title, cue = tap) { TourText(line(R.string.tour_dr_export_1)) })
    add(stop("dr.leave", TourAnchor.DR_LEAVE, R.string.tour_dr_leave_title, cue = { c -> leaveCue(c) }) { c ->
        TourText(
            darkroomGesture(c, NavAction.SWITCH_VIEW)?.let { line(R.string.tour_dr_leave_back_g, TourArg.Gesture(it)) } ?: line(R.string.tour_dr_leave_back),
            line(R.string.tour_dr_leave_saved),
        )
    })
    add(stop("dr.bar", TourAnchor.DR_TABS, R.string.tour_dr_bar_title, cue = tap) { c ->
        TourText(line(R.string.tour_dr_bar_1, TourArg.Tabs(c.bar.filter { it != L1Tab.MORE })), line(R.string.tour_dr_bar_2, settings(SettingsCategory.LOOK)))
    })
    add(stop("dr.handle", TourAnchor.DR_SPLIT, R.string.tour_dr_handle_title, cue = dragUpDown) { TourText(line(R.string.tour_dr_handle_1), line(R.string.tour_dr_handle_2)) })
    if (ctx.simplified) addAll(simplifiedStops())
    else {
        add(stop("dr.sections", when (ctx.modulesView) {
            L1ModulesView.LIST -> TourAnchor.DR_SECTIONS
            L1ModulesView.GRID -> TourAnchor.DR_CHIPS
            L1ModulesView.RAIL -> TourAnchor.DR_RAIL
        }, R.string.tour_dr_groups_title, cue = tap) { c ->
            TourText(
                line(when (c.modulesView) {
                    L1ModulesView.LIST -> R.string.tour_dr_sections_list
                    L1ModulesView.GRID -> R.string.tour_dr_sections_grid
                    L1ModulesView.RAIL -> R.string.tour_dr_sections_rail
                }),
                line(R.string.tour_dr_sections_setting, settings(SettingsCategory.LOOK)),
            )
        })
        add(layoutsStop())
        add(searchStop())
        add(if (ctx.modulesView == L1ModulesView.LIST) moduleListStop() else stop("dr.module", TourAnchor.DR_MODULE, R.string.tour_dr_module_title, cue = tap) { c ->
            TourText(line(if (c.modulesView == L1ModulesView.GRID) R.string.tour_dr_module_tile else R.string.tour_dr_module_row), line(R.string.tour_dr_module_alone))
        })
    }
    // the styles and history tabs, while they are on the bar
    if (L1Tab.STYLES in ctx.bar) add(stop("dr.styles", TourAnchor.tab(L1Tab.STYLES), R.string.tour_dr_styles_title, cue = tap) { TourText(line(R.string.tour_dr_styles_1)) })
    if (L1Tab.HISTORY in ctx.bar) add(stop("dr.history", TourAnchor.tab(L1Tab.HISTORY), R.string.tour_dr_history_title, cue = tap) {
        TourText(line(R.string.tour_dr_history_1), line(R.string.tour_dr_history_2))
    })
}

/** The tablet layout (every theme): history and masks at the left, the photo, the modules at the right. */
private fun tabletDarkroomStops(ctx: TourContext): List<TourStop> = buildList {
    add(photoStop(ctx))
    add(stop("dr.menu", TourAnchor.DR_MENU, R.string.tour_dr_menu_title, cue = tap) { TourText(line(R.string.tour_dr_menu_1), line(R.string.tour_dr_menu_2)) })
    add(stop("dr.leave", TourAnchor.DR_LEAVE, R.string.tour_dr_leave_title, cue = tap) { TourText(line(R.string.tour_dr_leave_switch), line(R.string.tour_dr_leave_saved)) })
    add(stop("dr.tablet.left", TourAnchor.DR_TABLET_LEFT, R.string.tour_dr_tablet_left_title, cue = tap) {
        TourText(line(R.string.tour_dr_tablet_left_1), line(R.string.tour_dr_tablet_left_2))
    })
    add(settingsStop())
    if (ctx.simplified) addAll(simplifiedStops())
    else {
        add(stop("dr.groups", TourAnchor.DR_GROUPS, R.string.tour_dr_groups_title, cue = tap) {
            TourText(line(R.string.tour_dr_groups_tabs), line(R.string.tour_dr_groups_tablet))
        })
        add(searchStop())
        add(moduleListStop())
    }
}

// ------------------------------------------------------------------ the walk after the setup (brief P13c-2)

private fun action(id: String, anchor: String, title: Int, cue: (TourContext) -> TourCue?, body: (TourContext) -> TourText) =
    TourStop(id, anchor, title, floating = false, cue = cue, body = body, waitFor = WalkStops.waits.getValue(id), optional = id in WalkStops.optional)

/**
 * The walk's stops of [view] around the tour's own [stops]. The lighttable: without photos it starts with the way to add
 * some (in place of the "no photos yet" stop), and it ends with "open a photo". The darkroom: its tour, then move a
 * slider, undo, export (in every layout) and back to the lighttable, which replaces the tour's own "leave" and export
 * stops.
 */
private fun walkStops(view: TourView, ctx: TourContext, stops: List<TourStop>): List<TourStop> = when (view) {
    TourView.LIGHTTABLE -> buildList {
        if (!ctx.hasPhotos) add(action(WalkStops.ADD, TourAnchor.LT_LEFT, R.string.tour_lt_empty_title, { c -> if (c.tablet) null else TourCue(CueKind.TAP) }) {
            TourText(line(R.string.walk_add_1), line(R.string.walk_add_2))
        })
        addAll(stops.filter { it.id != "lt.empty" })
        // the double tap is not one of settings › gestures: it always opens (Lighttable.kt), whatever is set
        add(action(WalkStops.OPEN, TourAnchor.LT_PHOTO, R.string.walk_open_title, { TourCue(CueKind.DOUBLE_TAP) }) {
            TourText(line(R.string.walk_open_1), line(R.string.walk_open_2))
        })
    }
    TourView.DARKROOM -> buildList {
        addAll(stops.filter { it.id != "dr.leave" && it.id != "dr.export" })
        // move a slider: exposure (its module, or simplified mode's slider)
        add(action(WalkStops.TRY, TourAnchor.DR_EXPOSURE, R.string.walk_try_title,
            { c -> if (c.simplified) TourCue(CueKind.DRAG, SwipeDir.RIGHT) else TourCue(CueKind.TAP) }) { c ->
            TourText(line(if (c.simplified) R.string.walk_try_simple else R.string.walk_try_modules), line(R.string.walk_try_2))
        })
        add(undoStop(ctx))
        // export: the phone darkroom's button; the photo menu in the panels and on the tablet
        val button = ctx.l1Layout && !ctx.tablet
        add(action(WalkStops.EXPORT, if (button) TourAnchor.DR_EXPORT else TourAnchor.DR_MENU, R.string.walk_export_title, tap) {
            TourText(line(if (button) R.string.walk_export_button else R.string.walk_export_menu), line(R.string.walk_export_next))
        })
        add(action(WalkStops.BACK, TourAnchor.DR_LEAVE, R.string.tour_dr_leave_title, { c -> leaveCue(c) }) { c ->
            val g = darkroomGesture(c, NavAction.SWITCH_VIEW)
            TourText(
                when {
                    c.l1Layout && !c.tablet -> g?.let { line(R.string.tour_dr_leave_back_g, TourArg.Gesture(it)) } ?: line(R.string.tour_dr_leave_back)
                    else -> g?.let { line(R.string.tour_dr_leave_switch_g, TourArg.Gesture(it)) } ?: line(R.string.tour_dr_leave_switch)
                },
                line(R.string.tour_dr_leave_saved),
            )
        })
    }
}

/**
 * Undo: the top bar's button in the phone darkroom and on the tablet; in the panels the gesture on the photo as set, else
 * the history tab's button. The sentence names what the cue shows.
 */
private fun undoStop(ctx: TourContext): TourStop {
    val g = darkroomGesture(ctx, NavAction.UNDO)
    val button = ctx.l1Layout || ctx.tablet
    val anchor = when {
        button -> TourAnchor.DR_UNDO
        g != null -> TourAnchor.DR_PHOTO
        else -> TourAnchor.DR_TABS
    }
    return action(WalkStops.UNDO, anchor, R.string.walk_undo_title, { c ->
        val gg = darkroomGesture(c, NavAction.UNDO)
        if (c.l1Layout || c.tablet || gg == null) TourCue(CueKind.TAP) else gg.cue()
    }) { c ->
        val gg = darkroomGesture(c, NavAction.UNDO)
        TourText(
            when {
                c.l1Layout || c.tablet -> line(R.string.walk_undo_button)
                gg != null -> line(R.string.walk_undo_gesture, TourArg.Gesture(gg))
                else -> line(R.string.walk_undo_history)
            },
            line(R.string.walk_undo_next),
        )
    }
}
