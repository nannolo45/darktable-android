// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.ui.res.stringResource
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import app.dtandroid.darkroom.AppLanguage
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.HostKind
import app.dtandroid.darkroom.ui.DarkroomScreen
import app.dtandroid.darkroom.ui.ImportFiles
import app.dtandroid.darkroom.ui.LayoutFiles
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding

/**
 * The app on the real engine (brief P2b): start (unpack and start the engine), the working folder,
 * the darkroom and (brief P8a) one settings page. Photos come in through Android's file picker and go out through
 * its save dialog; the app needs no storage permission.
 *
 * Brief P2e: photos also come from LightPhotoLibrary: the `lpldt://edit` link (VIEW, BROWSABLE) opens
 * them, the working set lists them, and while this activity is in the foreground the app heartbeats
 * to the server and carries out its jobs. One window (launchMode singleTask): a link that arrives
 * while the app is open reaches it through [onNewIntent].
 */
class MainActivity : ComponentActivity() {
    /** public for the instrumented tests (brief P2e), which drive the app through it */
    val vm: AppViewModel by viewModels()

    /** every folder picker: PFM's chooser when it is installed and wanted, else Android's (see [PickFolder]) */
    private val folderPicker = PickFolder { runCatching { AppHost.settings.values.value.pickWithPfm }.getOrDefault(true) }

    /** one or several photos, optionally with their .xmp files */
    private val openPhotos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.import(uris) }

    private val exportJpeg = registerForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }

    private val saveXmp = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.saveXmpTo(uri)
    }

    /**
     * Brief P8a: "add folder…": Android's folder picker; with all files access the folder is read in place (its tree
     * address becomes a path: `primary:DCIM/Camera` is `/storage/emulated/0/DCIM/Camera`, another volume `/storage/<id>/…`).
     */
    private val pickFolder = registerForActivityResult(folderPicker) { uri ->
        if (uri == null) return@registerForActivityResult
        // a folder without a phone path (a network folder from PFM): read in place through its provider (NetFolders)
        if (treePath(uri) == null) {
            vm.libraryNote(AppText.get(R.string.net_folder_reading))
            AppEngine.scope.launch(Dispatchers.IO) {
                val shadow = runCatching { NetFolders.add(uri) }.getOrNull()
                if (shadow == null) vm.libraryNote(AppText.t("this folder cannot be read in place: pick a folder of the phone's storage or a memory card"))
                else AppLibrary.addFolder(shadow)
            }
            return@registerForActivityResult
        }
        val path = treePath(uri)
        if (path == null || !java.io.File(path).isDirectory) { vm.libraryNote(AppText.t("this folder cannot be read in place: pick a folder of the phone's storage or a memory card")); return@registerForActivityResult }
        AppLibrary.addFolder(path)
    }

    /**
     * P10h: the export's folder ("this device"): Android's folder picker; the app keeps its permission to write there, and the
     * export settings keep the folder's address.
     */
    private val pickExportFolder = registerForActivityResult(folderPicker) { uri ->
        if (uri == null) return@registerForActivityResult
        val kept = runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.isSuccess
        if (kept) vm.controller.exports.setFolder(uri.toString())
    }

    private fun treePath(uri: Uri): String? = PickFolder.treePath(uri)

    /** Brief P8a: Android's page for "all files access" (the app is not on Google Play, PLAN.md 1). */
    fun askAllFilesAccess() {
        if (android.os.Build.VERSION.SDK_INT < 30) { vm.libraryNote(AppText.t("Android 10 has no \"all files access\": photos are copied into the app")); return }
        val i = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        try { startActivity(i) } catch (e: ActivityNotFoundException) { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    /** Brief P9k: desktop's "update path to files…": the folder picker, for the library folder in [updatingPath]. */
    private var updatingPath: String? = null
    private val pickNewPath = registerForActivityResult(folderPicker) { uri ->
        val old = updatingPath ?: return@registerForActivityResult
        updatingPath = null
        if (uri == null) return@registerForActivityResult
        val path = treePath(uri)
        if (path == null || !java.io.File(path).isDirectory) { vm.libraryNote(AppText.t("this folder cannot be read in place: pick a folder of the phone's storage or a memory card")); return@registerForActivityResult }
        AppLibrary.updatePath(old, path)
    }

    fun updateFolderPath(old: String) {
        if (!AppLibrary.allFilesAccess()) { askAllFilesAccess(); return }
        updatingPath = old
        pickNewPath.launch(null)
    }

    /**
     * Brief X2: desktop's "copy…" and "move…" of the lighttable: Android's folder picker for the destination (read and
     * written in place, so all files access is needed), then [AppLibrary.transfer].
     */
    private var transferring: Pair<List<app.dtandroid.library.LibraryImage>, Boolean>? = null
    private val pickTransferFolder = registerForActivityResult(folderPicker) { uri ->
        val (list, move) = transferring ?: return@registerForActivityResult
        transferring = null
        if (uri == null) return@registerForActivityResult
        val path = treePath(uri)
        if (path == null || !java.io.File(path).isDirectory) { vm.libraryNote(AppText.get(R.string.x2_pick_folder_unreadable)); return@registerForActivityResult }
        AppEngine.scope.launch { AppLibrary.transfer(list, java.io.File(path), move) }
    }

    fun copyMove(list: List<app.dtandroid.library.LibraryImage>, move: Boolean) {
        if (list.isEmpty()) return
        if (!AppLibrary.allFilesAccess()) { askAllFilesAccess(); return }
        transferring = list to move
        pickTransferFolder.launch(null)
    }

    /**
     * Brief X2: desktop's "load sidecar file…": Android's file picker for the .xmp (copied into the app's cache first),
     * then [AppLibrary.loadSidecar] on the photos.
     */
    private var loadingSidecar: List<app.dtandroid.library.LibraryImage>? = null
    private val pickSidecar = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val list = loadingSidecar ?: return@registerForActivityResult
        loadingSidecar = null
        if (uri == null) return@registerForActivityResult
        AppEngine.scope.launch {
            val file = withContext(Dispatchers.IO) {
                readPicked(uri)?.let { (_, bytes) -> java.io.File(cacheDir, "picked-sidecar.xmp").apply { writeBytes(bytes) } }
            }
            if (file == null) vm.libraryNote(AppText.get(R.string.x2_sidecar_unreadable))
            else AppLibrary.loadSidecar(list, file)
        }
    }

    fun loadSidecar(list: List<app.dtandroid.library.LibraryImage>) {
        if (list.isEmpty()) return
        loadingSidecar = list
        pickSidecar.launch(arrayOf("*/*"))
    }

    /** Brief ai-tab-parity: settings › AI › "import from file…": a .dtmodel through Android's picker (desktop's file chooser). */
    private val pickModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) AiModels.importFile(uri)
    }

    /** Brief X9: geotagging's "apply GPX track file…": a GPX file through Android's picker. */
    private val pickGpx = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        AppEngine.scope.launch {
            val picked = withContext(Dispatchers.IO) { readPicked(uri, X9Host.MAX_GPX_BYTES) }
            X9Host.gpx(picked?.first ?: "GPX", picked?.second?.decodeToString())
        }
    }

    /** Brief X4: the tag dictionary's "import…": a tag file (darktable's / Lightroom's keyword text) through Android's picker. */
    private val pickTagFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        AppEngine.scope.launch {
            val text = withContext(Dispatchers.IO) { readPicked(uri)?.second?.decodeToString() }
            if (text == null) AppTags.note(getString(R.string.x4_import_unreadable)) else AppTags.importText(text)
        }
    }

    /** Brief X4: the tag dictionary's "export…": Android's "save as" for the tag file. */
    private val saveTagFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@registerForActivityResult
        val (text, n) = AppTags.exportText()
        val ok = runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess
        AppTags.note(if (ok) getString(R.string.x4_exported, n, displayName(uri)) else getString(R.string.x4_export_failed))
    }

    /** Brief X4: the darkroom's "tagging…": the tag dictionary page for the open photo (when it is in the library). */
    private fun printCurrent() {
        val item = vm.controller.state.value.current
        X9Host.openPrint(listOfNotNull(item?.let { AppLibrary.index.get(it.rawPath, it.version) }))
    }

    private fun tagCurrent() {
        val item = vm.controller.state.value.current
        AppTags.open(listOfNotNull(item?.let { AppLibrary.index.get(it.rawPath, it.version) }))
    }

    fun addFolder() {
        if (!AppLibrary.allFilesAccess()) { askAllFilesAccess(); return }
        pickFolder.launch(null)
    }

    /** brief P3b: .dtstyle and .dtpreset files (one or many) through Android's file picker, no storage permission */
    private val importStyles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val work = cacheDir
        AppEngine.scope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> readPicked(uri) } }
            vm.controller.stylesPresets.import(files, work)
        }
    }

    /** brief P6b: LUT files (.cube, .3dl, .png) through Android's picker, copied into the LUT folder's [lutSubfolder] */
    private var lutSubfolder = ""
    private val importLuts = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val sub = lutSubfolder
        AppEngine.scope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> readPicked(uri, app.dtandroid.sidecars.LutPaths.MAX_BYTES.toInt()) } }
            vm.controller.lut3d.import(files, sub)
            if (files.size < uris.size) vm.controller.lut3d.note(AppText.get(R.string.act_lut_unreadable, uris.size - files.size))
        }
    }

    /**
     * Owner, 13 Dec 2026: settings › LUT files › "choose folder…": the folder picker of "add folder"; the picked folder's
     * path (as the library's folders) goes to [AppLutFolder], which keeps it or says why not.
     */
    private val pickLutFolder = registerForActivityResult(folderPicker) { uri ->
        if (uri == null) return@registerForActivityResult
        AppLutFolder.picked(treePath(uri))
    }

    /** brief X7: ICC profiles (.icc, .icm) through Android's picker, copied into the engine's color/in or color/out */
    private var iccKind = "in"
    private val importIcc = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val kind = iccKind
        AppEngine.scope.launch {
            // printer profiles with tables can be large: 32 MB
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> readPicked(uri, 32 * 1024 * 1024) } }
            vm.controller.icc.import(files, kind)
        }
    }

    /** darktable 5.8: external raster masks' PNG / PFM file through Android's picker, into the photo's .dtdata sidecar */
    private var rasterKey: app.dtandroid.darkroom.InstanceKey? = null
    private val importRaster = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = rasterKey
        if (uri == null || key == null) return@registerForActivityResult
        AppEngine.scope.launch {
            // a 16-bit PNG or a float PFM of a big photo is large: up to 256 MB
            val file = withContext(Dispatchers.IO) { readPicked(uri, 256 * 1024 * 1024) } ?: return@launch
            vm.controller.rasterFile.import(key, file.first, file.second)
        }
    }

    /** brief X8b: .dtpreset files for settings › presets' "import…" */
    private val importPresets = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val work = cacheDir
        AppEngine.scope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> readPicked(uri) } }
            vm.controller.presetsManager.import(files, work)
        }
    }

    private val importFiles = object : ImportFiles {
        override fun pickImport() = importStyles.launch(arrayOf("*/*"))
    }

    /** brief P3b: module layouts (.dtpreset) in and out through the file picker, as in the interface preview */
    private val importLayouts = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        AppEngine.scope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { uri -> readPicked(uri) } }
            vm.controller.layoutEditor.import(files)
        }
    }

    private var pendingLayout: ByteArray? = null

    private val exportLayout = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = pendingLayout ?: return@registerForActivityResult
        pendingLayout = null
        if (uri == null) return@registerForActivityResult
        val ok = runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess
        vm.controller.layoutEditor.message(if (ok) AppText.get(R.string.act_exported, displayName(uri)) else AppText.t("the file could not be written"))
    }

    private val layoutFiles = object : LayoutFiles {
        override fun pickImport() = importLayouts.launch(arrayOf("*/*"))
        override fun export(fileName: String, bytes: ByteArray) {
            pendingLayout = bytes
            exportLayout.launch(fileName)
        }
    }

    /**
     * Brief X5: exported .dtstyle and .dtpreset files: one file through Android's save dialog, several into a folder
     * picked with Android's folder picker (desktop asks for a folder too). No storage permission is needed.
     */
    private var pendingExport: List<Pair<String, ByteArray>> = emptyList()

    private val saveOneExport = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = pendingExport.firstOrNull()
        pendingExport = emptyList()
        if (uri == null || f == null) return@registerForActivityResult
        val ok = runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(f.second) } }.isSuccess
        vm.controller.stylesPresets.setNote(if (ok) AppText.get(R.string.act_exported, displayName(uri)) else AppText.t("the file could not be written"))
    }

    private val saveExportsToFolder = registerForActivityResult(folderPicker) { uri ->
        val files = pendingExport
        pendingExport = emptyList()
        if (uri == null || files.isEmpty()) return@registerForActivityResult
        val written = runCatching {
            val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri, android.provider.DocumentsContract.getTreeDocumentId(uri))
            files.count { (name, bytes) ->
                runCatching {
                    val doc = android.provider.DocumentsContract.createDocument(contentResolver, dir, "application/octet-stream", name)!!
                    contentResolver.openOutputStream(doc, "wt")!!.use { it.write(bytes) }
                }.isSuccess
            }
        }.getOrDefault(0)
        vm.controller.stylesPresets.setNote(AppText.get(app.dtandroid.darkroom.R.string.x5_files_written, written, files.size))
    }

    private val exportSaver = object : app.dtandroid.darkroom.FileSaver {
        override fun save(files: List<Pair<String, ByteArray>>) = runOnUiThread {
            pendingExport = files
            if (files.size == 1) saveOneExport.launch(files[0].first) else saveExportsToFolder.launch(null)
        }
    }

    /** A picked file's name and bytes; null when it cannot be read (or is larger than any style or preset file). */
    private fun readPicked(uri: Uri, max: Int = MAX_IMPORT_BYTES): Pair<String, ByteArray>? = runCatching {
        val out = java.io.ByteArrayOutputStream()
        contentResolver.openInputStream(uri)!!.use { s ->
            val buf = ByteArray(1 shl 16)
            while (out.size() <= max) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n) }
        }
        if (out.size() > max) null else displayName(uri) to out.toByteArray()
    }.getOrNull()

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    private fun appVersion(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

    /** brief P3i: the notification permission of Android 13 and later, asked once, when the first export starts */
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun askNotificationsOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val prefs = getSharedPreferences("export", MODE_PRIVATE)
        if (prefs.getBoolean("asked-notifications", false)) return
        prefs.edit().putBoolean("asked-notifications", true).apply()
        askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onDestroy() {
        AppHost.askNotifications = null
        AppHost.pickLuts = null
        AppHost.pickLutFolder = null
        AppHost.askAllFiles = null
        vm.controller.icc.picker = null
        vm.controller.rasterFile.picker = null
        if (vm.controller.stylesPresets.saver === exportSaver) vm.controller.stylesPresets.saver = null
        super.onDestroy()
    }

    /** brief P9m: Android 10 to 12: the language chosen in the settings (13 and later: Android's per-app language) */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguages.wrap(newBase))
    }

    /** Brief P9m: settings › interface › language: stored, told to Android, and the screen starts again in it. */
    fun chooseLanguage(language: AppLanguage) {
        runCatching { AppHost.settings.update { it.copy(language = language) } }
        AppLanguages.apply(this, language)
        // 10 to 12: the new context is made when the activity starts again; 13 and later: Android starts it again itself
        // (applicationLocales); recreate() covers the versions where the language did not change the configuration
        if (android.os.Build.VERSION.SDK_INT < 33) {
            AppLanguages.useFor(this)
            recreate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // brief P9m: the text built outside the screens, and darktable's own text, in the language of this window
        AppText.use(resources)
        AppLanguages.useFor(this)
        AppEngine.start(this)
        // brief X4: the tag dictionary (its properties go to the engine whenever it is ready)
        AppTags.start()
        // brief P3i: AppHost asks, from its own watch of the export job, when the first export starts
        AppHost.askNotifications = { runOnUiThread { askNotificationsOnce() } }
        // brief P6b: "Add from phone…" in lut 3D's chooser and in Settings › LUT files
        AppHost.pickLuts = { sub -> runOnUiThread { lutSubfolder = sub; importLuts.launch(arrayOf("*/*")) } }
        // owner, 13 Dec 2026: the LUT 3D root folder's picker and Android's "all files access" page, for settings › LUT files
        AppHost.pickLutFolder = { runOnUiThread { pickLutFolder.launch(null) } }
        AppHost.askAllFiles = { runOnUiThread { askAllFilesAccess() } }
        // brief X7: "add ICC profile…" in input and output colour profile
        vm.controller.icc.picker = { kind -> runOnUiThread { iccKind = kind; importIcc.launch(arrayOf("*/*")) } }
        // darktable 5.8: "import PNG or PFM…" in external raster masks
        vm.controller.rasterFile.workDir = cacheDir
        vm.controller.rasterFile.picker = { key -> runOnUiThread { rasterKey = key; importRaster.launch(arrayOf("*/*")) } }
        // brief X5: exported styles and presets go through Android's save dialog / folder picker
        vm.controller.stylesPresets.workDir = cacheDir
        vm.controller.stylesPresets.saver = exportSaver
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        val actions = listOf(
            // brief P8b section 5: kinds, values and visibility for the l1 file menu (other skins list them as before)
            HostAction(AppText.t("sync now"), kind = HostKind.SYNC, value = { vm.currentSyncText() }, shown = { currentIsLpl() }) { syncCurrent() },
            HostAction(AppText.t("open in LightPhotoLibrary"), kind = HostKind.OPEN_IN_LPL, shown = { currentIsLpl() }) { openCurrentInLpl() },
            HostAction(AppText.t("share…"), kind = HostKind.SHARE) { sharePhoto() },
            // brief P3g: "export…" (the export screen) is the darkroom's own menu entry; the JPEG to a chosen file stays
            HostAction(AppText.t("export JPEG to a file…"), kind = HostKind.JPEG_FILE) { exportJpeg.launch(vm.exportName()) },
            HostAction(AppText.t("save XMP…"), kind = HostKind.SAVE_XMP) { saveXmp.launch(vm.xmpName()) },
            // brief X4: desktop's tagging module is in the darkroom's panel too; here it is the tag dictionary page
            HostAction(getString(R.string.x4_menu_tagging), kind = HostKind.TAGGING) { tagCurrent() },
            // brief X9: desktop's print view of the open photo
            HostAction(getString(R.string.x9h_menu_print)) { printCurrent() },
            // brief P10b: neural restore on the open photo (desktop's module is in the darkroom's panel too)
            HostAction(getString(R.string.aij_menu_raw), shown = { aiOffered(AiJobs.Kind.RAW_DENOISE) }) { neuralCurrent(AiJobs.Kind.RAW_DENOISE) },
            HostAction(getString(R.string.aij_menu_denoise), shown = { aiOffered(AiJobs.Kind.DENOISE) }) { neuralCurrent(AiJobs.Kind.DENOISE) },
        )
        // brief P11a: the darkroom's gestures that leave it: back to the lighttable, settings
        vm.controller.onNavAction = { a ->
            when (a) {
                app.dtandroid.darkroom.NavAction.SWITCH_VIEW -> if (vm.screen.value == Screen.DARKROOM) vm.leaveDarkroom()
                app.dtandroid.darkroom.NavAction.SETTINGS -> if (vm.screen.value == Screen.DARKROOM) vm.openSettings()
                else -> {}
            }
        }
        if (savedInstanceState == null) handle(intent)
        // brief P8a: the library index; its folders are checked for new photos when the setting is on
        if (savedInstanceState == null) AppLibrary.onAppOpen()
        // brief P13a: the setup while it was never finished or skipped (a hand-off link opens the server form instead, as
        // before; the setup then shows at the next plain launch)
        if (savedInstanceState == null && intent?.action != Intent.ACTION_VIEW) AppEngine.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (FirstRun.due(this@MainActivity)) runOnUiThread { vm.startFirstRun() }
        }
        setContent {
            // brief PUI2a: the interface skin; a change applies at once, the engine keeps running
            val skin by AppHost.settings.skin.collectAsState()
            // brief P8d item 8: light or dark mode of the skin (follow system reads the system's night mode)
            val prefs by AppHost.settings.values.collectAsState()
            // brief P12a: or mid grey
            val variant = prefs.theme.variant(systemDark = androidx.compose.foundation.isSystemInDarkTheme())
            // brief P11a: the darkroom's photo reads settings › gestures from its controller
            androidx.compose.runtime.SideEffect { vm.controller.gestures = prefs.gestures; vm.controller.showPickedValues = prefs.pickerValues; vm.controller.desktopPrefs = prefs.desktop
                // owner, 20 Dec 2026: the presets menu's built-in presets order is kept as the settings' one
                vm.controller.onDesktopPrefs = { d -> runCatching { AppHost.settings.update { it.copy(desktop = d) } } } }
            // owner, 13 Dec 2026: the "original darktable" skin's variant is desktop's theme
            val desktopTheme = prefs.desktopTheme
            val tokens = remember(skin, variant, desktopTheme) { DtTokens.load(skin, variant, desktopTheme) }
            // brief X8b: desktop's "use system font size" / "font size in points"
            val fontScale = if (prefs.desktop.useSystemFont) null else app.dtandroid.darkroom.FontPoints.scale(false, prefs.desktop.fontSize, 1f)
            DtTheme(tokens, fontScale) {
                val status by AppEngine.status.collectAsState()
                val screen by vm.screen.collectAsState()
                val ready = status as? AppEngine.Status.Ready
                // P10h: what runs in the background, on every screen; the lighttable shows it under its own header
                val jobs = if (ready != null) rememberBackgroundJobs(vm) else emptyList()
                // P10h: the export screen's "choose a folder…" opens Android's folder picker of this activity
                androidx.compose.runtime.DisposableEffect(ready != null) {
                    if (ready != null) vm.controller.exports.pickFolder = { pickExportFolder.launch(null) }
                    onDispose { if (ready != null) vm.controller.exports.pickFolder = null }
                }
                val jobsLine = ready != null && screen != Screen.GRID && screen != Screen.CRASH_LOG && jobs.isNotEmpty()
                // owner, 20 Dec 2026: a newer build on GitHub (the check when the app opened), over the lighttable
                val updates by AppUpdates.state.collectAsState()
                val updateOffer = updates.offer
                val updateLine = ready != null && screen == Screen.GRID && updates.banner && updateOffer != null
                val topLine = jobsLine || updateLine
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                if (jobsLine) app.dtandroid.darkroom.ui.JobsStrip(jobs,
                    androidx.compose.ui.Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars))
                if (updateLine && updateOffer != null) app.dtandroid.darkroom.ui.UpdateBanner(AppUpdates.bannerText(updateOffer),
                    onInstall = { AppUpdates.install(this@MainActivity) }, onLater = { AppUpdates.later(this@MainActivity) },
                    news = AppUpdates.newsLines(updateOffer),
                    modifier = if (jobsLine) androidx.compose.ui.Modifier
                        else androidx.compose.ui.Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.statusBars))
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f).fillMaxWidth()
                    .then(if (topLine) androidx.compose.ui.Modifier.consumeWindowInsets(androidx.compose.foundation.layout.WindowInsets.statusBars)
                        else androidx.compose.ui.Modifier)) {
                // brief P13a part B: the guided tours, over the lighttable and the darkroom
                TourLayer(vm, screen, ready != null) {
                when {
                    screen == Screen.CRASH_LOG -> CrashLogPage(onCopy = { copyText(it) }, onBack = { if (ready == null) vm.show(Screen.GRID) else vm.show(Screen.SETTINGS) })
                    ready == null -> StartScreen(status, onRetry = { AppEngine.retry(this@MainActivity) }, onCrashLog = { vm.show(Screen.CRASH_LOG) },
                        // owner, 21 Dec 2026: "check now" and "download and install" when the engine did not start
                        update = AppUpdates.ui(this@MainActivity, updates),
                        onCheckUpdate = { AppUpdates.check(this@MainActivity) }, onInstallUpdate = { AppUpdates.install(this@MainActivity) })
                    // brief P8a-2: the lighttable (direction B)
                    screen == Screen.GRID -> LighttablePage(vm, onAddFolder = { addFolder() }, onCopyIn = { openPhotos.launch(arrayOf("*/*")) }, onUpdateFolderPath = { updateFolderPath(it) },
                        onImportStyles = { importStyles.launch(arrayOf("*/*")) }, onOpenInLpl = { address -> openInLpl(address) },
                        onCopyMove = { list, move -> copyMove(list, move) }, onLoadSidecar = { list -> loadSidecar(list) },
                        onPickGpx = { pickGpx.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream", "*/*")) })
                    screen == Screen.FIRST_RUN -> FirstRunPage(vm, onAddFolder = { addFolder() }, onAllFilesAccess = { askAllFilesAccess() })
                    screen == Screen.SERVER -> ServerScreen(vm)
                    screen == Screen.HANDOFF -> HandOffScreen(vm)
                    screen == Screen.DARKROOM -> DarkroomScreen(vm.controller, onBack = { vm.leaveDarkroom() }, onDone = { vm.leaveDarkroom() }, actions = actions,
                        layoutFiles = layoutFiles, importFiles = importFiles)
                    // brief P8a: one settings page; module layouts open darktable's "manage module layouts" from it
                    screen == Screen.SETTINGS -> SettingsPage(vm, ready, appVersion(), onCopy = { copyText(it, "dt-android GPU details") },
                        onShare = { share(it) }, onImportStyles = { importStyles.launch(arrayOf("*/*")) },
                        onAddFolder = { addFolder() }, onAllFilesAccess = { askAllFilesAccess() },
                        onImportModel = { pickModel.launch(arrayOf("*/*")) })
                    screen == Screen.LAYOUTS -> LayoutsPage(vm, layoutFiles)
                    screen == Screen.LUTS -> LutFilesPage(vm)
                    screen == Screen.PRESETS -> PresetsPage(vm, onImport = { importPresets.launch(arrayOf("*/*")) })
                }
                // brief X4: the tag dictionary page, over the lighttable or the darkroom
                val tags by AppTags.state.collectAsState()
                if (tags.open && ready != null && (screen == Screen.GRID || screen == Screen.DARKROOM))
                    TagDictionaryHostPage(onImport = { pickTagFile.launch(arrayOf("text/*", "*/*")) }, onExport = { saveTagFile.launch(AppTags.exportName()) })
                // brief X9: the map, the print screen and the slideshow
                if (ready != null) X9HostPages(vm, screen) { photos, s -> X9Printing.print(this@MainActivity, photos, s) }
                }
                }
                }
            }
        }
    }

    private fun back() {
        // brief P13a part B: while a tour shows, back is one stop back (on the first stop: the tour is skipped)
        if (vm.tour.back()) return
        // brief X4: the tag dictionary page closes first
        if (AppTags.isOpen && (vm.screen.value == Screen.GRID || vm.screen.value == Screen.DARKROOM)) { AppTags.close(); return }
        // brief X9: the slideshow, the print screen and the map close first
        if ((vm.screen.value == Screen.GRID || vm.screen.value == Screen.DARKROOM) && X9Host.back()) return
        when (vm.screen.value) {
            Screen.FIRST_RUN -> if (!vm.setupBack()) finish()
            // brief P8a-2: system back closes an open panel first
            Screen.GRID -> AppHost.lighttable.state.value.let { st ->
                // P12b: the full-screen preview closes first
                if (st.preview != null) AppHost.lighttable.update(store = false) { it.copy(preview = null) }
                else if (st.leftOpen || st.rightOpen) AppHost.lighttable.update(store = false) { it.copy(leftOpen = false, rightOpen = false) }
                else if (st.selection.isNotEmpty()) AppHost.lighttable.update(store = false) { it.copy(selection = emptySet()) }
                else finish()
            }
            Screen.DARKROOM ->
                if (vm.controller.state.value.layoutEditor) vm.controller.launch { closeLayoutEditor() }
                else if (vm.controller.state.value.simpleLayoutEditor) vm.controller.closeSimpleLayoutEditor()
                // brief P8b: the l1 darkroom's full photo returns to the panel's previous stop first
                else if (vm.controller.l1Styles.cancelIfPreviewing()) Unit
                else if (vm.controller.l1.back()) Unit
                // brief P3d: a drawing is cancelled, a masks sheet closed, before the darkroom is left
                else if (vm.controller.masks.state.value.draw != null) vm.controller.masks.cancelDraw()
                else if (vm.controller.masks.state.value.sheet != null) vm.controller.masks.openSheet(null)
                // brief P3b: a page of the presets or styles sheet goes back to its list first
                else if (vm.controller.state.value.overlay != null) { if (!vm.controller.stylesPresets.back()) vm.controller.setOverlay(null) }
                else vm.leaveDarkroom()
            Screen.SETTINGS -> if (!Processing.ui.value.busy && !vm.settingsNav.back()) vm.closeSettings()
            Screen.LAYOUTS -> vm.closeLayouts()
            Screen.CRASH_LOG -> vm.show(Screen.SETTINGS)
            Screen.SERVER -> vm.show(vm.lpl.serverReturn)
            Screen.HANDOFF -> vm.lpl.cancelHandOff()
            Screen.LUTS -> vm.show(Screen.SETTINGS)
            Screen.PRESETS -> vm.controller.presetsManager.let { pm ->
                when {
                    pm.state.value.deleting != null -> pm.askDelete(null)
                    pm.state.value.editing != null -> pm.edit(null)
                    else -> vm.show(Screen.SETTINGS)
                }
            }
        }
    }

    /** brief P4a: "copy" on the crash log: the text goes to the clipboard, nowhere else */
    private fun copyText(text: String, label: String = "dt-android crash log") {
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
    }

    /** brief P8a: Settings › about › problem report, through Android's share sheet (nothing is sent by the app itself) */
    private fun share(text: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            .putExtra(Intent.EXTRA_SUBJECT, "dt-android problem report")
        startActivity(Intent.createChooser(i, AppText.t("share the problem report")))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** brief P2e item 4: an `lpldt://edit` link; everything in it is checked by the view model. */
    private fun handle(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val link = intent.dataString ?: return
        // brief P9b: only the lpl build declares the link; the plain build's view model ignores it
        vm.lpl.handOffLink(link)
    }

    override fun onStart() {
        super.onStart()
        // brief P2e item 6: heartbeat and jobs only while the app is in the foreground
        // brief P9a: and the jobs kept from the last heartbeat before the app left it (through the bridge's host)
        AppHost.foreground()
        // brief P2g: the CPUs the app may use change with its state; pin again (through the engine's queue)
        AppEngine.onForeground()
        // owner, 20 Dec 2026: a newer build on GitHub (at most every few hours, when switched on in settings › about)
        AppUpdates.foreground = true
        AppUpdates.checkIfDue(this)
    }

    override fun onResume() {
        super.onResume()
        // brief P8a: back from Android's "all files access" page: the settings show the new state
        vm.refreshAccess()
        // owner, 13 Dec 2026: a chosen LUT folder that needed "all files access" is used once it is granted
        AppLutFolder.apply()
        vm.lpl.refreshBattery()  // brief P3k: the settings line shows the state after a visit to the system's list
        AppUpdates.resumed(this)  // owner, 20 Dec 2026: back from "install unknown apps": the update goes on
    }

    override fun onPause() {
        super.onPause()
        // brief P3k: LightPhotoLibrary work in flight goes on in the sync service. Started here, while the activity is
        // still visible: Android 12 and later refuse a foreground service started from the background, and onStop
        // comes after the activity is hidden. The service stops by itself when nothing is left.
        Lpl.host.pausing()
    }

    override fun onStop() {
        super.onStop()
        vm.saveNow()
        AppHost.background()
        AppUpdates.foreground = false
    }

    /** Brief P8h item 6, P9a: the darkroom's LightPhotoLibrary entries show only for its photos, with the bridge on. */
    /** brief P10b: the open photo as the library has it (a photo opened from the picker: a row made for it) */
    private fun currentPhoto(): app.dtandroid.library.LibraryImage? {
        val item = vm.controller.state.value.current ?: return null
        AppLibrary.index.get(item.rawPath, item.version)?.let { return it }
        val f = java.io.File(item.rawPath)
        return app.dtandroid.library.LibraryImage(path = f.path, version = item.version, xmpPath = item.xmpPath,
            folder = f.parent ?: "", fileName = f.name, format = f.extension.lowercase(), size = f.length(), fileMtime = f.lastModified(),
            source = app.dtandroid.library.PhotoSourceKind.Copied)
    }

    private fun aiOffered(kind: AiJobs.Kind): Boolean {
        val p = currentPhoto() ?: return false
        val ui = AiJobs.neuralUi(listOf(p)) ?: return false
        return if (kind == AiJobs.Kind.RAW_DENOISE) ui.rawDenoise else ui.denoise
    }

    private fun neuralCurrent(kind: AiJobs.Kind) {
        val p = currentPhoto() ?: return
        vm.controller.showMessage(AiJobs.add(kind, listOf(p)))
    }

    private fun currentIsLpl(): Boolean =
        Lpl.host.enabled.value && vm.controller.state.value.current?.let { Lpl.host.isLpl(it) } == true

    private fun syncCurrent() {
        val item = vm.controller.state.value.current
        if (item == null || !Lpl.host.isLpl(item)) { vm.controller.showMessage(AppText.t("this photo is not from LightPhotoLibrary")); return }
        AppEngine.scope.launch {
            vm.controller.showMessage(AppText.t("syncing…"))
            vm.controller.showMessage(Lpl.host.syncOne(item))
        }
    }

    /** Brief P8b section 5: the open photo as a JPEG to Android's share sheet. */
    private fun sharePhoto() {
        vm.shareJpeg { uri ->
            val i = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, AppText.t("share the photo")))
        }
    }

    private fun openCurrentInLpl() {
        val address = vm.controller.state.value.current?.let { Lpl.host.webAddress(it) }
        if (address == null) { vm.controller.showMessage(AppText.t("this photo is not from LightPhotoLibrary")); return }
        openInLpl(address)
    }

    /**
     * brief P2e item 7: `<server>/?photo=<id>` in the LightPhotoLibrary app when it is installed (its
     * exported OPEN action, P2c), otherwise in the browser.
     */
    fun openInLpl(address: String) {
        val uri = Uri.parse(address)
        val shell = Intent(LPL_SHELL_OPEN, uri).setPackage(LPL_SHELL)
        try {
            if (shell.resolveActivity(packageManager) != null) { startActivity(shell); return }
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            vm.controller.showMessage(AppText.get(R.string.act_no_app, address.substringBefore("/?")))
        }
    }

    companion object {
        /** brief P3b: no style or preset file comes near this; a larger pick is not read */
        const val MAX_IMPORT_BYTES = 8 * 1024 * 1024
        const val LPL_SHELL = "app.dtandroid.lplshell"
        const val LPL_SHELL_OPEN = "app.dtandroid.lplshell.OPEN"
    }
}
