// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.ExportSettings
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.HostKind
import app.dtandroid.darkroom.L1Page
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.ui.hostIcon
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.SheetSection
import app.dtandroid.darkroom.ui.SheetHeader
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/** One row of the file menu. */
private class FileRow(val icon: DtIcon, val label: String, val value: String?, val enabled: Boolean, val run: () -> Unit)

/** Brief P8b section 5: the export screen's settings in a few words ("JPEG · 2048", "PNG · original"). */
internal fun exportSummary(e: ExportSettings): String =
    e.format.json.uppercase() + " · " + when (val q = e.size) {
        null -> e.sizeLabel  // X1: pixels, percent or print size
        else -> if (q.longEdge > 0) "${q.longEdge}" else AppText.t("original")
    }

/**
 * Brief P8b section 5, mockup "B · split by meaning": in l1 the top bar's ⋮ is the **file** menu (what is done with
 * the photo as a file), dropping down from the top bar: LightPhotoLibrary (sync now with the photo's sync state, open
 * in LightPhotoLibrary; only for its photos), share & save (export…, share…, JPEG to a file…, save XMP…), this file
 * (versions, image information). The host's own entries come with [HostAction.kind]; others follow under share & save.
 */
@Composable
internal fun BoxScope.L1FileMenu(controller: DarkroomController, s: DarkroomState, actions: List<HostAction>, onClose: () -> Unit) {
    val c = DtTheme.colors
    val export by controller.exports.settings.collectAsState()
    fun host(k: HostKind) = actions.firstOrNull { it.kind == k && it.shown() }
    fun hostRow(k: HostKind, icon: DtIcon, label: String): FileRow? = host(k)?.let { a ->
        FileRow(icon, label, a.value(), a.enabled && s.info != null) { onClose(); a.run() }
    }
    val photo = s.info != null
    val sections = listOf(
        "LightPhotoLibrary" to listOfNotNull(
            hostRow(HostKind.SYNC, DtIcon.Sync, AppText.t("sync now")),
            hostRow(HostKind.OPEN_IN_LPL, DtIcon.PhotoLibrary, AppText.t("open in LightPhotoLibrary")),
        ),
        AppText.t("share & save") to listOfNotNull(
            FileRow(DtIcon.Export, AppText.t("export…"), exportSummary(export), photo) { controller.exports.open() },
            hostRow(HostKind.SHARE, DtIcon.Share, AppText.t("share…")),
            hostRow(HostKind.JPEG_FILE, DtIcon.SaveFile, AppText.t("JPEG to a file…")),
            hostRow(HostKind.SAVE_XMP, DtIcon.Sidecar, AppText.t("save XMP…")),
        ) + actions.filter { (it.kind == HostKind.OTHER || it.kind == HostKind.TAGGING) && it.shown() }.map { a -> FileRow(hostIcon(a.kind), a.label, a.value(), a.enabled) { onClose(); a.run() } },
        // brief X6: the view sheet and the global colour picker
        AppText.t("view") to listOf(
            FileRow(DtIcon.Eye, AppText.t("view…"), null, photo) { controller.setOverlay(Overlay.ViewAids) },
            FileRow(DtIcon.ColorPicker, AppText.t("colour picker…"), null, photo) { controller.setOverlay(Overlay.ColorPicker) },
        ),
        AppText.t("this file") to listOf(
            FileRow(DtIcon.Versions, "versions", s.versionRows.size.takeIf { it > 0 }?.toString(), photo && s.versionsAvailable) {
                controller.launch { openVersions() }
            },
            FileRow(DtIcon.Info, AppText.t("image information"), null, true) {
                onClose()
                L1Model.openPage(controller, controller.state.value, controller.l1, L1Page.INFO)
            },
        ),
    ).filter { it.second.isNotEmpty() }
    Box(
        Modifier.matchParentSize().background(c.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .semantics { contentDescription = "Close menu" },
    )
    Column(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = DtTheme.sizes.touch)
            .clip(RoundedCornerShape(bottomStart = DtTheme.sizes.radiusSheet, bottomEnd = DtTheme.sizes.radiusSheet))
            .background(c.panel)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .semantics { contentDescription = "file menu" }
            .padding(start = DtTheme.space.page, end = DtTheme.space.page, bottom = DtTheme.space.s3),
    ) {
        // brief P8k: the shared sheet header (the menu closes with a tap beside it, as before)
        SheetHeader(s.current?.fileName ?: "photo", onClose = null, middle = true) { DtText("the file", DtTheme.type.small, c.textMuted) }
        Column(Modifier.heightIn(max = DtTheme.sizes.sheetMaxHeight).verticalScroll(rememberScrollState())) {
            for ((title, rows) in sections) {
                SheetSection(title)
                for (r in rows) FileLine(r)
            }
        }
    }
}

@Composable
private fun FileLine(r: FileRow) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.row).alpha(if (r.enabled) 1f else DtTheme.alpha.dimmed)
            .clickable(enabled = r.enabled, role = Role.Button, onClick = r.run)
            .semantics { contentDescription = "file ${r.label}" + (r.value?.let { ", $it" } ?: "") },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        DtIconImage(r.icon, null, c.text, DtTheme.sizes.icon)
        DtText(r.label, DtTheme.type.body, c.textStrong, Modifier.weight(1f))
        r.value?.let { DtText(it, DtTheme.type.small, c.textMuted) }
    }
}

/** For callers outside the l1 package. */
@Composable
fun BoxScope.L1FileMenuOverlay(controller: DarkroomController, s: DarkroomState, actions: List<HostAction>) {
    L1FileMenu(controller, s, actions) { if (controller.state.value.overlay == Overlay.HostMenu) controller.setOverlay(null) }
}
