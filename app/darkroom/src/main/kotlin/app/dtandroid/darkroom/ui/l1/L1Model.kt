// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import app.dtandroid.darkroom.AppText

import app.dtandroid.darkroom.BottomView
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.GroupTab
import app.dtandroid.darkroom.L1ModulesView
import app.dtandroid.darkroom.L1Page
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Store
import app.dtandroid.darkroom.L1Tab
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.ui.SliderDrag
import app.dtandroid.engine.api.ModuleInstance

/**
 * Brief PUI3a: what the l1 layout shows, worked out from the darkroom's state alone, so it is tested on the JVM
 * without drawing. Every action goes through the existing [DarkroomController] calls; the layout keeps no edit state
 * of its own.
 */

/**
 * Brief P8b: what the l1 panel shows. The bar's tabs ([L1Tab]) choose most of them; "more" opens the rest, and its own
 * pages (image information, the bar's settings).
 */
enum class L1Content(private val en: String) {
    STYLES("styles"), MODULES("modules"), MASKS("masks"), HISTORY("history"), SNAPSHOTS("snapshots"),
    COPY_PASTE("copy & paste"), MORE("more"), INFO("image information"), SETTINGS("darkroom bottom bar");

    /** Brief P9m: the label in the language in use (the constructor holds the English). */
    val label: String get() = AppText.t(en)
}

/** One entry of the sections row: `quick`, the layout's groups in their order, `active`. */
data class L1Section(
    val tab: GroupTab,
    val label: String,
    /** the group's darktable icon name; null for `quick` and `active`, which have their own icons */
    val icon: String?,
    /** the group holds an enabled module that is not at its default (switched on by the user or edited) */
    val marked: Boolean,
)

/** What of the layout's chrome shows. */
data class L1Chrome(
    /** the top bar over the photo (hidden while a slider is dragged) */
    val topBar: Boolean,
    /** the sections and tools rows: left out while an on-photo tool is open */
    val rows: Boolean,
    /** the rows, the panel and the top bar fade while a slider is dragged; only that slider stays */
    val fading: Boolean,
    /** `module · control · value` while a slider is dragged */
    val pill: String?,
)

object L1Model {
    /** The panel's content: the styles while their list is open, else by the darkroom's bottom view and l1's [page]. */
    fun content(s: DarkroomState, page: L1Page): L1Content = when {
        s.overlay == Overlay.Styles -> L1Content.STYLES
        s.view == BottomView.MASKS -> L1Content.MASKS
        s.view == BottomView.HISTORY -> when (page) {
            L1Page.HISTORY -> L1Content.HISTORY
            L1Page.SNAPSHOTS -> L1Content.SNAPSHOTS
            L1Page.COPY_PASTE -> L1Content.COPY_PASTE
            L1Page.MORE -> L1Content.MORE
            L1Page.INFO -> L1Content.INFO
            L1Page.SETTINGS -> L1Content.SETTINGS
        }
        else -> L1Content.MODULES
    }

    /** The bar tab that stands for [c] (quick access: the modules view on its quick access group). */
    private fun tabOf(c: L1Content, s: DarkroomState): L1Tab = when (c) {
        L1Content.STYLES -> L1Tab.STYLES
        L1Content.MODULES -> if (s.group == GroupTab.Quick) L1Tab.QUICK else L1Tab.MODULES
        L1Content.MASKS -> L1Tab.MASKS
        L1Content.HISTORY -> L1Tab.HISTORY
        L1Content.SNAPSHOTS -> L1Tab.SNAPSHOTS
        L1Content.COPY_PASTE -> L1Tab.COPY_PASTE
        L1Content.MORE, L1Content.INFO, L1Content.SETTINGS -> L1Tab.MORE
    }

    /** The bar's chosen tab: the content's own tab when it is on [bar], else "more" (quick access: else "modules"). */
    fun selectedTab(s: DarkroomState, page: L1Page, bar: List<L1Tab>): L1Tab {
        val t = tabOf(content(s, page), s)
        return when {
            t in bar -> t
            t == L1Tab.QUICK && L1Tab.MODULES in bar -> L1Tab.MODULES
            else -> L1Tab.MORE
        }
    }

    /** A page reached from "more" shows a "‹ more" row above it. */
    fun fromMore(s: DarkroomState, page: L1Page, bar: List<L1Tab>): Boolean =
        selectedTab(s, page, bar) == L1Tab.MORE && content(s, page) != L1Content.MORE

    /**
     * A tap on bar tab [t] (or on its entry in "more"). Panel tabs show their content; export, versions and module
     * layout open their screen or sheet, as their entries elsewhere do.
     */
    fun selectTab(controller: DarkroomController, s: DarkroomState, store: L1Store, t: L1Tab) {
        // leaving the styles goes through setOverlay, so their pages are dropped as when their sheet closes
        val leavesStyles = t != L1Tab.STYLES && s.overlay == Overlay.Styles &&
            t != L1Tab.EXPORT && t != L1Tab.VERSIONS && t != L1Tab.LAYOUT
        if (leavesStyles) controller.setOverlay(null)
        fun page(p: L1Page) { store.setPage(p); controller.setView(BottomView.HISTORY) }
        when (t) {
            L1Tab.STYLES -> if (s.overlay == Overlay.Styles) controller.setOverlay(null) else controller.setOverlay(Overlay.Styles)
            L1Tab.MODULES -> {
                controller.setView(BottomView.MODULES)
                // with quick access on the bar, "modules" shows the layout's groups
                if (s.group == GroupTab.Quick && L1Tab.QUICK in store.prefs.value.bar) {
                    controller.selectGroup(if (s.layout.groups.isNotEmpty()) GroupTab.Group(0) else GroupTab.Active)
                }
            }
            L1Tab.QUICK -> {
                controller.setView(BottomView.MODULES)
                if (s.group != GroupTab.Quick) controller.selectGroup(GroupTab.Quick)
            }
            L1Tab.MASKS -> controller.setView(BottomView.MASKS)
            L1Tab.HISTORY -> page(L1Page.HISTORY)
            L1Tab.SNAPSHOTS -> page(L1Page.SNAPSHOTS)
            L1Tab.COPY_PASTE -> page(L1Page.COPY_PASTE)
            L1Tab.MORE -> page(L1Page.MORE)
            L1Tab.EXPORT -> controller.exports.open()
            L1Tab.VERSIONS -> controller.launch { openVersions() }
            L1Tab.LAYOUT -> controller.setOverlay(Overlay.Layouts)
        }
    }

    /** A tab that only opens something (no panel of its own). */
    fun opensElsewhere(t: L1Tab): Boolean = t == L1Tab.EXPORT || t == L1Tab.VERSIONS || t == L1Tab.LAYOUT

    /** An entry of "more" that is a page or a tab: shown in the panel ("‹ more" leads back). */
    fun openPage(controller: DarkroomController, s: DarkroomState, store: L1Store, p: L1Page) {
        if (s.overlay == Overlay.Styles) controller.setOverlay(null)
        store.setPage(p)
        controller.setView(BottomView.HISTORY)
    }

    /** Brief P8b: the key a tab's divider stop is remembered under. */
    fun stopKey(t: L1Tab): String = t.key

    /** A module that is on and not at its default: switched on although off by default, or changed in the history. */
    fun changed(m: ModuleInstance): Boolean = m.enabled && !m.hidden && (!m.defaultEnabled || m.inHistory)

    /**
     * The sections of the active module layout: `quick` first when the layout shows the quick access panel, then
     * its groups in their order, `active` last. A group is marked when it holds a [changed] module.
     */
    fun sections(s: DarkroomState): List<L1Section> = buildList {
        if (s.layout.quickAccessShown) add(L1Section(GroupTab.Quick, "quick", null, marked = false))
        val changedOps = s.modules.filter { changed(it) }.map { it.op }.toSet()
        s.layout.groups.forEachIndexed { i, g ->
            add(L1Section(GroupTab.Group(i), g.name, g.icon, marked = g.modules.any { it in changedOps }))
        }
        add(L1Section(GroupTab.Active, "active", null, marked = false))
    }

    /** The sections row shows with the modules as a list (the grid has chips, the rail its column). */
    fun sectionsShown(c: L1Content, prefs: L1Prefs): Boolean = c == L1Content.MODULES && prefs.modulesView == L1ModulesView.LIST

    /** Brief P8b: the modules grid's chips and the rail's entries: `active`, `quick`, then the layout's groups. */
    fun chips(s: DarkroomState): List<L1Section> {
        val all = sections(s)
        return all.filter { it.tab == GroupTab.Active } + all.filter { it.tab == GroupTab.Quick } + all.filter { it.tab is GroupTab.Group }
    }

    /** Brief P8b: the label of the group a module was opened from in the grid or the rail ("‹ group"). */
    fun groupLabel(s: DarkroomState): String = sections(s).firstOrNull { it.tab == s.group }?.label ?: "modules"

    /** The chosen section; none while the list shows all modules or a search. */
    fun selectedSection(s: DarkroomState): GroupTab? =
        s.group.takeIf { it != GroupTab.AllModules && s.search.isEmpty() && s.forceShow == null }

    /**
     * Choose a section. The controller's group tabs turn a second tap on the chosen group into "all modules", as on
     * desktop; l1 has no such tab, so a tap on the chosen section changes nothing.
     */
    fun selectSection(controller: DarkroomController, s: DarkroomState, tab: GroupTab) {
        if (s.overlay == Overlay.Styles) controller.setOverlay(null)
        if (s.view != BottomView.MODULES) controller.setView(BottomView.MODULES)
        if (selectedSection(s) != tab) controller.selectGroup(tab)
    }

    /** An on-photo tool is open: the crop frame, a colour picker, or a shape being drawn. */
    fun onPhotoTool(s: DarkroomState, drawing: Boolean): Boolean = s.cropTool != null || s.picker != null || drawing

    fun chrome(s: DarkroomState, drawing: Boolean, drag: SliderDrag?): L1Chrome = L1Chrome(
        topBar = drag == null,
        rows = !onPhotoTool(s, drawing),
        fading = drag != null,
        pill = drag?.pill,
    )

    /** The series pill: "n / N". */
    fun seriesPill(s: DarkroomState): String = if (s.series.items.isEmpty()) "" else "${s.index + 1} / ${s.series.items.size}"
}
