// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
 * Brief ai-tab-parity adds the columns of desktop's model list: [status] (null: from [installed]), [version] (on disk),
 * [source] (a repository other than the official one, "imported from file" or "local"; null: official), [isDefault],
 * [enabled] (desktop's "enabled": the model darktable uses for its task) and [taskKey] (darktable's task id).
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
    val status: AiModelStatus? = null,
    val version: String? = null,
    val source: String? = null,
    val isDefault: Boolean = false,
    val enabled: Boolean = false,
    val taskKey: String = "",
) {
    val state: AiModelStatus get() = status ?: if (installed) AiModelStatus.DOWNLOADED else AiModelStatus.NOT_DOWNLOADED
    /** desktop: the "enabled" box can be ticked only for a model on disk that this darktable can use */
    val usable: Boolean get() = state == AiModelStatus.DOWNLOADED || state == AiModelStatus.UPDATE_AVAILABLE
}

/** Desktop's model statuses (common/ai_models.h dt_ai_model_status_t; downloading and error are shown by the app). */
enum class AiModelStatus { NOT_DOWNLOADED, DOWNLOADED, UPDATE_AVAILABLE, UPDATE_REQUIRED }

/** Brief ai-tab-parity: a repository models can be installed from; the official one cannot be removed (desktop). */
data class AiRepoLine(val name: String, val official: Boolean)

/** Brief ai-tab-parity: one model a repository offers (desktop's "install models from repository" list). */
data class AiOfferedLine(val id: String, val name: String, val version: String?, val task: String, val bytes: Long,
                         val licence: String?, val status: AiModelStatus, val progress: Float? = null, val installing: Boolean = false)

/** Brief ai-tab-parity: desktop's "install models from repository" dialog: [repository]'s list ([loading], [error]). */
data class AiBrowseUi(val repository: String, val loading: Boolean = false, val error: String? = null, val models: List<AiOfferedLine> = emptyList())

/** Brief ai-tab-parity: a question desktop asks in a dialog, here a card with two buttons ([yes] is the second). */
data class AiQuestion(val key: String, val title: String, val text: String, val yes: String)

/** Brief P10b: settings › AI. [built] false: the engine of this build has no AI features. */
data class AiUi(
    val built: Boolean = true,
    val enabled: Boolean = false,
    val mobileData: Boolean = false,
    val models: List<AiModelLine> = emptyList(),
    val message: String? = null,
    /** brief ai-tab-parity: desktop's other rows of preferences › AI */
    val autoCheck: Boolean = true,
    val provider: String = "auto",
    val checking: Boolean = false,
    val repositories: List<AiRepoLine> = listOf(AiRepoLine("darktable-org/darktable-ai", true)),
    val browse: AiBrowseUi? = null,
    val question: AiQuestion? = null,
)

/** Brief P10b: what settings › AI's controls do. */
class AiActions(
    val onEnabled: (Boolean) -> Unit = {},
    val onMobileData: (Boolean) -> Unit = {},
    val onDownload: (String) -> Unit = {},
    val onCancel: (String) -> Unit = {},
    val onDelete: (String) -> Unit = {},
    /** brief ai-tab-parity */
    val onAutoCheck: (Boolean) -> Unit = {},
    val onProvider: (String) -> Unit = {},
    val onModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    val onCheckUpdates: () -> Unit = {},
    val onDownloadDefault: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onBrowse: (String) -> Unit = {},
    val onCloseBrowse: () -> Unit = {},
    val onInstallOffered: (String) -> Unit = {},
    val onAddRepository: (String) -> Unit = {},
    val onRemoveRepository: (String) -> Unit = {},
    /** the answer to [AiUi.question] */
    val onAnswer: (String, Boolean) -> Unit = { _, _ -> },
)

private fun size(b: Long) = String.format(Locale.ROOT, "%.0f MB", b / 1e6)

@Composable
private fun statusText(s: AiModelStatus) = stringResource(when (s) {
    AiModelStatus.DOWNLOADED -> R.string.ait_status_downloaded; AiModelStatus.UPDATE_AVAILABLE -> R.string.ait_status_update_available
    AiModelStatus.UPDATE_REQUIRED -> R.string.ait_status_update_required; AiModelStatus.NOT_DOWNLOADED -> R.string.ait_status_not_downloaded
})

/**
 * Brief P10b: settings › AI, as desktop's preferences › AI: "enable AI features" (off by default, as desktop), then the
 * models with their task, size and licence, installed or not; download (Wi-Fi unless mobile data is allowed), cancel,
 * delete. Brief ai-tab-parity: desktop's general rows (automatic update check, AI acceleration, the ONNX Runtime library
 * as not applicable), the model list's status, version, source, default and enabled, "download / update default",
 * "check for updates", "import from file…", "install from repository…" and the repositories.
 */
@Composable
internal fun AiSettingsGroup(ui: AiUi, a: AiActions, choose: (SettingsList) -> Unit = {}, type: (SettingsText) -> Unit = {}) {
    if (!ui.built) {
        DtSection(null) { DtSettingRow(stringResource(R.string.ai_not_built)) }
        return
    }
    // owner, 21 Dec 2026: the same sections, rows, switches and colours as every other settings page; each titled
    // section folds by its title and keeps its notes behind the "i" there
    val generalNotes = listOfNotNull(
        stringResource(R.string.ai_enable_note),
        if (ui.enabled) stringResource(R.string.ait_auto_check_sub) else null,
        if (ui.enabled) stringResource(R.string.ait_mobile_data_sub) else null,
        if (ui.enabled) stringResource(R.string.ait_provider_note) else null,
        if (ui.enabled) stringResource(R.string.ait_ort_note) else null,
    ).joinToString("\n\n")
    DtSection(stringResource(R.string.ait_general), footer = generalNotes) {
        DtSwitchRow(stringResource(R.string.ai_enable), ui.enabled, { a.onEnabled(!ui.enabled) })
        if (ui.enabled) {
            DtSwitchRow(stringResource(R.string.ait_auto_check), ui.autoCheck, { a.onAutoCheck(!ui.autoCheck) })
            DtSwitchRow(stringResource(R.string.ai_mobile_data), ui.mobileData, { a.onMobileData(!ui.mobileData) })
            val providerTitle = stringResource(R.string.ait_provider)
            val providers = listOf("auto", "CPU")
            val providerLabels = listOf(stringResource(R.string.ait_provider_auto), stringResource(R.string.ait_provider_cpu))
            DtSettingRow(providerTitle, providerLabels.getOrElse(providers.indexOf(ui.provider)) { ui.provider }, {
                choose(SettingsList(providerTitle, providerLabels, providers.indexOf(ui.provider)) { i -> a.onProvider(providers[i]) })
            }, description = "AI acceleration")
            DtSettingRow(stringResource(R.string.ait_ort), stringResource(R.string.ait_ort_value), description = "ONNX Runtime library")
        }
    }
    if (!ui.enabled) return
    if (ui.message != null || ui.question != null) DtSection(null) {
        ui.message?.let { DtSettingRow(it, description = "AI message") }
        ui.question?.let { q -> QuestionCard(q, a) }
    }
    DtSection(stringResource(R.string.ai_models), footer = stringResource(R.string.ai_models_note)) {
        for (m in ui.models) ModelLine(m, a)
        DtSettingRow(stringResource(R.string.ait_download_default), onClick = a.onDownloadDefault,
            description = "AI download default")
        DtSettingRow(stringResource(R.string.ait_check), if (ui.checking) stringResource(R.string.ait_checking) else null, a.onCheckUpdates,
            enabled = !ui.checking, description = "AI check for updates")
        DtSettingRow(stringResource(R.string.ait_import), onClick = a.onImport, description = "AI import from file")
        DtSettingRow(stringResource(R.string.ait_from_repo), onClick = { a.onBrowse(ui.browse?.repository ?: ui.repositories.first().name) },
            description = "AI install from repository")
    }
    ui.browse?.let { b -> BrowseSection(b, ui.repositories, a, choose) }
    val addTitle = stringResource(R.string.ait_add_repo_title)
    DtSection(stringResource(R.string.ait_repos), footer = stringResource(R.string.ait_repos_note)) {
        for (r in ui.repositories) {
            val remove: (@Composable () -> Unit)? = if (r.official) null else {
                { DtTextButton(stringResource(R.string.ait_remove), { a.onRemoveRepository(r.name) }, compact = true) }
            }
            DtSettingRow(r.name, sub = if (r.official) stringResource(R.string.ait_official) else null, description = "repository ${r.name}", trailing = remove)
        }
        DtSettingRow(stringResource(R.string.ait_add_repo), onClick = { type(SettingsText(addTitle, "") { a.onAddRepository(it.trim()) }) },
            description = "AI add repository")
    }
}

@Composable
private fun QuestionCard(q: AiQuestion, a: AiActions) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().background(c.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2)
        .semantics { contentDescription = "AI question ${q.key}" }, verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        DtText(q.title, DtTheme.type.label, c.textStrong)
        DtText(q.text, DtTheme.type.small, c.text, maxLines = 10)
        Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(noLabel(q.key)), { a.onAnswer(q.key, false) }, compact = true)
            DtTextButton(q.yes, { a.onAnswer(q.key, true) }, compact = true)
        }
    }
}

/** desktop's update question says "later"; its other questions "cancel" */
private fun noLabel(key: String) = if (key == "update") R.string.ait_later else R.string.ait_cancel

/**
 * One model (owner, 21 Dec 2026: tidier list): the name on its own line (two lines before an ellipsis), one line of
 * task, size, status and version, one muted line of default and licence, the action at the top right, "enabled"
 * (a switch, as every settings page) under it; each model is one row of the models card.
 */
@Composable
private fun ModelLine(m: AiModelLine, a: AiActions) {
    val c = DtTheme.colors
    Column(
        Modifier.fillMaxWidth().background(c.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2)
            .semantics { contentDescription = "model ${m.id}" },
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                DtText(m.name, DtTheme.type.label, c.textStrong, maxLines = 2)
                val state = when {
                    m.installing -> stringResource(R.string.ai_installing)
                    m.progress != null -> stringResource(R.string.ai_downloading, (m.progress * 100f).toInt())
                    else -> statusText(m.state)
                }
                val parts = listOfNotNull(m.task.takeIf { it.isNotEmpty() }, if (m.bytes > 0) size(m.bytes) else null, state,
                    m.version?.takeIf { m.state != AiModelStatus.NOT_DOWNLOADED }?.let { stringResource(R.string.ait_version, it) })
                DtText(parts.joinToString(" · "), DtTheme.type.small, c.text, maxLines = 2)
                m.source?.let { DtText(stringResource(R.string.ait_source, it), DtTheme.type.small, c.accent, maxLines = 2) }
                val extra = listOfNotNull(if (m.isDefault) stringResource(R.string.ait_default) else null,
                    m.licence.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.ai_licence, it) })
                if (extra.isNotEmpty()) DtText(extra.joinToString(" · "), DtTheme.type.small, c.textMuted, maxLines = 3)
                // not offered: upscale (not built on phones); a model imported from a file has no repository to download from
                if (!m.offered && (m.taskKey.isEmpty() || m.taskKey == "upscale")) DtText(stringResource(R.string.ai_upscale_note), DtTheme.type.small, c.textMuted, maxLines = 3)
                else m.note?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 3) }
            }
            when {
                m.installing -> {}
                m.progress != null -> DtTextButton(stringResource(R.string.ai_cancel), { a.onCancel(m.id) }, compact = true)
                m.offered && (m.state == AiModelStatus.UPDATE_AVAILABLE || m.state == AiModelStatus.UPDATE_REQUIRED) ->
                    DtTextButton(stringResource(R.string.ait_update), { a.onDownload(m.id) }, compact = true)
                m.installed || m.state == AiModelStatus.UPDATE_REQUIRED -> DtTextButton(stringResource(R.string.ai_delete), { a.onDelete(m.id) }, compact = true)
                m.offered -> DtTextButton(stringResource(R.string.ai_download), { a.onDownload(m.id) }, compact = true)
            }
        }
        m.progress?.let { ProgressLine(it, Modifier.padding(top = DtTheme.space.s1)) }
        if (m.offered && m.state != AiModelStatus.NOT_DOWNLOADED && m.progress == null && !m.installing &&
            (m.state == AiModelStatus.UPDATE_AVAILABLE || m.state == AiModelStatus.UPDATE_REQUIRED))
            Row(Modifier.padding(top = DtTheme.space.hair)) { DtTextButton(stringResource(R.string.ai_delete), { a.onDelete(m.id) }, compact = true) }
        if (m.taskKey.isNotEmpty() && m.state != AiModelStatus.NOT_DOWNLOADED)
            Row(
                Modifier.fillMaxWidth().padding(top = DtTheme.space.s1)
                    .clickable(enabled = m.usable, role = Role.Switch) { a.onModelEnabled(m.id, !m.enabled) }
                    .semantics { contentDescription = "enabled ${m.id}"; stateDescription = if (m.enabled) "on" else "off" }
                    .heightIn(min = DtTheme.sizes.button),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DtText(stringResource(R.string.ait_enabled), DtTheme.type.label, if (m.usable) c.text else c.textDisabled, Modifier.weight(1f))
                DtSwitch(m.enabled, m.usable)
            }
    }
}

@Composable
private fun BrowseSection(b: AiBrowseUi, repos: List<AiRepoLine>, a: AiActions, choose: (SettingsList) -> Unit) {
    val c = DtTheme.colors
    val title = stringResource(R.string.ait_repository)
    DtSection(stringResource(R.string.ait_repo_section)) {
        DtSettingRow(title, b.repository, {
            choose(SettingsList(title, repos.map { it.name }, repos.indexOfFirst { it.name == b.repository }) { i -> a.onBrowse(repos[i].name) })
        }, description = "AI browse repository")
        when {
            b.loading -> DtSettingRow(stringResource(R.string.ait_retrieving))
            b.error != null -> DtSettingRow(b.error)
            b.models.isEmpty() -> DtSettingRow(stringResource(R.string.ait_nothing))
        }
        for (m in b.models) Row(
            Modifier.fillMaxWidth().background(c.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2)
                .semantics { contentDescription = "offered ${m.id}" },
            verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                DtText(m.name, DtTheme.type.label, c.textStrong, maxLines = 2)
                val state = when {
                    m.installing -> stringResource(R.string.ai_installing)
                    m.progress != null -> stringResource(R.string.ai_downloading, (m.progress * 100f).toInt())
                    else -> statusText(m.status)
                }
                DtText(listOfNotNull(m.task.takeIf { it.isNotEmpty() }, m.version?.let { stringResource(R.string.ait_version, it) },
                    if (m.bytes > 0) size(m.bytes) else null, state).joinToString(" · "), DtTheme.type.small, c.text, maxLines = 2)
                m.licence?.let { DtText(stringResource(R.string.ai_licence, it), DtTheme.type.small, c.textMuted, maxLines = 2) }
                m.progress?.let { ProgressLine(it, Modifier.padding(top = DtTheme.space.hair)) }
            }
            when {
                m.installing -> {}
                m.progress != null -> DtTextButton(stringResource(R.string.ai_cancel), { a.onCancel(m.id) }, compact = true)
                m.status != AiModelStatus.DOWNLOADED -> DtTextButton(stringResource(if (m.status == AiModelStatus.NOT_DOWNLOADED) R.string.ait_install else R.string.ait_update),
                    { a.onInstallOffered(m.id) }, compact = true)
            }
        }
        DtSettingRow(stringResource(R.string.ait_close), onClick = a.onCloseBrowse, description = "AI close repository list")
    }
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
