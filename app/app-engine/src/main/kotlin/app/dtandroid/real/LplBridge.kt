// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.Delivered
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.LutHost
import app.dtandroid.darkroom.PhotoSource
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.VersionHost
import app.dtandroid.darkroom.VersionSync
import app.dtandroid.darkroom.ui.ArrivingTile
import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LplOutgoing
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.darkroom.ui.SyncWords
import app.dtandroid.lpl.BatchView
import app.dtandroid.lpl.LinkWords
import app.dtandroid.lpl.LplAgent
import app.dtandroid.lpl.PhotoRecord
import app.dtandroid.lpl.PhotoStatus
import app.dtandroid.lpl.Progress
import app.dtandroid.lpl.ServerOrigin
import app.dtandroid.lpl.Step
import app.dtandroid.lpl.SyncOutcome
import app.dtandroid.lpl.UserText
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.Locale

/** Brief P9a: the bridge the app runs with (P9a-2: the AIDL client of the add-on, or none). */
object Lpl {
    /** Brief P9a-2b: the LightPhotoLibrary app (the add-on) when Settings › add-ons says so, else the bridge in this app. */
    val host: LplHost get() = if (AppHost.settings.values.value.lplAddon) AddonHost else LplBridge

    /** Settings › add-ons › "use the LightPhotoLibrary app": the bridge in this app stops (its heartbeat, jobs, service). */
    fun useAddon(on: Boolean) {
        AppHost.settings.update { it.copy(lplAddon = on) }
        if (on) LplBridge.standBy() else LplBridge.init()
    }
}

/**
 * Brief P8h item 6, P9a item 2: the LightPhotoLibrary bridge, carried out in this process ([LplHost] over [LplLocal]).
 * Switched on and off in Settings › add-ons. Off: no heartbeat, no network, no sync service, no background job, nothing
 * of LightPhotoLibrary on the screens (the module, the strip, the banner, "export to LightPhotoLibrary", the darkroom's
 * sync state and "set as cover"); photos already on the phone stay and open as they are.
 * See docs/design/lpl-addon.md for the boundary; P9a-2 replaces this object by an AIDL client of the add-on.
 */
object LplBridge : LplHost {
    private val _on = MutableStateFlow(false)
    override val enabled: StateFlow<Boolean> = _on.asStateFlow()

    /** Whether the bridge is on (for code that does not collect). */
    val on: Boolean get() = _on.value

    private var arrivals: Job? = null

    override var onArrived: ((File, String) -> Unit)? = null

    private val agent: LplAgent get() = LplLocal.agent

    /**
     * At the app's start: the setting, written once for an install from before P8h (on when a server is set up, so an
     * existing setup keeps working; a fresh install is off).
     */
    @Synchronized
    override fun init() {
        val prefs = AppHost.settings.values.value
        val hasServer = runCatching { LplLocal.servers.list().isNotEmpty() }.getOrDefault(false)
        if (prefs.lplBridge == null) runCatching { AppHost.settings.update { it.copy(lplBridge = hasServer) } }
        // brief P9a-2b: while the LightPhotoLibrary app carries LightPhotoLibrary, the bridge in this app stands by
        _on.value = AppHost.settings.values.value.let { !it.lplAddon && it.lplBridgeOn(hasServer) }
        if (_on.value) collectArrivals()
    }

    /** Brief P9a-2b: the add-on took over: nothing of this bridge runs (the setting lpl_bridge stays as it was). */
    @Synchronized
    fun standBy() {
        _on.value = false
        arrivals?.cancel(); arrivals = null
        LplLocal.bridgeOff()
    }

    @Synchronized
    override fun setOn(on: Boolean) {
        AppHost.settings.update { it.copy(lplBridge = on) }
        _on.value = on
        if (on) { collectArrivals(); AppHost.foreground() } else { arrivals?.cancel(); arrivals = null; LplLocal.bridgeOff() }
    }

    private fun collectArrivals() {
        if (arrivals?.isActive == true) return
        arrivals = AppEngine.scope.launch {
            agent.arrivals.collect { (o, id) -> onArrived?.invoke(LplLocal.work.folder(o, id), o.key) }
        }
    }

    // ------------------------------------------------------------------ the lighttable (brief P8h items 1 and 2)

    override val status: StateFlow<LplStatus> by lazy {
        val a = agent
        merge(a.photos, a.lastError, a.retrying, AppHost.online, a.settings.autoSync, a.batches, a.progress, a.steps, _on)
            .map { compute() }
            .stateIn(AppEngine.scope, SharingStarted.Eagerly, LplStatus())
    }

    private fun compute(): LplStatus {
        if (!on) return LplStatus()
        val a = agent
        val photos = a.photos.value
        val downloads = a.progress.value
        val incoming = incoming(a.batches.value, downloads, photos)
        val outgoing = outgoing(a.steps.value, photos)
        val errors = a.lastError.value
        val autoSync = a.settings.autoSync.value
        val line = LplLocal.servers.list().firstOrNull()?.let { srv ->
            val mine = photos.filter { it.server == srv.origin }
            val waiting = mine.count { a.isDirty(it) || it.status == PhotoStatus.DIRTY || it.previewPending }
            val conn = LinkWords.connection(errors[srv.origin], srv.origin in errors, a.retrying.value[srv.origin], AppHost.online.value,
                workWaiting = waiting > 0 || a.queuedExports() > 0 || mine.any { it.status == PhotoStatus.DOWNLOADING })
            LplModuleLine(
                SyncWords.serverLine(srv.deviceName, if (srv.keyRevoked) LinkWords.KEY_REVOKED else conn, waiting, autoSync),
                if (srv.keyRevoked) LplLineAction.ENTER_PASSWORD else LplLineAction.SYNC_NOW,
                srv.keyRevoked || mine.isNotEmpty(),
                // brief P8g item 2: the status dot
                when {
                    srv.keyRevoked || errors[srv.origin] != null -> LplState.PROBLEM
                    waiting > 0 -> LplState.WAITING
                    else -> LplState.OK
                },
            )
        }
        return LplStatus(
            line = line, incoming = incoming, outgoing = outgoing,
            notSynced = photos.count { a.isDirty(it) || it.status == PhotoStatus.DIRTY },
            waiting = photos.filter { a.isDirty(it) }.map { LplLocal.work.raw(it).path }.toSet(),
            arriving = arrivingTiles(incoming, downloads, photos),
        )
    }

    /** when each download was first seen, and its bytes then (for the estimate of the time left) */
    private val firstSeen = java.util.concurrent.ConcurrentHashMap<Pair<ServerOrigin, Long>, Pair<Long, Long>>()

    /** Brief P8h item 1: the incoming part from the batches of every server; null when no batch is running or just stopped. */
    fun incoming(batches: Map<ServerOrigin, BatchView>, progress: Map<Pair<ServerOrigin, Long>, Progress>,
                 records: List<PhotoRecord>, now: Long = System.currentTimeMillis()): LplIncoming? {
        firstSeen.keys.retainAll(progress.keys)
        for ((k, p) in progress) firstSeen.putIfAbsent(k, now to p.done)
        val views = batches.values.filter { it.running || it.stopped }
        if (views.isEmpty()) return null
        val total = views.sumOf { it.total }
        val processed = views.sumOf { it.processed }
        val done = views.sumOf { it.onPhone }
        val running = views.any { it.running }
        // the file being copied now: the first download in progress
        val cur = progress.entries.firstOrNull()
        val name = cur?.let { (k, _) -> records.firstOrNull { it.server == k.first && it.id == k.second }?.filename }
        val eta = cur?.let { (k, p) ->
            val (t0, b0) = firstSeen[k] ?: return@let null
            val secs = (now - t0) / 1000.0
            val rate = (p.done - b0) / secs
            if (p.total <= 0 || secs < ETA_AFTER_S || rate <= 0) null else ((p.total - p.done) / rate).toLong()
        }
        return LplIncoming(done = done, total = total, fraction = if (total > 0) processed.toFloat() / total else 0f, running = running,
            file = name, bytesDone = cur?.value?.done ?: 0L, bytesTotal = cur?.value?.total ?: 0L, etaSeconds = eta,
            stoppedLine = views.firstNotNullOfOrNull { it.stoppedLine })
    }

    /** Brief P8h item 1: the edits being sent now, with their step. */
    fun outgoing(steps: Map<Pair<ServerOrigin, Long>, Step>, records: List<PhotoRecord>): List<LplOutgoing> =
        steps.entries.filter { it.value.step != Step.DOWNLOADING }.mapNotNull { (k, s) ->
            val r = records.firstOrNull { it.server == k.first && it.id == k.second } ?: return@mapNotNull null
            // the step words are LPL's own (R16): "sending edit", "rendering preview", "sending preview", "exporting"
            LplOutgoing(r.filename, s.step, s.progress?.toFloat())
        }

    /** Brief P8h item 2: tiles for the photos being copied now, and one for those still waiting in the batch. */
    fun arrivingTiles(incoming: LplIncoming?, progress: Map<Pair<ServerOrigin, Long>, Progress>,
                      records: List<PhotoRecord>): List<ArrivingTile> {
        if (incoming == null || !incoming.running) return emptyList()
        val now = progress.mapNotNull { (k, p) ->
            records.firstOrNull { it.server == k.first && it.id == k.second && it.status == PhotoStatus.DOWNLOADING }?.let {
                ArrivingTile(it.filename, if (p.total > 0) (p.done.toFloat() / p.total).coerceIn(0f, 1f) else null)
            }
        }
        val waiting = (incoming.total - incoming.done - now.size).coerceAtLeast(0)
        return now + if (waiting > 0) listOf(ArrivingTile("$waiting more", null)) else emptyList()
    }

    override fun isLpl(item: SeriesItem): Boolean = LplLocal.lplPhotoOf(item) != null

    override fun syncNow(items: List<SeriesItem>) {
        val photos = items.mapNotNull { LplLocal.lplPhotoOf(it) }.distinct()
        if (photos.isEmpty()) return
        for ((o, id) in photos) agent.clearNote(o, id)
        AppEngine.scope.launch {
            for ((o, id) in photos) runCatching { agent.sync(o, id) }
            if (agent.pending().isNotEmpty()) SyncJob.schedule(AppHost.app)
        }
    }

    override fun syncAll() {
        AppEngine.scope.launch { if (!agent.syncPending()) SyncJob.schedule(AppHost.app) }
    }

    // brief P8j item 3: running, waiting and kept jobs; each kept on disk as stopped (never run again, also after an update)
    override fun stopIncoming() { agent.stopBatches(); LplLocal.stopKeptJobs() }

    override fun dismissIncoming() { agent.dismissBatches() }

    override suspend fun remove(item: SeriesItem, evenUnsynced: Boolean): LplRemove? {
        val (o, id) = LplLocal.lplPhotoOf(item) ?: return null
        return when (runCatching { agent.remove(o, id, evenUnsynced) }.getOrNull()) {
            LplAgent.RemoveResult.Removed -> { LplLocal.removedHere(o, id); LplRemove.REMOVED }
            LplAgent.RemoveResult.Unsynced -> LplRemove.UNSYNCED
            LplAgent.RemoveResult.OpenInDarkroom -> LplRemove.OPEN_IN_DARKROOM
            null -> LplRemove.FAILED
        }
    }

    override fun edited(item: SeriesItem) {
        LplLocal.lplPhotoOf(item)?.let { (o, id) -> LplLocal.syncLater(o, id) }
    }

    override fun photoRoots(): List<Pair<File, String>> =
        LplLocal.work.root.listFiles().orEmpty().filter { it.isDirectory }.map { it to it.name }

    override fun photosOnPhone(): List<SeriesItem> =
        agent.photos.value.filter { LplLocal.work.hasRaw(it) }.map { LplLocal.itemFor(it.server, it.id) }

    // ------------------------------------------------------------------ settings

    override fun servers(): List<ServerLine> {
        val photos = agent.photos.value
        return LplLocal.servers.list().map { srv ->
            ServerLine(srv.origin.url, srv.origin.url.substringAfter("://"),
                "this device: ${srv.deviceName}" + (if (srv.keyRevoked) " · ${LinkWords.KEY_REVOKED}" else "") +
                    " · ${photos.count { it.server == srv.origin }} photos on this phone")
        }
    }

    override fun hasServer(): Boolean = runCatching { LplLocal.servers.list().isNotEmpty() }.getOrDefault(false)

    override val autoSync: StateFlow<Boolean> get() = agent.settings.autoSync

    /** Brief P2i: switched on again, what waited is sent now and the background job takes over the rest. */
    override fun setAutoSync(on: Boolean) {
        agent.settings.setAutoSync(on)
        if (on) AppEngine.scope.launch {
            if (agent.pending().isNotEmpty() && agent.syncPendingAutomatically() == false) SyncJob.schedule(AppHost.app)
        }
    }

    // ------------------------------------------------------------------ the darkroom

    /** Brief P3f, P9a: with the bridge off a photo's versions show as local ones and "set as cover" is not offered. */
    override val versions: VersionHost = object : VersionHost {
        override fun canMake(item: SeriesItem) = LplLocal.Versions.canMake(item)
        override fun syncOf(item: SeriesItem, n: Int) = if (!on) VersionSync.LOCAL else LplLocal.Versions.syncOf(item, n)
        override fun made(item: SeriesItem, n: Int) = LplLocal.Versions.made(item, n)
        override suspend fun delete(item: SeriesItem, n: Int) = LplLocal.Versions.delete(item, n)
        override fun cover(item: SeriesItem) = if (!on) 0 else LplLocal.Versions.cover(item)
        override fun canSetCover(item: SeriesItem) = on && LplLocal.Versions.canSetCover(item)
        override suspend fun setCover(item: SeriesItem, n: Int) =
            if (!on) "the LightPhotoLibrary bridge is off (settings › add-ons)" else LplLocal.Versions.setCover(item, n)
    }

    override val source: PhotoSource get() = LplLocal.Source

    override val luts: LutHost = object : LutHost {
        override val folder get() = agent.luts.folder
        override fun pickFromPhone(subfolder: String) { AppHost.pickLuts?.invoke(subfolder) }
        override fun onServer(path: String) = on && agent.luts.onServer(path) != null
        override suspend fun fetch(path: String) = if (!on) "the LightPhotoLibrary bridge is off (settings › add-ons)" else agent.luts.fetch(path)
    }

    override fun attachDarkroom(c: DarkroomController) = LplLocal.attachDarkroom(c)

    override fun photoFolder(item: SeriesItem): File? = LplLocal.photoFolder(item)

    override fun writeIfHeld(item: SeriesItem, what: String, write: (File) -> Unit) = LplLocal.writeHeld(item, what, write)

    /** Brief P8b section 5: the open photo's sync state for the file menu. */
    override fun syncText(item: SeriesItem): String? {
        if (!on) return null
        val (o, id) = LplLocal.lplPhotoOf(item) ?: return null
        val r = agent.record(o, id) ?: return "not on this phone"
        return when {
            r.readOnly -> UserText.NEWER_DARKTABLE
            AppHost.controller.state.value.lastEdit == SyncWords.NOT_SYNCED_HERE || agent.isDirty(r) -> "not synced yet"
            r.status == PhotoStatus.SYNCED -> "synced"
            else -> statusLine(r, null)
        }
    }

    override suspend fun syncOne(item: SeriesItem): String {
        val (o, id) = LplLocal.lplPhotoOf(item) ?: return "this photo is not from LightPhotoLibrary"
        val outcome = agent.sync(o, id)
        val r = agent.record(o, id)
        if (outcome == SyncOutcome.WAITING) SyncJob.schedule(AppHost.app)
        return when (outcome) {
            SyncOutcome.SYNCED -> if (r?.previewPending == true) "synced; the preview follows when you leave the photo" else "synced"
            SyncOutcome.WAITING -> "waiting to sync: ${r?.error ?: "not reachable"}"
            SyncOutcome.READ_ONLY -> "edited with a newer darktable: never sent back"
            SyncOutcome.FAILED -> r?.error ?: "not synced"
            SyncOutcome.NOT_HELD -> "not on this phone"
        }
    }

    /**
     * Brief P3k: the photo's sync goes on if the app leaves the screen right after "done": the sync service is started
     * now, while the activity is visible, and counts this hand-over as work until it ends.
     */
    override fun leavingDarkroom(item: SeriesItem?): AutoCloseable {
        val handing = on && agent.autoSync && item?.let { LplLocal.lplPhotoOf(it) } != null
        if (handing) LplLocal.handOverStarted()
        LplLocal.startSyncIfNeeded()
        return AutoCloseable { if (handing) LplLocal.handOverEnded() }
    }

    /** Brief P2e: previews that waited for the engine can be made now; brief P2i: not with automatic syncing off. */
    override suspend fun afterDarkroom() {
        if (on && agent.pending().isNotEmpty()) agent.syncPendingAutomatically()
    }

    override fun foreground() {
        LplLocal.foreground()
        if (on) LplLocal.runKeptJobs()
    }

    /** Brief P3k: started while the activity is still visible (Android 12 and later refuse it from the background). */
    override fun pausing() { LplLocal.startSyncIfNeeded() }

    override fun background() = LplLocal.background()

    // ------------------------------------------------------------------ export (brief P3i, R18)

    override suspend fun sendExport(item: SeriesItem, name: String, file: File, progress: (Float) -> Unit): Delivered {
        // brief P8h item 6: nothing goes to LightPhotoLibrary while its bridge add-on is off
        if (!on) throw IOException("the LightPhotoLibrary bridge is off (settings › add-ons)")
        val (origin, id) = LplLocal.lplPhotoOf(item) ?: throw IOException("this photo is not from LightPhotoLibrary")
        return when (val r = agent.sendExport(origin, id, item.version, name, file, progress)) {
            is LplAgent.ExportOutcome.Sent -> Delivered(r.path)
            LplAgent.ExportOutcome.Queued -> Delivered("waiting for the next sync", queued = true)
        }
    }

    /** LightPhotoLibrary is on offer for a photo of a server whose last heartbeat answer says `exports`; not listed with the bridge off. */
    override fun exportOffer(item: SeriesItem?): LplOffer {
        if (!on) return LplOffer.Hidden
        val (origin, _) = item?.let { LplLocal.lplPhotoOf(it) } ?: return LplOffer.Unavailable("this photo did not come from LightPhotoLibrary")
        if (LplLocal.servers.get(origin) == null) return LplOffer.Unavailable("its server is no longer in the list")
        return when (agent.receivesExports(origin)) {
            true -> LplOffer.Available
            false -> LplOffer.Unavailable("this server cannot receive exports yet: update LightPhotoLibrary")
            null -> LplOffer.Unavailable("the server has not answered yet: try again in a moment")
        }
    }

    override val exportOfferChanges: Flow<Int> get() = merge(agent.capsChanged, _on.map { if (it) 1 else 0 })

    override fun webAddress(item: SeriesItem): String? =
        LplLocal.lplPhotoOf(item)?.let { (o, id) -> "${o.url}/?photo=$id" }

    /**
     * The status in plain words, one line, with the contract's state behind it (brief P2e item 3, P2f item 5):
     * a step that runs (R16) says what happens now.
     */
    internal fun statusLine(r: PhotoRecord, p: Progress?, step: Step? = null, autoSync: Boolean = agent.autoSync): String {
        val dirty = agent.isDirty(r)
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
            PhotoStatus.DOWNLOADING -> if (p != null) LplLocal.progressText("", p.done, p.total).replace("downloading … ", "downloading ")
                                       else "download not complete · continues when you open it"
            PhotoStatus.OPENING, PhotoStatus.READY -> "ready to edit"
            PhotoStatus.EDITING -> "open in the darkroom"
            // brief P2i: with automatic sync off nothing waits: the edit stays here until "sync now"
            PhotoStatus.DIRTY -> if (autoSync) UserText.WAITING else SyncWords.NOT_SYNCED_HERE
            PhotoStatus.SYNCING -> "syncing"
            PhotoStatus.SYNCED -> if (dirty) (if (autoSync) UserText.WAITING else SyncWords.NOT_SYNCED_HERE)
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

    /** brief P8h item 1: an estimate of the time left is shown only after a few seconds of copying */
    private const val ETA_AFTER_S = 3.0
}
