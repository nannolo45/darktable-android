// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.CompositeNodes
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief DT58-composite: composite's area (desktop's 150 x 150 drawing area in src/iop/overlay.c gui_init, which shows
 * the overlay photo or "drop image from filmstrip here") and its 3 x 3 alignment, built by hand over the schema's
 * nodes 0 and 8; the other controls stay generated. Tapping the area opens the filmstrip's photos.
 */

/** The rows the schema's node [id] stands for (composite 0, 8). */
@Composable
fun CompositeRows(id: Int, ctx: PanelContext) {
    when (id) {
        CompositeNodes.AREA -> CompositeArea(ctx)
        CompositeNodes.ALIGNMENT_GRID -> AlignmentGrid(ctx)
    }
}

@Composable
private fun CompositeArea(ctx: PanelContext) {
    val c = DtTheme.colors
    val comp = ctx.controller.composite
    val file = comp.filename(ctx.instance)
    val i = comp.seriesIndex(ctx.state, file)
    val thumb = if (i >= 0) ctx.state.thumbnails[i] else null
    val bmp = remember(thumb) { thumb?.toImageBitmap() }
    val desc = stringResource(R.string.dt58c_area_desc)
    Box(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(DtTheme.sizes.compositeArea)
                .border(DtTheme.sizes.border, c.border)
                .background(c.photoBackground)
                .clickable(enabled = !ctx.readOnly, role = Role.Button) { comp.open(ctx.key) }
                .semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) {
            when {
                bmp != null -> Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                file.isEmpty() -> DtText(stringResource(R.string.dt58c_area_empty), DtTheme.type.small, c.textMuted,
                    Modifier.padding(DtTheme.space.s2), maxLines = 4)
                !comp.present(file) -> DtText(stringResource(R.string.dt58c_area_missing, file.substringAfterLast('/')), DtTheme.type.small,
                    c.textStrong, Modifier.padding(DtTheme.space.s2), maxLines = 4)
                else -> DtText(file.substringAfterLast('/'), DtTheme.type.small, c.text, Modifier.padding(DtTheme.space.s2), maxLines = 4)
            }
        }
    }
}

/** The overlay photo chooser: "no overlay", then the filmstrip's photos (the open one cannot be its own overlay). */
@Composable
fun BoxScope.CompositeOverlays(controller: DarkroomController, s: DarkroomState, tablet: Boolean) {
    val o = s.overlay as? Overlay.CompositeImages ?: return
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    val comp = controller.composite
    val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority } ?: return
    val cur = comp.filename(m)
    val curIndex = comp.seriesIndex(s, cur)
    val c = DtTheme.colors
    Sheet(stringResource(R.string.dt58c_sheet_title), { controller.setOverlay(null) }, maxW) {
        SheetItem(stringResource(R.string.dt58c_none), !s.readOnly && cur.isNotEmpty(), selected = cur.isEmpty()) { comp.clear(o.key) }
        for ((i, item) in s.series.items.withIndex()) {
            val self = i == s.index
            val thumb = s.thumbnails[i]
            val bmp = remember(thumb) { thumb?.toImageBitmap() }
            val desc = stringResource(R.string.dt58c_photo_desc, item.fileName)
            val enabled = !s.readOnly && !self
            Row(
                Modifier.fillMaxWidth().background(if (i == curIndex) c.selected else c.panel)
                    .clickable(enabled = enabled, role = Role.Button) { comp.choose(o.key, item) }
                    .padding(vertical = DtTheme.space.s1)
                    .semantics { contentDescription = desc },
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(DtTheme.sizes.thumbPhoneWidth, DtTheme.sizes.thumbPhoneHeight).background(c.photoBackground)) {
                    if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    DtText(item.fileName, DtTheme.type.body, if (enabled) c.text else c.textDisabled, maxLines = 1)
                    if (self) DtText(stringResource(R.string.dt58c_this_photo), DtTheme.type.small, c.textMuted, maxLines = 1)
                }
            }
        }
    }
}
