// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.CreateXmp
import app.dtandroid.darkroom.CueKind
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.SwipeDir
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.TourCue
import app.dtandroid.darkroom.cue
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
import app.dtandroid.darkroom.speed.Advice
import app.dtandroid.darkroom.speed.PhoneAdvice
import app.dtandroid.darkroom.speed.PhoneProfile
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.PixelWorkflow
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import app.dtandroid.ui.theme.ThemeMode

/*
 * Brief P13a part A: the setup shown at the first start (and to whoever never went through it): ten steps (brief P13c-1: "your phone")
 * (brief P13b-2: the touch step split in two) and a closing "ready" page. It is another face of the settings: every choice is stored the moment it is made, through
 * the stores the settings page uses, so nothing is applied at the end. It replaces brief P8a-2's four-step first run.
 * The model ([SetupStep], [SetupUi], [SetupActions], [gestureSummary]) is plain Kotlin; [SetupScreen] draws it.
 */

/**
 * The setup's pages, in order (owner, 13 Dec 2026: the theme early, so step 2, and the layout that follows from it step 3).
 * Brief P13b-2: touch in two pages, [HOLD] (holding a finger on a photo) and [SWIPES] (the side panels and the swipes).
 * Brief P13c-1: [PHONE] ("your phone") at step 4, so the GPU test it can start runs while the person goes on.
 * [READY] closes the setup and is not counted in "step n of N".
 */
enum class SetupStep(val key: String) {
    WELCOME("welcome"), THEME("theme"), LAYOUT("layout"), PHONE("phone"), PHOTOS("photos"), STORAGE("storage"), WORKFLOW("workflow"),
    HOLD("hold"), SWIPES("swipes"), EXTRAS("extras"), READY("ready");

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

/** The GPU's state as the setup says it (the "your phone" step and the ready page's summary). */
enum class SetupGpu {
    ON, OFF, UNAVAILABLE;

    companion object {
        /** brief P13c-1: no OpenCL library on the phone is "not available"; else the processing settings' switch */
        fun of(phone: PhoneProfile?, processing: ProcessingUi): SetupGpu = when {
            phone != null && !phone.gpuDriver -> UNAVAILABLE
            processing.gpu -> ON
            else -> OFF
        }
    }
}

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
    /** P13d (owner, 21 Dec 2026): the app updates' "check when the app opens"; null: this build has no updater (not offered) */
    val updatesAuto: Boolean? = null,
    /** where photos copied into the app are kept (shown, not chosen) */
    val copyFolder: String? = null,
    /** brief P13c-1: what the app read from the phone (null while it is being read) */
    val phone: PhoneProfile? = null,
    /** brief P13c-1: the processing settings and the GPU's state: memory, the GPU test's progress and its result */
    val processing: ProcessingUi = ProcessingUi(),
) {
    /** brief P13c-1: the "your phone" step's recommendations (none until the phone was read) */
    val advice: List<Advice> get() = phone?.let { PhoneAdvice.recommend(it, prefs, processing) } ?: emptyList()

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
    /** brief P13c-1: darktable resources (settings › editing), used at the next start */
    val onMemory: (ProcessingResources.Choice) -> Unit = {},
    /** brief P13c-1: switch the GPU on through its check, as settings' switch does (test photo fetch included) */
    val onGpuTest: () -> Unit = {},
    /** P13d: settings › storage & about › app updates › "check when the app opens" */
    val onUpdatesAuto: (Boolean) -> Unit = {},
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
    fun exportQuality(q: Int) = onExport { it.withQuality(q) }
    fun exportSize(s: ExportSize) = onExport { it.withSize(s) }
    fun exportProfile(p: app.dtandroid.engine.api.ExportProfile) = onExport { it.copy(profile = p) }

    /** brief P13c-1: "use the recommended settings": every recommendation not yet followed, at once */
    fun useRecommended(advice: List<Advice>) {
        for (x in advice.filterNot { it.matches }) when (x) {
            is Advice.Memory -> onMemory(x.recommended)
            is Advice.ThumbnailCache -> thumbnailCache(x.recommendedMb)
            is Advice.Gpu -> onGpuTest()
        }
    }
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
    onMemory = host.onMemory,
    onGpuTest = host.onGpuTest,
    onUpdatesAuto = host.onUpdatesAuto,
)

/** One line of the swipes step's "swipes that already work": the gestures that do [action] in [view] as they are set (none: a button does it). */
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

internal class SetupList(val title: String, val entries: List<String>, val chosen: Int, val choose: (Int) -> Unit)


/**
 * Brief P13b-2: what the pictures of a page need: the stand-in darkroom (null until it is ready: its pictures show the
 * empty phone), the sample photos' thumbnails, and [fixed], a progress the tests hold every picture at (null: they loop).
 */
internal class Pics(val darkroom: DarkroomController?, val thumbs: Map<Int, ImageBitmap>, val fixed: Float?)

/**
 * The setup. [darkroom]: a darkroom on the stand-in engine for the pictures (never the real engine; the host makes it);
 * [progress]: the tests hold every picture at this point of its loop (null: they move, unless [LocalTutorialMotion] is off).
 */
@Composable
fun SetupScreen(ui: SetupUi, a: SetupActions, modifier: Modifier = Modifier, darkroom: DarkroomController? = null, progress: Float? = null) {
    ProvideAppText()
    val c = DtTheme.colors
    val steps = ui.steps
    val last = ui.step == SetupStep.READY
    var list by remember { mutableStateOf<SetupList?>(null) }
    val pics = Pics(darkroom, rememberSampleThumbnails(darkroom), progress)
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
                        SetupStep.WELCOME -> WelcomeStep(ui, a, pics) { list = it }
                        SetupStep.PHOTOS -> PhotosStep(ui, a, pics)
                        SetupStep.STORAGE -> StorageStep(ui, a, pics) { list = it }
                        SetupStep.THEME -> ThemeStep(ui, a, pics)
                        SetupStep.LAYOUT -> LayoutStep(ui, a, pics)
                        SetupStep.PHONE -> PhoneStep(ui, a) { list = it }
                        SetupStep.WORKFLOW -> WorkflowStep(ui, a)
                        SetupStep.HOLD -> HoldStep(ui, a, pics)
                        SetupStep.SWIPES -> SwipesStep(ui, a, pics)
                        SetupStep.EXTRAS -> ExtrasStep(ui, a) { list = it }
                        SetupStep.READY -> ReadyStep(ui, a, pics)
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

/** 2.1: what the app is, a picture of its two views, and the language. */
@Composable
private fun WelcomeStep(ui: SetupUi, a: SetupActions, p: Pics, choose: (SetupList) -> Unit) {
    Title(stringResource(R.string.firstrun_t0))
    Text(stringResource(R.string.firstrun_t0_a))
    // brief P13b-2: the lighttable ("all your photos") → a double tap on a photo → the darkroom ("edit one photo")
    val w = DtTheme.sizes.pictureMain * PAIR_SHARE
    var answered by remember { mutableStateOf(false) }
    PictureRow {
        Captioned(w, stringResource(R.string.p13b_pic_lighttable)) {
            GesturePicture(w, "picture lighttable double tap", TourCue(CueKind.DOUBLE_TAP), TourAnchor.LT_PHOTO, p.fixed) { progress ->
                val done by remember { derivedStateOf { progress.value >= ANSWER_AT } }
                SideEffectAnswer(done) { answered = it }
                MiniLighttable(SetupSamples.ui, p.thumbs)
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DtIconImage(DtIcon.ArrowRight, null, DtTheme.colors.accent, DtTheme.sizes.icon)
        }
        Captioned(w, stringResource(R.string.p13b_pic_darkroom)) {
            Miniature(w, "picture darkroom", highlight = { answered }) { MiniDarkroom(p.darkroom, ui.l1) }
        }
    }
    Text(stringResource(R.string.firstrun_t0_b))
    DtSection(stringResource(R.string.settings_language)) {
        LanguageChooser(ui.prefs.language, a.onLanguage) { title, entries, now, pick -> choose(SetupList(title, entries, now, pick)) }
    }
}

/** tells [set] when [value] changes (a picture's answer, read by another picture) */
@Composable
private fun SideEffectAnswer(value: Boolean, set: (Boolean) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(value) { set(value) }
}

/** 2.2: all files access, the folders, how they are read, LightPhotoLibrary. */
@Composable
private fun PhotosStep(ui: SetupUi, a: SetupActions, p: Pics) {
    Title(stringResource(R.string.firstrun_t1))
    Text(stringResource(R.string.firstrun_t1_a))
    // brief P13b-2: a folder on the phone → its photos in the lighttable, read where they are
    val w = DtTheme.sizes.pictureMain * PAIR_SHARE
    val files = SetupSamples.rows.take(LISTED_FILES).map { it.fileName to false }
    PictureRow {
        Captioned(w, stringResource(R.string.p13b_pic_folder)) {
            Miniature(w, "picture phone folder") { FolderListing("DCIM/Holiday", files) }
        }
        DtIconImage(DtIcon.ArrowRight, null, DtTheme.colors.accent, DtTheme.sizes.icon)
        Captioned(w, stringResource(R.string.p13b_pic_photos_in)) {
            LoopPicture(w, "picture photos in the lighttable", p.fixed, highlight = { it >= ANSWER_AT }) { progress ->
                val shown by remember { derivedStateOf { progress.value >= ANSWER_AT } }
                MiniLighttable(if (shown) SetupSamples.ui else SetupSamples.ui.copy(rows = emptyList(), inCollection = 0, info = null), p.thumbs)
            }
        }
    }
    DtSection(stringResource(R.string.setup_access), if (ui.allFilesAccess) stringResource(R.string.p13b_access_in_place) else stringResource(R.string.firstrun_t1_b)) {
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
    // each switch with an example of what it does
    DtSection(stringResource(R.string.setup_reading)) {
        DtSwitchRow(stringResource(R.string.setup_include_subfolders), ui.prefs.includeSubfolders, { a.includeSubfolders(!ui.prefs.includeSubfolders) },
            sub = stringResource(R.string.setup_include_subfolders_note) + " " + stringResource(R.string.p13b_subfolders_example))
        DtSwitchRow(stringResource(R.string.setup_raw_only), ui.prefs.ignoreNonRaw, { a.rawOnly(!ui.prefs.ignoreNonRaw) },
            sub = stringResource(R.string.setup_raw_only_note) + " " + stringResource(R.string.p13b_raw_only_example))
    }
    if (SetupPart.LPL_SERVER in ui.parts) DtSection(stringResource(R.string.group_lpl), stringResource(R.string.firstrun_t1_c)) {
        DtSettingRow(stringResource(if (ui.hasServer) R.string.firstrun_lpl_added else R.string.firstrun_lpl_add), onClick = a.onServer)
    }
}

/** A folder as the phone's files show it: its name, then its files ([files]: name and whether it is a sidecar). */
@Composable
private fun FolderListing(folder: String, files: List<Pair<String, Boolean>>) {
    Column(Modifier.fillMaxSize().background(DtTheme.colors.bg)) {
        DtSettingRow(folder, icon = DtIcon.Folder)
        Divider()
        for ((name, sidecar) in files) DtSettingRow(name, icon = if (sidecar) DtIcon.Sidecar else DtIcon.File)
    }
}

/** 2.3: one card per thing the app writes: edits, exported pictures, photos copied in, thumbnails. */
@Composable
private fun StorageStep(ui: SetupUi, a: SetupActions, p: Pics, choose: (SetupList) -> Unit) {
    val prefs = ui.prefs
    Title(stringResource(R.string.setup_storage_title))
    Text(stringResource(R.string.setup_storage_intro))
    // brief P13b-2: the photo's folder, and the edit's sidecar appearing beside the photo (none with "never")
    val written = prefs.desktop.createXmp != CreateXmp.NEVER
    val w = DtTheme.sizes.pictureMain
    PictureRow {
        Captioned(w, stringResource(if (written) R.string.p13b_pic_xmp else R.string.p13b_pic_xmp_never)) {
            LoopPicture(w, "picture sidecar", p.fixed, highlight = { written && it >= ANSWER_AT }, heightShare = LISTING_SHARE) { progress ->
                val shown by remember { derivedStateOf { written && progress.value >= ANSWER_AT } }
                FolderListing("DCIM/Holiday", listOf(SAMPLE_RAW to false) + (if (shown) listOf("$SAMPLE_RAW.xmp" to true) else emptyList()))
            }
        }
    }
    DtSection(stringResource(R.string.setup_edits)) {
        // desktop's "create XMP files" (never / after edit / on import), the same choice as settings › library
        val modes = CreateXmp.entries
        val title = stringResource(R.string.x8_create_xmp)
        val names = modes.map { createXmpText(it) }
        DtSettingRow(title, createXmpText(prefs.desktop.createXmp),
            { choose(SetupList(title, names, modes.indexOf(prefs.desktop.createXmp)) { i -> a.createXmp(modes[i]) }) })
        Text(stringResource(if (prefs.writeXmpNextToPhoto) R.string.setup_edits_next else R.string.setup_edits_inside))
    }
    DtSection(stringResource(R.string.setup_exports)) {
        // the export folder with an arrow: exported pictures go there
        DtSettingRow(stringResource(R.string.setup_exports_folder), exportFolderText(ui.export), trailing = {
            DtIconImage(DtIcon.ArrowRight, null, DtTheme.colors.accent, DtTheme.sizes.icon)
        })
        DtSettingRow(stringResource(R.string.p10h_choose_folder), onClick = { a.onExportFolder(true) }, enabled = ui.canPickExportFolder)
        if (ui.export.folder != null) DtSettingRow(stringResource(R.string.setup_exports_default), onClick = { a.onExportFolder(false) })
    }
    DtSection(stringResource(R.string.setup_copies), stringResource(R.string.setup_copies_note, SettingsCategory.ABOUT.text())) {
        DtSettingRow(stringResource(R.string.setup_copies_row), ui.copyFolder)
    }
    DtSection(stringResource(R.string.setup_cache), stringResource(R.string.setup_cache_note)) {
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        val title = stringResource(R.string.settings_thumb_cache)
        DtSettingRow(title, mb(prefs.thumbnailCacheMb), { choose(SetupList(title, choices.map { mb(it) }, choices.indexOf(prefs.thumbnailCacheMb)) { i -> a.thumbnailCache(choices[i]) }) },
            sub = stringResource(R.string.p13b_cache_what))
    }
}

@Composable
private fun exportFolderText(set: ExportSettings): String =
    set.folder?.let { ExportNames.folderLabel(it) } ?: stringResource(R.string.p10h_default_folder)

/** 2.4: the theme and, apart from it, its variant; the setup is drawn in the chosen one at once, and so are the pictures. */
@Composable
private fun ThemeStep(ui: SetupUi, a: SetupActions, p: Pics) {
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val variant = ui.prefs.theme.variant(systemDark)
    Title(stringResource(R.string.firstrun_t2))
    // brief P13b-2: the darkroom and the lighttable in the chosen theme and variant (its own tokens), redrawn at a tap
    val tokens = remember(ui.prefs.skin, variant, ui.prefs.desktopTheme) { DtTokens.load(ui.prefs.skin, variant, ui.prefs.desktopTheme) }
    val w = DtTheme.sizes.pictureMain * PAIR_SHARE
    PictureRow {
        Captioned(w, stringResource(R.string.p13b_pic_your_darkroom)) {
            Miniature(w, "picture theme darkroom") { DtTheme(tokens) { MiniDarkroom(p.darkroom, ui.l1) } }
        }
        Captioned(w, stringResource(R.string.p13b_pic_your_lighttable)) {
            Miniature(w, "picture theme lighttable") { DtTheme(tokens) { MiniLighttable(SetupSamples.ui, p.thumbs) } }
        }
    }
    DtSection(stringResource(R.string.settings_look), stringResource(R.string.setup_theme_note)) {
        DtSectionBody { SkinChooser(ui.prefs.skin, { a.skin(it) }, variant = variant, desktopTheme = ui.prefs.desktopTheme) }
    }
    // owner, 13 Dec 2026: "original darktable" lists desktop's themes as its variants
    if (ui.prefs.skin.desktopThemes) DtSection(stringResource(R.string.settings_theme)) {
        DtSectionBody { DesktopThemeChooser(ui.prefs.desktopTheme) { t -> a.onPrefs { it.copy(desktopTheme = t) } } }
    } else DtSection(stringResource(R.string.settings_theme)) {
        DtSectionBody { ThemeChooser(ui.prefs.theme) { a.theme(it) } }
    }
}

/**
 * 2.5: the darkroom's layout, by the theme in use: the panels' module groups, or the phone darkroom's modules view. Brief
 * P13b-2: "your darkroom" at the top, redrawn with every choice, its parts named; each choice shows the real darkroom with it.
 */
@Composable
private fun LayoutStep(ui: SetupUi, a: SetupActions, p: Pics) {
    val phone = DtTheme.l1.layout
    val l1 = ui.l1
    Title(stringResource(R.string.setup_layout_title))
    Text(stringResource(if (phone) R.string.setup_layout_intro_l1 else R.string.setup_layout_intro_panels))
    YourDarkroom(p, l1, DtTheme.sizes.pictureMain * BIG_SHARE)
    val right = l1.groupsSide == GroupsSide.RIGHT
    @Composable fun pic(description: String, prefs: L1Prefs) =
        Miniature(DtTheme.sizes.pictureOption, "picture $description") { MiniDarkroom(p.darkroom, prefs) }
    val groupsNote = stringResource(R.string.p13b_groups_what)
    if (!phone) DtSection(stringResource(R.string.setup_groups), groupsNote) {
        PictureOption(stringResource(R.string.setup_groups_tabs), stringResource(R.string.setup_groups_tabs_note), l1.groupsPlacement == GroupsPlacement.TABS,
            "module groups tabs", { a.groups(GroupsPlacement.TABS) }) { pic("groups tabs", l1.copy(groupsPlacement = GroupsPlacement.TABS, simplified = false)) }
        PictureOption(stringResource(R.string.setup_groups_strip), stringResource(R.string.setup_groups_strip_note), l1.groupsPlacement == GroupsPlacement.STRIP,
            "module groups strip", { a.groups(GroupsPlacement.STRIP) }) { pic("groups strip", l1.copy(groupsPlacement = GroupsPlacement.STRIP, simplified = false)) }
    } else DtSection(stringResource(R.string.setup_modules_as), groupsNote) {
        for (v in L1ModulesView.entries) PictureOption(stringResource(when (v) {
            L1ModulesView.LIST -> R.string.setup_view_list; L1ModulesView.GRID -> R.string.setup_view_grid; L1ModulesView.RAIL -> R.string.setup_view_rail
        }), stringResource(when (v) {
            L1ModulesView.LIST -> R.string.setup_view_list_note; L1ModulesView.GRID -> R.string.setup_view_grid_note; L1ModulesView.RAIL -> R.string.setup_view_rail_note
        }), l1.modulesView == v, "modules as ${v.key}", { a.modulesView(v) }) { pic("modules as ${v.key}", l1.copy(modulesView = v, simplified = false)) }
        // the bar as it is now; its editor stays in settings
        DtSettingRow(stringResource(R.string.setup_bottom_bar), l1.bar.joinToString(" · ") { it.label },
            sub = stringResource(R.string.setup_bottom_bar_note, SettingsCategory.LOOK.text()))
    }
    // brief P13b-1: with the groups beside the list (the strip, the rail): on which side, each with its picture
    if (l1.groupsBeside(phone)) DtSection(stringResource(R.string.settings_groups_side), stringResource(R.string.setup_groups_side_note)) {
        PictureOption(stringResource(R.string.setup_side_left), stringResource(R.string.setup_side_left_note), !right,
            "module groups left", { a.groupsSide(GroupsSide.LEFT) }) { pic("groups left", l1.copy(groupsSide = GroupsSide.LEFT)) }
        PictureOption(stringResource(R.string.setup_side_right), stringResource(R.string.setup_side_right_note), right,
            "module groups right", { a.groupsSide(GroupsSide.RIGHT) }) { pic("groups right", l1.copy(groupsSide = GroupsSide.RIGHT)) }
    }
    DtSection(stringResource(R.string.setup_how_edit), stringResource(R.string.setup_how_edit_note)) {
        PictureOption(stringResource(R.string.setup_edit_modules), stringResource(R.string.setup_edit_modules_note), !l1.simplified,
            "edit with modules", { a.simplified(false) }) { pic("edit with modules", l1.copy(simplified = false)) }
        PictureOption(stringResource(R.string.setup_edit_simplified), stringResource(R.string.setup_edit_simplified_note), l1.simplified,
            "edit with simplified sliders", { a.simplified(true) }) { pic("edit with simplified sliders", l1.copy(simplified = true)) }
    }
}

/**
 * "Your darkroom": the real darkroom with [l1]'s choices, [width] wide, and beside it the names of its parts ("photo",
 * "module groups", "modules"; in simplified mode the slider groups and the sliders), each with a leader line to the part.
 */
@Composable
private fun YourDarkroom(p: Pics, l1: L1Prefs, width: Dp) {
    val c = DtTheme.colors
    val z = DtTheme.sizes
    val phone = DtTheme.l1.layout
    val density = LocalDensity.current
    var anchors by remember { mutableStateOf<MiniAnchors?>(null) }
    val parts = listOf(
        TourAnchor.DR_PHOTO to R.string.p13b_label_photo,
        (if (l1.simplified) TourAnchor.DR_SIMPLE_GROUPS else if (!phone) TourAnchor.DR_GROUPS else when (l1.modulesView) {
            L1ModulesView.LIST -> TourAnchor.DR_SECTIONS; L1ModulesView.GRID -> TourAnchor.DR_CHIPS; L1ModulesView.RAIL -> TourAnchor.DR_RAIL
        }) to (if (l1.simplified) R.string.p13b_label_slider_groups else R.string.p13b_label_groups),
        (if (l1.simplified) TourAnchor.DR_SLIDERS else TourAnchor.DR_MODULE) to (if (l1.simplified) R.string.p13b_label_sliders else R.string.p13b_label_modules),
    )
    val gap = with(density) { DtTheme.space.s3.roundToPx() }
    val labelX = with(density) { width.roundToPx() } + gap
    val rim = with(density) { z.selectRim.roundToPx() }
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
        Box(Modifier.fillMaxWidth()) {
            Miniature(width, "picture your darkroom", overlay = { a -> androidx.compose.runtime.SideEffect { anchors = a } }) { MiniDarkroom(p.darkroom, l1) }
            val a = anchors
            if (a != null) for ((id, label) in parts) a.bounds(id)?.let { r ->
                // the leader: a dot on the part and a line from it to the label, in the accent
                val y = (r.center.y + rim).toInt()
                val x = (r.center.x + rim).toInt()
                val dot = with(density) { z.labelDot.roundToPx() }
                Box(Modifier.offset { IntOffset(x - dot / 2, y - dot / 2) }.size(z.labelDot).clip(androidx.compose.foundation.shape.CircleShape).background(c.accent))
                Box(Modifier.offset { IntOffset(x, y) }.size(with(density) { (labelX - x).coerceAtLeast(0).toDp() }, z.border).background(c.accent))
                DtText(stringResource(label), DtTheme.type.small, c.textStrong,
                    Modifier.layout { m, cons ->
                        val pl = m.measure(cons.copy(minWidth = 0, maxWidth = (cons.maxWidth - labelX - gap).coerceAtLeast(0)))
                        layout(cons.maxWidth, pl.height) { pl.place(labelX + gap / 2, y - pl.height / 2) }
                    }, maxLines = 3)
            }
        }
        DtText(stringResource(R.string.p13b_pic_your_darkroom_now), DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1), maxLines = 5)
    }
}

/** 2.6: darktable's "auto-apply pixel workflow defaults", one choice per value in darktable's order. */
@Composable
private fun WorkflowStep(ui: SetupUi, a: SetupActions) {
    Title(stringResource(R.string.setup_workflow_title))
    // brief P13b-2: what a tone mapper is for, in plain words
    Text(stringResource(R.string.p13b_workflow_plain))
    // brief P13b-3: the same photo as "none" and as the chosen workflow start it, when the app carries the real renders
    val none = rememberToneSample(PixelWorkflow.NONE)
    val chosen = rememberToneSample(ui.prefs.workflow)
    if (none != null && chosen != null && ui.prefs.workflow != PixelWorkflow.NONE) {
        val w = DtTheme.sizes.pictureMain * PAIR_SHARE
        PictureRow {
            ToneSamplePicture(none, w, stringResource(R.string.p13b_tone_without), "sample without a tone mapper")
            ToneSamplePicture(chosen, w, stringResource(R.string.p13b_tone_with, ui.prefs.workflow), "sample with ${ui.prefs.workflow}")
        }
        Text(stringResource(R.string.p13b_tone_caption))
    }
    DtSection(stringResource(R.string.lay_workflow_title), stringResource(R.string.setup_workflow_note)) {
        for (w in PixelWorkflow.values) {
            val label = if (w == PixelWorkflow.DEFAULT) w + " · " + stringResource(R.string.p13b_recommended) else w
            val sample = rememberToneSample(w)
            if (sample == null) Option(label, stringResource(workflowNote(w)), ui.prefs.workflow == w, "workflow $w") { a.onWorkflow(w) }
            else PictureOption(label, stringResource(workflowNote(w)), ui.prefs.workflow == w, "workflow $w", { a.onWorkflow(w) }) {
                androidx.compose.foundation.Image(sample, null, Modifier.size(DtTheme.sizes.pictureOption, DtTheme.sizes.pictureOption * TONE_THUMB)
                    .clip(RoundedCornerShape(DtTheme.sizes.radiusControl)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
        }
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

/** Brief P13b-2, the first half of touch: what holding a finger on a photo does, each choice animated on the lighttable. */
@Composable
private fun HoldStep(ui: SetupUi, a: SetupActions, p: Pics) {
    Title(stringResource(R.string.p13b_hold_title))
    Text(stringResource(R.string.p13b_hold_intro))
    DtSection(stringResource(R.string.setup_hold_title), stringResource(R.string.setup_hold_note)) {
        for (lp in LongPressAction.entries) PictureOption(stringResource(when (lp) {
            LongPressAction.SELECT -> R.string.setup_hold_select; LongPressAction.QUICK -> R.string.setup_hold_quick
            LongPressAction.ACTIONS -> R.string.setup_hold_actions; LongPressAction.PREVIEW -> R.string.setup_hold_preview
        }), stringResource(when (lp) {
            LongPressAction.SELECT -> R.string.setup_hold_select_sub; LongPressAction.QUICK -> R.string.setup_hold_quick_sub
            LongPressAction.ACTIONS -> R.string.setup_hold_actions_sub; LongPressAction.PREVIEW -> R.string.setup_hold_preview_sub
        }), ui.prefs.longPress == lp, "long press ${lp.key}", { a.longPress(lp) }) { HoldPicture(lp, p, DtTheme.sizes.pictureOption) }
    }
}

/** How far the answer to a long press has come at [progress]: photos selected (select), else 0 or 1 (the answer shows). */
internal fun holdStage(lp: LongPressAction, progress: Float): Int = when (lp) {
    LongPressAction.SELECT -> when { progress < HOLD_DOWN -> 0; progress < HOLD_SECOND -> 1; progress < HOLD_THIRD -> 2; else -> 3 }
    else -> if (progress >= ANSWER_AT) 1 else 0
}

/** A finger held on the first photo, and the lighttable's answer for [lp]. */
@Composable
internal fun HoldPicture(lp: LongPressAction, p: Pics, width: Dp) {
    val cue = if (lp == LongPressAction.SELECT) TourCue(CueKind.HOLD_DRAG, SwipeDir.RIGHT) else TourCue(CueKind.HOLD)
    GesturePicture(width, "picture long press ${lp.key}", cue, TourAnchor.LT_PHOTO, p.fixed) { progress ->
        val stage by remember(lp) { derivedStateOf { holdStage(lp, progress.value) } }
        val base = SetupSamples.ui
        val keys = base.rows.map { it.key }
        val ui = when {
            stage == 0 -> base
            lp == LongPressAction.SELECT -> base.copy(selection = keys.take(stage).toSet(), multiSelect = true)
            lp == LongPressAction.QUICK -> base.copy(selection = setOf(keys[0]))
            lp == LongPressAction.ACTIONS -> base.copy(selection = setOf(keys[0]), rightOpen = true)
            else -> base.copy(preview = LtPreview(keys, 0))
        }
        MiniLighttable(ui, p.thumbs, quickSheet = if (lp == LongPressAction.QUICK && stage > 0) keys[0] else null)
    }
}

/**
 * Brief P13b-2, the second half of touch: a side panel opened with the swipe set now, the three ways to close it (each
 * animated), and the swipes that already work as a grid of small animated pictures.
 */
@Composable
private fun SwipesStep(ui: SetupUi, a: SetupActions, p: Pics) {
    val g = ui.prefs.gestures
    Title(stringResource(R.string.p13b_swipes_title))
    Text(stringResource(R.string.p13b_swipes_intro))
    val open = NavGesture.of(NavView.LIGHTTABLE).firstOrNull { g.action(NavView.LIGHTTABLE, it) == NavAction.LEFT_PANEL }
    DtSection(stringResource(R.string.p13b_open_title), stringResource(R.string.p13b_open_note)) {
        val w = DtTheme.sizes.pictureMain
        val caption = open?.let { it.text() + ": " + NavAction.LEFT_PANEL.text(NavView.LIGHTTABLE) } ?: stringResource(R.string.p13b_open_button)
        PictureRow {
            Captioned(w, caption) {
                GesturePicture(w, "picture open left panel", open?.cue() ?: TourCue(CueKind.TAP), openAnchor(open), p.fixed) { progress ->
                    val shown by remember { derivedStateOf { progress.value >= ANSWER_AT } }
                    MiniLighttable(SetupSamples.ui.copy(leftOpen = shown), p.thumbs)
                }
            }
        }
    }
    // the way the panel was opened decides which swipe closes it
    val openDir = open?.dir?.takeIf { it == SwipeDir.LEFT || it == SwipeDir.RIGHT } ?: SwipeDir.RIGHT
    DtSection(stringResource(R.string.setup_close_title), stringResource(R.string.setup_close_note)) {
        for (m in PanelClose.entries) PictureOption(m.text(), stringResource(when (m) {
            PanelClose.OPPOSITE -> R.string.setup_close_opposite_sub; PanelClose.SAME -> R.string.setup_close_same_sub
            PanelClose.EITHER -> R.string.setup_close_either_sub
        }), g.close == m, "panel close ${m.key}", { a.panelClose(m) }) {
            val dir = if (m == PanelClose.SAME) openDir else openDir.opposite
            GesturePicture(DtTheme.sizes.pictureOption, "picture close ${m.key}", TourCue(CueKind.SWIPE, dir), null, p.fixed) { progress ->
                val closed by remember { derivedStateOf { progress.value >= ANSWER_AT } }
                MiniLighttable(SetupSamples.ui.copy(leftOpen = !closed), p.thumbs)
            }
        }
    }
    // nothing to choose here: what the app does now, one picture per action (its first gesture; the others named)
    DtSection(stringResource(R.string.setup_swipes_title), stringResource(R.string.setup_swipes_note, SettingsCategory.TOUCH.text())) {
        val lines = gestureSummary(g)
        val withGesture = lines.filter { it.gestures.isNotEmpty() }
        Column(Modifier.fillMaxWidth().background(DtTheme.colors.panel).padding(vertical = DtTheme.space.s2),
            verticalArrangement = Arrangement.spacedBy(DtTheme.space.s3)) {
            for (row in withGesture.chunked(GRID_COLUMNS)) PictureRow { for (line in row) GestureCard(line, p, ui.l1) }
        }
        for (line in lines.filter { it.gestures.isEmpty() }) DtSettingRow("${line.view.text()}: ${line.action.text(line.view)}",
            sub = stringResource(R.string.setup_no_gesture))
    }
}

/**
 * Owner, 21 Dec 2026 (settings › touch's preview): the left panel, opened by the lighttable's swipe for it, closed by the
 * swipe [g]'s closing mode takes (the opposite one for "either").
 */
@Composable
internal fun ClosePicture(g: Gestures, p: Pics, width: Dp) {
    val open = NavGesture.of(NavView.LIGHTTABLE).firstOrNull { g.action(NavView.LIGHTTABLE, it) == NavAction.LEFT_PANEL }
    val openDir = open?.dir?.takeIf { it == SwipeDir.LEFT || it == SwipeDir.RIGHT } ?: SwipeDir.RIGHT
    val dir = if (g.close == PanelClose.SAME) openDir else openDir.opposite
    GesturePicture(width, "picture close ${g.close.key}", TourCue(CueKind.SWIPE, dir), null, p.fixed) { progress ->
        val closed by remember { derivedStateOf { progress.value >= ANSWER_AT } }
        MiniLighttable(SetupSamples.ui.copy(leftOpen = !closed), p.thumbs)
    }
}

/** where the finger opens the left panel: the button when no gesture does, the top bar for a swipe across it, else the screen */
private fun openAnchor(g: NavGesture?): String? = when (g) {
    null -> TourAnchor.LT_LEFT
    NavGesture.TOP_LEFT, NavGesture.TOP_RIGHT -> TourAnchor.LT_SWITCH
    else -> null
}

/** One card of the swipes that already work: the action's first gesture on the screen it is made on, and its words. */
@Composable
private fun GestureCard(line: GestureLine, p: Pics, l1: L1Prefs) {
    val first = line.gestures.first()
    val also = line.gestures.drop(1)
    val caption = buildString {
        append(line.action.text(line.view)); append("\n"); append(first.text())
        if (also.isNotEmpty()) { append("\n"); append(stringResource(R.string.p13b_also, also.joinToString(", ") { it.text() })) }
    }
    val w = DtTheme.sizes.pictureCard
    Captioned(w, caption) { GestureActionPicture(line.view, first, line.action, p, l1, w) }
}

/**
 * [gesture] made on [view]'s screen, and the screen's answer for [action]: a panel opens, the other view comes up, the
 * photo fills the screen, the photos are selected or the list shows. Shared by the setup's swipes and settings › touch
 * (owner, 21 Dec 2026: "a little animation of what the change you just made will look like").
 */
@Composable
internal fun GestureActionPicture(view: NavView, gesture: NavGesture, action: NavAction, p: Pics, l1: L1Prefs?, width: Dp,
                                  modifier: Modifier = Modifier) {
    val lighttable = view == NavView.LIGHTTABLE
    GesturePicture(width, "picture gesture ${view.key} ${action.key}", gesture.cue(), gestureAnchor(view, gesture), p.fixed, modifier) { progress ->
        val done by remember { derivedStateOf { progress.value >= ANSWER_AT } }
        val switched = done && action == NavAction.SWITCH_VIEW
        if (lighttable != switched) {
            val ui = SetupSamples.ui
            val keys = ui.rows.map { it.key }
            MiniLighttable(when {
                !lighttable -> ui
                // "select none" needs photos selected first
                action == NavAction.SELECT_NONE -> if (done) ui else ui.copy(selection = keys.take(3).toSet(), multiSelect = true)
                !done -> ui
                action == NavAction.LEFT_PANEL -> ui.copy(leftOpen = true)
                action == NavAction.RIGHT_PANEL -> ui.copy(rightOpen = true)
                action == NavAction.FULL_PREVIEW -> ui.copy(preview = LtPreview(keys, 0))
                action == NavAction.SELECT_ALL -> ui.copy(selection = keys.toSet(), multiSelect = true)
                action == NavAction.GRID_LIST -> ui.copy(listView = true)
                else -> ui
            }, p.thumbs)
        } else MiniDarkroom(p.darkroom, l1 ?: L1Prefs())
    }
}

/** where on its view's screen a gesture's finger goes (null: the whole screen, as edge and two-finger swipes are made) */
internal fun gestureAnchor(view: NavView, g: NavGesture): String? = when (g) {
    NavGesture.TOP_LEFT, NavGesture.TOP_RIGHT -> if (view == NavView.LIGHTTABLE) TourAnchor.LT_SWITCH else TourAnchor.DR_LEAVE
    NavGesture.SWIPE_LEFT, NavGesture.SWIPE_RIGHT -> TourAnchor.DR_PHOTO
    NavGesture.TWO_LEFT, NavGesture.TWO_RIGHT, NavGesture.TWO_UP, NavGesture.TWO_DOWN, NavGesture.TWO_TAP ->
        if (view == NavView.LIGHTTABLE) null else TourAnchor.DR_PHOTO
    else -> null
}


/** 2.8: the AI switch (where settings show the AI group), the export's format, quality and size (brief P13c-1: the GPU is on "your phone"). */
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
        }, sub = stringResource(R.string.p13b_format_note))
        // owner, 13 Dec 2026: JPEG quality beside the file format (as the export screen: the formats with a quality slider)
        if (set.lossy) {
            Column(Modifier.fillMaxWidth().background(DtTheme.colors.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s1)
                .semantics { contentDescription = "export quality" }) {
                QualitySlider(set.quality, true) { q -> a.exportQuality(q) }
                DtText(stringResource(R.string.p13b_quality_note), DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 6)
            }
        }
        val sizes = ExportSize.entries
        val sizeTitle = stringResource(R.string.settings_set_size)
        DtSettingRow(sizeTitle, set.size?.text() ?: set.sizeLabel, {
            choose(SetupList(sizeTitle, sizes.map { it.text() }, set.size?.let { sizes.indexOf(it) } ?: -1) { i -> a.exportSize(sizes[i]) })
        }, sub = stringResource(R.string.p13b_size_note))
    }
    // owner, 13 Dec 2026: the colour space of exported pictures (the export's "profile", desktop's list)
    DtSection(stringResource(R.string.setup_colour_title), stringResource(R.string.setup_colour_note)) {
        val profiles = ExportChoices.PROFILES
        val title = stringResource(R.string.setup_colour_row)
        DtSettingRow(title, ExportChoices.profileLabel(ui.export.profile), {
            choose(SetupList(title, profiles.map { ExportChoices.profileLabel(it) }, profiles.indexOf(ui.export.profile)) { i -> a.exportProfile(profiles[i]) })
        }, description = "export colour profile")
    }
    // P13d (owner, 21 Dec 2026): new builds come to the app itself; whether it looks for them when it opens
    ui.updatesAuto?.let { auto ->
        DtSection(stringResource(R.string.update_group), stringResource(R.string.setup_updates_note, SettingsCategory.ABOUT.text())) {
            DtSwitchRow(stringResource(R.string.update_auto), auto, { a.onUpdatesAuto(!auto) })
        }
    }
    // brief P13c-1: the GPU moved to the "your phone" step
}

/** 2.9: what was chosen, with "your darkroom" beside it; a row goes back to its step. The two closing buttons are in the footer. */
@Composable
private fun ReadyStep(ui: SetupUi, a: SetupActions, p: Pics) {
    val prefs = ui.prefs
    Title(stringResource(R.string.firstrun_t3))
    Text(if (ui.folders.isEmpty()) stringResource(R.string.firstrun_t3_none)
        else pluralStringResource(R.plurals.firstrun_folders, ui.folders.size, ui.folders.size))
    YourDarkroom(p, ui.l1, DtTheme.sizes.pictureMain * BIG_SHARE)
    DtSection(stringResource(R.string.setup_summary), stringResource(R.string.setup_summary_note)) {
        Summary("folders", stringResource(R.string.settings_folders),
            if (ui.folders.isEmpty()) stringResource(R.string.setup_none_yet) else pluralStringResource(R.plurals.setup_folders_count, ui.folders.size, ui.folders.size),
            SetupStep.PHOTOS, ui, a)
        Summary("edits", stringResource(R.string.setup_edits),
            createXmpText(prefs.desktop.createXmp) + " · " + stringResource(if (prefs.writeXmpNextToPhoto) R.string.setup_edits_next else R.string.setup_edits_inside),
            SetupStep.STORAGE, ui, a)
        Summary("exports", stringResource(R.string.setup_exports), exportFolderText(ui.export), SetupStep.STORAGE, ui, a)
        Summary("theme", stringResource(R.string.settings_look), "${prefs.skin.text()} · ${if (prefs.skin.desktopThemes) prefs.desktopTheme.label else prefs.theme.text()}", SetupStep.THEME, ui, a)
        val layout = if (DtTheme.l1.layout) stringResource(R.string.setup_modules_as) + " " + stringResource(when (ui.l1.modulesView) {
            L1ModulesView.LIST -> R.string.setup_view_list; L1ModulesView.GRID -> R.string.setup_view_grid; L1ModulesView.RAIL -> R.string.setup_view_rail
        }) else stringResource(if (ui.l1.groupsPlacement == GroupsPlacement.TABS) R.string.setup_groups_tabs else R.string.setup_groups_strip)
        // brief P13b-1: and their side, while they sit beside the list
        val side = if (!ui.l1.groupsBeside(DtTheme.l1.layout)) ""
            else " · " + stringResource(if (ui.l1.groupsSide == GroupsSide.RIGHT) R.string.setup_side_right else R.string.setup_side_left)
        Summary("layout", stringResource(R.string.setup_sum_layout), layout + side, SetupStep.LAYOUT, ui, a)
        Summary("editing", stringResource(R.string.setup_sum_editing),
            stringResource(if (ui.l1.simplified) R.string.setup_edit_simplified else R.string.setup_edit_modules), SetupStep.LAYOUT, ui, a)
        Summary("workflow", stringResource(R.string.setup_sum_workflow), prefs.workflow, SetupStep.WORKFLOW, ui, a)
        Summary("touch", stringResource(R.string.p13b_sum_touch), prefs.longPress.text() + " · " + prefs.gestures.close.text(), SetupStep.HOLD, ui, a)
        // brief P13c-1: memory choice · GPU state · thumbnail cache size
        Summary("phone", stringResource(R.string.phone_sum), phoneSummary(ui), SetupStep.PHONE, ui, a)
        ui.updatesAuto?.let { auto ->
            Summary("updates", stringResource(R.string.update_group),
                stringResource(if (auto) R.string.update_auto else R.string.setup_updates_manual), SetupStep.EXTRAS, ui, a)
        }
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
            SetupStep.HOLD, SetupStep.SWIPES -> listOf(SettingsCategory.TOUCH)
            SetupStep.PHONE -> listOf(SettingsCategory.EDITING, SettingsCategory.LIBRARY)
            else -> listOfNotNull(SettingsCategory.AI.takeIf { SetupPart.AI in ui.parts }, SettingsCategory.EXPORT)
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

/** brief P13c-1: the page's title and a paragraph, for pages kept in their own files */
@Composable
internal fun SetupTitle(text: String) = Title(text)

@Composable
internal fun SetupParagraph(text: String) = Text(text)

@Composable
private fun Title(text: String) = DtText(text, DtTheme.type.title, DtTheme.colors.textStrong,
    Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page).padding(top = DtTheme.space.s3, bottom = DtTheme.space.s1), maxLines = 3)

@Composable
private fun Text(text: String) = DtText(text, DtTheme.type.label, DtTheme.colors.text,
    Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 12)

/** One choice of several without a picture, as a settings row: its name, a line on it, and the check on the chosen one. */
@Composable
internal fun Option(label: String, sub: String?, chosen: Boolean, description: String, onClick: () -> Unit) {
    val c = DtTheme.colors
    DtSettingRow(label, onClick = onClick, modifier = Modifier.semantics { selected = chosen }, sub = sub, description = description, trailing = {
        if (chosen) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon) else Box(Modifier.size(DtTheme.sizes.icon))
    })
}

/**
 * Brief P13b-2: one choice of several with its picture (the real app with that choice, drawn small) at the left, its
 * name and what it does beside it, and the check on the chosen one. A tap anywhere on it chooses.
 */
@Composable
internal fun PictureOption(label: String, sub: String?, chosen: Boolean, description: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.panel).clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = chosen; contentDescription = description }
            .padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        picture()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(label, DtTheme.type.label, if (chosen) c.accent else c.textStrong, maxLines = 4)
            sub?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 10) }
        }
        if (chosen) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon) else Box(Modifier.size(DtTheme.sizes.icon))
    }
}

/** A miniature whose content answers at a point of its loop, without a finger (photos come in, a file appears). */
@Composable
private fun LoopPicture(width: Dp, description: String, fixed: Float?, highlight: (Float) -> Boolean, heightShare: Float = 1f,
                        content: @Composable (State<Float>) -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val progress = pictureProgress(fixed, visible)
    Miniature(width, description, Modifier.trackVisible { visible = it }, highlight = { highlight(progress.value) }, heightShare = heightShare) { content(progress) }
}

/** a picture of a pair: its share of the main picture's width */
private const val PAIR_SHARE = 0.78f
/** "your darkroom": its share of the main picture's width (the names of its parts take the rest of the row) */
private const val BIG_SHARE = 0.92f
/** where in its loop a picture shows its answer */
internal const val ANSWER_AT = 0.5f
/** select several: the first photo is selected as the finger holds, the second and third as it drags */
private const val HOLD_DOWN = 0.3f
private const val HOLD_SECOND = 0.6f
private const val HOLD_THIRD = 0.76f
/** the files the folder picture lists */
private const val LISTED_FILES = 6
private const val SAMPLE_RAW = "IMG_0001.RAF"
/** the sidecar's folder: the top of the phone's screen, enough for the folder and its two files */
private const val LISTING_SHARE = 0.32f
/** the swipes that already work: pictures to a row */
private const val GRID_COLUMNS = 3
/** a sample photo's thumbnail: its height to its width */
private const val TONE_THUMB = 2f / 3f
