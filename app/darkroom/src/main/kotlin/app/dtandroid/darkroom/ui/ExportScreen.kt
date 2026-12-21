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
import app.dtandroid.darkroom.ExportSizeMode
import app.dtandroid.darkroom.ExportConflict
import app.dtandroid.darkroom.ExportChoices
import app.dtandroid.darkroom.DtNames
import app.dtandroid.darkroom.NameTree
import app.dtandroid.darkroom.TreeRow
import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportMetadata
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
    // X1: the sheets of the new rows
    var sizing by remember { mutableStateOf<ExportSizeMode?>(null) }
    var styling by remember { mutableStateOf(false) }
    var meta by remember { mutableStateOf(false) }
    // brief X8: desktop's "ask before exporting in overwrite mode"
    var askOverwrite by remember { mutableStateOf(false) }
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
                        // X1: desktop's "on conflict" (storage "file on disk")
                        val conflicts = ExportConflict.entries
                        ListControl(stringResource(R.string.x1_on_conflict), set.onConflict.label, !running) {
                            list = ExportList(AppText.or(R.string.x1_on_conflict, "on conflict"), conflicts.map { it.label }, conflicts.indexOf(set.onConflict)) { i ->
                                ex.setKept { it.copy(onConflict = conflicts[i]) }
                            }
                        }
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
                    if (depths.size > 1) ListControl(Dt10n.tr("bit depth"), ExportSettings.bitDepthLabel(set.format, set.bitDepth), !running) {
                        list = ExportList(Dt10n.tr("bit depth"), depths.map { ExportSettings.bitDepthLabel(set.format, it) }, depths.indexOf(set.bitDepth)) { i ->
                            ex.set { it.copy(bitDepth = depths[i]) }
                        }
                    }
                    FormatOptions(set, !running, { list = it }) { f -> ex.set(f) }
                }
                PanelHeading(Dt10n.tr("global options"))
                Column(Modifier.padding(horizontal = DtTheme.space.page)) {
                    // X1: desktop's "set size" (pixels, scale, print size) with the quick long-edge choices first
                    val quick = ExportSize.entries
                    val modes = listOf(ExportSizeMode.PIXELS, ExportSizeMode.PERCENT, ExportSizeMode.CM, ExportSizeMode.INCH)
                    ListControl(Dt10n.tr("set size"), set.sizeLabel, !running) {
                        val chosen = set.size?.let { quick.indexOf(it) } ?: (quick.size + modes.indexOf(set.sizeMode))
                        list = ExportList(Dt10n.tr("set size"), quick.map { it.label } + modes.map { sizeModeLabel(it) }, chosen) { i ->
                            if (i < quick.size) ex.set { it.withSize(quick[i]) } else sizing = modes[i - quick.size]
                        }
                    }
                    ToggleControl(stringResource(R.string.x1_allow_upscaling), set.upscale, !running) { ex.set { it.copy(upscale = !it.upscale) } }
                    ToggleControl(Dt10n.tr("high quality resampling"), set.highQuality, !running) { ex.set { it.copy(highQuality = !it.highQuality) } }
                    val profiles = ExportChoices.PROFILES
                    ListControl(stringResource(R.string.x1_profile), ExportSettings.profileLabel(set.profile), !running) {
                        list = ExportList(AppText.or(R.string.x1_profile, "profile"), profiles.map { ExportSettings.profileLabel(it) }, profiles.indexOf(set.profile)) { i -> ex.set { it.copy(profile = profiles[i]) } }
                    }
                    val intents = ExportIntent.entries
                    ListControl(stringResource(R.string.x1_intent), ExportChoices.intentLabel(set.intent), !running) {
                        list = ExportList(AppText.or(R.string.x1_intent, "intent"), intents.map { ExportChoices.intentLabel(it) }, intents.indexOf(set.intent)) { i -> ex.set { it.copy(intent = intents[i]) } }
                    }
                    ListControl(stringResource(R.string.x1_style), set.style?.let { DtNames.leaf(it) } ?: stringResource(R.string.x1_none), !running) { styling = true }
                    if (set.style != null) {
                        val modesS = ExportChoices.styleModeLabels()
                        ListControl(stringResource(R.string.x1_mode), modesS[if (set.styleAppend) 1 else 0], !running) {
                            list = ExportList(AppText.or(R.string.x1_mode, "mode"), modesS, if (set.styleAppend) 1 else 0) { i -> ex.set { it.copy(styleAppend = i == 1) } }
                        }
                    }
                    ListControl(stringResource(R.string.x1_metadata), metadataSummary(set.metadataFlags), !running) { meta = true }
                }
            }
            // P13: an ended job of another photo is not shown here (nor "export again")
            val shown = job?.takeIf { it.concerns(s.current) }
            shown?.let { j -> ExportProgressLines(j, onCancel = { ex.cancel() }) }
            val count = if (set.scope == ExportScope.SERIES && seriesSize > 1) seriesSize else 1
            val ended = shown?.let { !it.running } == true
            val label = when {
                running -> stringResource(R.string.exp_running)
                ended -> stringResource(R.string.exp_again)
                count > 1 -> stringResource(R.string.exp_n_images, count)
                else -> Dt10n.tr("export")
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                val blocked = set.target == ExportTarget.LPL && ex.delivery?.lplOffer(s.current) is LplOffer.Unavailable
                DtTextButton(label, {
                    if (exportAsks(set, controller.desktopPrefs)) askOverwrite = true else { ex.dismiss(); ex.start() }
                }, Modifier.weight(1f), selected = !running, enabled = !running && s.info != null && !blocked)
            }
        }
    }
    if (naming) NameSheet(set.namePattern, s.current, maxW, { p -> ex.setNamePattern(p) }) { naming = false }
    sizing?.let { m -> SizeSheet(set, m, maxW, { v -> ex.set { v } }) { sizing = null } }
    if (styling) StyleSheet(controller, set.style, maxW, { name -> ex.set { it.copy(style = name) } }) { styling = false }
    if (askOverwrite) Sheet(stringResource(R.string.x8_export_overwrite_q), { askOverwrite = false }, maxW) {
        ControlNote(stringResource(R.string.x8_export_overwrite_note))
        SheetItem(Dt10n.tr("export"), enabled = true) { askOverwrite = false; ex.dismiss(); ex.start() }
        SheetItem(stringResource(R.string.lt_cancel), enabled = true) { askOverwrite = false }
    }
    if (meta) MetadataSheet(controller, set.metadataFlags, set.metadataFormulas, maxW, { f -> ex.setKept { it.copy(metadataFlags = f) } },
        { l -> ex.setKept { it.copy(metadataFormulas = l) } }) { meta = false }
    list?.let { l ->
        Sheet(l.title, { list = null }, maxW) {
            for ((i, e) in l.entries.withIndex()) SheetItem(e, enabled = i !in l.disabled, selected = i == l.chosen) { l.choose(i); list = null }
        }
    }
}

/** Brief X8: the export asks first: a file on this device in "on conflict: overwrite" with desktop's question on. */
internal fun exportAsks(set: app.dtandroid.darkroom.ExportSettings, desktop: app.dtandroid.darkroom.DesktopPrefs): Boolean =
    desktop.ask.exportOverwrite && set.target == ExportTarget.DEVICE && set.onConflict == ExportConflict.OVERWRITE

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
    if (j != null && s.overlay != Overlay.Export && j.concerns(s.current)) {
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
            DtTextButton("/", { set("$text/") }, compact = true)
        }
        // X1: desktop's variables, by group, a tap adds one
        for ((title, vars) in ExportNames.GROUPS) {
            DtText(stringResource(title), DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1))
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1),
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                for (v in vars) DtTextButton("\$($v)", { set(text + "\$($v)") }, compact = true)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.p10h_reset_name), { set(ExportNames.DEFAULT_PATTERN) }, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.p10h_done), onClose, Modifier.weight(1f), compact = true, selected = true)
        }
        DtText(stringResource(R.string.p10h_name_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 4)
    }
}

/* ---------------------------------------------------------------------------------------------------------------- */
/* X1: export parity                                                                                                */

private val pngSlider = intSlider("compression", 0, 9, ExportSettings.PNG_COMPRESSION_DEFAULT)
private val tiffLevelSlider = intSlider("compression level", 1, 9, ExportSettings.TIFF_LEVEL_DEFAULT)
private val jxlEffortSlider = intSlider("encoding effort", 1, 9, ExportSettings.JXL_EFFORT_DEFAULT)

/** desktop's "pixel type" for 16-bit TIFF and JPEG XL (tiff.c, jxl.c): unsigned integers or half floats */
@Composable
private fun PixelType(isFloat: Boolean, enabled: Boolean, open: (ExportList) -> Unit, set: (Boolean) -> Unit) {
    val types = ExportChoices.pixelTypeLabels()
    ListControl(stringResource(R.string.x1_pixel_type), types[if (isFloat) 1 else 0], enabled) {
        open(ExportList(AppText.or(R.string.x1_pixel_type, "pixel type"), types, if (isFloat) 1 else 0) { i -> set(i == 1) })
    }
}

private fun intSlider(label: String, min: Int, max: Int, default: Int) = Control.Slider(
    id = -3, label = label, tooltip = null, hiddenByDefault = false, binding = Binding.None,
    softMin = min.toDouble(), softMax = max.toDouble(), hardMin = min.toDouble(), hardMax = max.toDouble(),
    default = default.toDouble(), step = 1.0, digits = 0, factor = 1.0, offset = 0.0, format = "", textDefault = null, integer = true,
)

/** a whole-number slider of the format options: one value per lifted finger, double tap resets */
@Composable
private fun IntSlider(label: String, slider: Control.Slider, value: Int, enabled: Boolean, onSet: (Int) -> Unit) {
    var moving by remember { mutableStateOf<Double?>(null) }
    SliderControl(label, slider, moving ?: value.toDouble(), enabled,
        onDrag = { moving = it },
        onDragEnd = { moving?.let { onSet(it.roundToInt()) }; moving = null },
        onReset = { onSet(slider.default.roundToInt()) }, onExact = {})
}

internal fun sizeModeLabel(m: ExportSizeMode): String = when (m) {
    ExportSizeMode.PIXELS -> AppText.or(R.string.x1_size_pixels, "in pixels…")
    ExportSizeMode.PERCENT -> AppText.or(R.string.x1_size_percent, "in percent…")
    ExportSizeMode.CM -> AppText.or(R.string.x1_size_cm, "in print size, cm…")
    ExportSizeMode.INCH -> AppText.or(R.string.x1_size_inch, "in print size, inch…")
}

/** the metadata row's value: how many of desktop's flags are on */
internal fun metadataSummary(flags: Int): String = when (flags) {
    ExportMetadata.DEFAULT -> AppText.or(R.string.x1_meta_default, "darktable's default")
    0 -> AppText.or(R.string.x1_none, "none")
    else -> ExportChoices.METADATA.filter { flags and it != 0 }.joinToString(", ") { ExportChoices.metadataLabel(it) }
}

/** X1: the format's own options (imageio/format/<name>.c), desktop's labels and defaults */
@Composable
private fun FormatOptions(set: ExportSettings, enabled: Boolean, open: (ExportList) -> Unit, change: ((ExportSettings) -> ExportSettings) -> Unit) {
    when (set.format) {
        ExportFormat.JPEG -> {
            QualitySlider(set.quality, enabled) { q -> change { it.withQuality(q) } }
            val subs = ExportChoices.subsampleLabels()
            ListControl(stringResource(R.string.x1_chroma), subs[set.jpegSubsample.coerceIn(0, 4)], enabled) {
                open(ExportList(AppText.or(R.string.x1_chroma, "chroma subsampling"), subs, set.jpegSubsample) { i -> change { it.copy(jpegSubsample = i) } })
            }
        }
        ExportFormat.PNG -> IntSlider(stringResource(R.string.x1_compression), pngSlider, set.pngCompression, enabled) { v -> change { it.copy(pngCompression = v) } }
        ExportFormat.TIFF -> {
            val comps = ExportChoices.tiffCompressionLabels()
            ListControl(stringResource(R.string.x1_compression), comps[set.tiffCompression.coerceIn(0, 2)], enabled) {
                open(ExportList(AppText.or(R.string.x1_compression, "compression"), comps, set.tiffCompression) { i -> change { it.copy(tiffCompression = i) } })
            }
            if (set.tiffCompression != 0) IntSlider(stringResource(R.string.x1_compression_level), tiffLevelSlider, set.tiffCompressionLevel, enabled) { v ->
                change { it.copy(tiffCompressionLevel = v) }
            }
            if (set.floatChoice) PixelType(set.tiffFloat, enabled, open) { f -> change { it.copy(tiffFloat = f) } }
            ToggleControl(stringResource(R.string.x1_grayscale), set.tiffGrayscale, enabled) { change { it.copy(tiffGrayscale = !it.tiffGrayscale) } }
        }
        // avif.c: compression type (lossy by default) and quality for lossy
        ExportFormat.AVIF -> {
            val comps = listOf(AppText.or(R.string.x1_lossless, "lossless"), AppText.or(R.string.x1_lossy, "lossy"))
            ListControl(stringResource(R.string.x1_compression), comps[if (set.avifLossless) 0 else 1], enabled) {
                open(ExportList(AppText.or(R.string.x1_compression, "compression"), comps, if (set.avifLossless) 0 else 1) { i -> change { it.copy(avifLossless = i == 0) } })
            }
            if (!set.avifLossless) QualitySlider(set.quality, enabled) { q -> change { it.withQuality(q) } }
        }
        // jxl.c: pixel type (16 bit), quality (100 is lossless), encoding effort
        ExportFormat.JXL -> {
            if (set.floatChoice) PixelType(set.jxlFloat, enabled, open) { f -> change { it.copy(jxlFloat = f) } }
            QualitySlider(set.quality, enabled) { q -> change { it.withQuality(q) } }
            IntSlider(stringResource(R.string.x1_effort), jxlEffortSlider, set.jxlEffort, enabled) { v -> change { it.copy(jxlEffort = v) } }
        }
        // exr.cc: compression, PIZ by default
        ExportFormat.EXR -> {
            val comps = ExportChoices.exrCompressionLabels()
            ListControl(stringResource(R.string.x1_compression), comps[set.exrCompression.coerceIn(0, 9)], enabled) {
                open(ExportList(AppText.or(R.string.x1_compression, "compression"), comps, set.exrCompression) { i -> change { it.copy(exrCompression = i) } })
            }
        }
        // j2k.c: quality (the DCP presets are for cinema servers, left out)
        ExportFormat.J2K -> QualitySlider(set.quality, enabled) { q -> change { it.withQuality(q) } }
        ExportFormat.WEBP -> {
            val comps = listOf(AppText.or(R.string.x1_lossy, "lossy"), AppText.or(R.string.x1_lossless, "lossless"))
            ListControl(stringResource(R.string.x1_compression), comps[if (set.webpLossless) 1 else 0], enabled) {
                open(ExportList(AppText.or(R.string.x1_compression, "compression"), comps, if (set.webpLossless) 1 else 0) { i -> change { it.copy(webpLossless = i == 1) } })
            }
            if (!set.webpLossless) QualitySlider(set.quality, enabled) { q -> change { it.withQuality(q) } }
            val hints = ExportChoices.webpHintLabels()
            ListControl(stringResource(R.string.x1_image_hint), hints[set.webpHint.coerceIn(0, 3)], enabled) {
                open(ExportList(AppText.or(R.string.x1_image_hint, "image hint"), hints, set.webpHint) { i -> change { it.copy(webpHint = i) } })
            }
        }
    }
}

/** one number field of a sheet: its label and text */
@Composable
private fun NumberField(label: String, text: String, decimals: Boolean, onChange: (String) -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.hair), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        DtText(label, DtTheme.type.label, c.text, Modifier.weight(1f))
        Box(Modifier.weight(1f).height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3)
            .semantics { contentDescription = label }, contentAlignment = Alignment.CenterStart) {
            androidx.compose.foundation.text.BasicTextField(
                value = text, onValueChange = { v -> onChange(v.filter { it.isDigit() || (decimals && (it == '.' || it == ',')) }) }, singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(c.textBright),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = if (decimals) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * X1: desktop's "set size" fields for [mode]: width × height in pixels (0 = no limit), the scale in percent, or the print
 * size in cm / inch with its dpi; the pixels it makes are shown as desktop does next to the print size.
 */
@Composable
private fun BoxScope.SizeSheet(set: ExportSettings, mode: ExportSizeMode, maxW: androidx.compose.ui.unit.Dp?,
                               onSet: (ExportSettings) -> Unit, onClose: () -> Unit) {
    val c = DtTheme.colors
    fun num(v: Double) = if (v == 0.0) "0" else if (v == Math.floor(v)) v.toLong().toString() else v.toString()
    val samePrint = set.sizeMode == mode
    var a by remember { mutableStateOf(when (mode) {
        ExportSizeMode.PIXELS -> set.width.toString(); ExportSizeMode.PERCENT -> set.percent.toString()
        else -> if (samePrint) num(set.printWidth) else "0" }) }
    var b by remember { mutableStateOf(when (mode) {
        ExportSizeMode.PIXELS -> set.height.toString(); else -> if (samePrint) num(set.printHeight) else "0" }) }
    var dpi by remember { mutableStateOf(set.dpi.toString()) }
    fun d(t: String) = t.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val result = when (mode) {
        ExportSizeMode.PIXELS -> set.copy(sizeMode = mode, width = a.toIntOrNull()?.coerceAtLeast(0) ?: 0, height = b.toIntOrNull()?.coerceAtLeast(0) ?: 0)
        ExportSizeMode.PERCENT -> set.copy(sizeMode = mode, percent = (a.toIntOrNull() ?: 100).coerceIn(ExportSettings.PERCENT_MIN, ExportSettings.PERCENT_MAX))
        else -> set.copy(sizeMode = mode, printWidth = d(a), printHeight = d(b), dpi = (dpi.toIntOrNull() ?: ExportSettings.DPI_DEFAULT).coerceIn(1, 9600))
    }
    Sheet(sizeModeLabel(mode).trimEnd('…'), onClose, maxW) {
        when (mode) {
            ExportSizeMode.PIXELS -> {
                NumberField(Dt10n.tr("width"), a, false) { a = it }
                NumberField(Dt10n.tr("height"), b, false) { b = it }
                DtText(stringResource(R.string.x1_no_limit_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 2)
            }
            ExportSizeMode.PERCENT -> {
                NumberField(stringResource(R.string.x1_scale_percent), a, false) { a = it }
                DtText(stringResource(R.string.x1_scale_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 3)
            }
            else -> {
                val unit = if (mode == ExportSizeMode.CM) "cm" else "in"
                NumberField("${Dt10n.tr("width")} ($unit)", a, true) { a = it }
                NumberField("${Dt10n.tr("height")} ($unit)", b, true) { b = it }
                NumberField(stringResource(R.string.x1_dpi), dpi, false) { dpi = it }
                val (pw, ph) = result.maxPixels
                DtText(stringResource(R.string.x1_print_pixels, pw, ph), DtTheme.type.small, c.textMuted,
                    Modifier.padding(vertical = DtTheme.space.s1).semantics { contentDescription = "print size in pixels" }, maxLines = 2)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.x1_cancel), onClose, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.p10h_done), { onSet(result); onClose() }, Modifier.weight(1f), compact = true, selected = true)
        }
    }
}

/** X1: the style applied at export: "none" or one of the styles, in the styles' folding tree (NameTree, as the styles sheets) */
@Composable
private fun BoxScope.StyleSheet(controller: DarkroomController, chosen: String?, maxW: androidx.compose.ui.unit.Dp?,
                                onChoose: (String?) -> Unit, onClose: () -> Unit) {
    val sp = controller.stylesPresets
    val st by sp.state.collectAsState()
    LaunchedEffect(Unit) { sp.loadStyles() }
    var open by remember { mutableStateOf(chosen?.split('|')?.dropLast(1)?.runningReduce { x, y -> "$x|$y" }?.toSet() ?: emptySet()) }
    Sheet(AppText.or(R.string.x1_style, "style"), onClose, maxW) {
        SheetItem(AppText.or(R.string.x1_none, "none"), enabled = true, selected = chosen == null) { onChoose(null); onClose() }
        val names = st.styles?.map { it.name }
        if (names == null) ControlNote(AppText.or(R.string.x1_styles_loading, "reading the styles…"))
        else if (names.isEmpty()) ControlNote(stringResource(R.string.lt_no_styles))
        else for (r in NameTree.rows(names, open)) {
            val indent = "   ".repeat(r.depth)
            when (r) {
                is TreeRow.Group -> SheetItem("$indent${r.label} (${r.count})", enabled = true, icon = if (r.open) null else app.dtandroid.ui.icons.DtIcon.Folder) {
                    open = if (r.open) open - r.path else open + r.path
                }
                is TreeRow.Leaf -> SheetItem("$indent${r.label}", enabled = true, selected = r.name == chosen) { onChoose(r.name); onClose() }
            }
        }
    }
}

/**
 * X1: desktop's metadata export dialog (libs/export_metadata.c) as toggles; private tags, synonyms and omit hierarchy need
 * tags. 5.8 parity: its "calculated metadata" list below them: a tag and its formula per row (edit the formula in place,
 * remove the row), "add tag…" picks from darktable's tag list (dtb_export_metadata_tags), as desktop's "+" dialog.
 */
@Composable
private fun BoxScope.MetadataSheet(controller: DarkroomController, flags: Int, formulas: List<Pair<String, String>>,
                                   maxW: androidx.compose.ui.unit.Dp?, onSet: (Int) -> Unit,
                                   onFormulas: (List<Pair<String, String>>) -> Unit, onClose: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val c = DtTheme.colors
    Sheet(AppText.or(R.string.x1_metadata, "metadata"), onClose, maxW) {
        for (f in ExportChoices.METADATA) {
            val enabled = !ExportChoices.needsTags(f) || flags and ExportMetadata.TAG != 0
            ToggleControl(ExportChoices.metadataLabel(f), flags and f != 0, enabled) { onSet(flags xor f) }
        }
        DtText(stringResource(R.string.x1_meta_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 4)
        DtText(stringResource(R.string.x58_calculated), DtTheme.type.body, c.textStrong, Modifier.padding(top = DtTheme.space.s1))
        if (formulas.isEmpty()) ControlNote(stringResource(R.string.x58_calculated_none))
        for ((i, row) in formulas.withIndex()) {
            DtText(row.first, DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1), maxLines = 1)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3)
                    .semantics { contentDescription = "formula of ${row.first}" }, contentAlignment = Alignment.CenterStart) {
                    androidx.compose.foundation.text.BasicTextField(
                        value = row.second, singleLine = true,
                        onValueChange = { v -> onFormulas(formulas.toMutableList().also { it[i] = row.first to v }) },
                        textStyle = DtTheme.type.body.copy(color = c.textBright),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(c.textBright),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                DtTextButton(stringResource(R.string.x58_remove), { onFormulas(formulas.filterIndexed { k, _ -> k != i }) }, compact = true)
            }
        }
        DtTextButton(stringResource(R.string.x58_add_tag), { picking = true }, Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), compact = true)
        DtText(stringResource(R.string.x58_calculated_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 6)
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.p10h_reset_name), { onSet(ExportMetadata.DEFAULT); onFormulas(emptyList()) }, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.p10h_done), onClose, Modifier.weight(1f), compact = true, selected = true)
        }
    }
    if (picking) MetadataTagPicker(controller, formulas.map { it.first }.toSet(), maxW, { tag ->
        if (formulas.none { it.first == tag }) onFormulas(formulas + (tag to ""))
    }) { picking = false }
}

/** 5.8 parity: desktop's "add tag" dialog of the calculated metadata (gui/metadata_tags.c): darktable's tags, a search field */
@Composable
private fun BoxScope.MetadataTagPicker(controller: DarkroomController, have: Set<String>, maxW: androidx.compose.ui.unit.Dp?,
                                       onPick: (String) -> Unit, onClose: () -> Unit) {
    val c = DtTheme.colors
    var tags by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching { controller.engineRead { it.exportMetadataTags() } }
            .onSuccess { l -> tags = l.map { it.first } }.onFailure { failed = true }
    }
    Sheet(stringResource(R.string.x58_add_tag), onClose, maxW) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3)
            .semantics { contentDescription = "search tags" }, contentAlignment = Alignment.CenterStart) {
            androidx.compose.foundation.text.BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(c.textBright),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val all = tags
        when {
            failed -> ControlNote(stringResource(R.string.x58_tags_failed))
            all == null -> ControlNote(stringResource(R.string.x58_tags_loading))
            else -> {
                val q = query.trim()
                val shown = all.filter { it !in have && (q.isEmpty() || it.contains(q, ignoreCase = true)) }
                for (t in shown.take(MAX_TAGS_SHOWN)) SheetItem(t, enabled = true) { onPick(t); onClose() }
                if (shown.size > MAX_TAGS_SHOWN) ControlNote(stringResource(R.string.x58_tags_more, shown.size - MAX_TAGS_SHOWN))
            }
        }
    }
}

private const val MAX_TAGS_SHOWN = 60
