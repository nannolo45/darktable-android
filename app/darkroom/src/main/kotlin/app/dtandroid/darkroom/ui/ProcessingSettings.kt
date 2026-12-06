// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P4b: Settings › processing. What the section shows; the app fills it. [gpuBusy]: the GPU is being switched on and
 * checked (the step); [gpuNote]: the last result (why it is off, or the check's numbers). Brief P8a: part of the settings
 * page (darkroom & processing); "measure speed" left the product (the lab branch keeps it).
 */
data class ProcessingUi(
    val gpu: Boolean = false,
    val gpuBusy: String? = null,
    val gpuNote: String? = null,
    /** brief P4d: what "copy GPU details" copies (library tries, platforms, darktable's OpenCL log); null = none yet */
    val gpuDetails: String? = null,
    /** brief P4e: the GPU check found the GPU slower than the CPU (its text); the GPU may be forced on after a second confirmation */
    val gpuSlower: String? = null,
    val memory: ProcessingResources.Choice = ProcessingResources.Choice.NORMAL,
    /** the memory plan in force (from the engine's start) */
    val memoryNow: String? = null,
    /** the setting differs from the plan in force: it applies at the next start */
    val memoryPending: Boolean = false,
) {
    val busy: Boolean get() = gpuBusy != null
}

/** Brief P8a: the GPU switch and processing memory, as a group of the settings page ([SettingsHeading] above it). */
@Composable
fun ProcessingSettings(
    ui: ProcessingUi,
    onGpu: (Boolean) -> Unit,
    onMemory: (ProcessingResources.Choice) -> Unit,
    onCopyGpu: () -> Unit = {},
    onGpuForce: () -> Unit = {},
) {
    var confirmForce by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
            Heading(stringResource(R.string.proc_gpu))
            Row(Modifier.padding(horizontal = DtTheme.space.page).semantics { contentDescription = "gpu ${if (ui.gpu) "on" else "off"}" },
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                DtTextButton(stringResource(R.string.proc_off), { onGpu(false) }, selected = !ui.gpu, enabled = !ui.busy)
                DtTextButton(stringResource(R.string.proc_on), { onGpu(true) }, selected = ui.gpu, enabled = !ui.busy)
            }
            Note(stringResource(R.string.proc_gpu_note))
            ui.gpuBusy?.let { Line("$it…", Modifier.semantics { contentDescription = "gpu busy" }) }
            ui.gpuNote?.let { Line(it, Modifier.semantics { contentDescription = "gpu note" }) }
            // brief P4e: a GPU slower than the CPU stays off unless the user confirms twice
            if (ui.gpuSlower != null && !ui.gpu) {
                if (!confirmForce) Row(Modifier.padding(horizontal = DtTheme.space.page)) {
                    DtTextButton(stringResource(R.string.proc_gpu_anyway), { confirmForce = true }, enabled = !ui.busy)
                } else {
                    Line(stringResource(R.string.proc_gpu_slow),
                        Modifier.semantics { contentDescription = "gpu force confirm" })
                    Row(Modifier.padding(horizontal = DtTheme.space.page), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                        DtTextButton(stringResource(R.string.proc_gpu_yes), { confirmForce = false; onGpuForce() }, enabled = !ui.busy)
                        DtTextButton(stringResource(R.string.proc_cancel), { confirmForce = false }, enabled = !ui.busy)
                    }
                }
            }
            Row(Modifier.padding(horizontal = DtTheme.space.page)) {
                DtTextButton(stringResource(R.string.proc_copy_gpu), onCopyGpu, enabled = ui.gpuDetails != null && !ui.busy)
            }

            Heading(stringResource(R.string.proc_memory))
            Row(Modifier.padding(horizontal = DtTheme.space.page), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                for (ch in listOf(ProcessingResources.Choice.LESS, ProcessingResources.Choice.NORMAL, ProcessingResources.Choice.MORE))
                    DtTextButton(stringResource(when (ch) { ProcessingResources.Choice.LESS -> R.string.proc_less; ProcessingResources.Choice.MORE -> R.string.proc_more; ProcessingResources.Choice.NORMAL -> R.string.proc_normal }), { onMemory(ch) }, selected = ch == ui.memory, enabled = !ui.busy)
            }
            Note(stringResource(R.string.proc_memory_note))
            ui.memoryNow?.let { Line(stringResource(R.string.proc_now, it)) }
            if (ui.memoryPending) Line(stringResource(R.string.proc_pending), Modifier.semantics { contentDescription = "memory pending" })

    }
}

@Composable
private fun Heading(text: String) {
    DtText(text, DtTheme.type.label, DtTheme.colors.textStrong,
        Modifier.fillMaxWidth().padding(start = DtTheme.space.page, end = DtTheme.space.page, top = DtTheme.space.s3, bottom = DtTheme.space.s2))
}

@Composable
private fun Note(text: String) = DtNote(text, Modifier.padding(horizontal = DtTheme.space.page)) // brief P8k: the shared help note

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) {
    DtText(text, DtTheme.type.small, DtTheme.colors.text,
        modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 8)
}
