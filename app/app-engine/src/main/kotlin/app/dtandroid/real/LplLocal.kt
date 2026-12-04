// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.lpl.SharedSettings
import app.dtandroid.lpl.SharedPort
import app.dtandroid.lpl.SharedLocal
import app.dtandroid.lpl.sharedLocalsOf
import app.dtandroid.lpl.SharedLayout
import app.dtandroid.lpl.SharedKey
import app.dtandroid.lpl.SharedKind
import kotlinx.serialization.json.JsonObject
import android.app.Application
import app.dtandroid.darkroom.AppSettings
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.FileStyleSettings
import app.dtandroid.darkroom.FileThumbnailStore
import app.dtandroid.darkroom.PhotoSource
import app.dtandroid.darkroom.PhotoSourceException
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.VersionHost
import app.dtandroid.darkroom.VersionSync
import app.dtandroid.darkroom.atVersion
import app.dtandroid.darkroom.ThumbnailStore
import app.dtandroid.darkroom.Timeline
import app.dtandroid.darkroom.RgbaFile
import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.FileLayoutStore
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.lpl.BackgroundSync
import app.dtandroid.lpl.EditorPort
import app.dtandroid.lpl.SyncWork
import java.util.concurrent.atomic.AtomicInteger
import app.dtandroid.lpl.Job
import app.dtandroid.lpl.LplAgent
import app.dtandroid.lpl.LplException
import app.dtandroid.lpl.PhotoRecord
import app.dtandroid.lpl.ServerNotAddedException
import app.dtandroid.lpl.ServerOrigin
import app.dtandroid.lpl.ServerStore
import app.dtandroid.lpl.SyncOutcome
import app.dtandroid.lpl.SyncSettings
import app.dtandroid.lpl.Step as LplStep
import app.dtandroid.lpl.WorkStore
import app.dtandroid.schema.SchemaLoader
import app.dtandroid.schema.layout.BuiltinLayouts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job as CoJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import app.dtandroid.darkroom.ExportTarget
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import app.dtandroid.darkroom.robust.CrashLog
import app.dtandroid.darkroom.robust.MemoryTrim
import java.util.Locale

/**
 * Brief P9a: the LightPhotoLibrary side of what lives as long as the process, moved out of [AppHost]: the agent with
 * its servers and working set, the ports it calls into the darkroom and the engine ([Editor], [SharedItems]), the
 * darkroom's LPL photos ([Versions], [Source]), the heartbeat, the jobs and the sync service's questions. Only the
 * bridge's own files use it ([LplBridge], [SyncService], [SyncJob], the LPL screens); the rest of the app goes through
 * [LplHost]. With the add-on (P9a-2) this moves to the LightPhotoLibrary app, and its calls into the darkroom become the
 * editor callback.
 */
object LplLocal {
    /** Brief P8h item 4: photos removed from this phone by the lighttable's delete in this session: never fetched again unasked. */
    private val removed: MutableSet<Pair<ServerOrigin, Long>> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun removedHere(o: ServerOrigin, id: Long) { removed += o to id }

    /** Brief P9a: the folder of an LPL photo (`<work>/<server key>/<id>/`); null for any other photo. */
    fun photoFolder(item: SeriesItem): File? =
        File(item.rawPath).takeIf { it.path.startsWith(work.root.path + File.separator) }?.parentFile

    /**
     * Brief P2i: write into an LPL photo's folder only while the agent holds the photo ([LplAgent.writeIfHeld]);
     * a photo the agent does not know (its server removed, or the photo removed) gets nothing written.
     */
    fun writeHeld(item: SeriesItem, what: String, write: (File) -> Unit) {
        val p = lplPhotoOf(item)
        if (p == null) { Timeline.mark("lpl: $what of ${item.fileName} not written: the photo is not held"); return }
        agent.writeIfHeld(p.first, p.second, what, write)
    }

    /**
     * Brief P9a: what the bridge follows of the darkroom: the open photo's sync step and last edit, a job's note on the
     * open photo, and the heartbeat while an export to LightPhotoLibrary runs in the background.
     */
    fun attachDarkroom(c: DarkroomController) {
        AppEngine.scope.launch {
            c.exports.job.map { it?.running == true }.distinctUntilChanged().collect { running ->
                if (running && c.exports.job.value?.target == ExportTarget.LPL) exportHeartbeats()
            }
        }
            // brief P2f: the open photo's sync step (R16) and last edit (R15), from the agent
            // brief P2f: what a job from LightPhotoLibrary did with the open photo, said in the darkroom once
            AppEngine.scope.launch {
                var said: String? = null
                agent.notes.collect { notes ->
                    val item = c.state.value.current?.takeIf { c.state.value.info != null } ?: return@collect
                    val (origin, id) = lplPhotoOf(item) ?: return@collect
                    val n = notes[origin to id]
                    if (n != null && n != said) { said = n; c.showMessage(n) }
                }
            }
            AppEngine.scope.launch {
                kotlinx.coroutines.flow.combine(c.state, agent.steps, agent.photos) { st, steps, _ -> st.current to steps }.collect { (item, steps) ->
                    val it0 = item ?: return@collect
                    val (origin, id) = lplPhotoOf(it0) ?: return@collect
                    val r = agent.record(origin, id) ?: return@collect
                    val step = steps[origin to id]
                    val stepText = step?.let { s -> when (s.step) {
                        LplStep.SENDING_EDIT -> "syncing: sending the edit"
                        LplStep.RENDERING_PREVIEW -> "syncing: making the preview"
                        LplStep.SENDING_PREVIEW -> "syncing: sending the preview"
                        LplStep.DOWNLOADING -> "downloading"
                        else -> s.step
                    } }
                    val last = if (agent.isDirty(r) && !r.readOnly) "edited here, not synced yet" else r.lastEdit?.line(thisDevice = servers.installId)
                    val cur = c.state.value
                    if (cur.syncStep != stepText || cur.syncProgress != step?.progress?.toFloat() || cur.lastEdit != last)
                        c.setPhotoNotes(it0.rawPath, stepText, step?.progress?.toFloat(), last)
                }
            }
    }

    val servers: ServerStore by lazy { ServerStore(File(AppHost.app.filesDir, "lpl"), KeystoreSecretBox()) }
    val work: WorkStore by lazy { WorkStore(File(AppHost.app.filesDir, "lpl/work")) }

    val agent: LplAgent by lazy {
        LplAgent(servers, work, Editor, AppHost::versionText,
            // brief P2i: "sync automatically" (default on), kept with the servers
            settings = SyncSettings(File(AppHost.app.filesDir, "lpl/settings.json")),
            trace = { Timeline.mark(it) },
            // brief P3l: sharing styles, presets and layouts (default on), kept with the servers
            sharedSettings = SharedSettings(File(AppHost.app.filesDir, "lpl/shared-settings.json")),
        ).also { it.shared.port = SharedItems }
    }

    /**
     * Brief P3l (R11, PLAN.md 4.5): the phone's shared items. Presets and styles are the engine's (its data.db, through
     * dtb_shared_*); module layouts are the app's own (layouts.json; the built-in ones are not shared). Applying a layout
     * adds or replaces it and never changes which one is active.
     */
    object SharedItems : SharedPort {
        private suspend fun ready() { AppHost.engineReady() ?: throw IllegalStateException("the engine did not start") }

        override suspend fun snapshot(): List<SharedLocal> {
            ready()
            val engine = AppHost.controller.bg("shared items") { e -> sharedLocalsOf(e.sharedSnapshot()) }
            val mine = AppHost.layouts.list().filter { !it.writeProtected }.map { SharedLayout.local(it.name, it.params) }
            return engine + mine
        }

        override suspend fun apply(body: JsonObject): Boolean {
            val key = SharedKey.of(body) ?: return false
            if (key.kind == SharedKind.LAYOUT) {
                val text = SharedLayout.params(body) ?: return false
                // a name of a built-in layout is refused by the store: reported as not usable here
                if (runCatching { AppHost.layouts.write(key.name, text) }.isFailure) return false
                runCatching { AppHost.controller.loadLayout() }
                return true
            }
            ready()
            val usable = AppHost.controller.bg("shared apply") { e -> e.sharedApply(body) }
            if (usable && key.kind == SharedKind.STYLE) runCatching { AppHost.controller.stylesPresets.loadStyles(force = true) }
            return usable
        }

        override suspend fun engineVersion(): String? =
            (AppEngine.status.value as? AppEngine.Status.Ready)?.let { "${it.info.darktableVersion} ${AppEngine.engineId}" }

        override suspend fun delete(key: SharedKey) {
            if (key.kind == SharedKind.LAYOUT) {
                runCatching { AppHost.layouts.delete(key.name) }
                runCatching { AppHost.controller.loadLayout() }
                return
            }
            ready()
            try {
                AppHost.controller.bg("shared delete") { e -> e.sharedDelete(key.kind.json, key.operation, key.opVersion, key.name) }
            } catch (e: EngineException) {
                if (e.error != EngineError.NOT_FOUND) throw e
            }
            if (key.kind == SharedKind.STYLE) runCatching { AppHost.controller.stylesPresets.loadStyles(force = true) }
        }
    }

    /** The darkroom and the engine as the agent needs them (PLAN.md 4.1, brief P2e item 5). */
    object Editor : EditorPort {
        override suspend fun xmpReadOnly(xmp: File): Boolean {
            if (!xmp.isFile || AppHost.engineReady() == null) return false
            return try { !AppEngine.engine.xmpCheck(xmp.path).ok } catch (e: EngineException) { false }
        }

        override suspend fun writeIfOpen(raw: File, xmp: File) = AppHost.controller.saveIfOpen(raw.path)

        override suspend fun reloadIfOpen(raw: File, xmp: File) = AppHost.controller.reloadMetadataIfOpen(raw.path, xmp.path)

        /**
         * The preview LightPhotoLibrary shows: 1920 px on the longer side, JPEG quality 90.
         *
         * Brief P2f: rendered as background work through the bridge's full pipe (render_region over the whole
         * image at the preview's scale), which is darktable's export pipe type (engine/src/render.c), and
         * encoded here. Unlike dtb_export it can be cancelled between modules: when the user opens a photo
         * or changes something, this render stops and is started again when the darkroom is quiet
         * ([DarkroomController.bg]). Before P2f it was dtb_export under the darkroom's lock, which nothing
         * could interrupt, so a photo opened right after "done" waited for it with a black frame.
         * Difference: the output profile is the edit's own (colorout; sRGB unless the user changed it), where
         * the export forced sRGB; the emulator test f2 measures the two against each other.
         */
        override suspend fun renderPreview(raw: File, xmp: File, out: File): Boolean {
            if (AppHost.engineReady(10_000) == null) return false
            val tmp = File(out.parentFile, "preview-tmp.jpg")
            tmp.delete()
            return try {
                val img = AppHost.controller.withPhotoSession(raw.path, xmp.path) { e -> AppHost.previewPicture(e) } ?: return false
                PreviewJpeg.write(img, tmp, AppHost.PREVIEW_QUALITY)
                tmp.isFile && tmp.length() > 0 && tmp.renameTo(out)
            } catch (e: EngineException) {
                false
            } catch (e: java.io.IOException) {
                false
            } finally {
                tmp.delete()
            }
        }

        override fun isOpen(raw: File) = AppHost.controller.openRawPath() == raw.path
        override fun darkroomOpen() = AppHost.controller.openRawPath() != null
        override fun openVersion(raw: File): Int =
            AppHost.controller.state.value.takeIf { it.info != null }?.current?.takeIf { it.rawPath == raw.path }?.version ?: 0
    }

    /** Brief P3f: versions of the open photo: files for every photo, LightPhotoLibrary's sync state and calls for its photos. */
    object Versions : VersionHost {
        override fun canMake(item: SeriesItem): Boolean = lplPhotoOf(item)?.let { (o, id) -> agent.canMakeVersion(o, id) } ?: true

        override fun syncOf(item: SeriesItem, n: Int): VersionSync {
            val (o, id) = lplPhotoOf(item) ?: return VersionSync.LOCAL
            if (n > 0 && !agent.versionsSynced(o, id)) return VersionSync.LOCAL
            return if (agent.isVersionDirty(o, id, n)) VersionSync.WAITING else VersionSync.SYNCED
        }

        override fun made(item: SeriesItem, n: Int) {
            val (o, id) = lplPhotoOf(item) ?: return
            agent.versionMade(o, id, n)
            syncLater(o, id)
        }

        override suspend fun delete(item: SeriesItem, n: Int): Boolean? {
            val (o, id) = lplPhotoOf(item) ?: return null
            return agent.deleteVersion(o, id, n).also { if (it) syncLater(o, id) }
        }

        override fun cover(item: SeriesItem): Int = lplPhotoOf(item)?.let { (o, id) -> agent.record(o, id)?.cover } ?: 0

        override fun canSetCover(item: SeriesItem): Boolean = lplPhotoOf(item)?.let { (o, id) -> agent.versionsSynced(o, id) } == true

        override suspend fun setCover(item: SeriesItem, n: Int): String? {
            val (o, id) = lplPhotoOf(item) ?: return "this photo is not in LightPhotoLibrary"
            return agent.setCover(o, id, n)
        }
    }

    /** The LPL photo a darkroom item stands for: its folder is `<work>/<server key>/<id>/`. */
    fun lplPhotoOf(item: SeriesItem): Pair<ServerOrigin, Long>? {
        val dir = File(item.rawPath).parentFile ?: return null
        val serverDir = dir.parentFile ?: return null
        if (serverDir.parentFile?.path != work.root.path) return null
        val id = dir.name.toLongOrNull() ?: return null
        val origin = servers.list().firstOrNull { it.origin.key == serverDir.name }?.origin
            ?: agent.photos.value.firstOrNull { it.server.key == serverDir.name }?.server ?: return null
        return origin to id
    }

    /** The darkroom item for an LPL photo; a photo not on the phone yet gets a path that does not exist. */
    fun itemFor(origin: ServerOrigin, id: Long, name: String? = null, version: Int? = null): SeriesItem {
        val base = itemOf(origin, id, name)
        // brief P3f: a version asked for (the hand-off link's `version`, or the cover) when its file is there; else the photo's own edit
        val n = version ?: return base
        if (n <= 0) return base
        val v = base.atVersion(n)
        return if (File(base.rawPath).name == NOT_HERE || File(v.xmpPath).isFile) v else base
    }

    private fun itemOf(origin: ServerOrigin, id: Long, name: String? = null): SeriesItem {
        val r = agent.record(origin, id)
        val folder = work.folder(origin, id)
        return if (r != null && work.hasRaw(r)) SeriesItem(r.filename, work.raw(r).path, work.xmp(r).path)
        else SeriesItem(r?.filename ?: name ?: agent.knownName(origin, id) ?: "photo $id", File(folder, NOT_HERE).path, File(folder, "$NOT_HERE.xmp").path)
    }

    private const val NOT_HERE = ".not-downloaded"

    /** Photos not on the phone are fetched when the darkroom opens them; the next one ahead of time (brief P2e item 4). */
    object Source : PhotoSource {
        override suspend fun prepare(item: SeriesItem, progress: (String, Float?) -> Unit): SeriesItem {
            val (origin, id) = lplPhotoOf(item) ?: throw PhotoSourceException("this photo is not on the phone")
            // brief P8h: a photo deleted here is not downloaded again behind the user's back (a stale filmstrip); with the
            // bridge off nothing goes to the network: a photo on the phone opens as it is
            val here = agent.record(origin, id)?.let { work.hasRaw(it) } == true
            if (!here && (origin to id) in removed) throw PhotoSourceException("${item.fileName} was removed from this phone")
            if (!LplBridge.on) {
                if (here) return itemFor(origin, id)
                throw PhotoSourceException("${item.fileName} is not on the phone, and the LightPhotoLibrary bridge is off (settings › add-ons)")
            }
            val watcher = AppEngine.scope.launch {
                agent.progress.collect { m ->
                    m[origin to id]?.let { p -> progress(progressText(item.fileName, p.done, p.total), if (p.total > 0) p.done.toFloat() / p.total else null) }
                }
            }
            try {
                agent.take(origin, id)
            } catch (e: LplException) {
                throw PhotoSourceException("${item.fileName}: ${e.userText}")
            } catch (e: ServerNotAddedException) {
                throw PhotoSourceException("this server is not in the app's list")
            } finally {
                watcher.cancel()
            }
            return itemFor(origin, id)
        }

        override fun opened(item: SeriesItem, next: SeriesItem?) {
            val (origin, id) = lplPhotoOf(item) ?: return
            agent.opened(origin, id)
            val n = next?.let { lplPhotoOf(it) } ?: return
            // brief P2i: with automatic syncing off nothing is downloaded that the user did not ask for
            if (!File(next.rawPath).isFile && agent.fetchAhead && LplBridge.on && n !in removed) AppEngine.scope.launch { runCatching { agent.take(n.first, n.second, refresh = false) } }
        }

        override fun left(item: SeriesItem) {
            val (origin, id) = lplPhotoOf(item) ?: return
            agent.left(origin, id)
            syncLater(origin, id)
        }
    }

    fun progressText(name: String, done: Long, total: Long): String =
        if (total > 0) String.format(Locale.ROOT, "downloading %s… %d %%", name, (done * 100 / total).toInt())
        else String.format(Locale.ROOT, "downloading %s… %.1f MB", name, done / 1e6)

    /**
     * Sync in the background of the process; the darkroom never waits for the network (brief P2e). Brief P2i:
     * only with automatic syncing on; off, the edit stays on the phone until "sync now".
     */
    fun syncLater(origin: ServerOrigin, id: Long) {
        if (!LplBridge.on) return
        AppEngine.scope.launch {
            val o = agent.syncAfterDone(origin, id) ?: return@launch
            if (o == SyncOutcome.WAITING) SyncJob.schedule(AppHost.app)
            else if (agent.pending().isNotEmpty()) SyncJob.schedule(AppHost.app)
        }
    }

    // ------------------------------------------------------------------ heartbeat and jobs (foreground only)

    /** An `edit` or `open` job: the screen opens the photos and answers whether that worked. */
    class OpenRequest(val origin: ServerOrigin, val ids: List<Long>, val edit: Boolean, val done: CompletableDeferred<Boolean>)

    private val _openRequests = MutableSharedFlow<OpenRequest>(extraBufferCapacity = 8)
    val openRequests: SharedFlow<OpenRequest> = _openRequests.asSharedFlow()

    private var loop: CoJob? = null
    @Volatile private var sharedPoll: CoJob? = null
    private val jobLock = Mutex()

    /**
     * The app came to the foreground: heartbeat every 2 s (PLAN.md 4.1) and carry out the jobs LPL hands
     * to this device. Nothing of this runs in the background.
     */
    @Synchronized
    fun foreground() {
        if (loop?.isActive == true) return
        // brief P8h item 6: with the bridge off nothing of this runs (no heartbeat, no network)
        if (!LplBridge.on) return
        loop = AppEngine.scope.launch {
            // edits that waited while the app was away are sent now (the app is in front: no battery concern)
            // brief P2i: not with automatic syncing off
            // brief P3k: this work, the queued exports and the jobs below run in the process's scope, not as children
            // of this loop: leaving the foreground cancels the loop, and must not cancel a sync or a batch half-way
            // (the sync service carries them on with the app in the background)
            AppEngine.scope.launch { if (agent.pending().isNotEmpty()) agent.syncPendingAutomatically() }
            var beats = 0
            while (isActive) {
                if (servers.list().isNotEmpty()) {
                    val jobs = agent.heartbeat()
                    // brief P3i: exports that waited for their server go out as soon as it answers (looked at every ~10 s)
                    if (beats++ % EXPORT_QUEUE_BEATS == 0 && agent.queuedExports() > 0) AppEngine.scope.launch { agent.sendQueuedExports() }
                    // brief P3l: shared styles, presets and layouts: asked at most once a minute while the app is open
                    // (each pass also sends this phone's own changes, unless automatic sync is off)
                    if (sharedPoll?.isActive != true) sharedPoll = AppEngine.scope.launch {
                        runCatching { agent.shared.pollIfDue() }
                        // brief P6b: the LUT folder, on the same rhythm
                        runCatching { agent.luts.pollIfDue() }
                    }
                    // in the order LPL gave them, one after the other
                    if (jobs.isNotEmpty()) AppEngine.scope.launch { jobLock.withLock { for ((origin, job) in jobs) runJob(origin, job) } }
                    // brief P3k: a job kept by a background heartbeat (the sync service's, or the last one) that raced
                    // with the app coming back is run now, not only at the next start of the activity
                    if (keptJobs.isFile) runKeptJobs()
                }
                delay(HEARTBEAT_MS)
            }
        }
    }

    /**
     * Brief P3i: while an export to LightPhotoLibrary runs with the app in the background, the heartbeat goes on (every
     * 2 s, as in the foreground) so LPL shows the step "exporting". Jobs it hands out are dealt with as at the last
     * heartbeat of [background]. Ends with the export, or when the app is in the foreground again (its own loop).
     */
    private var exportBeat: CoJob? = null

    @Synchronized
    private fun exportHeartbeats() {
        if (exportBeat?.isActive == true) return
        exportBeat = AppEngine.scope.launch {
            while (isActive && AppHost.controller.exports.job.value?.running == true) {
                if (loop?.isActive != true && LplBridge.on && servers.list().isNotEmpty()) heartbeatAndKeep()
                delay(HEARTBEAT_MS)
            }
        }
    }

    /**
     * One heartbeat of the background kind: sync and release jobs are done now, edit and open are kept for the screen
     * (on disk, run when the app is in the foreground again). Brief P3k: a sync or release of the photo open in the
     * darkroom is kept too: it is never synced behind the user's back.
     */
    private suspend fun heartbeatAndKeep() {
        val (now, kept) = BackgroundSync.splitJobs(agent.heartbeat(), AppHost.controller.openRawPath() != null) { o, id -> isOpenInDarkroom(o, id) }
        for ((origin, job) in kept) keepJob(origin, job)
        if (now.isNotEmpty()) AppEngine.scope.launch { jobLock.withLock { for ((origin, job) in now) runJob(origin, job) } }
    }

    private fun isOpenInDarkroom(o: ServerOrigin, id: Long): Boolean {
        val open = AppHost.controller.openRawPath() ?: return false
        return agent.record(o, id)?.let { work.raw(it).path == open } == true
    }

    // ------------------------------------------------------------------ brief P3k: the sync service

    /**
     * Work in flight the service must wait for: "done" handing its photo to the sync (the darkroom is closing it), or a
     * batch job being carried out (from its start to its `/done`).
     */
    private val handingOver = AtomicInteger(0)

    fun handOverStarted() { handingOver.incrementAndGet() }
    fun handOverEnded() { handingOver.decrementAndGet() }

    /** What LPL work there is now, for [BackgroundSync] (the service adds its own sync pass and counters). */
    fun syncWork(): SyncWork {
        // brief P8h item 6: with the bridge off the sync service has nothing to wait for and stops
        if (!LplBridge.on) return SyncWork(autoSync = false, editsClosed = 0)
        val pending = agent.pending()
        val open = AppHost.controller.openRawPath()
        val openCount = if (open == null) 0 else pending.count { work.raw(it).path == open }
        return SyncWork(
            autoSync = agent.autoSync,
            editsClosed = pending.size - openCount,
            editsOpen = openCount,
            exports = agent.queuedExports(),
            downloading = agent.transfers.copying(),
            inFlight = handingOver.get() > 0 || agent.steps.value.isNotEmpty(),
            sharedUpdate = runCatching { agent.shared.hasJob() }.getOrDefault(false),
        )
    }

    /** The photos waiting to be sent that are not open in the darkroom (the notification's "n of N"). */
    fun waitingClosed(): List<Pair<ServerOrigin, Long>> {
        val open = AppHost.controller.openRawPath()
        return agent.pending().filter { open == null || work.raw(it).path != open }.map { it.server to it.id }
    }

    /** Whether a server with waiting work did not answer its last call. */
    fun waitingServerUnreachable(): Boolean {
        val errors = agent.lastError.value
        val origins = agent.pending().map { it.server }.toSet() + if (agent.queuedExports() > 0) servers.list().map { it.origin } else emptyList()
        return origins.any { errors[it] != null }
    }

    /**
     * Start the sync service when there is LPL work in flight. Called while the activity is still visible (its
     * `onPause`, "done", a batch starting): Android 12 and later refuse a foreground service started from the
     * background. True when it was asked to start.
     */
    fun startSyncIfNeeded(): Boolean {
        if (!LplBridge.on || servers.list().isEmpty()) return false
        val w = syncWork()
        if (!BackgroundSync.shouldStart(w)) return false
        return SyncService.start(AppHost.app)
    }

    /** One heartbeat from the sync service, unless the foreground loop or the export's heartbeat already beats. */
    suspend fun serviceHeartbeat() {
        if (loop?.isActive == true || exportBeat?.isActive == true || !LplBridge.on || servers.list().isEmpty()) return
        heartbeatAndKeep()
    }

    /** Whether the app is in the foreground (its own heartbeat loop runs). */
    val inForeground: Boolean get() = loop?.isActive == true

    /** The app left the foreground: stop the heartbeat, send a last one, leave pending syncs to the background job. */
    @Synchronized
    fun background() {
        loop?.cancel()
        loop = null
        if (!LplBridge.on) return
        AppEngine.scope.launch {
            if (servers.list().isNotEmpty()) {
                // LPL hands a job out once. Jobs that come with this last heartbeat: sync and release are
                // done now; edit and open need the screen and are kept (on disk) until the app is open again
                heartbeatAndKeep()
            }
            // a photo left open in the darkroom has its edit written by the activity; if the process ends
            // before the user comes back, the job sends it
            // brief P3i: exports that wait for their server go out with the next sync
            // brief P6j: and an update of shared styles, presets and layouts that is not finished
            if (agent.pending().isNotEmpty() || AppHost.controller.openRawPath() != null || agent.queuedExports() > 0 || agent.shared.hasJob()) SyncJob.schedule(AppHost.app)
            // brief P3l: changes to styles, presets and layouts made in this session go out now
            runCatching { agent.shared.passAll() }
            // brief P6b: LUT files added or changed on this phone
            runCatching { agent.luts.passAll() }
        }
    }

    /**
     * Brief P8h item 6: the bridge was switched off: the heartbeat and the export's heartbeat stop, the background job is
     * cancelled (the sync service ends at its next pass: [serviceHeartbeat] and [syncWork] give it nothing to do).
     */
    @Synchronized
    fun bridgeOff() {
        loop?.cancel(); loop = null
        exportBeat?.cancel(); exportBeat = null
        sharedPoll?.cancel(); sharedPoll = null
        SyncJob.cancelAll(AppHost.app)
    }

    private val keptJobs get() = File(AppHost.app.filesDir, "lpl/kept-jobs.txt")

    @Synchronized
    private fun keepJob(origin: ServerOrigin, job: Job) {
        keptJobs.parentFile?.mkdirs()
        keptJobs.appendText("${origin.url} ${job.id} ${job.kind} ${if (job.all) "all" else job.ids.joinToString(",")} ${if (job.open) "open" else "closed"}\n")
    }

    /** Jobs kept from the last heartbeat before the app left the foreground. */
    @Synchronized
    private fun takeKeptJobs(): List<Pair<ServerOrigin, Job>> {
        val f = keptJobs
        if (!f.isFile) return emptyList()
        val out = f.readLines().mapNotNull { l ->
            val p = l.split(' ')
            if (p.size != 4 && p.size != 5) return@mapNotNull null
            val o = ServerOrigin.parseExact(p[0]) ?: return@mapNotNull null
            val id = p[1].toLongOrNull() ?: return@mapNotNull null
            val all = p[3] == "all"
            o to Job(id, p[2], if (all) emptyList() else p[3].split(',').mapNotNull { it.toLongOrNull() }, all, open = p.getOrNull(4) != "closed")
        }
        f.delete()
        return out
    }

    const val HEARTBEAT_MS = 2_000L
    private const val EXPORT_QUEUE_BEATS = 5

    private suspend fun runJob(origin: ServerOrigin, job: Job) {
        // R13: a job handed out again (never reported done) that already ran here is reported, not run twice
        // brief P8j item 3: one stopped (here or by LPL; also before the app was updated) is reported stopped, not run
        agent.endedBefore(origin, job)?.let { st ->
            if (st == app.dtandroid.lpl.TransferState.STOPPED) agent.reportStopped(origin, job) else agent.jobDone(origin, job, st == app.dtandroid.lpl.TransferState.DONE)
            return
        }
        val ok = when (job.kind) {
            "sync", "release" -> agent.runSyncOrRelease(origin, job)
            "edit" -> if (agent.runsAsBatch(origin, job)) {
                // brief P2k: copy first (progress, Stop), then open; the job is reported when the copying ends
                // brief P3k: the batch goes on with the app in the background (the sync service keeps the process);
                // the job is entered first (receive is idempotent) so the service sees the download from its first pass
                agent.transfers.receive(origin, job.id, agent.jobIds(origin, job).distinct())
                handOverStarted()
                val r = try {
                    SyncService.start(AppHost.app)
                    agent.runEditJob(origin, job)
                } finally {
                    handOverEnded()
                }
                if (job.open && r.toOpen.isNotEmpty()) {
                    // not awaited: the job is reported already, and the next job must not wait for the user's editing
                    _openRequests.tryEmit(OpenRequest(origin, r.toOpen, true, CompletableDeferred()))
                }
                return
            } else openOrEdit(origin, job)
            "open" -> openOrEdit(origin, job)
            else -> false
        }
        agent.jobDone(origin, job, ok)
    }

    private suspend fun openOrEdit(origin: ServerOrigin, job: Job): Boolean {
        val ids = agent.jobIds(origin, job)
        if (ids.isEmpty()) return true
        val r = OpenRequest(origin, ids, job.kind == "edit", CompletableDeferred())
        return if (_openRequests.tryEmit(r)) withTimeoutOrNull(30 * 60_000L) { r.done.await() } ?: false else false
    }

    /**
     * Brief P8j item 3: the edit jobs kept on disk for the screen are stopped too (the module's "stop all"): each is
     * kept on disk as stopped, so it is reported stopped (never run) when it is run or handed out again.
     */
    @Synchronized
    fun stopKeptJobs() {
        val f = keptJobs
        if (f.isFile) f.readLines().forEach { l ->
            val p = l.split(' ')
            if (p.size >= 3 && p[2] == "edit") ServerOrigin.parseExact(p[0])?.let { o -> p[1].toLongOrNull()?.let { agent.markStopped(o, it) } }
        }
    }

    /** Run jobs kept from the last heartbeat (called when the app is in the foreground again). */
    fun runKeptJobs() {
        AppEngine.scope.launch {
            val kept = takeKeptJobs()
            if (kept.isNotEmpty()) jobLock.withLock { for ((origin, job) in kept) runJob(origin, job) }
        }
    }

    fun records(origin: ServerOrigin): List<PhotoRecord> = agent.photos.value.filter { it.server == origin }
}
