// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme

/**
 * P10h (owner: "there is no indication here or elsewhere that a job is ongoing"): one job running in the background, as
 * darktable desktop's "background jobs" at the bottom of the left panel (src/control/progress.c): a [label] ("exporting
 * photo 3 of 12"), an optional [step] line, a bar at [fraction] (null: the amount is not known) and a cancel ([onStop],
 * null: the job cannot be stopped). [lpl]: a LightPhotoLibrary transfer (its module shows it in the panel already).
 */
data class BgJob(
    val label: String,
    val step: String? = null,
    val fraction: Float? = null,
    val onStop: (() -> Unit)? = null,
    val lpl: Boolean = false,
)

/** P10h: the one short line for [jobs]: the first job's label, "+ 2 more" when there are others; null: nothing runs. */
fun jobsLine(jobs: List<BgJob>): String? {
    val first = jobs.firstOrNull() ?: return null
    return if (jobs.size == 1) first.label
    else first.label + " · " + AppText.or(R.string.jobs_more, "+ %1\$s more", jobs.size - 1)
}

/** P10h: the bar of [jobs]: the mean of the known fractions; null when none is known. */
fun jobsFraction(jobs: List<BgJob>): Float? = jobs.mapNotNull { it.fraction }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

/**
 * P10h: the strip under the lighttable's header (and at the top of the other screens) while jobs run: a thin bar and one
 * short line; a tap opens where the jobs are listed ([onClick], null: not clickable).
 */
@Composable
fun JobsStrip(jobs: List<BgJob>, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val line = jobsLine(jobs) ?: return
    val c = DtTheme.colors
    Column(modifier.fillMaxWidth().background(c.bg)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .semantics { contentDescription = "background jobs" }) {
        JobBar(jobsFraction(jobs))
        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically) {
            DtText(line, DtTheme.type.small, c.textMuted, Modifier.weight(1f), maxLines = 1)
        }
    }
}

/**
 * P10h: darktable's background jobs list, pinned at the bottom of the left panel: each job with its label, step, bar and
 * a cancel. Nothing is shown while no job runs.
 */
@Composable
fun BackgroundJobsList(jobs: List<BgJob>, modifier: Modifier = Modifier) {
    if (jobs.isEmpty()) return
    val c = DtTheme.colors
    Column(modifier.fillMaxWidth().background(c.header).semantics { contentDescription = "background jobs list" }) {
        Divider()
        for (j in jobs) Row(Modifier.fillMaxWidth().padding(start = DtTheme.space.page, end = DtTheme.space.s1, top = DtTheme.space.s1, bottom = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            Column(Modifier.weight(1f).semantics { contentDescription = "job ${j.label}" }) {
                DtText(j.label, DtTheme.type.label, c.textStrong, maxLines = 1)
                j.step?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 1) }
                JobBar(j.fraction, Modifier.padding(top = DtTheme.space.hair))
            }
            j.onStop?.let { DtIconButton(app.dtandroid.ui.icons.DtIcon.Close, "${stringResource(R.string.lt_stop)} ${j.label}", c.textMuted, it) }
        }
    }
}

/** P10h: a thin progress bar in the accent; [fraction] null: an even muted bar (the amount is not known). */
@Composable
fun JobBar(fraction: Float?, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Box(modifier.fillMaxWidth().height(DtTheme.sizes.progressLine).background(c.sliderTrack)) {
        Box(Modifier.fillMaxWidth(fraction?.coerceIn(0f, 1f) ?: 1f).fillMaxHeight().background(if (fraction == null) c.textMuted else c.accent))
    }
}

/**
 * P10h: the jobs running now, from each job's own state, in desktop's order of importance: export first, then the
 * history and style jobs, import's parameters, a paste onto photos, files being copied in, a folder scan, the AI jobs,
 * and LightPhotoLibrary's transfers ([lpl], its strip). Ended jobs are left out (their end line is shown where they were
 * started). The stops are the jobs' own.
 */
fun backgroundJobs(
    export: app.dtandroid.darkroom.ExportJob? = null,
    onStopExport: () -> Unit = {},
    batch: app.dtandroid.darkroom.LighttableBatch.Job? = null,
    onStopBatch: () -> Unit = {},
    importing: app.dtandroid.darkroom.ImportJob.Job? = null,
    onStopImport: () -> Unit = {},
    paste: app.dtandroid.darkroom.CopyPaste.Job? = null,
    onStopPaste: () -> Unit = {},
    copying: String? = null,
    scanning: Boolean = false,
    ai: List<AiJobLine> = emptyList(),
    onStopAi: (Long) -> Unit = {},
    lpl: LplStrip? = null,
    onStopLpl: (() -> Unit)? = null,
): List<BgJob> = buildList {
    export?.takeIf { it.running }?.let { j ->
        add(BgJob(if (j.series) AppText.or(R.string.jobs_export_series, "exporting · photo %1\$s of %2\$s", j.number, j.total)
            else AppText.or(R.string.exj_exporting_file, "exporting %1\$s", j.fileName), j.stepLine, j.overall, onStopExport))
    }
    batch?.takeIf { it.running }?.let { add(BgJob(it.label, null, it.fraction, onStopBatch)) }
    importing?.takeIf { it.running }?.let { add(BgJob(it.label, null, it.fraction, onStopImport)) }
    paste?.takeIf { it.running }?.let { add(BgJob(it.label, it.fileName.ifEmpty { null }, it.fraction, onStopPaste)) }
    copying?.let { add(BgJob(it)) }
    if (scanning) add(BgJob(AppText.or(R.string.jobs_scanning, "scanning folders…")))
    for (l in ai) if (l.state == "running" || l.state == "waiting")
        add(BgJob(l.title, l.step ?: AppText.or(if (l.state == "running") R.string.ai_job_running else R.string.ai_job_waiting, l.state),
            if (l.state == "running") l.progress else 0f, { onStopAi(l.key) }))
    lpl?.let { add(BgJob(it.line, null, it.fraction, onStopLpl, lpl = true)) }
}
