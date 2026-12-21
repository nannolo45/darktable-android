// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.SettingsCategory
import app.dtandroid.darkroom.ui.SettingsNav
import app.dtandroid.darkroom.ui.SetupStep
import app.dtandroid.darkroom.ui.TourState
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.AppText
import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dtandroid.darkroom.FileThumbnailStore
import app.dtandroid.darkroom.Series
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.Words
import app.dtandroid.darkroom.work.WorkFolder
import app.dtandroid.library.ImportNaming
import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.engine.api.RenderedImage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Which screen the app shows. */
/** Brief P8a: the product's screens; every one is reachable from the normal interface (listed in the P8a pull request). */
enum class Screen { GRID, FIRST_RUN, DARKROOM, SETTINGS, LAYOUTS, SERVER, HANDOFF, CRASH_LOG, LUTS, PRESETS }

/** The working folder's photos as the library screen lists them. */
data class LibraryState(
    val items: List<SeriesItem> = emptyList(),
    val thumbnails: Map<String, RenderedImage> = emptyMap(),
    /** messages of the last import, export or save */
    val messages: List<String> = emptyList(),
    val busy: String? = null,
    /** brief P2e: a photo with an unsynced edit the user asked to remove; asked first (brief P9a: its server key and id) */
    val confirmRemove: String? = null,
)

/**
 * Holds the darkroom and the working folder across configuration changes (brief P2b). The engine
 * itself lives in the process ([AppEngine]); this view model only drives it.
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val schema get() = AppHost.schema
    val work = WorkFolder(File(app.filesDir, "work"))
    private val thumbs get() = AppHost.localThumbs
    private val scratch = File(app.cacheDir, "out")

    /** The darkroom lives in the process since P2e (the background sync uses its engine session too). */
    val controller get() = AppHost.controller

    // brief P8a-2 (reviewer, 1 Dec 2026): the app starts on the lighttable; the photo list is reached from its left panel
    private val _screen = MutableStateFlow(Screen.GRID)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _library = MutableStateFlow(LibraryState())
    val library: StateFlow<LibraryState> = _library.asStateFlow()


    /** The file name suggested to the save dialogs, kept across a rotation while a dialog is open. */
    var pendingName: String? = null

    /**
     * Brief P9b: LightPhotoLibrary's part of the view model (hand-off links, the server form, shared items). The lpl build
     * carries it out (src/lpl); in the plain build it does nothing.
     */
    val lpl = LplVm(this)

    init {
        refreshLibrary()
        lpl.start()
    }

    /** Brief P9b: for [LplVm]: the photo list's state. */
    internal fun updateLibrary(f: (LibraryState) -> LibraryState) = _library.update(f)

    fun refreshLibrary() = viewModelScope.launch(Dispatchers.IO) {
        val items = work.items()
        val t = items.mapNotNull { i -> thumbs.load(i)?.let { i.fileName to it } }.toMap()
        _library.update { it.copy(items = items, thumbnails = t) }
        lpl.refreshThumbs()
        refreshThumbnails()
    }

    private var thumbJob: kotlinx.coroutines.Job? = null

    /**
     * Brief P2f: thumbnails missing or older than their photo's edit are rendered again, as background work
     * (never while the user works in the darkroom, cancelled when he starts), then the list shows them.
     */
    private fun refreshThumbnails() {
        if (thumbJob?.isActive == true) return
        thumbJob = AppEngine.scope.launch {
            if (AppEngine.status.value !is AppEngine.Status.Ready) return@launch
            // brief P9a: LightPhotoLibrary's photos on the phone come from the bridge's host
            val fromLpl = Lpl.host.photosOnPhone()
            val local = work.items()
            val todo = (fromLpl + local).filter { AppHost.thumbStale(it) }
            if (todo.isEmpty()) return@launch
            if (controller.renderThumbnails(todo) { AppHost.thumbStale(it) } > 0) {
                lpl.refreshThumbs()
                _library.update { st -> st.copy(thumbnails = local.mapNotNull { i -> AppHost.localThumbs.load(i)?.let { i.fileName to it } }.toMap()) }
            }
        }
    }

    fun show(s: Screen) { _screen.value = s }

    // ------------------------------------------------------------------ photos in

    /** Copy the picked files into the working folder (brief P2b deliverable 4). */
    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val cr = getApplication<Application>().contentResolver
        viewModelScope.launch {
            _library.update { it.copy(busy = "copying ${Words.count(uris.size, "file")}…", messages = emptyList()) }
            var skipped = 0
            var namingNote: String? = null
            val r = withContext(Dispatchers.IO) {
                var incoming = uris.map { u -> WorkFolder.Incoming(displayName(u)) { cr.openInputStream(u) ?: throw java.io.IOException("cannot read $u") } }
                // brief P9j: import's "ignore non-raw files" leaves out non-raw photos and their sidecars
                if (AppHost.settings.values.value.ignoreNonRaw) {
                    val keep = incoming.filter { f -> app.dtandroid.library.RawFormats.isRaw(f.name.removeSuffix(".xmp").removeSuffix(".XMP")) }
                    skipped = incoming.count { !it.name.lowercase().endsWith(".xmp") } - keep.count { !it.name.lowercase().endsWith(".xmp") }
                    incoming = keep
                }
                // brief P9l: copy & import's naming rules: a film roll folder, the file's name by the pattern
                val prefs = AppHost.settings.values.value.import
                val unknown = (ImportNaming.unknownIn(prefs.filmRollPattern) + if (prefs.keepOriginalName) emptySet() else ImportNaming.unknownIn(prefs.filePattern))
                if (unknown.isNotEmpty()) namingNote = AppText.get(R.string.vm_not_known, unknown.joinToString(", ") { "\$($it)" })
                work.import(incoming, WorkFolder.Naming(prefs, java.time.LocalDateTime.now()) { f -> AndroidExif.read(f) })
            }
            val skippedLine = if (skipped > 0) listOf("${Words.count(skipped, "non-raw file")} skipped (ignore non-raw files is on)") else emptyList()
            _library.update { it.copy(busy = null, messages = r.messages + skippedLine + listOfNotNull(namingNote) + "${Words.count(r.imported.size, "photo").replaceFirstChar { it.uppercase() }} copied from this pick") }
            refreshLibrary()
            // brief P9l: the copies are in film roll folders: the library reads them now (new photos get the import parameters)
            AppLibrary.rescan(ownOnly = true)
        }
    }

    private fun displayName(uri: Uri): String {
        val cr = getApplication<Application>().contentResolver
        return runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "photo"
    }

    // ------------------------------------------------------------------ darkroom

    fun openDarkroom(index: Int) {
        _screen.value = Screen.DARKROOM
        AppEngine.scope.launch {
            controller.start(work.series(), index, filmstrip = tablet())
        }
    }

    /** Brief P8a: where "done" in the darkroom goes back to (the list, or the library's grid). */
    private var darkroomReturn = Screen.GRID

    /** Brief P8a: open a photo of the library's grid; the darkroom's series is the grid's photos, in its order. */
    /** Brief P8a-2: the photo the lighttable's "darkroom" opens again (the last one opened from it, while it exists). */
    private var lastLibrary: Pair<List<app.dtandroid.library.LibraryImage>, Int>? = null

    fun lastLibraryPhoto(): app.dtandroid.library.LibraryImage? =
        lastLibrary?.let { (rows, i) -> rows.getOrNull(i) }?.takeIf { File(it.path).isFile }

    /** Brief P8e item 3: the key of the photo loaded in the darkroom (the one "darkroom" opens again), for its tile. */
    fun darkroomKey(): String? = lastLibraryPhoto()?.let { "${it.path}#${it.version}" }

    /** Brief P8e item 3: back from the darkroom: the lighttable scrolls its photo into view once, then clears this. */
    private val _revealDarkroom = MutableStateFlow(false)
    val revealDarkroom = _revealDarkroom.asStateFlow()
    fun darkroomRevealed() { _revealDarkroom.value = false }

    /**
     * Brief P8e item 3: as darktable, the photo the darkroom showed last (the user may have moved along the series) becomes
     * the lighttable's selection and the photo "darkroom" opens again; the lighttable scrolls to it.
     */
    private fun returnToLighttable(item: app.dtandroid.darkroom.SeriesItem) {
        val (rows, _) = lastLibrary ?: return
        val i = rows.indexOfFirst { it.path == item.rawPath && it.version == item.version }
        if (i < 0) return
        lastLibrary = rows to i
        val key = "${rows[i].path}#${rows[i].version}"
        // owner, 10 Dec 2026: back from the darkroom the photo is only brought into view (revealDarkroom), not selected;
        // a selection of just this photo is cleared, any other selection stays as it was
        AppHost.lighttable.update { it.copy(selection = if (it.selection == setOf(key)) emptySet() else it.selection, tapped = key) }
        _revealDarkroom.value = true
    }

    fun openLastLibraryPhoto() { lastLibrary?.let { (rows, i) -> if (lastLibraryPhoto() != null) openLibraryPhoto(rows, i) } }

    /**
     * Brief P8a-2: "export" from the lighttable: the darkroom opens on the first photo with the photos as its series and
     * the existing export screen set to the whole series (destination this device, share or LightPhotoLibrary there).
     */
    fun exportFromLighttable(rows: List<app.dtandroid.library.LibraryImage>) {
        if (rows.isEmpty()) return
        openLibraryPhoto(rows, 0)
        AppEngine.scope.launch {
            controller.state.first { it.info != null || it.message != null }
            if (rows.size > 1) controller.exports.set { it.copy(scope = app.dtandroid.darkroom.ExportScope.SERIES) }
            controller.exports.open()
        }
    }

    fun openLibraryPhoto(rows: List<app.dtandroid.library.LibraryImage>, index: Int) {
        if (rows.isEmpty()) return
        lastLibrary = rows to index.coerceIn(0, rows.size - 1)
        darkroomReturn = Screen.GRID
        _screen.value = Screen.DARKROOM
        val items = rows.map { AppLibrary.item(it) }
        AppEngine.scope.launch {
            controller.start(Series("library", items), index.coerceIn(0, items.size - 1), filmstrip = tablet())
            controller.state.value.info?.let { info -> controller.state.value.current?.let { AppLibrary.fromEngine(it, info) } }
        }
    }

    private fun tablet() = getApplication<Application>().resources.configuration.smallestScreenWidthDp >= 600

    /** "done" and back: the edit is written to the photo's sidecar in the working folder, then the library. */
    fun leaveDarkroom() {
        if (darkroomReturn == Screen.GRID) current()?.let { returnToLighttable(it) }
        _screen.value = darkroomReturn
        darkroomReturn = Screen.GRID
        // brief P8a: a photo of the library index: its folder is read again after the darkroom wrote the sidecar
        val left = current()
        // brief P3k: the photo's sync goes on if the app leaves the screen right after "done": the sync service is
        // started now, while the activity is visible, and counts this hand-over as work until it ends
        val handing = Lpl.host.leavingDarkroom(current())
        AppEngine.scope.launch {
            try {
                controller.closePhoto()
                refreshLibrary()
                left?.let { AppLibrary.afterEdit(it) }
                // brief P2e: previews that waited for the engine (another photo was open) can be made now
                // brief P2i: not with automatic syncing off ("done" keeps the edit on the phone)
                Lpl.host.afterDarkroom()
                refreshLibrary()
            } finally {
                handing.close()
            }
        }
    }

    /** The app goes to the background: write the edit now (not for read-only photos). */
    fun saveNow() {
        if (controller.state.value.info != null) AppEngine.scope.launch { controller.save() }
    }

    private fun current() = controller.state.value.current

    fun exportName(): String = current()?.fileName?.substringBeforeLast('.')?.plus(".jpg") ?: "export.jpg"
    fun xmpName(): String = (current()?.fileName ?: "photo") + ".xmp"

    /**
     * "export": darktable's export of the open photo, full size, JPEG quality 95, the history's
     * output profile (as darktable-cli), written to the app's cache and then copied to [target].
     * Runs in the process scope, so it finishes when the activity goes away.
     */
    fun exportTo(target: Uri) {
        val name = exportName()
        AppEngine.scope.launch {
            controller.showMessage(AppText.get(R.string.vm_exporting, name))
            val tmp = File(scratch, name)
            try {
                scratch.mkdirs()
                controller.export(tmp.path, ExportOptions(quality = 95, profile = ExportProfile.IMAGE))
                copyOut(tmp, target)
                controller.showMessage(AppText.get(R.string.vm_exported, name))
            } catch (e: EngineException) {
                controller.showMessage(AppText.get(R.string.vm_export_failed, e.message))
            } catch (e: Exception) {
                controller.showMessage(AppText.get(R.string.vm_export_failed_write, e))
            } finally {
                tmp.delete()
            }
        }
    }

    /**
     * Brief P8b section 5: "share…" in the darkroom's file menu: the open photo exported as "export…" to a file does
     * (JPEG, quality 95), into the cache folder the share sheet may read, then [onReady] with its address.
     */
    fun shareJpeg(onReady: (Uri) -> Unit) {
        val name = exportName()
        val ctx = getApplication<Application>()
        AppEngine.scope.launch {
            val out = File(File(ctx.cacheDir, "shared").apply { mkdirs() }, name)
            try {
                controller.showMessage(AppText.get(R.string.vm_preparing, name))
                controller.export(out.path, ExportOptions(quality = 95, profile = ExportProfile.IMAGE))
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.exports", out)
                controller.showMessage("")
                withContext(Dispatchers.Main) { onReady(uri) }
            } catch (e: EngineException) {
                controller.showMessage(AppText.get(R.string.vm_not_shared, e.message))
            } catch (e: Exception) {
                controller.showMessage(AppText.get(R.string.vm_not_shared_write, e))
            }
        }
    }

    /** Brief P8b section 5: the open photo's sync state for the file menu; null when it is not from LightPhotoLibrary. */
    fun currentSyncText(): String? = current()?.let { Lpl.host.syncText(it) }

    /** "save XMP": the open photo's edit as a darktable sidecar, to [target]. Refused for read-only photos. */
    fun saveXmpTo(target: Uri) {
        val name = xmpName()
        AppEngine.scope.launch {
            val tmp = File(scratch, name)
            try {
                scratch.mkdirs()
                tmp.delete()
                controller.writeXmp(tmp.path)
                copyOut(tmp, target)
                controller.showMessage(AppText.get(R.string.vm_saved, name))
            } catch (e: EngineException) {
                controller.showMessage(
                    if (e.error == EngineError.READ_ONLY) AppText.t("this photo is read-only: its XMP is never rewritten here")
                    else AppText.get(R.string.vm_xmp_not_saved, e.message)
                )
            } catch (e: Exception) {
                controller.showMessage(AppText.get(R.string.vm_xmp_not_saved_write, e))
            } finally {
                tmp.delete()
            }
        }
    }

    private suspend fun copyOut(src: File, target: Uri) = withContext(Dispatchers.IO) {
        val cr = getApplication<Application>().contentResolver
        (cr.openOutputStream(target, "wt") ?: throw java.io.IOException("cannot open the target")).use { out ->
            src.inputStream().use { it.copyTo(out) }
        }
    }


    /** Brief P8h item 4: photos deleted from the lighttable leave the darkroom's last filmstrip (it would fetch them again). */
    fun forgetLibraryPhotos(deleted: List<app.dtandroid.library.LibraryImage>) {
        val (rows, i) = lastLibrary ?: return
        val gone = deleted.map { it.path to it.version }.toSet()
        val cur = rows.getOrNull(i)
        val kept = rows.filter { (it.path to it.version) !in gone }
        lastLibrary = if (kept.isEmpty()) null else kept to (cur?.let { c -> kept.indexOfFirst { it.path == c.path && it.version == c.version } }?.takeIf { it >= 0 } ?: 0)
    }


    /** Brief PUI2a: switch the interface skin (setting `interface`). */
    fun setSkin(skin: app.dtandroid.ui.theme.Skin) {
        try { AppHost.settings.setSkin(skin) } catch (e: java.io.IOException) { /* kept for this run only */ }
    }

    fun keep() = _library.update { it.copy(confirmRemove = null) }

    // ------------------------------------------------------------------ brief P8a: settings

    /** Settings (one page, brief P8a); processing's state is read fresh when it opens. */
    fun openSettings(lpl: Boolean = false) {
        settingsLpl = lpl
        // brief P11a: a gesture can open settings from the darkroom; back returns there, the photo still open
        settingsFromDarkroom = _screen.value == Screen.DARKROOM
        // brief P11b: the home page, or LightPhotoLibrary's page for the module's "settings…"
        settingsNav.page = if (lpl) SettingsCategory.CONNECT else null
        Processing.show()
        _screen.value = Screen.SETTINGS
    }

    private var settingsFromDarkroom = false

    /** brief P11b: which settings page shows (system back goes from a page to the home page first) */
    // owner, 21 Dec 2026: a settings page opens with its first section open and the others folded
    val settingsNav = SettingsNav(collapseSections = true)

    /** Back from settings: to the darkroom when they were opened from it (and its photo is still open), else the lighttable. */
    fun closeSettings() {
        val toDarkroom = settingsFromDarkroom && controller.state.value.info != null
        settingsFromDarkroom = false
        if (toDarkroom) _screen.value = Screen.DARKROOM else openGrid()
    }

    /** brief P8g item 2: settings were opened from the LightPhotoLibrary module: its section opens first */
    var settingsLpl = false
        private set

    /** Settings › interface › module layout: darktable's "manage module layouts" (with the quick access panel). */
    fun openLayouts() {
        controller.launch { openLayoutEditor() }
        _screen.value = Screen.LAYOUTS
    }

    fun closeLayouts() {
        controller.launch { closeLayoutEditor() }
        _screen.value = Screen.SETTINGS
    }

    // ------------------------------------------------------------------ brief P8a: storage and the problem report

    private fun sizeOf(d: File): Long = if (!d.exists()) 0L else d.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Settings › storage: what "clear" frees: the cache folder and the thumbnails of photos from the phone's files. */
    fun cacheBytes(): Long = sizeOf(getApplication<Application>().cacheDir) + sizeOf(File(getApplication<Application>().filesDir, "thumbs"))

    /** Settings › storage: the photos copied into the app (copy mode) with their edits. */
    fun copiedBytes(): Long = sizeOf(work.dir)

    /** Empty the cache folder and the thumbnails; they are made again when needed. */
    fun clearCache() {
        getApplication<Application>().cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        File(getApplication<Application>().filesDir, "thumbs").listFiles()?.forEach { it.deleteRecursively() }
    }

    /**
     * Settings › about › problem report: the app's and the engine's versions, the last entry of the crash log and the
     * app's own event log since it started. Nothing else (no photos, no server addresses, no device model).
     */
    fun problemReport(appVersion: String): String {
        val ready = AppEngine.status.value as? AppEngine.Status.Ready
        val last = AppHost.crashLog.entries().lastOrNull()
        return buildString {
            append("dt-android problem report\n")
            append("app: $appVersion; darktable ${ready?.info?.darktableVersion ?: "not started"}; engine package ${AppEngine.engineId}\n")
            append("android api ${android.os.Build.VERSION.SDK_INT}\n\n")
            append("last crash:\n")
            append(if (last != null) app.dtandroid.darkroom.robust.CrashLog.format(listOf(last)) else "none\n")
            append("\napp log:\n")
            append(app.dtandroid.darkroom.Timeline.text())
        }
    }

    // ------------------------------------------------------------------ brief P8a: the library

    private val _allFiles = MutableStateFlow(false)
    /** whether the app has Android's "all files access" (read on resume) */
    val allFiles: StateFlow<Boolean> = _allFiles.asStateFlow()

    fun refreshAccess() {
        val now = AppLibrary.allFilesAccess()
        val was = _allFiles.value
        _allFiles.value = now
        if (now && !was) AppLibrary.rescan()
    }

    fun libraryNote(text: String) = AppLibrary.note(text)

    fun openGrid() { AppLibrary.load(); _screen.value = Screen.GRID }

    // ------------------------------------------------------------------ brief P8a-2: the first run

    // brief P13a: the setup (eight steps and "ready") in place of the four steps; the tutorial's store says when it is due
    private val _setupStep = MutableStateFlow(SetupStep.WELCOME)
    val setupStep: StateFlow<SetupStep> = _setupStep.asStateFlow()

    fun setupStep(s: SetupStep) { _setupStep.value = s }

    /** System back: one step back; false on the first step (the app is left, the setup stays due). */
    fun setupBack(): Boolean {
        val steps = SetupStep.list()
        if (_setupStep.value == steps.first()) return false
        _setupStep.value = SetupStep.previous(steps, _setupStep.value)
        return true
    }

    /** The setup from its first step (a fresh install, or settings › about › tutorial); the present values are filled in. */
    fun startFirstRun() {
        _setupStep.value = SetupStep.WELCOME
        Processing.show()
        _screen.value = Screen.FIRST_RUN
    }

    /** Finished or skipped (the tutorial's store was written by the setup's actions): the lighttable opens. */
    fun endFirstRun() = openGrid()

    /** Brief P13a part B: the guided tour that runs over the lighttable or the darkroom, if any ([TourLayer]). */
    val tour = TourState()
}
