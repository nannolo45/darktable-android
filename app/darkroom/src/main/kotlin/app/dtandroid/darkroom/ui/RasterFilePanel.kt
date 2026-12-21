// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.RasterFile
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.launch

/**
 * darktable 5.8 external raster masks: desktop's row under the mode (gui_init: the folder button, the info label,
 * "vectorize"). The button opens Android's picker; the mask goes into the photo's .dtdata sidecar.
 */
@Composable
fun RasterFileRow(ctx: PanelContext) {
    val rf = ctx.controller.rasterFile
    val ui by rf.ui.collectAsState()
    val c = DtTheme.colors
    val sp = DtTheme.space
    val scope = rememberCoroutineScope()
    LaunchedEffect(ctx.key, ctx.instance.params) { rf.refresh(ctx.key) }
    Column(Modifier.fillMaxWidth().padding(top = sp.s1)) {
        DtText(RasterFile.label(ui), DtTheme.type.label, if (ui.present) c.textStrong else c.textMuted, maxLines = 2, middle = true)
        if (!ctx.readOnly) {
            DtTextButton(stringResource(R.string.x58_raster_import), { rf.pick(ctx.key) }, Modifier.fillMaxWidth().padding(top = sp.hair),
                enabled = rf.picker != null && !ui.busy, icon = DtIcon.Folder)
            DtTextButton(stringResource(R.string.x58_raster_vectorize), { scope.launch { rf.vectorize(ctx.key) } },
                Modifier.fillMaxWidth().padding(top = sp.hair), enabled = ui.source != "none" && !ui.busy)
        }
        DtText(stringResource(R.string.x58_raster_hint), DtTheme.type.small, c.textMuted, maxLines = 3)
        ui.note?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 4) }
    }
}
