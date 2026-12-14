// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.Delivered
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.LutHost
import app.dtandroid.darkroom.PhotoSource
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.VersionHost
import app.dtandroid.darkroom.ui.ServerLine
import app.dtandroid.sidecars.LutFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/*
 * Brief P9b: the plain build ("darktable"): darktable without LightPhotoLibrary. The darktable side (src/main) reaches
 * the add-on only through [Lpl.host], [LplVm] and the add-on's pages; here they are an add-on that is never there, so
 * nothing of LightPhotoLibrary shows and nothing of it runs. The lpl build defines the same names in src/lpl.
 */

/** The plain build has no LightPhotoLibrary add-on. */
object Lpl {
    /** this build carries no LightPhotoLibrary add-on */
    const val included = false

    val host: LplHost get() = NoLpl
}

/** [LplHost] without LightPhotoLibrary: always off, no photos, no servers; the LUT folder is darktable's own. */
object NoLpl : LplHost {
    override val enabled: StateFlow<Boolean> = MutableStateFlow(false)
    override fun init() {}
    override fun setOn(on: Boolean) { if (on) throw IOException("LightPhotoLibrary is not included in this build") }

    override val status: StateFlow<LplStatus> = MutableStateFlow(LplStatus())
    override fun isLpl(item: SeriesItem) = false
    override fun syncNow(items: List<SeriesItem>) {}
    override fun syncAll() {}
    override fun stopIncoming() {}
    override fun dismissIncoming() {}
    override suspend fun remove(item: SeriesItem, evenUnsynced: Boolean): LplRemove? = null
    override fun edited(item: SeriesItem) {}
    override fun photoRoots(): List<Pair<File, String>> = emptyList()
    override fun nasFolderOf(dir: File): String? = null
    override fun sendNoteOf(dir: File): String? = null
    override val foldersChanged: kotlinx.coroutines.flow.Flow<Unit> = kotlinx.coroutines.flow.emptyFlow()
    override suspend fun backfillFolders(): Int = 0
    override fun photosOnPhone(): List<SeriesItem> = emptyList()
    override var onArrived: ((File, String) -> Unit)? = null

    override fun servers(): List<ServerLine> = emptyList()
    override fun hasServer() = false
    override val autoSync: StateFlow<Boolean> = MutableStateFlow(false)
    override fun setAutoSync(on: Boolean) {}

    /** every photo is a local one (the defaults of [VersionHost]) */
    override val versions: VersionHost = object : VersionHost {}

    /** every photo is on the phone */
    override val source: PhotoSource = object : PhotoSource {
        override suspend fun prepare(item: SeriesItem, progress: (String, Float?) -> Unit): SeriesItem = item
    }

    /** lut 3D's folder, the same one the engine is told (AppEngine: files/lpl/luts, its name kept from P6b) */
    private val lutFolder by lazy { LutFolder(File(AppHost.app.filesDir, "lpl/luts"), File(AppHost.app.filesDir, "lpl/luts-marks.json")) }

    override val luts: LutHost = object : LutHost {
        override val folder get() = lutFolder
        override fun pickFromPhone(subfolder: String) { AppHost.pickLuts?.invoke(subfolder) }
        override fun onServer(path: String) = false
        override suspend fun fetch(path: String): String? = "LightPhotoLibrary is not included in this build"
    }

    override fun attachDarkroom(c: DarkroomController) {}
    override fun photoFolder(item: SeriesItem): File? = null
    override fun writeIfHeld(item: SeriesItem, what: String, write: (File) -> Unit) {}
    override fun syncText(item: SeriesItem): String? = null
    override suspend fun syncOne(item: SeriesItem) = "LightPhotoLibrary is not included in this build"
    override fun leavingDarkroom(item: SeriesItem?) = AutoCloseable {}
    override suspend fun afterDarkroom() {}
    override fun foreground() {}
    override fun pausing() {}
    override fun background() {}

    override suspend fun sendExport(item: SeriesItem, name: String, file: File, progress: (Float) -> Unit): Delivered =
        throw IOException("LightPhotoLibrary is not included in this build")
    override fun exportOffer(item: SeriesItem?): LplOffer = LplOffer.Hidden
    override val exportOfferChanges: Flow<Int> = emptyFlow()
    override fun webAddress(item: SeriesItem): String? = null
}

/** The view model's LightPhotoLibrary part: the calls the darktable side makes, doing nothing. */
@Suppress("UNUSED_PARAMETER")
class LplVm(vm: AppViewModel) {
    /** where "back" on the (never shown) server page goes */
    val serverReturn: Screen = Screen.GRID
    fun start() {}
    fun refreshThumbs() {}
    /** the link is not declared by this build's manifest; one that comes anyway is ignored */
    fun handOffLink(link: String) {}
    fun cancelHandOff() {}
    fun refreshBattery() {}
    fun showServerForm() {}
    fun openServerFromSettings(key: String?) {}
    fun openServerFromSetup() {}
    fun setAutoSync(on: Boolean) {}
}

/** Never shown in this build (no server form, no hand-off link). */
@Composable
@Suppress("UNUSED_PARAMETER")
fun ServerScreen(vm: AppViewModel) {}

@Composable
@Suppress("UNUSED_PARAMETER")
fun HandOffScreen(vm: AppViewModel) {}

/** No shared styles, presets or layouts from LightPhotoLibrary. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun lplSharedBanner(vm: AppViewModel): (@Composable () -> Unit)? = null

@Composable
@Suppress("UNUSED_PARAMETER")
fun BoxScope.LplReviewOverlay(vm: AppViewModel) {}

/** Settings › LUT files: the phone's LUT folder only (add, remove). */
@Composable
fun LutFilesPage(vm: AppViewModel) = Page {
    // owner, 13 Dec 2026: the LUT 3D root folder: the chosen one (null: the app's own) and why a folder is not used
    val prefs by AppHost.settings.values.collectAsState()
    val chosen = prefs.lutFolder
    val folderProblem by AppLutFolder.problem.collectAsState()
    val folder = NoLpl.luts.folder
    val version by folder.version.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(emptyList<app.dtandroid.sidecars.LutFile>()) }
    LaunchedEffect(version) { files = withContext(Dispatchers.IO) { folder.files() } }
    app.dtandroid.darkroom.ui.LutFilesScreen(
        app.dtandroid.darkroom.ui.LutFilesUi(files, files.sumOf { it.size }, message = message,
            folder = chosen ?: folder.root.path, folderDefault = chosen == null, folderProblem = folderProblem),
        onRemove = { p -> message = if (folder.remove(p)) "removed $p from this phone" else "$p could not be removed" },
        onResolve = { _, _ -> },
        onAdd = { AppHost.pickLuts?.invoke("") },
        onSync = {},
        onChooseFolder = { AppHost.pickLutFolder?.invoke() },
        onDefaultFolder = { AppLutFolder.backToDefault() },
        onAllFilesAccess = { AppHost.askAllFiles?.invoke() },
        onBack = { vm.show(Screen.SETTINGS) },
    )
}
