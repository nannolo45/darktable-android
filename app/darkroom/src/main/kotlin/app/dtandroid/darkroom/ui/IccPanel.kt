// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.COLOROUT_OP
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief X7: under input and output colour profile's controls, the user's ICC files of that module (the folder
 * darktable reads, color/in or color/out) and "add ICC profile…" (Android's picker; the file is copied there and
 * the profile list shows it at once).
 */
@Composable
fun IccFilesRow(ctx: PanelContext) {
    val icc = ctx.controller.icc
    val ui by icc.ui.collectAsState()
    val c = DtTheme.colors
    val sp = DtTheme.space
    LaunchedEffect(ctx.key) { icc.refresh() }
    val kind = if (ctx.module.op == COLOROUT_OP) "output" else "input"
    val mine = ui.files.filter { it.kind == kind }
    Column(Modifier.fillMaxWidth().padding(top = sp.s1)) {
        DtText(stringResource(R.string.x7_icc_title), DtTheme.type.label, c.text)
        if (mine.isEmpty()) DtText(stringResource(R.string.x7_icc_none), DtTheme.type.small, c.textMuted, maxLines = 3)
        for (f in mine) {
            if (f.loaded) DtText("${f.name} · ${f.file}", DtTheme.type.small, c.textStrong, maxLines = 2, middle = true)
            else DtText("${f.file} · ${f.reason}", DtTheme.type.small, c.textMuted, maxLines = 2)
        }
        if (!ctx.readOnly) {
            DtTextButton(stringResource(R.string.x7_icc_add), { icc.pick(ctx.module.op) }, Modifier.fillMaxWidth().padding(top = sp.hair),
                enabled = icc.picker != null)
        }
        ui.note?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 4) }
    }
}
