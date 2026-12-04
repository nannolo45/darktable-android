// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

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
import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.ExportOptions
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.lpl.AddressInput
import app.dtandroid.lpl.AddressProblem
import app.dtandroid.lpl.HandOff
import app.dtandroid.lpl.HandOffResult
import app.dtandroid.lpl.LplAgent
import app.dtandroid.lpl.LplClient
import app.dtandroid.lpl.LplException
import app.dtandroid.lpl.LplFailure
import app.dtandroid.lpl.PhotoRecord
import app.dtandroid.lpl.ServerCheckResult
import app.dtandroid.lpl.ServerNotAddedException
import app.dtandroid.lpl.ServerOrigin
import app.dtandroid.lpl.ServerStore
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
enum class Screen { GRID, FIRST_RUN, DARKROOM, SETTINGS, LAYOUTS, SERVER, HANDOFF, CRASH_LOG, LUTS }

// region lpl-addon (brief P9a: LightPhotoLibrary's own screens and calls; they move to the LightPhotoLibrary app in P9a-2)
/** What the hand-off screen shows (brief P2e item 4). */
sealed interface HandOffUi {
    data class Invalid(val reason: String) : HandOffUi
    /** the link names a server the user has not added: explain, offer to add it, then continue */
    data class UnknownServer(val handOff: HandOff) : HandOffUi
    data class Fetching(val handOff: HandOff, val name: String, val text: String) : HandOffUi
    data class Failed(val handOff: HandOff, val text: String) : HandOffUi
    /** brief P8h item 6: a link from LightPhotoLibrary while the bridge add-on is off: offer to turn it on */
    data class BridgeOff(val handOff: HandOff) : HandOffUi
}

/** The "server" screen: add the LPL server, or change its password or this device's name (brief P2e item 2). */
data class ServerForm(
    val address: String = "",
    val deviceName: String = "",
    val password: String = "",
    /** the server being changed; null = adding one */
    val editing: ServerOrigin? = null,
    val busy: String? = null,
    val error: String? = null,
    /** a hand-off waiting for this server to be added */
    val then: HandOff? = null,
)

// endregion lpl-addon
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
    // region lpl-addon (brief P9a: LightPhotoLibrary's own screens and calls; they move to the LightPhotoLibrary app in P9a-2)
    val agent: LplAgent get() = LplLocal.agent
    val servers: ServerStore get() = LplLocal.servers
    // endregion lpl-addon

    // brief P8a-2 (reviewer, 1 Dec 2026): the app starts on the lighttable; the photo list is reached from its left panel
    private val _screen = MutableStateFlow(Screen.GRID)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _library = MutableStateFlow(LibraryState())
    val library: StateFlow<LibraryState> = _library.asStateFlow()


    /** The file name suggested to the save dialogs, kept across a rotation while a dialog is open. */
    var pendingName: String? = null

    // region lpl-addon (brief P9a: LightPhotoLibrary's own screens and calls; they move to the LightPhotoLibrary app in P9a-2)
    private val _handOff = MutableStateFlow<HandOffUi?>(null)
    val handOff: StateFlow<HandOffUi?> = _handOff.asStateFlow()

    private val _server = MutableStateFlow(ServerForm())
    val serverForm: StateFlow<ServerForm> = _server.asStateFlow()

    /** brief P2e: the LPL photos' thumbnails, by server and id */
    private val _lplThumbs = MutableStateFlow<Map<Pair<ServerOrigin, Long>, RenderedImage>>(emptyMap())
    val lplThumbs: StateFlow<Map<Pair<ServerOrigin, Long>, RenderedImage>> = _lplThumbs.asStateFlow()

    /** the open-request of an `edit` or `open` job, answered when its first photo is open */
    private var pendingRequest: LplLocal.OpenRequest? = null

    // endregion lpl-addon
    init {
        refreshLibrary()
        lplInit()
        // brief P9a-2b: an `edit` / `open` job from the LightPhotoLibrary app (the add-on) opens its photos here
        viewModelScope.launch { AddonLink.openRequests.collect { onAddonOpen(it) } }
    }

    // region lpl-addon (brief P9a: LightPhotoLibrary's own screens and calls; they move to the LightPhotoLibrary app in P9a-2)
    // ------------------------------------------------------------------ brief P3l: shared styles, presets and layouts

    /** The review sheet with its choices; [dialog] = the conflict or deletion being decided. */
    data class SharedReviewUi(
        val origin: ServerOrigin,
        val review: app.dtandroid.lplui.SharedUi.Review,
        val dialog: app.dtandroid.lpl.SharedRow? = null,
        val sameForOthers: Boolean = false,
    )

    private val _sharedReview = MutableStateFlow<SharedReviewUi?>(null)
    val sharedReview: StateFlow<SharedReviewUi?> = _sharedReview.asStateFlow()

    /** Open the review sheet of [o]: new and changed items ticked, conflicts and deletions still to decide. */
    fun openSharedReview(o: ServerOrigin) {
        val v = agent.shared.views.value[o] ?: return
        val take = v.rows.filter { it.change == app.dtandroid.lpl.SharedRow.Change.NEW || it.change == app.dtandroid.lpl.SharedRow.Change.CHANGED }.map { it.meta.id }.toSet()
        _sharedReview.value = SharedReviewUi(o, app.dtandroid.lplui.SharedUi.Review(v.rows, take))
        _screen.value = Screen.GRID
    }

    fun closeSharedReview() { _sharedReview.value = null }

    private fun review(f: (SharedReviewUi) -> SharedReviewUi) = _sharedReview.update { it?.let(f) }

    fun toggleShared(id: Long) = review { u ->
        val t = u.review.take
        u.copy(review = u.review.copy(take = if (id in t) t - id else t + id))
    }

    /** Brief P6j: a group's tick (all new and changed lines of the group on, or off). */
    fun toggleSharedGroup(rows: List<app.dtandroid.lpl.SharedRow>) = review { u -> u.copy(review = app.dtandroid.lplui.SharedUi.toggleGroup(rows, u.review)) }

    fun openSharedDialog(row: app.dtandroid.lpl.SharedRow) = review { it.copy(dialog = row) }
    fun closeSharedDialog() = review { it.copy(dialog = null) }
    fun toggleSameForOthers() = review { it.copy(sameForOthers = !it.sameForOthers) }

    /** The conflict dialog's choice; with "same choice for the others", every open conflict of this update gets it ("both" only where it is possible). */
    fun chooseConflict(choice: String) = review { u ->
        val row = u.dialog ?: return@review u
        val targets = if (u.sameForOthers) u.review.rows.filter { it.change == app.dtandroid.lpl.SharedRow.Change.CONFLICT } else listOf(row)
        val m = HashMap(u.review.conflicts)
        for (r in targets) {
            val deletion = r.meta.deleted || r.conflict?.deleted == true
            m[r.meta.id] = if (choice == "both" && deletion) (if (r == row) "mine" else m[r.meta.id] ?: continue) else choice
        }
        u.copy(review = u.review.copy(conflicts = m), dialog = null)
    }

    /** The deletion dialog's choice: true = delete here too, false = keep on this phone, null = decide later. */
    fun chooseDeletion(delete: Boolean?) = review { u ->
        val row = u.dialog ?: return@review u
        val m = HashMap(u.review.deletions)
        if (delete == null) m.remove(row.meta.id) else m[row.meta.id] = delete
        u.copy(review = u.review.copy(deletions = m), dialog = null)
    }

    /**
     * "Update n": everything chosen is done now; the banner then says what was taken in and what kept waiting.
     * Brief P6j: the sheet shows the progress and can be hidden (the list's banner then shows it); the sync service keeps
     * the update going with the app in the background; if the server stops answering the update waits and goes on by
     * itself, and the sheet closes when it ends.
     */
    fun runSharedUpdate() {
        val u = _sharedReview.value ?: return
        review { it.copy(review = it.review.copy(busy = true, error = null)) }
        AppEngine.scope.launch {
            try {
                val done = agent.shared.update(u.origin, app.dtandroid.lpl.SharedChoices(u.review.take, u.review.deletions, u.review.conflicts)) {
                    LplLocal.startSyncIfNeeded()
                }
                if (done == null) agent.shared.views.first { it[u.origin]?.progress == null }
                _sharedReview.update { if (it?.origin == u.origin && it.review.busy) null else it }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                review { it.copy(review = it.review.copy(busy = false, error = "The update stopped: " + ((e as? app.dtandroid.lpl.LplException)?.userText ?: e.message))) }
            }
        }
    }

    fun dismissSharedSummary(o: ServerOrigin) = agent.shared.dismissSummary(o)

    /** Settings › LightPhotoLibrary: sharing on or off, the kinds, the policy. A change is told to the server at the next pass, started now. */
    fun setSharedSettings(v: app.dtandroid.lpl.SharedSettings.Values) {
        try {
            agent.shared.settings.set(v)
        } catch (e: java.io.IOException) {
            _server.update { it.copy(error = "the change could not be saved on this phone (storage full?)") }
            return
        }
        AppEngine.scope.launch { runCatching { agent.shared.passAll() } }
    }

    // endregion lpl-addon
    fun refreshLibrary() = viewModelScope.launch(Dispatchers.IO) {
        val items = work.items()
        val t = items.mapNotNull { i -> thumbs.load(i)?.let { i.fileName to it } }.toMap()
        _library.update { it.copy(items = items, thumbnails = t) }
        refreshLplThumbs()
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
            val lpl = Lpl.host.photosOnPhone()
            val local = work.items()
            val todo = (lpl + local).filter { AppHost.thumbStale(it) }
            if (todo.isEmpty()) return@launch
            if (controller.renderThumbnails(todo) { AppHost.thumbStale(it) } > 0) {
                refreshLplThumbs()
                _library.update { st -> st.copy(thumbnails = local.mapNotNull { i -> AppHost.localThumbs.load(i)?.let { i.fileName to it } }.toMap()) }
            }
        }
    }

    /** Brief P9a-2b: the add-on's open request: the photos (darktable's files) in the darkroom; the answer goes back. */
    private fun onAddonOpen(r: AddonLink.OpenRequest) {
        val items = r.raws.map { SeriesItem(it.name, it.path, it.path + ".xmp") }
        if (items.isEmpty()) { runCatching { AddonLink.addon?.openResult(r.id, false) }; return }
        _screen.value = Screen.DARKROOM
        AppEngine.scope.launch {
            controller.closePhoto()
            controller.start(Series(r.title, items), r.start.coerceIn(0, items.size - 1), filmstrip = true)
            runCatching { AddonLink.addon?.openResult(r.id, controller.state.value.info != null) }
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
            val r = withContext(Dispatchers.IO) {
                var incoming = uris.map { u -> WorkFolder.Incoming(displayName(u)) { cr.openInputStream(u) ?: throw java.io.IOException("cannot read $u") } }
                // brief P8f item 6: "ignore non-raw files" leaves out non-raw photos and their sidecars
                if (AppHost.settings.values.value.ignoreNonRaw) {
                    val keep = incoming.filter { f -> f.name.removeSuffix(".xmp").removeSuffix(".XMP").let { app.dtandroid.library.RawFormats.isRaw(it) } }
                    skipped = incoming.count { !it.name.lowercase().endsWith(".xmp") } - keep.count { !it.name.lowercase().endsWith(".xmp") }
                    incoming = keep
                }
                work.import(incoming)
            }
            val skippedLine = if (skipped > 0) listOf("${Words.count(skipped, "non-raw file")} skipped (ignore non-raw files is on)") else emptyList()
            _library.update { it.copy(busy = null, messages = r.messages + skippedLine + "${Words.count(r.imported.size, "photo").replaceFirstChar { it.uppercase() }} copied from this pick") }
            refreshLibrary()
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
        // brief P8f item 4: a single selection (the next tap on another photo replaces it)
        AppHost.lighttable.update { it.copy(selection = setOf(key), tapped = key, multi = false) }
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
            controller.showMessage("exporting $name…")
            val tmp = File(scratch, name)
            try {
                scratch.mkdirs()
                controller.export(tmp.path, ExportOptions(quality = 95, profile = ExportProfile.IMAGE))
                copyOut(tmp, target)
                controller.showMessage("exported $name")
            } catch (e: EngineException) {
                controller.showMessage("export failed: ${e.message}")
            } catch (e: Exception) {
                controller.showMessage("export failed: the file could not be written ($e)")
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
                controller.showMessage("preparing $name to share…")
                controller.export(out.path, ExportOptions(quality = 95, profile = ExportProfile.IMAGE))
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.exports", out)
                controller.showMessage("")
                withContext(Dispatchers.Main) { onReady(uri) }
            } catch (e: EngineException) {
                controller.showMessage("not shared: ${e.message}")
            } catch (e: Exception) {
                controller.showMessage("not shared: the file could not be written ($e)")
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
                controller.showMessage("saved $name")
            } catch (e: EngineException) {
                controller.showMessage(
                    if (e.error == EngineError.READ_ONLY) "this photo is read-only: its XMP is never rewritten here"
                    else "XMP not saved: ${e.message}"
                )
            } catch (e: Exception) {
                controller.showMessage("XMP not saved: the file could not be written ($e)")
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

    // region lpl-addon (brief P9a: LightPhotoLibrary's own screens and calls; they move to the LightPhotoLibrary app in P9a-2)
    // ------------------------------------------------------------------ LightPhotoLibrary (brief P2e)

    /** An `lpldt://edit` link arrived (from LPL in a browser, or from the LightPhotoLibrary app). */
    fun handOffLink(link: String) {
        when (val r = HandOff.parse(link)) {
            is HandOffResult.Invalid -> { _handOff.value = HandOffUi.Invalid(r.reason); _screen.value = Screen.HANDOFF }
            is HandOffResult.Ok -> if (!LplBridge.on) { _handOff.value = HandOffUi.BridgeOff(r.handOff); _screen.value = Screen.HANDOFF }
                else startHandOff(r.handOff)
        }
    }

    /** Brief P8h item 6: "turn it on" on the hand-off screen: the bridge goes on and the link is opened. */
    fun turnBridgeOnFor(h: HandOff) {
        runCatching { LplBridge.setOn(true) }
        startHandOff(h)
    }

    /** Brief P8h item 4: photos deleted from the lighttable leave the darkroom's last filmstrip (it would fetch them again). */
    fun forgetLibraryPhotos(deleted: List<app.dtandroid.library.LibraryImage>) {
        val (rows, i) = lastLibrary ?: return
        val gone = deleted.map { it.path to it.version }.toSet()
        val cur = rows.getOrNull(i)
        val kept = rows.filter { (it.path to it.version) !in gone }
        lastLibrary = if (kept.isEmpty()) null else kept to (cur?.let { c -> kept.indexOfFirst { it.path == c.path && it.version == c.version } }?.takeIf { it >= 0 } ?: 0)
    }

    /**
     * Open the hand-off's start photo in the darkroom with the others as filmstrip, in LPL's order. A
     * server the user has not added is not contacted: the screen explains and offers to add it.
     */
    fun startHandOff(h: HandOff, request: LplLocal.OpenRequest? = null) {
        if (servers.get(h.server) == null) {
            request?.done?.complete(false)
            _handOff.value = HandOffUi.UnknownServer(h)
            _screen.value = Screen.HANDOFF
            return
        }
        pendingRequest?.done?.complete(false)
        pendingRequest = request
        val startName = agent.knownName(h.server, h.start) ?: "photo ${h.start}"
        _handOff.value = HandOffUi.Fetching(h, startName, "asking LightPhotoLibrary for the photo…")
        _screen.value = Screen.HANDOFF
        AppEngine.scope.launch {
            val watcher = launch {
                agent.progress.collect { m ->
                    m[h.server to h.start]?.let { p ->
                        val name = agent.knownName(h.server, h.start) ?: startName
                        _handOff.update { u -> if (u is HandOffUi.Fetching && u.handOff == h) u.copy(name = name, text = LplLocal.progressText(name, p.done, p.total)) else u }
                    }
                }
            }
            try {
                agent.take(h.server, h.start)
            } catch (e: LplException) {
                watcher.cancel()
                fail(h, e.userText)
                return@launch
            } catch (e: ServerNotAddedException) {
                watcher.cancel()
                fail(h, "this server is not in the app's list")
                return@launch
            }
            watcher.cancel()
            if (_handOff.value.let { it !is HandOffUi.Fetching || it.handOff != h }) return@launch // cancelled
            // brief P3f: the start photo opens the version the link names, else LPL's cover
            val items = h.ids.map { LplLocal.itemFor(h.server, it, version = if (it == h.start) (h.version ?: agent.record(h.server, it)?.cover) else null) }
            controller.closePhoto() // a photo open from before is saved (and synced) first
            _handOff.value = null
            _screen.value = Screen.DARKROOM
            controller.start(Series(h.title ?: "LightPhotoLibrary", items), h.ids.indexOf(h.start).coerceAtLeast(0), filmstrip = true)
            pendingRequest?.done?.complete(controller.state.value.info != null)
            pendingRequest = null
            // names for the placeholders, in the background; nothing is downloaded up front
            // (photos held already are named; the one after the start photo may be downloading ahead meanwhile)
            val missing = h.ids.filterIndexed { i, _ -> !File(items[i].rawPath).isFile }
            if (missing.isNotEmpty()) runCatching {
                agent.names(h.server, missing) { id, name ->
                    val i = h.ids.indexOf(id)
                    val cur = controller.state.value.series.items.getOrNull(i)
                    if (cur != null && !File(cur.rawPath).isFile) controller.replaceItem(i, LplLocal.itemFor(h.server, id, name))
                }
            }
        }
    }

    private fun fail(h: HandOff, text: String) {
        pendingRequest?.done?.complete(false)
        pendingRequest = null
        _handOff.value = HandOffUi.Failed(h, text)
        refreshLibrary()
    }

    /** "back" on the hand-off screen: stop waiting (a download carries on and resumes later). */
    fun cancelHandOff() {
        pendingRequest?.done?.complete(false)
        pendingRequest = null
        _handOff.value = null
        _screen.value = Screen.GRID
        refreshLibrary()
    }

    private fun onOpenRequest(r: LplLocal.OpenRequest) {
        if (_screen.value == Screen.DARKROOM) {
            // the user is editing: fetch the photos into the list instead of switching photos under them
            AppEngine.scope.launch {
                var ok = true
                for (id in r.ids.take(1)) ok = runCatching { agent.take(r.origin, id) }.isSuccess && ok
                controller.showMessage(if (r.ids.size == 1) "1 photo arrived from LightPhotoLibrary; it is in the list" else "${r.ids.size} photos arrived from LightPhotoLibrary; they are in the list")
                r.done.complete(ok)
            }
            return
        }
        startHandOff(HandOff(r.origin, r.ids.take(HandOff.MAX_IDS), r.ids.first()), r)
    }

    /** Open a photo of the working set; the server's other photos are the filmstrip. */
    fun openLplPhoto(r: PhotoRecord) {
        agent.clearNote(r.server, r.id)
        val list = LplLocal.records(r.server)
        val ids = list.map { it.id }
        val h = HandOff(r.server, ids, r.id)
        if (LplLocal.work.hasRaw(r)) {
            _screen.value = Screen.DARKROOM
            AppEngine.scope.launch {
                controller.closePhoto()
                controller.start(Series("LightPhotoLibrary", ids.map { LplLocal.itemFor(r.server, it) }), ids.indexOf(r.id), filmstrip = true)
            }
        } else {
            startHandOff(h)
        }
    }

    fun syncNow(r: PhotoRecord) {
        agent.clearNote(r.server, r.id)
        AppEngine.scope.launch {
            agent.sync(r.server, r.id)
            if (agent.pending().isNotEmpty()) SyncJob.schedule(getApplication())
            refreshLibrary()
        }
    }

    fun syncAll() {
        AppEngine.scope.launch {
            if (!agent.syncPending()) SyncJob.schedule(getApplication())
            refreshLibrary()
        }
    }

    /** "remove from this phone": asks first when the photo has an edit LPL does not have. */
    fun remove(r: PhotoRecord, evenUnsynced: Boolean = false) {
        AppEngine.scope.launch {
            when (agent.remove(r.server, r.id, evenUnsynced)) {
                LplAgent.RemoveResult.Unsynced -> _library.update { it.copy(confirmRemove = "${r.server.key}/${r.id}") }
                LplAgent.RemoveResult.OpenInDarkroom -> _library.update { it.copy(messages = listOf("${r.filename} is open in the darkroom"), confirmRemove = null) }
                LplAgent.RemoveResult.Removed -> { _library.update { it.copy(confirmRemove = null, messages = listOf("${r.filename} removed from this phone")) }; refreshLibrary() }
            }
        }
    }

    /** Brief PUI2a: switch the interface skin (setting `interface`). */
    fun setSkin(skin: app.dtandroid.ui.theme.Skin) {
        try { AppHost.settings.setSkin(skin) } catch (e: java.io.IOException) { /* kept for this run only */ }
    }

    fun keep() = _library.update { it.copy(confirmRemove = null) }

    /**
     * Brief P2i: the "sync automatically" switch. Switched on again: what waited is sent now, and the background
     * job takes over what cannot be sent yet.
     */
    // brief P3k item 6: whether Android exempts the app from battery optimisation (read again when the app is resumed,
    // so coming back from the system's list shows the new state)
    private val _batteryExempt = MutableStateFlow(true)
    val batteryExempt: StateFlow<Boolean> = _batteryExempt.asStateFlow()

    fun refreshBattery() {
        val app = getApplication<Application>()
        val pm = app.getSystemService(android.os.PowerManager::class.java)
        _batteryExempt.value = pm?.isIgnoringBatteryOptimizations(app.packageName) == true
    }

    /** The system's list of apps and their battery optimisation (no permission needed for this screen). */
    fun openBatterySettings() {
        val app = getApplication<Application>()
        runCatching {
            app.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { _server.update { f -> f.copy(error = "this phone has no battery optimisation list") } }
    }

    fun setAutoSync(on: Boolean) {
        try {
            agent.settings.setAutoSync(on)
        } catch (e: java.io.IOException) {
            _server.update { it.copy(error = "the change could not be saved on this phone (storage full?)") }
            return
        }
        if (on) AppEngine.scope.launch {
            if (agent.pending().isNotEmpty() && agent.syncPendingAutomatically() == false) SyncJob.schedule(getApplication())
            refreshLibrary()
        } else refreshLibrary()
    }


    // ------------------------------------------------------------------ servers

    fun showServerForm(prefill: HandOff? = null) {
        val existing = prefill?.server?.let { servers.get(it) } ?: if (prefill == null) servers.list().firstOrNull() else null
        _server.value = if (existing != null) ServerForm(existing.origin.url, existing.deviceName, "", existing.origin, then = prefill)
                        else ServerForm(prefill?.server?.url ?: "", "", "", null, then = prefill)
        serverReturn = Screen.GRID
        _screen.value = Screen.SERVER
    }

    fun editServerForm(f: ServerForm) { _server.value = f.copy(error = null) }

    /**
     * "check and save": the address is checked with a request (https first when no scheme was typed,
     * then http), LPL must answer, and the password must be accepted. Only then is the server stored.
     */
    fun saveServer() {
        val f = _server.value
        if (f.busy != null) return
        val name = ServerStore.cleanName(f.deviceName)
        if (name == null) { _server.update { it.copy(error = "give this device a name, for example Phone") }; return }
        val tries = if (f.editing != null) listOf(f.editing) else when (val a = ServerOrigin.candidates(f.address)) {
            is AddressInput.Invalid -> { _server.update { it.copy(error = addressText(a.problem)) }; return }
            is AddressInput.Ok -> a.tries
        }
        _server.update { it.copy(busy = "checking ${tries.first().url}…", error = null) }
        viewModelScope.launch(Dispatchers.IO) {
            // when only the name changes, the saved password stays
            val keep = f.editing != null && f.password.isEmpty()
            val pw = if (keep) runCatching { servers.password(f.editing!!) }.getOrNull() else f.password.ifEmpty { null }
            var result: Pair<ServerOrigin, ServerCheckResult>? = null
            for (o in tries) {
                _server.update { it.copy(busy = "checking ${o.url}…") }
                val r = LplClient(o, { pw }).check(pw)
                result = o to r
                if (r !is ServerCheckResult.Failed) break
            }
            val (origin, r) = result!!
            val error = when (r) {
                is ServerCheckResult.Lpl -> when {
                    r.passwordOk -> null
                    pw == null -> "this LightPhotoLibrary asks for a password"
                    else -> "wrong password"
                }
                ServerCheckResult.NotLpl -> "${origin.url} answers, but it is not LightPhotoLibrary"
                is ServerCheckResult.Failed -> if (r.error.failure == LplFailure.TLS) "${origin.url}: ${r.error.userText}" else "${origin.url}: the server is not reachable (check the address and that the phone is on the right network)"
            }
            if (error != null) { _server.update { it.copy(busy = null, error = error) }; return@launch }
            try {
                if (f.editing != null && f.editing != origin) servers.remove(f.editing)
                // brief P7a (R7): only the name changed and the phone signs in with its own key: the key stays
                if (keep && servers.get(origin)?.hasKey == true) servers.rename(origin, name)
                else servers.put(origin, name, pw)
            } catch (e: java.io.IOException) {
                _server.update { it.copy(busy = null, error = "the server could not be saved on this phone (storage full?)") }
                return@launch
            }
            agent.resetClients()
            _server.value = ServerForm()
            withContext(Dispatchers.Main) {
                val then = f.then
                if (then != null && then.server == origin) startHandOff(then)
                else { _screen.value = serverReturn; refreshLibrary() }
                AppHost.foreground()
            }
        }
    }

    /** Remove the server: only when the phone holds none of its photos (they would lose their way back). */
    fun removeServer(o: ServerOrigin) {
        if (LplLocal.records(o).isNotEmpty()) {
            _server.update { it.copy(error = "remove this server's photos from the phone first") }
            return
        }
        try {
            servers.remove(o)
        } catch (e: java.io.IOException) {
            _server.update { it.copy(error = "the change could not be saved on this phone (storage full?)") }
            return
        }
        agent.resetClients()
        _server.value = ServerForm()
        _screen.value = serverReturn
    }

    /** Brief P8a: where the server form goes back to (the list, or the settings page it was opened from). */
    var serverReturn: Screen = Screen.GRID
        private set

    /** Brief P8a: Settings › LightPhotoLibrary: one server's form, or (null) an empty form to add one. */
    fun openServerFromSettings(key: String?) {
        val existing = key?.let { k -> servers.list().firstOrNull { it.origin.url == k } }
        _server.value = if (existing != null) ServerForm(existing.origin.url, existing.deviceName, "", existing.origin) else ServerForm()
        serverReturn = Screen.SETTINGS
        _screen.value = Screen.SERVER
    }

    private fun addressText(p: AddressProblem) = when (p) {
        AddressProblem.EMPTY -> "type the server's address, for example 192.0.2.10:8080"
        AddressProblem.SPACES -> "the address cannot contain spaces"
        AddressProblem.SCHEME -> "only http:// and https:// addresses"
        AddressProblem.USER_INFO -> "put the password in its own field, not in the address"
        AddressProblem.NOT_AN_ADDRESS -> "this is not a server address"
    }

    /** Brief P9a: what the view model starts of LightPhotoLibrary: open requests of jobs, the shared items that waited. */
    private fun lplInit() {
        viewModelScope.launch { LplLocal.openRequests.collect { onOpenRequest(it) } }
        // brief P3l: what waited when the app was closed shows at once (the server is asked within the minute)
        runCatching { agent.shared.showStored() }
    }

    /** brief P2e: the LPL photos' thumbnails for the old photo list (kept for the instrumented tests) */
    private fun refreshLplThumbs() {
        _lplThumbs.value = agent.photos.value.mapNotNull { r ->
            FolderThumb.load(File(LplLocal.work.folder(r.server, r.id), "thumb.rgba"))?.let { r.key to it }
        }.toMap()
    }

    // endregion lpl-addon

    // ------------------------------------------------------------------ brief P8a: settings

    /** Settings (one page, brief P8a); processing's state is read fresh when it opens. */
    fun openSettings(lpl: Boolean = false) { settingsLpl = lpl; Processing.show(); _screen.value = Screen.SETTINGS }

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

    private val _firstRunStep = MutableStateFlow(0)
    val firstRunStep: StateFlow<Int> = _firstRunStep.asStateFlow()

    fun firstRunStep(n: Int) { _firstRunStep.value = n.coerceIn(0, app.dtandroid.darkroom.ui.FirstRunUi.STEPS - 1) }

    fun startFirstRun() { _firstRunStep.value = 0; _screen.value = Screen.FIRST_RUN }

    /** Finished or skipped: not shown again (settings › library can show it again); the lighttable opens. */
    fun endFirstRun() {
        FirstRun.markDone(AppHost.app)
        openGrid()
    }
}
