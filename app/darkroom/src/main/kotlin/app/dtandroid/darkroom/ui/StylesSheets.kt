// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.schema.Dt10n
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.DtNames
import app.dtandroid.darkroom.ImportAnswer
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.NameTree
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.SpPage
import app.dtandroid.darkroom.StylesPresetsState
import app.dtandroid.darkroom.TreeRow
import app.dtandroid.darkroom.AppText
import app.dtandroid.engine.api.Preset
import app.dtandroid.engine.api.Style
import app.dtandroid.engine.api.StyleMode
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P3b: the presets list of a module (desktop's presets menu, gui/presets.c), the styles list (lighttable's
 * styles module and the darkroom's quick styles button: a tree of `|`-separated names), a style's content, and the
 * import of .dtstyle and .dtpreset files. Phone: sheets over the screen. Tablet (deliverable 5): the lists and a
 * style's content take the right panel beside the photo; questions and forms are sheets.
 */

/** Brief P3b: the host's file picker for .dtstyle and .dtpreset files; null where there is none (tests). */
interface ImportFiles {
    /** Let the user pick files; the host passes them to [app.dtandroid.darkroom.StylesPresets.import]. */
    fun pickImport()
}

/** Tablet: whether the right panel shows the presets or styles instead of the module list. */
fun stylesPanelWanted(s: DarkroomState, sp: StylesPresetsState): Boolean = when (s.overlay) {
    Overlay.Styles -> sp.page == null || sp.page is SpPage.StyleDetail
    is Overlay.Presets -> true
    else -> false
}

/** Tablet: the lists in the right panel, beside the photo. */
@Composable
fun StylesPanel(controller: DarkroomController, s: DarkroomState, files: ImportFiles?, modifier: Modifier = Modifier) {
    val sp by controller.stylesPresets.state.collectAsState()
    val close = { controller.setOverlay(null) }
    Column(modifier.fillMaxSize().background(DtTheme.colors.bg)) {
        when (val o = s.overlay) {
            Overlay.Styles -> {
                val d = sp.page as? SpPage.StyleDetail
                if (d != null) {
                    PanelTitle(DtNames.leaf(d.name), onBack = { controller.stylesPresets.setPage(null) }, onClose = close)
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.page)) {
                        StyleDetail(controller, s, sp, d.name, tablet = true)
                    }
                } else {
                    PanelTitle("styles", onBack = null, onClose = close)
                    Column(Modifier.weight(1f).padding(horizontal = DtTheme.space.page)) {
                        StylesList(controller, s, sp, files, Modifier.weight(1f))
                    }
                }
            }
            is Overlay.Presets -> {
                val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority }
                PanelTitle(stringResource(R.string.sty_presets_title, m?.let { fullName(it) } ?: ""), onBack = null, onClose = close)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = DtTheme.space.page)) {
                    PresetsList(controller, s, sp, o.key, files)
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun PanelTitle(title: String, onBack: (() -> Unit)?, onClose: () -> Unit) {
    // brief P8k: the shared sheet header, on the panel's header band
    SheetHeader(title, onClose, Modifier.background(DtTheme.colors.header)
        .padding(start = if (onBack == null) DtTheme.space.page else DtTheme.space.none, end = DtTheme.space.page),
        onBack = onBack, backDescription = "back to the list")
}

/**
 * The overlays of brief P3b (phone: everything; tablet: what the panel does not show). Brief PUI3a: [stylesInPanel]
 * when the styles list and a style's content are shown in a panel ([StylesPanel]: the tablet, the l1 layout).
 */
@Composable
fun BoxScope.StylesOverlays(controller: DarkroomController, s: DarkroomState, tablet: Boolean, files: ImportFiles?, stylesInPanel: Boolean = tablet) {
    val sp by controller.stylesPresets.state.collectAsState()
    val o = s.overlay
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    val close = { controller.setOverlay(null) }
    val back = { controller.stylesPresets.setPage(null) }
    // the list is read when it opens (styles: once, then from the cache)
    when (o) {
        Overlay.Styles -> LaunchedEffect(Unit) { controller.stylesPresets.loadStyles() }
        is Overlay.Presets -> LaunchedEffect(o.key, s.history) { controller.stylesPresets.loadPresets(o.key) }
        else -> Unit
    }
    // brief X8: with desktop's "ask before deleting a style / preset" off, the delete runs without its question (a failure
    // leaves a note, and the question then shows with it)
    val ask = controller.desktopPrefs.ask
    when (val p = sp.page) {
        is SpPage.StyleDelete -> if (!ask.deleteStyle && sp.note == null) {
            LaunchedEffect(p) { controller.launch { stylesPresets.deleteStyle(p.name) } }; return
        }
        is SpPage.PresetDelete -> if (!ask.deletePreset && sp.note == null) (o as? Overlay.Presets)?.let { pr ->
            LaunchedEffect(p) { controller.launch { stylesPresets.deletePreset(pr.key, p.name) } }; return
        }
        else -> Unit
    }
    when (val p = sp.page) {
        null -> if (!tablet) when (o) {
            Overlay.Styles -> if (!stylesInPanel) Sheet("styles", close, maxW, scroll = false) {
                StylesList(controller, s, sp, files, Modifier.heightIn(max = DtTheme.sizes.sheetMaxHeight))
            }
            is Overlay.Presets -> {
                val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority } ?: return
                Sheet(stringResource(R.string.sty_presets_title2, fullName(m)), close, maxW) { PresetsList(controller, s, sp, o.key, files) }
            }
            else -> Unit
        }
        is SpPage.StyleDetail -> if (!stylesInPanel) Sheet(DtNames.leaf(p.name), back, maxW) { StyleDetail(controller, s, sp, p.name, tablet = false) }
        SpPage.StyleCreate -> StyleCreateSheet(controller, s, sp, back, maxW)
        is SpPage.StyleOverwrite -> Confirm("overwrite style?", "style `${DtNames.display(p.name)}' already exists.\ndo you want to overwrite?", "overwrite", sp.note, back, maxW) {
            controller.launch { stylesPresets.createStyle(p.name, p.description, p.items, overwrite = true, moduleOrder = p.moduleOrder) }
        }
        is SpPage.StyleDelete -> Confirm("remove style?", "do you really want to remove the style `${DtNames.display(p.name)}'?", "remove", sp.note, back, maxW) {
            controller.launch { stylesPresets.deleteStyle(p.name) }
        }
        is SpPage.ImportAsk -> ImportAskSheet(controller, p, maxW)
        is SpPage.ImportResult -> Sheet("import", back, maxW) {
            for (l in p.lines) {
                Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2)) {
                    Column(Modifier.weight(1f)) {
                        DtText(l.file, DtTheme.type.label, DtTheme.colors.textStrong)
                        DtText(l.text, DtTheme.type.small, if (l.imported) DtTheme.colors.text else DtTheme.colors.textMuted, maxLines = 4)
                    }
                }
                Divider()
            }
            SheetItem(stringResource(R.string.common_done), enabled = true, onClick = back)
        }
        SpPage.PresetStore -> (o as? Overlay.Presets)?.let { pr ->
            FormSheet("store new preset", listOf("name" to "", "description" to ""), "store", sp.note, back, maxW) { v ->
                controller.launch { stylesPresets.storePreset(pr.key, v[0], v[1]) }
            }
        }
        is SpPage.PresetOverwrite -> (o as? Overlay.Presets)?.let { pr ->
            Confirm("overwrite preset?", "preset `${DtNames.display(p.name)}' already exists.\ndo you want to overwrite?", "overwrite", sp.note, back, maxW) {
                controller.launch { stylesPresets.storePreset(pr.key, p.name, p.description, overwrite = true) }
            }
        }
        is SpPage.PresetUpdate -> (o as? Overlay.Presets)?.let { pr ->
            Confirm("update preset?", "do you really want to update the preset `${DtNames.display(p.name)}'?", "update", sp.note, back, maxW) {
                controller.launch { stylesPresets.updatePreset(pr.key, p.name) }
            }
        }
        // brief X5: desktop's edit preset dialog
        is SpPage.PresetEdit -> (o as? Overlay.Presets)?.let { pr ->
            val preset = sp.presets.firstOrNull { it.name == p.name && it.usable } ?: sp.presets.firstOrNull { it.name == p.name }
            if (preset != null) PresetEditSheet(preset, sp.note, maxW, back,
                onSave = { newName, changes -> controller.launch { stylesPresets.editPreset(pr.key, p.name, newName, changes) } },
                onExport = { controller.launch { stylesPresets.exportPreset(pr.key.op, p.name) } },
                onDelete = { controller.stylesPresets.setPage(SpPage.PresetDelete(p.name)) })
        }
        is SpPage.StyleEdit -> controller.stylesPresets.style(p.name)?.let { st ->
            StyleEditSheet(st, p.duplicate, sp.note, maxW, { op -> moduleShownName(controller, s, op) },
                onClose = { controller.stylesPresets.setPage(SpPage.StyleDetail(p.name)) }) { changes ->
                controller.launch { stylesPresets.editStyle(p.name, changes) }
            }
        }
        is SpPage.StyleExport -> StyleExportSheet(sp.styles.orEmpty(), p.preselected, sp.note, maxW, back) { names ->
            controller.launch { stylesPresets.exportStyles(names) }
        }
        is SpPage.PresetRename -> (o as? Overlay.Presets)?.let { pr ->
            FormSheet("rename `${DtNames.display(p.name)}'", listOf("name" to p.name), "rename", sp.note, back, maxW) { v ->
                controller.launch { stylesPresets.renamePreset(pr.key, p.name, v[0]) }
            }
        }
        is SpPage.PresetDelete -> (o as? Overlay.Presets)?.let { pr ->
            Confirm("delete preset?", "do you really want to delete the preset `${DtNames.display(p.name)}'?", "delete", sp.note, back, maxW) {
                controller.launch { stylesPresets.deletePreset(pr.key, p.name) }
            }
        }
    }
}

// ----------------------------------------------------------------------- presets

/** "built-in presets: first | last | hidden": desktop's two preferences on the presets list, as one choice. */
@Composable
private fun BuiltinPresetsOrder(controller: DarkroomController) {
    val dp = controller.desktopPrefs
    val now = when { dp.hideBuiltinPresets -> 2; dp.builtinPresetsFirst -> 0; else -> 1 }
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
        DtText(stringResource(R.string.x8_builtin_presets), DtTheme.type.small, DtTheme.colors.textMuted, Modifier.weight(1f), maxLines = 1)
        for ((i, word) in listOf(AppText.t("first"), AppText.t("last"), AppText.t("hidden")).withIndex()) {
            DtTab(word, now == i, {
                controller.updateDesktopPrefs { it.copy(hideBuiltinPresets = i == 2, builtinPresetsFirst = if (i == 2) it.builtinPresetsFirst else i == 0) }
            }, style = DtTheme.type.small)
        }
    }
}

/**
 * Desktop's presets menu of a module (gui/presets.c `dt_gui_presets_popup_menu_show_internal`): built-in presets,
 * then the user's; `|` makes folders; presets whose filter does not match the image are left out (desktop's query);
 * a preset stored for another module version is greyed out; the one equal to the current settings is checked.
 * The tail as desktop: the user's active preset gives "edit this preset…" and "delete this preset", otherwise
 * "store new preset…" and "update preset <last applied>".
 */
@Composable
fun PresetsList(controller: DarkroomController, s: DarkroomState, sp: StylesPresetsState, key: InstanceKey, files: ImportFiles?) {
    val list = if (sp.presetsFor == key) sp.presets.filter { it.fits != false } else emptyList()
    val byName = list.associateBy { it.name }
    val active = list.firstOrNull { it.active == true }
    if (s.readOnly) Note(stringResource(R.string.sty_read_only_presets))
    // brief X8: desktop's "sort built-in presets first" and "hide built-in presets for processing modules"; owner, 20 Dec
    // 2026: chosen here, in the menu they change (first, last or hidden), not in settings
    val dp = controller.desktopPrefs
    if (list.any { it.builtin }) BuiltinPresetsOrder(controller)
    for (builtin in if (dp.builtinPresetsFirst) listOf(true, false) else listOf(false, true)) {
        if (builtin && dp.hideBuiltinPresets) continue
        val names = list.filter { it.builtin == builtin }.map { it.name }
        if (names.isEmpty()) continue
        if (!builtin && dp.builtinPresetsFirst && !dp.hideBuiltinPresets && list.any { it.builtin }) SheetSection(stringResource(R.string.sty_your_presets))
        if (builtin && !dp.builtinPresetsFirst && list.any { !it.builtin }) SheetSection(stringResource(R.string.x8_builtin_presets))
        for (r in NameTree.rows(names, sp.presetsOpen)) when (r) {
            is TreeRow.Group -> FolderRow(r) { controller.stylesPresets.togglePresetOpen(r.path) }
            is TreeRow.Leaf -> {
                val p = byName.getValue(r.name)
                PresetRow(p, r, enabled = p.usable && !s.readOnly,
                    onApply = {
                        controller.launch {
                            if (stylesPresets.applyPreset(key, p.name)) setOverlay(null)
                        }
                    },
                    onEdit = if (p.builtin) null else ({ controller.stylesPresets.setPage(SpPage.PresetEdit(p.name)) }))
            }
        }
    }
    if (sp.presetsFor == key && list.isEmpty()) Note(stringResource(R.string.sty_no_presets))
    // brief X5: the user's presets hidden by "only show this preset for matching images" (desktop reaches them in its
    // preferences' presets tab): listed on request, greyed, to edit their conditions
    val hidden = if (sp.presetsFor == key) sp.presets.filter { it.fits == false && !it.builtin }.distinctBy { it.name } else emptyList()
    if (hidden.isNotEmpty()) {
        var showHidden by remember(key) { mutableStateOf(false) }
        ToggleControl(stringResource(R.string.x5_show_hidden_presets, hidden.size), showHidden, enabled = true) { showHidden = !showHidden }
        if (showHidden) for (p in hidden) PresetRow(p, TreeRow.Leaf(p.name, DtNames.display(p.name), 0), enabled = false, onApply = {},
            onEdit = { controller.stylesPresets.setPage(SpPage.PresetEdit(p.name)) })
    }
    Box(Modifier.fillMaxWidth().height(DtTheme.space.s2))
    if (active != null && !active.builtin) {
        SheetItem(stringResource(R.string.sty_edit_this), enabled = true) { controller.stylesPresets.setPage(SpPage.PresetEdit(active.name)) }
        SheetItem(Dt10n.tr("delete this preset"), enabled = true) { controller.stylesPresets.setPage(SpPage.PresetDelete(active.name)) }
    } else {
        SheetItem(stringResource(R.string.sty_store_new), enabled = true) { controller.stylesPresets.setPage(SpPage.PresetStore) }
        val last = sp.lastPreset[key]?.let { byName[it] }?.takeIf { !it.builtin }
        if (last != null) SheetItem(stringResource(R.string.sty_update_preset, DtNames.display(last.name)), enabled = true) {
            controller.stylesPresets.setPage(SpPage.PresetUpdate(last.name))
        }
    }
    if (files != null) SheetItem(stringResource(R.string.btn_import_styles_and_presets), enabled = true) { files.pickImport() }
    sp.note?.let { Note(it) }
}

@Composable
private fun PresetRow(p: Preset, r: TreeRow.Leaf, enabled: Boolean, onApply: () -> Unit, onEdit: (() -> Unit)?) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(c.header))
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.row)
                .clickable(enabled = enabled, role = Role.Button, onClick = onApply)
                .semantics {
                    contentDescription = "preset ${DtNames.display(p.name)}"
                    stateDescription = when { p.active == true -> "current"; !p.usable -> "for another module version"; else -> "" }
                }
                .padding(start = DtTheme.space.s4 * r.depth + DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(DtTheme.sizes.iconLarge)) {
                // owner, 21 Dec 2026: the current one as in every list: accent and a check
                if (p.active == true) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon)
            }
            Column(Modifier.weight(1f).padding(start = DtTheme.space.s1)) {
                DtText(r.label, DtTheme.type.body, when {
                    !p.usable -> c.textDisabled
                    p.active == true -> c.accent
                    !enabled -> c.textDim
                    else -> c.textStrong
                })
                if (p.description.isNotEmpty()) DtText(p.description, DtTheme.type.small, c.textMuted)
            }
            if (onEdit != null) DtIconButton(DtIcon.Edit, "edit preset ${DtNames.display(p.name)}", c.text, onEdit)
        }
    }
}

// ----------------------------------------------------------------------- styles

/**
 * The styles: favourites and recently used on top (brief P3b deliverable 4), then every style as a tree that folds
 * (`|` = folder, as desktop's styles module and quick styles menu), with a search line over names and descriptions.
 * Lazy, from the cache: 534 shipped styles and the user's open without a wait.
 */
@Composable
fun StylesList(controller: DarkroomController, s: DarkroomState, sp: StylesPresetsState, files: ImportFiles?, listModifier: Modifier,
               /** brief P8b: what a tap on a style does (l1: the preview on the photo); null: its content page */
               onStyle: ((String) -> Unit)? = null,
               /** brief P8b: l1 has the filter in its own header */
               search: Boolean = true) {
    val styles = sp.styles
    if (search) StylesSearch(controller, sp.search)
    Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        DtTextButton(stringResource(R.string.sty_create_from_edit), { controller.stylesPresets.setPage(SpPage.StyleCreate) }, Modifier.weight(1f),
            enabled = s.info != null, compact = true)
        if (files != null) DtTextButton(stringResource(R.string.sty_import), { files.pickImport() }, compact = true)
        // brief X5: desktop's "export..." of the styles module
        DtTextButton(stringResource(R.string.x5_export_dots), { controller.stylesPresets.setPage(SpPage.StyleExport()) }, compact = true,
            enabled = !styles.isNullOrEmpty())
    }
    sp.note?.let { Note(it) }
    if (styles == null) { Note(if (sp.loading) stringResource(R.string.sty_reading) else stringResource(R.string.sty_no_styles)); return }
    val q = sp.search.trim().lowercase()
    val byName = remember(styles) { styles.associateBy { it.name } }
    val rows = remember(styles, sp.open, q) {
        val names = if (q.isEmpty()) styles.map { it.name }
        else styles.filter { DtNames.display(it.name).lowercase().contains(q) || it.description.lowercase().contains(q) }.map { it.name }
        NameTree.rows(names, sp.open, allOpen = q.isNotEmpty())
    }
    val fav = sp.prefs.favorites.filter { it in byName }
    val recent = sp.prefs.recent.filter { it in byName && it !in fav }
    val open = onStyle ?: { name: String -> controller.stylesPresets.setPage(SpPage.StyleDetail(name)) }
    LazyColumn(listModifier.fillMaxWidth().semantics { contentDescription = "styles" }) {
        if (q.isEmpty() && fav.isNotEmpty()) {
            item(key = "h-fav") { SheetSection("favorites") }
            items(fav, key = { "f-$it" }) { n -> StyleRow(byName.getValue(n), DtNames.display(n), 0, true, open) { controller.stylesPresets.toggleFavorite(n) } }
        }
        if (q.isEmpty() && recent.isNotEmpty()) {
            item(key = "h-recent") { SheetSection(stringResource(R.string.sty_recent)) }
            items(recent, key = { "r-$it" }) { n -> StyleRow(byName.getValue(n), DtNames.display(n), 0, false, open) { controller.stylesPresets.toggleFavorite(n) } }
        }
        if (q.isEmpty() && (fav.isNotEmpty() || recent.isNotEmpty())) item(key = "h-all") { SheetSection(stringResource(R.string.sty_all_styles, styles.size)) }
        items(rows, key = { r -> when (r) { is TreeRow.Group -> "g-${r.path}"; is TreeRow.Leaf -> "l-${r.name}" } }) { r ->
            when (r) {
                is TreeRow.Group -> FolderRow(r) { controller.stylesPresets.toggleOpen(r.path) }
                is TreeRow.Leaf -> StyleRow(byName.getValue(r.name), r.label, r.depth, r.name in sp.prefs.favorites, open) {
                    controller.stylesPresets.toggleFavorite(r.name)
                }
            }
        }
        if (rows.isEmpty()) item(key = "none") { Note(if (q.isEmpty()) stringResource(R.string.sty_no_styles) else "no style matches") }
    }
}

@Composable
internal fun StylesSearch(controller: DarkroomController, text: String) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.touch).background(c.sliderTrack).padding(start = DtTheme.space.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtIconImage(DtIcon.Search, null, c.textMuted, DtTheme.sizes.icon)
        Box(Modifier.weight(1f).padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) DtText(Dt10n.tr("filter style names"), DtTheme.type.label, c.textMuted)
            BasicTextField(
                value = text,
                onValueChange = { controller.stylesPresets.setSearch(it) },
                singleLine = true,
                textStyle = DtTheme.type.label.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "filter style names" },
            )
        }
        if (text.isNotEmpty()) DtIconButton(DtIcon.Close, "clear text", c.text, onClick = { controller.stylesPresets.setSearch("") })
    }
}

@Composable
private fun FolderRow(r: TreeRow.Group, onToggle: () -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(c.header))
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = "folder ${r.label}"; stateDescription = if (r.open) "expanded" else "collapsed" }
                .padding(start = DtTheme.space.s4 * r.depth + DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(DtTheme.sizes.iconLarge)) {
                DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.rotate(if (r.open) NO_TURN else QUARTER_TURN))
            }
            DtText(r.label, DtTheme.type.body, c.text, Modifier.weight(1f).padding(start = DtTheme.space.s1))
            DtText("${r.count}", DtTheme.type.small, c.textMuted, Modifier.padding(end = DtTheme.space.s3))
        }
    }
}

@Composable
private fun StyleRow(st: Style, label: String, depth: Int, favorite: Boolean, onOpen: (String) -> Unit, onStar: () -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(c.header))
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Button) { onOpen(st.name) }
                    .semantics { contentDescription = "style ${DtNames.display(st.name)}" }
                    .padding(start = DtTheme.space.s4 * depth + DtTheme.space.hair + DtTheme.sizes.iconLarge + DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    DtText(label, DtTheme.type.body, if (st.usable) c.textStrong else c.textDisabled)
                    if (st.description.isNotEmpty()) DtText(st.description, DtTheme.type.small, c.textMuted)
                }
            }
            DtIconButton(if (favorite) DtIcon.FavoriteOn else DtIcon.Favorite,
                (if (favorite) "remove from favorites " else "add to favorites ") + DtNames.display(st.name),
                if (favorite) c.textBright else c.textMuted, onStar)
        }
    }
}

/** What a style holds (its modules, by display name), and "apply" in desktop's two modes. */
@Composable
fun StyleDetail(controller: DarkroomController, s: DarkroomState, sp: StylesPresetsState, name: String, tablet: Boolean) {
    val c = DtTheme.colors
    val st = sp.styles?.firstOrNull { it.name == name }
    if (st == null) { Note(stringResource(R.string.sty_no_longer)); return }
    val names = s.modules.associate { it.op to it.name }
    DtText(DtNames.display(st.name), DtTheme.type.label, c.textMuted, Modifier.padding(top = DtTheme.space.s2), maxLines = 3)
    if (st.description.isNotEmpty()) DtText(st.description, DtTheme.type.body, c.text, Modifier.padding(top = DtTheme.space.s2), maxLines = 6)
    SheetSection(stringResource(R.string.sty_modules_n, st.items.size))
    for (it in st.items.sortedBy { i -> i.num }) {
        val module = controller.schema.modules[it.op]?.name ?: names[it.op] ?: it.op
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                DtText(instanceLabel(it.instanceName).let { l -> if (l.isEmpty()) module else "$module $l" }, DtTheme.type.body,
                    if (it.problem == null) c.textStrong else c.textDisabled)
                it.problem?.let { p -> DtText(controller.stylesPresets.problemText(it.op, it.moduleVersion, p), DtTheme.type.small, c.textMuted, maxLines = 2) }
            }
            if (!it.enabled) DtText("off", DtTheme.type.small, c.textMuted)
        }
    }
    if (st.hasModuleOrder) DtText(stringResource(R.string.sty_includes_order), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1))
    // brief X5: desktop's style preview (on hover there): the open photo with the style, made only while this page shows it
    if (s.info != null && !s.readOnly) {
        val ps by controller.l1Styles.state.collectAsState()
        val show = sp.prefs.preview
        if (show) LaunchedEffect(name, s.history, s.modules, s.info) { controller.l1Styles.request(listOf(name)) }
        val thumb = ps.thumbs[controller.l1Styles.key(s, name)]
        StylePreviewBox(thumb?.let { remember(it) { it.toImageBitmap() } }, show, busy = show && thumb == null, note = null) {
            controller.stylesPresets.setPreview(!show)
        }
    }
    SheetSection("mode")
    val mode = sp.prefs.mode
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for ((m, label) in listOf(StyleMode.APPEND to "append", StyleMode.OVERWRITE to "overwrite")) {
            DtTextButton(label, { controller.stylesPresets.setMode(m) }, Modifier.weight(1f).semantics { stateDescription = if (m == mode) "selected" else "" },
                selected = m == mode)
        }
    }
    DtText(if (mode == StyleMode.APPEND) stringResource(R.string.sty_append_note)
        else stringResource(R.string.sty_replace_note), DtTheme.type.small, c.textMuted, Modifier.padding(vertical = DtTheme.space.s1), maxLines = 2)
    when {
        s.readOnly -> Note(stringResource(R.string.sty_read_only_styles))
        !st.usable -> Note(stringResource(R.string.sty_cannot_apply))
    }
    DtTextButton(stringResource(R.string.btn_apply), {
        controller.launch {
            // phone: the sheet closes so the photo is seen; tablet: the list stays beside the photo
            if (stylesPresets.applyStyle(name, mode) && !tablet) setOverlay(null)
        }
    }, Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), enabled = st.usable && !s.readOnly && s.info != null)
    sp.note?.let { Note(it) }
    val fav = name in sp.prefs.favorites
    SheetItem(if (fav) stringResource(R.string.sty_remove_fav) else stringResource(R.string.sty_add_fav), enabled = true) { controller.stylesPresets.toggleFavorite(name) }
    // brief X5: desktop's edit dialog (with its "create duplicate" box), duplicate and export of this style
    SheetItem(stringResource(R.string.x5_edit_dots), enabled = st.usable) { controller.stylesPresets.setPage(SpPage.StyleEdit(name)) }
    SheetItem(stringResource(R.string.x5_duplicate_dots), enabled = st.usable) { controller.stylesPresets.setPage(SpPage.StyleEdit(name, duplicate = true)) }
    SheetItem(stringResource(R.string.x5_export_dots), enabled = true) { controller.launch { stylesPresets.exportStyles(listOf(name)) } }
    if (!DtNames.shipped(name)) SheetItem(stringResource(R.string.common_remove), enabled = true) { controller.stylesPresets.setPage(SpPage.StyleDelete(name)) }
    else Note(stringResource(R.string.sty_shipped))
}

/** "create style from this edit…": name, description, which history items (desktop's styles dialog). */
@Composable
private fun BoxScope.StyleCreateSheet(controller: DarkroomController, s: DarkroomState, sp: StylesPresetsState, onClose: () -> Unit, maxW: androidx.compose.ui.unit.Dp?) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    val items = s.history.items.take(s.history.end).filter { !it.unknown }
    var chosen by remember { mutableStateOf(items.map { it.num }.toSet()) }
    // desktop's dialog lists "module order (v5.0 / custom …)" as its first row, ticked
    var withOrder by remember { mutableStateOf(true) }
    var orderName by remember { mutableStateOf("") }
    LaunchedEffect(s.info) { orderName = runCatching { controller.engineRead { it.historyCopyItems().moduleOrder } }.getOrDefault("") }
    val names = s.modules.associate { (it.op to it.priority) to it.name }
    Sheet(Dt10n.tr("create new style"), onClose, maxW) {
        Field(name, "name", { name = it })
        Field(desc, "description", { desc = it })
        if (items.isEmpty()) Note(Dt10n.tr("can't create style out of unaltered image"))
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(Dt10n.tr("select all"), { chosen = items.map { it.num }.toSet() }, Modifier.weight(1f), compact = true)
            DtTextButton(Dt10n.tr("select none"), { chosen = emptySet() }, Modifier.weight(1f), compact = true)
        }
        if (items.isNotEmpty()) {
            val label = if (orderName.isEmpty()) Dt10n.tr("module order") else stringResource(R.string.cp_module_order, orderName)
            ToggleControl(label, withOrder, enabled = true) { withOrder = !withOrder }
        }
        for (it in items.reversed()) {
            val base = names[it.op to it.priority] ?: it.name
            val label = "${it.num + 1}  " + instanceLabel(it.instanceName).let { l -> if (l.isEmpty()) base else "$base $l" } + (if (it.enabled) "" else " (off)")
            ToggleControl(label, it.num in chosen, enabled = true) { chosen = if (it.num in chosen) chosen - it.num else chosen + it.num }
        }
        sp.note?.let { Note(it) }
        SheetItem(stringResource(R.string.common_save), enabled = items.isNotEmpty() && chosen.isNotEmpty()) {
            val all = chosen.size == items.size
            controller.launch { stylesPresets.createStyle(name, desc, if (all) null else chosen.sorted(), moduleOrder = withOrder) }
        }
    }
}

@Composable
private fun BoxScope.ImportAskSheet(controller: DarkroomController, p: SpPage.ImportAsk, maxW: androidx.compose.ui.unit.Dp?) {
    var forAll by remember(p.q) { mutableStateOf(false) }
    val q = p.q
    val what = if (q.style) stringResource(R.string.sty_word_style) else stringResource(R.string.sty_word_preset)
    Sheet(stringResource(R.string.sty_overwrite_q, what), { controller.stylesPresets.answer(ImportAnswer.CANCEL, true) }, maxW) {
        DtText(stringResource(R.string.sty_exists, what, DtNames.display(q.name), what), DtTheme.type.body, DtTheme.colors.text,
            Modifier.padding(vertical = DtTheme.space.s2), maxLines = 6)
        DtText(q.file, DtTheme.type.small, DtTheme.colors.textMuted)
        if (q.more > 0) ToggleControl(stringResource(R.string.sty_apply_all, what, q.more), forAll, enabled = true) { forAll = !forAll }
        SheetItem(stringResource(R.string.common_overwrite), enabled = true) { controller.stylesPresets.answer(ImportAnswer.OVERWRITE, forAll) }
        SheetItem(stringResource(R.string.common_skip), enabled = true) { controller.stylesPresets.answer(ImportAnswer.SKIP, forAll) }
        SheetItem(stringResource(R.string.common_cancel), enabled = true) { controller.stylesPresets.answer(ImportAnswer.CANCEL, true) }
    }
}

// ----------------------------------------------------------------------- small parts

/** A module's shown name for a style item (the schema's, else the open photo's, else the operation). */
internal fun moduleShownName(controller: DarkroomController, s: DarkroomState, op: String): String =
    controller.schema.modules[op]?.name ?: s.modules.firstOrNull { it.op == op }?.name ?: op

@Composable
private fun Note(text: String) = DtNote(text, maxLines = 6) // brief P8k: the shared help note

@Composable
private fun Field(value: String, hint: String, onChange: (String) -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2)) {
        DtText(hint, DtTheme.type.small, c.textMuted, Modifier.padding(bottom = DtTheme.space.hair))
        Box(
            Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
    }
}

/** A sheet with text fields ([fields]: label to initial value) and one action. */
@Composable
private fun BoxScope.FormSheet(title: String, fields: List<Pair<String, String>>, action: String, note: String?, onClose: () -> Unit,
                               maxW: androidx.compose.ui.unit.Dp?, onAction: (List<String>) -> Unit) {
    var values by remember(title) { mutableStateOf(fields.map { it.second }) }
    Sheet(title, onClose, maxW) {
        for ((i, f) in fields.withIndex()) Field(values[i], f.first, { v -> values = values.toMutableList().also { it[i] = v } })
        note?.let { Note(it) }
        SheetItem(action, enabled = true) { onAction(values) }
    }
}

/** desktop's yes/no dialogs (dt_gui_show_yes_no_dialog): a question, the action, "cancel". */
@Composable
private fun BoxScope.Confirm(title: String, text: String, action: String, note: String?, onClose: () -> Unit, maxW: androidx.compose.ui.unit.Dp?, onYes: () -> Unit) {
    Sheet(title, onClose, maxW) {
        DtText(text, DtTheme.type.body, DtTheme.colors.text, Modifier.padding(vertical = DtTheme.space.s2), maxLines = 6)
        note?.let { Note(it) }
        SheetItem(action, enabled = true, onClick = onYes)
        SheetItem(stringResource(R.string.common_cancel), enabled = true, onClick = onClose)
    }
}

private const val NO_TURN = 0f
private const val QUARTER_TURN = -90f
