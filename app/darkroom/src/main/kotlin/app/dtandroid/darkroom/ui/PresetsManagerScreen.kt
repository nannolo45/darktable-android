// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.DtNames
import app.dtandroid.darkroom.PresetsManager
import app.dtandroid.darkroom.R
import app.dtandroid.engine.api.PresetChanges
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme

/** What the presets page does; the app gives the file pickers and the engine work (PresetsManager). */
class PresetsManagerActions(
    val onBack: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onExportAll: () -> Unit = {},
    val onEdit: (PresetsManager.Entry?) -> Unit = {},
    val onSave: (PresetsManager.Entry, String, PresetChanges) -> Unit = { _, _, _ -> },
    val onExport: (PresetsManager.Entry) -> Unit = {},
    val onAskDelete: (PresetsManager.Entry?) -> Unit = {},
    val onDelete: (PresetsManager.Entry) -> Unit = {},
)

/**
 * Brief X8b: desktop's preferences › presets tab on a page of its own: a search line, import… and export…, then every
 * module's presets under the module's name. Each row has the preset's name (built-in ones marked) and desktop's columns
 * (model, maker, lens, ISO, exposure, aperture, focal length, auto) as one line; a tap on a user preset opens the edit
 * preset sheet (X5), whose delete asks first.
 */
@Composable
fun PresetsManagerScreen(st: PresetsManager.State, a: PresetsManagerActions, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    Box(modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize()) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "Back", c.text, a.onBack, iconSize = DtTheme.sizes.iconLarge)
                DtTopBarTitle(stringResource(R.string.x8b_presets_title), null)
            }
            Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                Box(Modifier.weight(1f).background(c.sliderTrack).padding(DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) DtText(stringResource(R.string.x8b_presets_search), DtTheme.type.label, c.textMuted)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = DtTheme.type.label.copy(color = c.textBright),
                        cursorBrush = SolidColor(c.textBright), modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search presets" })
                }
                DtTextButton(stringResource(R.string.x8b_import), a.onImport, compact = true)
                DtTextButton(stringResource(R.string.x8b_export), a.onExportAll, compact = true, enabled = st.entries.any { !it.preset.builtin })
            }
            st.note?.let { DtText(it, DtTheme.type.small, c.textMuted, Modifier.padding(horizontal = DtTheme.space.page).semantics { contentDescription = "presets note" }, maxLines = 6) }
            val shown = PresetsManager.filter(st.entries, query)
            when {
                st.loading && st.entries.isEmpty() -> DtText(stringResource(R.string.x8b_presets_reading), DtTheme.type.label, c.textMuted, Modifier.padding(DtTheme.space.page))
                shown.isEmpty() -> DtText(stringResource(R.string.x8b_presets_none), DtTheme.type.label, c.textMuted, Modifier.padding(DtTheme.space.page))
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    val byModule = shown.groupBy { it.op }
                    for ((_, list) in byModule) {
                        item(key = "m/" + list.first().op) {
                            DtText(Dt10n.module(list.first().module), DtTheme.type.label, c.textStrong,
                                Modifier.fillMaxWidth().background(c.header).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1))
                        }
                        items(list, key = { "p/" + it.key }) { e -> PresetRow(e, a) }
                    }
                }
            }
        }
        st.editing?.let { e ->
            PresetEditSheet(e.preset, st.note, DtTheme.sizes.formMaxWidth, { a.onEdit(null) },
                onSave = { name, changes -> a.onSave(e, name, changes) }, onExport = { a.onExport(e) }, onDelete = { a.onAskDelete(e) })
        }
        st.deleting?.let { e ->
            Sheet(stringResource(R.string.x8b_delete_q, DtNames.display(e.preset.name)), { a.onAskDelete(null) }, DtTheme.sizes.formMaxWidth) {
                SheetItem(stringResource(R.string.x8b_delete), enabled = true) { a.onDelete(e) }
                SheetItem(stringResource(R.string.x8b_cancel), enabled = true) { a.onAskDelete(null) }
            }
        }
    }
}

@Composable
private fun PresetRow(e: PresetsManager.Entry, a: PresetsManagerActions) {
    val c = DtTheme.colors
    val p = e.preset
    val cols = PresetsManager.columns(p)
    val heads = listOf(R.string.x8b_col_model, R.string.x8b_col_maker, R.string.x8b_col_lens, R.string.x8b_col_iso, R.string.x8b_col_exposure,
        R.string.x8b_col_aperture, R.string.x8b_col_focal).map { stringResource(it) }
    val line = cols.zip(heads).filter { it.first.isNotEmpty() }.joinToString(" · ") { "${it.second} ${it.first}" }
    val auto = if (p.autoapply) stringResource(R.string.x8b_col_auto) else null
    val name = DtNames.display(p.name)
    Column(Modifier.fillMaxWidth().clickable(enabled = !p.builtin, role = Role.Button) { a.onEdit(e) }
        .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "preset ${e.op} ${p.name}" }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtText(name, DtTheme.type.body, if (p.usable) c.textStrong else c.textDisabled, Modifier.weight(1f, fill = false), middle = true)
            if (p.builtin) DtText(stringResource(R.string.x8b_builtin), DtTheme.type.small, c.textMuted)
        }
        val sub = listOfNotNull(line.takeIf { it.isNotEmpty() }, auto).joinToString(" · ")
        if (sub.isNotEmpty()) DtText(sub, DtTheme.type.small, c.textMuted, maxLines = 2)
    }
}
