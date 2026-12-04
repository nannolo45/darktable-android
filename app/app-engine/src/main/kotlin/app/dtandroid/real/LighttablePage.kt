// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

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
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.engine.api.PasteMode
import app.dtandroid.library.CollectionKind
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
fun LighttablePage(vm: AppViewModel, onAddFolder: () -> Unit, onCopyIn: () -> Unit, onImportStyles: () -> Unit = {},
                   onOpenInLpl: (app.dtandroid.lpl.ServerOrigin, Long) -> Unit = { _, _ -> }) {
    val lib by AppLibrary.state.collectAsState()
    val host = AppHost.lighttable
    val st by host.state.collectAsState()
    val cp by vm.controller.copyPaste.state.collectAsState()
    val sp by vm.controller.stylesPresets.state.collectAsState()
    val batch by vm.controller.lighttableBatch.job.collectAsState()
    LaunchedEffect(Unit) { runCatching { vm.controller.stylesPresets.loadStyles() } }
    // a paste job (plain or selective) that ended: the changed sidecars are read again (unchanged files are skipped)
    val pasting = cp.job?.running == true
    LaunchedEffect(pasting) { if (!pasting) AppLibrary.rescan() }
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
    val tags = remember(act) { act.flatMap { it.tags }.groupingBy { it }.eachCount().toList().sortedBy { it.first } }
    val recentTags = remember(all) { all.sortedByDescending { it.xmpMtime }.flatMap { it.tags }.distinct().take(TAG_SUGGESTIONS) }
    // the metadata editor: a value shared by every acted-on photo, null (`<leave unchanged>`) when they differ
    val metadata = remember(act) {
        if (act.isEmpty()) emptyMap() else mapOf(
            "title" to act.map { it.title.orEmpty() }.distinct().singleOrNull(),
            "description" to act.map { it.description.orEmpty() }.distinct().singleOrNull(),
        )
    }
    // brief P8h item 6: nothing of LightPhotoLibrary while its bridge add-on is off
    val bridge by LplBridge.enabled.collectAsState()
    val lplWaiting = remember(all, bridge) {
        if (!bridge) emptySet() else all.filter { it.source is PhotoSourceKind.Lpl }.filter { r ->
            AppHost.lplPhotoOf(AppLibrary.item(r))?.let { (o, id) -> AppHost.agent.record(o, id)?.let { AppHost.agent.isDirty(it) } } == true
        }.map { it.key }.toSet()
    }
    // brief P8d item 1: what the removed photo list showed: LightPhotoLibrary's status line with "sync now" (only when
    // a server is set up), the result of "open photos", the shared styles banner and its review sheet
    val agentPhotos by vm.agent.photos.collectAsState()
    val agentErrors by vm.agent.lastError.collectAsState()
    val retrying by vm.agent.retrying.collectAsState()
    val online by AppHost.online.collectAsState()
    val autoSync by vm.agent.settings.autoSync.collectAsState()
    val copied by vm.library.collectAsState()
    // brief P8h items 1 and 2: what comes in and goes out, for the module, the strip and the arriving tiles
    val batches by vm.agent.batches.collectAsState()
    val downloads by vm.agent.progress.collectAsState()
    val steps by vm.agent.steps.collectAsState()
    val incoming = remember(batches, downloads, agentPhotos, bridge) { if (bridge) LplBridge.incoming(batches, downloads, agentPhotos) else null }
    val outgoing = remember(steps, agentPhotos, bridge) { if (bridge) LplBridge.outgoing(steps, agentPhotos) else emptyList() }
    val arrivedOutside by LplBridge.arrivedOutside.collectAsState()
    val lplBase = remember(agentPhotos, agentErrors, retrying, online, autoSync, bridge) {
        if (!bridge) null else vm.servers.list().firstOrNull()?.let { srv ->
            val mine = agentPhotos.filter { it.server == srv.origin }
            val waiting = mine.count { vm.agent.isDirty(it) || it.status == app.dtandroid.lpl.PhotoStatus.DIRTY || it.previewPending }
            val conn = app.dtandroid.lpl.LinkWords.connection(agentErrors[srv.origin], srv.origin in agentErrors, retrying[srv.origin], online,
                workWaiting = waiting > 0 || vm.agent.queuedExports() > 0 || mine.any { it.status == app.dtandroid.lpl.PhotoStatus.DOWNLOADING })
            app.dtandroid.darkroom.ui.LplLine(
                app.dtandroid.darkroom.ui.SyncWords.serverLine(srv.deviceName, if (srv.keyRevoked) app.dtandroid.lpl.LinkWords.KEY_REVOKED else conn, waiting, autoSync),
                if (srv.keyRevoked) app.dtandroid.darkroom.HostAction("enter password") { vm.showServerForm() }
                else app.dtandroid.darkroom.HostAction("sync now", enabled = mine.isNotEmpty()) { vm.syncAll() },
                // brief P8g item 2: the status dot
                when {
                    srv.keyRevoked || agentErrors[srv.origin] != null -> app.dtandroid.darkroom.ui.LplState.PROBLEM
                    waiting > 0 -> app.dtandroid.darkroom.ui.LplState.WAITING
                    else -> app.dtandroid.darkroom.ui.LplState.OK
                },
            )
        }
    }
    val notSynced = remember(agentPhotos, bridge) {
        if (!bridge) 0 else agentPhotos.count { vm.agent.isDirty(it) || it.status == app.dtandroid.lpl.PhotoStatus.DIRTY }
    }
    val lplLine = lplBase?.let { LplBridge.line(it, incoming, outgoing, notSynced) }
    val sharedViews by vm.agent.shared.views.collectAsState()
    val review by vm.sharedReview.collectAsState()
    val bannerOf = if (!bridge) null else vm.servers.list().firstNotNullOfOrNull { srv ->
        sharedViews[srv.origin]?.takeIf { it.active }?.let { v -> app.dtandroid.darkroom.ui.SharedUi.banner(v)?.let { srv.origin to (it to v.waiting.isNotEmpty()) } }
    }
    val reveal by vm.revealDarkroom.collectAsState()
    val prefs by AppHost.settings.values.collectAsState()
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
            message = "delete…"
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
        // the agent's own state, looked at once a second (lplWaiting is only worked out again when the rows change)
        while (list.any { r -> AppHost.lplPhotoOf(AppLibrary.item(r))?.let { (o, id) -> AppHost.agent.record(o, id)?.let { AppHost.agent.isDirty(it) } } == true })
            kotlinx.coroutines.delay(1000)
        deleteLeft = app.dtandroid.darkroom.ui.DeleteResult(0, list.map { app.dtandroid.darkroom.ui.DeleteLeft(it, "synced") }, syncedAgain = true)
        syncThenDelete = emptyList()
    }
    fun run(what: String, block: suspend () -> String?) {
        scope.launch { message = what + "…"; message = block() }
    }
    val ui = LighttableUi(
        rows = rows, inCollection = inCollection, collection = st.collection, filters = st.filters, sort = st.sort,
        columns = st.columns, selection = selection, leftOpen = st.leftOpen, rightOpen = st.rightOpen,
        leftModules = st.leftModules, rightModules = st.rightModules, recent = st.recent,
        folders = folderTree(all.filter { it.source == PhotoSourceKind.Folder }, lib.folders.map { it.first }),
        values = values, info = info, canDarkroom = vm.lastLibraryPhoto() != null,
        lplWaiting = lplWaiting, lplSynced = if (!bridge) emptySet() else all.filter { it.source is PhotoSourceKind.Lpl && it.key !in lplWaiting }.map { it.key }.toSet(),
        message = (listOfNotNull(lib.note) + copied.messages).joinToString(" · ").ifEmpty { null },
        busy = batch?.label ?: cp.job?.label ?: copied.busy ?: message ?: if (lib.scanning) "scanning…" else null,
        stoppable = batch?.running == true || cp.job?.running == true,
        styles = sp.styles.orEmpty().map { it.name }, styleMode = sp.prefs.mode.json,
        attachedTags = tags, tagSuggestions = recentTags, metadata = metadata,
        canPaste = cp.clipboard != null && cp.job?.running != true, pasteMode = cp.mode.json,
        listView = st.listView, lpl = lplLine, selectHint = !st.hintSeen,
        darkroomKey = vm.darkroomKey(), revealDarkroom = reveal,
        multiSelect = st.multi, ignoreNonRaw = prefs.ignoreNonRaw,
        lplStrip = LplBridge.strip(bridge && prefs.lplProgressInLighttable, incoming, outgoing),
        arrivedBanner = if (bridge) LplBridge.bannerText(arrivedOutside.count { p -> all.any { it.path == p && !st.collection.matches(it) } }) else null,
        arriving = if (bridge && st.collection.rule.kind == CollectionKind.LPL) LplBridge.arrivingTiles(incoming, downloads, agentPhotos) else emptyList(),
        deleteResult = deleteLeft, snackbar = snack, longPress = prefs.longPress,
    )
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
        onOpen = { r -> vm.openLibraryPhoto(rows, rows.indexOf(r)) },
        onTap = { r -> host.update(store = false) { it.copy(tapped = r.key) } },
        onSelection = { s -> select(s, false) },
        onSelect = { s, m -> select(s, m) },
        onIgnoreNonRaw = { v -> runCatching { AppHost.settings.update { it.copy(ignoreNonRaw = v) } } },
        onListView = { v -> host.update { it.copy(listView = v) } },
        onSyncPhotos = { list ->
            list.mapNotNull { AppHost.lplPhotoOf(AppLibrary.item(it)) }.mapNotNull { (o, id) -> AppHost.agent.record(o, id) }.forEach { vm.syncNow(it) }
        },
        onOpenInLpl = { r -> AppHost.lplPhotoOf(AppLibrary.item(r))?.let { (o, id) -> onOpenInLpl(o, id) } },
        onColumns = { n -> host.update { it.copy(columns = n) } },
        onLeft = { o -> host.update(store = false) { it.copy(leftOpen = o, rightOpen = false) } },
        onRight = { o -> host.update(store = false) { it.copy(rightOpen = o, leftOpen = false) } },
        onLeftModule = { m -> host.update { it.copy(leftModules = if (m in it.leftModules) it.leftModules - m else it.leftModules + m) } },
        onRightModule = { m -> host.update { it.copy(rightModules = if (m in it.rightModules) it.rightModules - m else it.rightModules + m) } },
        onFilters = { f -> host.update { it.copy(filters = f) } },
        onSort = { s -> host.update { it.copy(sort = s) } },
        onCollection = { c -> host.setCollection(c) },
        onRecent = { r -> host.restoreRecent(r) },
        onAddFolder = onAddFolder,
        onRescan = { AppLibrary.rescan() },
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
        onAttachTag = { list, t -> run("tag") { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json("tags", JsonArray((r.tags + t).distinct().map { JsonPrimitive(it) }))) } } },
        onDetachTag = { list, t -> run("tag") { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json("tags", JsonArray((r.tags - t).map { JsonPrimitive(it) }))) } } },
        onMetadata = { list, k, v -> run(k) { AppLibrary.each(list) { r -> AppLibrary.setMetadata(r, json(k, JsonPrimitive(v))) } } },
        onRemove = { list -> AppLibrary.removeFromLibrary(list); host.update(store = false) { it.copy(selection = emptySet(), multi = false) } },
        onDelete = { list -> delete(list, anyway = false); host.update(store = false) { it.copy(selection = emptySet(), multi = false) } },
        onDeleteAnyway = { deleteLeft?.unsynced?.let { delete(it, anyway = true) } },
        onDeleteSyncFirst = {
            val u = deleteLeft?.unsynced.orEmpty()
            u.mapNotNull { AppHost.lplPhotoOf(AppLibrary.item(it)) }.mapNotNull { (o, id) -> AppHost.agent.record(o, id) }.forEach { vm.syncNow(it) }
            deleteLeft = null
            syncThenDelete = u
            snack = "syncing ${app.dtandroid.darkroom.ui.photos(u.size)} · you'll be asked to delete when done"
        },
        onDeleteResultDismiss = { deleteLeft = null; syncThenDelete = emptyList() },
        onDeleteAgain = { deleteLeft?.left?.map { it.photo }?.let { delete(it, anyway = false) } },
        onSnackbarDone = { snack = null },
        onLplShowArrived = { LplBridge.showArrived() },
        onLplStop = { AppHost.stopIncoming() },
        onLplDismiss = { vm.agent.dismissBatches() },
        onArrivedDismiss = { LplBridge.dismissArrived() },
        onLplStrip = {
            host.update { it.copy(leftOpen = true, rightOpen = false, leftModules = it.leftModules + app.dtandroid.darkroom.ui.LeftModule.LPL) }
        },
        onDuplicate = { list -> run("duplicate") { AppLibrary.duplicate(list) } },
        onCopyHistory = { r -> run("copy") { AppLibrary.copyHistory(r) } },
        onPaste = { list -> vm.controller.copyPaste.pasteOnto(list.map { AppLibrary.item(it) }); AppLibrary.afterPaste(list) },
        onPasteMode = { vm.controller.copyPaste.setMode(if (cp.mode == PasteMode.APPEND) PasteMode.OVERWRITE else PasteMode.APPEND) },
        onExport = { list -> vm.exportFromLighttable(list) },
        onSelectiveCopy = { r -> scope.launch { vm.controller.copyPaste.openCopySheetFor(AppLibrary.item(r)) } },
        onSelectivePaste = { list -> scope.launch { vm.controller.copyPaste.openPasteSheetFor(list.map { AppLibrary.item(it) }) } },
        onDiscardHistory = { list -> vm.controller.lighttableBatch.discard(list.map { AppLibrary.item(it) }) { AppLibrary.afterBatch(list) } },
        onCompressHistory = { list -> vm.controller.lighttableBatch.compress(list.map { AppLibrary.item(it) }) { AppLibrary.afterBatch(list) } },
        onApplyStyle = { list, name -> vm.controller.lighttableBatch.applyStyle(list.map { AppLibrary.item(it) }, name, sp.prefs.mode) { AppLibrary.afterBatch(list) } },
        onStyleMode = { vm.controller.stylesPresets.setMode(if (sp.prefs.mode == app.dtandroid.engine.api.StyleMode.APPEND) app.dtandroid.engine.api.StyleMode.OVERWRITE else app.dtandroid.engine.api.StyleMode.APPEND) },
        onCreateStyle = { r, name -> run("create style") { AppLibrary.createStyle(r, name) } },
        onImportStyles = onImportStyles,
        onStop = { vm.controller.lighttableBatch.stop(); vm.controller.copyPaste.stop() },
    ), gridState = grid, banner = bannerOf?.let { (o, b) ->
        {
            // brief P6j: while an update runs, the banner shows its progress (Review opens the sheet with it)
            val progress = sharedViews[o]?.progress
            app.dtandroid.darkroom.ui.SharedBanner(b.first,
                onReview = if (b.second || progress != null) ({ vm.openSharedReview(o) }) else null,
                onDismiss = if (b.second || progress != null) null else ({ vm.dismissSharedSummary(o) }),
                progress = progress)
        }
    }) { r, m ->
        var bmp by remember(r.key, r.xmpMtime) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(r.key, r.xmpMtime) { bmp = AppLibrary.thumbnail(r) }
        // brief P8e item 4: fitted into the tile's image area, centred (letterboxed on the tile's ground)
        bmp?.let { Image(it.asImageBitmap(), r.fileName, m, alignment = androidx.compose.ui.Alignment.Center, contentScale = ContentScale.Fit) }
    }
    // brief P8a-2: the selective copy / paste sheets of the history stack module
    CopyPasteOverlaysFor(vm.controller)
    review?.let { u -> SharedReview(vm, u, sharedViews[u.origin]?.progress) }
    }
}

private fun json(k: String, v: kotlinx.serialization.json.JsonElement) = buildJsonObject { put(k, v) }

/**
 * The values a collection rule can take, with counts (photos, not versions), per property (brief P8f item 2: every
 * property of the collections module; grouping counts versions too, as it is about them).
 */
private fun valuesOf(all: List<LibraryImage>): Map<CollectionKind, List<Pair<String, Int>>> {
    val photos = all.filter { it.version == 0 }
    fun count(rows: List<LibraryImage>, f: (LibraryImage) -> List<String>) = rows.flatMap(f).groupingBy { it }.eachCount().toList().sortedBy { it.first }
    return CollectionKind.entries.filter { it != CollectionKind.FOLDER }.associateWith { k ->
        count(if (k == CollectionKind.GROUPING) all else photos) { k.valuesOf(it) }
    }
}

private const val TAG_SUGGESTIONS = 12