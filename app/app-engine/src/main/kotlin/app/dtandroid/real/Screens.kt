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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.dtandroid.darkroom.SeriesItem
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
internal fun Paragraph(text: String, muted: Boolean = false) {
    DtText(text, DtTheme.type.label, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 40)
}

/** First start: unpacking darktable's data (once), then starting the engine. */
@Composable
fun StartScreen(status: AppEngine.Status, onRetry: () -> Unit = {}, onCrashLog: () -> Unit = {}) = Page {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        when (status) {
            is AppEngine.Status.Unpacking -> {
                Paragraph(AppText.t("preparing darktable's engine (only after installing or updating the app)"))
                Paragraph(String.format(Locale.ROOT, "unpacking… %d %%", (status.progress * 100).toInt()), muted = true)
                Box(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
                    .height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderTrack)) {
                    Box(Modifier.fillMaxWidth(status.progress.coerceIn(0f, 1f)).height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderFill))
                }
            }
            AppEngine.Status.Starting -> Paragraph(AppText.t("starting darktable's engine…"))
            is AppEngine.Status.Failed -> {
                PanelHeading(AppText.t("the engine did not start"))
                Paragraph(status.text)
                // brief P2g: a failed start does not need the app to be killed
                Row(Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                    DtTextButton(AppText.t("try again"), onRetry)
                    // brief P4a: the crash log is reachable without a working engine
                    DtTextButton(AppText.t("crash log"), onCrashLog, Modifier.padding(start = DtTheme.space.s2))
                }
                Paragraph(AppText.t("if it fails again, please send a screenshot of this page"), muted = true)
            }
            is AppEngine.Status.Ready -> Paragraph("ready")
        }
    }
}

/**
 * Brief P8a: the settings page (one page, replaces the photo list's "…" menu and the about, timings and processing pages).
 * Every group's values come from the app's stores; the page itself is darkroom's [app.dtandroid.darkroom.ui.SettingsScreen].
 */
@Composable
fun SettingsPage(vm: AppViewModel, ready: AppEngine.Status.Ready, appVersion: String, onCopy: (String) -> Unit, onShare: (String) -> Unit,
                 onImportStyles: () -> Unit, onAddFolder: () -> Unit, onAllFilesAccess: () -> Unit) = Page {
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
    LaunchedEffect(Unit) { AiModels.refresh() }
    val lplStatus by Lpl.host.status.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var storage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(tick) { storage = withContext(Dispatchers.IO) { vm.cacheBytes() to vm.copiedBytes() } }
    val servers = remember(lplStatus, tick) { Lpl.host.servers() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    fun tryStore(what: () -> Unit) { message = runCatching(what).exceptionOrNull()?.let { AppText.t("the change could not be saved on this phone") } }
    app.dtandroid.darkroom.ui.SettingsScreen(
        app.dtandroid.darkroom.ui.SettingsUi(
            lplIncluded = Lpl.included,
            prefs = prefs.copy(language = AppLanguages.chosen(context)), processing = processing, export = export, servers = servers, autoSync = autoSync,
            folders = library.folders.map { (p, n) -> app.dtandroid.darkroom.ui.FolderLine(p, n) }, allFilesAccess = allFiles,
            cacheBytes = storage?.first, copiedBytes = storage?.second,
            appVersion = appVersion, engineVersion = "${ready.info.darktableVersion} (package ${AppEngine.engineId})",
            message = message,
            l1 = l1,
            aiBench = aiBench.text, aiBenchBusy = aiBench.busy,
            ai = remember(aiModels, prefs.aiEnabled, prefs.aiMobileData) { AiModels.ui(prefs.aiEnabled, prefs.aiMobileData) },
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
            onFirstRun = { FirstRun.reset(AppHost.app); vm.startFirstRun() },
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
            ),
        ),
        // brief P11b: the home page of categories (or the page "settings…" asked for); the app keeps which page shows
        nav = vm.settingsNav,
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

/** Brief P8a-2: the first run's page on the app's state. */
@Composable
fun FirstRunPage(vm: AppViewModel, onAddFolder: () -> Unit, onAllFilesAccess: () -> Unit) {
    val step by vm.firstRunStep.collectAsState()
    val lib by AppLibrary.state.collectAsState()
    val allFiles by vm.allFiles.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
    app.dtandroid.darkroom.ui.FirstRunScreen(
        app.dtandroid.darkroom.ui.FirstRunUi(step, lib.folders.map { it.first }, allFiles, prefs.skin, Lpl.host.hasServer(), lplIncluded = Lpl.included),
        app.dtandroid.darkroom.ui.FirstRunActions(
            onStep = { vm.firstRunStep(it) }, onSkip = { vm.endFirstRun() }, onDone = { vm.endFirstRun() },
            onAddFolder = onAddFolder, onAllFilesAccess = onAllFilesAccess,
            onServer = { vm.lpl.openServerFromSettings(null) },
            onSkin = { s -> runCatching { AppHost.settings.setSkin(s) } },
        ),
    )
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
