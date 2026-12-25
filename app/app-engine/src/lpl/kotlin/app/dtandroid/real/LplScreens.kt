// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.dtandroid.lplui.SharedBanner
import app.dtandroid.lplui.SharedUi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import app.dtandroid.darkroom.ui.Divider
import app.dtandroid.lplui.SharedConflictDialog
import app.dtandroid.lplui.SharedDeletionDialog
import app.dtandroid.lplui.SharedReviewSheet
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.PanelHeading
import app.dtandroid.darkroom.ui.ToggleControl
import app.dtandroid.ui.theme.DtTheme

/** A labelled one-line text field in the darkroom's slider-row look. */
@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, hint: String, password: Boolean = false, enabled: Boolean = true) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)) {
        DtText(label, DtTheme.type.label, c.text)
        Box(
            Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.l),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                enabled = enabled,
                singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else KeyboardType.Uri,
                    autoCorrectEnabled = false,
                ),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
            if (value.isEmpty()) DtText(hint, DtTheme.type.body, c.textDim)
        }
    }
}

/**
 * Add the LightPhotoLibrary server, or change it (brief P2e item 2): its address (as in the shell),
 * its password if it has one, and the name LPL shows for this device. Saved only after the server
 * answered as LPL and accepted the password.
 */
@Composable
fun ServerScreen(vm: AppViewModel) = Page {
    val f by vm.lpl.serverForm.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopBar(if (f.editing != null) "LightPhotoLibrary server" else "add LightPhotoLibrary") {
            DtTextButton("back", { vm.show(vm.lpl.serverReturn) })
        }
        Divider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = DtTheme.sizes.formMaxWidth)) {
            f.then?.let {
                Paragraph("The link you opened comes from ${it.server.url}. The app only talks to servers you add here. " +
                    "Add this one if it is your LightPhotoLibrary; the photo opens afterwards.")
            }
            Field("server address", f.address, { vm.lpl.editServerForm(f.copy(address = it)) }, "for example 192.0.2.10:8080",
                enabled = f.editing == null && f.busy == null)
            // brief P7a (R7): the phone's key was revoked in LightPhotoLibrary: the password gets it a new one
            val revoked = f.editing?.let { LplLocal.servers.get(it)?.keyRevoked } == true
            if (revoked) Paragraph("LightPhotoLibrary revoked this phone's key. Type the password: the phone then gets a new key with it.")
            Field("password", f.password, { vm.lpl.editServerForm(f.copy(password = it)) },
                if (revoked) "the password of LightPhotoLibrary" else if (f.editing != null) "unchanged (type to change)" else "leave empty if LightPhotoLibrary has none",
                password = true, enabled = f.busy == null)
            Field("name of this device in LightPhotoLibrary", f.deviceName, { vm.lpl.editServerForm(f.copy(deviceName = it)) }, "for example Phone",
                enabled = f.busy == null)
            Paragraph("LightPhotoLibrary shows this name next to the photos you edit here (\"on Phone: waiting to sync\"). " +
                "The password is kept encrypted on this phone and sent only to this server. A LightPhotoLibrary that gives devices " +
                "their own key gives this phone one; the password is then forgotten.", muted = true)
            f.busy?.let { Paragraph(it, muted = true) }
            f.error?.let { Paragraph(it) }
            Row(Modifier.padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.m), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
                DtTextButton(if (f.editing != null) "check and save" else "check and add", { vm.lpl.saveServer() }, enabled = f.busy == null)
                f.editing?.let { o -> DtTextButton("remove server", { vm.lpl.removeServer(o) }, enabled = f.busy == null) }
            }
            if (f.editing != null) Paragraph("this install's id: ${LplLocal.servers.installId}", muted = true)
            // brief P2i: the app's one LightPhotoLibrary setting besides the server (default on)
            val auto by LplLocal.agent.settings.autoSync.collectAsState()
            Divider()
            Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)) {
                ToggleControl("sync automatically", auto, enabled = true) { vm.lpl.setAutoSync(!auto) }
            }
            Paragraph(
                if (auto) "On: an edit is sent to LightPhotoLibrary when you tap \"done\", and later in the background when the phone was offline."
                else "Off: nothing is sent or downloaded by itself. An edit stays on this phone until you tap \"sync now\" (in the list, " +
                    "for all photos or one). Opening a photo that is not on the phone still downloads it, and requests from " +
                    "LightPhotoLibrary for this phone (save the edit to the NAS, remove it from the phone) are still carried out.",
                muted = true,
            )
            // brief P3l: styles, presets and module layouts shared through LightPhotoLibrary
            f.editing?.let { o ->
                val sv by LplLocal.agent.shared.settings.values.collectAsState()
                val views by LplLocal.agent.shared.views.collectAsState()
                LplLocal.agent.capsChanged.collectAsState().value
                Divider()
                app.dtandroid.lplui.SharedSettingsSection(sv, views[o], LplLocal.agent.exports.capsOf(o)?.contains("shared"),
                    { vm.lpl.setSharedSettings(it) }, { vm.lpl.openSharedReview(o) })
            }
            // brief P3k item 6: background syncs need the app to be let alone by Android's battery optimisation
            val exempt by vm.lpl.batteryExempt.collectAsState()
            Divider()
            app.dtandroid.darkroom.ui.BatteryHint(exempt) { vm.lpl.openBatterySettings() }
        }
    }
}

/** A link from LightPhotoLibrary is being opened (brief P2e item 4). */
@Composable
fun HandOffScreen(vm: AppViewModel) = Page {
    val u by vm.lpl.handOff.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TopBar("from LightPhotoLibrary") { DtTextButton("back", { vm.lpl.cancelHandOff() }) }
        Divider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (val s = u) {
                null -> Paragraph("…", muted = true)
                is HandOffUi.Invalid -> {
                    PanelHeading("this link cannot be opened")
                    Paragraph("The app checked the link and did not use it: ${s.reason}.")
                    Paragraph("Open the photo again from LightPhotoLibrary. If this keeps happening, send a screenshot.", muted = true)
                }
                is HandOffUi.UnknownServer -> {
                    PanelHeading("a server the app does not know")
                    Paragraph("The link asks to open ${app.dtandroid.darkroom.Words.count(s.handOff.ids.size, "photo")} from ${s.handOff.server.url}, which is not in the app's list. " +
                        "The app contacts only servers you have added.")
                    Row(Modifier.padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.m), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
                        DtTextButton("add this server", { vm.lpl.showServerForm(s.handOff) })
                        DtTextButton("not now", { vm.lpl.cancelHandOff() })
                    }
                }
                is HandOffUi.Fetching -> {
                    PanelHeading(s.handOff.title ?: "LightPhotoLibrary")
                    Paragraph(s.text)
                    if (s.handOff.ids.size > 1) Paragraph("${s.handOff.ids.size} photos; the others appear in the filmstrip and are fetched when you open them.", muted = true)
                }
                // brief P8h item 6: the bridge add-on is off: nothing was contacted; offer to turn it on
                is HandOffUi.BridgeOff -> {
                    PanelHeading("the LightPhotoLibrary bridge is off")
                    Paragraph("The link asks to open ${app.dtandroid.darkroom.Words.count(s.handOff.ids.size, "photo")} from LightPhotoLibrary. " +
                        "The bridge is an add-on: while it is off the app does not contact LightPhotoLibrary. Turn it on in settings › add-ons, or here.")
                    Row(Modifier.padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.m), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
                        DtTextButton("turn it on", { vm.lpl.turnBridgeOnFor(s.handOff) })
                        DtTextButton("not now", { vm.lpl.cancelHandOff() })
                    }
                }
                is HandOffUi.Failed -> {
                    PanelHeading("the photo could not be opened")
                    Paragraph(s.text)
                    Row(Modifier.padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.m), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
                        DtTextButton("try again", { vm.lpl.startHandOff(s.handOff) })
                        DtTextButton("back to the list", { vm.lpl.cancelHandOff() })
                    }
                }
            }
        }
    }
}

/** Brief P3l / P6j: the review sheet of LightPhotoLibrary's shared styles, presets and layouts (brief P8d: over the lighttable). */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.SharedReview(vm: AppViewModel, u: LplVm.SharedReviewUi, progress: app.dtandroid.lpl.SharedProgress?) {
    SharedReviewSheet(u.review.copy(progress = progress, busy = u.review.busy || progress != null), { vm.lpl.toggleShared(it) }, { vm.lpl.openSharedDialog(it) }, { vm.lpl.openSharedDialog(it) },
        { vm.lpl.closeSharedReview() }, { vm.lpl.runSharedUpdate() }, { vm.lpl.toggleSharedGroup(it) })
    u.dialog?.let { row ->
        if (row.change == app.dtandroid.lpl.SharedRow.Change.DELETED) {
            SharedDeletionDialog(row, { vm.lpl.chooseDeletion(true) }, { vm.lpl.chooseDeletion(false) }, { vm.lpl.chooseDeletion(null) })
        } else {
            val others = u.review.rows.count { it.change == app.dtandroid.lpl.SharedRow.Change.CONFLICT && it.meta.id != row.meta.id }
            SharedConflictDialog(row, LplLocal.servers.get(u.origin)?.deviceName ?: "this phone", u.sameForOthers, others,
                { vm.lpl.toggleSameForOthers() }, { vm.lpl.chooseConflict(it) }, { vm.lpl.closeSharedDialog() })
        }
    }
}

/** Brief P6b: Settings › LUT files, from the phone's LUT folder and the LUT exchange with LightPhotoLibrary. */
@Composable
fun LutFilesPage(vm: AppViewModel) = Page {
    // owner, 13 Dec 2026: the LUT 3D root folder: the chosen one (null: the app's own) and why a folder is not used
    val prefs by AppHost.settings.values.collectAsState()
    val chosen = prefs.lutFolder
    val folderProblem by AppLutFolder.problem.collectAsState()
    val luts = LplLocal.agent.luts
    val views by luts.views.collectAsState()
    val version by luts.folder.version.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf(emptyList<app.dtandroid.sidecars.LutFile>()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(version) { files = withContext(Dispatchers.IO) { luts.folder.files() } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { luts.showStored() } }
    val origin = LplLocal.servers.list().map { it.origin }.firstOrNull { views[it]?.active == true }
    val view = origin?.let { views[it] }
    val auto by LplLocal.agent.settings.autoSync.collectAsState()
    val download by LplLocal.agent.settings.lutAutoDownload.collectAsState()
    val askAbove by LplLocal.agent.settings.askAbove.collectAsState()
    val missing = view?.states.orEmpty().filterValues { it == app.dtandroid.sidecars.LutSyncState.ONLY_LPL }.keys
        .filter { app.dtandroid.sidecars.LutPaths.wanted(it) }.sorted().map { it to (view?.entries?.get(it)?.size ?: 0L) }
    app.dtandroid.darkroom.ui.LutFilesScreen(
        app.dtandroid.darkroom.ui.LutFilesUi(files, files.sumOf { it.size }, view?.states.orEmpty(), view?.conflicts.orEmpty(),
            synced = view != null, autoSync = auto, autoDownload = download, missing = missing, error = view?.error, message = message, busy = busy,
            folder = chosen ?: luts.folder.root.path, folderDefault = chosen == null, folderProblem = folderProblem,
            askAbove = askAbove, waiting = view?.waiting.orEmpty()),
        onGet = { p -> busy = true; scope.launch { message = luts.fetch(p); busy = false } },
        onGetAll = { busy = true; scope.launch { message = luts.fetchAll(missing.map { it.first }); busy = false } },
        onAutoDownload = { on -> message = runCatching { LplLocal.agent.settings.setLutAutoDownload(on) }.exceptionOrNull()?.let { "the change could not be saved on this phone" } },
        onRemove = { p -> message = if (luts.remove(p)) "removed $p from this phone" else "$p could not be removed" },
        onResolve = { p, choice -> if (origin != null) { busy = true; scope.launch { message = luts.resolve(origin, p, choice); busy = false } } },
        onAdd = { AppHost.pickLuts?.invoke("") },
        onSync = { busy = true; scope.launch { runCatching { luts.passAll(transfer = true) }; busy = false } },
        onChooseFolder = { AppHost.pickLutFolder?.invoke() },
        onDefaultFolder = { AppLutFolder.backToDefault() },
        onAllFilesAccess = { AppHost.askAllFiles?.invoke() },
        onBack = { vm.show(Screen.SETTINGS) },
        onSendWaiting = { busy = true; scope.launch { runCatching { luts.sendWaiting() }; busy = false } },
        onAskAbove = { n -> message = runCatching { LplLocal.agent.settings.setAskAbove(n) }.exceptionOrNull()?.let { "the change could not be saved on this phone" } },
    )
}

/**
 * Brief P3l / P6j over the lighttable (brief P8d): the banner of LightPhotoLibrary's shared styles, presets and layouts;
 * null when nothing waits. Brief P9a: LightPhotoLibrary's own screen, which the lighttable only places.
 */
@Composable
fun lplSharedBanner(vm: AppViewModel): (@Composable () -> Unit)? {
    val sharedViews by LplLocal.agent.shared.views.collectAsState()
    // owner, 14 Dec 2026: LUT files held back for the user's OK ("ask before sending more than N files"): Review opens LUT files
    val lutViews by LplLocal.agent.luts.views.collectAsState()
    val lutWaiting = lutViews.values.firstOrNull { it.active && it.waiting.isNotEmpty() }?.waiting?.size ?: 0
    val b = LplLocal.servers.list().firstNotNullOfOrNull { srv ->
        sharedViews[srv.origin]?.takeIf { it.active }?.let { v -> SharedUi.banner(v)?.let { Triple(srv.origin, it, v.waiting.isNotEmpty()) } }
    } ?: return if (lutWaiting == 0) null else ({
        SharedBanner(androidx.compose.ui.res.stringResource(app.dtandroid.darkroom.R.string.lut_wait_banner, lutWaiting),
            onReview = { vm.show(Screen.LUTS) })
    })
    val (o, text, waiting) = b
    return {
        // brief P6j: while an update runs, the banner shows its progress (Review opens the sheet with it)
        val progress = sharedViews[o]?.progress
        SharedBanner(text,
            onReview = if (waiting || progress != null) ({ vm.lpl.openSharedReview(o) }) else null,
            onDismiss = if (waiting || progress != null) null else ({ vm.lpl.dismissSharedSummary(o) }),
            onHide = if (waiting || progress != null) ({ vm.lpl.hideSharedBanner(o) }) else null,
            progress = progress)
    }
}

/** The review sheet of shared items, over the lighttable while it is open. */
@Composable
fun androidx.compose.foundation.layout.BoxScope.LplReviewOverlay(vm: AppViewModel) {
    val sharedViews by LplLocal.agent.shared.views.collectAsState()
    val review by vm.lpl.sharedReview.collectAsState()
    review?.let { u -> SharedReview(vm, u, sharedViews[u.origin]?.progress) }
}
