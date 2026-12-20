// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.speed.Advice
import app.dtandroid.darkroom.speed.GpuAdvice
import app.dtandroid.darkroom.speed.PhoneAdvice
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/*
 * Brief P13c-1: the setup's "your phone" step (step 4). It reads the phone ([SetupUi.phone]) and says, section by
 * section, what was found, what it means for editing, what the app recommends and what is set now. Each section's
 * title says whether it is a choice, a test or information. The recommendations come from [PhoneAdvice]; "use the
 * recommended settings" applies every one not yet followed ([SetupActions.useRecommended]).
 */

@Composable
internal fun PhoneStep(ui: SetupUi, a: SetupActions, choose: (SetupList) -> Unit) {
    SetupTitle(stringResource(R.string.phone_title))
    SetupParagraph(stringResource(R.string.phone_intro))
    val phone = ui.phone
    if (phone == null) {
        SetupParagraph(stringResource(R.string.phone_reading))
        return
    }
    val advice = ui.advice
    val memory = advice.filterIsInstance<Advice.Memory>().first()
    val cache = advice.filterIsInstance<Advice.ThumbnailCache>().first()
    val gpu = advice.filterIsInstance<Advice.Gpu>().first()
    val p = ui.processing

    // memory: darktable resources, with a bar of the phone's memory and darktable's share of it
    DtSection(stringResource(R.string.phone_kind_choice, stringResource(R.string.phone_memory)), stringResource(R.string.phone_memory_next_start)) {
        val used = PhoneAdvice.darktableBytes(phone.totalRam, p.memory)
        ShareBar("picture memory share", used, phone.totalRam, stringResource(R.string.phone_memory_bar, gb(used), gb(phone.totalRam)),
            stringResource(R.string.phone_legend_darktable), stringResource(R.string.phone_legend_rest))
        val choices = listOf(ProcessingResources.Choice.LESS, ProcessingResources.Choice.NORMAL, ProcessingResources.Choice.MORE)
        val title = stringResource(R.string.proc_memory)
        val names = choices.map { memoryText(it) }
        DtSettingRow(title, memoryText(p.memory), { choose(SetupList(title, names, choices.indexOf(p.memory)) { i -> a.onMemory(choices[i]) }) },
            description = "phone memory")
        AdviceLines(stringResource(memory.why), recommended(memory.matches, memoryText(memory.recommended)), memory.matches, "memory")
        if (p.memoryPending) AdviceLines(stringResource(R.string.proc_pending), null, false, "memory pending")
    }

    // the GPU: its test from here (the same check as settings' switch), its progress and its result
    val gpuTitle = stringResource(R.string.phone_gpu)
    DtSection(stringResource(if (gpu.state == GpuAdvice.NO_DRIVER) R.string.phone_kind_info else R.string.phone_kind_test, gpuTitle),
        stringResource(R.string.p13b_gpu_what)) {
        val state = stringResource(R.string.setup_gpu)
        when (gpu.state) {
            GpuAdvice.NO_DRIVER -> DtSettingRow(state, stringResource(R.string.setup_gpu_unavailable), description = "gpu unavailable")
            GpuAdvice.TEST -> DtSettingRow(stringResource(R.string.phone_gpu_test), state + ": " + stringResource(R.string.setup_gpu_off), a.onGpuTest,
                description = "gpu test", icon = DtIcon.Play)
            GpuAdvice.TESTING -> DtSettingRow(stringResource(R.string.phone_gpu_testing), p.gpuBusy?.let { "$it…" }, description = "gpu testing", icon = DtIcon.Timer)
            GpuAdvice.ON -> DtSettingRow(state, stringResource(R.string.setup_gpu_on), description = "gpu on")
            GpuAdvice.SLOWER, GpuAdvice.OFF -> DtSettingRow(state, stringResource(R.string.setup_gpu_off), description = "gpu off")
        }
        // the check's own words (why it is off, or its numbers)
        if (gpu.state == GpuAdvice.ON || gpu.state == GpuAdvice.OFF || gpu.state == GpuAdvice.SLOWER)
            p.gpuNote?.let { AdviceLines(it, null, false, "gpu note") }
        val why = if (gpu.state == GpuAdvice.SLOWER) stringResource(gpu.why, SettingsCategory.EDITING.text()) else stringResource(gpu.why)
        AdviceLines(why, if (gpu.state == GpuAdvice.TEST) recommended(false, stringResource(R.string.phone_gpu_test)) else null, false, "gpu")
        if (gpu.state == GpuAdvice.OFF) DtSettingRow(stringResource(R.string.phone_gpu_again), onClick = a.onGpuTest, description = "gpu test again")
    }

    // storage: the thumbnail cache, with a bar of the free space and the cache's share of it
    DtSection(stringResource(R.string.phone_kind_choice, stringResource(R.string.phone_storage)), stringResource(R.string.setup_cache_note)) {
        val bytes = ui.prefs.thumbnailCacheMb.toLong() shl 20
        ShareBar("picture storage share", bytes, phone.freeBytes, stringResource(R.string.phone_storage_bar, gb(phone.freeBytes), mb(ui.prefs.thumbnailCacheMb)),
            stringResource(R.string.phone_legend_thumbnails), stringResource(R.string.phone_legend_free))
        val choices = AppPrefs.THUMBNAIL_CACHE_CHOICES_MB
        val title = stringResource(R.string.settings_thumb_cache)
        DtSettingRow(title, mb(ui.prefs.thumbnailCacheMb), {
            choose(SetupList(title, choices.map { mb(it) }, choices.indexOf(ui.prefs.thumbnailCacheMb)) { i -> a.thumbnailCache(choices[i]) })
        }, description = "phone thumbnail cache")
        AdviceLines(stringResource(cache.why), recommended(cache.matches, mb(cache.recommendedMb)), cache.matches, "cache")
    }

    // every recommendation at once
    DtSection(null) {
        val todo = advice.filterNot { it.matches }
        if (todo.isEmpty()) DtSettingRow(stringResource(R.string.phone_all_recommended), icon = DtIcon.Check, description = "all recommended")
        else {
            val changes = todo.map { x ->
                when (x) {
                    is Advice.Memory -> stringResource(R.string.proc_memory) + ": " + memoryText(x.recommended)
                    is Advice.ThumbnailCache -> stringResource(R.string.settings_thumb_cache) + ": " + mb(x.recommendedMb)
                    is Advice.Gpu -> stringResource(R.string.phone_gpu_test)
                }
            }
            // the page's main button: in the accent, as "next" is
            Row(Modifier.fillMaxWidth().background(DtTheme.colors.panel).padding(DtTheme.space.s3), horizontalArrangement = Arrangement.Center) {
                DtTextButton(stringResource(R.string.phone_use_recommended), { a.useRecommended(advice) },
                    Modifier.semantics { contentDescription = "use recommended" }, selected = true, icon = DtIcon.Check)
            }
            AdviceLines(stringResource(R.string.phone_use_recommended_note, changes.joinToString(" · ")), null, false, "recommended changes")
        }
    }

    // photo access: the photos step's button, or "allowed"
    DtSection(stringResource(if (ui.allFilesAccess) R.string.phone_kind_info else R.string.phone_kind_choice, stringResource(R.string.setup_access)),
        stringResource(R.string.phone_access_note)) {
        DtSettingRow(stringResource(R.string.setup_access),
            stringResource(if (ui.allFilesAccess) R.string.setup_access_granted else R.string.setup_access_missing), description = "phone access")
        if (!ui.allFilesAccess) DtSettingRow(stringResource(R.string.settings_allow_all_files), onClick = a.onAllFilesAccess)
    }

    // information only
    DtSection(stringResource(R.string.phone_kind_info, stringResource(R.string.phone_processor)), stringResource(R.string.phone_processor_note)) {
        DtSettingRow(stringResource(R.string.phone_processor),
            listOfNotNull(stringResource(R.string.phone_cores, phone.cores), phone.abi, phone.soc).joinToString(" · "), description = "phone processor")
    }
    DtSection(stringResource(R.string.phone_kind_info, stringResource(R.string.phone_screen)), stringResource(R.string.phone_screen_note, phone.smallestWidthDp)) {
        DtSettingRow(stringResource(R.string.phone_screen),
            stringResource(if (phone.tablet) R.string.phone_screen_tablet else R.string.phone_screen_phone), description = "phone screen")
    }
    if (phone.powerSave) DtSection(stringResource(R.string.phone_kind_info, stringResource(R.string.phone_battery)), stringResource(R.string.phone_battery_note)) {
        DtSettingRow(stringResource(R.string.phone_battery), stringResource(R.string.phone_battery_on), description = "phone battery saver")
    }
}

/** The ready page's "phone" row: memory choice · GPU state · thumbnail cache size. */
@Composable
internal fun phoneSummary(ui: SetupUi): String {
    val gpu = stringResource(when (ui.gpu) {
        SetupGpu.ON -> R.string.setup_gpu_on; SetupGpu.OFF -> R.string.setup_gpu_off; SetupGpu.UNAVAILABLE -> R.string.setup_gpu_unavailable
    })
    val state = if (ui.processing.busy) stringResource(R.string.phone_gpu_testing) else stringResource(R.string.phone_sum_gpu, gpu)
    return stringResource(R.string.phone_sum_value, memoryText(ui.processing.memory), state, mb(ui.prefs.thumbnailCacheMb))
}

@Composable
private fun memoryText(c: ProcessingResources.Choice): String = stringResource(when (c) {
    ProcessingResources.Choice.LESS -> R.string.proc_less
    ProcessingResources.Choice.MORE -> R.string.proc_more
    ProcessingResources.Choice.NORMAL -> R.string.proc_normal
})

@Composable
private fun recommended(matches: Boolean, value: String): String =
    if (matches) stringResource(R.string.phone_recommended_ok) else stringResource(R.string.phone_recommended, value)

/**
 * Under a row: the recommendation ([recommendation], in the accent, with the check when the setting follows it) and
 * [why] (muted, never cut: Italian sentences are long).
 */
@Composable
private fun AdviceLines(why: String, recommendation: String?, matches: Boolean, description: String) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().background(c.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "advice $description" }, verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        recommendation?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                if (!matches) DtIconImage(DtIcon.ArrowRight, null, c.accent, DtTheme.sizes.icon)
                DtText(it, DtTheme.type.label, c.accent, maxLines = 3)
            }
        }
        DtText(why, DtTheme.type.small, c.textMuted, maxLines = Int.MAX_VALUE)
    }
}

/**
 * Brief P13c-1's picture of a share: a bar of the whole (the phone's memory, its free space) with the part (darktable's
 * memory, the thumbnails) in the accent, and the sentence that says the numbers under it.
 */
@Composable
private fun ShareBar(description: String, part: Long, whole: Long, caption: String, partName: String, restName: String) {
    val c = DtTheme.colors
    val share = (part.toDouble() / whole.coerceAtLeast(1L)).toFloat().coerceIn(BAR_MIN, BAR_MAX)
    Column(Modifier.fillMaxWidth().background(c.panel).padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        Row(Modifier.fillMaxWidth().height(DtTheme.space.s3).clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
            .semantics { contentDescription = "$description ${(share * PERCENT).toInt()}" }) {
            Box(Modifier.weight(share).fillMaxHeight().background(c.accent))
            Box(Modifier.weight(1f - share).fillMaxHeight().background(c.sliderTrack))
        }
        // the legend: which colour is which
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3), verticalAlignment = Alignment.CenterVertically) {
            Legend(c.accent, partName, Modifier.weight(1f))
            Legend(c.sliderTrack, restName, Modifier.weight(1f))
        }
        DtText(caption, DtTheme.type.small, c.text, maxLines = Int.MAX_VALUE)
    }
}

@Composable
private fun Legend(colour: androidx.compose.ui.graphics.Color, name: String, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(DtTheme.sizes.labelDot).clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).background(colour))
        DtText(name, DtTheme.type.small, DtTheme.colors.textMuted, maxLines = 2)
    }
}

/** bytes as "4.1 GB" */
private fun gb(bytes: Long): String = String.format(Locale.getDefault(), "%.1f GB", bytes / GIB)

private const val GIB = 1073741824.0
/** the bar always shows both parts, however small one of them is */
private const val BAR_MIN = 0.02f
private const val BAR_MAX = 0.98f
private const val PERCENT = 100
