// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.AppText
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.fillMaxSize
import app.dtandroid.darkroom.ui.CopyPasteOverlaysFor
import app.dtandroid.darkroom.ui.FirstStepsCard
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.engine.api.PasteMode
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.folderTree
import app.dtandroid.library.lighttableRows
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Brief P8a-2: the lighttable on the library index ([AppLibrary]) and its own state ([LighttableHost]). Writes go through
 * the engine (dtb_metadata_set); history copy and paste reuse the darkroom's [app.dtandroid.darkroom.CopyPaste].
 */
@Composable
fun LighttablePage(vm: AppViewModel, onAddFolder: () -> Unit, onCopyIn: () -> Unit, onUpdateFolderPath: (String) -> Unit = {}, onImportStyles: () -> Unit = {},
                   onOpenInLpl: (String) -> Unit = {},
                   /** brief X2: copy… (false) / move… (true): Android's folder picker, then [AppLibrary.transfer] */
                   onCopyMove: (List<LibraryImage>, Boolean) -> Unit = { _, _ -> },
                   /** brief X2: load sidecar file…: Android's file picker, then [AppLibrary.loadSidecar] */
                   onLoadSidecar: (List<LibraryImage>) -> Unit = {},
                   /** brief X9: geotagging's "apply GPX track file…": Android's file picker, then [X9Host.gpx] */
                   onPickGpx: () -> Unit = {}) {
    val lib by AppLibrary.state.collectAsState()
    val host = AppHost.lighttable
    val st by host.state.collectAsState()
    val cp by vm.controller.copyPaste.state.collectAsState()
    val sp by vm.controller.stylesPresets.state.collectAsState()
    val batch by vm.controller.lighttableBatch.job.collectAsState()
    // brief P10b: neural restore and the AI jobs
    val aiItems by AiJobs.items.collectAsState()
    val aiModels by AiModels.changes.collectAsState()
    LaunchedEffect(Unit) { runCatching { vm.controller.stylesPresets.loadStyles() } }
    LaunchedEffect(Unit) { AiModels.refresh() } // brief P10b: which models are installed
    // a paste job (plain or selective) that ended: the changed sidecars are read again (unchanged files are skipped)
    val pasting = cp.job?.running == true
    LaunchedEffect(pasting) { if (!pasting) AppLibrary.rescan() }
    // brief P9h/P9k: the collection follows a folder that was renamed or whose path was updated
    fun followFolder(old: String, new: String) {
        fun moved(r: CollectionRule) = if ((r.kind == CollectionKind.FOLDER || r.kind == CollectionKind.FILM_ROLL) && (r.value == old || r.value.startsWith("$old/")))
            r.copy(value = new + r.value.removePrefix(old)) else r
        val c = AppHost.lighttable.state.value.collection
        val m = c.copy(rule = moved(c.rule), narrow = c.narrow.map { moved(it) })
        if (m != c) AppHost.lighttable.setCollection(m)
    }
    val movedFolder = lib.moved
    LaunchedEffect(movedFolder) { movedFolder?.let { followFolder(it.first, it.second) } }
    val scope = rememberCoroutineScope()
    val all = lib.images
    val inCollection = remember(all, st.collection) { all.count { st.collection.matches(it) } }
    val rows = remember(all, st.collection, st.filters, st.sort) { lighttableRows(all, st.collection, st.filters, st.sort) }
    val keys = remember(rows) { rows.associateBy { it.key } }
    // a selection keeps only what is still shown
    val selection = st.selection.filter { it in keys }.toSet()
    val info = st.tapped?.let { keys[it] ?: all.firstOrNull { r -> r.key == it } } ?: selection.singleOrNull()?.let { keys[it] }
    val act = if (selection.isNotEmpty()) rows.filter { it.key in selection } else listOfNotNull(info)
    val values = remember(all) { valuesOf(all) }
    val numbers = remember(all) { numbersOf(all) }
    val tags = remember(act) { act.flatMap { it.tags }.groupingBy { it }.eachCount().toList().sortedBy { it.first } }
    val recentTags = remember(all) { all.sortedByDescending { it.xmpMtime }.flatMap { it.tags }.distinct().take(TAG_SUGGESTIONS) }
    // the metadata editor: a value shared by every acted-on photo, null (`<leave unchanged>`) when they differ; brief X2:
    // every field read from darktable (creator, version name… are not in the index), the index's two meanwhile
    val x2 by X2State.state.collectAsState()
    // brief X9: slideshow, map, geotagging and print
    val x9st by X9Host.state.collectAsState()
    LaunchedEffect(Unit) { X9Host.start() }
    val actKey = act.map { it.key to it.xmpMtime }
    var engineFields by remember { mutableStateOf<Pair<List<Pair<String, Long>>, Map<String, String?>>?>(null) }
    LaunchedEffect(actKey) { engineFields = AppLibrary.sharedFields(act)?.let { actKey to it } }
    LaunchedEffect(Unit) { val p = AppLibrary.metadataPrefs(); X2State.update { it.copy(prefs = p) } }
    val metadata = remember(act, engineFields) {
        if (act.isEmpty()) emptyMap() else engineFields?.takeIf { it.first == actKey }?.second ?: mapOf(
            "title" to act.map { it.title.orEmpty() }.distinct().singleOrNull(),
            "description" to act.map { it.description.orEmpty() }.distinct().singleOrNull(),
        )
    }
    // brief P8h item 6: nothing of LightPhotoLibrary while its bridge add-on is off; brief P9a: all of it from the bridge's host
    val bridge by Lpl.host.enabled.collectAsState()
    val lpl by Lpl.host.status.collectAsState()
    val lplWaiting = remember(all, lpl.waiting, bridge) {
        if (!bridge) emptySet() else all.filter { it.source is PhotoSourceKind.Lpl && AppLibrary.item(it).rawPath in lpl.waiting }.map { it.key }.toSet()
    }
    val arrivedOutside by LplArrivals.outside.collectAsState()
    val copied by vm.library.collectAsState()
    // brief P8d item 1: LightPhotoLibrary's status line with "sync now" (only when a server is set up)
    val lplLine = if (!bridge) null else lpl.line?.let { l ->
        app.dtandroid.darkroom.ui.LplLine(
            l.text,
            when (l.action) {
                LplLineAction.ENTER_PASSWORD -> app.dtandroid.darkroom.HostAction(AppText.t("enter password"), enabled = l.actionEnabled) { vm.lpl.showServerForm() }
                LplLineAction.SYNC_NOW -> app.dtandroid.darkroom.HostAction(AppText.t("sync now"), enabled = l.actionEnabled) { Lpl.host.syncAll() }
            },
            l.state,
        ).copy(incoming = lpl.incoming, outgoing = lpl.outgoing, notSynced = lpl.notSynced)
    }
    // brief P3l / P6j: the shared styles banner and its review sheet (LightPhotoLibrary's own screens)
    val sharedBanner = if (!bridge) null else lplSharedBanner(vm)
    // brief P13c-2: the first steps card under the header, after the setup, until hidden or all done
    val tutorialStore = remember { FirstRun.store(AppHost.app) }
    val tutorial by tutorialStore.state.collectAsState()
    val l1Layout = DtTheme.l1.layout
    val firstSteps: (@Composable () -> Unit)? = if (!tutorial.firstStepsShown) null
        else ({ FirstStepsCard(tutorial.firstSteps, l1Layout, onHide = { tutorialStore.showFirstSteps(false) }) })
    val topBanner: (@Composable () -> Unit)? = when {
        sharedBanner == null -> firstSteps
        firstSteps == null -> sharedBanner
        else -> ({ sharedBanner(); firstSteps() })
    }
    val reveal by vm.revealDarkroom.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
    val jobs = rememberBackgroundJobs(vm, prefs.lplProgressInLighttable)
    val grid = rememberLazyGridState()
    val scrollKey = st.collection.describe()
    LaunchedEffect(scrollKey) {
        st.scroll[scrollKey]?.let { (i, o) -> runCatching { grid.scrollToItem(i, o) } }
        snapshotFlow { grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset }.collect { p ->
            host.update(store = false) { it.copy(scroll = it.scroll + (scrollKey to p)) }
        }
    }
    var message by remember { mutableStateOf<String?>(null) }
    // brief P8h item 4 / P8i item 4: what the last delete left (each photo and why), shown as a sheet; when nothing was
    // left, a snackbar (no undo: the files are deleted, see AppLibrary.delete). [syncThenDelete]: "sync them first" was
    // chosen; once those photos are synced the sheet asks again.
    var deleteLeft by remember { mutableStateOf<app.dtandroid.darkroom.ui.DeleteResult?>(null) }
    var snack by remember { mutableStateOf<String?>(null) }
    var syncThenDelete by remember { mutableStateOf<List<LibraryImage>>(emptyList()) }
    fun delete(list: List<LibraryImage>, anyway: Boolean) {
        deleteLeft = null
        scope.launch {
            message = AppText.t("delete…")
            val r = AppLibrary.delete(list, evenUnsynced = anyway)
            vm.forgetLibraryPhotos(r.deleted)
            message = null
            if (r.refused.isEmpty()) snack = app.dtandroid.darkroom.ui.deletedSnack(r.deleted.size)
            else deleteLeft = app.dtandroid.darkroom.ui.DeleteResult(r.deleted.size, r.refused.map { (p, why) ->
                app.dtandroid.darkroom.ui.DeleteLeft(p, why.text, unsynced = why == app.dtandroid.library.LibraryDelete.Problem.UNSYNCED) })
        }
    }
    LaunchedEffect(syncThenDelete) {
        val list = syncThenDelete
        if (list.isEmpty()) return@LaunchedEffect
        // the bridge's own state, looked at once a second (lplWaiting is only worked out again when the rows change)
        while (list.any { r -> AppLibrary.item(r).rawPath in Lpl.host.status.value.waiting })
            kotlinx.coroutines.delay(1000)
        deleteLeft = app.dtandroid.darkroom.ui.DeleteResult(0, list.map { app.dtandroid.darkroom.ui.DeleteLeft(it, "synced") }, syncedAgain = true)
        syncThenDelete = emptyList()
    }
    fun run(what: String, block: suspend () -> String?) {
        scope.launch { message = what + "…"; message = block() }
    }
    // what the selective copy sheet did
    LaunchedEffect(cp.note) { cp.note?.let { snack = it; vm.controller.copyPaste.noteShown() } }
    val ui = LighttableUi(
        rows = rows, inCollection = inCollection, collection = st.collection, filters = st.filters, sort = st.sort,
        columns = st.columns, selection = selection, leftOpen = st.leftOpen, rightOpen = st.rightOpen,
        leftModules = st.leftModules, rightModules = st.rightModules, recent = st.recent,
        // brief P9d: LightPhotoLibrary's photos join as the tree of their NAS folders (their top folders are the roots)
        folders = folderTree(all.filter { it.source == PhotoSourceKind.Folder || it.nasFolder != null },
            lib.folders.map { it.first } + all.mapNotNull { it.nasFolder?.substringBefore('/') }.distinct()),
        values = values, numbers = numbers, info = info, canDarkroom = vm.lastLibraryPhoto() != null,
        lplWaiting = lplWaiting, lplSynced = if (!bridge) emptySet() else all.filter { it.source is PhotoSourceKind.Lpl && it.key !in lplWaiting }.map { it.key }.toSet(),
        message = (listOfNotNull(lib.note) + copied.messages).joinToString(" · ").ifEmpty { null },
        // P10h: running jobs are in the background jobs strip and list (with their stop); this line keeps the end of a job
        // and the short operations (delete…)
        busy = batch?.takeIf { !it.running }?.label ?: cp.job?.takeIf { !it.running }?.label ?: message,
        stoppable = false,
        jobs = jobs,
        styles = sp.styles.orEmpty().map { it.name }, styleMode = sp.prefs.mode.json,
        // brief X5: styles with their content, create duplicate, preview
        styleDetails = sp.styles.orEmpty(), styleDuplicate = sp.prefs.duplicate, stylePreviewOn = sp.prefs.preview,
        stylePreview = sp.preview, styleNote = sp.note,
        attachedTags = tags, tagSuggestions = recentTags, metadata = metadata,
        canPaste = cp.clipboard != null && cp.job?.running != true, pasteMode = cp.mode.json,
        listView = st.listView, lpl = lplLine, selectHint = !st.hintSeen,
        darkroomKey = vm.darkroomKey(), revealDarkroom = reveal,
        multiSelect = st.multi, ignoreNonRaw = prefs.ignoreNonRaw,
        // owner, 21 Dec 2026 (one build to share): LightPhotoLibrary's collection only while its bridge is on
        lplIncluded = Lpl.included && bridge,
        rawOnlyFolders = lib.rawOnlyFolders, scanning = lib.scanning,
        includeSubfolders = prefs.includeSubfolders, flatFolders = lib.flatFolders, importParams = prefs.import,
        lplStrip = if (bridge) LplArrivals.strip(prefs.lplProgressInLighttable, lpl) else null,
        arrivedBanner = if (bridge) LplArrivals.bannerText(arrivedOutside.count { p -> all.any { it.path == p && !st.collection.matches(it) } }) else null,
        arriving = if (bridge && st.collection.rule.kind == CollectionKind.LPL) lpl.arriving else emptyList(),
        deleteResult = deleteLeft, snackbar = snack, longPress = prefs.longPress, gestures = prefs.gestures, selectionBar = prefs.selectionBar,
        ask = prefs.desktop.ask, ratingKeep = prefs.desktop.ratingOneDoubleTap, // brief X8
        utilityScroll = prefs.desktop.utilityScroll, // brief X8b
        neural = remember(act, prefs.aiEnabled, aiModels) { AiJobs.neuralUi(act) },
        aiJobs = remember(aiItems) { AiJobs.lines() },
        preview = st.preview,
        metaWhat = x2.what, metaMode = x2.mode, canPasteMeta = x2.clip != null, metadataPrefs = x2.prefs,
        details = x2.details, detailsKey = x2.detailsKey,
        x9 = x9st.ui,
    )
    fun visible() = app.dtandroid.library.MetadataCopy.FIELDS.filter { x2.prefs[it]?.visible != false }.toSet()
    // brief P8f item 4: the selection and multi-select; the hint (shown the first time multi-select is on) counts as seen
    // once the mode ends
    fun select(s: Set<String>, multi: Boolean) {
        val was = st.multi || st.selection.size > 1
        val now = multi || s.size > 1
        val seen = !st.hintSeen && was && !now
        host.update(store = seen) { it.copy(selection = s, multi = multi, hintSeen = it.hintSeen || seen) }
    }
    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
    LighttableScreen(ui, LighttableActions(
        onDarkroom = { vm.openLastLibraryPhoto() },
        onSettings = { vm.openSettings() },
        onLplSettings = { vm.openSettings(lpl = true) },
        onRevealed = { vm.darkroomRevealed() },
        onPreview = { p -> host.update(store = false) { it.copy(preview = p) } },
        // brief X2: actions on selection, history stack, metadata editor preferences, image information
        onRotate = { list, cw -> run(if (cw == 2) "reset rotation" else "rotate") { AppLibrary.rotate(list, cw) } },
        onGroup = { list -> run("group") { AppLibrary.group(list, join = true) } },
        onUngroup = { list -> run("ungroup") { AppLibrary.group(list, join = false) } },
        onCopyFiles = { list -> onCopyMove(list, false) },
        onMoveFiles = { list -> onCopyMove(list, true) },
        onCopyMeta = { r -> run("copy") {
            val m = AppLibrary.metaOf(r)
            if (m == null) AppText.get(R.string.lib_engine_not_started)
            else { X2State.update { it.copy(clip = m) }; AppText.get(R.string.x2_meta_copied, r.fileName) }
        } },
        onPasteMeta = { list -> x2.clip?.let { src -> run("paste") { AppLibrary.pasteMeta(list, src, x2.what, x2.mode, visible()) } } },
        onClearMeta = { list -> run("clear") { AppLibrary.clearMeta(list, x2.what, visible()) } },
        onMetaWhat = { w -> X2State.update { it.copy(what = w) } },
        onMetaMode = { m -> X2State.update { it.copy(mode = m) } },
        onRefreshExif = { list -> run("refresh EXIF") { AppLibrary.refreshExif(list) } },
        onMonochrome = { list, on -> run(if (on) "monochrome" else "color") { AppLibrary.monochrome(list, on) } },
        onLoadSidecar = { list -> onLoadSidecar(list) },
        onWriteSidecars = { list -> run("write sidecar files") { AppLibrary.writeSidecars(list) } },
        onMetadataPref = { k, p -> scope.launch {
            val err = AppLibrary.setMetadataPref(k, p)
            if (err != null) message = err else X2State.update { it.copy(prefs = it.prefs + (k to p)) }
        } },
        onDetails = { r -> scope.launch {
            val d = AppLibrary.details(r)
            X2State.update { it.copy(details = d, detailsKey = r.key) }
        } },
        onOpen = { r -> vm.openLibraryPhoto(rows, rows.indexOf(r)) },
        onTap = { r -> host.update(store = false) { it.copy(tapped = r.key) } },
        onSelection = { s -> select(s, false) },
        onSelect = { s, m -> select(s, m) },
        onIgnoreNonRaw = { v -> runCatching { AppHost.settings.update { it.copy(ignoreNonRaw = v) } } },
        onListView = { v -> host.update { it.copy(listView = v) } },
        onSyncPhotos = { list ->
            Lpl.host.syncNow(list.map { AppLibrary.item(it) })
        },
        onOpenInLpl = { r -> Lpl.host.webAddress(AppLibrary.item(r))?.let { onOpenInLpl(it) } },
        onColumns = { n -> host.update { it.copy(columns = n) } },
        onLeft = { o -> host.update(store = false) { it.copy(leftOpen = o, rightOpen = false) } },
        onRight = { o -> host.update(store = false) { it.copy(rightOpen = o, leftOpen = false) } },
        // brief X8b: desktop's "expand a single utility module at a time" (off by default)
        onLeftModule = { m -> host.update { it.copy(leftModules = app.dtandroid.darkroom.ModuleExpand.toggleUtility(it.leftModules, m, AppHost.settings.values.value.desktop.utilitySingle)) } },
        onRightModule = { m -> host.update { it.copy(rightModules = app.dtandroid.darkroom.ModuleExpand.toggleUtility(it.rightModules, m, AppHost.settings.values.value.desktop.utilitySingle)) } },
        onFilters = { f -> host.update { it.copy(filters = f) } },
        onSort = { s -> host.update { it.copy(sort = s) } },
        // brief X3: drag and drop in custom sort (desktop's dt_collection_move_before)
        onReorder = { moving, before -> AppLibrary.setPositions(app.dtandroid.library.Sort.moveBefore(rows, moving, before) { it.key }) },
        onCollection = { c -> host.setCollection(c) },
        onRecent = { r -> host.restoreRecent(r) },
        onAddFolder = onAddFolder,
        onRescan = { AppLibrary.rescan() },
        onRescanFolder = { path -> AppLibrary.rescanFolder(path, app.dtandroid.darkroom.ui.isPhoneFolder(path)) },
        onFolderRawOnly = { path, on -> AppLibrary.setRawOnly(path, on) },
        onIncludeSubfolders = { v -> runCatching { AppHost.settings.update { it.copy(includeSubfolders = v) } } },
        onImportParams = { p -> runCatching { AppHost.settings.update { it.copy(import = p) } } },
        onFolderSubfolders = { path, on -> AppLibrary.setSubfolders(path, on) },
        onUpdateFolderPath = onUpdateFolderPath,
        // brief P9h: the folder tree's long press. A phone folder leaves the library (files untouched); a LightPhotoLibrary
        // folder's photos are removed from this phone through the lighttable's delete (unsynced edits are kept and listed).
        onRemoveFolder = { path ->
            if (app.dtandroid.darkroom.ui.isPhoneFolder(path)) AppLibrary.removeTree(path)
            else all.filter { it.nasFolder != null && (it.nasFolder == path || it.nasFolder!!.startsWith("$path/")) }.takeIf { it.isNotEmpty() }?.let { delete(it, anyway = false) }
            if (app.dtandroid.darkroom.ui.isPhoneFolder(path) && st.collection.rules.any { it.kind == CollectionKind.FOLDER && (it.value == path || it.value.startsWith("$path/")) })
                host.setCollection(Collection())
        },
        onRenameFolder = { path, name ->
            scope.launch {
                val new = AppLibrary.renameFolder(path, name) ?: return@launch
                followFolder(path, new)
            }
        },
        onCopyIn = onCopyIn,
        onRate = { list, n -> run("rating") { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json("rating", JsonPrimitive(n))) } } },
        onLabel = { list, n ->
            // darktable's toggle on a selection: off when every photo has it, else on for all
            val on = !list.all { it.colorLabels and (1 shl n) != 0 }
            run("color label") {
                AppLibrary.each(list) { r ->
                    val m = if (on) r.colorLabels or (1 shl n) else r.colorLabels and (1 shl n).inv()
                    AppLibrary.setMetadata(r, json("color_labels", JsonArray((0..4).filter { m and (1 shl it) != 0 }.map { JsonPrimitive(it) })))
                }
            }
        },
        // brief X4: an attached tag stays in the dictionary after a detach, as on desktop
        onAttachTag = { list, t -> run("tag") { AppTags.keep(t); AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json("tags", JsonArray((r.tags + t).distinct().map { JsonPrimitive(it) }))) } } },
        // brief X4: the tag dictionary page (MainActivity shows it over the lighttable)
        onTagDictionary = { list -> AppTags.open(list) },
        onDetachTag = { list, t -> run("tag") { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json("tags", JsonArray((r.tags - t).map { JsonPrimitive(it) }))) } } },
        onMetadata = { list, k, v -> run(k) { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json(k, JsonPrimitive(v))) } } },
        onRemove = { list -> AppLibrary.removeFromLibrary(list); host.update(store = false) { it.copy(selection = emptySet(), multi = false) } },
        onDelete = { list -> delete(list, anyway = false); host.update(store = false) { it.copy(selection = emptySet(), multi = false) } },
        onDeleteAnyway = { deleteLeft?.unsynced?.let { delete(it, anyway = true) } },
        onDeleteSyncFirst = {
            val u = deleteLeft?.unsynced.orEmpty()
            Lpl.host.syncNow(u.map { AppLibrary.item(it) })
            deleteLeft = null
            syncThenDelete = u
            snack = AppText.get(R.string.lp_syncing_snack, app.dtandroid.darkroom.ui.photos(u.size))
        },
        onDeleteResultDismiss = { deleteLeft = null; syncThenDelete = emptyList() },
        onDeleteAgain = { deleteLeft?.left?.map { it.photo }?.let { delete(it, anyway = false) } },
        onSnackbarDone = { snack = null },
        onLplShowArrived = { LplArrivals.show() },
        onLplStop = { Lpl.host.stopIncoming() },
        onLplDismiss = { Lpl.host.dismissIncoming() },
        onArrivedDismiss = { LplArrivals.dismiss() },
        onLplStrip = {
            host.update { it.copy(leftOpen = true, rightOpen = false, leftModules = it.leftModules + app.dtandroid.darkroom.ui.LeftModule.LPL) }
        },
        onDuplicate = { list -> run("duplicate") { AppLibrary.duplicate(list) } },
        // brief P10b: neural restore
        onRawDenoise = { list -> message = AiJobs.add(AiJobs.Kind.RAW_DENOISE, list) },
        onDenoise = { list -> message = AiJobs.add(AiJobs.Kind.DENOISE, list) },
        onAiCancel = { AiJobs.cancel(it) },
        onAiClear = { AiJobs.clear() },
        // in the snackbar, which is over the open drawer (the line at the bottom is behind it)
        onCopyHistory = { r -> run("copy") { snack = AppLibrary.copyHistory(r); null } },
        onPaste = { list -> vm.controller.copyPaste.pasteOnto(list.map { AppLibrary.item(it) }); AppLibrary.afterPaste(list) },
        onPasteMode = { vm.controller.copyPaste.setMode(if (cp.mode == PasteMode.APPEND) PasteMode.OVERWRITE else PasteMode.APPEND) },
        onExport = { list -> vm.exportFromLighttable(list) },
        onSelectiveCopy = { r -> run("copy") { vm.controller.copyPaste.openCopySheetFor(AppLibrary.item(r))?.let { snack = it }; null } },
        onSelectivePaste = { list -> scope.launch { vm.controller.copyPaste.openPasteSheetFor(list.map { AppLibrary.item(it) }) } },
        onDiscardHistory = { list -> vm.controller.lighttableBatch.discard(list.map { AppLibrary.item(it) }) { AppLibrary.afterBatch(list) } },
        onCompressHistory = { list -> vm.controller.lighttableBatch.compress(list.map { AppLibrary.item(it) }) { AppLibrary.afterBatch(list) } },
        onApplyStyle = { list, name ->
            // brief X5: desktop's "create duplicate": the style goes on a new version of each photo, the photo stays as it is
            if (sp.prefs.duplicate) scope.launch {
                message = AppText.get(app.dtandroid.darkroom.R.string.x5_duplicating)
                val (made, problem) = AppLibrary.duplicateVersions(list)
                message = problem
                if (made.isNotEmpty()) vm.controller.lighttableBatch.applyStyle(made, name, sp.prefs.mode) { AppLibrary.afterBatch(list) }
            } else vm.controller.lighttableBatch.applyStyle(list.map { AppLibrary.item(it) }, name, sp.prefs.mode) { AppLibrary.afterBatch(list) }
        },
        onStyleDuplicate = { vm.controller.stylesPresets.setDuplicate(!sp.prefs.duplicate) },
        onStylePreviewToggle = { vm.controller.stylesPresets.setPreview(!sp.prefs.preview) },
        onStylePreview = { name, r -> scope.launch { vm.controller.stylesPresets.previewOn(AppLibrary.item(r), name) } },
        onEditStyle = { name, changes -> scope.launch { vm.controller.stylesPresets.editStyle(name, changes) } },
        onExportStyles = { names -> scope.launch { vm.controller.stylesPresets.exportStyles(names) } },
        onDeleteStyle = { name -> scope.launch { vm.controller.stylesPresets.deleteStyle(name) } },
        onStyleMode = { vm.controller.stylesPresets.setMode(if (sp.prefs.mode == app.dtandroid.engine.api.StyleMode.APPEND) app.dtandroid.engine.api.StyleMode.OVERWRITE else app.dtandroid.engine.api.StyleMode.APPEND) },
        onCreateStyle = { r, name, order -> run("create style") { AppLibrary.createStyle(r, name, order) } },
        onImportStyles = onImportStyles,
        onStop = { vm.controller.lighttableBatch.stop(); vm.controller.copyPaste.stop(); vm.controller.importJob.stop() },
        x9 = app.dtandroid.darkroom.ui.X9Actions(
            onOtherView = { v -> X9Host.other(v, rows, selection, st.tapped) },
            onSlideshow = { X9Host.startSlideshow(it) },
            onPrint = { list -> X9Host.openPrint(list) },
            onZone = { X9Host.zone(it) },
            onPickGpx = onPickGpx,
            onCloseGpx = { X9Host.closeGpx() },
            onApplyGpx = { list, offset -> X9Host.applyGpx(list, offset) },
            onApplyOffset = { list, offset -> X9Host.applyOffset(list, offset) },
            onApplyDatetime = { list, d -> X9Host.applyDatetime(list, d) },
            onRemoveGeo = { list -> X9Host.setGeo(list, null) },
            onCopyGeo = { r -> X9Host.copyGeo(r) },
            onPasteGeo = { list, g -> X9Host.setGeo(list, g) },
        ),
    ), gridState = grid, banner = topBanner, fullPicture = { r, m -> FullPicture(r, m) }) { r, m ->
        var bmp by remember(r.key, r.xmpMtime) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(r.key, r.xmpMtime) {
            // brief P9d: an edited photo's placeholder (the camera's preview, shown while the engine starts) is replaced by the render of its edit
            var t = AppLibrary.thumbnailResult(r)
            bmp = t.bitmap
            var tries = 0
            while (!t.final && tries++ < 12) {
                kotlinx.coroutines.delay(5_000L)
                t = AppLibrary.thumbnailResult(r)
                t.bitmap?.let { bmp = it }
            }
        }
        // brief P8e item 4: fitted into the tile's image area, centred (letterboxed on the tile's ground)
        bmp?.let { Image(it.asImageBitmap(), r.fileName, m, alignment = androidx.compose.ui.Alignment.Center, contentScale = ContentScale.Fit) }
    }
    // brief P8a-2: the selective copy / paste sheets of the history stack module
    CopyPasteOverlaysFor(vm.controller)
    if (bridge) LplReviewOverlay(vm)
    }
}

/**
 * P12b: a photo in the full-screen preview: its thumbnail at once, then the picture at the screen's size
 * ([AppLibrary.fullPicture]), fitted and centred.
 */
@Composable
internal fun FullPicture(r: LibraryImage, m: androidx.compose.ui.Modifier) {
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val px = (maxOf(conf.screenWidthDp, conf.screenHeightDp) * density).toInt().coerceIn(FULL_MIN_PX, FULL_MAX_PX)
    var big by remember(r.key, r.xmpMtime, px) { mutableStateOf(AppLibrary.cachedPicture(r, px)) }
    var small by remember(r.key, r.xmpMtime) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.key, r.xmpMtime, px) {
        if (big != null) return@LaunchedEffect
        small = AppLibrary.thumbnail(r)
        AppLibrary.fullPicture(r, px)?.let { big = it }
    }
    (big ?: small)?.let { Image(it.asImageBitmap(), r.fileName, m, alignment = androidx.compose.ui.Alignment.Center, contentScale = ContentScale.Fit) }
}

private const val FULL_MIN_PX = 1024
private const val FULL_MAX_PX = 2560

private fun json(k: String, v: kotlinx.serialization.json.JsonElement) = buildJsonObject { put(k, v) }

/**
 * Brief X2: the lighttable's metadata tab and editor state while the app runs: the copied source metadata, "what to copy"
 * and mode (desktop's defaults: everything, merge), the editor's field preferences, the image information details of
 * the photo last shown.
 */
object X2State {
    data class State(
        val clip: app.dtandroid.library.PhotoMeta? = null,
        val what: app.dtandroid.library.MetaWhat = app.dtandroid.library.MetaWhat(),
        val mode: app.dtandroid.library.MetaMode = app.dtandroid.library.MetaMode.MERGE,
        val prefs: Map<String, app.dtandroid.darkroom.ui.MetaFieldPref> = emptyMap(),
        val details: Map<String, String?> = emptyMap(),
        val detailsKey: String? = null,
    )

    private val _state = kotlinx.coroutines.flow.MutableStateFlow(State())
    val state: kotlinx.coroutines.flow.StateFlow<State> = _state

    fun update(f: (State) -> State) { _state.value = f(_state.value) }
}

/**
 * The values a collection rule can take, with counts (photos, not versions), per property (brief P8f item 2: every
 * property of the collections module; grouping counts versions too, as it is about them).
 */
private fun valuesOf(all: List<LibraryImage>): Map<CollectionKind, List<Pair<String, Int>>> {
    val photos = all.filter { it.version == 0 }
    fun count(rows: List<LibraryImage>, f: (LibraryImage) -> List<String>) = rows.flatMap(f).groupingBy { it }.eachCount().toList().sortedBy { it.first }
    // brief X3: image ids are not listed (one per photo): the range editor and typed text take them
    return CollectionKind.entries.filter { it != CollectionKind.FOLDER && it != CollectionKind.IMAGE_ID }.associateWith { k ->
        count(if (k == CollectionKind.GROUPING) all else photos) { k.valuesOf(it) }
    }
}

/** Brief X3: the numbers of each numeric property with their counts (photos), for the range sliders' stops and histogram. */
private fun numbersOf(all: List<LibraryImage>): Map<CollectionKind, List<Pair<Double, Int>>> {
    val photos = all.filter { it.version == 0 }
    return CollectionKind.entries.filter { it.isNumber }.associateWith { k ->
        photos.mapNotNull { r -> k.numberOf(r)?.let { app.dtandroid.library.NumberQuery.parse(app.dtandroid.library.NumberRules.text(k, it)).let { q ->
            (q as? app.dtandroid.library.NumberQuery.Exact)?.n ?: it } } }.groupingBy { it }.eachCount().toList().sortedBy { it.first }
    }
}

private const val TAG_SUGGESTIONS = 12