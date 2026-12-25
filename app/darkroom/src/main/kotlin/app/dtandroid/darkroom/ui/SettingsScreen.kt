// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppLanguage
import app.dtandroid.schema.Dt10n
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ExportSettings
import app.dtandroid.darkroom.ExportChoices
import app.dtandroid.darkroom.ExportSize
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.text
import app.dtandroid.darkroom.ExportTarget
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/** Brief P8a: a library folder as the settings list it: its path and how many photos the index has from it. */
data class FolderLine(val path: String, val photos: Int, /** a network folder's name ("823_FUJI · network"), shown instead of its path */ val label: String? = null)

/** Brief P8a: a LightPhotoLibrary server as the settings list it ([key] identifies it for the callbacks). */
data class ServerLine(val key: String, val title: String, val line: String)

/**
 * Brief P8a: what the settings page shows. One page with collapsible groups in darktable's wording (lowercase labels);
 * it replaces the "…" menu of the photo list. [allFilesAccess]: whether the app may read folders in place (Android's
 * "all files access"); null = this build has no folder library. [cacheBytes] / [copiedBytes]: storage numbers, null
 * while being counted.
 */
data class SettingsUi(
    val prefs: AppPrefs = AppPrefs(),
    /** brief P9b: false in the build without the LightPhotoLibrary add-on (no LightPhotoLibrary group, one line in add-ons) */
    val lplIncluded: Boolean = true,
    /** owner, 21 Dec 2026: PFM (the owner's file manager) is installed; without it the "choose folders with PFM" switch is hidden */
    val pfmInstalled: Boolean = true,
    val processing: ProcessingUi = ProcessingUi(),
    val export: ExportSettings = ExportSettings(),
    val folders: List<FolderLine> = emptyList(),
    val allFilesAccess: Boolean? = null,
    val servers: List<ServerLine> = emptyList(),
    val autoSync: Boolean = true,
    val cacheBytes: Long? = null,
    val copiedBytes: Long? = null,
    val appVersion: String = "",
    val engineVersion: String = "",
    val message: String? = null,
    /** brief P8b: the modern darkroom's bottom bar (interface group, shown with that skin); null: not offered */
    val l1: app.dtandroid.darkroom.L1Prefs? = null,
    /** brief P10a: the AI benchmark's progress or result (about group); null: not run yet */
    val aiBench: String? = null,
    val aiBenchBusy: Boolean = false,
    /** brief P10b: settings › AI (null: the group is not shown) */
    val ai: AiUi? = null,
    /** brief X8b: desktop's "show welcome screen on next run" (the setup shows at the next start); null: not offered */
    val showWelcome: Boolean? = null,
    /** owner, 20 Dec 2026: settings › about › app updates (null: the section is not shown) */
    val update: UpdateUi? = null,
)

/**
 * Owner, 20 Dec 2026: the app updates section: [auto] the daily check when the app opens, [status] what the last check
 * found (or the download's progress), [canInstall] whether "download and install" is offered, [busy] while working.
 */
data class UpdateUi(val auto: Boolean = true, val build: String = "", val status: String? = null, val busy: Boolean = false,
                    val canInstall: Boolean = false,
                    /** owner, 20 Dec 2026: Android's "display over other apps" for dt-android (null: the row is not shown) */
                    val overlay: Boolean? = null,
                    /** owner, 21 Dec 2026: what the offered build brings, one short line each */
                    val news: List<String> = emptyList(),
                    /**
                     * owner, 25 Dec 2026: the one update button's label while it works ("checking…", "downloading… 40%",
                     * "installing…"); null: "check now", or "download and install" when a build is offered
                     */
                    val busyLabel: String? = null,
                    /** owner, 25 Dec 2026: the offered build's own title, shown under the button's ⓘ with [build] and [news] */
                    val detail: String? = null)

/** Owner, 20 Dec 2026: what the app updates section's rows do. */
class UpdateActions(val onAuto: (Boolean) -> Unit = {}, val onCheck: () -> Unit = {}, val onInstall: () -> Unit = {},
                    val onOverlay: () -> Unit = {})

/** Brief P8a: what the settings page's controls do; the app fills what it offers (an action left null is not shown). */
class SettingsActions(
    val onBack: () -> Unit = {},
    val onPrefs: ((AppPrefs) -> AppPrefs) -> Unit = {},
    val onLayouts: () -> Unit = {},
    val onAddFolder: (() -> Unit)? = null,
    val onRemoveFolder: ((String) -> Unit)? = null,
    val onRescan: (() -> Unit)? = null,
    val onAllFilesAccess: (() -> Unit)? = null,
    /** brief P13a: settings › about › tutorial: "run the setup again" (null: the row is not shown) */
    val onSetupAgain: (() -> Unit)? = null,
    /** brief P13a: "show the lighttable tour" and "show the darkroom tour" (null: not shown) */
    val onLighttableTour: (() -> Unit)? = null,
    val onDarkroomTour: (() -> Unit)? = null,
    /** brief P13c-2: "show the first steps card" (null: not shown) */
    val onFirstSteps: (() -> Unit)? = null,
    val onServer: (String) -> Unit = {},
    val onAddServer: () -> Unit = {},
    val onAutoSync: (Boolean) -> Unit = {},
    val onGpu: (Boolean) -> Unit = {},
    val onMemory: (ProcessingResources.Choice) -> Unit = {},
    val onCopyGpu: () -> Unit = {},
    val onGpuForce: () -> Unit = {},
    val onExport: ((ExportSettings) -> ExportSettings) -> Unit = {},
    val onImportStyles: () -> Unit = {},
    val onLuts: () -> Unit = {},
    val onClearCache: () -> Unit = {},
    val onProblemReport: () -> Unit = {},
    val onCrashLog: () -> Unit = {},
    /** brief P8b: a change of the modern darkroom's bottom bar */
    val onL1: ((app.dtandroid.darkroom.L1Prefs) -> app.dtandroid.darkroom.L1Prefs) -> Unit = {},
    /** brief P8h item 6: settings › add-ons › "LightPhotoLibrary bridge" switched */
    val onLplBridge: (Boolean) -> Unit = {},
    /** brief P9m: settings › interface › language chosen (the app stores it, tells Android and starts the screen again) */
    val onLanguage: (AppLanguage) -> Unit = {},
    /** brief P10a: settings › about › "run AI benchmark" (null: not offered) and copying its result */
    val onAiBench: (() -> Unit)? = null,
    val onCopyAiBench: () -> Unit = {},
    /** brief P10b: settings › AI */
    val ai: AiActions = AiActions(),
    /** brief P11e: darkroom & processing › "auto-apply pixel workflow defaults" chosen (the app stores it and tells darktable) */
    val onWorkflow: (String) -> Unit = {},
    /** brief X8b: "show welcome screen on next run" switched (null: the row is not shown) */
    val onShowWelcome: ((Boolean) -> Unit)? = null,
    /** brief X8b: settings › editing › styles, presets & LUTs › "presets…" (desktop's preferences › presets; null: not shown) */
    val onPresets: (() -> Unit)? = null,
    /** owner, 20 Dec 2026: settings › about › app updates */
    val update: UpdateActions = UpdateActions(),
) {
    /** brief P13a: whether settings › about has the tutorial section */
    val hasTutorial: Boolean get() = onSetupAgain != null || onLighttableTour != null || onDarkroomTour != null || onShowWelcome != null || onFirstSteps != null
}

/** The groups of the settings page, in order (brief P8a). */
enum class SettingsGroup(val label: String) {
    INTERFACE("interface"), GESTURES("gestures"), LIBRARY("library"), LPL("LightPhotoLibrary"), PROCESSING("darkroom & processing"),
    EXPORT("export"), STYLES("styles, presets & LUTs"),
    /** owner, 20 Dec 2026: new builds from GitHub, at the very top of the page "storage & about" */
    UPDATES("app updates"),
    /** brief P13a: the setup and the guided tours again; first on the page "storage & about" after app updates */
    TUTORIAL("tutorial"),
    STORAGE("storage"), ADDONS("add-ons"), AI("AI"), ABOUT("about");

    /** the group's name in the language in use (the English [label] stays what the tests and descriptions use) */
    fun text(): String = AppText.get(when (this) {
        INTERFACE -> R.string.group_interface; GESTURES -> R.string.group_gestures; LIBRARY -> R.string.group_library; LPL -> R.string.group_lpl
        PROCESSING -> R.string.group_processing; EXPORT -> R.string.group_export; STYLES -> R.string.group_styles
        UPDATES -> R.string.update_group; TUTORIAL -> R.string.settings_tutorial
        STORAGE -> R.string.group_storage; ADDONS -> R.string.group_addons; AI -> R.string.group_ai; ABOUT -> R.string.group_about
    })
}

internal class SettingsList(val title: String, val entries: List<String>, val chosen: Int, val choose: (Int) -> Unit)

/** brief X8: a setting typed in (desktop's text entries: the image information line's pattern) */
internal class SettingsText(val title: String, val initial: String, val set: (String) -> Unit)

/**
 * Brief P11b: the settings' home page lists these few categories (icon, name, what is in it); each opens a short page
 * with its [groups], instead of one long page of every group.
 */
enum class SettingsCategory(val key: String, val icon: DtIcon, val groups: List<SettingsGroup>) {
    LOOK("look", DtIcon.Layout, listOf(SettingsGroup.INTERFACE)),
    TOUCH("touch", DtIcon.PanelLeft, listOf(SettingsGroup.GESTURES)),
    LIBRARY("library", DtIcon.PhotoLibrary, listOf(SettingsGroup.LIBRARY)),
    EDITING("editing", DtIcon.Modules, listOf(SettingsGroup.PROCESSING, SettingsGroup.STYLES)),
    EXPORT("export", DtIcon.Export, listOf(SettingsGroup.EXPORT)),
    CONNECT("connect", DtIcon.Sync, listOf(SettingsGroup.ADDONS, SettingsGroup.LPL)),
    AI("ai", DtIcon.Wand, listOf(SettingsGroup.AI)),
    ABOUT("about", DtIcon.Info, listOf(SettingsGroup.UPDATES, SettingsGroup.TUTORIAL, SettingsGroup.STORAGE, SettingsGroup.ABOUT));

    fun text(): String = AppText.get(when (this) {
        LOOK -> R.string.cat_look; TOUCH -> R.string.cat_touch; LIBRARY -> R.string.cat_library; EDITING -> R.string.cat_editing
        EXPORT -> R.string.cat_export; CONNECT -> R.string.cat_connect; AI -> R.string.cat_ai; ABOUT -> R.string.cat_about
    })

    fun summary(): String = AppText.get(when (this) {
        LOOK -> R.string.cat_look_sum; TOUCH -> R.string.cat_touch_sum; LIBRARY -> R.string.cat_library_sum; EDITING -> R.string.cat_editing_sum
        EXPORT -> R.string.cat_export_sum; CONNECT -> R.string.cat_connect_sum; AI -> R.string.cat_ai_sum; ABOUT -> R.string.cat_about_sum
    })
}

/**
 * Brief P11b: which settings page shows: [page] null is the home page. The app keeps one, so that its system back goes
 * from a page to the home page first ([back]) and "settings…" of the LightPhotoLibrary module opens on its page.
 */
class SettingsNav(initial: SettingsCategory? = null) {
    var page by mutableStateOf(initial)

    /** owner, 21 Dec 2026: what the picture at the top of settings › touch shows (null: the lighttable's first gesture) */
    var gesturePreview by mutableStateOf<GesturePreview?>(null)

    /** brief P11e: the section a search result jumped to (its title): shown and outlined until the page is left */
    var highlight by mutableStateOf<String?>(null)

    /** brief P11e: the search on the home page */
    var query by mutableStateOf("")

    /** back from a page to the home page; false on the home page (settings close) */
    fun back(): Boolean { if (page == null) return false; page = null; highlight = null; return true }

    /** brief P11e: open [cat] at the section titled [section] (gestures: on [tab]) */
    fun jump(cat: SettingsCategory, section: String?, tab: Int? = null) {
        highlight = section
        page = cat
    }
}

/** Owner, 21 Dec 2026: the setting of settings › touch the preview picture shows. */
sealed interface GesturePreview {
    data class Swipe(val view: app.dtandroid.darkroom.NavView, val gesture: app.dtandroid.darkroom.NavGesture) : GesturePreview
    data object LongPress : GesturePreview
    data object Close : GesturePreview
}

/** owner, 21 Dec 2026: the pictures' stand-in darkroom and thumbnails, for the pages that show the real app drawn small */
internal val LocalSettingsPics = androidx.compose.runtime.compositionLocalOf<Pics?> { null }

/** brief P11e: the settings' navigation, for the sections (outline after a search) and the gestures' blocks */
internal val LocalSettingsNav = androidx.compose.runtime.staticCompositionLocalOf<SettingsNav?> { null }

/**
 * The settings. Brief P11b: a home page of categories ([SettingsCategory]), each opening its own page ([nav]). With
 * [initiallyOpen] given, one page of every group instead, those open (the screenshot tests' view of P8a to P11a).
 */
@Composable
fun SettingsScreen(ui: SettingsUi, actions: SettingsActions, modifier: Modifier = Modifier, initiallyOpen: Set<SettingsGroup>? = null,
                   nav: SettingsNav = remember { SettingsNav() },
                   /** owner, 21 Dec 2026: the stand-in darkroom of the pictures (as the setup's), asked for only on the pages that show them */
                   pictures: @Composable () -> app.dtandroid.darkroom.DarkroomController? = { null }) {
    ProvideAppText()
    val c = DtTheme.colors
    var list by remember { mutableStateOf<SettingsList?>(null) }
    var typed by remember { mutableStateOf<SettingsText?>(null) }
    val bridge = ui.lplIncluded && ui.prefs.lplBridgeOn(ui.servers.isNotEmpty())
    // brief P8h item 6: LightPhotoLibrary's settings only while its bridge add-on is on; brief P10b: AI where offered
    // brief P13a: the tutorial's section where the app offers it
    fun shown(g: SettingsGroup) = !(g == SettingsGroup.LPL && !bridge) && !(g == SettingsGroup.AI && ui.ai == null) &&
        !(g == SettingsGroup.TUTORIAL && !actions.hasTutorial) && !(g == SettingsGroup.UPDATES && ui.update == null)
    val page = if (initiallyOpen == null) nav.page?.takeIf { p -> p.groups.any { shown(it) } } else null
    // owner, 21 Dec 2026: touch and editing show the real app drawn small, as the setup does
    val darkroom = if (page == SettingsCategory.TOUCH || page == SettingsCategory.EDITING) pictures() else null
    val pics = Pics(darkroom, rememberSampleThumbnails(darkroom), null)
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsNav provides nav, LocalSettingsPics provides pics) {
    Box(modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize()) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "Back", c.text, { if (page != null) nav.back() else actions.onBack() }, iconSize = DtTheme.sizes.iconLarge)
                DtTopBarTitle(page?.text() ?: stringResource(R.string.settings_title), if (page != null) stringResource(R.string.settings_title) else null)
            }
            Divider()
            ui.message?.let { Line(it, Modifier.padding(vertical = DtTheme.space.s1).semantics { contentDescription = "settings message" }) }
            // brief P11e: a search over every setting, on the home page
            if (initiallyOpen == null && page == null) SettingsSearchLine(nav)
            // owner, 21 Dec 2026: a picture of the gesture last tapped and what it does, kept in sight above the list
            if (page == SettingsCategory.TOUCH) GesturePreviewCard(nav, ui.prefs, pics, ui.l1)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)) {
                when {
                    initiallyOpen != null -> {
                        var open by rememberSaveable { mutableStateOf(initiallyOpen.map { it.name }.toSet()) }
                        for (g in SettingsGroup.entries) {
                            if (!shown(g)) continue
                            val isOpen = g.name in open
                            GroupHeader(g.text(), g.label, isOpen) { open = if (isOpen) open - g.name else open + g.name }
                            if (isOpen) GroupBody(g, ui, actions, bridge, { list = it }, { typed = it }) { nav.page = SettingsCategory.CONNECT; open = open + SettingsGroup.LPL.name }
                        }
                    }
                    page == null && nav.query.isNotBlank() -> SearchResults(nav, settingsIndex(ui, ::shown))
                    page == null -> DtSection(null) {
                        for (cat in SettingsCategory.entries) {
                            if (cat.groups.none { shown(it) }) continue
                            CategoryRow(cat) { nav.jump(cat, null) }
                        }
                    }
                    else -> {
                        // brief P11c: each group is one or more titled sections, so a page needs no band of its own
                        for (g in page.groups.filter { shown(it) }) GroupBody(g, ui, actions, bridge, { list = it }, { typed = it }) { nav.page = SettingsCategory.CONNECT }
                    }
                }
            }
        }
        list?.let { l ->
            Sheet(l.title, { list = null }, DtTheme.sizes.formMaxWidth) {
                for ((i, e) in l.entries.withIndex()) SheetItem(e, enabled = true, selected = i == l.chosen) { l.choose(i); list = null }
            }
        }
        typed?.let { t ->
            TextEntrySheet(t.title, "", t.initial, number = false, onClose = { typed = null }) { v -> t.set(v); typed = null; null }
        }
    }
    }
}

/** One group's settings. [openLpl]: add-ons' "bridge settings…" (LightPhotoLibrary's settings). */
@Composable
private fun GroupBody(g: SettingsGroup, ui: SettingsUi, actions: SettingsActions, bridge: Boolean, choose: (SettingsList) -> Unit,
                      type: (SettingsText) -> Unit, openLpl: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = DtTheme.space.s1, bottom = DtTheme.space.s2)) {
        when (g) {
            SettingsGroup.INTERFACE -> {
                InterfaceGroup(ui, actions, choose)
                DesktopLookSections(ui, actions, type) // brief X8b
            }
            SettingsGroup.GESTURES -> GesturesGroup(ui, actions, choose)
            SettingsGroup.LIBRARY -> {
                LibraryGroup(ui, actions, choose)
                DesktopLibrarySections(ui, actions, choose) // brief X8
            }
            SettingsGroup.LPL -> LplGroup(ui, actions)
            SettingsGroup.PROCESSING -> {
                // owner, 20 Dec 2026: modules or sliders first, where it is seen
                if (ui.l1 != null) EditModeSection(ui.l1, actions.onL1)
                WorkflowSection(ui, actions, choose)
                ProcessingSettings(ui.processing, actions.onGpu, actions.onMemory, actions.onCopyGpu, actions.onGpuForce)
                DesktopOpenclSection(ui, actions, choose) // brief X8b
                DesktopEditingSections(ui, actions, choose, type) // brief X8
            }
            SettingsGroup.EXPORT -> ExportGroup(ui.export, actions, choose)
            SettingsGroup.STYLES -> StylesGroup(actions)
            SettingsGroup.UPDATES -> ui.update?.let { UpdatesSection(it, actions.update) }
            SettingsGroup.TUTORIAL -> TutorialGroup(ui, actions)
            SettingsGroup.STORAGE -> StorageGroup(ui, actions)
            SettingsGroup.ADDONS -> AddonsGroup(ui, actions, bridge, openLpl)
            SettingsGroup.AI -> ui.ai?.let { ai -> AiSettingsGroup(ai, actions.ai, choose, type) }
            SettingsGroup.ABOUT -> AboutGroup(ui, actions)
        }
    }
}

/** Brief P11c: the home page: one card of categories, each with its icon, name and what is in it. */
@Composable
private fun CategoryRow(cat: SettingsCategory, onOpen: () -> Unit) =
    DtSettingRow(cat.text(), onClick = onOpen, sub = cat.summary(), icon = cat.icon, description = "settings ${cat.key}")

/** brief P8d item 10: the shared section header (accent while open) */
@Composable
private fun GroupHeader(text: String, label: String, open: Boolean, onToggle: () -> Unit) =
    DtSectionHeader(text, open, "group $label ${if (open) "open" else "closed"}", onToggle)

/** Brief P11c: a setting chosen from a list: a row with the value under the name; a tap opens the list. */
@Composable
internal fun ChoiceRow(title: String, value: String, entries: List<String>, chosen: Int, choose: (SettingsList) -> Unit, inline: Boolean = false,
                      pick: (Int) -> Unit) =
    DtSettingRow(title, value, { choose(SettingsList(title, entries, chosen, pick)) }, inline = inline)

@Composable
private fun InterfaceGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    // brief P12a: the theme (skin) and, apart from it, its variant (dark, mid grey, light, follow system)
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    DtSection(stringResource(R.string.settings_look), stringResource(R.string.settings_look_note)) {
        DtSectionBody { SkinChooser(ui.prefs.skin, { s -> a.onPrefs { it.copy(skin = s) } }, variant = ui.prefs.theme.variant(systemDark),
            desktopTheme = ui.prefs.desktopTheme) }
    }
    // owner, 13 Dec 2026: the variant row is the skin's own list: desktop's themes for "original darktable"
    if (ui.prefs.skin.desktopThemes) DtSection(stringResource(R.string.settings_theme), stringResource(R.string.settings_desktop_theme_note)) {
        DtSectionBody { DesktopThemeChooser(ui.prefs.desktopTheme) { t -> a.onPrefs { it.copy(desktopTheme = t) } } }
    } else DtSection(stringResource(R.string.settings_theme), stringResource(R.string.settings_variant_note)) {
        DtSectionBody { ThemeChooser(ui.prefs.theme) { m -> a.onPrefs { it.copy(theme = m) } } }
    }
    // brief P9m: the language of the app and of darktable's own text
    DtSection(stringResource(R.string.settings_language), stringResource(R.string.settings_language_note)) {
        LanguageChooser(ui.prefs.language, a.onLanguage) { title, entries, now, pick -> choose(SettingsList(title, entries, now, pick)) }
    }
    // brief P8b: the modern darkroom's bottom bar
    if (DtTheme.l1.layout && ui.l1 != null) {
        DtSection(stringResource(R.string.settings_bottom_bar)) {
            DtSectionBody { app.dtandroid.darkroom.ui.l1.L1BarSettings(ui.l1, a.onL1) }
        }
    }
    SelectionBarSections(ui, a)
    DtSection(stringResource(R.string.settings_module_layout), stringResource(R.string.settings_layouts_note)) {
        // owner, 13 Dec 2026: the layout name ▾ in the darkroom lists only the layouts of the way you edit, chosen in
        // settings › darkroom & processing (owner, 20 Dec 2026: moved there from here)
        DtSettingRow(stringResource(R.string.settings_manage_layouts), onClick = a.onLayouts)
        // owner, 10 Dec 2026: the darktable and sumi themes' module groups as tabs or a strip (modern and soft: "modules as"
        // in the darkroom bottom bar's settings)
        if (!DtTheme.l1.layout && ui.l1 != null) {
            val entries = listOf(stringResource(R.string.settings_groups_tabs), stringResource(R.string.settings_groups_strip))
            val chosen = app.dtandroid.darkroom.GroupsPlacement.entries.indexOf(ui.l1.groupsPlacement)
            ChoiceRow(stringResource(R.string.settings_module_groups), entries[chosen], entries, chosen, choose) { i ->
                a.onL1 { it.copy(groupsPlacement = app.dtandroid.darkroom.GroupsPlacement.entries[i]) }
            }
        }
        // brief P13b-1: the side of the groups, while they sit beside the list (the strip, modern's and soft's rail)
        if (ui.l1 != null && ui.l1.groupsBeside(DtTheme.l1.layout)) {
            val sides = app.dtandroid.darkroom.GroupsSide.entries
            val names = sides.map { it.text() }
            val chosen = sides.indexOf(ui.l1.groupsSide)
            ChoiceRow(stringResource(R.string.settings_groups_side), names[chosen], names, chosen, choose) { i ->
                a.onL1 { it.copy(groupsSide = sides[i]) }
            }
        }
    }
    DtSection(stringResource(R.string.settings_lighttable)) {
        DtSettingRow(stringResource(R.string.settings_start_view), stringResource(R.string.settings_last_collection))
    }
}

/** Brief P13b-1: a side of the module groups, as settings and the setup name it. */
@Composable
internal fun app.dtandroid.darkroom.GroupsSide.text(): String =
    stringResource(if (this == app.dtandroid.darkroom.GroupsSide.LEFT) R.string.groups_side_left else R.string.groups_side_right)

/** Brief P11c: where a gesture is made, the sections of settings › gestures. */
private enum class GestureArea { PHOTO, EDGES, TOP, BOTTOM, TWO }

private fun areaOf(g: app.dtandroid.darkroom.NavGesture): GestureArea = when (g.name.substringBefore('_')) {
    "EDGE" -> GestureArea.EDGES; "TOP" -> GestureArea.TOP; "BOTTOM" -> GestureArea.BOTTOM; "TWO" -> GestureArea.TWO
    else -> GestureArea.PHOTO
}

@Composable
private fun areaText(area: GestureArea): String = stringResource(when (area) {
    GestureArea.PHOTO -> R.string.gsec_photo; GestureArea.EDGES -> R.string.gsec_edges; GestureArea.TOP -> R.string.gsec_top_bar
    GestureArea.BOTTOM -> R.string.gsec_bottom_bar; GestureArea.TWO -> R.string.gsec_two
})

/** the gesture's short name inside its section (the section says where): "swipe left", "from the left edge", "tap" */
@Composable
private fun shortText(g: app.dtandroid.darkroom.NavGesture): String = stringResource(when {
    g.name == "EDGE_LEFT" -> R.string.gshort_from_left
    g.name == "EDGE_RIGHT" -> R.string.gshort_from_right
    g.name.endsWith("TAP") -> R.string.gshort_tap
    else -> when (g.dir) {
        app.dtandroid.darkroom.SwipeDir.LEFT -> R.string.gshort_left; app.dtandroid.darkroom.SwipeDir.RIGHT -> R.string.gshort_right
        app.dtandroid.darkroom.SwipeDir.UP -> R.string.gshort_up; else -> R.string.gshort_down
    }
})

/**
 * Brief P11a/P11c: settings › gestures, one section per view and place (the photo, the edges, a bar, two fingers), each
 * gesture a row with what it does under it; a tap opens the list of that view's actions ("nothing" first). Only changed
 * gestures are stored ([app.dtandroid.darkroom.Gestures]).
 */
@Composable
private fun GesturesGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    // owner, 21 Dec 2026: one list like every other settings page (brief P11d's tabs were the only ones in settings);
    // each section is named by its view and place ("lighttable · top bar")
    val nav = LocalSettingsNav.current ?: remember { SettingsNav() }
    for (view in app.dtandroid.darkroom.NavView.entries) ViewGestures(view, ui, a, choose, nav)
    ClosingSections(ui, a, choose, nav)
}

/** a section of settings › touch: its view and its place, "lighttable · top bar" */
@Composable
private fun gestureSection(view: app.dtandroid.darkroom.NavView, place: String): String = "${view.text()} · $place"

/** settings › touch, one view's gestures: one section per place (the photo, the edges, a bar, two fingers) */
@Composable
private fun ViewGestures(view: app.dtandroid.darkroom.NavView, ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit, nav: SettingsNav) {
    val g = ui.prefs.gestures
    // brief P11b: the lighttable's long press moved here from interface (brief P8i item 2)
    if (view == app.dtandroid.darkroom.NavView.LIGHTTABLE) {
        DtSection(gestureSection(view, stringResource(R.string.gsec_touch_photo)), stringResource(R.string.settings_long_press_note)) {
            val lp = app.dtandroid.darkroom.LongPressAction.entries
            val title = stringResource(R.string.settings_long_press)
            DtSettingRow(title, ui.prefs.longPress.text(), {
                nav.gesturePreview = GesturePreview.LongPress
                choose(SettingsList(title, lp.map { it.text() }, lp.indexOf(ui.prefs.longPress)) { i -> a.onPrefs { it.copy(longPress = lp[i]) } })
            }, inline = true)
        }
    }
    val actions = app.dtandroid.darkroom.NavAction.of(view)
    val byArea = app.dtandroid.darkroom.NavGesture.of(view).groupBy { areaOf(it) }
    for (area in GestureArea.entries) {
        val gestures = byArea[area] ?: continue
        DtSection(gestureSection(view, areaText(area))) {
            for (gesture in gestures) {
                val now = g.action(view, gesture)
                val title = gesture.text()
                DtSettingRow(shortText(gesture), now.text(view), {
                    nav.gesturePreview = GesturePreview.Swipe(view, gesture)
                    choose(SettingsList("${view.text()} · $title", actions.map { it.text(view) }, actions.indexOf(now)) { i ->
                        a.onPrefs { it.copy(gestures = it.gestures.set(view, gesture, actions[i])) }
                    })
                }, inline = true)
            }
        }
    }
}

/** settings › touch, closing & reset: which swipe closes a panel a swipe opened (brief P11b), and back to the defaults */
@Composable
private fun ClosingSections(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit, nav: SettingsNav) {
    val g = ui.prefs.gestures
    DtSection(stringResource(R.string.gsec_closing), stringResource(R.string.gestures_close_note)) {
        val modes = app.dtandroid.darkroom.PanelClose.entries
        val title = stringResource(R.string.gestures_close)
        DtSettingRow(title, g.close.text(), {
            nav.gesturePreview = GesturePreview.Close
            choose(SettingsList(title, modes.map { it.text() }, modes.indexOf(g.close)) { i -> a.onPrefs { it.copy(gestures = it.gestures.copy(close = modes[i])) } })
        })
    }
    DtSection(null, stringResource(R.string.gestures_note)) {
        DtSettingRow(stringResource(R.string.gestures_reset), onClick = { a.onPrefs { it.copy(gestures = app.dtandroid.darkroom.Gestures()) } },
            enabled = g != app.dtandroid.darkroom.Gestures())
    }
}

/**
 * Owner, 21 Dec 2026 ("a barebone mockup up top that, when tapping an option, shows you the result with a little
 * animation"): the setting of settings › touch last tapped, as the setup's pictures show it (the real lighttable or
 * darkroom drawn small, a finger making the gesture and the screen answering), with where it is made and what it does
 * now beside it. It starts again whenever the setting or its value changes.
 */
@Composable
private fun GesturePreviewCard(nav: SettingsNav, prefs: app.dtandroid.darkroom.AppPrefs, p: Pics, l1: app.dtandroid.darkroom.L1Prefs?) {
    val c = DtTheme.colors
    val g = prefs.gestures
    val lt = app.dtandroid.darkroom.NavView.LIGHTTABLE
    val shown = nav.gesturePreview ?: GesturePreview.Swipe(lt,
        app.dtandroid.darkroom.NavGesture.of(lt).firstOrNull { g.action(lt, it) != app.dtandroid.darkroom.NavAction.NONE } ?: app.dtandroid.darkroom.NavGesture.of(lt).first())
    val w = DtTheme.sizes.pictureCard
    val where: String
    val what: String
    when (shown) {
        is GesturePreview.Swipe -> {
            where = "${shown.view.text()} · ${areaText(areaOf(shown.gesture))} · ${shortText(shown.gesture)}"
            what = g.action(shown.view, shown.gesture).text(shown.view)
        }
        GesturePreview.LongPress -> {
            where = "${lt.text()} · ${stringResource(R.string.settings_long_press)}"
            what = prefs.longPress.text()
        }
        GesturePreview.Close -> {
            where = "${lt.text()} · ${stringResource(R.string.gestures_close)}"
            what = g.close.text()
        }
    }
    val description = stringResource(R.string.gpreview_description)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.panel)
            .semantics { contentDescription = "$description: $where, $what" }
            .padding(DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        androidx.compose.runtime.key(shown, what) {
            when (shown) {
                is GesturePreview.Swipe -> GestureActionPicture(shown.view, shown.gesture, g.action(shown.view, shown.gesture), p, l1, w)
                GesturePreview.LongPress -> HoldPicture(prefs.longPress, p, w)
                GesturePreview.Close -> ClosePicture(g, p, w)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(where, DtTheme.type.small, c.textMuted, maxLines = 4)
            DtText(what, DtTheme.type.label, c.accent, maxLines = 4)
            DtText(stringResource(R.string.gpreview_hint), DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1), maxLines = 4)
        }
    }
    Divider()
}

@Composable
private fun LibraryGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val p = ui.prefs
    if (ui.allFilesAccess != null) {
        val note = stringResource(if (ui.allFilesAccess) R.string.settings_folders_in_place else R.string.settings_no_all_files)
        DtSection(stringResource(R.string.settings_folders), note) {
            if (ui.folders.isEmpty()) DtSettingRow(stringResource(R.string.settings_no_folders))
            for (f in ui.folders) {
                val remove: (@Composable () -> Unit)? = a.onRemoveFolder?.let { r -> { DtTextButton(stringResource(R.string.settings_remove), { r(f.path) }, compact = true) } }
                DtSettingRow(f.label ?: f.path, "${f.photos}", icon = DtIcon.Folder, trailing = remove)
            }
            a.onAddFolder?.let { DtSettingRow(stringResource(R.string.settings_add_folder), onClick = it) }
            a.onRescan?.let { DtSettingRow(stringResource(R.string.settings_rescan), onClick = it, enabled = ui.folders.isNotEmpty()) }
            if (!ui.allFilesAccess) a.onAllFilesAccess?.let { DtSettingRow(stringResource(R.string.settings_allow_all_files), onClick = it) }
            // owner, 21 Dec 2026: rows of one kind together; the switch after the buttons, not between them
            if (ui.pfmInstalled) DtSwitchRow(stringResource(R.string.pfm_pick_folders), p.pickWithPfm, { a.onPrefs { it.copy(pickWithPfm = !it.pickWithPfm) } }, sub = stringResource(R.string.pfm_pick_folders_note))
        }
    }
    DtSection(stringResource(R.string.group_library)) {
        DtSwitchRow(stringResource(R.string.settings_check_folders), p.checkFoldersOnOpen, { a.onPrefs { it.copy(checkFoldersOnOpen = !it.checkFoldersOnOpen) } })
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        ChoiceRow(stringResource(R.string.settings_thumb_cache), mb(p.thumbnailCacheMb), choices.map { mb(it) }, choices.indexOf(p.thumbnailCacheMb), choose) { i ->
            a.onPrefs { it.copy(thumbnailCacheMb = choices[i]) }
        }
    }
}

internal fun mb(v: Int) = if (v >= 1024) "${v / 1024} GB" else "$v MB"

@Composable
private fun LplGroup(ui: SettingsUi, a: SettingsActions) {
    DtSection(stringResource(R.string.settings_servers)) {
        if (ui.servers.isEmpty()) DtSettingRow(stringResource(R.string.settings_no_server))
        for (s in ui.servers) DtSettingRow(s.title, s.line, { a.onServer(s.key) }, icon = DtIcon.Sync)
        DtSettingRow(stringResource(R.string.settings_add_server), onClick = a.onAddServer)
    }
    DtSection(stringResource(R.string.group_lpl), stringResource(R.string.settings_lpl_shared_note)) {
        DtSwitchRow(stringResource(R.string.settings_sync_auto), ui.autoSync, { a.onAutoSync(!ui.autoSync) })
        // brief P8h item 2: the activity strip under the lighttable's header
        DtSwitchRow(stringResource(R.string.settings_lpl_progress), ui.prefs.lplProgressInLighttable, {
            a.onPrefs { it.copy(lplProgressInLighttable = !it.lplProgressInLighttable) }
        })
    }
}

/**
 * Brief P8h item 6: the add-ons: today the LightPhotoLibrary bridge (a switch; "bridge settings…" opens its group while
 * it is on).
 */
@Composable
private fun AddonsGroup(ui: SettingsUi, a: SettingsActions, bridge: Boolean, openBridgeSettings: () -> Unit) {
    DtSection(stringResource(R.string.group_addons), if (ui.lplIncluded) stringResource(R.string.settings_lpl_bridge_note) else null) {
        // brief P9b: the build without the add-on says so in one line
        if (!ui.lplIncluded) { DtSettingRow(stringResource(R.string.settings_lpl_not_included)); return@DtSection }
        DtSwitchRow(stringResource(R.string.settings_lpl_bridge), bridge, { a.onLplBridge(!bridge) })
        if (bridge) DtSettingRow(stringResource(R.string.settings_bridge_settings), onClick = openBridgeSettings)
    }
}

@Composable
private fun ExportGroup(set: ExportSettings, a: SettingsActions, choose: (SettingsList) -> Unit) {
    DtSection(stringResource(R.string.group_export), stringResource(R.string.settings_export_note)) {
        val targets = listOf(ExportTarget.DEVICE, ExportTarget.SHARE)
        ChoiceRow(stringResource(R.string.settings_target_storage), set.target.text(), targets.map { it.text() }, targets.indexOf(set.target), choose) { i ->
            a.onExport { it.copy(target = targets[i]) }
        }
        val formats = ExportFormat.entries
        ChoiceRow(stringResource(R.string.settings_file_format), ExportSettings.formatLabel(set.format), formats.map { ExportSettings.formatLabel(it) },
            formats.indexOf(set.format), choose) { i -> a.onExport { it.withFormat(formats[i]) } }
        val depths = ExportSettings.bitDepths(set.format)
        if (depths.size > 1) ChoiceRow(stringResource(R.string.settings_bit_depth), ExportSettings.bitDepthLabel(set.format, set.bitDepth),
            depths.map { ExportSettings.bitDepthLabel(set.format, it) }, depths.indexOf(set.bitDepth), choose) { i ->
            a.onExport { it.copy(bitDepth = depths[i]) }
        }
        if (set.lossy) DtSectionBody {
            Box(Modifier.padding(horizontal = DtTheme.space.s3)) { QualitySlider(set.quality, true) { q -> a.onExport { it.withQuality(q) } } }
        }
        // X1: the quick sizes here; pixels, percent and print size are set on the export screen (shown here as they are)
        val sizes = ExportSize.entries
        ChoiceRow(stringResource(R.string.settings_set_size), set.size?.text() ?: set.sizeLabel, sizes.map { it.text() }, set.size?.let { sizes.indexOf(it) } ?: -1, choose) { i ->
            a.onExport { it.withSize(sizes[i]) }
        }
        val profiles = ExportChoices.PROFILES
        ChoiceRow(stringResource(R.string.settings_profile), profileText(set.profile), profiles.map { profileText(it) }, profiles.indexOf(set.profile), choose) { i ->
            a.onExport { it.copy(profile = profiles[i]) }
        }
        val intents = app.dtandroid.engine.api.ExportIntent.entries
        ChoiceRow(stringResource(R.string.x1_intent), ExportChoices.intentLabel(set.intent), intents.map { ExportChoices.intentLabel(it) }, intents.indexOf(set.intent), choose) { i ->
            a.onExport { it.copy(intent = intents[i]) }
        }
        val conflicts = app.dtandroid.darkroom.ExportConflict.entries
        ChoiceRow(stringResource(R.string.x1_on_conflict), set.onConflict.label, conflicts.map { it.label }, conflicts.indexOf(set.onConflict), choose) { i ->
            a.onExport { it.copy(onConflict = conflicts[i]) }
        }
        // owner, 21 Dec 2026: rows of one kind together; the switch after the lists, not between them
        DtSwitchRow(stringResource(R.string.x1_allow_upscaling), set.upscale, { a.onExport { it.copy(upscale = !it.upscale) } })
    }
}

@Composable
private fun StylesGroup(a: SettingsActions) {
    DtSection(stringResource(R.string.group_styles), stringResource(R.string.settings_styles_note)) {
        DtSettingRow(stringResource(R.string.settings_import_styles), onClick = a.onImportStyles, icon = DtIcon.Styles)
        DtSettingRow(stringResource(R.string.settings_lut_files), onClick = a.onLuts)
        a.onPresets?.let { DtSettingRow(stringResource(R.string.x8b_presets), onClick = it, icon = DtIcon.Presets) }
    }
}

@Composable
private fun StorageGroup(ui: SettingsUi, a: SettingsActions) {
    val counting = stringResource(R.string.settings_counting)
    DtSection(stringResource(R.string.group_storage), stringResource(R.string.settings_cache_note)) {
        DtSettingRow(stringResource(R.string.settings_cache_row), ui.cacheBytes?.let { bytes(it) } ?: counting,
            trailing = { DtTextButton(stringResource(R.string.settings_clear), a.onClearCache, enabled = (ui.cacheBytes ?: 0L) > 0L, compact = true) })
        DtSettingRow(stringResource(R.string.settings_copied_row), ui.copiedBytes?.let { bytes(it) } ?: counting)
    }
}

private fun bytes(b: Long) = when {
    b >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0)
    else -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0)
}

/**
 * Brief P13a 2.10: settings › about › tutorial: the setup again (with the present values filled in) and each guided
 * tour again.
 */
@Composable
private fun TutorialGroup(ui: SettingsUi, a: SettingsActions) {
    DtSection(stringResource(R.string.settings_tutorial)) {
        // brief X8b: desktop's "show welcome screen on next run" (preferences › miscellaneous)
        val welcome = ui.showWelcome
        val onWelcome = a.onShowWelcome
        if (welcome != null && onWelcome != null) DtSwitchRow(stringResource(R.string.x8b_welcome), welcome, { onWelcome(!welcome) })
        a.onSetupAgain?.let { DtSettingRow(stringResource(R.string.settings_tutorial_setup), onClick = it) }
        a.onLighttableTour?.let { DtSettingRow(stringResource(R.string.settings_tutorial_lighttable), onClick = it) }
        a.onDarkroomTour?.let { DtSettingRow(stringResource(R.string.settings_tutorial_darkroom), onClick = it, sub = stringResource(R.string.settings_tutorial_darkroom_note)) }
        a.onFirstSteps?.let { DtSettingRow(stringResource(R.string.settings_tutorial_first_steps), onClick = it) }
    }
}

@Composable
private fun AboutGroup(ui: SettingsUi, a: SettingsActions) {
    DtSection(stringResource(R.string.group_about), stringResource(R.string.settings_about_note)) {
        DtSettingRow("dt-android", ui.appVersion)
        DtSettingRow(stringResource(R.string.about_engine, ui.engineVersion))
        // brief P13b-3: the setup's tone mapper pictures (CC0 asks for no credit; given all the same)
        DtSettingRow(stringResource(R.string.about_sample_photos))
    }
    DtSection(null, stringResource(R.string.settings_problem_note)) {
        DtSettingRow(stringResource(R.string.settings_problem_report), onClick = a.onProblemReport)
        DtSettingRow(stringResource(R.string.settings_crash_log), onClick = a.onCrashLog)
    }
    // brief P10a: darktable's AI features, a measurement only (no interface for them yet)
    a.onAiBench?.let { run ->
        DtSection(AppText.t("AI benchmark (experimental)"),
            AppText.t("Times darktable's AI features on this phone. The first run downloads about 340 MB of models and takes several minutes.")) {
            DtSettingRow(AppText.t("run AI benchmark"), onClick = run, enabled = !ui.aiBenchBusy)
            DtSettingRow(AppText.t("copy result"), onClick = a.onCopyAiBench, enabled = ui.aiBench != null && !ui.aiBenchBusy)
            ui.aiBench?.let {
                DtSectionBody {
                    DtText(it, DtTheme.type.small, DtTheme.colors.text, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s3), maxLines = 200)
                }
            }
        }
    }
}

/** Owner, 20 Dec 2026: settings › about › app updates: new builds from the project's GitHub releases. */
@Composable
private fun UpdatesSection(u: UpdateUi, a: UpdateActions) {
    // owner, 21 Dec 2026: "check now" first, then "download and install"; the two switches together in their own card
    // below (switch, button, switch was confusing)
    DtSection(stringResource(R.string.update_group), stringResource(R.string.update_note)) {
        // owner, 25 Dec 2026: one button whose words follow the state ("check now", "checking…", "download and install",
        // "downloading… 40%", "installing…"); the details (this build, the offered build, what's new) under the ⓘ at its
        // right, which opens them just below the button (the section title's ⓘ keeps the section's note)
        var details by remember { mutableStateOf(false) }
        val offered = u.canInstall
        val label = u.busyLabel ?: stringResource(if (offered) R.string.update_install else R.string.update_check)
        DtSettingRow(label, u.status, onClick = if (offered) a.onInstall else a.onCheck, enabled = !u.busy,
            description = if (offered) "install update" else "check for updates",
            icon = if (offered) DtIcon.SolidArrowDown else DtIcon.Refresh,
            trailing = {
                Box(Modifier.clickable(role = Role.Button) { details = !details }
                    .semantics { contentDescription = if (details) "hide update details" else "show update details" }
                    .padding(DtTheme.space.s1)) {
                    DtIconImage(DtIcon.Info, null, if (details) DtTheme.colors.accent else DtTheme.colors.textMuted, DtTheme.sizes.icon)
                }
            })
        if (details) DtSectionBody {
            Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s3), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                if (u.build.isNotEmpty()) DtText(u.build, DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2)
                u.detail?.let { DtText(it, DtTheme.type.small, DtTheme.colors.text, maxLines = 3) }
                // owner, 21 Dec 2026: a short "what's new" of the offered build
                if (offered && u.news.isNotEmpty()) UpdateNews(u.news)
            }
        }
    }
    DtSection(null) {
        DtSwitchRow(stringResource(R.string.update_auto), u.auto, { a.onAuto(!u.auto) })
        // owner, 20 Dec 2026: with it, the install question shows while another app is open and the app reopens after updating
        u.overlay?.let { on ->
            DtSwitchRow(stringResource(R.string.update_overlay), on, a.onOverlay, sub = stringResource(R.string.update_overlay_note))
        }
    }
}

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) {
    DtText(text, DtTheme.type.small, DtTheme.colors.text,
        modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 4)
}

/**
 * Brief P8d item 8: dark, light or follow system, the chosen one in the accent (as every tab-like choice); brief P12a:
 * and mid grey, two to a row (four did not fit a phone's width with "follow system").
 */
@Composable
fun ThemeChooser(chosen: app.dtandroid.ui.theme.ThemeMode, onChoose: (app.dtandroid.ui.theme.ThemeMode) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for (row in app.dtandroid.ui.theme.ThemeMode.entries.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            for (m in row) DtChoice(m.text(), if (m == chosen) ChoiceState.ON else ChoiceState.OFF, { onChoose(m) },
                Modifier.weight(1f), description = "theme ${m.label}")
        }
    }
}

/**
 * Owner, 13 Dec 2026: the variants of the "original darktable" skin: desktop's themes by desktop's names (preferences ›
 * general › theme), one to a row (the names are long), the chosen one in the accent.
 */
@Composable
fun DesktopThemeChooser(chosen: app.dtandroid.ui.theme.DesktopTheme, onChoose: (app.dtandroid.ui.theme.DesktopTheme) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for (t in app.dtandroid.ui.theme.DesktopTheme.entries)
            DtChoice(t.label, if (t == chosen) ChoiceState.ON else ChoiceState.OFF, { onChoose(t) }, Modifier.fillMaxWidth(),
                description = "desktop theme ${t.key}")
    }
}

/** the export profile's words (brief P9m; darktable's own "image settings" is translated, the colour spaces are names) */
private fun profileText(p: ExportProfile): String = ExportChoices.profileLabel(p)

/**
 * Briefs P9m, LANG: desktop's "interface language" (preferences › general): the phone's language, then every language
 * desktop darktable has (English and its translations, desktop's names and order). One row; a tap opens the list
 * through [open] (title, entries, chosen index, pick), as the other list settings do.
 */
@Composable
fun LanguageChooser(chosen: AppLanguage, onChoose: (AppLanguage) -> Unit, open: (String, List<String>, Int, (Int) -> Unit) -> Unit) {
    val all = AppLanguage.entries
    val title = Dt10n.tr("interface language")
    DtSettingRow(title, chosen.text(), { open(title, all.map { it.text() }, all.indexOf(chosen)) { i -> onChoose(all[i]) } },
        description = "language ${chosen.key}")
}

/**
 * Brief P11e: darktable's "auto-apply pixel workflow defaults" (preferences › processing): the tone mapper a photo
 * without an edit starts with. It also picks the built-in module layouts' variant, as on desktop.
 */
@Composable
private fun WorkflowSection(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val all = app.dtandroid.engine.api.PixelWorkflow.values
    DtSection(stringResource(R.string.settings_new_edits), stringResource(R.string.settings_workflow_note)) {
        ChoiceRow(stringResource(R.string.lay_workflow_title), ui.prefs.workflow, all, all.indexOf(ui.prefs.workflow), choose) { i -> a.onWorkflow(all[i]) }
    }
    // owner (10 Dec 2026): the picked values under the photo are off unless asked for (desktop: its global colour picker module)
    DtSection(stringResource(R.string.settings_picker), stringResource(R.string.settings_picker_values_note)) {
        DtSwitchRow(stringResource(R.string.settings_picker_values), ui.prefs.pickerValues, { a.onPrefs { it.copy(pickerValues = !it.pickerValues) } })
    }
}

// ------------------------------------------------------------------ brief P11e: search

/** One setting the search finds: its [label], the [section] it is in (its title, null: none), the page, gestures' tab. */
internal data class SettingsEntry(val label: String, val section: String?, val cat: SettingsCategory, val tab: Int? = null,
                                  val keywords: String = "")

/** The search line under the title bar of the home page. */
@Composable
private fun SettingsSearchLine(nav: SettingsNav) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.panel)
            .heightIn(min = DtTheme.sizes.touch).padding(start = DtTheme.space.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtIconImage(DtIcon.Search, null, c.textMuted, DtTheme.sizes.icon)
        Box(Modifier.weight(1f).padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
            if (nav.query.isEmpty()) DtText(stringResource(R.string.settings_search_hint), DtTheme.type.label, c.textMuted)
            androidx.compose.foundation.text.BasicTextField(
                value = nav.query,
                onValueChange = { nav.query = it },
                singleLine = true,
                textStyle = DtTheme.type.label.copy(color = c.textBright),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(c.textBright),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search settings" },
            )
        }
        if (nav.query.isNotEmpty()) DtIconButton(DtIcon.Close, "clear search", c.text, onClick = { nav.query = "" })
    }
}

/** Every word of the query in the label, the section, the page's name or the keywords (case and accents aside). */
internal fun settingsMatch(e: SettingsEntry, query: String): Boolean {
    fun norm(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    val hay = norm(listOfNotNull(e.label, e.section, e.cat.text(), e.keywords).joinToString(" "))
    return norm(query).split(Regex("\\s+")).filter { it.isNotEmpty() }.all { it in hay }
}

@Composable
private fun SearchResults(nav: SettingsNav, index: List<SettingsEntry>) {
    val found = index.filter { settingsMatch(it, nav.query) }
    DtSection(stringResource(R.string.settings_search_results, found.size)) {
        if (found.isEmpty()) DtSettingRow(stringResource(R.string.settings_search_none))
        for (e in found) DtSettingRow(e.label, listOfNotNull(e.cat.text(), e.section).distinct().joinToString(" › "),
            { nav.jump(e.cat, e.section, e.tab) }, icon = e.cat.icon)
    }
}

/** brief P11e: the settings the search knows, in the language in use; [shown]: the groups this build and setup show */
@Composable
internal fun settingsIndex(ui: SettingsUi, shown: (SettingsGroup) -> Boolean): List<SettingsEntry> {
    val out = ArrayList<SettingsEntry>()
    @Composable fun s(id: Int) = stringResource(id)
    fun add(label: String, section: String?, cat: SettingsCategory, tab: Int? = null, keywords: String = "") {
        out += SettingsEntry(label, section, cat, tab, keywords)
    }
    val look = SettingsCategory.LOOK
    add(s(R.string.settings_look), s(R.string.settings_look), look, keywords = s(R.string.settings_look_keywords))
    add(s(R.string.settings_theme), s(R.string.settings_theme), look, keywords = s(R.string.settings_theme_keywords))
    add(s(R.string.settings_language), s(R.string.settings_language), look)
    if (DtTheme.l1.layout && ui.l1 != null) add(s(R.string.settings_bottom_bar), s(R.string.settings_bottom_bar), look)
    add(s(R.string.settings_manage_layouts), s(R.string.settings_module_layout), look)
    if (!DtTheme.l1.layout && ui.l1 != null) add(s(R.string.settings_module_groups), s(R.string.settings_module_layout), look)
    if (ui.l1 != null && ui.l1.groupsBeside(DtTheme.l1.layout))
        add(s(R.string.settings_groups_side), s(R.string.settings_module_layout), look, keywords = s(R.string.settings_groups_side_keywords))
    add(s(R.string.settings_selection_bar), s(R.string.settings_selection_bar), look, keywords = s(R.string.settings_selection_keywords))
    add(s(R.string.settings_start_view), s(R.string.settings_lighttable), look)
    desktopLookIndex(::add)

    val touch = SettingsCategory.TOUCH
    add(s(R.string.settings_long_press), gestureSection(app.dtandroid.darkroom.NavView.LIGHTTABLE, s(R.string.gsec_touch_photo)), touch, 0)
    for ((t, view) in app.dtandroid.darkroom.NavView.entries.withIndex())
        for (g in app.dtandroid.darkroom.NavGesture.of(view)) add("${view.text()} · ${g.text()}", gestureSection(view, areaText(areaOf(g))), touch, t)
    add(s(R.string.gestures_close), s(R.string.gsec_closing), touch, 2)
    add(s(R.string.gestures_reset), s(R.string.gsec_closing), touch, 2)

    val lib = SettingsCategory.LIBRARY
    if (ui.allFilesAccess != null) {
        val f = s(R.string.settings_folders)
        add(f, f, lib); add(s(R.string.settings_add_folder), f, lib); add(s(R.string.settings_rescan), f, lib)
        add(s(R.string.settings_allow_all_files), f, lib)
        if (ui.pfmInstalled) add(s(R.string.pfm_pick_folders), f, lib, keywords = "PFM lite files file manager picker")
    }
    val l = s(R.string.group_library)
    add(s(R.string.settings_check_folders), l, lib)
    add(s(R.string.settings_thumb_cache), l, lib)
    desktopLibraryIndex(::add)

    val ed = SettingsCategory.EDITING
    if (ui.l1 != null) add(s(R.string.setup_how_edit), s(R.string.setup_how_edit), ed, keywords = s(R.string.edit_mode_keywords))
    add(s(R.string.lay_workflow_title), s(R.string.settings_new_edits), ed, keywords = s(R.string.settings_workflow_keywords))
    add(s(R.string.settings_picker_values), s(R.string.settings_picker), ed, keywords = "rgb lab")
    desktopEditingIndex(::add)
    add(s(R.string.proc_gpu), s(R.string.proc_gpu), ed, keywords = "gpu opencl")
    add(s(R.string.proc_memory), s(R.string.proc_memory), ed, keywords = "ram")
    val st = s(R.string.group_styles)
    add(s(R.string.settings_import_styles), st, ed, keywords = "dtstyle dtpreset")
    add(s(R.string.settings_lut_files), st, ed, keywords = "lut 3d")
    add(s(R.string.x8b_presets), st, ed, keywords = "dtpreset")

    val ex = SettingsCategory.EXPORT
    val e = s(R.string.group_export)
    for (id in listOf(R.string.settings_target_storage, R.string.settings_file_format, R.string.settings_bit_depth,
                      R.string.settings_set_size, R.string.settings_profile, R.string.x1_allow_upscaling, R.string.x1_intent,
                      R.string.x1_on_conflict)) add(s(id), e, ex)
    add(s(R.string.settings_quality), e, ex, keywords = "jpeg")

    val con = SettingsCategory.CONNECT
    if (ui.lplIncluded) add(s(R.string.settings_lpl_bridge), s(R.string.group_addons), con, keywords = "lpl")
    if (shown(SettingsGroup.LPL)) {
        val sv = s(R.string.settings_servers)
        add(sv, sv, con, keywords = "lpl"); add(s(R.string.settings_add_server), sv, con, keywords = "lpl")
        add(s(R.string.settings_sync_auto), s(R.string.group_lpl), con, keywords = "lpl")
        add(s(R.string.settings_lpl_progress), s(R.string.group_lpl), con, keywords = "lpl")
    }
    if (shown(SettingsGroup.AI)) add(s(R.string.ai_enable), null, SettingsCategory.AI)

    val ab = SettingsCategory.ABOUT
    // brief P13a: the tutorial's rows, found by "tutorial", "guide", "help", "onboarding", "first run"
    if (shown(SettingsGroup.TUTORIAL)) {
        val tut = s(R.string.settings_tutorial)
        val words = s(R.string.settings_tutorial_keywords)
        add(s(R.string.settings_tutorial_setup), tut, ab, keywords = words)
        add(s(R.string.settings_tutorial_lighttable), tut, ab, keywords = words)
        add(s(R.string.settings_tutorial_darkroom), tut, ab, keywords = words)
        add(s(R.string.settings_tutorial_first_steps), tut, ab, keywords = words)
        add(s(R.string.x8b_welcome), tut, ab, keywords = words)
    }
    val sto = s(R.string.group_storage)
    add(s(R.string.settings_cache_row), sto, ab); add(s(R.string.settings_copied_row), sto, ab)
    add(s(R.string.settings_problem_report), null, ab, keywords = "log"); add(s(R.string.settings_crash_log), null, ab, keywords = "log")
    add("dt-android", s(R.string.group_about), ab, keywords = "version")
    if (ui.update != null) add(s(R.string.update_check), s(R.string.update_group), ab, keywords = "update version github apk")
    return out
}

/**
 * Brief P11g: settings › look › the lighttable's selection bar: its buttons in order (up, down, remove), "more" always
 * last, then what can be added (any action of the "more" sheet).
 */
@Composable
private fun SelectionBarSections(ui: SettingsUi, a: SettingsActions) {
    val c = DtTheme.colors
    val bar = ui.prefs.selectionBar
    fun change(f: (app.dtandroid.darkroom.SelectionBar) -> app.dtandroid.darkroom.SelectionBar) = a.onPrefs { it.copy(selectionBar = f(it.selectionBar)) }
    DtSection(stringResource(R.string.settings_selection_bar), stringResource(R.string.settings_selection_bar_note)) {
        for ((i, act) in bar.actions.withIndex()) {
            val name = act.text()
            DtSettingRow(name, icon = act.icon(), trailing = {
                Row {
                    DtIconButton(DtIcon.MoveUp, "move $name up", c.text, { change { it.move(act, -1) } }, enabled = i > 0)
                    DtIconButton(DtIcon.MoveDown, "move $name down", c.text, { change { it.move(act, 1) } }, enabled = i < bar.actions.size - 1)
                    DtIconButton(DtIcon.Remove, "remove $name from the bar", c.text, { change { it.remove(act) } })
                }
            })
        }
        // the bar's own "more", quoted (the word alone is a button of darkroom & processing)
        DtSettingRow("\u201C" + stringResource(R.string.lt_more) + "\u201D", stringResource(R.string.settings_selection_more), icon = DtIcon.More, enabled = false)
    }
    val addable = bar.addable
    DtSection(stringResource(R.string.settings_selection_add), if (addable.isEmpty()) stringResource(R.string.settings_selection_full) else null) {
        for (act in addable) {
            val name = act.text()
            DtSettingRow(name, icon = act.icon(), onClick = { change { it.add(act) } }, description = "add $name to the bar",
                trailing = { DtIconImage(DtIcon.Add, null, c.accent, DtTheme.sizes.icon) })
        }
        DtSettingRow(stringResource(R.string.settings_selection_reset), onClick = { change { app.dtandroid.darkroom.SelectionBar() } },
            enabled = bar != app.dtandroid.darkroom.SelectionBar())
    }
}
