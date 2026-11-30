// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.L1StyleEntry
import app.dtandroid.darkroom.L1StyleTree
import app.dtandroid.darkroom.L1StylesView
import app.dtandroid.darkroom.SpPage
import app.dtandroid.darkroom.ui.DtIconButton
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.darkroom.ui.ImportFiles
import app.dtandroid.darkroom.ui.StylesList
import app.dtandroid.darkroom.ui.StylesSearch
import app.dtandroid.darkroom.ui.toImageBitmap
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P8b item 4: the styles tab in l1. A header with the filter and the view switch (list · grid, remembered),
 * then darktable's list or a grid of the photo rendered with each style, folders as tiles ("‹ folder" leads back),
 * favourites first. A tap on a style (both views) shows it on the photo with the preview bar.
 */
@Composable
internal fun L1StylesTab(controller: DarkroomController, s: DarkroomState, files: ImportFiles?, modifier: Modifier) {
    val prefs by controller.l1.prefs.collectAsState()
    val sp by controller.stylesPresets.state.collectAsState()
    val c = DtTheme.colors
    val preview: (String) -> Unit = { name -> controller.launch { l1Styles.preview(name) } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { StylesSearch(controller, sp.search) }
            for ((v, icon) in listOf(L1StylesView.LIST to DtIcon.ViewList, L1StylesView.GRID to DtIcon.ViewGrid)) {
                val on = v == prefs.stylesView
                DtIconButton(icon, "styles as ${v.key}", if (on) c.accent else c.textMuted, { controller.l1.update { it.copy(stylesView = v) } }, keepTint = true)
            }
        }
        if (prefs.stylesView == L1StylesView.LIST) {
            Column(Modifier.weight(1f).padding(horizontal = DtTheme.space.panel)) {
                StylesList(controller, s, sp, files, Modifier.weight(1f), onStyle = preview, search = false)
            }
        } else {
            StylesGrid(controller, s, files, preview, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun StylesGrid(controller: DarkroomController, s: DarkroomState, files: ImportFiles?, preview: (String) -> Unit, modifier: Modifier) {
    val sp by controller.stylesPresets.state.collectAsState()
    val ps by controller.l1Styles.state.collectAsState()
    val folder by controller.l1.stylesFolder.collectAsState()
    val styles = sp.styles
    val names = remember(styles) { styles?.map { it.name }.orEmpty() }
    val entries = remember(names, folder, sp.prefs.favorites, sp.search) {
        L1StyleTree.entries(names, L1StyleTree.segments(folder), sp.prefs.favorites.toSet(), sp.search)
    }
    val shown = entries.filterIsInstance<L1StyleEntry.Style>().map { it.name }
    // the thumbnails of what this level shows, made again when the edit changes; stopped when the grid goes
    LaunchedEffect(shown, s.history, s.modules, s.info) { controller.l1Styles.request(shown) }
    DisposableEffect(Unit) { onDispose { controller.l1Styles.stop() } }
    val cols = DtTheme.l1.tileColumns
    Column(modifier) {
        if (folder.isNotEmpty() && sp.search.isEmpty()) {
            val label = L1StyleTree.segments(folder).last().trim().removePrefix("_l10n_").removePrefix("_builtin_")
            BackRow(label) { controller.l1.setStylesFolder(L1StyleTree.segments(folder).dropLast(1).joinToString("|")) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.panel)
                .semantics { contentDescription = "styles grid" },
            verticalArrangement = Arrangement.spacedBy(DtTheme.space.xs),
        ) {
            if (styles == null) DtText(if (sp.loading) "reading styles…" else "no styles yet", DtTheme.type.label, DtTheme.colors.textMuted)
            for (row in entries.chunked(cols)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
                for (e in row) when (e) {
                    is L1StyleEntry.Folder -> FolderTile(e, Modifier.weight(1f)) { controller.l1.setStylesFolder(e.path) }
                    is L1StyleEntry.Style -> StyleTile(e, ps.thumbs[controller.l1Styles.key(s, e.name)]?.let { remember(it) { it.toImageBitmap() } },
                        s.info != null && !s.readOnly, Modifier.weight(1f)) { preview(e.name) }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (styles != null && entries.isEmpty()) DtText("no style matches", DtTheme.type.label, DtTheme.colors.textMuted)
            Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.m)) {
                DtTextButton("create style…", { controller.stylesPresets.setPage(SpPage.StyleCreate) }, Modifier.weight(1f), enabled = s.info != null, compact = true)
                if (files != null) DtTextButton("import…", { files.pickImport() }, compact = true)
            }
        }
    }
}

@Composable
private fun FolderTile(f: L1StyleEntry.Folder, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    Column(
        modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(DtTheme.l1.tile)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "style folder ${f.label}, ${f.count} styles" }
            .padding(DtTheme.space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            DtIconImage(DtIcon.Folder, null, c.text, DtTheme.sizes.iconLarge)
        }
        DtText(f.label, DtTheme.type.small, c.text)
        DtText("${f.count}", DtTheme.type.tiny, c.textMuted)
    }
}

@Composable
private fun StyleTile(e: L1StyleEntry.Style, thumb: androidx.compose.ui.graphics.ImageBitmap?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = DtTheme.colors
    Column(
        modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(DtTheme.l1.tile)
            .alpha(if (enabled) 1f else DtTheme.alpha.dimmed)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "style ${e.label}"; stateDescription = if (thumb != null) "preview ready" else "preview not ready" }
            .padding(DtTheme.space.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.photoBackground),
            contentAlignment = Alignment.Center) {
            if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else DtIconImage(DtIcon.Styles, null, c.textMuted, DtTheme.sizes.icon)
            if (e.favorite) DtIconImage(DtIcon.FavoriteOn, null, c.accent, DtTheme.sizes.icon, Modifier.align(Alignment.TopEnd))
        }
        DtText(e.label, DtTheme.type.small, c.text, Modifier.padding(top = DtTheme.space.xxs))
    }
}

/**
 * The bar while a style is shown on the photo: its name, cancel · append · apply. Nothing else of the panel can be
 * used meanwhile (the history is not changed until append or apply).
 */
@Composable
internal fun L1StyleBar(controller: DarkroomController, name: String, busy: Boolean, modifier: Modifier) {
    val c = DtTheme.colors
    Column(modifier.background(c.panel).padding(DtTheme.space.s).semantics { contentDescription = "style preview $name" },
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
        DtText("style · ${name.split('|').last().trim().removePrefix("_l10n_")}", DtTheme.type.label, c.textStrong)
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
            DtTextButton("cancel", { controller.launch { l1Styles.cancel() } }, Modifier.weight(1f), enabled = !busy)
            DtTextButton("append", { controller.launch { l1Styles.append() } }, Modifier.weight(1f), enabled = !busy)
            DtTextButton("apply", { controller.launch { l1Styles.apply() } }, Modifier.weight(1f), enabled = !busy, selected = true)
        }
    }
}
