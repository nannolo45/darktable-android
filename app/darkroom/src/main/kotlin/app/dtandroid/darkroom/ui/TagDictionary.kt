// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.library.DictTag
import app.dtandroid.library.TagDictionary
import app.dtandroid.library.TagNode
import app.dtandroid.library.TagProps
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief X4: what the tag dictionary page shows. [tags]: the whole dictionary ([TagDictionary.build]; darktable's own tags
 * only while [showDarktable]); [targets]: the photos the page acts on (the lighttable's selection or tapped photo, the
 * darkroom's photo); [attached]: how many of them carry each tag. The toggles are desktop's tagging module toggles: tree /
 * list, sort by name / count, darktable tags, hide path (list view: the last step only).
 */
data class TagDictionaryUi(
    /** brief X8: desktop's "ask before deleting a tag" */
    val askDelete: Boolean = true,
    val tags: List<DictTag> = emptyList(),
    val targets: Int = 0,
    val attached: Map<String, Int> = emptyMap(),
    val tree: Boolean = false,
    val byCount: Boolean = false,
    val showDarktable: Boolean = false,
    val hidePath: Boolean = false,
    val message: String? = null,
    val busy: Boolean = false,
) {
    /** the user's tag names (renames and new names are checked against them) */
    val names: List<String> get() = tags.filter { !it.darktable }.map { it.path }
}

/**
 * Brief X4: the page's actions. [onToggle]: attach the tag to every target, or detach it when all of them carry it
 * (desktop's attach / detach). [photosWith]: the library's photos that a delete would change.
 */
class TagDictionaryActions(
    val onClose: () -> Unit = {},
    val onTree: (Boolean) -> Unit = {},
    val onByCount: (Boolean) -> Unit = {},
    val onShowDarktable: (Boolean) -> Unit = {},
    val onHidePath: (Boolean) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onCreate: (name: String, attach: Boolean) -> Unit = { _, _ -> },
    val onRename: (old: String, new: String) -> Unit = { _, _ -> },
    val onDelete: (path: String, withSub: Boolean) -> Unit = { _, _ -> },
    val onProps: (path: String, props: TagProps) -> Unit = { _, _ -> },
    val onImport: () -> Unit = {},
    val onExport: () -> Unit = {},
    val photosWith: (path: String, withSub: Boolean) -> Int = { _, _ -> 0 },
)

private sealed interface TagSheet {
    data class Menu(val path: String) : TagSheet
    data class Rename(val path: String) : TagSheet
    data class NewTag(val under: String?) : TagSheet
    data class Synonyms(val path: String) : TagSheet
    data class Delete(val path: String, val withSub: Boolean) : TagSheet
}

/** the state of a tag on the acted-on photos: all carry it, some do, none does */
private fun attachState(ui: TagDictionaryUi, path: String): ChoiceState {
    val n = ui.attached[path] ?: 0
    return when {
        n == 0 || ui.targets == 0 -> ChoiceState.OFF
        n >= ui.targets -> ChoiceState.ON
        else -> ChoiceState.MIXED
    }
}

/** a problem of [TagDictionary] in the user's words */
@Composable
private fun problemText(p: TagDictionary.Problem): String = when (p) {
    TagDictionary.Problem.EMPTY -> stringResource(R.string.x4_problem_empty)
    TagDictionary.Problem.DARKTABLE -> stringResource(R.string.x4_problem_darktable)
    TagDictionary.Problem.EXISTS -> stringResource(R.string.x4_problem_exists)
    TagDictionary.Problem.SAME -> stringResource(R.string.x4_problem_same)
}

/**
 * Brief X4: desktop's tag dictionary (the tagging module's lower list, src/libs/tagging.c) as a full-screen page: a search
 * line over the names and synonyms, desktop's toggles, the dictionary as a list or a tree with photo counts and a mark for
 * the tags the acted-on photos carry. Tap: attach / detach; long press: the tag's sheet (desktop's right-click menu and
 * "edit…" dialog): attach / detach, create sub-tag, rename path, category, private, synonyms, delete tag, delete node,
 * set as a tag. Import and export of tag files at the bottom.
 */
@Composable
fun TagDictionaryPage(ui: TagDictionaryUi, a: TagDictionaryActions, modifier: Modifier = Modifier) {
    ProvideAppText()
    val c = DtTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    var sheet by remember { mutableStateOf<TagSheet?>(null) }
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    val close = { sheet = null }
    val shown = remember(ui.tags, ui.showDarktable, query, ui.byCount) {
        val all = if (ui.showDarktable) ui.tags else ui.tags.filter { !it.darktable }
        val f = TagDictionary.filter(all, query)
        if (ui.byCount) TagDictionary.sortByCount(f) else TagDictionary.sortByName(f)
    }
    val q = query.trim()
    val newName = TagDictionary.clean(q)?.takeIf { n -> ui.tags.none { it.path == n } }
    Box(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing).semantics { contentDescription = "tag dictionary" }) {
        Column(Modifier.fillMaxSize()) {
            // header: back, title, the photos acted on
            Row(Modifier.fillMaxWidth().height(DtTheme.sizes.lighttableHeader).padding(end = DtTheme.space.page),
                verticalAlignment = Alignment.CenterVertically) {
                DtIconButton(DtIcon.Back, "back", c.text, a.onClose)
                DtText(stringResource(R.string.x4_dictionary), DtTheme.type.title, c.textStrong, Modifier.weight(1f))
                if (ui.targets > 0) DtText(photos(ui.targets), DtTheme.type.small, c.textMuted, Modifier.semantics { contentDescription = "acting on" })
            }
            // search line (desktop's entry: filters the dictionary; a new name can be created from it)
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1).height(DtTheme.sizes.touch)
                .clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.sliderTrack).padding(start = DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically) {
                DtIconImage(DtIcon.Search, null, c.textMuted, DtTheme.sizes.icon)
                Box(Modifier.weight(1f).padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) DtText(stringResource(R.string.x4_search), DtTheme.type.label, c.textMuted)
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = DtTheme.type.label.copy(color = c.textBright), cursorBrush = SolidColor(c.textBright),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        // desktop: Enter in the entry creates the tag and attaches it
                        keyboardActions = KeyboardActions(onDone = { newName?.let { a.onCreate(it, ui.targets > 0); query = "" } }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search tags" },
                    )
                }
                if (query.isNotEmpty()) DtIconButton(DtIcon.Close, "clear search", c.text, { query = "" })
            }
            // desktop's toggles
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                DtChoice(stringResource(if (ui.tree) R.string.x4_tree else R.string.x4_list), ChoiceState.OFF, { a.onTree(!ui.tree) },
                    Modifier.weight(1f), description = if (ui.tree) "view tree" else "view list")
                DtChoice(stringResource(if (ui.byCount) R.string.x4_sort_count else R.string.x4_sort_name), ChoiceState.OFF, { a.onByCount(!ui.byCount) },
                    Modifier.weight(1f), description = if (ui.byCount) "sort by count" else "sort by name")
                DtChoice(stringResource(R.string.x4_dt_tags), if (ui.showDarktable) ChoiceState.ON else ChoiceState.OFF, { a.onShowDarktable(!ui.showDarktable) },
                    Modifier.weight(1f), description = "darktable tags")
                DtChoice(stringResource(R.string.x4_hide_path), if (ui.hidePath) ChoiceState.ON else ChoiceState.OFF, { a.onHidePath(!ui.hidePath) },
                    Modifier.weight(1f), enabled = !ui.tree, description = "hide path")
            }
            DtText(stringResource(if (ui.targets > 0) R.string.x4_hint_targets else R.string.x4_hint_none, photos(ui.targets)),
                DtTheme.type.small, c.textMuted, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 2)
            (ui.message)?.let {
                DtText(it, DtTheme.type.small, c.text, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair)
                    .semantics { contentDescription = "tag message" }, maxLines = 3)
            }
            Divider()
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (newName != null) item(key = "+new") {
                    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(role = Role.Button) { a.onCreate(newName, ui.targets > 0); query = "" }
                        .padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                        DtIconImage(DtIcon.Add, null, c.accent, DtTheme.sizes.icon)
                        DtText(stringResource(if (ui.targets > 0) R.string.x4_create_attach else R.string.x4_create, newName), DtTheme.type.label, c.textStrong,
                            Modifier.weight(1f), middle = true)
                    }
                }
                if (shown.isEmpty()) item(key = "+none") {
                    DtNote(stringResource(if (ui.tags.isEmpty()) R.string.x4_no_tags else R.string.x4_no_match), Modifier.padding(horizontal = DtTheme.space.page))
                }
                if (!ui.tree) items(shown, key = { "l:" + it.path }) { t ->
                    TagRow(ui, t.path, if (ui.hidePath) t.leaf else t.path, t, depth = 0, hasChildren = false, open = false, count = t.count,
                        onChevron = null, onTap = { if (!t.darktable) tapTag(ui, a, t.path) { sheet = it } }, onLong = { if (!t.darktable) sheet = TagSheet.Menu(t.path) })
                } else {
                    val roots = TagDictionary.tree(shown, ui.byCount)
                    val openAll = q.isNotEmpty()
                    val rows = ArrayList<Pair<TagNode, Int>>()
                    fun walk(ns: List<TagNode>, d: Int) {
                        for (n in ns) { rows += n to d; if (n.children.isNotEmpty() && (openAll || n.path in expanded)) walk(n.children, d + 1) }
                    }
                    walk(roots, 0)
                    items(rows, key = { "t:" + it.first.path }) { (n, d) ->
                        val dt = TagDictionary.isDarktable(n.path)
                        val isOpen = openAll || n.path in expanded
                        fun flip() { expanded = if (n.path in expanded) expanded - n.path else expanded + n.path }
                        TagRow(ui, n.path, n.name, n.tag, depth = d, hasChildren = n.children.isNotEmpty(), open = isOpen, count = n.total,
                            onChevron = if (n.children.isNotEmpty()) ({ flip() }) else null,
                            onTap = {
                                when {
                                    n.tag != null && !dt -> tapTag(ui, a, n.path) { sheet = it }
                                    n.children.isNotEmpty() -> flip()
                                }
                            },
                            onLong = { if (!dt) sheet = TagSheet.Menu(n.path) })
                    }
                }
            }
            Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                DtTextButton(stringResource(R.string.x4_new), { sheet = TagSheet.NewTag(null) }, Modifier.weight(1f), compact = true, enabled = !ui.busy)
                DtTextButton(stringResource(R.string.x4_import), a.onImport, Modifier.weight(1f), compact = true, enabled = !ui.busy)
                DtTextButton(stringResource(R.string.x4_export), a.onExport, Modifier.weight(1f), compact = true, enabled = !ui.busy && ui.names.isNotEmpty())
            }
        }
        sheet?.let { TagSheets(it, ui, a, open = { s -> sheet = s }, close = close) }
    }
}

/** a tap on a tag: attach / detach when photos are acted on, else its sheet */
private fun tapTag(ui: TagDictionaryUi, a: TagDictionaryActions, path: String, open: (TagSheet) -> Unit) {
    if (ui.targets > 0 && !ui.busy) a.onToggle(path) else open(TagSheet.Menu(path))
}

/** one row of the list or tree: the attach mark, the name (a path step in italics), its marks, the photo count */
@Composable
private fun TagRow(ui: TagDictionaryUi, path: String, label: String, tag: DictTag?, depth: Int, hasChildren: Boolean, open: Boolean, count: Int,
                   onChevron: (() -> Unit)?, onTap: () -> Unit, onLong: () -> Unit) {
    val c = DtTheme.colors
    val state = attachState(ui, path)
    val dt = TagDictionary.isDarktable(path)
    Row(Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.row)
        .combinedClickable(role = Role.Button, onLongClickLabel = "tag options", onLongClick = onLong, onClick = onTap)
        .semantics(mergeDescendants = true) {
            contentDescription = "tag $path"
            stateDescription = when (state) { ChoiceState.ON -> "attached"; ChoiceState.MIXED -> "attached to some"; ChoiceState.OFF -> "not attached" }
        }
        .padding(start = DtTheme.space.page + DtTheme.space.s4 * depth, end = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        Box(Modifier.size(DtTheme.sizes.icon), contentAlignment = Alignment.Center) {
            when (state) {
                ChoiceState.ON -> DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon)
                ChoiceState.MIXED -> DtIconImage(DtIcon.Remove, null, c.accent, DtTheme.sizes.icon)
                ChoiceState.OFF -> {}
            }
        }
        if (onChevron != null) Box(Modifier.size(DtTheme.sizes.button).clickable(role = Role.Button, onClick = onChevron)
            .semantics { contentDescription = (if (open) "fold " else "unfold ") + path }, contentAlignment = Alignment.Center) {
            DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, if (open) Modifier else Modifier.rotate(-90f))
        } else if (ui.tree) Spacer(Modifier.width(DtTheme.sizes.button))
        val style = if (tag == null) DtTheme.type.label.copy(fontStyle = FontStyle.Italic) else DtTheme.type.label
        DtText(label, style, if (dt) c.textMuted else if (tag == null) c.text else c.textStrong, Modifier.weight(1f), middle = true)
        tag?.props?.let { p ->
            if (p.category) Mark(stringResource(R.string.x4_category))
            if (p.private) Mark(stringResource(R.string.x4_private))
            if (p.synonyms.isNotEmpty()) Mark("= " + p.synonymText)
        }
        if (count > 0 || tag != null || hasChildren) DtText("($count)", DtTheme.type.small, c.textMuted)
    }
}

@Composable
private fun Mark(text: String) {
    val c = DtTheme.colors
    DtText(text, DtTheme.type.small, c.textMuted, Modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).background(c.raised)
        .padding(horizontal = DtTheme.space.s1).semantics { contentDescription = "mark $text" })
}

@Composable
private fun BoxScope.TagSheets(s: TagSheet, ui: TagDictionaryUi, a: TagDictionaryActions, open: (TagSheet) -> Unit, close: () -> Unit) {
    val maxW = DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel
    when (s) {
        is TagSheet.Menu -> {
            val tag = ui.tags.firstOrNull { it.path == s.path && !it.darktable }
            val subTags = ui.names.count { it.startsWith(s.path + "|") }
            Sheet(s.path, close, maxW) {
                if (tag != null && ui.targets > 0) {
                    val all = attachState(ui, s.path) == ChoiceState.ON
                    SheetItem(stringResource(if (all) R.string.x4_detach_n else R.string.x4_attach_n, photos(ui.targets)), !ui.busy) { a.onToggle(s.path); close() }
                }
                if (tag == null) SheetItem(stringResource(R.string.x4_set_as_tag), !ui.busy) { a.onCreate(s.path, false); close() }
                SheetItem(stringResource(R.string.x4_create_sub), !ui.busy) { open(TagSheet.NewTag(s.path)) }
                SheetItem(stringResource(R.string.x4_rename), !ui.busy) { open(TagSheet.Rename(s.path)) }
                if (tag != null) {
                    // desktop's "edit…" dialog: private, category, synonyms
                    Column(Modifier.fillMaxWidth()) {
                        ToggleControl(stringResource(R.string.x4_category), tag.props.category, !ui.busy) { a.onProps(s.path, tag.props.copy(category = !tag.props.category)) }
                        ToggleControl(stringResource(R.string.x4_private), tag.props.private, !ui.busy) { a.onProps(s.path, tag.props.copy(private = !tag.props.private)) }
                    }
                    DtNote(stringResource(R.string.x4_props_note), maxLines = 4)
                    SheetItem(stringResource(R.string.x4_synonyms) + if (tag.props.synonyms.isEmpty()) "" else ": " + tag.props.synonymText, !ui.busy) {
                        open(TagSheet.Synonyms(s.path))
                    }
                    SheetItem(stringResource(R.string.x4_delete), !ui.busy, destructive = true) { if (ui.askDelete) open(TagSheet.Delete(s.path, withSub = false)) else { a.onDelete(s.path, false); close() } }
                }
                if (subTags > 0) SheetItem(stringResource(R.string.x4_delete_node), !ui.busy, destructive = true) { if (ui.askDelete) open(TagSheet.Delete(s.path, withSub = true)) else { a.onDelete(s.path, true); close() } }
            }
        }
        is TagSheet.Rename -> {
            val problems = mapOf(
                TagDictionary.Problem.EMPTY to problemText(TagDictionary.Problem.EMPTY), TagDictionary.Problem.DARKTABLE to problemText(TagDictionary.Problem.DARKTABLE),
                TagDictionary.Problem.EXISTS to problemText(TagDictionary.Problem.EXISTS), TagDictionary.Problem.SAME to problemText(TagDictionary.Problem.SAME))
            val n = a.photosWith(s.path, true)
            TextEntrySheet(stringResource(R.string.x4_rename_title, s.path), "a|b|c", s.path, number = false, onClose = close,
                extra = { DtNote(stringResource(R.string.x4_rename_note, photos(n)), maxLines = 4) }) { text ->
                val p = TagDictionary.renameProblem(ui.names, s.path, text)
                if (p != null) problems[p] else { a.onRename(s.path, TagDictionary.clean(text)!!); close(); null }
            }
        }
        is TagSheet.NewTag -> {
            val empty = problemText(TagDictionary.Problem.EMPTY)
            val dt = problemText(TagDictionary.Problem.DARKTABLE)
            TextEntrySheet(if (s.under == null) stringResource(R.string.x4_new_title) else stringResource(R.string.x4_new_sub_title, s.under), "a|b|c",
                s.under?.let { "$it|" } ?: "", number = false, onClose = close,
                extra = if (ui.targets > 0) ({ DtNote(stringResource(R.string.x4_new_note, photos(ui.targets)), maxLines = 3) }) else null) { text ->
                when (TagDictionary.newProblem(text)) {
                    TagDictionary.Problem.EMPTY -> empty
                    TagDictionary.Problem.DARKTABLE -> dt
                    else -> { a.onCreate(TagDictionary.clean(text)!!, ui.targets > 0); close(); null }
                }
            }
        }
        is TagSheet.Synonyms -> {
            val tag = ui.tags.firstOrNull { it.path == s.path } ?: return
            TextEntrySheet(stringResource(R.string.x4_synonyms_title, s.path), stringResource(R.string.x4_synonyms_hint), tag.props.synonymText,
                number = false, onClose = close) { text ->
                a.onProps(s.path, tag.props.copy(synonyms = TagProps.splitSynonyms(text))); close(); null
            }
        }
        is TagSheet.Delete -> {
            val n = a.photosWith(s.path, s.withSub)
            val subTags = ui.names.count { it.startsWith(s.path + "|") }
            Sheet(if (s.withSub) stringResource(R.string.x4_delete_node_q, s.path, subTags) else stringResource(R.string.x4_delete_q, s.path), close, maxW) {
                DtNote(if (n > 0) stringResource(R.string.x4_delete_note, photos(n)) else stringResource(R.string.x4_delete_note_none), maxLines = 4)
                SheetItem(stringResource(R.string.x4_delete_button), !ui.busy, destructive = true) { a.onDelete(s.path, s.withSub); close() }
                SheetItem(stringResource(R.string.x4_cancel), true) { close() }
            }
        }
    }
}
