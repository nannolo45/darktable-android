// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.dtandroid.darkroom.ui.BgJob
import app.dtandroid.darkroom.ui.backgroundJobs

/**
 * P10h: the background jobs of the whole app ([backgroundJobs]), from each job's state flow, for the lighttable's strip
 * and panel list and the thin line on the other screens. [lplStrip]: LightPhotoLibrary's transfers are included (the
 * lighttable passes its "show progress in the lighttable" setting).
 */
@Composable
internal fun rememberBackgroundJobs(vm: AppViewModel, lplStrip: Boolean = true): List<BgJob> {
    val c = vm.controller
    val export by c.exports.job.collectAsState()
    val batch by c.lighttableBatch.job.collectAsState()
    val importing by c.importJob.job.collectAsState()
    val cp by c.copyPaste.state.collectAsState()
    val copied by vm.library.collectAsState()
    val lib by AppLibrary.state.collectAsState()
    val ai by AiJobs.items.collectAsState()
    val bridge by Lpl.host.enabled.collectAsState()
    val lpl by Lpl.host.status.collectAsState()
    return backgroundJobs(
        export = export, onStopExport = { c.exports.cancel() },
        batch = batch, onStopBatch = { c.lighttableBatch.stop() },
        importing = importing, onStopImport = { c.importJob.stop() },
        paste = cp.job, onStopPaste = { c.copyPaste.stop() },
        copying = copied.busy,
        scanning = lib.scanning,
        ai = if (ai.isEmpty()) emptyList() else AiJobs.lines(), onStopAi = { AiJobs.cancel(it) },
        lpl = if (bridge) LplArrivals.strip(lplStrip, lpl) else null,
        onStopLpl = lpl.incoming?.takeIf { it.running }?.let { { Lpl.host.stopIncoming() } },
    )
}
