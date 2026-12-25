// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.engine.RawAccess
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
import java.util.concurrent.atomic.AtomicInteger
import app.dtandroid.schema.Dt10n
import app.dtandroid.schema.SchemaLoader
import app.dtandroid.schema.UiSchema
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
 * What lives as long as the process (brief P2e): the darkroom (moved here from the view model, so the
 * background sync and the darkroom share one engine session). The activity shows it; the background job uses it too.
 * Brief P9a: the LightPhotoLibrary agent with its servers, working set, heartbeat and jobs moved to [LplLocal]; this
 * object reaches it only through [Lpl.host].
 */
object AppHost {
    lateinit var app: Application
        private set

    @Synchronized
    fun init(a: Application) {
        if (this::app.isInitialized) return
        app = a
        // installed over the old interface preview (same id until P2e): its sample series is of no use here
        runCatching { File(a.filesDir, "preview-series").takeIf { it.isDirectory }?.deleteRecursively() }
        // brief P8h item 6: the LightPhotoLibrary bridge add-on (on for installs that had a server set up)
        // brief P9a: a photo that arrives is indexed at once (and noted when the collection does not show it)
        Lpl.host.onArrived = LplArrivals::arrived
        // network folders: a placeholder photo is downloaded before the engine reads it
        RawAccess.prepare = { p: String -> NetFolders.prepare(p) }
        runCatching { Lpl.host.init() }
        // owner, 13 Dec 2026: the LUT 3D root folder chosen in settings › LUT files (default: the app's own)
        runCatching { AppLutFolder.start() }
    }

    /** brief P4a: the local crash log (Settings › About › crash log); nothing in it is sent anywhere */
    val crashLog: CrashLog by lazy {
        val v = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
        CrashLog(File(app.filesDir, "logs/crash-log.jsonl"), v)
    }

    /** brief P3i: set by the activity: asks for the notification permission once */
    @Volatile var askNotifications: (() -> Unit)? = null

    /** Brief P6b: Android's file picker for LUT files, set by the activity; the subfolder of the LUT folder to fill. */
    @Volatile var pickLuts: ((String) -> Unit)? = null

    /** owner, 13 Dec 2026: the folder picker for the LUT 3D root folder, and Android's "all files access" page, set by the activity */
    @Volatile var pickLutFolder: (() -> Unit)? = null
    @Volatile var askAllFiles: (() -> Unit)? = null

    private var schemaValue: UiSchema? = null

    /**
     * The control schema in the language in use (brief P9m: darktable's own text is applied when it is built). A change of
     * language ([useLanguage]) builds it again and hands it to the darkroom.
     */
    @get:Synchronized val schema: UiSchema
        get() = schemaValue ?: SchemaLoader.fromResources().also { schemaValue = it }

    /** brief P9m: darktable's text in [code] ("en", "it"): the table, the schema and the darkroom's copy of it. */
    @Synchronized
    fun useLanguage(code: String) {
        if (code == Dt10n.language && schemaValue != null) return
        Dt10n.use(code)
        schemaValue = null
        if (controllerMade) controller.schema = schema
    }
    private val builtins by lazy { BuiltinLayouts.fromResources() }
    internal val layouts by lazy {
        FileLayoutStore(
            File(app.filesDir, "layouts/layouts.json"),
            { wf -> builtins.presets(wf).map { it.name to it.params } },
            builtins.defaultWorkflow, builtins.fallbackLayout,
        )
    }

    /** P2b's thumbnails for the file-picker photos; LPL photos keep theirs in their own folder (file names repeat across a library). */
    val localThumbs by lazy { FileThumbnailStore(File(app.filesDir, "thumbs")) }

    private fun lplDir(item: SeriesItem): File? = Lpl.host.photoFolder(item)

    /** Thumbnails (and, brief P2f, the last picture) of both kinds of photos. */
    val thumbs: ThumbnailStore by lazy {
        object : ThumbnailStore {
            override fun load(item: SeriesItem): RenderedImage? = lplDir(item)?.let { d -> FolderThumb.load(File(d, "thumb.rgba")) } ?: localThumbs.load(item)
            override fun store(item: SeriesItem, image: RenderedImage) {
                if (lplDir(item) == null) { localThumbs.store(item, image); return }
                // brief P2i: only while the photo is held; a removal (a `release` job) wins over a late thumbnail
                Lpl.host.writeIfHeld(item, "thumbnail") { d -> FolderThumb.store(File(d, "thumb.rgba"), image) }
            }
            override fun loadPicture(item: SeriesItem): RenderedImage? =
                lplDir(item)?.let { RgbaFile.read(File(it, "picture.rgba")) } ?: localThumbs.loadPicture(item)
            override fun storePicture(item: SeriesItem, image: RenderedImage) {
                if (lplDir(item) == null) { localThumbs.storePicture(item, image); return }
                Lpl.host.writeIfHeld(item, "last picture") { d -> RgbaFile.write(File(d, "picture.rgba"), image) }
            }
        }
    }

    /** Brief P2f: the thumbnail is missing or older than the photo's edit: render it again in the background. */
    fun thumbStale(item: SeriesItem): Boolean {
        val d = lplDir(item) ?: return localThumbs.stale(item)
        val f = File(d, "thumb.rgba")
        val xmp = File(item.xmpPath)
        return !f.isFile || (xmp.isFile && xmp.lastModified() > f.lastModified())
    }

    /** brief P4a: whether [controller] was made (a memory signal must not create it) */
    @Volatile private var controllerMade = false

    /**
     * Brief P4a: Android's memory signal ([level] of onTrimMemory, or MemoryTrim.LOW_MEMORY): the darkroom and the engine
     * give back what [MemoryTrim.plan] says; the open edit stays. Off the main thread; the numbers go to the timeline.
     */
    fun trimMemory(level: Int) {
        val plan = MemoryTrim.plan(level)
        if (plan.engineLevel == 0 && plan.thumbnailsKept == null) return
        if (AppEngine.status.value !is AppEngine.Status.Ready) return
        AppEngine.scope.launch {
            val m = if (controllerMade) controller.trimMemory(plan) else runCatching { AppEngine.engine.memoryTrim(plan.engineLevel) }.getOrNull()
            android.util.Log.i("dt-android", "memory trim (Android level $level): engine level ${plan.engineLevel}; ${m?.describe()}")
        }
    }

    val controller: DarkroomController by lazy {
        controllerMade = true
        DarkroomController(AppEngine.engine, schema, builtins, layouts, AppEngine.scope, thumbnailStore = thumbs).also { c ->
            // brief P4a: a render that failed for lack of memory even after memory was given back is logged
            c.onEngineErrorShown = { text -> crashLog.append(CrashLog.KIND_BRIDGE, text) }
            c.onOutOfMemory = { detail -> crashLog.append(CrashLog.KIND_RENDER_OOM, "a render failed for lack of memory after the engine gave memory back: $detail") }
            // brief P9a: photos from LightPhotoLibrary, their versions and the LUT folder come through the bridge's host
            c.source = Lpl.host.source
            c.versionHost = Lpl.host.versions // brief P3f
            // brief P10b: the masks' object shape while AI is on and its model is installed
            c.masks.objectAvailable = { settings.values.value.aiEnabled && AiModels.taskReady("mask") }
            // brief P6b: lut 3D's LUT folder (app storage, synced through LightPhotoLibrary)
            c.lut3d.attach(Lpl.host.luts)
            // brief P3b: favourite and recently used styles and the apply mode, in the app's settings (not darktable's database)
            c.stylesPresets.settings = FileStyleSettings(File(app.filesDir, "styles/settings.json"))
            // brief P3g: where the export screen's files go (Pictures/darktable, the share sheet)
            c.exports.delivery = AppExportDelivery(app)
            // brief P8a: Settings › export: the defaults the export screen starts from
            c.exports.defaultsFile = File(app.filesDir, "settings/export-defaults.json")
            // brief P3j: the paste mode (append / overwrite) is remembered between starts
            c.copyPaste.modeFile = File(app.filesDir, "settings/paste-mode.txt")
            // brief P6e: the colour dialog's recent colours, per app
            c.framing.recentFile = File(app.filesDir, "settings/recent-colours.txt")
            // brief P8b: the modern darkroom's divider stop, bottom bar and views
            c.l1.file = File(app.filesDir, "settings/l1-darkroom.json")
            // owner, 25 Dec 2026: what the modules' panels remember between photos (crop's aspect, the open module, tabs, ...)
            c.panelMemory.file = File(app.filesDir, "settings/panel-memory.json")
            // brief X6: the view sheet's choices (guides, indicators, scopes, colour assessment)
            c.viewAids.file = File(app.filesDir, "settings/view-aids.json")
            // brief P4a: engine (bridge) errors the darkroom shows go into the crash log as well
            AppEngine.scope.launch {
                c.state.map { it.message }.distinctUntilChanged().collect { m ->
                    if (CrashLog.isBridgeMessage(m)) crashLog.append(CrashLog.KIND_BRIDGE, m!!)
                }
            }
            // brief P3i: while an export runs the process is kept alive by a foreground service (notification, cancel);
            // an export to LightPhotoLibrary also heartbeats while the app is in the background (step "exporting")
            AppEngine.scope.launch {
                c.exports.job.map { it?.running == true }.distinctUntilChanged().collect { running ->
                    if (running) {
                        askNotifications?.invoke()
                        ExportService.start(app)
                    }
                }
            }
            // brief P9a: the bridge follows the open photo (sync step, last edit) and an export to LightPhotoLibrary
            Lpl.host.attachDarkroom(c)
        }
    }

    /** The app came to the foreground: thumbnails a memory trim dropped come back (brief P4a); the bridge's heartbeat. */
    fun foreground() {
        if (controllerMade) AppEngine.scope.launch { runCatching { controller.restoreThumbnails() } }
        Lpl.host.foreground()
    }

    /** The app left the foreground. */
    fun background() = Lpl.host.background()

    /** brief PUI2a: the app's own settings (the interface skin) */
    val settings: AppSettings by lazy { AppSettings(File(app.filesDir, "settings/app.json")) }

    /** brief P8a-2: the lighttable's collection, filters, sort, panels and recent collections */
    val lighttable: LighttableHost by lazy { LighttableHost(File(app.filesDir, "settings/lighttable.json")) }


    fun appVersion(): String = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"

    internal fun versionText(): String {
        val dt = (AppEngine.status.value as? AppEngine.Status.Ready)?.info?.darktableVersion ?: "not started"
        return "dt-android ${appVersion()} / darktable $dt"
    }

    /** Waits for the engine (the background job may start the process); null when it did not start. */
    suspend fun engineReady(timeoutMs: Long = 120_000): AppEngine.Status.Ready? {
        AppEngine.start(app)
        return withTimeoutOrNull(timeoutMs) {
            AppEngine.status.first { it is AppEngine.Status.Ready || it is AppEngine.Status.Failed } as? AppEngine.Status.Ready
        }
    }

    const val PREVIEW_SIZE = 1920
    const val PREVIEW_QUALITY = 90

    /** The whole photo at [PREVIEW_SIZE] px on the longer side, from the full pipe (cancellable). */
    suspend fun previewPicture(e: app.dtandroid.engine.api.DarktableEngine): RenderedImage {
        Timeline.mark("LPL preview: render start")
        try {
            // brief P2f/P2h: never render a file darktable found no picture in: 0 x 0, or an engine error from
            // image_info other than CANCELLED (DarkroomController.pictureOrClose; withPhotoSession has already
            // closed such a session and remembered the file before this runs, this is the second guard)
            val info = try { e.imageInfo() } catch (ex: EngineException) {
                if (ex.error == EngineError.CANCELLED) throw ex
                Timeline.mark("LPL preview: no picture (image_info answered ${ex.message})")
                throw EngineException(EngineError.IO, DarkroomController.NO_PICTURE)
            }
            if (info.width <= 0 || info.height <= 0) {
                Timeline.mark("LPL preview: no picture (${info.width}x${info.height})")
                throw EngineException(EngineError.IO, DarkroomController.NO_PICTURE)
            }
            val full = e.renderSize(1.0)
            val scale = minOf(1.0, PREVIEW_SIZE.toDouble() / maxOf(full.w, full.h))
            val sz = e.renderSize(scale)
            return e.renderRegion(0, 0, sz.w, sz.h, scale).also { Timeline.mark("LPL preview: render end") }
        } catch (ex: EngineException) {
            Timeline.mark(if (ex.error == EngineError.CANCELLED) "LPL preview: render cancelled" else "LPL preview: render failed")
            throw ex
        }
    }

    /**
     * Brief P4a: whether the phone has a network now (Android's ConnectivityManager; true until it said otherwise), for
     * "waiting for connection" in the list and the sync notification.
     */
    val online: kotlinx.coroutines.flow.StateFlow<Boolean> by lazy {
        val flow = kotlinx.coroutines.flow.MutableStateFlow(true)
        runCatching {
            val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
            fun now() = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            flow.value = now()
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) { flow.value = true }
                override fun onLost(network: android.net.Network) { flow.value = now() }
            })
        }
        flow
    }

}

/**
 * A thumbnail as raw RGBA in the photo's own folder. Brief P2f: shown even when older than the photo's XMP
 * (before P2f it was then dropped, so a photo whose XMP LightPhotoLibrary had just merged showed black);
 * [AppHost.thumbStale] has it rendered again in the background.
 */
internal object FolderThumb {
    fun load(f: File): RenderedImage? {
        if (!f.isFile) return null
        return runCatching {
            java.io.DataInputStream(f.inputStream().buffered()).use { s ->
                val w = s.readInt(); val h = s.readInt()
                require(w in 1..4096 && h in 1..4096)
                val px = ByteArray(w * h * 4); s.readFully(px); RenderedImage(w, h, px)
            }
        }.getOrNull()
    }

    /** Written whole and atomically like the photo's state (`AtomicFiles`); a failure only loses the thumbnail. */
    fun store(f: File, image: RenderedImage) {
        runCatching {
            val bytes = java.io.ByteArrayOutputStream(8 + image.rgba.size).also { b ->
                java.io.DataOutputStream(b).use { s -> s.writeInt(image.width); s.writeInt(image.height); s.write(image.rgba) }
            }.toByteArray()
            app.dtandroid.sidecars.atomicWrite(f, bytes)
        }
    }
}
