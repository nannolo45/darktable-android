// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/**
 * Brief P10b: one of darktable's AI models in settings › AI. [progress]: 0..1 while it downloads (null: not
 * downloading); [installing]: darktable's installer runs; [offered] false: listed with [note], no download.
 */
data class AiModelLine(
    val id: String,
    val name: String,
    val task: String,
    val bytes: Long,
    val licence: String,
    val installed: Boolean,
    val offered: Boolean = true,
    val note: String? = null,
    val progress: Float? = null,
    val installing: Boolean = false,
)

/** Brief P10b: settings › AI. [built] false: the engine of this build has no AI features. */
data class AiUi(
    val built: Boolean = true,
    val enabled: Boolean = false,
    val mobileData: Boolean = false,
    val models: List<AiModelLine> = emptyList(),
    val message: String? = null,
)

/** Brief P10b: what settings › AI's controls do. */
class AiActions(
    val onEnabled: (Boolean) -> Unit = {},
    val onMobileData: (Boolean) -> Unit = {},
    val onDownload: (String) -> Unit = {},
    val onCancel: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
)

private fun size(b: Long) = String.format(Locale.ROOT, "%.0f MB", b / 1e6)

/**
 * Brief P10b: settings › AI, as desktop's preferences › AI: "enable AI features" (off by default, as desktop), then the
 * models with their task, size and licence, installed or not; download (Wi-Fi unless mobile data is allowed), cancel,
 * delete.
 */
@Composable
fun AiSettingsGroup(ui: AiUi, a: AiActions) {
    val c = DtTheme.colors
    val pad = Modifier.padding(horizontal = DtTheme.space.page)
    if (!ui.built) {
        DtText(stringResource(R.string.ai_not_built), DtTheme.type.small, c.text, pad.padding(vertical = DtTheme.space.hair))
        return
    }
    Column(pad) {
        ToggleControl(stringResource(R.string.ai_enable), ui.enabled, true) { a.onEnabled(!ui.enabled) }
    }
    DtNote(stringResource(R.string.ai_enable_note), pad)
    if (!ui.enabled) return
    Column(pad) {
        ToggleControl(stringResource(R.string.ai_mobile_data), ui.mobileData, true) { a.onMobileData(!ui.mobileData) }
    }
    ui.message?.let { DtText(it, DtTheme.type.small, c.textStrong, pad.padding(vertical = DtTheme.space.hair).semantics { contentDescription = "AI message" }, maxLines = 3) }
    DtSubHeading(stringResource(R.string.ai_models), pad)
    for (m in ui.models) Column(
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
            .semantics { contentDescription = "model ${m.id}" },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            Column(Modifier.weight(1f)) {
                DtText("${m.name} · ${m.task}", DtTheme.type.label, c.textStrong)
                val state = when {
                    m.installing -> stringResource(R.string.ai_installing)
                    m.progress != null -> stringResource(R.string.ai_downloading, (m.progress * 100f).toInt())
                    m.installed -> stringResource(R.string.ai_installed)
                    else -> stringResource(R.string.ai_not_installed)
                }
                DtText("${size(m.bytes)} · $state", DtTheme.type.small, c.text)
                DtText(stringResource(R.string.ai_licence, m.licence), DtTheme.type.small, c.textMuted, maxLines = 2)
            }
            when {
                m.installing -> {}
                m.progress != null -> DtTextButton(stringResource(R.string.ai_cancel), { a.onCancel(m.id) }, compact = true)
                m.installed -> DtTextButton(stringResource(R.string.ai_delete), { a.onDelete(m.id) }, compact = true)
                m.offered -> DtTextButton(stringResource(R.string.ai_download), { a.onDownload(m.id) }, compact = true)
            }
        }
        m.progress?.let { ProgressLine(it, Modifier.padding(top = DtTheme.space.hair)) }
        if (!m.offered) DtText(stringResource(R.string.ai_upscale_note), DtTheme.type.small, c.textMuted, maxLines = 3)
        else m.note?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 3) }
    }
    DtNote(stringResource(R.string.ai_models_note), pad)
}

/** Brief P10b: one AI job as the lighttable and the darkroom list it. */
data class AiJobLine(
    val key: Long,
    val title: String,
    /** "waiting", "running", "done", "failed", "cancelled" */
    val state: String,
    val step: String? = null,
    val progress: Float? = null,
)

/**
 * Brief P10b: the AI jobs (one queue for all): the running one with its bar and "cancel", the waiting ones, the last
 * ended ones (dismissed with "clear").
 */
@Composable
fun AiJobsPanel(jobs: List<AiJobLine>, onCancel: (Long) -> Unit, onClear: () -> Unit, modifier: Modifier = Modifier) {
    if (jobs.isEmpty()) return
    Column(modifier.fillMaxWidth().semantics { contentDescription = "AI jobs" }) {
        for (j in jobs) {
            val active = j.state == "running" || j.state == "waiting"
            val state = when (j.state) {
                "waiting" -> stringResource(R.string.ai_job_waiting); "running" -> stringResource(R.string.ai_job_running)
                "done" -> stringResource(R.string.ai_job_done); "failed" -> stringResource(R.string.ai_job_failed)
                else -> stringResource(R.string.ai_job_cancelled)
            }
            BatchProgress(j.title, if (j.state == "running") j.progress else null, step = j.step ?: state,
                onCancel = if (active) ({ onCancel(j.key) }) else null, cancelLabel = stringResource(R.string.ai_cancel), showBar = j.state == "running")
        }
        if (jobs.any { it.state != "running" && it.state != "waiting" })
            Row(Modifier.padding(horizontal = DtTheme.space.page)) { DtTextButton(stringResource(R.string.ai_jobs_clear), onClear, compact = true) }
    }
}

/** Brief P10b: what neural restore offers for the acted-on photos (lighttable right panel and the darkroom's ⋮). */
data class NeuralRestoreUi(
    val rawDenoise: Boolean,
    val denoise: Boolean,
    /** why a task is not available, shown under it (model missing, not a raw, AI off) */
    val rawNote: String? = null,
    val denoiseNote: String? = null,
    /** the RGB denoise's time on this phone class, said before starting (brief P10b item 4) */
    val denoiseEstimate: String? = null,
)

/**
 * Brief P10b: desktop's neural restore module (libs/neural_restore.c) for the acted-on photos: "raw denoise" writes a
 * DNG and "denoise" a TIFF next to each photo, imported and grouped with it; the source stays untouched. Upscale is not
 * built on phones.
 */
@Composable
fun NeuralRestorePanel(ui: NeuralRestoreUi, count: Int, onRawDenoise: () -> Unit, onDenoise: () -> Unit) {
    val c = DtTheme.colors
    val pad = Modifier.padding(horizontal = DtTheme.space.page)
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        DtTextButton(stringResource(R.string.nr_raw_denoise), onRawDenoise, enabled = ui.rawDenoise && count > 0)
        DtTextButton(stringResource(R.string.nr_denoise), onDenoise, enabled = ui.denoise && count > 0)
    }
    ui.rawNote?.let { DtText(it, DtTheme.type.small, c.textMuted, pad, maxLines = 3) }
    ui.denoiseNote?.let { DtText(it, DtTheme.type.small, c.textMuted, pad, maxLines = 3) }
    DtNote(stringResource(R.string.nr_note, ui.denoiseEstimate ?: stringResource(R.string.nr_estimate_default)), pad)
}
