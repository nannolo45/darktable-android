// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.os.Bundle
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.Delivered
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.LutHost
import app.dtandroid.darkroom.PhotoSource
import app.dtandroid.darkroom.PhotoSourceException
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.VersionHost
import app.dtandroid.darkroom.VersionSync
import app.dtandroid.darkroom.ui.AddonState
import app.dtandroid.darkroom.ui.ArrivingTile
import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LplOutgoing
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.lplapi.ILplAddon
import app.dtandroid.lplapi.LplApi
import app.dtandroid.sidecars.LutFolder
import app.dtandroid.sidecars.SharedPaths
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.io.IOException

/**
 * Brief P9a-2b: [LplHost] over the LightPhotoLibrary app (the add-on), through [ILplAddon] and the status it sends
 * ([AddonLink]). Used instead of the in-process bridge when Settings › add-ons › "use the LightPhotoLibrary app" is on
 * (default off). darktable owns the photo files (PLAN.md 4.7): photos are named to the add-on by their path relative to
 * darktable's LPL work folder. Without a connected add-on nothing of LightPhotoLibrary shows.
 */
object AddonHost : LplHost {
    private val addon: ILplAddon? get() = AddonLink.addon

    private fun rel(item: SeriesItem): String? = SharedPaths.relative(DarktableEditor.workRoot, File(item.rawPath))

    /** a call to the add-on; [fallback] when it is not there or the call fails (the add-on's process died) */
    private inline fun <T> call(fallback: T, f: (ILplAddon) -> T): T {
        val a = addon ?: return fallback
        return try { f(a) } catch (e: android.os.RemoteException) { fallback } catch (e: RuntimeException) { fallback }
    }

    @Suppress("DEPRECATION") // getParcelableArrayList(key, class) needs Android 13; the app runs from Android 10
    private fun bundles(b: Bundle?, key: String): List<Bundle> = b?.getParcelableArrayList<Bundle>(key).orEmpty()

    override val enabled: StateFlow<Boolean> get() = AddonLink.connected

    override fun init() {}

    /** The in-process bridge's switch does not apply while the add-on carries LightPhotoLibrary. */
    override fun setOn(on: Boolean) {}

    override val status: StateFlow<LplStatus> by lazy {
        AddonLink.status.map { statusOf(it) }.stateIn(AppEngine.scope, SharingStarted.Eagerly, LplStatus())
    }

    override fun isLpl(item: SeriesItem) = rel(item) != null

    override fun syncNow(items: List<SeriesItem>) { call(Unit) { it.syncNow(items.mapNotNull { i -> rel(i) }) } }
    override fun syncAll() { call(Unit) { it.syncAll() } }
    override fun stopIncoming() { call(Unit) { it.stopIncoming() } }
    override fun dismissIncoming() { call(Unit) { it.dismissIncoming() } }

    override suspend fun remove(item: SeriesItem, evenUnsynced: Boolean): LplRemove? {
        val r = rel(item) ?: return null
        return when (call(LplApi.FAILED) { it.remove(r, evenUnsynced) }) {
            LplApi.REMOVED -> LplRemove.REMOVED
            LplApi.UNSYNCED -> LplRemove.UNSYNCED
            LplApi.OPEN_IN_DARKROOM -> LplRemove.OPEN_IN_DARKROOM
            else -> LplRemove.FAILED
        }
    }

    override fun edited(item: SeriesItem) { rel(item)?.let { r -> call(Unit) { it.edited(r) } } }

    override fun photoRoots(): List<Pair<File, String>> =
        DarktableEditor.workRoot.listFiles().orEmpty().filter { it.isDirectory }.map { it to it.name }

    /** The photos in darktable's work folder (`<server>/<id>/<RAW>`): every file there that is not a sidecar or a cache. */
    override fun photosOnPhone(): List<SeriesItem> = photoRoots().flatMap { (d, _) ->
        d.listFiles().orEmpty().filter { it.isDirectory }.flatMap { id ->
            id.listFiles().orEmpty().filter { f -> f.isFile && isRaw(f.name) }.map { SeriesItem(it.name, it.path, it.path + ".xmp") }
        }
    }

    private fun isRaw(n: String) = !n.startsWith(".") &&
        listOf(".xmp", ".json", ".rgba", ".jpg", ".part", ".txt").none { n.endsWith(it, ignoreCase = true) }

    override var onArrived: ((File, String) -> Unit)? = null

    override fun servers(): List<ServerLine> =
        bundles(AddonLink.status.value, LplApi.S_SERVERS)
            .map { ServerLine(it.getString("key") ?: "", it.getString("title") ?: "", it.getString("line") ?: "") }

    override fun hasServer() = servers().isNotEmpty()

    override val autoSync: StateFlow<Boolean> by lazy {
        AddonLink.status.map { it?.getBoolean(LplApi.S_AUTO_SYNC, true) ?: true }.stateIn(AppEngine.scope, SharingStarted.Eagerly, true)
    }

    override fun setAutoSync(on: Boolean) {
        if (addon == null) throw IOException("the LightPhotoLibrary app is not connected")
        call(Unit) { it.setAutoSync(on) }
    }

    override val versions: VersionHost = object : VersionHost {
        override fun canMake(item: SeriesItem) = rel(item)?.let { r -> call(true) { it.canMakeVersion(r) } } ?: true
        override fun syncOf(item: SeriesItem, n: Int): VersionSync {
            val r = rel(item) ?: return VersionSync.LOCAL
            return when (call(0) { it.versionSync(r, n) }) { 1 -> VersionSync.WAITING; 2 -> VersionSync.SYNCED; else -> VersionSync.LOCAL }
        }
        override fun made(item: SeriesItem, n: Int) { rel(item)?.let { r -> call(Unit) { it.versionMade(r, n) } } }
        override suspend fun delete(item: SeriesItem, n: Int): Boolean? {
            val r = rel(item) ?: return null
            return when (call(-1) { it.deleteVersion(r, n) }) { 1 -> true; 0 -> false; else -> null }
        }
        override fun cover(item: SeriesItem) = rel(item)?.let { r -> call(0) { it.cover(r) } } ?: 0
        override fun canSetCover(item: SeriesItem) = rel(item)?.let { r -> call(false) { it.canSetCover(r) } } == true
        override suspend fun setCover(item: SeriesItem, n: Int): String? {
            val r = rel(item) ?: return "this photo is not in LightPhotoLibrary"
            if (addon == null) return "the LightPhotoLibrary app is not connected"
            return call<String?>("the LightPhotoLibrary app did not answer") { it.setCover(r, n) }
        }
    }

    /** A photo of the work folder opens as it is; one that is not on the phone is fetched by the LightPhotoLibrary app. */
    override val source: PhotoSource = object : PhotoSource {
        override suspend fun prepare(item: SeriesItem, progress: (String, Float?) -> Unit): SeriesItem {
            if (File(item.rawPath).isFile) return item
            throw PhotoSourceException("${item.fileName} is not on the phone: open it from the LightPhotoLibrary app")
        }
        override fun opened(item: SeriesItem, next: SeriesItem?) {
            rel(item)?.let { r -> call(Unit) { it.opened(r, next?.let { n -> rel(n) }) } }
        }
        override fun left(item: SeriesItem) { rel(item)?.let { r -> call(Unit) { it.left(r) } } }
    }

    private val lutFolder by lazy { LutFolder(DarktableEditor.lutRoot, File(AppHost.app.filesDir, "lpl/luts-marks.json")) }

    override val luts: LutHost = object : LutHost {
        override val folder get() = lutFolder
        override fun pickFromPhone(subfolder: String) { AppHost.pickLuts?.invoke(subfolder) }
        override fun onServer(path: String) = call(false) { it.lutOnServer(path) }
        override suspend fun fetch(path: String): String? =
            if (addon == null) "the LightPhotoLibrary app is not connected" else call<String?>("the LightPhotoLibrary app did not answer") { it.fetchLut(path) }
    }

    override fun attachDarkroom(c: DarkroomController) {}

    override fun photoFolder(item: SeriesItem): File? = if (rel(item) != null) File(item.rawPath).parentFile else null

    /** darktable owns the files: a thumbnail is written while the photo's folder is there (a removal deletes it). */
    override fun writeIfHeld(item: SeriesItem, what: String, write: (File) -> Unit) {
        photoFolder(item)?.takeIf { it.isDirectory }?.let(write)
    }

    override fun syncText(item: SeriesItem): String? = rel(item)?.let { r -> call<String?>(null) { it.syncText(r) } }

    override suspend fun syncOne(item: SeriesItem): String {
        val r = rel(item) ?: return "this photo is not from LightPhotoLibrary"
        return call("the LightPhotoLibrary app is not connected") { it.syncOne(r) ?: "" }
    }

    override fun leavingDarkroom(item: SeriesItem?) = AutoCloseable {}
    override suspend fun afterDarkroom() {}
    override fun foreground() {}
    override fun pausing() {}
    override fun background() {}

    /** The exported file goes to darktable's `exports/` (the provider), the add-on sends it. */
    override suspend fun sendExport(item: SeriesItem, name: String, file: File, progress: (Float) -> Unit): Delivered {
        val r = rel(item) ?: throw IOException("this photo is not from LightPhotoLibrary")
        if (addon == null) throw IOException("the LightPhotoLibrary app is not connected")
        val out = File(DarktableEditor.exportRoot, "lpl-$name")
        if (file.absoluteFile != out.absoluteFile) file.copyTo(out, overwrite = true)
        val line = call<String?>(null) { it.sendExport(r, item.version, name, out.name) } ?: throw IOException("the LightPhotoLibrary app did not answer")
        progress(1f)
        return Delivered(line, queued = line.startsWith("waiting"))
    }

    override fun exportOffer(item: SeriesItem?): LplOffer {
        if (addon == null) return LplOffer.Hidden
        val r = item?.let { rel(it) } ?: return LplOffer.Unavailable("this photo did not come from LightPhotoLibrary")
        return when (val why = call<String?>("the LightPhotoLibrary app did not answer") { it.exportOffer(r) }) {
            null -> LplOffer.Available
            "" -> LplOffer.Hidden
            else -> LplOffer.Unavailable(why)
        }
    }

    override val exportOfferChanges: Flow<Int> get() = combine(AddonLink.connected, AddonLink.status) { c, s -> (if (c) 1 else 0) + (s?.hashCode() ?: 0) }

    override fun webAddress(item: SeriesItem): String? = null

    override fun openInLpl(item: SeriesItem): Boolean {
        val r = rel(item) ?: return false
        return call(false) { it.openInLpl(r); true }
    }

    /** Settings › add-ons: the add-on's state. */
    fun state(): AddonState = when {
        AddonLink.addon != null -> AddonState.CONNECTED
        AddonLink.addonApiVersion != 0 && AddonLink.addonApiVersion != LplApi.API_VERSION -> AddonState.OTHER_VERSION
        installed() -> AddonState.INSTALLED
        else -> AddonState.NOT_INSTALLED
    }

    fun installed(): Boolean = runCatching { AppHost.app.packageManager.getPackageInfo(LplApi.ADDON_PACKAGE, 0) }.isSuccess

    /** The status bundle (keys [LplApi].S_*) as the lighttable's model. */
    fun statusOf(b: Bundle?): LplStatus {
        if (b == null) return LplStatus()
        val line = b.getString(LplApi.S_LINE_TEXT)?.let { text ->
            LplModuleLine(text, if (b.getInt(LplApi.S_LINE_ACTION) == 1) LplLineAction.ENTER_PASSWORD else LplLineAction.SYNC_NOW,
                b.getBoolean(LplApi.S_LINE_ENABLED, true), LplState.entries.getOrElse(b.getInt(LplApi.S_LINE_STATE)) { LplState.OK })
        }
        val incoming = b.getBundle(LplApi.S_INCOMING)?.let { i ->
            LplIncoming(done = i.getInt("done"), total = i.getInt("total"), fraction = i.getFloat("fraction"), running = i.getBoolean("running"),
                file = i.getString("file"), bytesDone = i.getLong("bytes_done"), bytesTotal = i.getLong("bytes_total"),
                etaSeconds = if (i.containsKey("eta")) i.getLong("eta") else null, stoppedLine = i.getString("stopped"))
        }
        val outgoing = bundles(b, LplApi.S_OUTGOING).map {
            LplOutgoing(it.getString("name") ?: "", it.getString("step") ?: "", if (it.containsKey("fraction")) it.getFloat("fraction") else null)
        }
        val arriving = bundles(b, LplApi.S_ARRIVING).map {
            ArrivingTile(it.getString("label") ?: "", if (it.containsKey("fraction")) it.getFloat("fraction") else null)
        }
        val waiting = b.getStringArrayList(LplApi.S_WAITING).orEmpty().mapNotNull { AddonFiles.work(it)?.path }.toSet()
        return LplStatus(line, incoming, outgoing, b.getInt(LplApi.S_NOT_SYNCED), waiting, arriving)
    }
}
