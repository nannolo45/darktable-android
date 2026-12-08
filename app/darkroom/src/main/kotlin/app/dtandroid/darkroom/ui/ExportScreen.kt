// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.schema.Dt10n
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.flow.emptyFlow
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.ExportJob
import app.dtandroid.darkroom.ExportNames
import app.dtandroid.darkroom.ExportScope
import app.dtandroid.darkroom.ExportSettings
import app.dtandroid.darkroom.ExportSize
import app.dtandroid.darkroom.ExportTarget
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.Overlay
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportProfile
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import app.dtandroid.ui.icons.DtIcon
import kotlin.math.roundToInt
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P3g: the export screen (mockup B3-Export; darktable's export module: storage options, format options,
 * global options) with the progress of the export under way, and the darkroom top bar's small indicator.
 * ui-spec.md section "export".
 */

/** One of the screen's lists, open in a sheet: its title, entries and which is chosen. */
private class ExportList(val title: String, val entries: List<String>, val chosen: Int, val disabled: Set<Int> = emptySet(), val choose: (Int) -> Unit)

@Composable
fun BoxScope.ExportScreen(controller: DarkroomController, s: DarkroomState, tablet: Boolean) {
    ProvideAppText()
    val ex = controller.exports
    val set by ex.settings.collectAsState()
    val job by ex.job.collectAsState()
    var list by remember { mutableStateOf<ExportList?>(null) }
    var naming by remember { mutableStateOf(false) }
    val c = DtTheme.colors
    val running = job?.running == true
    val seriesSize = s.series.items.size
    val close = {
        // an ended job is forgotten with the screen; one under way stays in the top bar
        ex.dismiss()
        controller.setOverlay(null)
    }
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    Box(
        Modifier.matchParentSize().background(c.bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.TopCenter,
    ) {
        var col = Modifier.fillMaxWidth()
        if (maxW != null) col = col.widthIn(max = maxW)
        Column(col) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "Back", c.text, close, iconSize = DtTheme.sizes.iconLarge)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                    DtText(Dt10n.tr("export"), DtTheme.type.title, c.textStrong)
                    DtText(listOf(s.current?.fileName ?: "", seriesLine(s)).filter { it.isNotEmpty() }.joinToString(" · "),
                        DtTheme.type.small, c.textMuted, middle = true)
                }
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                PanelHeading(Dt10n.tr("storage options"))
                Column(Modifier.padding(horizontal = DtTheme.space.page)) {
                    // brief P3i: LightPhotoLibrary is on offer only for a photo of a server that receives exports; else greyed, with the reason
                    val delivery = ex.delivery
                    val offerTick by (delivery?.lplOfferChanges ?: emptyFlow()).collectAsState(0)
                    val offer = if (offerTick >= 0) delivery?.lplOffer(s.current) ?: LplOffer.Unavailable(AppText.get(R.string.exp_no_lpl)) else LplOffer.Available
                    // brief P9a: without the LightPhotoLibrary bridge the destination is not listed; a remembered choice of it falls back
                    val hidden = offer is LplOffer.Hidden
                    val targets = ExportTarget.entries.filter { !hidden || it != ExportTarget.LPL }
                    LaunchedEffect(hidden, set.target) { if (hidden && set.target == ExportTarget.LPL) ex.set { it.copy(target = ExportTarget.entries.first { t -> t != ExportTarget.LPL }) } }
                    val lplReason = (offer as? LplOffer.Unavailable)?.reason
                    val off = targets.indices.filter { targets[it] == ExportTarget.LPL && lplReason != null }.toSet()
                    ListControl(Dt10n.tr("target storage"), set.target.label, !running) {
                        list = ExportList(Dt10n.tr("target storage"), targets.map { it.label }, targets.indexOf(set.target), off) { i -> ex.set { it.copy(target = targets[i]) } }
                    }
                    val scopes = ExportScope.entries
                    val scopeLabel = { sc: ExportScope -> if (sc == ExportScope.SERIES) "${sc.label} ($seriesSize)" else sc.label }
                    ListControl("images", scopeLabel(set.scope), !running && seriesSize > 1) {
                        list = ExportList("images", scopes.map(scopeLabel), scopes.indexOf(set.scope)) { i -> ex.set { it.copy(scope = scopes[i]) } }
                    }
                    // P10h: "this device": the folder (Android's folder picker, or Pictures/darktable) and desktop's file name pattern
                    if (set.target == ExportTarget.DEVICE) {
                        val defaultFolder = stringResource(R.string.p10h_default_folder)
                        val where = set.folder?.let { ExportNames.folderLabel(it) } ?: defaultFolder
                        ListControl(stringResource(R.string.p10h_folder), where, !running) {
                            val choose = AppText.or(R.string.p10h_choose_folder, "choose a folder…")
                            list = ExportList(AppText.or(R.string.p10h_folder, "folder"), listOf(choose, defaultFolder),
                                if (set.folder == null) 1 else -1, if (ex.pickFolder == null) setOf(0) else emptySet()) { i ->
                                if (i == 0) ex.pickFolder?.invoke() else ex.setFolder(null)
                            }
                        }
                        ListControl(stringResource(R.string.p10h_file_name), set.namePattern, !running) { naming = true }
                        ControlNote(stringResource(R.string.p10h_saved_in, where))
                    } else ControlNote(set.target.note)
                    if (set.scope == ExportScope.SERIES && seriesSize > 1 && s.info != null)
                        ControlNote(stringResource(R.string.exp_reopen_note))
                    if (lplReason != null) ControlNote(stringResource(R.string.exp_lpl_not_offered, lplReason))
                }
                PanelHeading(Dt10n.tr("format options"))
                Column(Modifier.padding(horizontal = DtTheme.space.page)) {
                    val formats = ExportFormat.entries
                    ListControl(Dt10n.tr("file format"), ExportSettings.formatLabel(set.format), !running) {
                        list = ExportList(Dt10n.tr("file format"), formats.map { ExportSettings.formatLabel(it) }, formats.indexOf(set.format)) { i -> ex.set { it.withFormat(formats[i]) } }
                    }
                    val depths = ExportSettings.bitDepths(set.format)
                    if (depths.size > 1) ListControl(Dt10n.tr("bit depth"), "${set.bitDepth} bit", !running) {
                        list = ExportList(Dt10n.tr("bit depth"), depths.map { "$it bit" }, depths.indexOf(set.bitDepth)) { i -> ex.set { it.copy(bitDepth = depths[i]) } }
                    }
                    if (set.lossy) QualitySlider(set.quality, !running) { q -> ex.set { it.withQuality(q) } }
                }
                PanelHeading(Dt10n.tr("global options"))
                Column(Modifier.padding(horizontal = DtTheme.space.page)) {
                    val sizes = ExportSize.entries
                    ListControl(Dt10n.tr("set size"), set.size.label, !running) {
                        list = ExportList(Dt10n.tr("set size"), sizes.map { it.label }, sizes.indexOf(set.size)) { i -> ex.set { it.copy(size = sizes[i]) } }
                    }
                    ToggleControl(Dt10n.tr("high quality resampling"), set.highQuality, !running) { ex.set { it.copy(highQuality = !it.highQuality) } }
                    val profiles = listOf(ExportProfile.IMAGE, ExportProfile.SRGB, ExportProfile.ADOBERGB, ExportProfile.DISPLAYP3)
                    ListControl("profile", ExportSettings.profileLabel(set.profile), !running) {
                        list = ExportList("profile", profiles.map { ExportSettings.profileLabel(it) }, profiles.indexOf(set.profile)) { i -> ex.set { it.copy(profile = profiles[i]) } }
                    }
                }
            }
            job?.let { j -> ExportProgressLines(j, onCancel = { ex.cancel() }) }
            val count = if (set.scope == ExportScope.SERIES && seriesSize > 1) seriesSize else 1
            val ended = job?.let { !it.running } == true
            val label = when {
                running -> stringResource(R.string.exp_running)
                ended -> stringResource(R.string.exp_again)
                count > 1 -> stringResource(R.string.exp_n_images, count)
                else -> Dt10n.tr("export")
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                val blocked = set.target == ExportTarget.LPL && ex.delivery?.lplOffer(s.current) is LplOffer.Unavailable
                DtTextButton(label, { ex.dismiss(); ex.start() }, Modifier.weight(1f), selected = !running, enabled = !running && s.info != null && !blocked)
            }
        }
    }
    if (naming) NameSheet(set.namePattern, s.current, maxW, { p -> ex.setNamePattern(p) }) { naming = false }
    list?.let { l ->
        Sheet(l.title, { list = null }, maxW) {
            for ((i, e) in l.entries.withIndex()) SheetItem(e, enabled = i !in l.disabled, selected = i == l.chosen) { l.choose(i); list = null }
        }
    }
}

private val qualitySlider = Control.Slider(
    id = -2, label = "quality", tooltip = null, hiddenByDefault = false, binding = Binding.None,
    softMin = ExportSettings.QUALITY_MIN.toDouble(), softMax = ExportSettings.QUALITY_MAX.toDouble(),
    hardMin = ExportSettings.QUALITY_MIN.toDouble(), hardMax = ExportSettings.QUALITY_MAX.toDouble(),
    default = ExportSettings.QUALITY_DEFAULT.toDouble(), step = 1.0, digits = 0, factor = 1.0, offset = 0.0,
    format = " %", textDefault = null, integer = true,
)

/** Brief P3i: JPEG and WebP quality as the other sliders: one value per lifted finger, a double tap on the bar resets to 95. */
@Composable
internal fun QualitySlider(quality: Int, enabled: Boolean, onSet: (Int) -> Unit) {
    var moving by remember { mutableStateOf<Double?>(null) }
    SliderControl("quality", qualitySlider, moving ?: quality.toDouble(), enabled,
        onDrag = { moving = it },
        onDragEnd = { moving?.let { onSet(it.roundToInt()) }; moving = null },
        onReset = { onSet(ExportSettings.QUALITY_DEFAULT) }, onExact = {})
}

/** The bar with the percent and the step; for a series the overall bar ("photo n of N") and the photo's own. */
@Composable
fun ExportProgressLines(j: ExportJob, onCancel: () -> Unit) {
    val cancel = if (j.running) onCancel else null
    BatchProgress(j.label, j.overall, step = j.stepLine, onCancel = cancel, cancelLabel = "cancel")
    if (j.series && j.running) BatchProgress(j.fileName, j.photoFraction.toFloat(), step = j.photoLine)
}

/** Brief P3g: the darkroom top bar's small indicator of an export under way or just ended; opens the export screen. */
@Composable
fun ExportIndicator(controller: DarkroomController, s: DarkroomState, compact: Boolean = false) {
    val job by controller.exports.job.collectAsState()
    val j = job
    if (j != null && s.overlay != Overlay.Export) {
        val c = DtTheme.colors
        Column(
            Modifier.width(IntrinsicSize.Max).height(DtTheme.sizes.touch)
                .clickable(role = Role.Button) { controller.exports.open() }
                .semantics { contentDescription = j.short }
                .padding(horizontal = DtTheme.space.s1),
            verticalArrangement = Arrangement.Center,
        ) {
            DtText(if (compact) j.compact else j.short, DtTheme.type.small, if (j.running) c.textStrong else c.textMuted)
            Box(Modifier.fillMaxWidth().padding(top = DtTheme.space.hair).height(DtTheme.sizes.progressLine).background(c.sliderTrack)) {
                Box(Modifier.fillMaxWidth(j.overall).height(DtTheme.sizes.progressLine).background(c.accent))
            }
        }
    }
}

/**
 * P10h: desktop's file name pattern (storage "file on disk"): the pattern, the variables to add with a tap, and what the
 * open photo's file would be called. Each change is kept ([onSet]).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.NameSheet(pattern: String, current: app.dtandroid.darkroom.SeriesItem?, maxW: androidx.compose.ui.unit.Dp?,
                               onSet: (String) -> Unit, onClose: () -> Unit) {
    val c = DtTheme.colors
    var text by remember { mutableStateOf(pattern) }
    val set = { v: String -> text = v; onSet(v) }
    Sheet(stringResource(R.string.p10h_file_name), onClose, maxW) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3)
            .semantics { contentDescription = "file name pattern" }, contentAlignment = Alignment.CenterStart) {
            androidx.compose.foundation.text.BasicTextField(
                value = text, onValueChange = set, singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(c.textBright),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        current?.let { DtText(stringResource(R.string.p10h_name_example, ExportNames.name(text, it, 1, "jpg")), DtTheme.type.small, c.textMuted,
            Modifier.padding(vertical = DtTheme.space.s1).semantics { contentDescription = "file name example" }, maxLines = 2) }
        DtText(stringResource(R.string.p10h_variables), DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1))
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1),
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for (v in ExportNames.VARIABLES) DtTextButton("\$($v)", { set(text + "\$($v)") }, compact = true)
            DtTextButton("/", { set("$text/") }, compact = true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.p10h_reset_name), { set(ExportNames.DEFAULT_PATTERN) }, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.p10h_done), onClose, Modifier.weight(1f), compact = true, selected = true)
        }
        DtText(stringResource(R.string.p10h_name_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 4)
    }
}
