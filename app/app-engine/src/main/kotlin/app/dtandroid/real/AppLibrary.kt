// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ui.LplSendInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import app.dtandroid.darkroom.CreateXmp
import app.dtandroid.darkroom.ImportApply
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.versionFolderOf
import app.dtandroid.sidecars.VersionFiles
import app.dtandroid.engine.api.EngineError
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.library.LibraryDelete
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.LibraryIndex
import app.dtandroid.library.LibraryScanner
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.ThumbCachePolicy
import app.dtandroid.library.XmpReader
import app.dtandroid.library.FileTransfer
import app.dtandroid.library.Grouping
import app.dtandroid.library.MetaMode
import app.dtandroid.library.MetaWhat
import app.dtandroid.library.MetadataCopy
import app.dtandroid.library.PhotoMeta
import app.dtandroid.darkroom.ui.MetaFieldPref
import app.dtandroid.engine.api.DarktableEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Brief P8a: the standalone library. Folders the user adds are read in place (with Android's "all files access"); the
 * photos copied into the app (copy mode) and those from LightPhotoLibrary join the same index with their source. The
 * index is [LibraryIndex] on Android's SQLite; the scan is [LibraryScanner]; EXIF comes from androidx ExifInterface.
 */
object AppLibrary {
    private val app get() = AppHost.app

    val index: LibraryIndex by lazy { LibraryIndex(LibraryDb(app)) }

    private val sidecars get() = File(app.filesDir, "sidecars")

    /** Where a folder's sidecars go: next to the photos (darktable's way, the default), else a folder of the app's. */
    fun sidecarFolder(dir: File): File =
        // a network folder's sidecars always sit next to the photos, so they go up to the share (NetFolders)
        if (AppHost.settings.values.value.writeXmpNextToPhoto || NetFolders.isNetwork(dir.path)) dir else File(sidecars, hash(dir.path))

    init { LplSendInfo.of = { Lpl.host.sendNoteOf(it) } }

    val scanner: LibraryScanner by lazy { LibraryScanner(index, AndroidExif, sidecarFolder = ::sidecarFolder,
        // brief P9i: "ignore non-raw files" is a folder's now (the index's raw_only folders); the old setting is not read any more
        nasFolderOf = { Lpl.host.nasFolderOf(it) },
        // brief P9l: import's "initial rating", and "apply metadata" for photos that come in without a sidecar
        initialRating = { AppHost.settings.values.value.import.initialRating },
        onNewWithoutSidecar = { applyToNew(it) }) }

    /**
     * Brief P9l: the photos that came into the library in a scan and have no sidecar get the import module's parameters
     * (initial rating where darktable's engine would hold another, "apply metadata") written through the bridge, as a
     * background job (progress and stop in the lighttable's line). Photos already in the library, and photos with a
     * sidecar, are never in [rows]. A photo the job does not reach (stopped, the engine did not start, a failure) gets the
     * rating darktable holds for it, so the index and the sidecar the engine writes later agree.
     */
    fun applyToNew(rows: List<LibraryImage>) {
        val p = AppHost.settings.values.value.import
        // brief X8: desktop's "create XMP files: on import" gives every new photo its sidecar
        val always = AppHost.settings.values.value.desktop.createXmp == CreateXmp.ON_IMPORT
        val todo = ImportApply.pending(p, rows, always = always)
        if (todo.isEmpty()) return
        val byKey = todo.associateBy { "${it.path}#${it.version}" }
        AppEngine.scope.launch {
            val ready = AppHost.engineReady() != null
            if (!ready) { settle(todo, emptySet()); return@launch }
            val items = todo.map { item(it) }
            AppHost.controller.importJob.submit(items, { i -> byKey["${i.rawPath}#${i.version}"]?.let { ImportApply.values(p, it.rating, always) } }) { written, _ ->
                val keys = written.map { "${it.rawPath}#${it.version}" }.toSet()
                AppEngine.scope.launch { settle(todo, keys) }
            }
        }
    }

    /** brief P9l: [todo] was to be written; [written] (keys) were. The sidecars are read, the others take the engine's rating. */
    private suspend fun settle(todo: List<LibraryImage>, written: Set<String>) {
        withContext(Dispatchers.IO) {
            scanLock.withLock {
                for (r in ImportApply.unwritten(todo, written)) {
                    val now = index.get(r.path, r.version) ?: continue
                    if (now.xmpMtime == 0L) index.put(now.copy(rating = ImportApply.ENGINE_DEFAULT_RATING))
                }
                for (f in todo.filter { "${it.path}#${it.version}" in written }.map { File(it.folder) to it.source }.distinct())
                    runCatching { scanner.scan(f.first, f.second) }
            }
        }
        publish()
    }

    /** Whether the app may read and write files in place: Android's "all files access" (Android 11 and later). */
    fun allFilesAccess(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    data class State(
        val images: List<LibraryImage> = emptyList(),
        val folders: List<Pair<String, Int>> = emptyList(),
        val scanning: Boolean = false,
        /** brief P9i: the phone folders set to "ignore non-raw files" */
        val rawOnlyFolders: Set<String> = emptySet(),
        /** brief P9k: the phone folders read without the folders below them */
        val flatFolders: Set<String> = emptySet(),
        /** brief P9k: the last folder whose path changed (old to new): the lighttable's collection follows it */
        val moved: Pair<String, String>? = null,
        val note: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val scanLock = Mutex()

    private suspend fun publish(note: String? = _state.value.note) = withContext(Dispatchers.IO) {
        val all = index.all()
        val folders = index.folders().map { f -> f to all.count { it.source == PhotoSourceKind.Folder && it.version == 0 && (it.folder == f || it.folder.startsWith("$f/")) } }
        val rawOnly = index.rawOnlyFolders()
        val flat = index.flatFolders()
        _state.update { it.copy(images = all, folders = folders, note = note, rawOnlyFolders = rawOnly, flatFolders = flat) }
    }

    /** A line for the grid and the settings (a folder that cannot be read, Android without all files access). */
    fun note(text: String) = _state.update { it.copy(note = text) }

    /** Show what the index holds (no scan). */
    fun load() { AppEngine.scope.launch { publish() } }

    /**
     * Scan every source: the folders (only with all files access), the copied photos and LightPhotoLibrary's photos on
     * this phone. Unchanged files are not read again.
     */
    fun rescan(ownOnly: Boolean = false, sidecars: Boolean = true, sidecarsOnly: Boolean = false) {
        AppEngine.scope.launch {
            scanLock.withLock {
                _state.update { it.copy(scanning = true) }
                val note = withContext(Dispatchers.IO) {
                    runCatching {
                        var r = LibraryScanner.Result.NONE
                        // network folders: their shadows made like the shares first (one out of reach stays as it was)
                        val unreachable = if (!ownOnly) NetFolders.syncAll() else emptyList()
                        if (!ownOnly && allFilesAccess()) r += scanner.scanAll(sidecars)
                        else if (!ownOnly) for (f in index.folders().filter { NetFolders.isNetwork(it) }) r += scanner.scan(File(f), PhotoSourceKind.Folder, sidecars)
                        // brief X8b: desktop's "look for updated XMP files on startup" without the check for new photos
                        if (ownOnly && sidecarsOnly && allFilesAccess()) r += scanner.scanAll(sidecars = true, addNew = false)
                        if (unreachable.isNotEmpty()) return@runCatching AppText.get(R.string.lib_scanned, r.files, r.ms, r.added, r.updated, r.removed) + " · " + unreachable.joinToString(" · ")
                        r += scanner.scan(File(app.filesDir, "work"), PhotoSourceKind.Copied)
                        // brief P9a: the folders of LightPhotoLibrary's photos, from the bridge's host
                        for ((d, key) in Lpl.host.photoRoots()) r += scanner.scan(d, PhotoSourceKind.Lpl(key))
                        AppText.get(R.string.lib_scanned, r.files, r.ms, r.added, r.updated, r.removed)
                    }.getOrElse { AppText.get(R.string.lib_scan_stopped, it.message) }
                }
                _state.update { it.copy(scanning = false) }
                publish(note)
            }
        }
    }

    /**
     * At the app's start: scan when "check folders for new photos when the app opens" is on; else (brief P8h item 4) only
     * the app's own folders (copied photos, LightPhotoLibrary's), which are small and change without the user's folders
     * changing: an index row whose file went (a photo removed, a batch that arrived) is never shown from a stale index.
     */
    fun onAppOpen() {
        watchLplFolders()
        // brief X8b: desktop's "look for updated XMP files on startup" (off by default) decides whether changed sidecars of
        // photos already in the library are read again now; "check folders for new photos" decides whether new photos come in
        val p = AppHost.settings.values.value
        val crawl = p.desktop.runCrawlerOnStart
        if (p.checkFoldersOnOpen) rescan(sidecars = crawl) else rescan(ownOnly = true, sidecarsOnly = crawl)
        // brief P9d: photos taken before the app kept their NAS folder: asked for it once, then the scan names their film rolls
        AppEngine.scope.launch(Dispatchers.IO) { if (Lpl.host.backfillFolders() > 0) rescan(ownOnly = true) }
    }

    private val watching = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Brief P9e: a place or NAS folder that changed, or a photo that arrived, names the LPL rows again at once (the lighttable updates). */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun watchLplFolders() {
        if (!watching.compareAndSet(false, true)) return
        AppEngine.scope.launch { Lpl.host.foldersChanged.debounce(400).collect { rescan(ownOnly = true) } }
    }

    /**
     * Brief P9i: the folder sheet's "rescan": the phone folder [path] alone (with all files access); for a
     * LightPhotoLibrary folder the app's own folders. The line says what the folder holds by format and what changed.
     */
    fun rescanFolder(path: String, phone: Boolean) {
        if (!phone) { rescan(ownOnly = true); return }
        AppEngine.scope.launch {
            if (!allFilesAccess() && !NetFolders.isNetwork(path)) { note(AppText.get(R.string.lib_not_read_access)); return@launch }
            scanLock.withLock {
                _state.update { it.copy(scanning = true) }
                val note = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = File(path)
                        if (NetFolders.isNetwork(path)) NetFolders.sync(path)
                        if (!dir.isDirectory || dir.listFiles() == null) return@runCatching AppText.get(R.string.lib_no_read_folder, dir.name)
                        val r = scanner.scan(dir, PhotoSourceKind.Folder)
                        val formats = index.under(path).filter { it.source == PhotoSourceKind.Folder && it.version == 0 }.groupingBy { it.format }.eachCount()
                            .entries.sortedBy { it.key }.joinToString(", ") { "${it.value} ${it.key}" }
                        "${dir.name}: ${r.files} photos${if (formats.isEmpty()) "" else " ($formats)"} · ${r.added} new, ${r.updated} changed, ${r.removed} gone"
                    }.getOrElse { AppText.get(R.string.lib_scan_stopped, it.message) }
                }
                _state.update { it.copy(scanning = false) }
                publish(note)
            }
        }
    }

    /** Brief P9i: "ignore non-raw files" of the phone folder [path] (and below): set, then the folder is read again. */
    fun setRawOnly(path: String, on: Boolean) {
        AppEngine.scope.launch {
            withContext(Dispatchers.IO) { index.setRawOnly(path, on) }
            rescanFolder(path, phone = true)
        }
    }

    /** Brief P9j: with "ignore non-raw files" on in import, the folder added keeps it as its own setting (raw_only). */
    fun addFolder(path: String, rawOnly: Boolean = AppHost.settings.values.value.ignoreNonRaw,
                  subfolders: Boolean = AppHost.settings.values.value.includeSubfolders) {
        AppEngine.scope.launch(Dispatchers.IO) {
            index.addFolder(path)
            if (rawOnly) index.setRawOnly(path, true)
            // brief P9k: "include subfolders" off in import: the folder is read without the folders below it
            if (!subfolders) index.setFlat(path, true)
            rescan()
        }
    }

    fun removeFolder(path: String) {
        AppEngine.scope.launch(Dispatchers.IO) {
            index.removeFolder(path)
            val label = NetFolders.label(path)
            NetFolders.remove(path)
            publish(AppText.get(R.string.lib_removed_path, label ?: path))
        }
    }

    /** Brief X3: desktop's custom sort positions after a drag and drop in the grid (row id to position). */
    fun setPositions(positions: Map<Long, Long>) {
        if (positions.isEmpty()) return
        AppEngine.scope.launch(Dispatchers.IO) { index.setPositions(positions); publish() }
    }

    /** The darkroom item of a row. */
    fun item(img: LibraryImage): SeriesItem = SeriesItem(img.fileName, img.path, img.xmpPath, img.version)

    /**
     * Brief P8a: what the engine knows when a photo is first opened fills the EXIF ExifInterface could not read, and the
     * row follows the sidecar the darkroom wrote (read again by the next scan of its folder).
     */
    fun fromEngine(item: SeriesItem, info: ImageInfo) {
        AppEngine.scope.launch(Dispatchers.IO) {
            val row = index.get(item.rawPath, item.version) ?: return@launch
            if (row.exifRead) return@launch
            val e = info.exif
            index.put(row.copy(
                camera = listOf(e.maker, e.model).filter { it.isNotBlank() }.joinToString(" ").ifEmpty { null },
                lens = e.lens.ifBlank { null }, iso = e.iso?.toInt(), aperture = e.aperture, exposureTime = e.exposure,
                focalLength = e.focalLength, dateTaken = row.dateTaken ?: e.datetime.ifBlank { null },
                width = info.width, height = info.height, exifRead = true,
            ))
            publish()
        }
    }

    /**
     * Brief P8h item 3: a photo arrived from LightPhotoLibrary (a batch, the darkroom's download, a hand-off): its folder
     * is indexed now, so the grid shows it without a restart. [onIndexed] gets the rows it added.
     */
    fun arrived(folder: File, server: String, onIndexed: (List<LibraryImage>) -> Unit = {}) {
        AppEngine.scope.launch {
            val rows = scanLock.withLock {
                withContext(Dispatchers.IO) {
                    runCatching { scanner.scan(folder, PhotoSourceKind.Lpl(server)) }
                    index.under(folder.path)
                }
            }
            publish()
            if (rows.isNotEmpty()) onIndexed(rows)
        }
    }

    /**
     * Brief P10b: a neural restore output (DNG or TIFF) written for [source]: its folder is read again (the output and
     * the sidecar the engine wrote come into the index; a folder of the app's is read as copied photos) and the output
     * is grouped with its photo, as desktop's neural restore groups it.
     */
    suspend fun neuralOutput(source: LibraryImage, out: File) {
        val dir = out.parentFile ?: return
        val kind = if (source.source == PhotoSourceKind.Folder && dir.path == source.folder) PhotoSourceKind.Folder else PhotoSourceKind.Copied
        scanLock.withLock {
            withContext(Dispatchers.IO) {
                runCatching { scanner.scan(dir, kind) }
                runCatching { index.setGroup(out.path, source.path) }
            }
        }
        publish()
    }

    /** After the darkroom: the photo's folder is read again (its sidecar changed). */
    fun afterEdit(item: SeriesItem) {
        val row = index.get(item.rawPath, item.version) ?: return
        AppEngine.scope.launch {
            scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(File(row.folder), row.source) } } }
            publish()
        }
    }

    // ------------------------------------------------------------------ metadata from the lighttable

    /**
     * Brief P8a: set rating, colour labels, tags or metadata fields of [img] through the engine and darktable's own XMP
     * writer (dtb_metadata_set: no pixelpipe, CLAUDE.md rule 4; a sidecar failing the version guard is refused). The row
     * is read again from the written sidecar; a LightPhotoLibrary photo whose sidecar changed syncs like an edit.
     * Null when done, else what went wrong in plain words.
     */
    suspend fun setMetadata(img: LibraryImage, values: kotlinx.serialization.json.JsonObject): String? {
        if (AppHost.engineReady() == null) return AppText.get(R.string.lib_engine_not_started)
        val error = try {
            withContext(Dispatchers.IO) { File(img.xmpPath).parentFile?.mkdirs() }
            // a few milliseconds, asked by the user: foreground work (background work waits for the darkroom to be quiet)
            AppHost.controller.withEngine { e -> e.metadataSet(img.path, img.xmpPath, values) }
            null
        } catch (e: EngineException) {
            if (e.error == EngineError.READ_ONLY) AppText.get(R.string.lib_newer_darktable)
            else e.message ?: AppText.get(R.string.lib_change_not_written)
        }
        if (error == null) {
            scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(File(img.folder), img.source) } } }
            // an LPL photo's sidecar changed: it goes back to LightPhotoLibrary as an edit does
            Lpl.host.edited(item(img))
        }
        publish(error)
        return error
    }

    /** Brief P8a: darktable's rating: tapping the photo's current star count again sets it to 0 (as darktable does). */
    suspend fun rate(img: LibraryImage, stars: Int): String? {
        val r = if (stars == img.rating && stars > 0) 0 else stars
        return setMetadata(img, kotlinx.serialization.json.buildJsonObject { put("rating", kotlinx.serialization.json.JsonPrimitive(r)) })
    }

    /** Brief P9h: the folder tree's "remove" of a phone folder: out of the library (and of its scans); the files stay. */
    fun removeTree(path: String) {
        AppEngine.scope.launch(Dispatchers.IO) {
            scanLock.withLock { index.removeTree(path) }
            publish(AppText.get(R.string.lib_removed_name, path.substringAfterLast('/')))
        }
    }

    /** Brief P9k: "include subfolders" of the phone folder [path]: set, then the folder is read again. */
    fun setSubfolders(path: String, on: Boolean) {
        AppEngine.scope.launch {
            withContext(Dispatchers.IO) { index.setFlat(path, !on) }
            rescanFolder(path, phone = true)
        }
    }

    /**
     * Brief P9k: desktop's "update path to files…": the files of the library folder [old] are now in [new] (moved or
     * renamed outside the app). Nothing is moved on disk: the index rows, the folder's settings and sidecars kept in the
     * app's folder follow; then [new] is read (photos that are not there leave the library, new ones come in).
     */
    fun updatePath(old: String, new: String) {
        AppEngine.scope.launch {
            val dir = File(new)
            val problem = when {
                new == old -> AppText.get(R.string.lib_path_same)
                new.startsWith("$old/") || old.startsWith("$new/") -> AppText.get(R.string.lib_path_inside)
                !allFilesAccess() -> AppText.get(R.string.lib_needs_access)
                !dir.isDirectory -> AppText.get(R.string.lib_folder_unreadable)
                else -> null
            }
            if (problem != null) { note(AppText.get(R.string.lib_path_not_updated, problem)); return@launch }
            val open = AppHost.controller.openRawPath()
            if (open != null && open.startsWith("$old/")) runCatching { AppHost.controller.closePhoto() }
            withContext(Dispatchers.IO) {
                scanLock.withLock {
                    if (!AppHost.settings.values.value.writeXmpNextToPhoto) {
                        for (d in dir.walkTopDown().filter { it.isDirectory }) {
                            val was = sidecarFolder(File(old + d.path.removePrefix(new)))
                            if (was.isDirectory) runCatching { was.renameTo(sidecarFolder(d)) }
                        }
                    }
                    index.renameFolder(old, new) { sidecarFolder(File(it)).path }
                    // a folder that was not itself added (a subfolder of one) and now lies outside every added folder is added
                    if (index.folders().none { new == it || new.startsWith("$it/") }) index.addFolder(new)
                }
            }
            _state.update { it.copy(moved = old to new) }
            rescanFolder(new, phone = true)
        }
    }

    /**
     * Brief P9h: the folder tree's "rename" of a phone folder: the folder is renamed on disk (needs "all files access"),
     * sidecars kept in the app's folder follow, and the index rows keep their ids and import times. A photo of the folder
     * open in the darkroom is closed first (its edit saved). Returns the new path, or null with a line in [state].
     */
    suspend fun renameFolder(path: String, name: String): String? {
        val old = File(path)
        val new = File(old.parentFile ?: return null, name)
        LibraryScanner.folderNameProblem(name)?.let { note(AppText.get(R.string.lib_not_renamed, it)); return null }
        if (!allFilesAccess()) { note(AppText.get(R.string.lib_not_renamed_access)); return null }
        val open = AppHost.controller.openRawPath()
        if (open != null && open.startsWith("$path/")) runCatching { AppHost.controller.closePhoto() }
        val problem = withContext(Dispatchers.IO) {
            scanLock.withLock {
                when {
                    !old.isDirectory -> AppText.get(R.string.lib_folder_gone)
                    // a name that differs only in case is the same folder on the phone's storage: let Android decide
                    new.exists() && !new.path.equals(old.path, ignoreCase = true) -> AppText.get(R.string.lib_already_there, name)
                    else -> {
                        val nextTo = AppHost.settings.values.value.writeXmpNextToPhoto
                        // the app's sidecar folders are named after the photo folder's path: found before the rename
                        val own = if (nextTo) emptyList() else old.walkTopDown().filter { it.isDirectory }
                            .map { sidecarFolder(it) to it.path }.filter { it.first.isDirectory }.toList()
                        if (!old.renameTo(new)) AppText.get(R.string.lib_android_no_rename) else {
                            for ((dir, was) in own) runCatching { dir.renameTo(sidecarFolder(File(new.path + was.removePrefix(old.path)))) }
                            index.renameFolder(old.path, new.path) { sidecarFolder(File(it)).path }
                            null
                        }
                    }
                }
            }
        }
        if (problem != null) { publish(AppText.get(R.string.lib_not_renamed_problem, problem)); return null }
        publish(AppText.get(R.string.lib_renamed, old.name, name))
        rescan()
        return new.path
    }

    // ------------------------------------------------------------------ brief P8a-2: the lighttable's actions

    /** Run [f] on every photo in turn; the first problem, or "done" with the count. */
    suspend fun each(list: List<LibraryImage>, f: suspend (LibraryImage) -> String?): String? {
        for (r in list) f(r)?.let { return "${r.fileName}: $it" }
        return if (list.size > 1) AppText.get(R.string.lib_done_images, list.size) else null
    }

    /** darktable's "remove": out of the library index only; the files stay. */
    fun removeFromLibrary(list: List<LibraryImage>) {
        AppEngine.scope.launch(Dispatchers.IO) {
            for (r in list) index.delete(r.path, r.version)
            publish(AppText.get(R.string.lib_removed_images, list.size))
        }
    }

    /**
     * darktable's "delete": a version's sidecar, or the photo with every sidecar of it. Photos from LightPhotoLibrary are
     * only removed from this phone (never deleted). Android's trash needs MediaStore entries the folders do not have,
     * so the lighttable asks first and then deletes.
     *
     * Brief P8h item 4: every photo is processed and the refusals are collected ([LibraryDelete]); before P8h the loop
     * returned at the first LightPhotoLibrary photo it could not remove, so the rest stayed, and the rows of those already
     * removed stayed in the index (no scan ran) until a scan at the next start, which only runs with "check folders when
     * the app opens" on. The darkroom keeps the last photo's session open: a photo being deleted from the lighttable is
     * closed first (its edit saved), so it no longer counts as open in the darkroom. [evenUnsynced]: "delete anyway".
     */
    suspend fun delete(list: List<LibraryImage>, evenUnsynced: Boolean = false): LibraryDelete.Report {
        val open = AppHost.controller.openRawPath()
        if (open != null && list.any { it.path == open }) runCatching { AppHost.controller.closePhoto() }
        val outcomes = HashMap<String, LibraryDelete.Outcome>()
        for (r in list) {
            outcomes[r.key] = when (Lpl.host.remove(item(r), evenUnsynced) ?: continue) {
                LplRemove.REMOVED -> LibraryDelete.Outcome.Deleted(wholePhoto = true)
                LplRemove.UNSYNCED -> LibraryDelete.Outcome.Refused(LibraryDelete.Problem.UNSYNCED)
                LplRemove.OPEN_IN_DARKROOM -> LibraryDelete.Outcome.Refused(LibraryDelete.Problem.OPEN)
                LplRemove.FAILED -> LibraryDelete.Outcome.Refused(LibraryDelete.Problem.FAILED)
            }
        }
        val report = withContext(Dispatchers.IO) {
            scanLock.withLock { LibraryDelete(index, scanner).run(list) { r -> outcomes[r.key] ?: LibraryDelete.Outcome.NotMine } }
        }
        withContext(Dispatchers.IO) { for (r in report.deleted) runCatching { thumbFile(r, File(r.xmpPath)).delete() } }
        // network folders: what went from the shadow goes from the share
        withContext(Dispatchers.IO) { NetFolders.afterDelete(report.deleted.flatMap { listOf(it.path, it.xmpPath) }) }
        publish(report.text)
        return report
    }

    private val LibraryImage.key get() = "$path#$version"

    /** darktable's "duplicate": a new version with the same edit (a virgin one when the photo has none yet). */
    suspend fun duplicate(list: List<LibraryImage>): String? {
        val (made, problem) = duplicateVersions(list)
        return problem ?: AppText.get(R.string.lib_duplicated, made.size)
    }

    /**
     * Brief X5: [duplicate] that also gives the new versions (raw file and new sidecar), for desktop's "create duplicate" of
     * the styles module (common/styles.c: the style is applied to a duplicate of each photo). Stops at the first photo that
     * cannot take a new version: the versions made so far and the reason.
     */
    suspend fun duplicateVersions(list: List<LibraryImage>): Pair<List<SeriesItem>, String?> {
        if (AppHost.engineReady() == null) return emptyList<SeriesItem>() to AppText.get(R.string.lib_engine_not_started)
        val made = ArrayList<SeriesItem>()
        for (r in list) {
            val it = item(r)
            if (!Lpl.host.versions.canMake(it)) { publish(); return made to "${r.fileName}: LightPhotoLibrary cannot take a new version of it now" }
            val folder = versionFolderOf(it)
            // a library folder gets no hidden bookkeeping file next to the photos: the next free number, as darktable
            val n = withContext(Dispatchers.IO) { if (r.source == PhotoSourceKind.Folder) folder.numbers().let { (it.maxOrNull() ?: 0) + 1 } else folder.reserve() }
            val target = folder.file(n)
            val src = File(r.xmpPath)
            try {
                if (src.isFile) withContext(Dispatchers.IO) { src.copyTo(target, overwrite = false) }
                else AppHost.controller.withEngine { e -> e.metadataSet(r.path, target.path, kotlinx.serialization.json.buildJsonObject { }) }
            } catch (e: Exception) {
                publish(); return made to "${r.fileName}: the version could not be written"
            }
            Lpl.host.versions.made(it, n)
            made += SeriesItem(r.fileName, r.path, target.path, n)
            scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(File(r.folder), r.source) } } }
        }
        publish()
        return made to null
    }

    /** "copy" of the history stack, from one photo (no darkroom needed: a session of its own). */
    suspend fun copyHistory(r: LibraryImage): String? {
        if (AppHost.engineReady() == null) return AppText.get(R.string.lib_engine_not_started)
        val problem = AppHost.controller.copyPaste.copyFrom(item(r)) ?: return AppText.get(R.string.lib_history_copied, r.fileName)
        return AppText.get(R.string.lib_history_not_copied) + ": " + problem
    }

    /** After a paste onto lighttable photos: their folders are read again once the job has ended. */
    fun afterPaste(list: List<LibraryImage>) {
        AppEngine.scope.launch {
            kotlinx.coroutines.delay(PASTE_POLL_MS)
            while (AppHost.controller.copyPaste.state.value.job?.running == true) kotlinx.coroutines.delay(PASTE_POLL_MS)
            for (f in list.map { File(it.folder) to it.source }.distinct())
                scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(f.first, f.second) } } }
            publish()
        }
    }

    private const val PASTE_POLL_MS = 500L

    /** After a lighttable job (style, discard, compress): the photos' folders are read again. */
    fun afterBatch(list: List<LibraryImage>) {
        AppEngine.scope.launch {
            for (f in list.map { File(it.folder) to it.source }.distinct())
                scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(f.first, f.second) } } }
            publish()
        }
    }

    /**
     * darktable's "create" of the styles module from one photo's history (a session of its own); [moduleOrder]: the
     * style carries the photo's module order (desktop's dialog's first row).
     */
    suspend fun createStyle(r: LibraryImage, name: String, moduleOrder: Boolean = true): String? {
        if (AppHost.engineReady() == null) return AppText.get(R.string.lib_engine_not_started)
        return try {
            // null: not run, another photo is open in the engine
            AppHost.controller.withPhotoSession(r.path, r.xmpPath, asked = true) { e -> e.styleCreate(name, moduleOrder = moduleOrder); true }
                ?: return AppText.get(R.string.lib_style_not_created)
            AppHost.controller.stylesPresets.loadStyles(force = true)
            AppText.get(R.string.lib_style_created, name, r.fileName)
        } catch (e: EngineException) {
            e.message ?: AppText.get(R.string.lib_style_not_created)
        }
    }

    // ------------------------------------------------------------------ brief X2: actions on selection

    /** the darkroom's photo is closed (its edit saved) when it is among [list]: the bridge acts on closed photos only */
    private suspend fun closeIfOpen(list: List<LibraryImage>) {
        val open = AppHost.controller.openRawPath()
        if (open != null && list.any { it.path == open }) runCatching { AppHost.controller.closePhoto() }
    }

    /** a bridge refusal in plain words */
    private fun problem(e: Exception): String = when {
        e is EngineException && e.error == EngineError.READ_ONLY -> AppText.get(R.string.lib_newer_darktable)
        else -> e.message ?: AppText.get(R.string.lib_change_not_written)
    }

    /**
     * Run [f] (an engine write of a photo's sidecar) on each photo, then read the changed folders again; LightPhotoLibrary
     * photos whose sidecar changed sync like an edit. The first problem, or "done" with the count.
     */
    private suspend fun eachWrite(list: List<LibraryImage>, f: suspend (DarktableEngine, LibraryImage) -> Unit): String? {
        if (AppHost.engineReady() == null) return AppText.get(R.string.lib_engine_not_started)
        closeIfOpen(list)
        var error: String? = null
        val done = ArrayList<LibraryImage>()
        for (r in list) {
            try {
                withContext(Dispatchers.IO) { File(r.xmpPath).parentFile?.mkdirs() }
                AppHost.controller.withEngine { e -> f(e, r) }
                done += r
            } catch (e: Exception) {
                error = "${r.fileName}: ${problem(e)}"
                break
            }
        }
        for (d in done.map { File(it.folder) to it.source }.distinct())
            scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(d.first, d.second) } } }
        for (r in done) Lpl.host.edited(item(r))
        val note = error ?: if (list.size > 1) AppText.get(R.string.lib_done_images, list.size) else null
        publish(note)
        return note
    }

    /**
     * Brief X4: what [rewriteTags] did: [written] photos got their new tags; [guarded] kept theirs because their sidecar
     * failed the version guard (a newer darktable's: never rewritten, CLAUDE.md rule 4); [error]: the first other problem
     * (the photos after it were not tried).
     */
    data class TagWrite(val written: Int, val guarded: Int, val error: String?)

    /**
     * Brief X4: the tags of each photo of [list] become [f] of them (attach, detach, rename, delete across the library),
     * written through darktable's XMP writer (dtb_metadata_set: darktable's own tags stay; the RAW is only read; the open
     * darkroom photo is written through its session, so it stays open). Photos whose tags do not change are not touched.
     */
    suspend fun rewriteTags(list: List<LibraryImage>, f: (List<String>) -> List<String>): TagWrite {
        if (AppHost.engineReady() == null) return TagWrite(0, 0, AppText.get(R.string.lib_engine_not_started))
        var guarded = 0
        var error: String? = null
        val done = ArrayList<LibraryImage>()
        for (r in list) {
            val tags = f(r.tags)
            if (tags == r.tags) continue
            try {
                withContext(Dispatchers.IO) { File(r.xmpPath).parentFile?.mkdirs() }
                val values = kotlinx.serialization.json.buildJsonObject {
                    put("tags", kotlinx.serialization.json.JsonArray(tags.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                }
                AppHost.controller.withEngine { e -> e.metadataSet(r.path, r.xmpPath, values) }
                done += r
            } catch (e: EngineException) {
                if (e.error == EngineError.READ_ONLY) guarded++ else { error = "${r.fileName}: ${problem(e)}"; break }
            } catch (e: Exception) {
                error = "${r.fileName}: ${problem(e)}"; break
            }
        }
        for (d in done.map { File(it.folder) to it.source }.distinct())
            scanLock.withLock { withContext(Dispatchers.IO) { runCatching { scanner.scan(d.first, d.second) } } }
        for (r in done) Lpl.host.edited(item(r))
        publish(null)
        return TagWrite(done.size, guarded, error)
    }

    /**
     * Brief X9: geotagging's writes (location, date/time): [values] of each photo given to dtb_metadata_set (darktable's
     * XMP writer; the RAW is only read, a newer darktable's sidecar is refused); null values leave a photo as it is.
     */
    suspend fun metadataEach(list: List<LibraryImage>, values: suspend (DarktableEngine, LibraryImage) -> kotlinx.serialization.json.JsonObject?): String? =
        eachWrite(list) { e, r -> values(e, r)?.let { e.metadataSet(r.path, r.xmpPath, it) } }

    /** desktop's rotate CCW (0), CW (1) and reset rotation (2): a flip item in each photo's history (dtb_image_flip) */
    suspend fun rotate(list: List<LibraryImage>, cw: Int): String? = eachWrite(list) { e, r -> e.imageFlip(r.path, r.xmpPath, cw) }

    /** desktop's monochrome / color of the metadata tab (dtb_metadata_set "monochrome") */
    suspend fun monochrome(list: List<LibraryImage>, on: Boolean): String? =
        eachWrite(list) { e, r -> e.metadataSet(r.path, r.xmpPath, kotlinx.serialization.json.buildJsonObject { put("monochrome", kotlinx.serialization.json.JsonPrimitive(on)) }) }

    /** desktop's "write sidecar files": each photo's sidecar written again by darktable's writer (one is made where there is none) */
    suspend fun writeSidecars(list: List<LibraryImage>): String? =
        eachWrite(list) { e, r -> e.metadataSet(r.path, r.xmpPath, kotlinx.serialization.json.buildJsonObject { }) }

    /** desktop's "load sidecar file…": [source]'s history replaces each photo's (dtb_sidecar_load) */
    suspend fun loadSidecar(list: List<LibraryImage>, source: File): String? = eachWrite(list) { e, r -> e.sidecarLoad(r.path, r.xmpPath, source.path) }

    /** what darktable holds of [r]'s metadata (dtb_metadata_get) */
    suspend fun metaOf(r: LibraryImage): PhotoMeta? {
        if (AppHost.engineReady() == null) return null
        val o = runCatching { AppHost.controller.bg("lighttable information") { e -> e.metadataGet(r.path, r.xmpPath) } }.getOrNull() ?: return null
        return X2Json.meta(o)
    }

    /** desktop's metadata "paste" of [src] onto each photo of [list] */
    suspend fun pasteMeta(list: List<LibraryImage>, src: PhotoMeta, what: MetaWhat,
                          mode: MetaMode, visible: Set<String>): String? =
        eachWrite(list) { e, r ->
            val target = X2Json.meta(e.metadataGet(r.path, r.xmpPath))
            val change = MetadataCopy.paste(src, target, what, mode, visible)
            if (!change.isEmpty) e.metadataSet(r.path, r.xmpPath, X2Json.change(change))
        }

    /** desktop's metadata "clear" */
    suspend fun clearMeta(list: List<LibraryImage>, what: MetaWhat, visible: Set<String>): String? {
        val change = MetadataCopy.clear(what, visible)
        if (change.isEmpty) return null
        return eachWrite(list) { e, r -> e.metadataSet(r.path, r.xmpPath, X2Json.change(change)) }
    }

    /** the metadata editor's fields shared by [list] (null: the photos differ), read from darktable (up to [max] photos) */
    suspend fun sharedFields(list: List<LibraryImage>, max: Int = 50): Map<String, String?>? {
        if (list.isEmpty() || list.size > max || AppHost.engineReady() == null) return null
        val metas = list.map { metaOf(it) ?: return null }
        return MetadataCopy.FIELDS.associateWith { k -> metas.map { it.fields[k].orEmpty() }.distinct().singleOrNull() }
    }

    /** desktop's "refresh EXIF": each photo's EXIF read again from its file into the library */
    suspend fun refreshExif(list: List<LibraryImage>): String? {
        withContext(Dispatchers.IO) {
            scanLock.withLock {
                for (path in list.map { it.path }.distinct()) {
                    val e = runCatching { AndroidExif.read(File(path)) }.getOrNull()
                    for (row in index.all().filter { it.path == path }) index.put(row.copy(
                        dateTaken = e?.dateTaken ?: row.dateTaken, camera = e?.camera ?: row.camera, lens = e?.lens ?: row.lens,
                        focalLength = e?.focalLength ?: row.focalLength, aperture = e?.aperture ?: row.aperture,
                        exposureTime = e?.exposureTime ?: row.exposureTime, iso = e?.iso ?: row.iso,
                        width = e?.width ?: row.width, height = e?.height ?: row.height, exifRead = e != null || row.exifRead))
                }
            }
        }
        val note = AppText.get(R.string.x2_exif_refreshed, list.size)
        publish(note)
        return note
    }

    /** desktop's "group" (the first photo's group takes the others) and "ungroup" */
    suspend fun group(list: List<LibraryImage>, join: Boolean): String? {
        withContext(Dispatchers.IO) {
            scanLock.withLock {
                val paths = list.map { it.path }.distinct()
                val now = index.groups()
                index.setGroups(if (join) Grouping.group(paths, now) else Grouping.ungroup(paths, now))
            }
        }
        val note = AppText.get(if (join) R.string.x2_grouped else R.string.x2_ungrouped, list.map { it.path }.distinct().size)
        publish(note)
        return note
    }

    /** the group's leader of every grouped photo (for image information's group id) */
    fun groups(): Map<String, String> = runCatching { index.groups() }.getOrDefault(emptyMap())

    /**
     * Desktop's "copy…" and "move…": each photo's file and its versions' sidecars to [dest] ([FileTransfer]); a file there
     * is never overwritten. Move removes the originals once their copies are complete (same sizes), and their rows leave
     * the library. The destination is read (and added to the library when it is outside every library folder). Only
     * reads the RAW (CLAUDE.md rule 4): its bytes are copied to a new file.
     */
    suspend fun transfer(list: List<LibraryImage>, dest: File, move: Boolean): String? {
        if (!allFilesAccess()) return AppText.get(R.string.lib_needs_access)
        if (move) closeIfOpen(list)
        val paths = list.map { it.path }.toSet()
        val result = withContext(Dispatchers.IO) {
            scanLock.withLock {
                val rows = index.all().filter { it.path in paths }
                val plan = FileTransfer.plan(rows, dest, sidecarFolder(dest), move)
                var done = 0
                val left = ArrayList<String>()
                for (item in plan) {
                    val why = item.problem
                    if (why != null) { left += "${File(item.path).name} (${problemWords(why)})"; continue }
                    val ok = runCatching {
                        // a network folder's placeholder: the whole photo first
                        for (st in item.steps) { NetFolders.prepare(st.from.path); st.to.parentFile?.mkdirs(); st.from.copyTo(st.to, overwrite = false) }
                        item.steps.all { st -> st.to.length() == st.from.length() }
                    }.getOrDefault(false)
                    if (!ok) { left += "${File(item.path).name} (${AppText.get(R.string.x2_copy_failed)})"; continue }
                    if (move) {
                        for (st in item.steps) runCatching { st.from.delete() }
                        NetFolders.afterDelete(item.steps.map { it.from.path })
                        index.deletePhoto(item.path)
                    }
                    done++
                }
                if (index.folders().none { dest.path == it || dest.path.startsWith("$it/") }) index.addFolder(dest.path)
                runCatching { scanner.scan(dest, PhotoSourceKind.Folder) }
                done to left
            }
        }
        val (done, left) = result
        val note = AppText.get(if (move) R.string.x2_moved else R.string.x2_copied, done, dest.name) +
            if (left.isEmpty()) "" else " " + AppText.get(R.string.x2_left_out, left.joinToString(", "))
        publish(note)
        return note
    }

    private fun problemWords(p: FileTransfer.Problem): String = when (p) {
        FileTransfer.Problem.EXISTS -> AppText.get(R.string.x2_exists)
        FileTransfer.Problem.SAME_FOLDER -> AppText.get(R.string.x2_same_folder)
        FileTransfer.Problem.MISSING -> AppText.get(R.string.x2_missing)
        FileTransfer.Problem.NOT_MOVABLE -> AppText.get(R.string.x2_not_movable)
    }

    /** image information from the engine for [r] ([DETAIL_KEYS] keys, values as shown) */
    suspend fun details(r: LibraryImage): Map<String, String?> {
        val out = LinkedHashMap<String, String?>()
        out["image id"] = r.id.toString()
        val groups = groups()
        val leader = groups[r.path]
        out["group id"] = if (leader == null && r.path !in groups.values) r.id.toString()
            else (index.get(leader ?: r.path, 0)?.id ?: r.id).toString()
        if (AppHost.engineReady() == null) return out
        val d = runCatching { AppHost.controller.bg("lighttable information") { e -> e.imageDetails(r.path, r.xmpPath) } }.getOrNull()
        val m = runCatching { AppHost.controller.bg("lighttable information") { e -> e.metadataGet(r.path, r.xmpPath) } }.getOrNull()
        if (d != null) out.putAll(X2Json.details(d))
        if (m != null) {
            val meta = X2Json.meta(m)
            for (k in listOf("creator", "publisher", "rights", "notes", "version_name", "preserved_filename"))
                out[k.replace('_', ' ')] = meta.fields[k]?.ifBlank { null }
        }
        return out
    }

    /** the metadata editor's preferences (dtb_metadata_fields), by field key */
    suspend fun metadataPrefs(): Map<String, MetaFieldPref> {
        if (AppHost.engineReady() == null) return emptyMap()
        val a = runCatching { AppHost.controller.bg("lighttable information") { e -> e.metadataFields() } }.getOrNull() ?: return emptyMap()
        return X2Json.prefs(a)
    }

    suspend fun setMetadataPref(key: String, p: MetaFieldPref): String? {
        val tag = MetadataCopy.TAGNAMES[key] ?: return null
        if (AppHost.engineReady() == null) return AppText.get(R.string.lib_engine_not_started)
        return try { AppHost.controller.withEngine { e -> e.metadataFieldSet(tag, p.visible, p.private) }; null } catch (e: Exception) { problem(e) }
    }

    // ------------------------------------------------------------------ thumbnails

    private val thumbDir get() = File(app.cacheDir, "library-thumbs")

    private fun thumbFile(img: LibraryImage, xmp: File) = File(thumbDir, hash(ThumbCachePolicy.key(
        img.path, img.version, if (xmp.isFile) xmp.lastModified() else 0L, if (xmp.isFile) xmp.length() else 0L, File(img.path).lastModified())) + ".jpg")

    /** A thumbnail and whether it is the final one (brief P9d: an edited photo's placeholder is not; ask again later). */
    class Thumb(val bitmap: Bitmap?, val final: Boolean)

    suspend fun thumbnail(img: LibraryImage): Bitmap? = thumbnailResult(img).bitmap

    /**
     * A thumbnail of [img]: the embedded preview for a photo without history (fast); for an edited one the engine's
     * picture of the current edit, rendered in the background. Cached on disk keyed by the files as they are now (path,
     * version, the sidecar's time and size, the photo's time: [ThumbCachePolicy]), not by the index row, which can lag
     * behind the files after an edit; whether the photo is edited is read from the sidecar itself. When the engine cannot
     * render yet (it starts after the list), the embedded preview is only a placeholder: it is not kept, and [Thumb.final]
     * is false so the caller asks again. The cache is kept under the size set in Settings › library.
     */
    suspend fun thumbnailResult(img: LibraryImage): Thumb = withContext(Dispatchers.IO) {
        val xmp = File(img.xmpPath)
        val f = thumbFile(img, xmp)
        // brief X8b: desktop's "enable disk backend for thumbnail cache" (on by default); off, thumbnails stay in memory only
        val disk = AppHost.settings.values.value.desktop.diskBackend
        if (!disk) thumbMemory.get(f.name)?.let { return@withContext Thumb(it, true) }
        if (disk && f.isFile) BitmapFactory.decodeFile(f.path)?.let { f.setLastModified(System.currentTimeMillis()); return@withContext Thumb(it, true) }
        val edited = if (xmp.isFile) runCatching { XmpReader.read(xmp)?.edited }.getOrNull() ?: img.edited else false
        val engine = if (edited) rendered(img) else null
        val bmp = engine ?: embedded(File(img.path))
        if (bmp != null && ThumbCachePolicy.mayStore(edited, engine != null)) {
            if (disk) {
                thumbDir.mkdirs()
                runCatching { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, it) } }
                trimThumbs()
            } else thumbMemory.put(f.name, bmp)
        }
        Thumb(bmp, ThumbCachePolicy.isFinal(edited, engine != null))
    }

    private fun embedded(raw: File): Bitmap? = uprightThumbnail(raw)

    /**
     * Brief P8c: the embedded preview (or the small decode) turned by the file's EXIF orientation, as darktable
     * turns the photo (its flip module, "auto", reads the same tag): BitmapFactory and the EXIF thumbnail give
     * the stored, unturned pixels.
     */
    fun uprightThumbnail(raw: File): Bitmap? {
        val bytes = AndroidExif.embeddedPreview(raw)
        // a network folder's JPEG or PNG without an embedded preview: the file itself is needed
        if (bytes == null && NetFolders.isPlaceholder(raw) && raw.length() < 64L shl 20) runCatching { NetFolders.prepare(raw.path) }
        val bmp = (if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null)
            ?: (if (raw.length() < 64L shl 20) decodeSmall(raw) else null) ?: return null
        return AndroidExif.upright(bmp, AndroidExif.orientation(raw))
    }

    /** A JPEG, PNG or WebP without an embedded preview: decoded at a small size. */
    private fun decodeSmall(f: File): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= THUMB_SIZE) s *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }.getOrNull()

    /** The engine's picture of the photo's current edit; null when the engine is not ready or cannot render it. */
    private suspend fun rendered(img: LibraryImage, size: Int = THUMB_SIZE): Bitmap? {
        if (AppHost.engineReady(10_000) == null) return null
        return runCatching {
            val pic = AppHost.controller.withPhotoSession(img.path, img.xmpPath) { e -> e.renderPreview(size) } ?: return null
            // the darkroom's filmstrip shows the same picture (brief P9d)
            if (size == THUMB_SIZE) runCatching { AppHost.thumbs.store(item(img), pic) }
            val px = IntArray(pic.width * pic.height)
            val b = pic.rgba
            for (i in px.indices) px[i] = (0xFF shl 24) or ((b[i * 4].toInt() and 0xFF) shl 16) or ((b[i * 4 + 1].toInt() and 0xFF) shl 8) or (b[i * 4 + 2].toInt() and 0xFF)
            Bitmap.createBitmap(px, pic.width, pic.height, Bitmap.Config.ARGB_8888)
        }.getOrNull()
    }

    /**
     * P12b: the lighttable's full-screen preview: [img] at most [maxPx] on its long side. A JPEG, PNG, WebP or HEIF without
     * an edit is decoded from the file (fast); a raw, or any edited photo, is rendered by the engine with its current edit
     * (as desktop darktable's full preview). Kept in memory for the last few photos ([cachedPicture]); null when neither
     * works (the caller keeps the thumbnail).
     */
    suspend fun fullPicture(img: LibraryImage, maxPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val k = fullKey(img, maxPx)
        fullCache.get(k)?.let { return@withContext it }
        // brief X8b: desktop's "enable disk backend for full preview cache" (off by default): kept as files too
        val diskFull = AppHost.settings.values.value.desktop.diskBackendFull
        val file = File(fullDir, hash(k) + ".jpg")
        if (diskFull && file.isFile) BitmapFactory.decodeFile(file.path)?.let { file.setLastModified(System.currentTimeMillis()); fullCache.put(k, it); return@withContext it }
        fullPictureMade(img, maxPx, k)?.also { bmp ->
            if (diskFull) runCatching {
                fullDir.mkdirs()
                file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, THUMB_QUALITY, it) }
                trimFull()
            }
        }
    }

    private val fullDir get() = File(app.cacheDir, "library-full")

    /** the full preview files kept under the thumbnail cache's size limit as well (oldest first out) */
    private fun trimFull() {
        val limit = AppHost.settings.values.value.thumbnailCacheMb.toLong() shl 20
        val files = fullDir.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) { if (total <= limit) break; total -= f.length(); f.delete() }
    }

    /** brief X8b: thumbnails while the disk backend is off (desktop keeps its memory cache either way) */
    private val thumbMemory = object : android.util.LruCache<String, Bitmap>(THUMB_MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private suspend fun fullPictureMade(img: LibraryImage, maxPx: Int, k: String): Bitmap? = withContext(Dispatchers.IO) {
        val xmp = File(img.xmpPath)
        val edited = if (xmp.isFile) runCatching { XmpReader.read(xmp)?.edited }.getOrNull() ?: img.edited else false
        val raw = File(img.path)
        if (!edited && raw.extension.lowercase() in PLAIN_PICTURES) runCatching { NetFolders.prepare(raw.path) }
        val bmp = (if (!edited && raw.extension.lowercase() in PLAIN_PICTURES) decodeAt(raw, maxPx) else null) ?: rendered(img, maxPx)
        bmp?.also { fullCache.put(k, it) }
    }

    /** P12b: [fullPicture]'s picture if it is still in memory (shown at once, without a wait). */
    fun cachedPicture(img: LibraryImage, maxPx: Int): Bitmap? = fullCache.get(fullKey(img, maxPx))

    private fun fullKey(img: LibraryImage, maxPx: Int) =
        "${img.key}#${File(img.xmpPath).lastModified()}#${File(img.path).lastModified()}#$maxPx"

    private val fullCache = object : android.util.LruCache<String, Bitmap>(FULL_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** P12b: a JPEG, PNG, WebP or HEIF decoded at about [maxPx] (the power-of-two step at or above it), upright. */
    private fun decodeAt(f: File, maxPx: Int): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        AndroidExif.upright(bmp, AndroidExif.orientation(f))
    }.getOrNull()

    private fun trimThumbs() {
        val limit = AppHost.settings.values.value.thumbnailCacheMb.toLong() shl 20
        val files = thumbDir.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) { if (total <= limit) break; total -= f.length(); f.delete() }
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private const val THUMB_SIZE = 384
    /** P12b: the files [fullPicture] decodes itself when they have no edit */
    private val PLAIN_PICTURES = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")
    /** P12b: memory for the full-screen preview's pictures (about four photos of a phone's screen) */
    private const val FULL_CACHE_BYTES = 64 shl 20
    /** brief X8b: memory for thumbnails while the disk backend is off (about 300 thumbnails of 384 px) */
    private const val THUMB_MEMORY_BYTES = 128 shl 20
    private const val THUMB_QUALITY = 85
}
