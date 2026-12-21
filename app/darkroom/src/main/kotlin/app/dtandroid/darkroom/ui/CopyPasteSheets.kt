// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.dtandroid.darkroom.CopyPaste
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.engine.api.PasteMode
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P3j: copy and paste of the history (ui-spec.md "copy and paste of the history"), as darktable's "history
 * stack" module of the lighttable: copy, selective copy…, paste, selective paste…, mode (append / overwrite), and
 * "paste onto photos…" for photos of the series that are not open.
 */

/** The entries of the photo menu (darktable and modern skins) and of l1's `more` tool. [onDone] closes the menu. */
@Composable
fun ColumnScope.CopyPasteItems(controller: DarkroomController, s: DarkroomState, onDone: () -> Unit) {
    val cp by controller.copyPaste.state.collectAsState()
    LaunchedEffect(Unit) { controller.copyPaste.refresh() }
    val writable = s.info != null && s.readOnlyReason == null
    val has = cp.clipboard != null
    val p = controller.copyPaste
    SheetItem(stringResource(R.string.cp_copy_history), enabled = writable, icon = DtIcon.Copy) { onDone(); controller.launch { p.copy() } }
    SheetItem(stringResource(R.string.cp_sel_copy_dots), enabled = writable, icon = DtIcon.CopySelective) { onDone(); controller.launch { p.openCopySheet() } }
    SheetItem(stringResource(R.string.cp_paste_history), enabled = writable && has, icon = DtIcon.Paste) { onDone(); controller.launch { p.paste() } }
    SheetItem(stringResource(R.string.cp_sel_paste_dots), enabled = writable && has, icon = DtIcon.PasteSelective) { onDone(); controller.launch { p.openPasteSheet() } }
    SheetItem(stringResource(R.string.cp_paste_onto_dots), enabled = has && s.series.items.size > 1 && cp.job?.running != true, icon = DtIcon.PasteOnto) { onDone(); p.choosePhotos() }
    SheetItem(stringResource(R.string.cp_paste_mode, cp.mode.json), enabled = true,
        icon = if (cp.mode == PasteMode.APPEND) DtIcon.Add else DtIcon.Edit) {
        p.setMode(if (cp.mode == PasteMode.APPEND) PasteMode.OVERWRITE else PasteMode.APPEND)
    }
}

/** The sheets: selective copy / paste, the photos to paste onto, and the progress of a paste onto several photos. */
@Composable
fun BoxScope.CopyPasteOverlays(controller: DarkroomController, s: DarkroomState, tablet: Boolean) {
    val cp by controller.copyPaste.state.collectAsState()
    val p = controller.copyPaste
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    cp.job?.let { j ->
        // below the top bar, on the panel colour (it was drawn see-through over the top bar's buttons); a finished
        // paste shows no bar and closes by itself after a few seconds
        if (!j.running) LaunchedEffect(j) { kotlinx.coroutines.delay(PASTE_DONE_MS); p.dismissJob() }
        BatchProgress(j.label, if (j.running) j.fraction else null,
            Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = DtTheme.sizes.topBar)
                .background(DtTheme.colors.panel),
            step = if (j.running) j.step else null, showBar = j.running,
            onCancel = if (j.running) ({ p.stop() }) else ({ p.dismissJob() }), cancelLabel = if (j.running) "stop" else "close")
    }
    val sheet = cp.sheet
    if (sheet != null) CopySheet(p, sheet, maxW)
    else cp.choosing?.let { chosen -> ChoosePhotos(p, s, chosen, maxW) }
}

/** Brief P8a-2: the selective copy / paste sheet outside the darkroom (the lighttable's history stack module). */
@Composable
fun BoxScope.CopyPasteOverlaysFor(controller: DarkroomController) {
    val cp by controller.copyPaste.state.collectAsState()
    cp.sheet?.let { CopySheet(controller.copyPaste, it, DtTheme.sizes.formMaxWidth) }
}

@Composable
private fun BoxScope.CopySheet(p: CopyPaste, sheet: CopyPaste.Sheet, maxW: androidx.compose.ui.unit.Dp?) {
    val c = DtTheme.colors
    Sheet(if (sheet.paste) stringResource(R.string.cp_sel_paste) else stringResource(R.string.cp_sel_copy), { p.closeSheet() }, maxW) {
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.cp_select_all), { p.selectAll(true) })
            DtTextButton(stringResource(R.string.cp_select_none), { p.selectAll(false) })
        }
        // desktop's check box under the list; here first, so it is seen without scrolling past every module
        if (!sheet.paste) ToggleControl(stringResource(R.string.cp_module_order, sheet.moduleOrder), sheet.copyModuleOrder, enabled = true) { p.toggleModuleOrder() }
        for (l in sheet.lines) {
            val extras = listOfNotNull(stringResource(R.string.cp_off).takeIf { !l.item.enabled }, stringResource(R.string.cp_mask).takeIf { l.item.mask }, stringResource(R.string.cp_unsafe).takeIf { !l.item.safe }, stringResource(R.string.cp_same_camera).takeIf { l.item.inputSpecific })
            val label = l.item.name + if (extras.isEmpty()) "" else " · " + extras.joinToString(" · ")
            ToggleControl(label, l.checked, enabled = true) { p.toggle(l.item.num) }
            // desktop's "reset" column: paste the module with its default parameters
            if (l.checked) ToggleControl("    reset its parameters", l.reset, enabled = true) { p.toggleReset(l.item.num) }
        }
        if (sheet.paste && sheet.orderOnly) DtText(stringResource(R.string.cp_order_only_note, sheet.moduleOrder), DtTheme.type.label, c.textMuted,
            maxLines = 3)
        if (sheet.lines.isEmpty()) DtText(stringResource(R.string.cp_empty), DtTheme.type.label, c.textMuted)
        val any = sheet.canRun
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.common_cancel), { p.closeSheet() })
            if (sheet.paste) {
                DtTextButton(stringResource(R.string.common_overwrite), { p.closeSheetAndPaste(PasteMode.OVERWRITE) }, enabled = any)
                DtTextButton(stringResource(R.string.btn_append), { p.closeSheetAndPaste(PasteMode.APPEND) }, enabled = any)
            } else {
                DtTextButton(stringResource(R.string.btn_copy), { p.copySelectedLater() }, enabled = any)
            }
        }
    }
}

@Composable
private fun BoxScope.ChoosePhotos(p: CopyPaste, s: DarkroomState, chosen: Set<Int>, maxW: androidx.compose.ui.unit.Dp?) {
    val cp by p.state.collectAsState()
    Sheet(stringResource(R.string.cp_paste_onto), { p.closeChoice() }, maxW) {
        DtText(stringResource(R.string.cp_mode, cp.mode.json), DtTheme.type.label, DtTheme.colors.textMuted)
        for ((i, item) in s.series.items.withIndex()) {
            val open = i == s.index && s.info != null
            ToggleControl(if (open) stringResource(R.string.cp_open_use, item.fileName) else item.fileName, i in chosen, enabled = !open) { p.togglePhoto(i) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.common_cancel), { p.closeChoice() })
            DtTextButton(stringResource(R.string.cp_paste_onto_n, chosen.size), { p.pasteOntoChosen() }, enabled = chosen.isNotEmpty())
        }
    }
}


private const val PASTE_DONE_MS = 4000L
