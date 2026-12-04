// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.SharedConflictDialog
import app.dtandroid.darkroom.ui.SharedDeletionDialog
import app.dtandroid.darkroom.ui.SharedReviewSheet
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.ui.Divider
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.PanelHeading
import app.dtandroid.darkroom.ui.toImageBitmap
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.lpl.PhotoRecord
import app.dtandroid.lpl.PhotoStatus
import app.dtandroid.lpl.Step
import app.dtandroid.darkroom.HostAction
import app.dtandroid.lpl.Progress
import app.dtandroid.lpl.ServerOrigin
import app.dtandroid.lpl.UserText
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
    Row(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s),
    ) {
        DtText(title, DtTheme.type.title, DtTheme.colors.textStrong, Modifier.weight(1f))
        buttons()
    }
}

@Composable
internal fun Paragraph(text: String, muted: Boolean = false) {
    DtText(text, DtTheme.type.label, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs), maxLines = 40)
}

/** First start: unpacking darktable's data (once), then starting the engine. */
@Composable
fun StartScreen(status: AppEngine.Status, onRetry: () -> Unit = {}, onCrashLog: () -> Unit = {}) = Page {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        when (status) {
            is AppEngine.Status.Unpacking -> {
                Paragraph("preparing darktable's engine (only after installing or updating the app)")
                Paragraph(String.format(Locale.ROOT, "unpacking… %d %%", (status.progress * 100).toInt()), muted = true)
                Box(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.m)
                    .height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderTrack)) {
                    Box(Modifier.fillMaxWidth(status.progress.coerceIn(0f, 1f)).height(DtTheme.sizes.sliderTrack).background(DtTheme.colors.sliderFill))
                }
            }
            AppEngine.Status.Starting -> Paragraph("starting darktable's engine…")
            is AppEngine.Status.Failed -> {
                PanelHeading("the engine did not start")
                Paragraph(status.text)
                // brief P2g: a failed start does not need the app to be killed
                Row(Modifier.padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.s)) {
                    DtTextButton("try again", onRetry)
                    // brief P4a: the crash log is reachable without a working engine
                    DtTextButton("crash log", onCrashLog, Modifier.padding(start = DtTheme.space.s))
                }
                Paragraph("if it fails again, please send a screenshot of this page", muted = true)
            }
            is AppEngine.Status.Ready -> Paragraph("ready")
        }
    }
}

/** Brief P3l / P6j: the review sheet of LightPhotoLibrary's shared styles, presets and layouts (brief P8d: over the lighttable). */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.SharedReview(vm: AppViewModel, u: AppViewModel.SharedReviewUi, progress: app.dtandroid.lpl.SharedProgress?) {
    SharedReviewSheet(u.review.copy(progress = progress, busy = u.review.busy || progress != null), { vm.toggleShared(it) }, { vm.openSharedDialog(it) }, { vm.openSharedDialog(it) },
        { vm.closeSharedReview() }, { vm.runSharedUpdate() }, { vm.toggleSharedGroup(it) })
    u.dialog?.let { row ->
        if (row.change == app.dtandroid.lpl.SharedRow.Change.DELETED) {
            SharedDeletionDialog(row, { vm.chooseDeletion(true) }, { vm.chooseDeletion(false) }, { vm.chooseDeletion(null) })
        } else {
            val others = u.review.rows.count { it.change == app.dtandroid.lpl.SharedRow.Change.CONFLICT && it.meta.id != row.meta.id }
            SharedConflictDialog(row, vm.servers.get(u.origin)?.deviceName ?: "this phone", u.sameForOthers, others,
                { vm.toggleSameForOthers() }, { vm.chooseConflict(it) }, { vm.closeSharedDialog() })
        }
    }
}

/**
 * The status in plain words, one line, with the contract's state behind it (brief P2e item 3, P2f item 5):
 * a step that runs (R16) says what happens now.
 */
internal fun statusLine(vm: AppViewModel, r: PhotoRecord, p: Progress?, step: Step? = null, autoSync: Boolean = vm.agent.autoSync): String {
    val dirty = vm.agent.isDirty(r)
    step?.let { st ->
        val pct = st.progress?.let { String.format(Locale.ROOT, " %d %%", (it * 100).toInt()) } ?: ""
        return when (st.step) {
            Step.DOWNLOADING -> "downloading$pct"
            Step.SENDING_EDIT -> "syncing: sending the edit"
            Step.RENDERING_PREVIEW -> "syncing: making the preview"
            Step.SENDING_PREVIEW -> "syncing: sending the preview"
            else -> st.step
        }
    }
    val words = when (r.status) {
        PhotoStatus.DOWNLOADING -> if (p != null) AppHost.progressText("", p.done, p.total).replace("downloading … ", "downloading ")
                                   else "download not complete · continues when you open it"
        PhotoStatus.OPENING, PhotoStatus.READY -> "ready to edit"
        PhotoStatus.EDITING -> "open in the darkroom"
        // brief P2i: with automatic sync off nothing waits: the edit stays here until "sync now"
        PhotoStatus.DIRTY -> if (autoSync) UserText.WAITING else app.dtandroid.darkroom.ui.SyncWords.NOT_SYNCED_HERE
        PhotoStatus.SYNCING -> "syncing"
        PhotoStatus.SYNCED -> if (dirty) (if (autoSync) UserText.WAITING else app.dtandroid.darkroom.ui.SyncWords.NOT_SYNCED_HERE)
                              else "synced" + if (r.previewPending) " · preview still to send" else ""
        PhotoStatus.ERROR -> "error"
    }
    val extra = when {
        r.readOnly -> UserText.NEWER_DARKTABLE
        r.error.isNotEmpty() && r.status != PhotoStatus.SYNCED -> r.error
        else -> null
    }
    return if (extra != null) "$words · $extra" else words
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
    val autoSync by vm.agent.settings.autoSync.collectAsState()
    val photos by vm.agent.photos.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var storage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(tick) { storage = withContext(Dispatchers.IO) { vm.cacheBytes() to vm.copiedBytes() } }
    val servers = remember(photos, tick) {
        vm.servers.list().map { srv ->
            app.dtandroid.darkroom.ui.ServerLine(srv.origin.url, srv.origin.url.substringAfter("://"),
                "this device: ${srv.deviceName}" + (if (srv.keyRevoked) " · ${app.dtandroid.lpl.LinkWords.KEY_REVOKED}" else "") +
                    " · ${photos.count { it.server == srv.origin }} photos on this phone")
        }
    }
    val scope = rememberCoroutineScope()
    fun tryStore(what: () -> Unit) { message = runCatching(what).exceptionOrNull()?.let { "the change could not be saved on this phone" } }
    app.dtandroid.darkroom.ui.SettingsScreen(
        app.dtandroid.darkroom.ui.SettingsUi(
            prefs = prefs, processing = processing, export = export, servers = servers, autoSync = autoSync,
            folders = library.folders.map { (p, n) -> app.dtandroid.darkroom.ui.FolderLine(p, n) }, allFilesAccess = allFiles,
            cacheBytes = storage?.first, copiedBytes = storage?.second,
            appVersion = appVersion, engineVersion = "${ready.info.darktableVersion} (package ${AppEngine.engineId})",
            message = message ?: library.note.takeIf { library.scanning.not() },
            l1 = l1,
        ),
        app.dtandroid.darkroom.ui.SettingsActions(
            onBack = { vm.openGrid() },
            onPrefs = { change -> tryStore { AppHost.settings.update(change) } },
            onLayouts = { vm.openLayouts() },
            onAddFolder = onAddFolder,
            onRemoveFolder = { AppLibrary.removeFolder(it) },
            onRescan = { AppLibrary.rescan() },
            onAllFilesAccess = onAllFilesAccess,
            onFirstRun = { FirstRun.reset(AppHost.app); vm.startFirstRun() },
            onServer = { key -> vm.servers.list().firstOrNull { it.origin.url == key }?.let { vm.openServerFromSettings(it.origin) } },
            onAddServer = { vm.openServerFromSettings(null) },
            onAutoSync = { vm.setAutoSync(it) },
            onGpu = { Processing.setGpu(it, vm.controller, appVersion) },
            onMemory = { Processing.setMemory(it) },
            onCopyGpu = { processing.gpuDetails?.let(onCopy) },
            onGpuForce = { Processing.forceGpu(vm.controller) },
            onExport = { change -> tryStore { vm.controller.exports.setDefaults(change) } },
            onImportStyles = onImportStyles,
            onLuts = { vm.show(Screen.LUTS) },
            onClearCache = { scope.launch { withContext(Dispatchers.IO) { vm.clearCache() }; message = "cache cleared"; tick++ } },
            onProblemReport = { scope.launch { onShare(withContext(Dispatchers.IO) { vm.problemReport(appVersion) }) } },
            onCrashLog = { vm.show(Screen.CRASH_LOG) },
            onL1 = { vm.controller.l1.update(it) },
            // brief P8h item 6: the LightPhotoLibrary bridge add-on
            onLplBridge = { on -> tryStore { LplBridge.setOn(on) } },
        ),
        initiallyOpen = if (vm.settingsLpl) setOf(app.dtandroid.darkroom.ui.SettingsGroup.LPL) else setOf(app.dtandroid.darkroom.ui.SettingsGroup.INTERFACE),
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
        app.dtandroid.darkroom.ui.FirstRunUi(step, lib.folders.map { it.first }, allFiles, prefs.skin, vm.servers.list().isNotEmpty()),
        app.dtandroid.darkroom.ui.FirstRunActions(
            onStep = { vm.firstRunStep(it) }, onSkip = { vm.endFirstRun() }, onDone = { vm.endFirstRun() },
            onAddFolder = onAddFolder, onAllFilesAccess = onAllFilesAccess,
            onServer = { vm.openServerFromSettings(null) },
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

/** Brief P6b: Settings › LUT files, from the phone's LUT folder and the LUT exchange with LightPhotoLibrary. */
@Composable
fun LutFilesPage(vm: AppViewModel) = Page {
    val luts = AppHost.agent.luts
    val views by luts.views.collectAsState()
    val version by luts.folder.version.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(emptyList<app.dtandroid.lpl.LutFile>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(version) { files = withContext(Dispatchers.IO) { luts.folder.files() } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { luts.showStored() } }
    val origin = vm.servers.list().map { it.origin }.firstOrNull { views[it]?.active == true }
    val view = origin?.let { views[it] }
    val auto by AppHost.agent.settings.autoSync.collectAsState()
    val download by AppHost.agent.settings.lutAutoDownload.collectAsState()
    val missing = view?.states.orEmpty().filterValues { it == app.dtandroid.lpl.LutSyncState.ONLY_LPL }.keys
        .filter { app.dtandroid.lpl.LutPaths.wanted(it) }.sorted().map { it to (view?.entries?.get(it)?.size ?: 0L) }
    app.dtandroid.darkroom.ui.LutFilesScreen(
        app.dtandroid.darkroom.ui.LutFilesUi(files, files.sumOf { it.size }, view?.states.orEmpty(), view?.conflicts.orEmpty(),
            synced = view != null, autoSync = auto, autoDownload = download, missing = missing, error = view?.error, message = message, busy = busy),
        onGet = { p -> busy = true; scope.launch { message = luts.fetch(p); busy = false } },
        onGetAll = { busy = true; scope.launch { message = luts.fetchAll(missing.map { it.first }); busy = false } },
        onAutoDownload = { on -> message = runCatching { AppHost.agent.settings.setLutAutoDownload(on) }.exceptionOrNull()?.let { "the change could not be saved on this phone" } },
        onRemove = { p -> message = if (luts.remove(p)) "removed $p from this phone" else "$p could not be removed" },
        onResolve = { p, choice -> if (origin != null) { busy = true; scope.launch { message = luts.resolve(origin, p, choice); busy = false } } },
        onAdd = { AppHost.pickLuts?.invoke("") },
        onSync = { busy = true; scope.launch { runCatching { luts.passAll(transfer = true) }; busy = false } },
        onBack = { vm.show(Screen.SETTINGS) },
    )
}
