// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.CreateXmp
import app.dtandroid.darkroom.AppLanguage
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.AppSettings
import app.dtandroid.darkroom.ExportChoices
import app.dtandroid.darkroom.ExportSettings
import app.dtandroid.darkroom.ExportSize
import app.dtandroid.darkroom.ExportNames
import app.dtandroid.darkroom.Gestures
import app.dtandroid.darkroom.GroupsPlacement
import app.dtandroid.darkroom.GroupsSide
import app.dtandroid.darkroom.L1ModulesView
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.L1Store
import app.dtandroid.darkroom.LongPressAction
import app.dtandroid.darkroom.NavAction
import app.dtandroid.darkroom.NavGesture
import app.dtandroid.darkroom.NavView
import app.dtandroid.darkroom.PanelClose
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.TutorialStore
import app.dtandroid.darkroom.text
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.PixelWorkflow
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode

/*
 * Brief P13a part A: the setup shown at the first start (and to whoever never went through it): eight steps of choices
 * and a closing "ready" page. It is another face of the settings: every choice is stored the moment it is made, through
 * the stores the settings page uses, so nothing is applied at the end. It replaces brief P8a-2's four-step first run.
 * The model ([SetupStep], [SetupUi], [SetupActions], [gestureSummary]) is plain Kotlin; [SetupScreen] draws it.
 */

/**
 * The setup's pages, in order (owner, 13 Dec 2026: the theme early, so step 2, and the layout that follows from it step 3).
 * [READY] closes the setup and is not counted in "step n of N".
 */
enum class SetupStep(val key: String) {
    WELCOME("welcome"), THEME("theme"), LAYOUT("layout"), PHOTOS("photos"), STORAGE("storage"), WORKFLOW("workflow"),
    GESTURES("gestures"), EXTRAS("extras"), READY("ready");

    companion object {
        /** the pages of a setup, in order; the list is data so that a page which does not apply is left out and "n of N" stays right */
        fun list(): List<SetupStep> = entries

        /** the page after [s] in [steps] (the last stays), and the one before (the first stays) */
        fun next(steps: List<SetupStep>, s: SetupStep): SetupStep = steps.getOrElse(steps.indexOf(s) + 1) { steps.last() }
        fun previous(steps: List<SetupStep>, s: SetupStep): SetupStep = steps.getOrElse(steps.indexOf(s) - 1) { steps.first() }
    }
}

/** The parts of a step that depend on the build: LightPhotoLibrary's server (the photos step), the AI switch (step 8). */
enum class SetupPart { LPL_SERVER, AI }

/** Step 8's line on the GPU: its state only (the switch stays in settings › darkroom & processing). */
enum class SetupGpu { ON, OFF, UNAVAILABLE }

/** What the setup shows: the page and the present values of every setting it offers. */
data class SetupUi(
    val step: SetupStep = SetupStep.WELCOME,
    val prefs: AppPrefs = AppPrefs(),
    val l1: L1Prefs = L1Prefs(),
    val export: ExportSettings = ExportSettings(),
    val folders: List<FolderLine> = emptyList(),
    val allFilesAccess: Boolean = false,
    val hasServer: Boolean = false,
    /** false in the build without the LightPhotoLibrary add-on (its server is not offered) */
    val lplIncluded: Boolean = true,
    /** whether settings show the AI group (the engine of this build has darktable's AI features) */
    val aiOffered: Boolean = true,
    val gpu: SetupGpu = SetupGpu.OFF,
    /** the app offers Android's folder picker for the export folder */
    val canPickExportFolder: Boolean = true,
    /** where photos copied into the app are kept (shown, not chosen) */
    val copyFolder: String? = null,
) {
    /** this build's pages; the photos step's LightPhotoLibrary part and step 8's AI switch are [parts], not pages */
    val steps: List<SetupStep> get() = SetupStep.list()

    /** N of "step n of N": the pages with choices (the closing page is not counted) */
    val count: Int get() = steps.count { it != SetupStep.READY }

    /** n of "step n of N" */
    val number: Int get() = steps.indexOf(step) + 1

    val parts: Set<SetupPart> get() = setOfNotNull(SetupPart.LPL_SERVER.takeIf { lplIncluded }, SetupPart.AI.takeIf { aiOffered })
}

/**
 * What the setup's controls do. The app (or a test) gives the lambdas; the named functions below are the choices the
 * screen makes with them, one per setting, so each can be checked without a screen.
 */
class SetupActions(
    val onStep: (SetupStep) -> Unit = {},
    /** "skip setup" */
    val onSkip: () -> Unit = {},
    /** the last page's buttons: true "show me around", false "skip the tour" */
    val onFinish: (Boolean) -> Unit = {},
    val onPrefs: ((AppPrefs) -> AppPrefs) -> Unit = {},
    val onL1: ((L1Prefs) -> L1Prefs) -> Unit = {},
    val onExport: ((ExportSettings) -> ExportSettings) -> Unit = {},
    /** the tone mapper of new edits: stored and told to darktable (settings › darkroom & processing › new edits) */
    val onWorkflow: (String) -> Unit = {},
    val onLanguage: (AppLanguage) -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRemoveFolder: (String) -> Unit = {},
    val onAllFilesAccess: () -> Unit = {},
    val onServer: () -> Unit = {},
    /** the export folder: true opens Android's folder picker, false goes back to Pictures/darktable */
    val onExportFolder: (Boolean) -> Unit = {},
    val onAi: (Boolean) -> Unit = {},
) {
    fun includeSubfolders(on: Boolean) = onPrefs { it.copy(includeSubfolders = on) }
    fun rawOnly(on: Boolean) = onPrefs { it.copy(ignoreNonRaw = on) }
    fun createXmp(mode: CreateXmp) = onPrefs { it.copy(desktop = it.desktop.copy(createXmp = mode)) }
    fun thumbnailCache(mb: Int) = onPrefs { it.copy(thumbnailCacheMb = mb) }
    fun skin(s: Skin) = onPrefs { it.copy(skin = s) }
    fun theme(m: ThemeMode) = onPrefs { it.copy(theme = m) }
    fun groups(p: GroupsPlacement) = onL1 { it.copy(groupsPlacement = p) }
    fun groupsSide(s: GroupsSide) = onL1 { it.copy(groupsSide = s) }
    fun modulesView(v: L1ModulesView) = onL1 { it.copy(modulesView = v) }
    fun simplified(on: Boolean) = onL1 { it.copy(simplified = on) }
    fun longPress(a: LongPressAction) = onPrefs { it.copy(longPress = a) }
    fun panelClose(c: PanelClose) = onPrefs { it.copy(gestures = it.gestures.copy(close = c)) }
    fun exportFormat(f: ExportFormat) = onExport { it.withFormat(f) }
    fun exportSize(s: ExportSize) = onExport { it.withSize(s) }
    fun exportProfile(p: app.dtandroid.engine.api.ExportProfile) = onExport { it.copy(profile = p) }
}

/**
 * The setup's actions on the app's stores: the settings ([settings], [l1]) are changed as the settings page changes
 * them and [tutorial] is written only by "skip setup" and the last page's buttons. What only the app can do (the
 * folder pickers, the engine, the pages) comes from [host], which is called after the store was written.
 */
fun setupActionsOn(settings: AppSettings, l1: L1Store, tutorial: TutorialStore, host: SetupActions = SetupActions()): SetupActions = SetupActions(
    onStep = host.onStep,
    onSkip = { tutorial.skipSetup(); host.onSkip() },
    onFinish = { tour -> tutorial.finishSetup(tour); host.onFinish(tour) },
    // a setting that cannot be stored on this phone is not changed (as in settings); the setup goes on
    onPrefs = { change -> runCatching { settings.update(change) }; host.onPrefs(change) },
    onL1 = { change -> l1.update(change); host.onL1(change) },
    onExport = host.onExport,
    onWorkflow = { w -> runCatching { settings.update { it.copy(workflow = w) } }; host.onWorkflow(w) },
    onLanguage = host.onLanguage,
    onAddFolder = host.onAddFolder,
    onRemoveFolder = host.onRemoveFolder,
    onAllFilesAccess = host.onAllFilesAccess,
    onServer = host.onServer,
    onExportFolder = host.onExportFolder,
    onAi = host.onAi,
)

/** One line of step 7's "your gestures now": the gestures that do [action] in [view] as they are set (none: a button does it). */
data class GestureLine(val view: NavView, val action: NavAction, val gestures: List<NavGesture>)

/**
 * Brief P13a 2.7: the gestures that decide how the app feels, read from the settings so the list is true whatever is
 * set: the lighttable's side panels, the way to the darkroom, next and previous photo, back to the lighttable, undo.
 */
fun gestureSummary(g: Gestures): List<GestureLine> = listOf(
    NavView.LIGHTTABLE to NavAction.LEFT_PANEL, NavView.LIGHTTABLE to NavAction.RIGHT_PANEL, NavView.LIGHTTABLE to NavAction.SWITCH_VIEW,
    NavView.DARKROOM to NavAction.NEXT_PHOTO, NavView.DARKROOM to NavAction.PREVIOUS_PHOTO, NavView.DARKROOM to NavAction.SWITCH_VIEW,
    NavView.DARKROOM to NavAction.UNDO,
).map { (view, action) -> GestureLine(view, action, NavGesture.of(view).filter { g.action(view, it) == action }) }

private class SetupList(val title: String, val entries: List<String>, val chosen: Int, val choose: (Int) -> Unit)

@Composable
fun SetupScreen(ui: SetupUi, a: SetupActions, modifier: Modifier = Modifier) {
    ProvideAppText()
    val c = DtTheme.colors
    val steps = ui.steps
    val last = ui.step == SetupStep.READY
    var list by remember { mutableStateOf<SetupList?>(null) }
    Box(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
                DtText(if (last) stringResource(R.string.firstrun_t3) else stringResource(R.string.setup_step, ui.number, ui.count),
                    DtTheme.type.small, c.textMuted, Modifier.weight(1f).semantics { contentDescription = "setup step ${ui.step.key}" })
                if (!last) DtTextButton(stringResource(R.string.setup_skip), a.onSkip, compact = true)
            }
            Divider()
            // each page starts at its top
            key(ui.step) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)
                    .padding(bottom = DtTheme.space.s3)) {
                    when (ui.step) {
                        SetupStep.WELCOME -> WelcomeStep(ui, a) { list = it }
                        SetupStep.PHOTOS -> PhotosStep(ui, a)
                        SetupStep.STORAGE -> StorageStep(ui, a) { list = it }
                        SetupStep.THEME -> ThemeStep(ui, a)
                        SetupStep.LAYOUT -> LayoutStep(ui, a)
                        SetupStep.WORKFLOW -> WorkflowStep(ui, a)
                        SetupStep.GESTURES -> GesturesStep(ui, a)
                        SetupStep.EXTRAS -> ExtrasStep(ui, a) { list = it }
                        SetupStep.READY -> ReadyStep(ui, a)
                    }
                    Later(ui)
                }
            }
            Divider()
            Row(Modifier.fillMaxWidth().padding(DtTheme.space.s3), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                if (ui.step != steps.first()) DtTextButton(stringResource(R.string.firstrun_back), { a.onStep(SetupStep.previous(steps, ui.step)) })
                Row(Modifier.weight(1f)) {}
                if (!last) DtTextButton(stringResource(R.string.firstrun_next), { a.onStep(SetupStep.next(steps, ui.step)) }, selected = true)
                else {
                    DtTextButton(stringResource(R.string.setup_skip_tour), { a.onFinish(false) })
                    DtTextButton(stringResource(R.string.setup_show_around), { a.onFinish(true) }, selected = true)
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

// ------------------------------------------------------------------ the pages

/** 2.1: what the app is, and the language. */
@Composable
private fun WelcomeStep(ui: SetupUi, a: SetupActions, choose: (SetupList) -> Unit) {
    Title(stringResource(R.string.firstrun_t0))
    Text(stringResource(R.string.firstrun_t0_a))
    Text(stringResource(R.string.firstrun_t0_b))
    DtSection(stringResource(R.string.settings_language)) {
        LanguageChooser(ui.prefs.language, a.onLanguage) { title, entries, now, pick -> choose(SetupList(title, entries, now, pick)) }
    }
}

/** 2.2: all files access, the folders, how they are read, LightPhotoLibrary. */
@Composable
private fun PhotosStep(ui: SetupUi, a: SetupActions) {
    Title(stringResource(R.string.firstrun_t1))
    Text(stringResource(R.string.firstrun_t1_a))
    DtSection(stringResource(R.string.setup_access), if (ui.allFilesAccess) null else stringResource(R.string.firstrun_t1_b)) {
        DtSettingRow(stringResource(R.string.setup_access),
            stringResource(if (ui.allFilesAccess) R.string.setup_access_granted else R.string.setup_access_missing))
        if (!ui.allFilesAccess) DtSettingRow(stringResource(R.string.settings_allow_all_files), onClick = a.onAllFilesAccess)
    }
    DtSection(stringResource(R.string.settings_folders),
        stringResource(if (ui.allFilesAccess) R.string.setup_folders_note else R.string.setup_folder_first_access)) {
        if (ui.folders.isEmpty()) DtSettingRow(stringResource(R.string.settings_no_folders))
        for (f in ui.folders) DtSettingRow(f.label ?: f.path, pluralStringResource(R.plurals.photos, f.photos, f.photos), icon = DtIcon.Folder,
            trailing = { DtTextButton(stringResource(R.string.settings_remove), { a.onRemoveFolder(f.path) }, compact = true) })
        DtSettingRow(stringResource(R.string.settings_add_folder), onClick = a.onAddFolder, enabled = ui.allFilesAccess)
    }
    DtSection(stringResource(R.string.setup_reading)) {
        DtSwitchRow(stringResource(R.string.setup_include_subfolders), ui.prefs.includeSubfolders, { a.includeSubfolders(!ui.prefs.includeSubfolders) },
            sub = stringResource(R.string.setup_include_subfolders_note))
        DtSwitchRow(stringResource(R.string.setup_raw_only), ui.prefs.ignoreNonRaw, { a.rawOnly(!ui.prefs.ignoreNonRaw) },
            sub = stringResource(R.string.setup_raw_only_note))
    }
    if (SetupPart.LPL_SERVER in ui.parts) DtSection(stringResource(R.string.group_lpl), stringResource(R.string.firstrun_t1_c)) {
        DtSettingRow(stringResource(if (ui.hasServer) R.string.firstrun_lpl_added else R.string.firstrun_lpl_add), onClick = a.onServer)
    }
}

/** 2.3: one card per thing the app writes: edits, exported pictures, photos copied in, thumbnails. */
@Composable
private fun StorageStep(ui: SetupUi, a: SetupActions, choose: (SetupList) -> Unit) {
    val p = ui.prefs
    Title(stringResource(R.string.setup_storage_title))
    Text(stringResource(R.string.setup_storage_intro))
    DtSection(stringResource(R.string.setup_edits)) {
        // desktop's "create XMP files" (never / after edit / on import), the same choice as settings › library
        val modes = CreateXmp.entries
        val title = stringResource(R.string.x8_create_xmp)
        val names = modes.map { createXmpText(it) }
        DtSettingRow(title, createXmpText(p.desktop.createXmp),
            { choose(SetupList(title, names, modes.indexOf(p.desktop.createXmp)) { i -> a.createXmp(modes[i]) }) })
        Text(stringResource(if (p.writeXmpNextToPhoto) R.string.setup_edits_next else R.string.setup_edits_inside))
    }
    DtSection(stringResource(R.string.setup_exports)) {
        DtSettingRow(stringResource(R.string.setup_exports_folder), exportFolderText(ui.export))
        DtSettingRow(stringResource(R.string.p10h_choose_folder), onClick = { a.onExportFolder(true) }, enabled = ui.canPickExportFolder)
        if (ui.export.folder != null) DtSettingRow(stringResource(R.string.setup_exports_default), onClick = { a.onExportFolder(false) })
    }
    DtSection(stringResource(R.string.setup_copies), stringResource(R.string.setup_copies_note, SettingsCategory.ABOUT.text())) {
        DtSettingRow(stringResource(R.string.setup_copies_row), ui.copyFolder)
    }
    DtSection(stringResource(R.string.setup_cache), stringResource(R.string.setup_cache_note)) {
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        val title = stringResource(R.string.settings_thumb_cache)
        DtSettingRow(title, mb(p.thumbnailCacheMb), { choose(SetupList(title, choices.map { mb(it) }, choices.indexOf(p.thumbnailCacheMb)) { i -> a.thumbnailCache(choices[i]) }) })
    }
}

@Composable
private fun exportFolderText(set: ExportSettings): String =
    set.folder?.let { ExportNames.folderLabel(it) } ?: stringResource(R.string.p10h_default_folder)

/** 2.4: the theme and, apart from it, its variant; the setup is drawn in the chosen one at once. */
@Composable
private fun ThemeStep(ui: SetupUi, a: SetupActions) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    Title(stringResource(R.string.firstrun_t2))
    DtSection(stringResource(R.string.settings_look), stringResource(R.string.setup_theme_note)) {
        DtSectionBody { SkinChooser(ui.prefs.skin, { a.skin(it) }, variant = ui.prefs.theme.variant(systemDark), desktopTheme = ui.prefs.desktopTheme) }
    }
    // owner, 13 Dec 2026: "original darktable" lists desktop's themes as its variants
    if (ui.prefs.skin.desktopThemes) DtSection(stringResource(R.string.settings_theme)) {
        DtSectionBody { DesktopThemeChooser(ui.prefs.desktopTheme) { t -> a.onPrefs { it.copy(desktopTheme = t) } } }
    } else DtSection(stringResource(R.string.settings_theme)) {
        DtSectionBody { ThemeChooser(ui.prefs.theme) { a.theme(it) } }
    }
}

/** 2.5: the darkroom's layout, by the theme in use: the panels' module groups, or the phone darkroom's modules view. */
@Composable
private fun LayoutStep(ui: SetupUi, a: SetupActions) {
    val phone = DtTheme.l1.layout
    Title(stringResource(R.string.setup_layout_title))
    Text(stringResource(if (phone) R.string.setup_layout_intro_l1 else R.string.setup_layout_intro_panels))
    val right = ui.l1.groupsSide == GroupsSide.RIGHT
    if (!phone) DtSection(stringResource(R.string.setup_groups)) {
        Option(stringResource(R.string.setup_groups_tabs), stringResource(R.string.setup_groups_tabs_note), ui.l1.groupsPlacement == GroupsPlacement.TABS,
            "module groups tabs", Diagram.TABS) { a.groups(GroupsPlacement.TABS) }
        Option(stringResource(R.string.setup_groups_strip), stringResource(R.string.setup_groups_strip_note), ui.l1.groupsPlacement == GroupsPlacement.STRIP,
            "module groups strip", Diagram.STRIP, mirrored = right) { a.groups(GroupsPlacement.STRIP) }
    } else DtSection(stringResource(R.string.setup_modules_as)) {
        Option(stringResource(R.string.setup_view_list), stringResource(R.string.setup_view_list_note), ui.l1.modulesView == L1ModulesView.LIST,
            "modules as list", Diagram.LIST) { a.modulesView(L1ModulesView.LIST) }
        Option(stringResource(R.string.setup_view_grid), stringResource(R.string.setup_view_grid_note), ui.l1.modulesView == L1ModulesView.GRID,
            "modules as grid", Diagram.GRID) { a.modulesView(L1ModulesView.GRID) }
        Option(stringResource(R.string.setup_view_rail), stringResource(R.string.setup_view_rail_note), ui.l1.modulesView == L1ModulesView.RAIL,
            "modules as rail", Diagram.RAIL, mirrored = right) { a.modulesView(L1ModulesView.RAIL) }
        // the bar as it is now; its editor stays in settings
        DtSettingRow(stringResource(R.string.setup_bottom_bar), ui.l1.bar.joinToString(" · ") { it.label },
            sub = stringResource(R.string.setup_bottom_bar_note, SettingsCategory.LOOK.text()))
    }
    // brief P13b-1: with the groups beside the list (the strip, the rail): on which side, each with its drawing
    if (ui.l1.groupsBeside(phone)) DtSection(stringResource(R.string.settings_groups_side), stringResource(R.string.setup_groups_side_note)) {
        val d = if (phone) Diagram.RAIL else Diagram.STRIP
        Option(stringResource(R.string.setup_side_left), stringResource(R.string.setup_side_left_note), !right,
            "module groups left", d) { a.groupsSide(GroupsSide.LEFT) }
        Option(stringResource(R.string.setup_side_right), stringResource(R.string.setup_side_right_note), right,
            "module groups right", d, mirrored = true) { a.groupsSide(GroupsSide.RIGHT) }
    }
    DtSection(stringResource(R.string.setup_how_edit), stringResource(R.string.setup_how_edit_note)) {
        Option(stringResource(R.string.setup_edit_modules), stringResource(R.string.setup_edit_modules_note), !ui.l1.simplified,
            "edit with modules", Diagram.MODULES) { a.simplified(false) }
        Option(stringResource(R.string.setup_edit_simplified), stringResource(R.string.setup_edit_simplified_note), ui.l1.simplified,
            "edit with simplified sliders", Diagram.SLIDERS) { a.simplified(true) }
    }
}

/** 2.6: darktable's "auto-apply pixel workflow defaults", one choice per value in darktable's order. */
@Composable
private fun WorkflowStep(ui: SetupUi, a: SetupActions) {
    Title(stringResource(R.string.setup_workflow_title))
    Text(stringResource(R.string.setup_workflow_intro))
    DtSection(stringResource(R.string.lay_workflow_title), stringResource(R.string.setup_workflow_note)) {
        for (w in PixelWorkflow.values) Option(w, stringResource(workflowNote(w)), ui.prefs.workflow == w, "workflow $w") { a.onWorkflow(w) }
    }
}

private fun workflowNote(w: String): Int = when (w) {
    PixelWorkflow.SIGMOID -> R.string.setup_wf_sigmoid
    PixelWorkflow.FILMIC -> R.string.setup_wf_filmic
    PixelWorkflow.AGX -> R.string.setup_wf_agx
    PixelWorkflow.SPEKTRAFILM -> R.string.setup_wf_spektrafilm
    PixelWorkflow.DISPLAY -> R.string.setup_wf_display
    else -> R.string.setup_wf_none
}

/** 2.7: the long press, what closes a panel, and the gestures as they are set (read-only). */
@Composable
private fun GesturesStep(ui: SetupUi, a: SetupActions) {
    val g = ui.prefs.gestures
    Title(stringResource(R.string.setup_gestures_title))
    // owner, 13 Dec 2026 ("this screen isn't clear at all in what it does"): what the page is for, each choice with a
    // line on what it does and a small drawing, and the swipes that already work as a list that says it is one
    Text(stringResource(R.string.setup_gestures_intro))
    DtSection(stringResource(R.string.setup_hold_title), stringResource(R.string.setup_hold_note)) {
        for (lp in LongPressAction.entries) Option(stringResource(when (lp) {
            LongPressAction.SELECT -> R.string.setup_hold_select; LongPressAction.QUICK -> R.string.setup_hold_quick
            LongPressAction.ACTIONS -> R.string.setup_hold_actions; LongPressAction.PREVIEW -> R.string.setup_hold_preview
        }), stringResource(when (lp) {
            LongPressAction.SELECT -> R.string.setup_hold_select_sub; LongPressAction.QUICK -> R.string.setup_hold_quick_sub
            LongPressAction.ACTIONS -> R.string.setup_hold_actions_sub; LongPressAction.PREVIEW -> R.string.setup_hold_preview_sub
        }), ui.prefs.longPress == lp, "long press ${lp.key}", when (lp) {
            LongPressAction.SELECT -> Diagram.HOLD_SELECT; LongPressAction.QUICK -> Diagram.HOLD_SHEET
            LongPressAction.ACTIONS -> Diagram.HOLD_PANEL; LongPressAction.PREVIEW -> Diagram.HOLD_PREVIEW
        }) { a.longPress(lp) }
    }
    DtSection(stringResource(R.string.setup_close_title), stringResource(R.string.setup_close_note)) {
        for (m in PanelClose.entries) Option(m.text(), stringResource(when (m) {
            PanelClose.OPPOSITE -> R.string.setup_close_opposite_sub; PanelClose.SAME -> R.string.setup_close_same_sub
            PanelClose.EITHER -> R.string.setup_close_either_sub
        }), g.close == m, "panel close ${m.key}") { a.panelClose(m) }
    }
    // nothing to choose here: what the app does now, every gesture of an action named (no "and 1 more")
    DtSection(stringResource(R.string.setup_swipes_title), stringResource(R.string.setup_swipes_note, SettingsCategory.TOUCH.text())) {
        val or = stringResource(R.string.setup_or)
        for (line in gestureSummary(g)) DtSettingRow("${line.view.text()}: ${line.action.text(line.view)}",
            sub = if (line.gestures.isEmpty()) stringResource(R.string.setup_no_gesture) else line.gestures.joinToString(or) { it.text() })
    }
}

/** 2.8: the AI switch (where settings show the AI group), the export's format and size, the GPU's state. */
@Composable
private fun ExtrasStep(ui: SetupUi, a: SetupActions, choose: (SetupList) -> Unit) {
    Title(stringResource(R.string.setup_extras_title))
    Text(stringResource(R.string.setup_extras_intro))
    if (SetupPart.AI in ui.parts) DtSection(stringResource(R.string.setup_ai), stringResource(R.string.ai_enable_note)) {
        DtSwitchRow(stringResource(R.string.ai_enable), ui.prefs.aiEnabled, { a.onAi(!ui.prefs.aiEnabled) })
    }
    DtSection(stringResource(R.string.setup_export_defaults)) {
        val set = ui.export
        val formats = ExportFormat.entries
        val formatTitle = stringResource(R.string.settings_file_format)
        DtSettingRow(formatTitle, ExportSettings.formatLabel(set.format), {
            choose(SetupList(formatTitle, formats.map { ExportSettings.formatLabel(it) }, formats.indexOf(set.format)) { i -> a.exportFormat(formats[i]) })
        })
        val sizes = ExportSize.entries
        val sizeTitle = stringResource(R.string.settings_set_size)
        DtSettingRow(sizeTitle, set.size?.text() ?: set.sizeLabel, {
            choose(SetupList(sizeTitle, sizes.map { it.text() }, set.size?.let { sizes.indexOf(it) } ?: -1) { i -> a.exportSize(sizes[i]) })
        })
    }
    // owner, 13 Dec 2026: the colour space of exported pictures (the export's "profile", desktop's list)
    DtSection(stringResource(R.string.setup_colour_title), stringResource(R.string.setup_colour_note)) {
        val profiles = ExportChoices.PROFILES
        val title = stringResource(R.string.setup_colour_row)
        DtSettingRow(title, ExportChoices.profileLabel(ui.export.profile), {
            choose(SetupList(title, profiles.map { ExportChoices.profileLabel(it) }, profiles.indexOf(ui.export.profile)) { i -> a.exportProfile(profiles[i]) })
        }, description = "export colour profile")
    }
    DtSection(stringResource(R.string.setup_gpu), stringResource(R.string.setup_gpu_note, SettingsCategory.EDITING.text())) {
        DtSettingRow(stringResource(R.string.setup_gpu), stringResource(when (ui.gpu) {
            SetupGpu.ON -> R.string.setup_gpu_on; SetupGpu.OFF -> R.string.setup_gpu_off; SetupGpu.UNAVAILABLE -> R.string.setup_gpu_unavailable
        }))
    }
}

/** 2.9: what was chosen; a row goes back to its step. The two closing buttons are in the footer. */
@Composable
private fun ReadyStep(ui: SetupUi, a: SetupActions) {
    val p = ui.prefs
    Title(stringResource(R.string.firstrun_t3))
    Text(if (ui.folders.isEmpty()) stringResource(R.string.firstrun_t3_none)
        else pluralStringResource(R.plurals.firstrun_folders, ui.folders.size, ui.folders.size))
    DtSection(stringResource(R.string.setup_summary), stringResource(R.string.setup_summary_note)) {
        Summary("folders", stringResource(R.string.settings_folders),
            if (ui.folders.isEmpty()) stringResource(R.string.setup_none_yet) else pluralStringResource(R.plurals.setup_folders_count, ui.folders.size, ui.folders.size),
            SetupStep.PHOTOS, ui, a)
        Summary("edits", stringResource(R.string.setup_edits),
            createXmpText(p.desktop.createXmp) + " · " + stringResource(if (p.writeXmpNextToPhoto) R.string.setup_edits_next else R.string.setup_edits_inside),
            SetupStep.STORAGE, ui, a)
        Summary("exports", stringResource(R.string.setup_exports), exportFolderText(ui.export), SetupStep.STORAGE, ui, a)
        Summary("theme", stringResource(R.string.settings_look), "${p.skin.text()} · ${if (p.skin.desktopThemes) p.desktopTheme.label else p.theme.text()}", SetupStep.THEME, ui, a)
        val layout = if (DtTheme.l1.layout) stringResource(R.string.setup_modules_as) + " " + stringResource(when (ui.l1.modulesView) {
            L1ModulesView.LIST -> R.string.setup_view_list; L1ModulesView.GRID -> R.string.setup_view_grid; L1ModulesView.RAIL -> R.string.setup_view_rail
        }) else stringResource(if (ui.l1.groupsPlacement == GroupsPlacement.TABS) R.string.setup_groups_tabs else R.string.setup_groups_strip)
        // brief P13b-1: and their side, while they sit beside the list
        val side = if (!ui.l1.groupsBeside(DtTheme.l1.layout)) ""
            else " · " + stringResource(if (ui.l1.groupsSide == GroupsSide.RIGHT) R.string.setup_side_right else R.string.setup_side_left)
        Summary("layout", stringResource(R.string.setup_sum_layout), layout + side, SetupStep.LAYOUT, ui, a)
        Summary("editing", stringResource(R.string.setup_sum_editing),
            stringResource(if (ui.l1.simplified) R.string.setup_edit_simplified else R.string.setup_edit_modules), SetupStep.LAYOUT, ui, a)
        Summary("workflow", stringResource(R.string.setup_sum_workflow), p.workflow, SetupStep.WORKFLOW, ui, a)
    }
}

@Composable
private fun Summary(key: String, label: String, value: String, step: SetupStep, ui: SetupUi, a: SetupActions) {
    if (step in ui.steps) DtSettingRow(label, value, { a.onStep(step) }, description = "summary $key")
}

/** The muted line at the bottom of a page: where the same choices live in settings. */
@Composable
private fun Later(ui: SetupUi) {
    val about = SettingsCategory.ABOUT
    val text = if (ui.step == SetupStep.READY) stringResource(R.string.setup_later_ready, about.text()) else {
        val cats = when (ui.step) {
            SetupStep.WELCOME, SetupStep.THEME, SetupStep.LAYOUT -> listOf(SettingsCategory.LOOK)
            SetupStep.PHOTOS -> listOfNotNull(SettingsCategory.LIBRARY, SettingsCategory.CONNECT.takeIf { SetupPart.LPL_SERVER in ui.parts })
            SetupStep.STORAGE -> listOf(SettingsCategory.LIBRARY, SettingsCategory.EXPORT, about)
            SetupStep.WORKFLOW -> listOf(SettingsCategory.EDITING)
            SetupStep.GESTURES -> listOf(SettingsCategory.TOUCH)
            else -> listOfNotNull(SettingsCategory.AI.takeIf { SetupPart.AI in ui.parts }, SettingsCategory.EXPORT, SettingsCategory.EDITING)
        }
        val paths = ArrayList<String>()
        for (cat in cats) paths += stringResource(R.string.setup_settings_path, cat.text())
        stringResource(R.string.setup_later, paths.joinToString(" · "))
    }
    DtText(text, DtTheme.type.small, DtTheme.colors.textMuted,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page + DtTheme.space.s1, vertical = DtTheme.space.s2)
            .semantics { contentDescription = "setup later" }, maxLines = 6)
}

// ------------------------------------------------------------------ the pieces

@Composable
private fun Title(text: String) = DtText(text, DtTheme.type.title, DtTheme.colors.textStrong,
    Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page).padding(top = DtTheme.space.s3, bottom = DtTheme.space.s1), maxLines = 3)

@Composable
private fun Text(text: String) = DtText(text, DtTheme.type.label, DtTheme.colors.text,
    Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 12)

/** One choice of several, as a settings row: its name, a line on it, a small diagram, and the check on the chosen one. */
@Composable
private fun Option(label: String, sub: String?, chosen: Boolean, description: String, diagram: Diagram? = null, mirrored: Boolean = false,
                   onClick: () -> Unit) {
    val c = DtTheme.colors
    DtSettingRow(label, onClick = onClick, modifier = Modifier.semantics { selected = chosen }, sub = sub, description = description, trailing = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            diagram?.let { LayoutDiagram(it, chosen, mirrored) }
            if (chosen) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon) else Box(Modifier.size(DtTheme.sizes.icon))
        }
    })
}

/** What a diagram of step 2.5 shows: where the photo, the module groups and the modules (or the bar) sit. */
/** Step "touch and gestures": what holding a finger on a photo does: photos selected, a sheet from below, the panel at the side, one photo filling the screen. */
private enum class Diagram { TABS, STRIP, LIST, GRID, RAIL, MODULES, SLIDERS, HOLD_SELECT, HOLD_SHEET, HOLD_PANEL, HOLD_PREVIEW;
    val hold: Boolean get() = name.startsWith("HOLD") }

/**
 * Brief P13a 2.5: a small drawing of a darkroom layout, from theme tokens only: the photo (the disabled text's grey, seen in every theme), the
 * module groups (the accent), the modules (raised blocks) and, for the phone darkroom, the bar at the bottom.
 * [mirrored] (brief P13b-1): the strip or the rail on the right.
 */
@Composable
private fun LayoutDiagram(d: Diagram, chosen: Boolean, mirrored: Boolean = false) {
    val c = DtTheme.colors
    val gap = DtTheme.space.hair
    val shape = RoundedCornerShape(DtTheme.sizes.radiusMark)
    @Composable fun block(m: Modifier, accent: Boolean) = Box(m.clip(shape).background(if (accent) c.accent else c.raised))
    Column(
        Modifier.size(width = DtTheme.sizes.touch, height = DtTheme.sizes.touch + DtTheme.space.s4)
            .clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
            .border(DtTheme.sizes.border, if (chosen) c.accent else c.border, RoundedCornerShape(DtTheme.sizes.radiusControl))
            .background(c.bg).padding(DtTheme.space.s1),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        if (d != Diagram.MODULES && d != Diagram.SLIDERS && !d.hold) Box(Modifier.fillMaxWidth().weight(PHOTO_SHARE).clip(shape).background(c.textDisabled))
        when (d) {
            Diagram.TABS -> {
                Row(Modifier.fillMaxWidth().height(DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(GROUPS) { block(Modifier.weight(1f).fillMaxHeight(), accent = true) }
                }
                Rows(Modifier.fillMaxWidth().weight(1f))
            }
            Diagram.STRIP, Diagram.RAIL -> Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                // brief P13b-1: [mirrored] draws the groups on the right
                val groups: @Composable () -> Unit = {
                    Column(Modifier.width(DtTheme.space.s1).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(GROUPS) { block(Modifier.fillMaxWidth().weight(1f), accent = true) }
                    }
                }
                if (!mirrored) groups()
                Rows(Modifier.weight(1f).fillMaxHeight())
                if (mirrored) groups()
            }
            Diagram.LIST, Diagram.MODULES -> Rows(Modifier.fillMaxWidth().weight(1f))
            // the lighttable's photos; the selected ones, the sheet and the panel in the accent
            Diagram.HOLD_SELECT -> Photos(Modifier.fillMaxWidth().weight(1f), selected = HOLD_SELECTED)
            Diagram.HOLD_SHEET -> {
                Photos(Modifier.fillMaxWidth().weight(1f), selected = 1)
                block(Modifier.fillMaxWidth().weight(PHOTO_SHARE), accent = true)
            }
            Diagram.HOLD_PANEL -> Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Photos(Modifier.weight(1f).fillMaxHeight(), selected = 1, columns = 1)
                block(Modifier.weight(1f).fillMaxHeight(), accent = true)
            }
            Diagram.HOLD_PREVIEW -> Box(Modifier.fillMaxWidth().weight(1f).clip(shape).background(c.textDisabled))
            Diagram.GRID -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) {
                repeat(2) {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(GROUPS) { block(Modifier.weight(1f).fillMaxHeight(), accent = false) }
                    }
                }
            }
            Diagram.SLIDERS -> Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
                // a slider: its track with the filled part in the accent
                for (fill in SLIDER_FILLS) Box(Modifier.fillMaxWidth().height(gap + gap).clip(shape).background(c.sliderTrack)) {
                    Box(Modifier.fillMaxWidth(fill).fillMaxHeight().background(c.accent))
                }
            }
        }
        // the phone darkroom's bar of tabs
        if (d == Diagram.LIST || d == Diagram.GRID || d == Diagram.RAIL) Box(Modifier.fillMaxWidth().height(DtTheme.space.s1).clip(shape).background(c.header))
    }
}

/** the lighttable's photos in a diagram: rows of [columns], the first [selected] in the accent */
@Composable
private fun Photos(modifier: Modifier, selected: Int, columns: Int = 2) {
    val c = DtTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        repeat(GROUPS) { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                repeat(columns) { col ->
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(DtTheme.sizes.radiusMark))
                        .background(if (row * columns + col < selected) c.accent else c.textDisabled))
                }
            }
        }
    }
}

/** the module rows of a diagram */
@Composable
private fun Rows(modifier: Modifier) {
    val c = DtTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        repeat(GROUPS) { Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).background(c.raised)) }
    }
}

/** the photo's share of a diagram's height, against 1 for the modules */
private const val PHOTO_SHARE = 0.9f
private const val GROUPS = 3
/** how many photos the "select" drawing shows selected (a drag selected more than the one held) */
private const val HOLD_SELECTED = 3
private val SLIDER_FILLS = listOf(0.6f, 0.35f, 0.8f, 0.5f)
