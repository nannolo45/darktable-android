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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppLanguage
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ExportSettings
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
data class FolderLine(val path: String, val photos: Int)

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
)

/** Brief P8a: what the settings page's controls do; the app fills what it offers (an action left null is not shown). */
class SettingsActions(
    val onBack: () -> Unit = {},
    val onPrefs: ((AppPrefs) -> AppPrefs) -> Unit = {},
    val onLayouts: () -> Unit = {},
    val onAddFolder: (() -> Unit)? = null,
    val onRemoveFolder: ((String) -> Unit)? = null,
    val onRescan: (() -> Unit)? = null,
    val onAllFilesAccess: (() -> Unit)? = null,
    /** brief P8a-2: settings › library › "show the first run again" */
    val onFirstRun: (() -> Unit)? = null,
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
)

/** The groups of the settings page, in order (brief P8a). */
enum class SettingsGroup(val label: String) {
    INTERFACE("interface"), GESTURES("gestures"), LIBRARY("library"), LPL("LightPhotoLibrary"), PROCESSING("darkroom & processing"),
    EXPORT("export"), STYLES("styles, presets & LUTs"), STORAGE("storage"), ADDONS("add-ons"), AI("AI"), ABOUT("about");

    /** the group's name in the language in use (the English [label] stays what the tests and descriptions use) */
    fun text(): String = AppText.get(when (this) {
        INTERFACE -> R.string.group_interface; GESTURES -> R.string.group_gestures; LIBRARY -> R.string.group_library; LPL -> R.string.group_lpl
        PROCESSING -> R.string.group_processing; EXPORT -> R.string.group_export; STYLES -> R.string.group_styles
        STORAGE -> R.string.group_storage; ADDONS -> R.string.group_addons; AI -> R.string.group_ai; ABOUT -> R.string.group_about
    })
}

private class SettingsList(val title: String, val entries: List<String>, val chosen: Int, val choose: (Int) -> Unit)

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
    ABOUT("about", DtIcon.Info, listOf(SettingsGroup.STORAGE, SettingsGroup.ABOUT));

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

    /** back from a page to the home page; false on the home page (settings close) */
    fun back(): Boolean { if (page == null) return false; page = null; return true }
}

/**
 * The settings. Brief P11b: a home page of categories ([SettingsCategory]), each opening its own page ([nav]). With
 * [initiallyOpen] given, one page of every group instead, those open (the screenshot tests' view of P8a to P11a).
 */
@Composable
fun SettingsScreen(ui: SettingsUi, actions: SettingsActions, modifier: Modifier = Modifier, initiallyOpen: Set<SettingsGroup>? = null,
                   nav: SettingsNav = remember { SettingsNav() }) {
    ProvideAppText()
    val c = DtTheme.colors
    var list by remember { mutableStateOf<SettingsList?>(null) }
    val bridge = ui.lplIncluded && ui.prefs.lplBridgeOn(ui.servers.isNotEmpty())
    // brief P8h item 6: LightPhotoLibrary's settings only while its bridge add-on is on; brief P10b: AI where offered
    fun shown(g: SettingsGroup) = !(g == SettingsGroup.LPL && !bridge) && !(g == SettingsGroup.AI && ui.ai == null)
    val page = if (initiallyOpen == null) nav.page?.takeIf { p -> p.groups.any { shown(it) } } else null
    Box(modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize()) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "Back", c.text, { if (page != null) nav.page = null else actions.onBack() }, iconSize = DtTheme.sizes.iconLarge)
                DtTopBarTitle(page?.text() ?: stringResource(R.string.settings_title), if (page != null) stringResource(R.string.settings_title) else null)
            }
            Divider()
            ui.message?.let { Line(it, Modifier.semantics { contentDescription = "settings message" }) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)) {
                when {
                    initiallyOpen != null -> {
                        var open by rememberSaveable { mutableStateOf(initiallyOpen.map { it.name }.toSet()) }
                        for (g in SettingsGroup.entries) {
                            if (!shown(g)) continue
                            val isOpen = g.name in open
                            GroupHeader(g.text(), g.label, isOpen) { open = if (isOpen) open - g.name else open + g.name }
                            if (isOpen) GroupBody(g, ui, actions, bridge, { list = it }) { nav.page = SettingsCategory.CONNECT; open = open + SettingsGroup.LPL.name }
                        }
                    }
                    page == null -> {
                        for (cat in SettingsCategory.entries) {
                            if (cat.groups.none { shown(it) }) continue
                            CategoryRow(cat) { nav.page = cat }
                        }
                        Note(stringResource(R.string.settings_home_note))
                    }
                    else -> {
                        val groups = page.groups.filter { shown(it) }
                        for (g in groups) {
                            // one group: the page's title says it; more: each under its own band
                            if (groups.size > 1) { DtSubHeading(g.text(), Modifier.padding(horizontal = DtTheme.space.page).semantics { contentDescription = "group ${g.label}" }); Divider() }
                            GroupBody(g, ui, actions, bridge, { list = it }) { nav.page = SettingsCategory.CONNECT }
                        }
                    }
                }
            }
        }
        list?.let { l ->
            Sheet(l.title, { list = null }, DtTheme.sizes.formMaxWidth) {
                for ((i, e) in l.entries.withIndex()) SheetItem(e, enabled = true, selected = i == l.chosen) { l.choose(i); list = null }
            }
        }
    }
}

/** One group's settings. [openLpl]: add-ons' "bridge settings…" (LightPhotoLibrary's settings). */
@Composable
private fun GroupBody(g: SettingsGroup, ui: SettingsUi, actions: SettingsActions, bridge: Boolean, choose: (SettingsList) -> Unit, openLpl: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = DtTheme.space.s2)) {
        when (g) {
            SettingsGroup.INTERFACE -> InterfaceGroup(ui, actions, choose)
            SettingsGroup.GESTURES -> GesturesGroup(ui, actions, choose)
            SettingsGroup.LIBRARY -> LibraryGroup(ui, actions, choose)
            SettingsGroup.LPL -> LplGroup(ui, actions)
            SettingsGroup.PROCESSING -> ProcessingSettings(ui.processing, actions.onGpu, actions.onMemory, actions.onCopyGpu, actions.onGpuForce)
            SettingsGroup.EXPORT -> ExportGroup(ui.export, actions, choose)
            SettingsGroup.STYLES -> StylesGroup(actions)
            SettingsGroup.STORAGE -> StorageGroup(ui, actions)
            SettingsGroup.ADDONS -> AddonsGroup(ui, actions, bridge, openLpl)
            SettingsGroup.AI -> ui.ai?.let { AiSettingsGroup(it, actions.ai) }
            SettingsGroup.ABOUT -> AboutGroup(ui, actions)
        }
    }
}

/** Brief P11b: a category of the home page: its icon (accent), name, a muted line of what is in it, and a chevron. */
@Composable
private fun CategoryRow(cat: SettingsCategory, onOpen: () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = "settings ${cat.key}" }
            .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        DtIconImage(cat.icon, null, c.accent, DtTheme.sizes.iconLarge)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(cat.text(), DtTheme.type.label, c.textStrong, maxLines = 2)
            DtText(cat.summary(), DtTheme.type.small, c.textMuted, maxLines = 2)
        }
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.rotate(-90f))
    }
    Divider()
}

/** brief P8d item 10: the shared section header (accent while open) */
@Composable
private fun GroupHeader(text: String, label: String, open: Boolean, onToggle: () -> Unit) =
    DtSectionHeader(text, open, "group $label ${if (open) "open" else "closed"}", onToggle)

@Composable
private fun InterfaceGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    SubHeading(stringResource(R.string.settings_look))
    // brief P12a: the theme (skin) and, apart from it, its variant (dark, mid grey, light, follow system)
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    SkinChooser(ui.prefs.skin, { s -> a.onPrefs { it.copy(skin = s) } }, variant = ui.prefs.theme.variant(systemDark))
    Note(stringResource(R.string.settings_look_note))
    SubHeading(stringResource(R.string.settings_theme))
    ThemeChooser(ui.prefs.theme) { m -> a.onPrefs { it.copy(theme = m) } }
    Note(stringResource(R.string.settings_variant_note))
    // brief P9m: the language of the app and of darktable's own text
    SubHeading(stringResource(R.string.settings_language))
    LanguageChooser(ui.prefs.language, a.onLanguage)
    Note(stringResource(R.string.settings_language_note))
    // brief P8b: the modern darkroom's bottom bar
    if (DtTheme.l1.layout && ui.l1 != null) {
        SubHeading(stringResource(R.string.settings_bottom_bar))
        app.dtandroid.darkroom.ui.l1.L1BarSettings(ui.l1, a.onL1)
    }
    SubHeading(stringResource(R.string.settings_module_layout))
    Buttons { DtTextButton(stringResource(R.string.settings_manage_layouts), a.onLayouts) }
    Note(stringResource(R.string.settings_layouts_note))
    SubHeading(stringResource(R.string.settings_start_view))
    Line(stringResource(R.string.settings_last_collection))
}

/**
 * Brief P11a: settings › gestures: per view, each gesture with what it does; a tap opens the list of that view's actions
 * ("nothing" first). Only changed gestures are stored ([app.dtandroid.darkroom.Gestures]).
 */
@Composable
private fun GesturesGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val g = ui.prefs.gestures
    for (view in app.dtandroid.darkroom.NavView.entries) {
        SubHeading(view.text())
        // brief P11b: the lighttable's long press moved here from interface (brief P8i item 2)
        if (view == app.dtandroid.darkroom.NavView.LIGHTTABLE) {
            Column(Modifier.padding(horizontal = DtTheme.space.page)) {
                val lp = app.dtandroid.darkroom.LongPressAction.entries
                val lpTitle = stringResource(R.string.settings_long_press)
                val lpTexts = lp.map { it.text() }
                ListControl(lpTitle, ui.prefs.longPress.text(), true) {
                    choose(SettingsList(lpTitle, lpTexts, lp.indexOf(ui.prefs.longPress)) { i -> a.onPrefs { it.copy(longPress = lp[i]) } })
                }
            }
            Note(stringResource(R.string.settings_long_press_note))
        }
        Column(Modifier.padding(horizontal = DtTheme.space.page)) {
            val actions = app.dtandroid.darkroom.NavAction.of(view)
            for (gesture in app.dtandroid.darkroom.NavGesture.of(view)) {
                val now = g.action(view, gesture)
                val title = gesture.text()
                ListControl(title, now.text(view), true) {
                    choose(SettingsList("${view.text()} · $title", actions.map { it.text(view) }, actions.indexOf(now)) { i ->
                        a.onPrefs { it.copy(gestures = it.gestures.set(view, gesture, actions[i])) }
                    })
                }
            }
        }
    }
    // brief P11b: which swipe closes a panel a swipe opened
    SubHeading(stringResource(R.string.gestures_close))
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        val modes = app.dtandroid.darkroom.PanelClose.entries
        val title = stringResource(R.string.gestures_close)
        ListControl(title, g.close.text(), true) {
            choose(SettingsList(title, modes.map { it.text() }, modes.indexOf(g.close)) { i -> a.onPrefs { it.copy(gestures = it.gestures.copy(close = modes[i])) } })
        }
    }
    Note(stringResource(R.string.gestures_close_note))
    Note(stringResource(R.string.gestures_note))
    Buttons {
        DtTextButton(stringResource(R.string.gestures_reset), { a.onPrefs { it.copy(gestures = app.dtandroid.darkroom.Gestures()) } },
            enabled = g != app.dtandroid.darkroom.Gestures())
    }
}

@Composable
private fun LibraryGroup(ui: SettingsUi, a: SettingsActions, choose: (SettingsList) -> Unit) {
    val p = ui.prefs
    if (ui.allFilesAccess != null) {
        SubHeading(stringResource(R.string.settings_folders))
        if (ui.folders.isEmpty()) Line(stringResource(R.string.settings_no_folders))
        for (f in ui.folders) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
            DtText("${f.path} · ${f.photos}", DtTheme.type.small, DtTheme.colors.text, Modifier.weight(1f), middle = true)
            a.onRemoveFolder?.let { r -> DtTextButton(stringResource(R.string.settings_remove), { r(f.path) }, compact = true) }
        }
        Buttons {
            a.onAddFolder?.let { DtTextButton(stringResource(R.string.settings_add_folder), it) }
            a.onRescan?.let { DtTextButton(stringResource(R.string.settings_rescan), it, enabled = ui.folders.isNotEmpty()) }
        }
        if (ui.allFilesAccess) Note(stringResource(R.string.settings_folders_in_place))
        else {
            Note(stringResource(R.string.settings_no_all_files))
            a.onAllFilesAccess?.let { Buttons { DtTextButton(stringResource(R.string.settings_allow_all_files), it) } }
        }
    }
    a.onFirstRun?.let { Buttons { DtTextButton(stringResource(R.string.settings_first_run), it) } }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl(stringResource(R.string.settings_write_xmp), p.writeXmpNextToPhoto, true) { a.onPrefs { it.copy(writeXmpNextToPhoto = !it.writeXmpNextToPhoto) } }
        ToggleControl(stringResource(R.string.settings_check_folders), p.checkFoldersOnOpen, true) { a.onPrefs { it.copy(checkFoldersOnOpen = !it.checkFoldersOnOpen) } }
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        val cacheTitle = stringResource(R.string.settings_thumb_cache)
        ListControl(cacheTitle, mb(p.thumbnailCacheMb), true) {
            choose(SettingsList(cacheTitle, choices.map { mb(it) }, choices.indexOf(p.thumbnailCacheMb)) { i -> a.onPrefs { it.copy(thumbnailCacheMb = choices[i]) } })
        }
    }
}

private fun mb(v: Int) = if (v >= 1024) "${v / 1024} GB" else "$v MB"

@Composable
private fun LplGroup(ui: SettingsUi, a: SettingsActions) {
    SubHeading(stringResource(R.string.settings_servers))
    if (ui.servers.isEmpty()) Line(stringResource(R.string.settings_no_server))
    for (s in ui.servers) Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { a.onServer(s.key) }
            .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
    ) {
        DtText(s.title, DtTheme.type.label, DtTheme.colors.text, middle = true)
        DtText(s.line, DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2)
    }
    Buttons { DtTextButton(stringResource(R.string.settings_add_server), a.onAddServer) }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl(stringResource(R.string.settings_sync_auto), ui.autoSync, true) { a.onAutoSync(!ui.autoSync) }
        // brief P8h item 2: the activity strip under the lighttable's header
        ToggleControl(stringResource(R.string.settings_lpl_progress), ui.prefs.lplProgressInLighttable, true) {
            a.onPrefs { it.copy(lplProgressInLighttable = !it.lplProgressInLighttable) }
        }
    }
    Note(stringResource(R.string.settings_lpl_shared_note))
}

/**
 * Brief P8h item 6: the add-ons: today the LightPhotoLibrary bridge (a switch; "bridge settings…" opens its group while
 * it is on).
 */
@Composable
private fun AddonsGroup(ui: SettingsUi, a: SettingsActions, bridge: Boolean, openBridgeSettings: () -> Unit) {
    // brief P9b: the build without the add-on says so in one line
    if (!ui.lplIncluded) { Line(stringResource(R.string.settings_lpl_not_included)); return }
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        ToggleControl(stringResource(R.string.settings_lpl_bridge), bridge, true) { a.onLplBridge(!bridge) }
    }
    Note(stringResource(R.string.settings_lpl_bridge_note))
    if (bridge) Buttons { DtTextButton(stringResource(R.string.settings_bridge_settings), openBridgeSettings) }
}

@Composable
private fun ExportGroup(set: ExportSettings, a: SettingsActions, choose: (SettingsList) -> Unit) {
    Note(stringResource(R.string.settings_export_note))
    Column(Modifier.padding(horizontal = DtTheme.space.page)) {
        val targets = listOf(ExportTarget.DEVICE, ExportTarget.SHARE)
        val targetTitle = stringResource(R.string.settings_target_storage)
        val targetTexts = targets.map { it.text() }
        ListControl(targetTitle, set.target.text(), true) {
            choose(SettingsList(targetTitle, targetTexts, targets.indexOf(set.target)) { i -> a.onExport { it.copy(target = targets[i]) } })
        }
        val formats = ExportFormat.entries
        val formatTitle = stringResource(R.string.settings_file_format)
        ListControl(formatTitle, ExportSettings.formatLabel(set.format), true) {
            choose(SettingsList(formatTitle, formats.map { ExportSettings.formatLabel(it) }, formats.indexOf(set.format)) { i -> a.onExport { it.withFormat(formats[i]) } })
        }
        val depths = ExportSettings.bitDepths(set.format)
        val depthTitle = stringResource(R.string.settings_bit_depth)
        if (depths.size > 1) ListControl(depthTitle, "${set.bitDepth} bit", true) {
            choose(SettingsList(depthTitle, depths.map { "$it bit" }, depths.indexOf(set.bitDepth)) { i -> a.onExport { it.copy(bitDepth = depths[i]) } })
        }
        if (set.lossy) QualitySlider(set.quality, true) { q -> a.onExport { it.withQuality(q) } }
        val sizes = ExportSize.entries
        val sizeTitle = stringResource(R.string.settings_set_size)
        val sizeTexts = sizes.map { it.text() }
        ListControl(sizeTitle, set.size.text(), true) {
            choose(SettingsList(sizeTitle, sizeTexts, sizes.indexOf(set.size)) { i -> a.onExport { it.copy(size = sizes[i]) } })
        }
        val profiles = listOf(ExportProfile.IMAGE, ExportProfile.SRGB, ExportProfile.ADOBERGB, ExportProfile.DISPLAYP3)
        val profileTitle = stringResource(R.string.settings_profile)
        val profileTexts = profiles.map { profileText(it) }
        ListControl(profileTitle, profileText(set.profile), true) {
            choose(SettingsList(profileTitle, profileTexts, profiles.indexOf(set.profile)) { i -> a.onExport { it.copy(profile = profiles[i]) } })
        }
    }
}

@Composable
private fun StylesGroup(a: SettingsActions) {
    Buttons {
        DtTextButton(stringResource(R.string.settings_import_styles), a.onImportStyles)
        DtTextButton(stringResource(R.string.settings_lut_files), a.onLuts)
    }
    Note(stringResource(R.string.settings_styles_note))
}

@Composable
private fun StorageGroup(ui: SettingsUi, a: SettingsActions) {
    Line(stringResource(R.string.settings_cache_line) + " " + (ui.cacheBytes?.let { bytes(it) } ?: stringResource(R.string.settings_counting)))
    Buttons { DtTextButton(stringResource(R.string.settings_clear), a.onClearCache, enabled = (ui.cacheBytes ?: 0L) > 0L) }
    Note(stringResource(R.string.settings_cache_note))
    Line(stringResource(R.string.settings_copied_photos) + " " + (ui.copiedBytes?.let { bytes(it) } ?: stringResource(R.string.settings_counting)))
}

private fun bytes(b: Long) = when {
    b >= 1L shl 30 -> String.format(Locale.ROOT, "%.1f GB", b / 1073741824.0)
    else -> String.format(Locale.ROOT, "%.1f MB", b / 1048576.0)
}

@Composable
private fun AboutGroup(ui: SettingsUi, a: SettingsActions) {
    Line("dt-android ${ui.appVersion}")
    Line(stringResource(R.string.about_engine, ui.engineVersion))
    Note(stringResource(R.string.settings_about_note))
    Buttons {
        DtTextButton(stringResource(R.string.settings_problem_report), a.onProblemReport)
        DtTextButton(stringResource(R.string.settings_crash_log), a.onCrashLog)
    }
    Note(stringResource(R.string.settings_problem_note))
    // brief P10a: darktable's AI features, a measurement only (no interface for them yet)
    a.onAiBench?.let { run ->
        SubHeading(AppText.t("AI benchmark (experimental)"))
        Note(AppText.t("Measures darktable's AI features on this phone: object mask, denoise, upscale, raw denoise. The first run gets darktable's four default models (about 340 MB) into the app's storage. It takes several minutes and the phone may get warm."))
        Buttons {
            DtTextButton(AppText.t("run AI benchmark"), run, enabled = !ui.aiBenchBusy)
            DtTextButton(AppText.t("copy result"), a.onCopyAiBench, enabled = ui.aiBench != null && !ui.aiBenchBusy)
        }
        ui.aiBench?.let {
            DtText(it, DtTheme.type.small, DtTheme.colors.text,
                Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 200)
        }
    }
}

@Composable
private fun SubHeading(text: String) = DtSubHeading(text, Modifier.padding(horizontal = DtTheme.space.page)) // brief P8k: the shared subheading

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Row(Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) { content() }
}

@Composable
private fun Note(text: String) = DtNote(text, Modifier.padding(horizontal = DtTheme.space.page)) // brief P8k: the shared help note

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

/** the export profile's words (brief P9m; darktable's own "image settings" is translated, the colour spaces are names) */
private fun profileText(p: ExportProfile): String = when (p) {
    ExportProfile.IMAGE -> AppText.get(R.string.profile_image)
    else -> ExportSettings.profileLabel(p)
}

/** Brief P9m: the phone's language, English or Italiano, the chosen one in the accent (as the theme's choice). */
@Composable
fun LanguageChooser(chosen: AppLanguage, onChoose: (AppLanguage) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for (l in AppLanguage.entries) DtChoice(l.text(), if (l == chosen) ChoiceState.ON else ChoiceState.OFF, { onChoose(l) },
            Modifier.weight(1f), description = "language ${l.key}")
    }
}
