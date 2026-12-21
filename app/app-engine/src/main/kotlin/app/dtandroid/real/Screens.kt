// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.speed.PhoneProfile
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.engine.api.PasteMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.ui.Divider
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.DtTopBar
import app.dtandroid.darkroom.ui.DtTopBarTitle
import app.dtandroid.darkroom.ui.PanelHeading
import app.dtandroid.darkroom.ui.toImageBitmap
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.darkroom.HostAction
import app.dtandroid.ui.theme.DtTheme
import java.io.File
import java.util.Locale

/** A plain screen: the theme's background, inside the safe area. */
@Composable
internal fun Page(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(DtTheme.colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
}

@Composable
internal fun TopBar(title: String, buttons: @Composable () -> Unit) {
    // brief P8k: the shared top bar (no back button here: the title starts at the page inset)
    DtTopBar(Modifier.padding(start = DtTheme.space.s3)) {
        DtTopBarTitle(title)
        buttons()
    }
}

@Composable
internal fun Paragraph(text: String, muted: Boolean = false, centred: Boolean = false) {
    val style = if (centred) DtTheme.type.label.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center) else DtTheme.type.label
    DtText(text, style, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 40)
}

/** First start: unpacking darktable's data (once), then starting the engine. */
@Composable
fun StartScreen(status: AppEngine.Status, onRetry: () -> Unit = {}, onCrashLog: () -> Unit = {},
                update: app.dtandroid.darkroom.ui.UpdateUi? = null, onCheckUpdate: () -> Unit = {}, onInstallUpdate: () -> Unit = {}) = Page {
    // owner, 21 Dec 2026: the start's words in the middle of the screen (a scrolling column cannot centre itself: the box
    // centres it while it is shorter than the screen, and it still scrolls when it is not)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        when (status) {
            is AppEngine.Status.Unpacking -> {
                Paragraph(AppText.t("preparing darktable's engine (only after installing or updating the app)"), centred = true)
                Paragraph(String.format(Locale.ROOT, "unpacking… %d %%", (status.progress * 100).toInt()), muted = true, centred = true)
                Box(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
                    .height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderTrack)) {
                    Box(Modifier.fillMaxWidth(status.progress.coerceIn(0f, 1f)).height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderFill))
                }
            }
            AppEngine.Status.Starting -> Paragraph(AppText.t("starting darktable's engine…"), centred = true)
            is AppEngine.Status.Failed -> {
                PanelHeading(AppText.t("the engine did not start"))
                Paragraph(status.text, centred = true)
                // brief P2g: a failed start does not need the app to be killed
                Row(Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                    DtTextButton(AppText.t("try again"), onRetry)
                    // brief P4a: the crash log is reachable without a working engine
                    DtTextButton(AppText.t("crash log"), onCrashLog, Modifier.padding(start = DtTheme.space.s2))
                }
                Paragraph(AppText.t("if it fails again, please send a screenshot of this page"), muted = true, centred = true)
                // owner, 21 Dec 2026: a build whose engine does not start can still be replaced by a newer one from here
                if (update != null) {
                    PanelHeading(androidx.compose.ui.res.stringResource(app.dtandroid.darkroom.R.string.update_group))
                    Paragraph(update.build, muted = true, centred = true)
                    update.status?.let { Paragraph(it, centred = true) }
                    Row(Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                        DtTextButton(androidx.compose.ui.res.stringResource(app.dtandroid.darkroom.R.string.update_check), onCheckUpdate, enabled = !update.busy)
                        if (update.canInstall) DtTextButton(androidx.compose.ui.res.stringResource(app.dtandroid.darkroom.R.string.update_install),
                            onInstallUpdate, Modifier.padding(start = DtTheme.space.s2), enabled = !update.busy)
                    }
                }
            }
            is AppEngine.Status.Ready -> Paragraph("ready", centred = true)
        }
    }
    }
}

/**
 * Brief P8a: the settings page (one page, replaces the photo list's "…" menu and the about, timings and processing pages).
 * Every group's values come from the app's stores; the page itself is darkroom's [app.dtandroid.darkroom.ui.SettingsScreen].
 */
@Composable
fun SettingsPage(vm: AppViewModel, ready: AppEngine.Status.Ready, appVersion: String, onCopy: (String) -> Unit, onShare: (String) -> Unit,
                 onImportStyles: () -> Unit, onAddFolder: () -> Unit, onAllFilesAccess: () -> Unit, onImportModel: () -> Unit = {}) = Page {
    val library by AppLibrary.state.collectAsState()
    val allFiles by vm.allFiles.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
    val l1 by vm.controller.l1.prefs.collectAsState() // brief P8b
    val processing by Processing.ui.collectAsState()
    val export by vm.controller.exports.defaults.collectAsState()
    // brief P9a: the LightPhotoLibrary group from the bridge's host
    val autoSync by Lpl.host.autoSync.collectAsState()
    val aiBench by AiBench.ui.collectAsState() // brief P10a
    val aiModels by AiModels.changes.collectAsState() // brief P10b
    val updates by AppUpdates.state.collectAsState() // owner, 20 Dec 2026: app updates from GitHub
    var updateTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { AiModels.refresh() }
    val lplStatus by Lpl.host.status.collectAsState()
    // brief X8b: desktop's "show welcome screen on next run" is the setup's tutorial mark
    val tutorial = remember { FirstRun.store(AppHost.app) }
    val tutorialState by tutorial.state.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var storage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(tick) { storage = withContext(Dispatchers.IO) { vm.cacheBytes() to vm.copiedBytes() } }
    val servers = remember(lplStatus, tick) { Lpl.host.servers() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun tryStore(what: () -> Unit) { message = runCatching(what).exceptionOrNull()?.let { AppText.t("the change could not be saved on this phone") } }
    androidx.compose.runtime.CompositionLocalProvider(app.dtandroid.darkroom.ui.LocalTutorialMotion provides app.dtandroid.darkroom.ui.rememberSystemMotion()) {
    app.dtandroid.darkroom.ui.SettingsScreen(
        app.dtandroid.darkroom.ui.SettingsUi(
            lplIncluded = Lpl.included,
            // owner, 21 Dec 2026: the PFM switch only on a phone with PFM (the app is shared with people who do not have it)
            pfmInstalled = remember { PickFolder.pfmInstalled(context) },
            prefs = prefs.copy(language = AppLanguages.chosen(context)), processing = processing, export = export, servers = servers, autoSync = autoSync,
            folders = library.folders.map { (p, n) -> app.dtandroid.darkroom.ui.FolderLine(p, n, NetFolders.label(p)) }, allFilesAccess = allFiles,
            cacheBytes = storage?.first, copiedBytes = storage?.second,
            appVersion = appVersion, engineVersion = "${ready.info.darktableVersion} (package ${AppEngine.engineId})",
            message = message,
            l1 = l1,
            aiBench = aiBench.text, aiBenchBusy = aiBench.busy,
            ai = remember(aiModels, prefs.aiEnabled, prefs.aiMobileData, prefs.ai) { AiModels.ui(prefs.aiEnabled, prefs.aiMobileData) },
            showWelcome = tutorialState.setupDue,
            update = remember(updates, updateTick) { AppUpdates.ui(context, updates) },
        ),
        app.dtandroid.darkroom.ui.SettingsActions(
            onBack = { vm.closeSettings() },
            onPrefs = { change -> tryStore { AppHost.settings.update(change) } },
            // brief P11e: stored, told to darktable for the next photo without an edit, and the layouts' variant follows
            onWorkflow = { w ->
                tryStore { AppHost.settings.update { it.copy(workflow = w) } }
                AppEngine.scope.launch {
                    if (AppHost.engineReady() != null) runCatching { AppEngine.engine.workflowSet(w) }
                    runCatching { AppHost.layouts.setWorkflow(w) }
                }
            },
            onLayouts = { vm.openLayouts() },
            onAddFolder = onAddFolder,
            onRemoveFolder = { AppLibrary.removeFolder(it) },
            onRescan = { AppLibrary.rescan() },
            onAllFilesAccess = onAllFilesAccess,
            // brief P13a 2.10: settings › about › tutorial
            onSetupAgain = { FirstRun.reset(AppHost.app); vm.startFirstRun() },
            onLighttableTour = { FirstRun.store(AppHost.app).clear(app.dtandroid.darkroom.TutorialPart.TOUR_LIGHTTABLE); vm.openGrid() },
            onDarkroomTour = {
                FirstRun.store(AppHost.app).clear(app.dtandroid.darkroom.TutorialPart.TOUR_DARKROOM)
                message = AppText.get(app.dtandroid.darkroom.R.string.settings_tutorial_darkroom_note)
            },
            // brief P13c-2: the first steps card again, on the lighttable
            onFirstSteps = { FirstRun.store(AppHost.app).showFirstSteps(true); vm.openGrid() },
            onServer = { key -> vm.lpl.openServerFromSettings(key) },
            onAddServer = { vm.lpl.openServerFromSettings(null) },
            onAutoSync = { vm.lpl.setAutoSync(it) },
            onGpu = { Processing.setGpu(it, vm.controller, appVersion) },
            onMemory = { Processing.setMemory(it) },
            onCopyGpu = { processing.gpuDetails?.let(onCopy) },
            onGpuForce = { Processing.forceGpu(vm.controller) },
            onExport = { change -> tryStore { vm.controller.exports.setDefaults(change) } },
            onImportStyles = onImportStyles,
            onLuts = { vm.show(Screen.LUTS) },
            // brief X8b: desktop's preferences › presets tab
            onPresets = { vm.show(Screen.PRESETS) },
            // owner, 20 Dec 2026: settings › about › app updates
            update = app.dtandroid.darkroom.ui.UpdateActions(
                onAuto = { on -> AppUpdates.setAuto(context, on); updateTick++ },
                onCheck = { AppUpdates.check(context) },
                onInstall = { (context as? android.app.Activity)?.let { AppUpdates.install(it) } },
                onOverlay = { (context as? android.app.Activity)?.let { AppUpdates.openOverlaySettings(it) } },
            ),
            onShowWelcome = { on ->
                tryStore {
                    if (on) tutorial.clear(app.dtandroid.darkroom.TutorialPart.SETUP)
                    else tutorial.set(app.dtandroid.darkroom.TutorialPart.SETUP, app.dtandroid.darkroom.TutorialMark.SKIPPED)
                }
            },
            onClearCache = { scope.launch { withContext(Dispatchers.IO) { vm.clearCache() }; message = AppText.t("cache cleared"); tick++ } },
            onProblemReport = { scope.launch { onShare(withContext(Dispatchers.IO) { vm.problemReport(appVersion) }) } },
            onCrashLog = { vm.show(Screen.CRASH_LOG) },
            onL1 = { vm.controller.l1.update(it) },
            // brief P8h item 6: the LightPhotoLibrary bridge add-on
            onLplBridge = { on -> tryStore { Lpl.host.setOn(on) } },
            // brief P9m: the language of the app and of darktable's own text
            onLanguage = { l -> (context as? MainActivity)?.chooseLanguage(l) },
            // brief P10a: the AI benchmark runs on the engine's own scope, so it outlives this page
            onAiBench = { AiBench.run(AppEngine.scope, AppHost.app) },
            onCopyAiBench = { aiBench.text?.let(onCopy) },
            // brief P10b: settings › AI
            ai = app.dtandroid.darkroom.ui.AiActions(
                onEnabled = { on -> tryStore { AiModels.setEnabled(on) } },
                onMobileData = { on -> tryStore { AppHost.settings.update { it.copy(aiMobileData = on) } } },
                onDownload = { AiModels.download(it) },
                onCancel = { AiModels.cancel(it) },
                onDelete = { AiModels.delete(it) },
                // brief ai-tab-parity: the rest of desktop's preferences › AI
                onAutoCheck = { on -> tryStore { AiModels.setAutoCheck(on) } },
                onProvider = { p -> tryStore { AiModels.setProvider(p) } },
                onModelEnabled = { id, on -> tryStore { AiModels.setModelEnabled(id, on) } },
                onCheckUpdates = { AiModels.checkUpdates() },
                onDownloadDefault = { AiModels.downloadDefault() },
                onImport = onImportModel,
                onBrowse = { AiModels.browse(it) },
                onCloseBrowse = { AiModels.closeBrowse() },
                onInstallOffered = { AiModels.installOffered(it) },
                onAddRepository = { AiModels.addRepository(it) },
                onRemoveRepository = { r -> tryStore { AiModels.removeRepository(r) } },
                onAnswer = { k, yes -> AiModels.answer(k, yes) },
            ),
        ),
        // brief P11b: the home page of categories (or the page "settings…" asked for); the app keeps which page shows
        nav = vm.settingsNav,
        // owner, 21 Dec 2026: settings › touch and editing show the real app drawn small, on the setup's stand-in darkroom
        pictures = { settingsPictures(vm) },
    )
    }
}

/**
 * Owner, 21 Dec 2026: the darkroom of settings' pictures, on the stand-in engine (never the real one), as the setup's: made
 * in the background once a page with pictures opens and closed with it; its pictures show an empty phone until it is ready.
 */
@Composable
private fun settingsPictures(vm: AppViewModel): app.dtandroid.darkroom.DarkroomController? {
    val context = LocalContext.current
    val pictureScope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { pictureScope.cancel() } }
    val pictures by androidx.compose.runtime.produceState<app.dtandroid.darkroom.DarkroomController?>(null) {
        value = runCatching {
            app.dtandroid.darkroom.SetupDarkroom.create(java.io.File(context.cacheDir, "settings-pictures"), pictureScope, vm.controller.schema, vm.controller.builtins)
        }.getOrNull()
    }
    return pictures
}

/**
 * Brief X8b: desktop's preferences › presets tab: every module's presets on one page; import… uses Android's picker
 * ([onImport]), export… and a preset's own export go to the save dialog the presets sheet uses.
 */
@Composable
fun PresetsPage(vm: AppViewModel, onImport: () -> Unit) = Page {
    val pm = vm.controller.presetsManager
    val st by pm.state.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) { pm.load() }
    app.dtandroid.darkroom.ui.PresetsManagerScreen(
        st,
        app.dtandroid.darkroom.ui.PresetsManagerActions(
            onBack = { vm.show(Screen.SETTINGS) },
            onImport = onImport,
            onExportAll = { vm.controller.launch { pm.exportAll(context.cacheDir) } },
            onEdit = { pm.edit(it) },
            onSave = { e, name, changes -> vm.controller.launch { pm.save(e, name, changes) } },
            onExport = { e -> vm.controller.launch { pm.export(e) } },
            onAskDelete = { pm.askDelete(it) },
            onDelete = { e -> vm.controller.launch { pm.delete(e) } },
        ),
    )
}

/** Brief P8a: Settings › interface › module layout: darktable's "manage module layouts"; its own back returns to settings. */
@Composable
fun LayoutsPage(vm: AppViewModel, files: app.dtandroid.darkroom.ui.LayoutFiles) = Page {
    val st by vm.controller.state.collectAsState()
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(st.layoutEditor) { if (st.layoutEditor) seen = true else if (seen) vm.show(Screen.SETTINGS) }
    if (st.layoutEditor) app.dtandroid.darkroom.ui.LayoutEditorScreen(vm.controller, files)
}

/**
 * Brief P13a part A: the setup's page on the app's state. Every choice goes through the store the settings page uses
 * ([app.dtandroid.darkroom.ui.setupActionsOn]); what only the app can do (pickers, the engine, the pages) is given here.
 */
@Composable
fun FirstRunPage(vm: AppViewModel, onAddFolder: () -> Unit, onAllFilesAccess: () -> Unit) {
    val step by vm.setupStep.collectAsState()
    val lib by AppLibrary.state.collectAsState()
    val allFiles by vm.allFiles.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
    val l1 by vm.controller.l1.prefs.collectAsState()
    val export by vm.controller.exports.defaults.collectAsState()
    val processing by Processing.ui.collectAsState()
    val aiModels by AiModels.changes.collectAsState()
    LaunchedEffect(Unit) { AiModels.refresh() }
    val context = LocalContext.current
    val ai = remember(aiModels, prefs.aiEnabled, prefs.aiMobileData) { AiModels.ui(prefs.aiEnabled, prefs.aiMobileData) }
    // P13d: the updater's "check when the app opens" (its own small store, read once here, written by the switch)
    var updatesAuto by remember { mutableStateOf(AppUpdates.auto(context)) }
    val actions = remember(vm, context) {
        app.dtandroid.darkroom.ui.setupActionsOn(AppHost.settings, vm.controller.l1, FirstRun.store(AppHost.app), app.dtandroid.darkroom.ui.SetupActions(
            onStep = { vm.setupStep(it) },
            // "skip setup": one line on the lighttable says where the setup is
            onSkip = {
                vm.endFirstRun()
                vm.libraryNote(AppText.get(app.dtandroid.darkroom.R.string.setup_skipped_note, app.dtandroid.darkroom.ui.SettingsCategory.ABOUT.text()))
            },
            onFinish = { vm.endFirstRun() },
            onExport = { change -> runCatching { vm.controller.exports.setDefaults(change) } },
            // as settings › darkroom & processing › new edits: told to darktable, and the layouts' variant follows
            onWorkflow = { w ->
                AppEngine.scope.launch {
                    if (AppHost.engineReady() != null) runCatching { AppEngine.engine.workflowSet(w) }
                    runCatching { AppHost.layouts.setWorkflow(w) }
                }
            },
            onLanguage = { l -> (context as? MainActivity)?.chooseLanguage(l) },
            onAddFolder = onAddFolder,
            onRemoveFolder = { AppLibrary.removeFolder(it) },
            onAllFilesAccess = onAllFilesAccess,
            onServer = { vm.lpl.openServerFromSetup() },
            // the export's folder picker is the activity's (MainActivity sets it while the engine is ready)
            onExportFolder = { pick -> if (pick) vm.controller.exports.pickFolder?.invoke() else vm.controller.exports.setFolder(null) },
            onAi = { on -> runCatching { AiModels.setEnabled(on) } },
            onUpdatesAuto = { on -> AppUpdates.setAuto(context, on); updatesAuto = on },
            // brief P13c-1: the "your phone" step: darktable resources (next start) and the GPU test, as settings run them
            onMemory = { Processing.setMemory(it) },
            onGpuTest = { Processing.testGpu(vm.controller, AppHost.appVersion()) },
        ))
    }
    // brief P13c-1: the phone, read off the main thread when the setup opens and again on "your phone" (battery saver may change)
    LaunchedEffect(Unit) { Processing.init(context); Processing.show() }
    val phone by androidx.compose.runtime.produceState<PhoneProfile?>(null, step == SetupStep.PHONE) {
        value = withContext(Dispatchers.IO) { runCatching { PhoneProbe.read(context) }.getOrNull() } ?: value
    }
    // brief P13b-2: the darkroom of the setup's pictures, on the stand-in engine (never the real one), made once in the
    // background while the setup shows; its pictures show an empty phone until it is ready
    val pictureScope = remember { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { pictureScope.cancel() } }
    val pictures by androidx.compose.runtime.produceState<app.dtandroid.darkroom.DarkroomController?>(null) {
        value = runCatching {
            app.dtandroid.darkroom.SetupDarkroom.create(java.io.File(context.cacheDir, "setup-pictures"), pictureScope, vm.controller.schema, vm.controller.builtins)
        }.getOrNull()
    }
    androidx.compose.runtime.CompositionLocalProvider(app.dtandroid.darkroom.ui.LocalTutorialMotion provides app.dtandroid.darkroom.ui.rememberSystemMotion()) {
    app.dtandroid.darkroom.ui.SetupScreen(
        app.dtandroid.darkroom.ui.SetupUi(
            step = step,
            prefs = prefs.copy(language = AppLanguages.chosen(context)),
            l1 = l1,
            export = export,
            folders = lib.folders.map { (p, n) -> app.dtandroid.darkroom.ui.FolderLine(p, n, NetFolders.label(p)) },
            allFilesAccess = allFiles,
            hasServer = Lpl.host.hasServer(),
            // owner, 21 Dec 2026 (one build to share): the setup does not offer LightPhotoLibrary; it is turned on in
            // settings › add-ons (a phone that already has a server keeps the row)
            lplIncluded = Lpl.included && Lpl.host.hasServer(),
            aiOffered = ai.built,
            // brief P13c-1: "not available" when the phone has no OpenCL library
            gpu = app.dtandroid.darkroom.ui.SetupGpu.of(phone, processing),
            phone = phone,
            processing = processing,
            canPickExportFolder = vm.controller.exports.pickFolder != null,
            updatesAuto = updatesAuto,
            copyFolder = vm.work.dir.path,
        ),
        actions,
        darkroom = pictures,
    )
    }
}

/** Brief P4a: Settings › About › crash log, read from [AppHost.crashLog] each time the page opens or is cleared. */
@Composable
fun CrashLogPage(onCopy: (String) -> Unit, onBack: () -> Unit) = Page {
    var tick by remember { mutableStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<app.dtandroid.darkroom.robust.CrashEntry>()) }
    LaunchedEffect(tick) { entries = withContext(Dispatchers.IO) { AppHost.crashLog.entries() } }
    app.dtandroid.darkroom.ui.CrashLogScreen(
        entries,
        onCopy = { onCopy(app.dtandroid.darkroom.robust.CrashLog.format(entries.asReversed())) },
        onClear = { AppHost.crashLog.clear(); tick++ },
        onBack = onBack,
    )
}
