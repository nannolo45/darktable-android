// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.simple.SimpleLayoutEditor
import app.dtandroid.darkroom.simple.SimpleLayoutEditor.Dialog
import app.dtandroid.darkroom.simple.SimpleLayoutEditor.NameAction
import app.dtandroid.darkroom.simple.SimpleLayouts
import app.dtandroid.darkroom.simple.SimpleSliders
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * "manage simplified layouts" (owner, 13 Dec 2026), built as "manage module layouts" ([LayoutEditorScreen]): the
 * layout chooser and its buttons (remove, duplicate, rename, new, import, export), then the groups, each with its
 * icon, name, up, down and remove, and its sliders with up, down and remove, and "add slider to the group".
 */
@Composable
fun SimpleLayoutEditorScreen(controller: DarkroomController, files: LayoutFiles?, modifier: Modifier = Modifier) {
    val ed = controller.simpleLayouts
    val s by ed.state.collectAsState()
    val c = DtTheme.colors
    val sp = DtTheme.space
    val ro = s.readOnly
    Box(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            DtTopBar {
                DtIconButton(DtIcon.Back, "close manage simplified layouts", c.text, { controller.closeSimpleLayoutEditor() }, iconSize = DtTheme.sizes.iconLarge)
                DtTopBarTitle(AppText.t("manage simplified layouts"))
            }
            Divider()
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = DtTheme.sizes.formMaxWidth).fillMaxWidth().padding(horizontal = sp.page, vertical = sp.s2)) {
                    LayHeading("preset")
                    ListControl("layout", layoutLabel(s.name), enabled = true) { ed.ask(Dialog.ChooseLayout) }
                    Row(Modifier.fillMaxWidth().padding(vertical = sp.s1), horizontalArrangement = Arrangement.spacedBy(sp.s2)) {
                        DtTextButton(stringResource(R.string.common_remove), { ed.ask(Dialog.ConfirmDelete) }, Modifier.weight(1f), enabled = !ro)
                        DtTextButton(stringResource(R.string.common_duplicate), { ed.ask(Dialog.LayoutName(NameAction.DUPLICATE, ed.defaultName(NameAction.DUPLICATE))) }, Modifier.weight(1f))
                        DtTextButton(stringResource(R.string.common_rename), { ed.ask(Dialog.LayoutName(NameAction.RENAME, ed.defaultName(NameAction.RENAME))) }, Modifier.weight(1f), enabled = !ro)
                        DtTextButton(stringResource(R.string.btn_new), { ed.ask(Dialog.LayoutName(NameAction.NEW, ed.defaultName(NameAction.NEW))) }, Modifier.weight(1f))
                    }
                    if (files != null) Row(Modifier.fillMaxWidth().padding(vertical = sp.s1), horizontalArrangement = Arrangement.spacedBy(sp.s2)) {
                        DtTextButton(stringResource(R.string.lay_import), { files.pickImport() }, Modifier.weight(1f))
                        DtTextButton(stringResource(R.string.lay_export), { val (n, b) = ed.export(); files.export(n, b) }, Modifier.weight(1f), enabled = !ro)
                    }
                    if (ro) LayNote(AppText.t("the built-in layout cannot be changed: duplicate it to make your own"))
                    LayNote(AppText.t("a layout only arranges the sliders: edits, presets and styles stay the same in every layout"))
                    s.message?.let { LayNote(it) }

                    LayHeadingWithButton(AppText.t("slider groups"), if (ro) null else (AppText.t("add group") to { ed.addGroup() }))
                    s.layout.groups.forEachIndexed { i, g ->
                        Column(Modifier.fillMaxWidth().padding(top = sp.s2).background(c.panel)) {
                            Row(Modifier.fillMaxWidth().background(c.header), verticalAlignment = Alignment.CenterVertically) {
                                DtIconButton(DtIcon.byKey(g.icon) ?: DtIcon.GroupBasic, "group icon: ${g.icon}", c.textStrong, { ed.ask(Dialog.GroupIcon(i)) }, enabled = !ro, keepTint = true)
                                Box(
                                    Modifier.weight(1f).height(DtTheme.sizes.touch)
                                        .clickable(enabled = !ro, role = Role.Button) { ed.ask(Dialog.GroupName(i)) }
                                        .semantics { contentDescription = "group name ${g.name}" },
                                    contentAlignment = Alignment.CenterStart,
                                ) { DtText(AppText.t(g.name), DtTheme.type.body, c.textStrong) }
                                if (!ro) {
                                    DtIconButton(DtIcon.MoveUp, "move group up", c.text, { ed.moveGroup(i, up = true) }, enabled = i > 0)
                                    DtIconButton(DtIcon.MoveDown, "move group down", c.text, { ed.moveGroup(i, up = false) }, enabled = i < s.layout.groups.lastIndex)
                                    DtIconButton(DtIcon.Remove, "remove group", c.text, { ed.removeGroup(i) }, enabled = s.layout.groups.size > 1)
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = sp.s2)) {
                                g.sliders.forEachIndexed { j, key ->
                                    val sl = SimpleSliders.all.firstOrNull { it.key == key }
                                    SliderEntry(
                                        label = sl?.let { AppText.t(it.label) + " · " + AppText.t(it.group.label) } ?: key,
                                        note = if (sl == null) AppText.t("not a slider of this version") else null,
                                        editable = !ro, first = j == 0, last = j == g.sliders.lastIndex,
                                        onUp = { ed.moveSlider(i, key, up = true) }, onDown = { ed.moveSlider(i, key, up = false) },
                                        onRemove = { ed.removeSlider(i, key) },
                                    )
                                }
                                if (!ro) Box(
                                    Modifier.fillMaxWidth().height(DtTheme.sizes.touch).clickable(role = Role.Button) { ed.ask(Dialog.AddSlider(i)) },
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        DtIconImage(DtIcon.Add, null, c.text, DtTheme.sizes.icon)
                                        DtText(AppText.t("add slider to the group"), DtTheme.type.label, c.text, Modifier.padding(start = sp.s2))
                                    }
                                }
                            }
                        }
                    }
                    if (!ro) Row(Modifier.fillMaxWidth().padding(top = sp.s4), horizontalArrangement = Arrangement.End) {
                        DtTextButton(stringResource(R.string.btn_reset), { ed.reset() }, enabled = s.changed)
                    }
                    Spacer(Modifier.height(DtTheme.space.s5))
                }
            }
        }
        SimpleEditorDialogs(controller, ed, s)
    }
}

/** The built-in layout's name in lists ("simplified: default"), a user layout's as typed. */
private fun layoutLabel(name: String) = if (name == SimpleLayouts.BUILTIN_NAME) AppText.t("simplified: default") else name

@Composable
private fun SliderEntry(label: String, note: String?, editable: Boolean, first: Boolean, last: Boolean,
                        onUp: () -> Unit, onDown: () -> Unit, onRemove: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.touch), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = DtTheme.space.s1)) {
            DtText(label, DtTheme.type.label, if (note == null) c.text else c.textDisabled, maxLines = 2)
            if (note != null) DtText(note, DtTheme.type.small, c.textDisabled, maxLines = 2)
        }
        if (editable) {
            DtIconButton(DtIcon.MoveUp, "move slider up: $label", c.text, onUp, enabled = !first)
            DtIconButton(DtIcon.MoveDown, "move slider down: $label", c.text, onDown, enabled = !last)
            DtIconButton(DtIcon.Remove, "remove this slider: $label", c.text, onRemove)
        }
    }
}

@Composable
private fun BoxScope.SimpleEditorDialogs(controller: DarkroomController, ed: SimpleLayoutEditor, s: SimpleLayoutEditor.State) {
    val d = s.dialog ?: return
    val close = { ed.ask(null) }
    val maxW = DtTheme.sizes.formMaxWidth
    when (d) {
        Dialog.ChooseLayout -> Sheet("preset", close, maxW) {
            for (l in s.layouts) SheetItem(layoutLabel(l.name), enabled = true, selected = l.name == s.name) { ed.select(l.name) }
        }
        Dialog.ConfirmDelete -> Sheet(stringResource(R.string.lay_delete_q), close, maxW) {
            DtText(stringResource(R.string.lay_delete_really, s.name), DtTheme.type.body, DtTheme.colors.text,
                Modifier.padding(vertical = DtTheme.space.s2), maxLines = 3)
            SheetItem(stringResource(R.string.common_delete), enabled = true) { ed.delete() }
            SheetItem(stringResource(R.string.common_cancel), enabled = true, onClick = close)
        }
        is Dialog.LayoutName -> TextEntrySheet(
            when (d.action) { NameAction.NEW -> stringResource(R.string.lay_new); NameAction.DUPLICATE -> stringResource(R.string.lay_duplicate); NameAction.RENAME -> stringResource(R.string.lay_rename) },
            stringResource(R.string.lay_new_name), d.initial, number = false, onClose = close,
        ) { text -> ed.applyName(d.action, text) }
        is Dialog.GroupName -> TextEntrySheet(AppText.t("group name"), AppText.t("group name"), s.layout.groups.getOrNull(d.index)?.name ?: "", number = false, onClose = close) { text ->
            ed.renameGroup(d.index, text) ?: run { ed.ask(null); null }
        }
        is Dialog.GroupIcon -> Sheet(AppText.t("group icon"), close, maxW) {
            for (icon in SimpleLayouts.icons) {
                val sel = s.layout.groups.getOrNull(d.index)?.icon == icon
                Row(
                    Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(role = Role.Button) { ed.setGroupIcon(d.index, icon); ed.ask(null) }
                        .semantics { contentDescription = "icon $icon" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DtIconImage(DtIcon.byKey(icon) ?: DtIcon.GroupBasic, null, if (sel) DtTheme.colors.textBright else DtTheme.colors.text, DtTheme.sizes.iconLarge)
                }
            }
        }
        is Dialog.AddSlider -> {
            val all = ed.sliderCandidates(d.index).map { LayPickerItem(it.key, AppText.t(it.label) + " · " + AppText.t(it.group.label), false) }
            LayPickerSheet(AppText.t("add slider to the group"), close, recommended = emptyList(), all = all) { ed.addSlider(d.index, it); ed.ask(null) }
        }
    }
}
