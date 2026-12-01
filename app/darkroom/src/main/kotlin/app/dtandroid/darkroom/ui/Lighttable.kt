// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.Filters
import app.dtandroid.library.FolderNode
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.NameTree
import app.dtandroid.darkroom.TreeRow
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/** Brief P8a-2: a row's key in the lighttable (selection, scroll): the photo's file and its version. */
val LibraryImage.key: String get() = "$path#$version"

/** The modules of the lighttable's two panels (darktable's left and right panels, reduced for the phone). */
enum class LeftModule(val label: String) { IMPORT("import"), COLLECTIONS("collections"), RECENT("recently used collections"), INFO("image information") }
enum class RightModule(val label: String) {
    SELECTED("selected image[s]"), RATING("rating & color labels"), HISTORY("history stack"), STYLES("styles"), TAGGING("tagging"), METADATA("metadata editor"),
}

/**
 * Brief P8a-2: what the lighttable shows (direction B: darktable's own panels). [rows] are already the collection,
 * filtered and sorted ([app.dtandroid.library.lighttableRows]); [inCollection] counts the collection before the filters.
 * [values] lists what a collection rule can take per property (value, count), [folders] the folder tree. [info] is the
 * photo of the last tap or the single selected one. [lplWaiting] holds the keys of LightPhotoLibrary photos with changes
 * not synced yet, [lplSynced] those synced (the cell's sync dot).
 */
data class LighttableUi(
    val rows: List<LibraryImage> = emptyList(),
    val inCollection: Int = 0,
    val collection: Collection = Collection(),
    val filters: Filters = Filters(),
    val sort: Sort = Sort(),
    val columns: Int = DEFAULT_COLUMNS,
    val selection: Set<String> = emptySet(),
    val showOverlays: Boolean = true,
    val leftOpen: Boolean = false,
    val rightOpen: Boolean = false,
    val leftModules: Set<LeftModule> = setOf(LeftModule.COLLECTIONS),
    val rightModules: Set<RightModule> = setOf(RightModule.SELECTED, RightModule.RATING),
    val recent: List<RecentCollection> = emptyList(),
    val folders: List<FolderNode> = emptyList(),
    val values: Map<CollectionKind, List<Pair<String, Int>>> = emptyMap(),
    val info: LibraryImage? = null,
    val canDarkroom: Boolean = false,
    val lplWaiting: Set<String> = emptySet(),
    val lplSynced: Set<String> = emptySet(),
    val message: String? = null,
    val busy: String? = null,
    /** tags of the acted-on photos with how many carry each; recent tags first in [tagSuggestions] */
    val attachedTags: List<Pair<String, Int>> = emptyList(),
    val tagSuggestions: List<String> = emptyList(),
    /** metadata editor: field to value, null = mixed values across the selection (`<leave unchanged>`) */
    val metadata: Map<String, String?> = emptyMap(),
    val canPaste: Boolean = false,
    val pasteMode: String = "append",
    /** brief P8a-2: darktable's styles (stored names, `a|b` shown as groups), the mode they are applied in */
    val styles: List<String> = emptyList(),
    val styleMode: String = "append",
    /** a job over several photos is running (its line is [busy]): stop is offered */
    val stoppable: Boolean = false,
    /** brief P8d item 3: the photos as a list (one row each) instead of the grid */
    val listView: Boolean = false,
    /** brief P8d item 1: LightPhotoLibrary's status line and its action (sync now, enter password); null: not set up */
    val lpl: LplLine? = null,
    /** brief P8d item 5: the one-time hint after the first long press ("tap more photos to add them") is still due */
    val selectHint: Boolean = false,
    /**
     * brief P8e item 3: the key of the photo loaded in the darkroom (darktable's "image open in darkroom"): its tile keeps
     * a lighter ground (`color.thumbCellDarkroom`) while it is not selected; null when the darkroom has no photo
     */
    val darkroomKey: String? = null,
    /** brief P8e item 3: just back from the darkroom: [darkroomKey] is scrolled into view (then [LighttableActions.onRevealed]) */
    val revealDarkroom: Boolean = false,
) {
    /** what the right panel acts on: the selection, else the photo of the last tap (darktable's "act on") */
    val actOn: List<LibraryImage> get() = if (selection.isNotEmpty()) rows.filter { it.key in selection } else listOfNotNull(info)

    companion object {
        const val DEFAULT_COLUMNS = 4
        const val MIN_COLUMNS = 1
        const val MAX_COLUMNS = 8
        val METADATA_FIELDS = listOf("title", "description", "creator", "publisher", "rights", "notes")
    }
}

/** Brief P8d item 1: the left panel's LightPhotoLibrary section: one status line and its action. */
data class LplLine(val text: String, val action: HostAction?)

/** What the lighttable's controls do; the app fills them. */
class LighttableActions(
    val onDarkroom: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onOpen: (LibraryImage) -> Unit = {},
    val onTap: (LibraryImage) -> Unit = {},
    val onSelection: (Set<String>) -> Unit = {},
    val onColumns: (Int) -> Unit = {},
    val onLeft: (Boolean) -> Unit = {},
    val onRight: (Boolean) -> Unit = {},
    val onLeftModule: (LeftModule) -> Unit = {},
    val onRightModule: (RightModule) -> Unit = {},
    val onFilters: (Filters) -> Unit = {},
    val onSort: (Sort) -> Unit = {},
    val onCollection: (Collection) -> Unit = {},
    val onRecent: (RecentCollection) -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRescan: () -> Unit = {},
    val onCopyIn: () -> Unit = {},
    /** brief P8d item 3: grid (false) or list (true) */
    val onListView: (Boolean) -> Unit = {},
    /** brief P8d item 1: what the removed photo list did per LightPhotoLibrary photo */
    val onSyncPhotos: (List<LibraryImage>) -> Unit = {},
    val onOpenInLpl: (LibraryImage) -> Unit = {},
    val onRate: (List<LibraryImage>, Int) -> Unit = { _, _ -> },
    val onLabel: (List<LibraryImage>, Int) -> Unit = { _, _ -> },
    val onRemove: (List<LibraryImage>) -> Unit = {},
    val onDelete: (List<LibraryImage>) -> Unit = {},
    val onDuplicate: (List<LibraryImage>) -> Unit = {},
    val onCopyHistory: (LibraryImage) -> Unit = {},
    val onPaste: (List<LibraryImage>) -> Unit = {},
    val onPasteMode: () -> Unit = {},
    val onDiscardHistory: (List<LibraryImage>) -> Unit = {},
    val onCompressHistory: (List<LibraryImage>) -> Unit = {},
    val onSelectiveCopy: (LibraryImage) -> Unit = {},
    val onSelectivePaste: (List<LibraryImage>) -> Unit = {},
    val onApplyStyle: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    val onStyleMode: () -> Unit = {},
    val onCreateStyle: (LibraryImage, String) -> Unit = { _, _ -> },
    val onImportStyles: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onAttachTag: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    val onDetachTag: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    val onMetadata: (List<LibraryImage>, String, String) -> Unit = { _, _, _ -> },
    val onExport: (List<LibraryImage>) -> Unit = {},
    /** brief P8e item 3: the darkroom photo was scrolled into view after the return from the darkroom */
    val onRevealed: () -> Unit = {},
)

private sealed interface LtSheet {
    data object Sort : LtSheet
    data object Filter : LtSheet
    data class RuleKind(val index: Int) : LtSheet
    data class RuleValue(val index: Int) : LtSheet
    data object Confirm : LtSheet
    data object NewTag : LtSheet
    data object NewStyle : LtSheet
    data object Discard : LtSheet
    data class Field(val name: String) : LtSheet
}

/**
 * Brief P8a-2: the lighttable in darktable's own layout (direction B): the header (`[left panel] · lighttable | darkroom ·
 * [settings] · [right panel]`), darktable's top filter bar, the file manager grid and the bottom toolbar, with the left and
 * right panels as drawers on a phone and pinned beside the grid from [DtTheme.sizes.wideLayout] on.
 * [thumbnail] draws a photo's picture into the cell (the app loads it; tests draw nothing).
 */
@Composable
fun LighttableScreen(
    ui: LighttableUi,
    a: LighttableActions,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
    /** brief P8d item 1: a banner under the header (LightPhotoLibrary's shared styles, presets and layouts) */
    banner: (@Composable () -> Unit)? = null,
    thumbnail: @Composable (LibraryImage, Modifier) -> Unit = { _, _ -> },
) {
    val c = DtTheme.colors
    var sheet by remember { mutableStateOf<LtSheet?>(null) }
    var pendingDelete by remember { mutableStateOf<List<LibraryImage>>(emptyList()) }
    val listState = rememberLazyListState()
    // brief P8e item 3: back from the darkroom, its photo is scrolled into view (where it is not already shown whole);
    // one frame first, so a scroll position the app restores is in place
    LaunchedEffect(ui.revealDarkroom, ui.darkroomKey, ui.listView) {
        if (!ui.revealDarkroom) return@LaunchedEffect
        val i = ui.rows.indexOfFirst { it.key == ui.darkroomKey }
        withFrameNanos { }
        if (i >= 0) runCatching {
            if (ui.listView) { if (!listState.wholeVisible(i)) listState.scrollToItem(i) }
            else if (!gridState.wholeVisible(i)) gridState.scrollToItem(i)
        }
        a.onRevealed()
    }
    BoxWithConstraints(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth >= DtTheme.sizes.wideLayout
        Column(Modifier.fillMaxSize()) {
            Header(ui, a, wide)
            Divider()
            banner?.invoke()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (wide) Column(Modifier.width(DtTheme.sizes.drawerWidth).fillMaxHeight().background(c.panel)) {
                    LeftPanel(ui, a) { sheet = it }
                }
                Box(Modifier.weight(1f).fillMaxHeight().then(if (!wide) Modifier.edgeSwipes(a) else Modifier)) {
                    if (ui.listView) PhotoRows(ui, a, listState, thumbnail) else Grid(ui, a, gridState, thumbnail)
                }
                if (wide) Column(Modifier.width(DtTheme.sizes.drawerWidth).fillMaxHeight().background(c.panel)) {
                    RightPanel(ui, a, { sheet = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
                }
            }
            // brief P8d item 5: the first long press explains how to add more photos (once)
            if (ui.selectHint && ui.selection.size == 1) DtText("tap more photos to add them · long press is how a selection starts",
                DtTheme.type.small, c.accent, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)
                    .semantics { contentDescription = "selection hint" }, maxLines = 2)
            ui.busy?.let { b -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Line(b, Modifier.semantics { contentDescription = "lighttable busy" }) }
                if (ui.stoppable) DtTextButton("stop", a.onStop, compact = true)
            } }
            BottomBar(ui, a) { sheet = it }
        }
        if (!wide) {
            if (ui.leftOpen) Drawer(left = true, onClose = { a.onLeft(false) }) { LeftPanel(ui, a) { sheet = it } }
            if (ui.rightOpen) Drawer(left = false, onClose = { a.onRight(false) }) {
                RightPanel(ui, a, { sheet = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
            }
        }
        sheet?.let { s -> Sheets(s, ui, a, pendingDelete) { sheet = null } }
    }
}

// ------------------------------------------------------------------ header, filter bar, bottom bar

@Composable
private fun Header(ui: LighttableUi, a: LighttableActions, wide: Boolean) {
    val c = DtTheme.colors
    val n = ui.selection.size
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.lighttableHeader).padding(horizontal = DtTheme.space.xs),
        verticalAlignment = Alignment.CenterVertically) {
        if (n > 0) {
            // brief P8d item 5: while photos are selected the header says how many and offers select all / none / invert
            DtText("$n selected", DtTheme.type.label, c.textStrong, Modifier.weight(1f).padding(start = DtTheme.space.s)
                .semantics { contentDescription = "selection count $n" })
            Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xxs), verticalAlignment = Alignment.CenterVertically) {
                DtTextButton("select all", { a.onSelection(ui.rows.map { it.key }.toSet()) }, compact = true, enabled = n < ui.rows.size)
                DtTextButton("select none", { a.onSelection(emptySet()) }, compact = true)
                DtTextButton("invert", { a.onSelection(ui.rows.map { it.key }.toSet() - ui.selection) }, compact = true)
            }
        } else {
            if (!wide) DtIconButton(DtIcon.Collections, "left panel", if (ui.leftOpen) c.accent else c.text, { a.onLeft(!ui.leftOpen) })
            // brief P8d item 10: the current view in the accent (the shared tab mark)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                DtTab("lighttable", active = true, onClick = {}, style = DtTheme.type.title)
                DtText("|", DtTheme.type.title, c.textMuted)
                DtTab("darkroom", active = false, onClick = a.onDarkroom, enabled = ui.canDarkroom, style = DtTheme.type.title)
            }
            DtIconButton(DtIcon.Settings, "settings", c.text, a.onSettings)
        }
        if (!wide) DtIconButton(DtIcon.ImageInfo, "right panel", if (ui.rightOpen) c.accent else c.text, { a.onRight(!ui.rightOpen) })
    }
}

/** Brief P8d item 3: the filter pill's words: the rating rule, then the colour labels ("★3+ · red, blue"). */
fun filterWords(f: Filters): String {
    val rating = when (val r = f.rating) {
        RatingFilter.AllExceptRejected -> "all"
        RatingFilter.All -> "all + rejected"
        RatingFilter.RejectedOnly -> "rejected"
        RatingFilter.UnstarredOnly -> "not rated"
        is RatingFilter.AtLeast -> "★${r.stars}+"
    }
    val labels = (0..4).filter { f.labels and (1 shl it) != 0 }.map { LABEL_NAMES[it] }
    if (labels.isEmpty()) return rating
    val l = labels.joinToString(if (f.allLabels) " & " else ", ")
    return if (f.rating == RatingFilter.AllExceptRejected) l else "$rating · $l"
}

/** Brief P8d item 3: the sort pill's words: the first level and its direction, "…" when there are more. */
fun sortWords(s: Sort): String =
    s.levels.first().let { it.key.label + if (it.descending) " ↓" else " ↑" } + if (s.levels.size > 1) " …" else ""

/** Brief P8e item 1: the filter pill's short words for the bottom bar ("✕" is darktable's rejected mark, as on the tiles). */
fun filterShort(f: Filters): String {
    val rating = when (val r = f.rating) {
        RatingFilter.AllExceptRejected -> "all"
        RatingFilter.All -> "all + ✕"
        RatingFilter.RejectedOnly -> "✕ only"
        RatingFilter.UnstarredOnly -> "unrated"
        is RatingFilter.AtLeast -> "★${r.stars}+"
    }
    val labels = (0..4).filter { f.labels and (1 shl it) != 0 }.map { LABEL_NAMES[it] }
    if (labels.isEmpty()) return rating
    val l = labels.joinToString(if (f.allLabels) " & " else ", ")
    return if (f.rating == RatingFilter.AllExceptRejected) l else "$rating · $l"
}

/** Brief P8e item 1: the sort pill's short words: the direction first, so it survives shortening ("↑ capture time"). */
fun sortShort(s: Sort): String =
    s.levels.first().let { (if (it.descending) "↓ " else "↑ ") + it.key.label } + if (s.levels.size > 1) " …" else ""

/**
 * Brief P8e item 1: [text] shortened at a word boundary with "…" until [fits] accepts it, never cut inside a word (the
 * first word alone is the last resort).
 */
fun fitAtWord(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    val words = text.split(' ').filter { it.isNotEmpty() }
    for (n in words.size - 1 downTo 1) {
        // a separator word ("·", "+", "&") is dropped before the "…", and a comma after the last word; "★3+" stays whole
        val kept = words.take(n).dropLastWhile { w -> w.all { it in "·+&," } }
        if (kept.isEmpty()) continue
        val head = kept.joinToString(" ").removeSuffix(",")
        val s = "$head…"
        if (fits(s)) return s
    }
    return words.firstOrNull() ?: text
}

/** Brief P8e item 1: one line of [text] as wide as it may be, shortened at a word ([fitAtWord]). */
@Composable
private fun WordFitText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val max = constraints.maxWidth
        val shown = remember(text, style, max) {
            fitAtWord(text) { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= max }
        }
        DtText(shown, style, color)
    }
}

/**
 * Brief P8e item 1: a pill of the bottom bar: [DtPill]'s look (`size.touch` high, `radius.control`, the accent while a
 * filter is set) with tighter padding, at most `size.barPill` wide, its words shortened at a word.
 */
@Composable
private fun BarPill(text: String, active: Boolean, onClick: () -> Unit, description: String, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    Row(
        modifier.widthIn(max = DtTheme.sizes.barPill).height(DtTheme.sizes.touch).clip(shape).background(c.raised)
            .then(if (active) Modifier.border(DtTheme.sizes.tabIndicator, c.accent, shape) else Modifier)
            .clickable(role = Role.DropdownList, onClick = onClick)
            .semantics { contentDescription = description; if (active) stateDescription = "active" }
            .padding(horizontal = DtTheme.space.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xxs),
    ) {
        WordFitText(text, DtTheme.type.label, if (active) c.accent else c.textStrong, Modifier.weight(1f, fill = false))
        DtIconImage(DtIcon.ChevronDown, null, if (active) c.accent else c.textMuted, DtTheme.sizes.badgeIcon)
    }
}

/**
 * Brief P8e item 1: the lighttable's bottom bar (it replaces P8d's toolbar under the header): the count line, muted, just
 * above it; then, left to right, the grid / list switch, the filter and sort pills, and "− n/row +" for the grid. Same
 * height (`size.bottomTabs`) as the darkroom's bottom tabs, the page inset (`space.panel`) at the sides.
 */
@Composable
private fun BottomBar(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "lighttable bottom bar" }) {
        Divider()
        DtText(
            if (ui.selection.isNotEmpty()) "${ui.selection.size} selected of ${ui.rows.size}"
            else "${ui.rows.size} of ${ui.inCollection} images in the collection",
            DtTheme.type.small, c.textMuted,
            Modifier.fillMaxWidth().padding(start = DtTheme.space.panel, end = DtTheme.space.panel, top = DtTheme.space.xs)
                .semantics { contentDescription = "lighttable count" },
        )
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.bottomTabs).padding(horizontal = DtTheme.space.panel),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s)) {
            // one switch: it shows the view a tap goes to
            if (ui.listView) DtIconButton(DtIcon.ViewGrid, "show as grid", c.text, { a.onListView(false) })
            else DtIconButton(DtIcon.ViewList, "show as list", c.text, { a.onListView(true) })
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s), verticalAlignment = Alignment.CenterVertically) {
                BarPill(filterShort(ui.filters), ui.filters != Filters(), { open(LtSheet.Filter) }, "filter ${filterWords(ui.filters)}",
                    Modifier.weight(1f, fill = false))
                BarPill(sortShort(ui.sort), false, { open(LtSheet.Sort) }, "sort ${ui.sort.describe()}", Modifier.weight(1f, fill = false))
            }
            if (!ui.listView) Row(verticalAlignment = Alignment.CenterVertically) {
                DtTextButton("−", { a.onColumns((ui.columns - 1).coerceAtLeast(LighttableUi.MIN_COLUMNS)) }, compact = true, enabled = ui.columns > LighttableUi.MIN_COLUMNS)
                DtText("${ui.columns}/row", DtTheme.type.small, c.text, Modifier.padding(horizontal = DtTheme.space.xs).semantics { contentDescription = "columns ${ui.columns}" })
                DtTextButton("+", { a.onColumns((ui.columns + 1).coerceAtMost(LighttableUi.MAX_COLUMNS)) }, compact = true, enabled = ui.columns < LighttableUi.MAX_COLUMNS)
            }
        }
    }
}

// ------------------------------------------------------------------ grid

@Composable
private fun Grid(ui: LighttableUi, a: LighttableActions, state: LazyGridState, thumbnail: @Composable (LibraryImage, Modifier) -> Unit) {
    val c = DtTheme.colors
    if (ui.rows.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(DtTheme.space.panel), verticalArrangement = Arrangement.Center) {
            DtText(if (ui.inCollection == 0) "no images in this collection" else "no image passes the filters", DtTheme.type.label, c.textMuted, maxLines = 3)
            ui.message?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 4) }
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Fixed(ui.columns.coerceIn(LighttableUi.MIN_COLUMNS, LighttableUi.MAX_COLUMNS)),
        Modifier.fillMaxSize().pointerInput(ui.columns) {
            // pinch with two fingers: fewer columns when spreading, more when pinching; taken before the grid scrolls
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var scale = 1f
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.none { it.pressed }) break
                    if (ev.changes.count { it.pressed } < 2) continue
                    scale *= ev.calculateZoom()
                    ev.changes.forEach { it.consume() }
                    if (scale > PINCH_STEP) { scale = 1f; a.onColumns((ui.columns - 1).coerceAtLeast(LighttableUi.MIN_COLUMNS)) }
                    else if (scale < 1f / PINCH_STEP) { scale = 1f; a.onColumns((ui.columns + 1).coerceAtMost(LighttableUi.MAX_COLUMNS)) }
                }
            }
        }.semantics { contentDescription = "lighttable grid" },
        state = state,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.sizes.thumbGap),
        verticalArrangement = Arrangement.spacedBy(DtTheme.sizes.thumbGap),
    ) {
        itemsIndexed(ui.rows, key = { _, r -> r.key }) { _, r ->
            Cell(r, ui, a, thumbnail)
        }
    }
}

/** Brief P8e item 3: item [i] is shown whole in the grid (not cut at the top or bottom edge). */
private fun LazyGridState.wholeVisible(i: Int): Boolean = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.let {
    it.offset.y >= layoutInfo.viewportStartOffset && it.offset.y + it.size.height <= layoutInfo.viewportEndOffset
} == true

private fun LazyListState.wholeVisible(i: Int): Boolean = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.let {
    it.offset >= layoutInfo.viewportStartOffset && it.offset + it.size <= layoutInfo.viewportEndOffset
} == true

/** A photo's tap and long press, the same in the grid and the list. */
@Composable
private fun Modifier.photoClicks(r: LibraryImage, ui: LighttableUi, a: LighttableActions): Modifier {
    val selected = r.key in ui.selection
    val selecting = ui.selection.isNotEmpty()
    return combinedClickable(
        onClick = {
            a.onTap(r)
            // darktable's lighttable on a phone: tap opens, long press starts a selection; while selecting a tap toggles
            if (selecting) a.onSelection(if (selected) ui.selection - r.key else ui.selection + r.key) else a.onOpen(r)
        },
        onLongClick = { a.onTap(r); a.onSelection(if (selected) ui.selection - r.key else ui.selection + r.key) },
    ).semantics { contentDescription = "photo ${r.fileName}" + (if (r.version > 0) " version ${r.version}" else "") + if (selected) " selected" else "" }
}

/** Brief P8e item 3: a tile's or row's ground: the selection's, else the darkroom photo's lighter one, else [plain]. */
@Composable
private fun groundOf(r: LibraryImage, ui: LighttableUi, plain: Color): Color = when {
    r.key in ui.selection -> DtTheme.colors.selected
    r.key == ui.darkroomKey -> DtTheme.colors.thumbCellDarkroom
    else -> plain
}

/** Brief P8d item 5: a selected photo's rim (`size.selectRim` in the accent) around the whole tile or row. */
@Composable
private fun Modifier.selectionRim(selected: Boolean): Modifier =
    if (selected) border(DtTheme.sizes.selectRim, DtTheme.colors.accent) else this

/**
 * "edited", "v2" and (brief P8d item 1) the not-synced mark; the dot of a synced LightPhotoLibrary photo. Brief P8e item 4:
 * compact chips on one line (cut at the tile's edge, never wrapped), "not synced" as the sync-off icon.
 */
@Composable
private fun Badges(r: LibraryImage, ui: LighttableUi, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Row(modifier.clipToBounds(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xxs)) {
        if (r.edited) Badge("edited", Modifier.semantics { contentDescription = "edited ${r.fileName}" })
        if (r.version > 0) Badge("v${r.version}")
        if (r.key in ui.lplWaiting) Box(
            Modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.thumbOverlay).padding(horizontal = DtTheme.space.xxs)
                .semantics { contentDescription = "not synced yet ${r.fileName}" },
            contentAlignment = Alignment.Center,
        ) { DtIconImage(DtIcon.SyncOff, null, c.textStrong, DtTheme.sizes.badgeIcon) }
        Box(Modifier.weight(1f))
        if (r.key in ui.lplSynced) Box(Modifier.size(DtTheme.sizes.versionDot).clip(CircleShape).background(c.syncDone)
            .semantics { contentDescription = "synced" })
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    DtText(text, DtTheme.type.tiny, DtTheme.colors.textStrong, modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
        .background(DtTheme.colors.thumbOverlay).padding(horizontal = DtTheme.space.xxs))
}

/**
 * A photo's tile. Brief P8e item 4: three bands: the badge chips on top, the image area, the stars and labels below; the
 * picture is fitted into the image area, centred and letterboxed (it never runs under the stars). Without overlays the
 * image area is the whole tile.
 */
@Composable
private fun Cell(r: LibraryImage, ui: LighttableUi, a: LighttableActions, thumbnail: @Composable (LibraryImage, Modifier) -> Unit) {
    val c = DtTheme.colors
    val selected = r.key in ui.selection
    Column(
        Modifier.fillMaxWidth().aspectRatio(1f).background(groundOf(r, ui, c.thumbCell))
            .photoClicks(r, ui, a).selectionRim(selected).padding(DtTheme.sizes.thumbGap),
    ) {
        if (ui.showOverlays) Badges(r, ui, Modifier.fillMaxWidth().height(DtTheme.sizes.cellOverlay))
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().alpha(if (r.rating < 0) DtTheme.alpha.rejected else 1f)
            .semantics { contentDescription = "image area ${r.fileName}" }, contentAlignment = Alignment.Center) {
            thumbnail(r, Modifier.fillMaxSize())
        }
        if (ui.showOverlays) Row(Modifier.fillMaxWidth().height(DtTheme.sizes.cellOverlay).padding(horizontal = DtTheme.space.xxs),
            verticalAlignment = Alignment.CenterVertically) {
            DtText(stars(r.rating), DtTheme.type.tiny, if (r.rating < 0) c.textStrong else c.star, Modifier.weight(1f)
                .semantics { contentDescription = "rating ${r.rating} of ${r.fileName}" })
            for (n in 0..4) if (r.colorLabels and (1 shl n) != 0)
                Box(Modifier.padding(start = DtTheme.space.xxs).size(DtTheme.sizes.labelDot).clip(CircleShape).background(c.label(n)))
        }
    }
}

/** Brief P8d item 3: the list view: one row per photo with its thumbnail, name, stars, labels and badges. */
@Composable
private fun PhotoRows(ui: LighttableUi, a: LighttableActions, state: LazyListState, thumbnail: @Composable (LibraryImage, Modifier) -> Unit) {
    val c = DtTheme.colors
    if (ui.rows.isEmpty()) { Grid(ui, a, rememberLazyGridState(), thumbnail); return }
    LazyColumn(Modifier.fillMaxSize().semantics { contentDescription = "lighttable list" }, state) {
        items(ui.rows, key = { it.key }) { r ->
            val selected = r.key in ui.selection
            Row(
                Modifier.fillMaxWidth().height(DtTheme.sizes.listRow).background(groundOf(r, ui, c.bg))
                    .photoClicks(r, ui, a).selectionRim(selected).padding(horizontal = DtTheme.space.panel),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.m),
            ) {
                Box(Modifier.size(DtTheme.sizes.listThumb).background(c.thumbCell).alpha(if (r.rating < 0) DtTheme.alpha.rejected else 1f)) {
                    thumbnail(r, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f)) {
                    DtText(r.fileName + if (r.version > 0) " (v${r.version})" else "", DtTheme.type.label, c.textStrong, middle = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
                        DtText(stars(r.rating), DtTheme.type.small, if (r.rating < 0) c.textStrong else c.star,
                            Modifier.semantics { contentDescription = "rating ${r.rating} of ${r.fileName}" })
                        for (n in 0..4) if (r.colorLabels and (1 shl n) != 0)
                            Box(Modifier.size(DtTheme.sizes.labelDot).clip(CircleShape).background(c.label(n)))
                    }
                    Badges(r, ui, Modifier.fillMaxWidth())
                }
            }
            Divider()
        }
    }
}

/** darktable's stars: ✕ for rejected, ★ for each star, ☆ for the rest. */
fun stars(rating: Int): String = if (rating < 0) "✕" else "★".repeat(rating.coerceIn(0, 5)) + "☆".repeat(5 - rating.coerceIn(0, 5))

// ------------------------------------------------------------------ drawers

@Composable
private fun BoxScope.Drawer(left: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val c = DtTheme.colors
    Box(Modifier.matchParentSize().background(c.scrim)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
        .semantics { contentDescription = "close panel" })
    // brief P8d item 4: on a phone a drawer takes most of the width (`ratio.drawerShare`)
    Column(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).fillMaxWidth(DtTheme.sizes.drawerShare).fillMaxHeight()
        .background(c.panel).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        .semantics { contentDescription = if (left) "left panel" else "right panel" }) { content() }
}

/**
 * Edge swipes open the drawers. Android's back gesture owns the screen's edges, so a swipe counts only when it starts
 * [DtTheme.sizes.edgeSwipeInset] in from the edge, on a strip [DtTheme.sizes.edgeSwipeWidth] wide (brief P8a-2, gestures).
 * The events are only watched (never consumed), so a tap there still reaches the photo under it.
 */
@Composable
private fun Modifier.edgeSwipes(a: LighttableActions): Modifier {
    val inset = DtTheme.sizes.edgeSwipeInset
    val strip = DtTheme.sizes.edgeSwipeWidth
    return pointerInput(a) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val i = inset.toPx(); val w = strip.toPx(); val x = down.position.x
            val left = x >= i && x <= i + w
            val right = x <= size.width - i && x >= size.width - i - w
            if (!left && !right) return@awaitEachGesture
            var dx = 0f
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                dx += ch.positionChange().x
                if (left && dx > SWIPE_OPEN_PX) { a.onLeft(true); break }
                if (right && dx < -SWIPE_OPEN_PX) { a.onRight(true); break }
            }
        }
    }
}

/** brief P8d item 10: the shared section header (accent while open) */
@Composable
private fun ModuleHeader(label: String, open: Boolean, onToggle: () -> Unit) =
    DtSectionHeader(label, open, "module $label ${if (open) "open" else "closed"}", onToggle)

@Composable
private fun LeftPanel(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // brief P8d item 1: "open photos" (was on the photo list) at the top of the panel
        Buttons(fill = true) { DtTextButton("open photos…", a.onCopyIn, Modifier.fillMaxWidth()) }
        Note("copies RAW files (and their .xmp) from another app into the app's own folder; the originals are never changed")
        // brief P8d item 1: LightPhotoLibrary's status and "sync now", only when it is set up
        ui.lpl?.let { l ->
            StaticHeader("LightPhotoLibrary")
            Line(l.text, Modifier.semantics { contentDescription = "LightPhotoLibrary status" })
            l.action?.let { h -> Buttons(fill = true) { DtTextButton(h.label, h.run, Modifier.fillMaxWidth(), enabled = h.enabled) } }
        }
        for (m in LeftModule.entries) {
            val isOpen = m in ui.leftModules
            ModuleHeader(m.label, isOpen) { a.onLeftModule(m) }
            if (isOpen) Column(Modifier.fillMaxWidth().padding(bottom = DtTheme.space.m)) {
                when (m) {
                    LeftModule.IMPORT -> Buttons {
                        DtTextButton("add folder…", a.onAddFolder, compact = true)
                        DtTextButton("rescan", a.onRescan, compact = true)
                    }
                    LeftModule.COLLECTIONS -> CollectionsModule(ui, a, open)
                    LeftModule.RECENT -> {
                        if (ui.recent.isEmpty()) Line("none yet")
                        for (r in ui.recent) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { a.onRecent(r) }
                            .padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)) {
                            DtText(r.collection.describe(), DtTheme.type.small, DtTheme.colors.text, maxLines = 2)
                        }
                    }
                    LeftModule.INFO -> InfoModule(ui.info)
                }
            }
        }
    }
}

@Composable
private fun CollectionsModule(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    val col = ui.collection
    val rules = listOf(col.rule) + col.narrow
    for ((i, r) in rules.withIndex()) {
        Column(Modifier.padding(horizontal = DtTheme.space.panel)) {
            if (i > 0) DtText("and", DtTheme.type.tiny, DtTheme.colors.textMuted)
            ListControl(r.kind.label, ruleValueLabel(r), true) { open(LtSheet.RuleKind(i)) }
            if (r.kind != CollectionKind.FOLDER) ListControl("value", r.value.ifEmpty { "all" }, true) { open(LtSheet.RuleValue(i)) }
        }
        if (i > 0) Buttons { DtTextButton("remove this rule", { a.onCollection(col.copy(narrow = col.narrow.filterIndexed { j, _ -> j != i - 1 })) }, compact = true) }
    }
    if (col.narrow.size < Collection.MAX_NARROW) Buttons {
        DtTextButton("narrow down…", { a.onCollection(col.copy(narrow = col.narrow + CollectionRule(CollectionKind.RATING))) }, compact = true)
    }
    if (col.rule.kind == CollectionKind.FOLDER) {
        if (ui.folders.isEmpty()) Line("no folders: add one in import")
        for (n in ui.folders) FolderRow(n, 0, col.rule.value) { p -> a.onCollection(col.copy(rule = CollectionRule(CollectionKind.FOLDER, p))) }
    }
}

private fun ruleValueLabel(r: CollectionRule) = when {
    r.kind == CollectionKind.FOLDER -> r.value.substringAfterLast('/').ifEmpty { "all folders" }
    r.kind == CollectionKind.LPL && r.value == CollectionRule.LPL_ANY -> "all servers"
    r.kind == CollectionKind.COLOR_LABEL -> r.value.toIntOrNull()?.let { LABEL_NAMES.getOrNull(it) } ?: "any"
    r.kind == CollectionKind.RATING -> r.value.toIntOrNull()?.let { stars(it) } ?: "any"
    else -> r.value.ifEmpty { "any" }
}

@Composable
private fun FolderRow(n: FolderNode, depth: Int, chosen: String, onChoose: (String) -> Unit) {
    var expanded by remember(n.path) { mutableStateOf(depth == 0 || chosen.startsWith(n.path + "/")) }
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().background(if (n.path == chosen) c.selected else c.panel).clickable(role = Role.Button) { onChoose(n.path) }
            .padding(start = DtTheme.space.panel + DtTheme.space.l * depth, end = DtTheme.space.panel)
            .semantics { contentDescription = "folder ${n.name} ${n.count}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (n.children.isNotEmpty()) DtIconButton(DtIcon.ChevronDown, if (expanded) "collapse ${n.name}" else "expand ${n.name}", c.textMuted,
            { expanded = !expanded }, Modifier.rotate(if (expanded) 0f else -90f))
        else Box(Modifier.size(DtTheme.sizes.touch))
        DtText(n.name, DtTheme.type.small, c.text, Modifier.weight(1f), middle = true)
        DtText("${n.count}", DtTheme.type.small, c.textMuted)
    }
    if (expanded) for (k in n.children) FolderRow(k, depth + 1, chosen, onChoose)
}

@Composable
private fun InfoModule(img: LibraryImage?) {
    if (img == null) { Line("tap a photo"); return }
    fun f(v: Double?, fmt: String) = v?.let { String.format(Locale.ROOT, fmt, it) }
    val exposure = img.exposureTime?.let { if (it < 1.0) "1/${Math.round(1.0 / it)}" else String.format(Locale.ROOT, "%.1f″", it) }
    val rows = listOf(
        "filmroll" to img.folder.substringAfterLast('/'), "filename" to img.fileName, "version" to "${img.version}",
        "datetime" to img.dateTaken, "camera" to img.camera, "lens" to img.lens, "aperture" to f(img.aperture, "f/%.1f"),
        "exposure" to exposure, "focal length" to f(img.focalLength, "%.0f mm"), "ISO" to img.iso?.toString(),
        "width" to img.width?.toString(), "height" to img.height?.toString(), "title" to img.title, "description" to img.description,
        "tags" to img.tags.joinToString(", ").ifEmpty { null },
    )
    for ((k, v) in rows) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xxs)) {
        DtText(k, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.weight(0.4f))
        DtText(v ?: "-", DtTheme.type.small, DtTheme.colors.text, Modifier.weight(0.6f), maxLines = 3)
    }
}

@Composable
private fun RightPanel(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, confirmDelete: (List<LibraryImage>) -> Unit) {
    val act = ui.actOn
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Line(if (ui.selection.isNotEmpty()) "acting on ${act.size} selected" else if (act.isNotEmpty()) "acting on ${act[0].fileName}" else "select images or tap one",
            Modifier.semantics { contentDescription = "acting on" })
        for (m in RightModule.entries) {
            val isOpen = m in ui.rightModules
            ModuleHeader(m.label, isOpen) { a.onRightModule(m) }
            if (isOpen) Column(Modifier.fillMaxWidth().padding(bottom = DtTheme.space.m)) {
                when (m) {
                    RightModule.SELECTED -> {
                        Buttons {
                            DtTextButton("select all", { a.onSelection(ui.rows.map { it.key }.toSet()) }, compact = true)
                            DtTextButton("select none", { a.onSelection(emptySet()) }, compact = true)
                            DtTextButton("invert", { a.onSelection(ui.rows.map { it.key }.toSet() - ui.selection) }, compact = true)
                        }
                        Buttons {
                            DtTextButton("remove", { a.onRemove(act) }, compact = true, enabled = act.isNotEmpty())
                            DtTextButton("delete…", { confirmDelete(act) }, compact = true, enabled = act.isNotEmpty())
                            DtTextButton("duplicate", { a.onDuplicate(act) }, compact = true, enabled = act.isNotEmpty())
                        }
                        Note("remove: from the library only, the files stay. delete: the files go to Android's trash where it has one; " +
                            "photos from LightPhotoLibrary are only removed from this phone.")
                        Buttons { DtTextButton("export…", { a.onExport(act) }, compact = true, enabled = act.isNotEmpty()) }
                        // brief P8d item 1: the photo list's per-photo actions for LightPhotoLibrary photos
                        val lplAct = act.filter { it.key in ui.lplWaiting || it.key in ui.lplSynced }
                        if (lplAct.isNotEmpty()) Buttons {
                            DtTextButton("sync now", { a.onSyncPhotos(lplAct) }, compact = true, enabled = lplAct.any { it.key in ui.lplWaiting })
                            DtTextButton("open in LightPhotoLibrary", { a.onOpenInLpl(lplAct[0]) }, compact = true, enabled = lplAct.size == 1)
                        }
                    }
                    RightModule.RATING -> {
                        // brief P8d item 4: the acted-on photos' current values in the accent (mixed: outline), spread over the row
                        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs),
                            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xxs)) {
                            for (n in -1..5) DtChoice(if (n < 0) "✕" else if (n == 0) "0" else "$n★", choiceOf(act) { it.rating == n }, { a.onRate(act, n) },
                                Modifier.weight(1f), enabled = act.isNotEmpty(), description = if (n < 0) "reject" else "rate $n")
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs),
                            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
                            for (n in 0..4) DtChoice("", choiceOf(act) { it.colorLabels and (1 shl n) != 0 }, { a.onLabel(act, n) }, Modifier.weight(1f),
                                enabled = act.isNotEmpty(), description = "toggle ${LABEL_NAMES[n]}") {
                                Box(Modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(DtTheme.colors.label(n)))
                            }
                        }
                    }
                    RightModule.HISTORY -> {
                        Buttons {
                            DtTextButton("copy", { act.singleOrNull()?.let(a.onCopyHistory) }, compact = true, enabled = act.size == 1)
                            DtTextButton("selective copy…", { act.singleOrNull()?.let(a.onSelectiveCopy) }, compact = true, enabled = act.size == 1)
                        }
                        Buttons {
                            DtTextButton("paste", { a.onPaste(act) }, compact = true, enabled = ui.canPaste && act.isNotEmpty())
                            DtTextButton("selective paste…", { a.onSelectivePaste(act) }, compact = true, enabled = ui.canPaste && act.isNotEmpty())
                        }
                        Buttons { DtTextButton("mode: ${ui.pasteMode}", a.onPasteMode, compact = true) }
                        Buttons {
                            DtTextButton("compress history", { a.onCompressHistory(act) }, compact = true, enabled = act.isNotEmpty())
                            DtTextButton("discard history…", { open(LtSheet.Discard) }, compact = true, enabled = act.isNotEmpty())
                        }
                    }
                    RightModule.STYLES -> {
                        Buttons {
                            DtTextButton("mode: ${ui.styleMode}", a.onStyleMode, compact = true)
                            DtTextButton("create…", { open(LtSheet.NewStyle) }, compact = true, enabled = act.size == 1)
                            DtTextButton("import…", a.onImportStyles, compact = true)
                        }
                        if (ui.styles.isEmpty()) Line("no styles yet")
                        StyleTree(ui.styles, act.isNotEmpty()) { a.onApplyStyle(act, it) }
                    }
                    RightModule.TAGGING -> {
                        if (ui.attachedTags.isEmpty()) Line("no tags attached")
                        for ((t, n) in ui.attachedTags) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel), verticalAlignment = Alignment.CenterVertically) {
                            DtText(t + if (n < act.size) " ($n)" else "", DtTheme.type.small, DtTheme.colors.text, Modifier.weight(1f), middle = true)
                            DtTextButton("detach", { a.onDetachTag(act, t) }, compact = true)
                        }
                        if (ui.tagSuggestions.isNotEmpty()) Line("recent tags", muted = true)
                        for (t in ui.tagSuggestions.filter { s -> ui.attachedTags.none { it.first == s } }.take(MAX_SUGGESTIONS))
                            Row(Modifier.fillMaxWidth().clickable(enabled = act.isNotEmpty(), role = Role.Button) { a.onAttachTag(act, t) }
                                .padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs)) {
                                DtText("+ $t", DtTheme.type.small, DtTheme.colors.text, middle = true)
                            }
                        Buttons { DtTextButton("new tag…", { open(LtSheet.NewTag) }, compact = true, enabled = act.isNotEmpty()) }
                    }
                    // brief P8d item 4: the fields inside the panel's inset, as every other row
                    RightModule.METADATA -> Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel)) {
                        for (k in LighttableUi.METADATA_FIELDS) {
                            val v = ui.metadata[k]
                            val shown = if (ui.metadata.containsKey(k) && v == null) "<leave unchanged>" else v.orEmpty()
                            ListControl(k, shown, act.isNotEmpty()) { open(LtSheet.Field(k)) }
                        }
                    }
                }
            }
        }
    }
}

/** Brief P8d item 4: on when every acted-on photo has it, mixed when only some do. */
fun choiceOf(act: List<LibraryImage>, has: (LibraryImage) -> Boolean): ChoiceState {
    val n = act.count(has)
    return when { act.isEmpty() || n == 0 -> ChoiceState.OFF; n == act.size -> ChoiceState.ON; else -> ChoiceState.MIXED }
}

/**
 * Brief P8d item 4: the styles grouped by folder as darktable's styles module (`|` separates folders, `_l10n_` prefixes
 * dropped as `dt_util_localize_segmented_name` does without a translation), folders collapsed; the darkroom's [NameTree].
 */
@Composable
private fun StyleTree(names: List<String>, enabled: Boolean, onApply: (String) -> Unit) {
    val c = DtTheme.colors
    var open by remember { mutableStateOf(emptySet<String>()) }
    for (r in NameTree.rows(names, open)) {
        val inset = DtTheme.space.panel + DtTheme.space.l * r.depth
        when (r) {
            is TreeRow.Group -> Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch)
                .clickable(role = Role.Button) { open = if (r.open) open - r.path else open + r.path }
                .semantics { contentDescription = "style folder ${r.label} ${if (r.open) "open" else "closed"}" }
                .padding(start = inset, end = DtTheme.space.panel), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
                DtIconImage(DtIcon.ChevronDown, null, activeTabText(r.open, c.textMuted), DtTheme.sizes.icon, if (r.open) Modifier else Modifier.rotate(-90f))
                DtText(r.label, DtTheme.type.small, activeTabText(r.open, c.text), Modifier.weight(1f), middle = true)
                DtText("${r.count}", DtTheme.type.small, c.textMuted)
            }
            is TreeRow.Leaf -> Row(Modifier.fillMaxWidth().height(DtTheme.sizes.touch).clickable(enabled = enabled, role = Role.Button) { onApply(r.name) }
                .semantics { contentDescription = "apply style ${r.name}" }
                .padding(start = inset + DtTheme.sizes.icon + DtTheme.space.xs, end = DtTheme.space.panel), verticalAlignment = Alignment.CenterVertically) {
                DtText(r.label, DtTheme.type.small, if (enabled) c.text else c.textDisabled, middle = true)
            }
        }
    }
}

// ------------------------------------------------------------------ sheets

@Composable
private fun BoxScope.Sheets(s: LtSheet, ui: LighttableUi, a: LighttableActions, pendingDelete: List<LibraryImage>, close: () -> Unit) {
    val maxW = DtTheme.sizes.formMaxWidth
    when (s) {
        // brief P8d item 3: the filter pill's sheet: rating, then colour labels (any / all of them), and clear
        LtSheet.Filter -> Sheet("filter", close, maxW) {
            SheetSection("rating")
            for (r in RatingFilter.CHOICES) SheetItem(r.label, true, selected = r == ui.filters.rating) { a.onFilters(ui.filters.copy(rating = r)) }
            SheetSection("color labels")
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs),
                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) {
                for (n in 0..4) DtChoice("", if (ui.filters.labels and (1 shl n) != 0) ChoiceState.ON else ChoiceState.OFF,
                    { a.onFilters(ui.filters.toggleLabel(n)) }, Modifier.weight(1f), description = "label filter ${LABEL_NAMES[n]}") {
                    Box(Modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(DtTheme.colors.label(n)))
                }
            }
            SheetItem(if (ui.filters.allLabels) "photos with all the chosen labels" else "photos with any of the chosen labels", ui.filters.labels != 0) {
                a.onFilters(ui.filters.copy(allLabels = !ui.filters.allLabels))
            }
            SheetItem("clear filters", ui.filters != Filters()) { a.onFilters(Filters()); close() }
        }
        LtSheet.Sort -> SortSheet(ui.sort, a.onSort, close)
        is LtSheet.RuleKind -> Sheet("collection property", close, maxW) {
            for (k in CollectionKind.entries) SheetItem(k.label, true, selected = rule(ui, s.index).kind == k) {
                setRule(ui, a, s.index, CollectionRule(k, if (k == CollectionKind.LPL) CollectionRule.LPL_ANY else "")); close()
            }
        }
        is LtSheet.RuleValue -> {
            val r = rule(ui, s.index)
            Sheet(r.kind.label, close, maxW) {
                SheetItem(if (r.kind == CollectionKind.LPL) "all servers" else "all", true, selected = r.value.isEmpty() || r.value == CollectionRule.LPL_ANY) {
                    setRule(ui, a, s.index, r.copy(value = if (r.kind == CollectionKind.LPL) CollectionRule.LPL_ANY else "")); close()
                }
                for ((v, n) in ui.values[r.kind].orEmpty()) SheetItem("${ruleValueLabel(CollectionRule(r.kind, v))} ($n)", true, selected = v == r.value) {
                    setRule(ui, a, s.index, r.copy(value = v)); close()
                }
            }
        }
        LtSheet.Confirm -> Sheet("delete ${pendingDelete.size} image(s)?", close, maxW) {
            Note("The files go to Android's trash where the phone has one, else they are deleted. Photos from LightPhotoLibrary are only removed from this phone.")
            SheetItem("delete", true) { a.onDelete(pendingDelete); close() }
            SheetItem("cancel", true) { close() }
        }
        LtSheet.Discard -> Sheet("discard the history of ${ui.actOn.size} image(s)?", close, maxW) {
            Note("Back to the default edit, as when the photo was first imported. Rating, labels, tags and metadata stay.")
            SheetItem("discard history", true) { a.onDiscardHistory(ui.actOn); close() }
            SheetItem("cancel", true) { close() }
        }
        LtSheet.NewStyle -> TextEntrySheet("new style", "name", "", number = false, onClose = close) { t ->
            val name = t.trim()
            val one = ui.actOn.singleOrNull()
            when {
                name.isEmpty() -> "type a name"
                one == null -> "choose one image"
                else -> { a.onCreateStyle(one, name); close(); null }
            }
        }
        LtSheet.NewTag -> TextEntrySheet("new tag", "a|b|c", "", number = false, onClose = close) { t ->
            val name = t.trim()
            when {
                name.isEmpty() -> "type a name"
                name.startsWith("darktable|") || name == "darktable" -> "darktable's own tags cannot be attached"
                else -> { a.onAttachTag(ui.actOn, name); close(); null }
            }
        }
        is LtSheet.Field -> TextEntrySheet(s.name, if (ui.metadata.containsKey(s.name) && ui.metadata[s.name] == null) "<leave unchanged>" else s.name,
            ui.metadata[s.name].orEmpty(), number = false, onClose = close) { t -> a.onMetadata(ui.actOn, s.name, t); close(); null }
    }
}

private fun rule(ui: LighttableUi, i: Int) = if (i == 0) ui.collection.rule else ui.collection.narrow[i - 1]

private fun setRule(ui: LighttableUi, a: LighttableActions, i: Int, r: CollectionRule) {
    val c = ui.collection
    a.onCollection(if (i == 0) c.copy(rule = r) else c.copy(narrow = c.narrow.mapIndexed { j, o -> if (j == i - 1) r else o }))
}

/** darktable's sort with up to three levels, each ascending or descending, and "group duplicates". */
@Composable
private fun BoxScope.SortSheet(sort: Sort, onSort: (Sort) -> Unit, close: () -> Unit) {
    var choosing by remember { mutableStateOf<Int?>(null) }
    Sheet("sort by", close, DtTheme.sizes.formMaxWidth) {
        val idx = choosing
        if (idx != null) {
            for (k in SortKey.entries) SheetItem(k.label, true, selected = sort.levels.getOrNull(idx)?.key == k) {
                val levels = sort.levels.toMutableList()
                if (idx < levels.size) levels[idx] = levels[idx].copy(key = k) else levels += SortLevel(k)
                onSort(sort.copy(levels = levels)); choosing = null
            }
            return@Sheet
        }
        for ((i, l) in sort.levels.withIndex()) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel), verticalAlignment = Alignment.CenterVertically) {
            DtText("${i + 1}.", DtTheme.type.small, DtTheme.colors.textMuted)
            DtText(l.key.label, DtTheme.type.label, DtTheme.colors.text,
                Modifier.weight(1f).clickable(role = Role.DropdownList) { choosing = i }.padding(DtTheme.space.s).semantics { contentDescription = "sort level ${i + 1} ${l.key.label}" })
            DtTextButton(if (l.descending) "descending" else "ascending", {
                onSort(sort.copy(levels = sort.levels.mapIndexed { j, o -> if (j == i) o.copy(descending = !o.descending) else o }))
            }, compact = true)
            if (sort.levels.size > 1) DtTextButton("remove", { onSort(sort.copy(levels = sort.levels.filterIndexed { j, _ -> j != i })) }, compact = true)
        }
        if (sort.levels.size < Sort.MAX_LEVELS) SheetItem("add a level…", true) { choosing = sort.levels.size }
        Column(Modifier.padding(horizontal = DtTheme.space.panel)) {
            ToggleControl("group duplicates", sort.groupDuplicates, true) { onSort(sort.copy(groupDuplicates = !sort.groupDuplicates)) }
        }
    }
}

// ------------------------------------------------------------------ small pieces

@Composable
private fun Buttons(fill: Boolean = false, content: @Composable () -> Unit) {
    Row((if (fill) Modifier.fillMaxWidth() else Modifier).padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xs)) { content() }
}

/** A section heading without folding (the left panel's LightPhotoLibrary section), in the panels' inset. */
@Composable
private fun StaticHeader(label: String) {
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelHeader).background(DtTheme.colors.header).padding(horizontal = DtTheme.space.panel),
        verticalAlignment = Alignment.CenterVertically) { DtText(label, DtTheme.type.label, DtTheme.colors.textStrong) }
    Divider()
}

@Composable
private fun Note(text: String) {
    DtText(text, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xs), maxLines = 6)
}

@Composable
private fun Line(text: String, modifier: Modifier = Modifier, muted: Boolean = false) {
    DtText(text, DtTheme.type.small, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text,
        modifier.fillMaxWidth().padding(horizontal = DtTheme.space.panel, vertical = DtTheme.space.xxs), maxLines = 3)
}

val LABEL_NAMES = listOf("red", "yellow", "green", "blue", "purple")

private const val PINCH_STEP = 1.35f
private const val SWIPE_OPEN_PX = 48f
private const val MAX_SUGGESTIONS = 8
