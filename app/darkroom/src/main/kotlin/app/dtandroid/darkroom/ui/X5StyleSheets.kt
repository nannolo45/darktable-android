// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import app.dtandroid.darkroom.DtNames
import app.dtandroid.darkroom.PresetFilterValues
import app.dtandroid.darkroom.R
import app.dtandroid.engine.api.Preset
import app.dtandroid.engine.api.PresetChanges
import app.dtandroid.engine.api.Style
import app.dtandroid.engine.api.StyleChanges
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief X5: the sheets of desktop's style and preset dialogs, shared by the darkroom (StylesSheets.kt) and the lighttable
 * (Lighttable.kt): the style edit dialog (gui/styles_dialog.c: name, description, module order, the items to keep,
 * "create duplicate"), the choice of styles to export, the edit preset dialog (gui/presets.c: name, description, auto-apply,
 * "only show this preset for matching images", the image conditions) and the style preview box.
 */

/** A text field of these sheets ([number]: the number keyboard). */
@Composable
internal fun X5Field(value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = false,
                     placeholder: String = "") {
    val c = DtTheme.colors
    Column(modifier.padding(top = DtTheme.space.s2)) {
        DtText(hint, DtTheme.type.small, c.textMuted, Modifier.padding(bottom = DtTheme.space.hair))
        Box(
            Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) DtText(placeholder, DtTheme.type.body, c.textMuted)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
    }
}

/**
 * Desktop's style edit dialog: name, description, "module order", the style's items (ticked = kept), "create duplicate"
 * (save as a new style, the style itself unchanged). [moduleName] gives a module's shown name.
 */
@Composable
fun BoxScope.StyleEditSheet(style: Style, duplicate: Boolean, note: String?, maxW: Dp?, moduleName: (String) -> String,
                            onClose: () -> Unit, onSave: (StyleChanges) -> Unit) {
    var name by remember(style.name, duplicate) { mutableStateOf(if (duplicate) style.name + COPY_SUFFIX else style.name) }
    var desc by remember(style.name) { mutableStateOf(style.description) }
    var dup by remember(style.name, duplicate) { mutableStateOf(duplicate) }
    var order by remember(style.name) { mutableStateOf(style.hasModuleOrder) }
    val all = style.items.map { it.num }.toSet()
    var kept by remember(style.name) { mutableStateOf(all) }
    val title = if (duplicate) stringResource(R.string.x5_duplicate_style_title, DtNames.display(style.name))
        else stringResource(R.string.x5_edit_style_title, DtNames.display(style.name))
    Sheet(title, onClose, maxW) {
        X5Field(name, stringResource(R.string.x5_name), { name = it }, Modifier.fillMaxWidth())
        X5Field(desc, stringResource(R.string.x5_description), { desc = it }, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.x5_select_all), { kept = all }, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.x5_select_none), { kept = emptySet() }, Modifier.weight(1f), compact = true)
        }
        ToggleControl(stringResource(R.string.x5_module_order), order, enabled = true) { order = !order }
        for (it in style.items.sortedBy { i -> i.num }) {
            val base = moduleName(it.op)
            val label = instanceLabel(it.instanceName).let { l -> if (l.isEmpty()) base else "$base $l" } +
                (if (it.enabled) "" else " " + stringResource(R.string.x5_off_mark))
            ToggleControl(label, it.num in kept, enabled = true) { kept = if (it.num in kept) kept - it.num else kept + it.num }
        }
        ToggleControl(stringResource(R.string.x5_create_duplicate_box), dup, enabled = true) { dup = !dup }
        if (dup) DtNote(stringResource(R.string.x5_duplicate_note), maxLines = 3)
        note?.let { DtNote(it, maxLines = 6) }
        SheetItem(stringResource(R.string.x5_save), enabled = kept.isNotEmpty() && name.isNotBlank()) {
            onSave(StyleChanges(
                name = name.trim(), description = desc,
                items = if (kept == all) null else kept.sorted(),
                moduleOrder = order, duplicate = dup,
            ))
        }
        SheetItem(stringResource(R.string.x5_cancel), enabled = true, onClick = onClose)
    }
}

/** The styles to export, several at once (desktop's multi-selection in the styles module); [preselected] ticked. */
@Composable
fun BoxScope.StyleExportSheet(styles: List<Style>, preselected: Set<String>, note: String?, maxW: Dp?, onClose: () -> Unit,
                              onExport: (List<String>) -> Unit) {
    var chosen by remember(preselected) { mutableStateOf(preselected.filter { p -> styles.any { it.name == p } }.toSet()) }
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = styles.filter { q.isEmpty() || DtNames.display(it.name).lowercase().contains(q) }
    Sheet(stringResource(R.string.x5_export_styles_title), onClose, maxW) {
        X5Field(query, stringResource(R.string.x5_filter_styles), { query = it }, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(stringResource(R.string.x5_select_all), { chosen = chosen + shown.map { it.name } }, Modifier.weight(1f), compact = true)
            DtTextButton(stringResource(R.string.x5_select_none), { chosen = emptySet() }, Modifier.weight(1f), compact = true)
        }
        for (st in shown) ToggleControl(DtNames.display(st.name), st.name in chosen, enabled = true) {
            chosen = if (st.name in chosen) chosen - st.name else chosen + st.name
        }
        DtNote(stringResource(R.string.x5_export_note), maxLines = 3)
        note?.let { DtNote(it, maxLines = 6) }
        SheetItem(stringResource(R.string.x5_export_n, chosen.size), enabled = chosen.isNotEmpty()) { onExport(styles.map { it.name }.filter { it in chosen }) }
    }
}

/**
 * Desktop's edit preset dialog: name, description, "auto apply this preset to matching images", "only show this preset for
 * matching images" and, when either is on, the image conditions (model, maker, lens with `%` as "anything", ISO,
 * exposure, aperture, focal length, format). [onExport] and [onDelete] are the dialog's other buttons.
 */
@Composable
fun BoxScope.PresetEditSheet(p: Preset, note: String?, maxW: Dp?, onClose: () -> Unit, onSave: (String, PresetChanges) -> Unit,
                             onExport: () -> Unit, onDelete: () -> Unit) {
    val m = p.match
    var name by remember(p.name) { mutableStateOf(p.name) }
    var desc by remember(p.name) { mutableStateOf(p.description) }
    var auto by remember(p.name) { mutableStateOf(p.autoapply) }
    var filter by remember(p.name) { mutableStateOf(p.filter) }
    var model by remember(p.name) { mutableStateOf(m.model) }
    var maker by remember(p.name) { mutableStateOf(m.maker) }
    var lens by remember(p.name) { mutableStateOf(m.lens) }
    var isoMin by remember(p.name) { mutableStateOf(PresetFilterValues.number(m.iso.min)) }
    var isoMax by remember(p.name) { mutableStateOf(m.iso.max?.let { PresetFilterValues.number(it) } ?: "") }
    var expMin by remember(p.name) { mutableStateOf(PresetFilterValues.exposureIndex(m.exposure.min)) }
    var expMax by remember(p.name) { mutableStateOf(PresetFilterValues.exposureIndex(m.exposure.max)) }
    var apMin by remember(p.name) { mutableStateOf(PresetFilterValues.apertureIndex(m.aperture.min)) }
    var apMax by remember(p.name) { mutableStateOf(PresetFilterValues.apertureIndex(m.aperture.max)) }
    var flMin by remember(p.name) { mutableStateOf(PresetFilterValues.number(m.focalLength.min)) }
    var flMax by remember(p.name) { mutableStateOf(PresetFilterValues.number(m.focalLength.max ?: PresetFilterValues.MAX_FOCAL_LENGTH)) }
    var format by remember(p.name) { mutableStateOf(PresetFilterValues.formatButtons(m.format)) }
    // a list of choices shown in place of the form (exposure and aperture: desktop's comboboxes)
    var picking by remember(p.name) { mutableStateOf<Int?>(null) }
    val title = stringResource(R.string.x5_edit_preset_title, DtNames.display(p.name))
    val pick = picking
    if (pick != null) {
        val exposure = pick < 2
        val labels = if (exposure) PresetFilterValues.EXPOSURE_LABELS else PresetFilterValues.APERTURE_LABELS
        val current = when (pick) { 0 -> expMin; 1 -> expMax; 2 -> apMin; else -> apMax }
        Sheet(if (exposure) stringResource(R.string.x5_exposure) else stringResource(R.string.x5_aperture), { picking = null }, maxW) {
            for ((i, l) in labels.withIndex()) SheetItem(l, enabled = true, selected = i == current) {
                when (pick) { 0 -> expMin = i; 1 -> expMax = i; 2 -> apMin = i; else -> apMax = i }
                picking = null
            }
        }
        return
    }
    Sheet(title, onClose, maxW) {
        X5Field(name, stringResource(R.string.x5_name), { name = it }, Modifier.fillMaxWidth())
        X5Field(desc, stringResource(R.string.x5_description), { desc = it }, Modifier.fillMaxWidth())
        ToggleControl(stringResource(R.string.x5_auto_apply), auto, enabled = true) { auto = !auto }
        ToggleControl(stringResource(R.string.x5_only_matching), filter, enabled = true) { filter = !filter }
        if (auto || filter) {
            SheetSection(stringResource(R.string.x5_conditions))
            X5Field(model, stringResource(R.string.x5_model), { model = it }, Modifier.fillMaxWidth(), placeholder = "%")
            X5Field(maker, stringResource(R.string.x5_maker), { maker = it }, Modifier.fillMaxWidth(), placeholder = "%")
            X5Field(lens, stringResource(R.string.x5_lens), { lens = it }, Modifier.fillMaxWidth(), placeholder = "%")
            DtNote(stringResource(R.string.x5_pattern_note, "%"), maxLines = 3)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                X5Field(isoMin, stringResource(R.string.x5_iso_min), { isoMin = it }, Modifier.weight(1f), number = true)
                X5Field(isoMax, stringResource(R.string.x5_iso_max), { isoMax = it }, Modifier.weight(1f), number = true, placeholder = "∞")
            }
            RangeChoice(stringResource(R.string.x5_exposure), PresetFilterValues.EXPOSURE_LABELS[expMin], PresetFilterValues.EXPOSURE_LABELS[expMax],
                { picking = 0 }, { picking = 1 })
            RangeChoice(stringResource(R.string.x5_aperture), PresetFilterValues.APERTURE_LABELS[apMin], PresetFilterValues.APERTURE_LABELS[apMax],
                { picking = 2 }, { picking = 3 })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                X5Field(flMin, stringResource(R.string.x5_focal_min), { flMin = it }, Modifier.weight(1f), number = true)
                X5Field(flMax, stringResource(R.string.x5_focal_max), { flMax = it }, Modifier.weight(1f), number = true)
            }
            SheetSection(stringResource(R.string.x5_format))
            val formatLabels = listOf(R.string.x5_format_nonraw, R.string.x5_format_raw, R.string.x5_format_hdr, R.string.x5_format_mono, R.string.x5_format_color)
            for ((i, id) in formatLabels.withIndex()) ToggleControl(stringResource(id), format[i], enabled = true) {
                format = format.toMutableList().also { it[i] = !it[i] }
            }
        }
        note?.let { DtNote(it, maxLines = 6) }
        SheetItem(stringResource(R.string.x5_save), enabled = name.isNotBlank()) {
            onSave(name.trim(), PresetChanges(
                description = desc, autoapply = auto, filter = filter,
                match = PresetFilterValues.match(model, maker, lens, isoMin, isoMax, expMin, expMax, apMin, apMax, flMin, flMax, format),
            ))
        }
        SheetItem(stringResource(R.string.x5_export_preset), enabled = true, onClick = onExport)
        SheetItem(stringResource(R.string.x5_delete_preset), enabled = true, destructive = true, onClick = onDelete)
    }
}

/** A from–to row of the preset conditions: two values that each open their list. */
@Composable
private fun RangeChoice(label: String, from: String, to: String, onFrom: () -> Unit, onTo: () -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2)) {
        DtText(label, DtTheme.type.small, c.textMuted, Modifier.padding(bottom = DtTheme.space.hair))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            for ((v, f, what) in listOf(Triple(from, onFrom, "from"), Triple(to, onTo, "to"))) {
                Box(Modifier.weight(1f).height(DtTheme.sizes.sliderRow).background(c.sliderTrack)
                    .clickable(role = Role.Button, onClick = f).semantics { contentDescription = "$label $what" }
                    .padding(horizontal = DtTheme.space.s3), contentAlignment = Alignment.CenterStart) {
                    DtText(v, DtTheme.type.body, c.textBright)
                }
            }
        }
    }
}

/**
 * The style preview (desktop shows it on hover): the photo rendered with the style, or a placeholder while it is made;
 * [onToggle] is desktop's "hide preview" (off: nothing is rendered).
 */
@Composable
fun StylePreviewBox(image: ImageBitmap?, show: Boolean, busy: Boolean, note: String?, onToggle: () -> Unit) {
    val c = DtTheme.colors
    ToggleControl(stringResource(R.string.x5_show_preview), show, enabled = true, onToggle = onToggle)
    if (!show) return
    Box(Modifier.fillMaxWidth().aspectRatio(PREVIEW_RATIO).background(c.photoBackground)
        .semantics { contentDescription = "style preview"; stateDescription = if (image != null) "ready" else if (busy) "rendering" else "none" },
        contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else DtIconImage(DtIcon.Styles, null, c.textMuted, DtTheme.sizes.icon)
    }
    when {
        note != null -> DtNote(note, maxLines = 3)
        image == null && busy -> DtNote(stringResource(R.string.x5_preview_rendering), maxLines = 2)
    }
}

private const val COPY_SUFFIX = " (copy)"
private const val PREVIEW_RATIO = 1.5f
