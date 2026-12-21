// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.schema.Dt10n
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.Slideshow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import app.dtandroid.darkroom.NavAction
import app.dtandroid.darkroom.NavGesture
import app.dtandroid.darkroom.NavView
import app.dtandroid.darkroom.SwipeDir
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.Filters
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
import app.dtandroid.library.RuleMode
import app.dtandroid.library.DateNode
import app.dtandroid.library.dateTree
import app.dtandroid.library.CollectionGroup
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import app.dtandroid.library.FolderNode
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.library.TextPattern
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.NameTree
import app.dtandroid.darkroom.TreeRow
import app.dtandroid.darkroom.DtNames
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import java.util.Locale

/** Brief P8a-2: a row's key in the lighttable (selection, scroll): the photo's file and its version. */
val LibraryImage.key: String get() = "$path#$version"

/**
 * The modules of the lighttable's two panels, in desktop's order (brief P8g items 2 and 3). [LeftModule.LPL] is the
 * LightPhotoLibrary add-on's, shown only while the bridge is on; brief P8h item 1: it is the one place for LightPhotoLibrary
 * (the right panel's section went into it).
 */
enum class LeftModule(val label: String) {
    IMPORT("import"), LPL("LightPhotoLibrary"), COLLECTIONS("collections"), FILTERS("collection filters"),
    RECENT("recently used collections"), INFO("image information"),
}
enum class RightModule(val label: String) {
    SELECTED("selected image[s]"), ACTIONS("actions on selection"), HISTORY("history stack"), STYLES("styles"),
    METADATA("metadata editor"), TAGGING("tagging"),
    /** brief X9: desktop's geotagging module (libs/geotagging.c) */
    GEOTAGGING("geotagging"),
    /** brief P10b: desktop's neural restore (libs/neural_restore.c, position 400: after tagging, before export); shown while AI is on */
    NEURAL("neural restore"),
    EXPORT("export"),
}

/**
 * Brief P8a-2: what the lighttable shows (direction B: darktable's own panels). [rows] are already the collection,
 * filtered and sorted ([app.dtandroid.library.lighttableRows]); [inCollection] counts the collection before the filters.
 * [values] lists what a collection rule can take per property (value, count), [folders] the folder tree. [info] is the
 * photo of the last tap or the single selected one. [lplWaiting] holds the keys of LightPhotoLibrary photos with changes
 * not synced yet, [lplSynced] those synced (the cell's sync dot).
 */
data class LighttableUi(
    /** brief X8: desktop's preferences › security "ask before …" */
    val ask: app.dtandroid.darkroom.AskBefore = app.dtandroid.darkroom.AskBefore(),
    /** brief X8: desktop's "rating an image one star twice will not zero out the rating" */
    val ratingKeep: Boolean = false,
    /** brief X8b: desktop's "scroll utility modules to the top when expanded" (off by default) */
    val utilityScroll: Boolean = false,
    /** brief P10b: neural restore (null: AI off or not built: the module is not shown) and the AI jobs */
    val neural: NeuralRestoreUi? = null,
    val aiJobs: List<AiJobLine> = emptyList(),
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
    val leftModules: Set<LeftModule> = DEFAULT_LEFT,
    val rightModules: Set<RightModule> = DEFAULT_RIGHT,
    val recent: List<RecentCollection> = emptyList(),
    val folders: List<FolderNode> = emptyList(),
    val values: Map<CollectionKind, List<Pair<String, Int>>> = emptyMap(),
    /** brief X3: the numbers of each numeric property with their photo counts (the range sliders' stops and histogram) */
    val numbers: Map<CollectionKind, List<Pair<Double, Int>>> = emptyMap(),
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
    /** brief X5: the styles with their content (a style's page, edit and export), desktop's "create duplicate" and "hide preview" */
    val styleDetails: List<app.dtandroid.engine.api.Style> = emptyList(),
    val styleDuplicate: Boolean = false,
    val stylePreviewOn: Boolean = true,
    /** brief X5: the style preview being made or made for a style's page */
    val stylePreview: app.dtandroid.darkroom.StylePreview? = null,
    /** brief X5: the answer of the last style action (saved, exported, refused) */
    val styleNote: String? = null,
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
    /** brief P8f item 4: the user entered multi-select ("select" in the long-press sheet, select all); see [LtSelection] */
    val multiSelect: Boolean = false,
    /** brief P8f item 6: "ignore non-raw files" for add folder, rescan and open photos */
    val ignoreNonRaw: Boolean = false,
    /** brief P9i: the phone folders set to "ignore non-raw files" (it holds below them too); the folder sheet's switch */
    val rawOnlyFolders: Set<String> = emptySet(),
    /** brief P9k: import's "include subfolders" (desktop's "recursive directory") and the phone folders read without theirs */
    val includeSubfolders: Boolean = true,
    val flatFolders: Set<String> = emptySet(),
    /** brief P9l: import's parameters (initial rating, apply metadata, copy & import naming); the "parameters…" sheet */
    val importParams: app.dtandroid.library.ImportParams = app.dtandroid.library.ImportParams(),
    /** brief P9i: a scan is running (the folder sheet's "rescan" says so, then shows [message]) */
    val scanning: Boolean = false,
    /** brief P8h item 2: the thin progress strip under the header while LightPhotoLibrary transfers run; null: none */
    val lplStrip: LplStrip? = null,
    /** brief P8h item 3: "N photos arrived from LightPhotoLibrary · they aren't in the current collection"; null: none */
    val arrivedBanner: String? = null,
    /** brief P8h item 2: tiles for LightPhotoLibrary photos still arriving (after the collection's photos) */
    val arriving: List<ArrivingTile> = emptyList(),
    /** brief P8h item 4 / P8i item 4: what the last delete left undone (a sheet with each photo and why); null: none */
    val deleteResult: DeleteResult? = null,
    /** brief P8i item 4: a short note at the bottom ("Deleted 5 photos"), gone after a few seconds; null: none */
    val snackbar: String? = null,
    /** brief P8i item 2: what a long press on a photo does (settings › interface › lighttable) */
    val longPress: app.dtandroid.darkroom.LongPressAction = app.dtandroid.darkroom.LongPressAction.SELECT,
    /** brief P11g: the selection bar's buttons (settings › look) */
    val selectionBar: app.dtandroid.darkroom.SelectionBar = app.dtandroid.darkroom.SelectionBar(),
    /** brief P11a: what the navigation gestures do (settings › gestures) */
    val gestures: app.dtandroid.darkroom.Gestures = app.dtandroid.darkroom.Gestures(),
    /** brief P9b: false in the build without the LightPhotoLibrary add-on: its collection property is not offered */
    val lplIncluded: Boolean = true,
    /** P10h: the jobs running in the background (export, history jobs, import, scans, AI, LightPhotoLibrary transfers) */
    val jobs: List<BgJob> = emptyList(),
    /** P12b: the full-screen preview, null while it is closed */
    val preview: LtPreview? = null,
    /** brief X2: the metadata tab's "what to copy" toggles and mode; a source photo was copied ([LighttableActions.onCopyMeta]) */
    val metaWhat: app.dtandroid.library.MetaWhat = app.dtandroid.library.MetaWhat(),
    val metaMode: app.dtandroid.library.MetaMode = app.dtandroid.library.MetaMode.MERGE,
    val canPasteMeta: Boolean = false,
    /** brief X2: the metadata editor's preferences per field ([LighttableUi.METADATA_FIELDS] keys); none listed: visible, not private */
    val metadataPrefs: Map<String, MetaFieldPref> = emptyMap(),
    /** brief X2: image information the engine adds for the photo [detailsKey] (label key to value, see [infoRows]) */
    val details: Map<String, String?> = emptyMap(),
    val detailsKey: String? = null,
    /** brief X9: geotagging, slideshow, map and print */
    val x9: X9Ui = X9Ui(),
) {
    /** brief X2: the metadata editor's fields shown (desktop's "visible" preference) */
    val visibleFields: List<String> get() = METADATA_FIELDS.filter { metadataPrefs[it]?.visible != false }

    /** brief P8f item 4: the selection and its mode */
    val sel: LtSelection get() = LtSelection(selection, multiSelect)

    /** what the right panel acts on: the selection, else the photo of the last tap (darktable's "act on") */
    val actOn: List<LibraryImage> get() = if (selection.isNotEmpty()) rows.filter { it.key in selection } else listOfNotNull(info)

    companion object {
        const val DEFAULT_COLUMNS = 4
        const val MIN_COLUMNS = 1
        const val MAX_COLUMNS = 8
        /** brief X2: version name and preserved filename added (desktop's metadata editor shows them; image id is internal) */
        val METADATA_FIELDS = app.dtandroid.library.MetadataCopy.FIELDS
        /** brief P8g: the modules open on first start */
        val DEFAULT_LEFT = setOf(LeftModule.IMPORT, LeftModule.LPL, LeftModule.COLLECTIONS)
        val DEFAULT_RIGHT = setOf(RightModule.SELECTED, RightModule.ACTIONS)
    }
}

/**
 * Brief P8d item 1: the left panel's LightPhotoLibrary section: one status line and its action; brief P8g: [state] colours
 * the dot before the line.
 */
data class LplLine(
    val text: String,
    val action: HostAction?,
    val state: LplState = LplState.OK,
    /** brief P8h item 1: photos coming from LightPhotoLibrary (a batch running, or stopped just now); null: none */
    val incoming: LplIncoming? = null,
    /** brief P8h item 1: edits being sent to LightPhotoLibrary now */
    val outgoing: List<LplOutgoing> = emptyList(),
    /** brief P8h item 1: edits on the phone that LightPhotoLibrary does not have yet */
    val notSynced: Int = 0,
)

/**
 * Brief P8h item 1: the incoming part of the LightPhotoLibrary module: [done] of [total] photos, the file being copied with
 * its bytes, an estimate of the time left when there is one; [stoppedLine] after a stop.
 */
data class LplIncoming(
    val done: Int,
    val total: Int,
    val fraction: Float,
    val running: Boolean,
    val file: String? = null,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val etaSeconds: Long? = null,
    val stoppedLine: String? = null,
) {
    val headline: String get() = "↓ $done of $total photos"

    /** "IMG_0042.CR2 · 12.3 / 25.1 MB · about 2 min left" */
    val fileLine: String? get() = file?.let { f ->
        listOfNotNull(f, if (bytesTotal > 0) String.format(Locale.ROOT, "%.1f / %.1f MB", bytesDone / 1e6, bytesTotal / 1e6) else null,
            etaSeconds?.let { etaWords(it) }).joinToString(" · ")
    }
}

/** Brief P8h item 1: one edit being sent: the photo's name and its step (sending edit, rendering preview, sending preview). */
data class LplOutgoing(val name: String, val step: String, val fraction: Float? = null)

/**
 * Brief P8i item 4 (was P8h item 4's one line): the result of a delete that left photos, shown as a sheet: how many went,
 * then each photo that stayed with its thumbnail and why ([DeleteLeft]). Photos left for unsynced edits offer "sync them
 * first" and "delete anyway". [syncedAgain]: those photos have been synced since ("sync them first"): delete them now?
 */
data class DeleteResult(val deleted: Int, val left: List<DeleteLeft>, val syncedAgain: Boolean = false) {
    val unsynced: List<LibraryImage> get() = left.filter { it.unsynced }.map { it.photo }

    /** "Deleted 5 photos. 2 were not deleted:" */
    val headline: String get() = if (syncedAgain) AppText.pluralOr(R.plurals.lt_synced_delete_now, left.size, "%d photo synced. Delete it now?", "%d photos synced. Delete them now?")
        else (if (deleted > 0) AppText.pluralOr(R.plurals.lt_deleted_dot, deleted, "Deleted %d photo.", "Deleted %d photos.") + " " else "") +
            AppText.pluralOr(R.plurals.lt_not_deleted, left.size, "%d was not deleted:", "%d were not deleted:").let { if (deleted > 0) it else it.replaceFirstChar { c -> c.uppercase() } }
}

/** Brief P8i item 4: one photo a delete left, and why ("edits not synced yet", "open in the darkroom", ...). */
data class DeleteLeft(val photo: LibraryImage, val reason: String, val unsynced: Boolean = false)

/** Brief X2: a metadata editor field's preferences (desktop's metadata editor ☰ › preferences). */
data class MetaFieldPref(val visible: Boolean = true, val private: Boolean = false)

/** Brief X2: a metadata field's name as desktop shows it ("version_name" is "version name"). */
fun fieldLabel(key: String): String = Dt10n.tr(key.replace('_', ' '))

/** Brief X2: "ratings, tags, geo tags": what the metadata tab copies, pastes or clears. */
fun metaWhatWords(w: app.dtandroid.library.MetaWhat): String = listOfNotNull(
    Dt10n.tr("ratings").takeIf { w.ratings }, Dt10n.tr("colors").takeIf { w.colors }, Dt10n.tr("tags").takeIf { w.tags },
    Dt10n.tr("geo tags").takeIf { w.geo }, Dt10n.tr("metadata").takeIf { w.metadata },
).joinToString(", ")

/** "1 photo", "5 photos" */
fun photos(n: Int): String = AppText.pluralOr(R.plurals.photos, n, "%d photo", "%d photos")

/** Brief P8i item 4: the snackbar after a delete that left nothing. No "undo": the files are deleted, not moved to a trash. */
fun deletedSnack(n: Int): String = AppText.pluralOr(R.plurals.lt_deleted_snack, n, "Deleted %d photo", "Deleted %d photos")

/** Brief P8h item 2: the lighttable's activity strip: one short line and the bar (null: no fraction known). */
data class LplStrip(val line: String, val fraction: Float?)

/** Brief P8h item 2: a tile for a photo still arriving from LightPhotoLibrary: its name ("n waiting" for the queue) and bar. */
data class ArrivingTile(val label: String, val fraction: Float?)

/** Brief P8h item 1: "about 40 s left", "about 3 min left". */
fun etaWords(seconds: Long): String =
    if (seconds < 60) AppText.or(R.string.lt_eta_s, "about %1\$s s left", maxOf(seconds, 1)) else AppText.or(R.string.lt_eta_min, "about %1\$s min left", (seconds + 30) / 60)

/**
 * Brief P8h item 2: the strip's line: "↓ 3 of 12 from LPL · ↑ 1 edit sending"; null when nothing moves (no batch running and
 * no edit being sent).
 */
fun lplStripLine(incoming: LplIncoming?, sending: Int): String? {
    val parts = ArrayList<String>()
    if (incoming != null && incoming.running) parts += AppText.or(R.string.lt_strip_incoming, "↓ %1\$s of %2\$s from LPL", incoming.done, incoming.total)
    if (sending > 0) parts += AppText.pluralOr(R.plurals.lt_strip_sending, sending, "↑ %d edit sending", "↑ %d edits sending")
    return parts.joinToString(" · ").ifEmpty { null }
}

/** brief P8g item 2: the LightPhotoLibrary status dot: connected and synced, work waiting, a problem */
enum class LplState { OK, WAITING, PROBLEM }

/** What the lighttable's controls do; the app fills them. */
class LighttableActions(
    val onDarkroom: () -> Unit = {},
    val onSettings: () -> Unit = {},
    /** brief P8g item 2: "settings…" of the LightPhotoLibrary module (settings with its section open) */
    val onLplSettings: () -> Unit = onSettings,
    val onOpen: (LibraryImage) -> Unit = {},
    val onTap: (LibraryImage) -> Unit = {},
    val onSelection: (Set<String>) -> Unit = {},
    /** brief P8f item 4: the selection and whether multi-select is on (the app keeps both); by default [onSelection] */
    val onSelect: (Set<String>, Boolean) -> Unit = { s, _ -> onSelection(s) },
    val onColumns: (Int) -> Unit = {},
    val onLeft: (Boolean) -> Unit = {},
    val onRight: (Boolean) -> Unit = {},
    val onLeftModule: (LeftModule) -> Unit = {},
    val onRightModule: (RightModule) -> Unit = {},
    val onFilters: (Filters) -> Unit = {},
    val onSort: (Sort) -> Unit = {},
    /** brief X3: drag and drop in custom sort: the photos moved go before the key (null: to the end) */
    val onReorder: (Set<String>, String?) -> Unit = { _, _ -> },
    val onCollection: (Collection) -> Unit = {},
    val onRecent: (RecentCollection) -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRescan: () -> Unit = {},
    /** brief P9h: the folder tree's long press: remove the folder [path] of the tree (a phone folder leaves the library, its files stay; a LightPhotoLibrary folder's photos leave this phone) */
    val onRemoveFolder: (String) -> Unit = {},
    /** brief P9i: the folder sheet's "rescan": read the folder [path] again (new, changed and removed files) */
    val onRescanFolder: (String) -> Unit = {},
    /** brief P9i: the folder sheet's "ignore non-raw files" for the phone folder [path] and those below it */
    val onFolderRawOnly: (String, Boolean) -> Unit = { _, _ -> },
    /** brief P9k: import's "include subfolders"; the same for the phone folder [path] from its sheet */
    val onIncludeSubfolders: (Boolean) -> Unit = {},
    /** brief P9l: the import parameters changed (stored at once; they apply to photos that come in from then on) */
    val onImportParams: (app.dtandroid.library.ImportParams) -> Unit = {},
    val onFolderSubfolders: (String, Boolean) -> Unit = { _, _ -> },
    /** brief P9k: desktop's "update path to files…": the files of the phone folder [path] were moved; pick where they are now */
    val onUpdateFolderPath: (String) -> Unit = {},
    /** brief P9h: rename the phone folder [path] on disk to the name given */
    val onRenameFolder: (String, String) -> Unit = { _, _ -> },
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
    /** name, and whether the style carries the photo's module order (desktop's dialog's first row, on by default) */
    val onCreateStyle: (LibraryImage, String, Boolean) -> Unit = { _, _, _ -> },
    val onImportStyles: () -> Unit = {},
    /** brief X5: desktop's "create duplicate" and "hide preview" toggles of the styles module */
    val onStyleDuplicate: () -> Unit = {},
    val onStylePreviewToggle: () -> Unit = {},
    /** brief X5: render the preview of a style on a photo (a style's page asks; nothing is changed) */
    val onStylePreview: (String, LibraryImage) -> Unit = { _, _ -> },
    /** brief X5: desktop's style edit dialog, export and remove */
    val onEditStyle: (String, app.dtandroid.engine.api.StyleChanges) -> Unit = { _, _ -> },
    val onExportStyles: (List<String>) -> Unit = {},
    val onDeleteStyle: (String) -> Unit = {},
    val onStop: () -> Unit = {},
    val onAttachTag: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    val onDetachTag: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    /** brief X4: the tag dictionary page for these photos */
    val onTagDictionary: (List<LibraryImage>) -> Unit = {},
    val onMetadata: (List<LibraryImage>, String, String) -> Unit = { _, _, _ -> },
    val onExport: (List<LibraryImage>) -> Unit = {},
    /** brief P10b: neural restore's raw denoise and denoise on the acted-on photos; an AI job's cancel; ended jobs cleared */
    val onRawDenoise: (List<LibraryImage>) -> Unit = {},
    val onDenoise: (List<LibraryImage>) -> Unit = {},
    val onAiCancel: (Long) -> Unit = {},
    val onAiClear: () -> Unit = {},
    /** brief P8e item 3: the darkroom photo was scrolled into view after the return from the darkroom */
    val onRevealed: () -> Unit = {},
    /** brief P8f item 6: "ignore non-raw files" switched */
    val onIgnoreNonRaw: (Boolean) -> Unit = {},
    /** brief P8h items 1 and 3: "show them": the collection becomes the photos that arrived from LightPhotoLibrary */
    val onLplShowArrived: () -> Unit = {},
    /** brief P8h item 1: "stop" of the incoming photos (the running batches end as stopped; what arrived stays) */
    val onLplStop: () -> Unit = {},
    /** brief P8j item 3: the batches that ended (stopped, done) leave the module and the strip */
    val onLplDismiss: () -> Unit = {},
    /** brief P8h item 2: a tap on the activity strip: the left panel opens on the LightPhotoLibrary module */
    val onLplStrip: () -> Unit = {},
    /** brief P8h item 3: "not now" of the arrival banner */
    val onArrivedDismiss: () -> Unit = {},
    /** brief P8h item 4: the delete result's "sync first", "delete anyway" and "ok" */
    val onDeleteSyncFirst: () -> Unit = {},
    val onDeleteAnyway: () -> Unit = {},
    val onDeleteResultDismiss: () -> Unit = {},
    /** brief P8i item 4: "delete them" after "sync them first" finished ([DeleteResult.syncedAgain]) */
    val onDeleteAgain: () -> Unit = {},
    /** brief P8i item 4: the snackbar went (its time is up) */
    val onSnackbarDone: () -> Unit = {},
    /** P12b: open the full-screen preview, or close it (null) */
    val onPreview: (LtPreview?) -> Unit = {},
    /** brief X2: images tab: rotate (0 = 90° CCW, 1 = 90° CW, 2 = reset), group, ungroup, copy… and move… (folder picker) */
    val onRotate: (List<LibraryImage>, Int) -> Unit = { _, _ -> },
    val onGroup: (List<LibraryImage>) -> Unit = {},
    val onUngroup: (List<LibraryImage>) -> Unit = {},
    val onCopyFiles: (List<LibraryImage>) -> Unit = {},
    val onMoveFiles: (List<LibraryImage>) -> Unit = {},
    /** brief X2: metadata tab: copy (one photo), paste, clear, "what" and mode; refresh EXIF; monochrome (true) / colour */
    val onCopyMeta: (LibraryImage) -> Unit = {},
    val onPasteMeta: (List<LibraryImage>) -> Unit = {},
    val onClearMeta: (List<LibraryImage>) -> Unit = {},
    val onMetaWhat: (app.dtandroid.library.MetaWhat) -> Unit = {},
    val onMetaMode: (app.dtandroid.library.MetaMode) -> Unit = {},
    val onRefreshExif: (List<LibraryImage>) -> Unit = {},
    val onMonochrome: (List<LibraryImage>, Boolean) -> Unit = { _, _ -> },
    /** brief X2: history stack: load sidecar file… (Android's file picker), write sidecar files */
    val onLoadSidecar: (List<LibraryImage>) -> Unit = {},
    val onWriteSidecars: (List<LibraryImage>) -> Unit = {},
    /** brief X2: a metadata editor field's preferences changed */
    val onMetadataPref: (String, MetaFieldPref) -> Unit = { _, _ -> },
    /** brief X2: image information shows this photo: the app reads its details from the engine ([LighttableUi.details]) */
    val onDetails: (LibraryImage) -> Unit = {},
    /** brief X9: geotagging, slideshow, map and print */
    val x9: X9Actions = X9Actions(),
)

private sealed interface LtSheet {
    data object Sort : LtSheet
    /** brief P8i item 2: the ⋮ of the "n selected" header while a long press selects: quick sheet or the actions panel */
    data object SelectionMenu : LtSheet
    data object Filter : LtSheet
    /** a collection rule's property; [index] = the number of rules: a new rule */
    data class RuleKind(val index: Int) : LtSheet
    data class RuleValue(val index: Int) : LtSheet
    /** brief P8f item 2: and / or / except of a collection rule */
    data class RuleCombine(val index: Int) : LtSheet
    /** brief X3: a collection rule's range editor (numbers, dates) and its typed text (desktop's pattern entry) */
    data class RuleRange(val index: Int) : LtSheet
    data class RuleText(val index: Int) : LtSheet
    /** brief P8f item 1: the filter rules' sheets */
    data object FilterAdd : LtSheet
    data class FilterValue(val index: Int) : LtSheet
    data class FilterText(val index: Int) : LtSheet
    data class RatingPresets(val index: Int) : LtSheet
    /** brief P8f item 5: the long-press sheet of a photo */
    data class Quick(val key: String) : LtSheet
    data object Confirm : LtSheet
    /** P9f: the image information sheet of a photo (desktop's module) */
    data class Info(val key: String) : LtSheet
    /** a new tag for [keys] (the long-press sheet's photos), else for what the right panel acts on */
    data class NewTag(val keys: Set<String>? = null) : LtSheet
    data object NewStyle : LtSheet
    /** brief X5: a style's page (long press in the styles module), its edit dialog, export of several, remove */
    data class StyleInfo(val name: String) : LtSheet
    data class StyleEdit(val name: String, val duplicate: Boolean = false) : LtSheet
    data object StyleExport : LtSheet
    data class StyleRemove(val name: String) : LtSheet
    data object Discard : LtSheet
    data class Field(val name: String) : LtSheet
    /** brief P9h: the long-press sheet of a folder of the collections tree, its "remove?" question and its new name */
    data class Folder(val path: String) : LtSheet
    data class FolderRemove(val path: String) : LtSheet
    data class FolderRename(val path: String) : LtSheet
    /** brief P9l: import's "parameters…" */
    data object ImportParameters : LtSheet
    /** brief X2: "move…" and "clear" of metadata ask first, as delete does; the metadata editor's preferences */
    data class MoveConfirm(val keys: Set<String>) : LtSheet
    /** brief X8: "remove" from the library and "copy…" ask first, as desktop's "ask before removing / copying" */
    data class RemoveConfirm(val keys: Set<String>) : LtSheet
    data class CopyConfirm(val keys: Set<String>) : LtSheet
    data class ClearMetaConfirm(val keys: Set<String>) : LtSheet
    data object MetadataPrefs : LtSheet
    /** brief X9: the geotagging module's sheets; the view switch's "other" menu */
    data class Geo(val sheet: GeoSheet) : LtSheet
    data object OtherViews : LtSheet
}

/**
 * Brief X8: the question [s] would ask when desktop's matching "ask before …" preference is off: the action to run at once
 * instead (null: ask, or not a question).
 */
private fun unasked(s: LtSheet, ui: LighttableUi, pendingDelete: List<LibraryImage>): ((LighttableActions) -> Unit)? {
    fun rows(keys: Set<String>) = ui.rows.filter { it.key in keys }
    val k = ui.ask
    return when (s) {
        LtSheet.Confirm -> if (k.delete) null else { a: LighttableActions -> a.onDelete(pendingDelete) }
        LtSheet.Discard -> if (k.discard) null else { a: LighttableActions -> a.onDiscardHistory(ui.actOn) }
        is LtSheet.MoveConfirm -> if (k.move) null else { a: LighttableActions -> a.onMoveFiles(rows(s.keys)) }
        is LtSheet.CopyConfirm -> if (k.copy) null else { a: LighttableActions -> a.onCopyFiles(rows(s.keys)) }
        is LtSheet.RemoveConfirm -> if (k.remove) null else { a: LighttableActions -> a.onRemove(rows(s.keys)) }
        is LtSheet.StyleRemove -> if (k.deleteStyle) null else { a: LighttableActions -> a.onDeleteStyle(s.name) }
        else -> null
    }
}

/** brief P9h: a folder of the tree by its path */
private fun findFolder(nodes: List<FolderNode>, path: String): FolderNode? {
    for (n in nodes) { if (n.path == path) return n; findFolder(n.children, path)?.let { return it } }
    return null
}

/** brief P9h: a phone folder's path is absolute; a LightPhotoLibrary folder's is its path on the NAS */
fun isPhoneFolder(path: String) = path.startsWith("/")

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
    /** P12b: a photo as large as the app has it, for the full-screen preview (null: its thumbnail) */
    fullPicture: (@Composable (LibraryImage, Modifier) -> Unit)? = null,
    /** brief P13b-2: the setup's pictures show the long-press sheet of this photo (null: only a long press opens it) */
    quickSheet: String? = null,
    thumbnail: @Composable (LibraryImage, Modifier) -> Unit = { _, _ -> },
) {
    ProvideAppText()
    val c = DtTheme.colors
    var sheet by remember { mutableStateOf<LtSheet?>(null) }
    var pendingDelete by remember { mutableStateOf<List<LibraryImage>>(emptyList()) }
    // brief X3: a drag and drop in custom sort under way
    val reorder = remember { mutableStateOf<LtReorder?>(null) }
    // brief P8g: the "n / row" popup of the tab bar; whether the filter rules' sheets were opened from the drawer module
    // (back closes them) or from the tab bar (back returns to the filter sheet)
    var perRow by remember { mutableStateOf(false) }
    var filterInDrawer by remember { mutableStateOf(false) }
    val fromPanel: (LtSheet) -> Unit = { filterInDrawer = true; sheet = it }
    val listState = rememberLazyListState()
    // P12b: the photo the full-screen preview shows last; once it closes, that photo is scrolled into view
    var previewed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.preview == null) {
        val k = previewed ?: return@LaunchedEffect
        if (ui.preview != null) return@LaunchedEffect
        previewed = null
        val i = ui.rows.indexOfFirst { it.key == k }
        if (i >= 0) runCatching {
            if (ui.listView) { if (!listState.wholeVisible(i)) listState.scrollToItem(i) }
            else if (!gridState.wholeVisible(i)) gridState.scrollToItem(i)
        }
    }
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
        // brief P11c: the drawers slide, and follow the finger while a swipe opens or closes them
        val drawerPx = with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth * DtTheme.sizes.drawerShare).toPx() }
        val drawers = rememberDrawers(ui, a, drawerPx)
        Column(Modifier.fillMaxSize()) {
            Header(ui, a, wide, drawers, { sheet = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
            Divider()
            banner?.invoke()
            // P10h: every background job in one strip (LightPhotoLibrary's transfers too); LightPhotoLibrary's own strip
            // while nothing else runs
            val others = ui.jobs.filter { !it.lpl }
            if (others.isNotEmpty()) JobsStrip(others + listOfNotNull(ui.lplStrip?.let { BgJob(it.line, fraction = it.fraction, lpl = true) }),
                onClick = if (wide) null else ({ a.onLeft(true) }))
            else ui.lplStrip?.let { ActivityStrip(it, a) }
            ui.arrivedBanner?.let { ArrivedBanner(it, a) }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (wide) Column(Modifier.width(DtTheme.sizes.drawerWidth).fillMaxHeight().background(c.panel).tourAnchor(TourAnchor.LT_LEFT)) {
                    LeftPanel(ui, a, fromPanel)
                }
                // brief P8j item 1: drag to select on the box (it stays while the grid or the list is made again), before
                // the edge swipes, which ignore what it consumed
                // brief X3: with custom sort the long press drags photos to a new place instead
                val hitAt: (Offset) -> String? = { p -> photoAt(p, ui.listView, gridState, listState) }
                val scrollList: suspend (Float) -> Unit = { if (ui.listView) listState.scrollBy(it) else gridState.scrollBy(it) }
                Box(Modifier.weight(1f).fillMaxHeight().then(if (ui.sort.isCustom) Modifier.reorderDrag(ui, a, reorder, hitAt, scrollList)
                    else Modifier.dragSelect(ui, a, hitAt, scrollList)).then(if (!wide) Modifier.edgeDrawerSwipe(ui, a, drawers) else Modifier).navGestures(ui, a, wide)) {
                    val quick: (LibraryImage) -> Unit = { sheet = LtSheet.Quick(it.key) }
                    if (ui.listView) PhotoRows(ui, a, listState, thumbnail, quick, reorder.value) else Grid(ui, a, gridState, thumbnail, quick, reorder.value)
                    if (perRow && !ui.listView) PerRowPopup(ui, a) { perRow = false }
                }
                if (wide) Column(Modifier.width(DtTheme.sizes.drawerWidth).fillMaxHeight().background(c.panel).tourAnchor(TourAnchor.LT_RIGHT)) {
                    RightPanel(ui, a, { sheet = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
                }
            }
            // brief P8f item 4: the first time multi-select is on, the hint says how it works (once)
            if (ui.selectHint && ui.sel.multiActive) DtText(stringResource(R.string.lt_hint_multi),
                DtTheme.type.small, c.accent, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
                    .semantics { contentDescription = "selection hint" }, maxLines = 2)
            ui.busy?.let { b -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Line(b, Modifier.semantics { contentDescription = "lighttable busy" }) }
                if (ui.stoppable) DtTextButton(stringResource(R.string.lt_stop), a.onStop, compact = true)
            } }
            // brief P11b: a swipe across the bottom bar does what settings › gestures says ("bottom bar")
            Box(Modifier.fillMaxWidth().barDrawerSwipe(ui, a, drawers, top = false, wide = wide)) {
                BottomBar(ui, a, { filterInDrawer = false; perRow = false; sheet = it }, perRow, { perRow = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
            }
        }
        if (!wide) {
            // brief P11c: composed while open or sliding (the shown amount is read in the drawing step, not here)
            if (ui.leftOpen || drawers.leftShown) Drawer(true, drawers, ui, a) { LeftPanel(ui, a, fromPanel) }
            if (ui.rightOpen || drawers.rightShown) Drawer(false, drawers, ui, a) {
                RightPanel(ui, a, { sheet = it }) { pendingDelete = it; sheet = LtSheet.Confirm }
            }
        }
        ui.preview?.let { p ->
            FullPreview(p, ui, a, fullPicture ?: thumbnail, onPage = { previewed = it }, onInfo = { sheet = LtSheet.Info(it) }) { a.onPreview(null) }
        }
        (quickSheet?.let { LtSheet.Quick(it) } ?: sheet)?.let { s -> Sheets(s, ui, a, pendingDelete, { sheet = it }, filterInDrawer) { sheet = null } }
        ui.deleteResult?.let { DeleteResultSheet(it, a, thumbnail) }
        ui.snackbar?.let { t ->
            LaunchedEffect(t) { kotlinx.coroutines.delay(SNACKBAR_MS); a.onSnackbarDone() }
            Snackbar(t, Modifier.align(Alignment.BottomCenter).padding(bottom = DtTheme.sizes.bottomTabs + DtTheme.space.s2))
        }
    }
}

/** Brief P8i item 4: how long the snackbar stays */
private const val SNACKBAR_MS = 4000L

// ------------------------------------------------------------------ header, filter bar, bottom bar

@Composable
private fun Header(ui: LighttableUi, a: LighttableActions, wide: Boolean, drawers: Drawers, openSheet: (LtSheet) -> Unit, confirmDelete: (List<LibraryImage>) -> Unit) {
    val c = DtTheme.colors
    // brief P11b: a swipe across the header does what settings › gestures says ("top bar")
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.lighttableHeader)
        .barDrawerSwipe(ui, a, drawers, top = true, wide = wide)
        .padding(horizontal = DtTheme.space.s1),
        verticalAlignment = Alignment.CenterVertically) {
        // P9g (owner, as LightPhotoLibrary): every selection command is in the bottom bar (ActionBar: ✕, the count and the
        // actions); the header stays as it is while photos are selected
        run {
            if (!wide) DtIconButton(DtIcon.Collections, "left panel", if (ui.leftOpen) c.accent else c.text, { a.onLeft(!ui.leftOpen) }, Modifier.tourAnchor(TourAnchor.LT_LEFT))
            // brief P8d item 10: the current view in the accent (the shared tab mark)
            // owner, 10 Dec 2026: the words stay put when switching: the darkroom's header has the same widths around them
            DtViewSwitch(darkroom = false, onLighttable = {}, onDarkroom = a.onDarkroom, Modifier.weight(1f).tourAnchor(TourAnchor.LT_SWITCH), darkroomEnabled = ui.canDarkroom,
                onOther = { openSheet(LtSheet.OtherViews) })
            DtIconButton(DtIcon.Settings, "settings", c.text, a.onSettings, Modifier.tourAnchor(TourAnchor.LT_SETTINGS))
        }
        if (!wide) DtIconButton(DtIcon.ImageInfo, "right panel", if (ui.rightOpen) c.accent else c.text, { a.onRight(!ui.rightOpen) }, Modifier.tourAnchor(TourAnchor.LT_RIGHT))
    }
}

/**
 * Brief P8h item 2: the activity strip under the header while LightPhotoLibrary transfers run: a thin bar and one short
 * line; a tap opens the left panel on the LightPhotoLibrary module.
 */
@Composable
private fun ActivityStrip(s: LplStrip, a: LighttableActions) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = a.onLplStrip).semantics { contentDescription = "LightPhotoLibrary activity" }) {
        ThinBar(s.fraction)
        DtText(s.line, DtTheme.type.small, c.textMuted, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 1)
    }
}

/** Brief P8h: a thin progress bar in the accent; [fraction] null: an even half-tone bar (the amount is not known). */
@Composable
private fun ThinBar(fraction: Float?, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Box(modifier.fillMaxWidth().height(DtTheme.sizes.border * 2).background(c.raised)) {
        Box(Modifier.fillMaxWidth(fraction?.coerceIn(0f, 1f) ?: 1f).fillMaxHeight().background(if (fraction == null) c.textMuted else c.accent))
    }
}

/**
 * Brief P8i item 4: what a delete left, as a sheet: "Deleted 5 photos. 2 were not deleted:", each photo with its thumbnail
 * and why, then "sync them first" and "delete anyway" (asks once more) for unsynced edits, and "keep them". After "sync
 * them first" finished ([DeleteResult.syncedAgain]): "delete them" / "keep them".
 */
@Composable
private fun BoxScope.DeleteResultSheet(r: DeleteResult, a: LighttableActions, thumbnail: @Composable (LibraryImage, Modifier) -> Unit) {
    val c = DtTheme.colors
    var sure by remember(r) { mutableStateOf(false) }
    Sheet(if (sure) stringResource(R.string.lt_delete_anyway_q, photos(r.unsynced.size)) else r.headline, a.onDeleteResultDismiss, DtTheme.sizes.formMaxWidth, footer = {
        Column(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            when {
                sure -> {
                    DtTextButton(stringResource(R.string.lt_delete_anyway), { sure = false; a.onDeleteAnyway() }, Modifier.fillMaxWidth(), icon = DtIcon.Trash, destructive = true)
                    DtTextButton(stringResource(R.string.lt_cancel), { sure = false }, Modifier.fillMaxWidth())
                }
                r.syncedAgain -> {
                    DtTextButton(if (r.left.size == 1) stringResource(R.string.lt_delete_it) else stringResource(R.string.lt_delete_them), a.onDeleteAgain, Modifier.fillMaxWidth(), icon = DtIcon.Trash, destructive = true)
                    DtTextButton(if (r.left.size == 1) stringResource(R.string.lt_keep_it) else stringResource(R.string.lt_keep_them), a.onDeleteResultDismiss, Modifier.fillMaxWidth())
                }
                else -> {
                    if (r.unsynced.isNotEmpty()) {
                        DtTextButton(stringResource(R.string.lt_sync_first), a.onDeleteSyncFirst, Modifier.fillMaxWidth())
                        DtTextButton(stringResource(R.string.lt_delete_anyway), { sure = true }, Modifier.fillMaxWidth(), destructive = true)
                    }
                    DtTextButton(stringResource(R.string.lt_keep_them), a.onDeleteResultDismiss, Modifier.fillMaxWidth())
                }
            }
        }
    }) {
        if (sure) Note(stringResource(R.string.lt_unsynced_lost))
        for (l in r.left) Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.hair).semantics { contentDescription = "not deleted ${l.photo.fileName}" },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            Box(Modifier.size(DtTheme.sizes.versionThumbWidth, DtTheme.sizes.versionThumbHeight).clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
                .background(c.thumbCell)) { thumbnail(l.photo, Modifier.fillMaxSize()) }
            Column(Modifier.weight(1f)) {
                DtText(l.photo.fileName + if (l.photo.version > 0) " · version ${l.photo.version}" else "", DtTheme.type.label, c.textStrong, maxLines = 1)
                if (!r.syncedAgain) DtText(l.reason, DtTheme.type.small, c.textMuted, maxLines = 2)
            }
        }
    }
}

/** Brief P8i item 4: a short note over the bottom bar (no action: a delete cannot be undone). */
@Composable
private fun Snackbar(text: String, modifier: Modifier) {
    val c = DtTheme.colors
    Box(modifier.padding(horizontal = DtTheme.space.page).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.raised)
        .padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2).semantics { contentDescription = "snackbar" }) {
        DtText(text, DtTheme.type.label, c.textStrong, maxLines = 2)
    }
}

/** Brief P8h item 3: photos arrived outside the current collection: "show them" / "not now". */
@Composable
private fun ArrivedBanner(text: String, a: LighttableActions) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().background(c.raised).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "arrived banner" }, verticalAlignment = Alignment.CenterVertically) {
        DtText(text, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 3)
        DtTextButton(stringResource(R.string.lt_show_them), a.onLplShowArrived, compact = true)
        DtTextButton(stringResource(R.string.lt_not_now), a.onArrivedDismiss, compact = true)
    }
}

/**
 * Brief P8d item 3 / P8f item 1: the filter pill's words: the rating rule, then the colour labels, then the other rules that
 * are on and set ("★3+ · red, blue · raw"); "all" for desktop's default (all except rejected, nothing else).
 */
fun filterWords(f: Filters): String = filterSummary(f) { r ->
    when (r) {
        RatingFilter.AllExceptRejected -> allWord()
        RatingFilter.All -> Dt10n.tr("all + rejected")
        RatingFilter.RejectedOnly -> Dt10n.tr("rejected")
        RatingFilter.UnstarredOnly -> Dt10n.tr("not rated")
        is RatingFilter.AtLeast -> "★${r.stars}+"
        is RatingFilter.Range -> r.label
    }
}

private fun filterSummary(f: Filters, ratingWord: (RatingFilter) -> String): String {
    val parts = ArrayList<String>()
    if (f.rating != RatingFilter.AllExceptRejected) parts += ratingWord(f.rating)
    val labels = (0..4).filter { f.labels and (1 shl it) != 0 }.map { Dt10n.tr(LABEL_NAMES[it]) }
    if (labels.isNotEmpty()) parts += labels.joinToString(if (f.allLabels) " & " else ", ")
    for (r in f.rules) if (r.on && r.value.isNotBlank()) when (r.prop) {
        FilterProp.RATING, FilterProp.COLOR_LABEL -> Unit
        FilterProp.FILE_TYPE -> parts += fileTypeWord(r.value)
        FilterProp.TEXT -> parts += "\"${r.value.trim()}\""
        FilterProp.ISO -> parts += "ISO ${r.value}"
        // brief X3: the range filters in their units, the states in darktable's words
        FilterProp.APERTURE, FilterProp.EXPOSURE, FilterProp.FOCAL_LENGTH, FilterProp.EXPOSURE_BIAS -> parts += rangeWords(r.prop.kind!!, r.value)
        FilterProp.HISTORY, FilterProp.GROUPING, FilterProp.MODULE_ORDER -> parts += ruleWord(r.prop.kind!!, r.value)
        else -> parts += r.value
    }
    return parts.joinToString(" · ").ifEmpty { allWord() }
}

/** the word for "everything" in the filter and rule values: darktable's own, never compared as text elsewhere */
fun allWord(): String = Dt10n.tr("all")

/** brief P8f item 1: the file type filter's values in words */
fun fileTypeWord(v: String) = when (v) { FilterRule.FILE_RAW -> "raw"; FilterRule.FILE_NON_RAW -> Dt10n.tr("non-raw"); "" -> allWord(); else -> v }

/** Brief P8d item 3: the sort pill's words: the first level and its direction, "…" when there are more. */
fun sortWords(s: Sort): String =
    s.levels.first().let { Dt10n.tr(it.key.label) + if (it.descending) " ↓" else " ↑" } + if (s.levels.size > 1) " …" else ""

/** Brief P8e item 1: the filter pill's short words for the bottom bar ("✕" is darktable's rejected mark, as on the tiles). */
fun filterShort(f: Filters): String = filterSummary(f) { r ->
    fun w(n: Int) = when { n < 0 -> "✕"; n == 0 -> AppText.or(R.string.lt_unrated, "unrated"); else -> "★$n" }
    when (r) {
        RatingFilter.AllExceptRejected -> allWord()
        RatingFilter.All -> AppText.or(R.string.lt_unrated_all, "all + ✕")
        RatingFilter.RejectedOnly -> AppText.or(R.string.lt_rejected_only, "✕ only")
        RatingFilter.UnstarredOnly -> AppText.or(R.string.lt_unrated, "unrated")
        is RatingFilter.AtLeast -> "★${r.stars}+"
        is RatingFilter.Range -> if (r.min == r.max) w(r.min) else "${w(r.min)}–${w(r.max)}"
    }
}

/** Brief P8e item 1: the sort pill's short words: the direction first, so it survives shortening ("↑ capture time"). */
fun sortShort(s: Sort): String =
    s.levels.first().let { (if (it.descending) "↓ " else "↑ ") + Dt10n.tr(it.key.label) } + if (s.levels.size > 1) " …" else ""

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
 * Brief P8g item 4: the summary line over the tab bar: the count, the filter's short words (left out while nothing is
 * filtered) and the sort ("17 of 17 · ★3+ · raw · filename ↑"); with a selection, "n selected of m" first.
 */
fun lighttableSummary(shown: Int, inCollection: Int, selected: Int, filters: Filters, sort: Sort): String = listOfNotNull(
    if (selected > 0) "$selected selected of $shown" else "$shown of $inCollection",
    filterShort(filters).takeIf { it != allWord() },
    sortWords(sort),
).joinToString(" · ")

/**
 * Brief P8g item 4: the filter tab's badge: the rules that are on and narrow the collection (desktop's default rating
 * rule, "all except rejected", and an "all" rating do not count).
 */
fun activeFilterRules(f: Filters): Int = f.rules.count { r ->
    r.on && when (r.prop) {
        FilterProp.RATING -> r.rating != RatingFilter.AllExceptRejected && r.rating != RatingFilter.All
        FilterProp.COLOR_LABEL -> r.labels != 0
        else -> r.value.isNotBlank()
    }
}

/** Brief P8g item 4: one tab of the bar: its icon above a short label, a quarter of the width; [badge] > 0 adds a count. */
@Composable
private fun RowScope.BarTab(icon: DtIcon, label: String, description: String, onClick: () -> Unit, accent: Boolean = false,
                            enabled: Boolean = true, badge: Int = 0, destructive: Boolean = false) {
    val c = DtTheme.colors
    val tint = when { !enabled -> c.textDisabled; destructive -> c.destructive; accent -> c.accent; else -> c.text }
    Column(
        Modifier.weight(1f).fillMaxHeight().clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box {
            DtIconImage(icon, null, tint, DtTheme.sizes.icon)
            if (badge > 0) DtText("$badge", DtTheme.type.small, c.bg,
                Modifier.align(Alignment.TopEnd).offset(x = DtTheme.space.s2, y = -DtTheme.space.hair).clip(CircleShape).background(c.accent)
                    .padding(horizontal = DtTheme.space.hair).semantics { contentDescription = "active filter rules $badge" })
        }
        DtText(label, DtTheme.type.small, tint, Modifier.padding(top = DtTheme.space.hair))
    }
}

/**
 * Brief P8g item 4 (option C): the lighttable's bottom bar: one muted summary line, shortened at a word, and equal
 * tabs: layout (grid ↔ list, in the accent), filter (with the number of active rules), sort, "n / row" (a small − n +
 * popup). The "select" tab was removed (owner, 9 Dec). Same height (`size.bottomTabs`) as the darkroom's bottom tabs.
 */
@Composable
private fun BottomBar(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, perRowOpen: Boolean, onPerRow: (Boolean) -> Unit,
                      confirmDelete: (List<LibraryImage>) -> Unit = {}) {
    // P9g: a photo selected by a single tap shows the actions at once (not only in multi-select)
    if (ui.selection.isNotEmpty()) { ActionBar(ui, a, open, confirmDelete); return }
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchor.LT_BAR).semantics { contentDescription = "lighttable bottom bar" }) {
        Divider()
        WordFitText(lighttableSummary(ui.rows.size, ui.inCollection, ui.selection.size, ui.filters, ui.sort), DtTheme.type.small, c.textMuted,
            Modifier.fillMaxWidth().padding(start = DtTheme.space.page, end = DtTheme.space.page, top = DtTheme.space.s1)
                .semantics { contentDescription = "lighttable count" })
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.bottomTabs).padding(horizontal = DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
            val list = ui.listView
            BarTab(if (list) DtIcon.ViewList else DtIcon.ViewGrid, if (list) stringResource(R.string.lt_list) else Dt10n.tr("grid"), if (list) "show as grid" else "show as list",
                { onPerRow(false); a.onListView(!list) }, accent = true)
            BarTab(DtIcon.Filter, Dt10n.tr("filter"), "filter ${filterWords(ui.filters)}", { open(LtSheet.Filter) }, badge = activeFilterRules(ui.filters))
            BarTab(DtIcon.Sort, Dt10n.tr("sort"), "sort ${ui.sort.describe()}", { open(LtSheet.Sort) })
            BarTab(DtIcon.PerRow, stringResource(R.string.lt_per_row, ui.columns), if (list) "per row, grid only" else "columns ${ui.columns}",
                { onPerRow(!perRowOpen) }, enabled = !list)
            // owner (9 Dec): no "select" tab; a long press (drag to select, or "select" in its sheet) starts multi-select
        }
    }
}

/**
 * Brief P8j item 4 (as LightPhotoLibrary's phone selection): while photos are selected the tab bar is replaced by the
 * actions on them, full-height equal buttons: "rating & tags" (the quick sheet), "delete…" (destructive), "open" (only
 * with exactly one photo selected: the darkroom) and "more" (select all / none, actions on selection…, the other bulk
 * actions). Same height as the tab bar.
 */
@Composable
private fun ActionBar(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, confirmDelete: (List<LibraryImage>) -> Unit) {
    val chosen = ui.rows.filter { it.key in ui.selection }
    val c = DtTheme.colors
    val n = ui.selection.size
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchor.LT_SELECTION).semantics { contentDescription = "selection action bar" }) {
        Divider()
        // P9g: the count where the summary line is (the header no longer changes while photos are selected)
        DtText(pluralStringResource(R.plurals.lt_n_selected, n, n), DtTheme.type.small, c.textStrong,
            Modifier.fillMaxWidth().padding(start = DtTheme.space.page, end = DtTheme.space.page, top = DtTheme.space.s1)
                .semantics { contentDescription = "selection count $n" }, maxLines = 1)
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.bottomTabs).padding(horizontal = DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
            // P9g (owner): ✕ clears the selection, here with the other selection commands (it ends multi-select too)
            // brief P11g: the buttons and their order come from settings › look › selection bar; "more" always ends it
            for (act in ui.selectionBar.actions) {
                // "open" only for one photo, as before; the others are shown greyed when they cannot run
                if (act == app.dtandroid.darkroom.SelectionAction.OPEN && chosen.size != 1) continue
                BarTab(act.icon(), act.text(), act.barDescription(), { runSelection(act, ui, a, open, confirmDelete) },
                    enabled = selectionEnabled(act, ui), destructive = act == app.dtandroid.darkroom.SelectionAction.DELETE)
            }
            BarTab(DtIcon.More, stringResource(R.string.lt_more), "more actions on the selection", { open(LtSheet.SelectionMenu) })
        }
    }
}

/** Brief P8g item 4: the "n / row" popup over the grid's lower right corner: − n +; a tap beside it closes it. */
@Composable
private fun BoxScope.PerRowPopup(ui: LighttableUi, a: LighttableActions, close: () -> Unit) {
    val c = DtTheme.colors
    Box(Modifier.matchParentSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close)
        .semantics { contentDescription = "close per row" })
    Row(
        Modifier.align(Alignment.BottomEnd).padding(DtTheme.space.s2).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.panel)
            .border(DtTheme.sizes.border, c.border, RoundedCornerShape(DtTheme.sizes.radiusControl)).padding(DtTheme.space.s1)
            .semantics { contentDescription = "per row popup" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
    ) {
        DtTextButton("−", { a.onColumns((ui.columns - 1).coerceAtLeast(LighttableUi.MIN_COLUMNS)) }, compact = true, enabled = ui.columns > LighttableUi.MIN_COLUMNS)
        DtText("${ui.columns}", DtTheme.type.label, c.textStrong, Modifier.padding(horizontal = DtTheme.space.s2))
        DtTextButton("+", { a.onColumns((ui.columns + 1).coerceAtMost(LighttableUi.MAX_COLUMNS)) }, compact = true, enabled = ui.columns < LighttableUi.MAX_COLUMNS)
    }
}

// ------------------------------------------------------------------ grid

@Composable
private fun Grid(ui: LighttableUi, a: LighttableActions, state: LazyGridState, thumbnail: @Composable (LibraryImage, Modifier) -> Unit,
                 quick: (LibraryImage) -> Unit = {}, reorder: LtReorder? = null) {
    val c = DtTheme.colors
    if (ui.rows.isEmpty() && ui.arriving.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(DtTheme.space.page), verticalArrangement = Arrangement.Center) {
            DtText(if (ui.inCollection == 0) stringResource(R.string.lt_empty_collection) else stringResource(R.string.lt_empty_filters), DtTheme.type.label, c.textMuted, maxLines = 3)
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
        itemsIndexed(ui.rows, key = { _, r -> r.key }) { i, r ->
            // brief P13a: the tour's "photos" stop points at the first tile
            ReorderMark(r.key, reorder) { Cell(r, ui, a, thumbnail, quick, first = i == 0) }
        }
        // brief P8h item 2: photos still arriving from LightPhotoLibrary
        itemsIndexed(ui.arriving, key = { i, t -> "arriving#$i#${t.label}" }) { _, t -> ArrivingCell(t) }
    }
}

/**
 * Brief P8i item 1: drag to select, as Android's gallery apps, while a long press is set to "select": hold a photo still
 * for the long-press time and it is selected (multi-select starts); without lifting, dragging over other photos selects
 * the range from the first one ([LtDrag]); near the top or bottom edge the list scrolls by itself. A finger that moves
 * before the long press is a scroll, as before; a second finger ends the drag (the pinch takes over). The events are
 * watched before the grid and its cells see them ([PointerEventPass.Initial]) and consumed only once the drag runs, so
 * the cell's tap does not fire on lifting and the grid does not scroll. [keyAt]: the photo's key at a point of the list;
 * [scrollBy]: scroll it.
 *
 * Brief P8j item 1: on the phone the drag selected nothing after the long press. This handler now sits on the box that
 * holds the grid or the list (it stays when the grid or list is made again), and a drag under way is kept outside the
 * gesture's coroutine ([DragRun]): when the handler is restarted in the middle of the gesture (Compose restarts a
 * pointer handler on a density or view-configuration change, and a restarted handler only sees moves, never the down),
 * the same finger carries on the drag instead of being ignored until it is lifted.
 *
 * P10h (owner): once multi-select is on, a swipe that starts on a photo and goes sideways selects at once, without a new
 * long press, as gallery apps do in their selection mode; an up or down swipe still scrolls.
 */
@Composable
private fun Modifier.dragSelect(ui: LighttableUi, a: LighttableActions, keyAt: (Offset) -> String?, scrollBy: suspend (Float) -> Unit): Modifier {
    val now by rememberUpdatedState(ui)
    val act by rememberUpdatedState(a)
    val hit by rememberUpdatedState(keyAt)
    val scroll by rememberUpdatedState(scrollBy)
    val haptic = LocalHapticFeedback.current
    val edgeDp = DtTheme.sizes.dragScrollEdge
    val speedDp = DtTheme.sizes.dragScrollSpeed
    val held = remember { DragHolder() }
    return pointerInput(Unit) {
        coroutineScope {
            awaitEachGesture {
                val first = awaitPointerEvent(PointerEventPass.Initial)
                // a drag under way when the handler was restarted: the same finger, still down, carries on
                val resumed = held.run?.takeIf { r -> first.changes.any { it.id == r.pointer && it.pressed } }
                val run: DragRun
                if (resumed != null) run = resumed
                else {
                    held.run = null
                    // P10h: already in multi-select, a sideways swipe starting on a photo selects at once (no long press)
                    val swipeOk = now.sel.multiActive
                    if (now.longPress != app.dtandroid.darkroom.LongPressAction.SELECT && !swipeOk) return@awaitEachGesture
                    val down = first.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return@awaitEachGesture
                    if (first.changes.count { it.pressed } > 1) return@awaitEachGesture
                    val slop = viewConfiguration.touchSlop
                    var swipeAt: Offset? = null
                    // the long press: the one finger stays down and still for the long-press time
                    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id }
                            if (ch == null || !ch.pressed || ch.isConsumed || ev.changes.count { it.pressed } > 1) break
                            val d = ch.position - down.position
                            if (d.getDistance() > slop) {
                                if (swipeOk && LtDrag.isSideways(d.x, d.y)) { swipeAt = ch.position; ch.consume() }
                                break
                            }
                        }
                        true
                    }
                    val swipe = swipeAt
                    if (ended != null && swipe == null) return@awaitEachGesture
                    if (swipe == null && now.longPress != app.dtandroid.darkroom.LongPressAction.SELECT) return@awaitEachGesture
                    val u = now
                    val start = hit(down.position)?.takeIf { k -> u.rows.any { it.key == k } } ?: return@awaitEachGesture
                    val drag = u.sel.dragStart(u.rows.map { it.key }, start)
                    run = DragRun(down.id, drag, start, swipe ?: down.position)
                    held.run = run
                    u.rows.firstOrNull { it.key == start }?.let { act.onTap(it) }
                    drag.at(start).let { act.onSelect(it.keys, it.multi) }
                    if (swipe == null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    else hit(swipe)?.takeIf { it != start && it in drag.order }?.let { k -> run.last = k; drag.at(k).let { act.onSelect(it.keys, it.multi) } }
                }
                fun over(p: Offset) {
                    val k = hit(p) ?: return
                    if (k == run.last || k !in run.drag.order) return
                    run.last = k
                    run.drag.at(k).let { act.onSelect(it.keys, it.multi) }
                }
                val edge = edgeDp.toPx(); val speed = speedDp.toPx()
                val auto = launch {
                    while (isActive) {
                        val v = LtDrag.edgeSpeed(run.pos.y, size.height.toFloat(), edge, speed)
                        if (v != 0f) { scroll(v); over(run.pos) }
                        delay(AUTO_SCROLL_FRAME_MS)
                    }
                }
                try {
                    var ev = if (resumed != null) first else null
                    while (true) {
                        val e = ev ?: awaitPointerEvent(PointerEventPass.Initial)
                        ev = null
                        val ch = e.changes.firstOrNull { it.id == run.pointer }
                        if (e.changes.count { it.pressed } > 1) break
                        e.changes.forEach { it.consume() }
                        if (ch == null || !ch.pressed) break
                        run.pos = ch.position
                        over(run.pos)
                    }
                    held.run = null   // lifted (or a second finger): the drag is over; a restart keeps it (no finally)
                } finally { auto.cancel() }
            }
        }
    }
}

/** Brief P8j item 1: a drag to select under way, kept outside the gesture's coroutine (see [dragSelect]). */
private class DragRun(val pointer: PointerId, val drag: LtDrag, var last: String, var pos: Offset)

private class DragHolder { var run: DragRun? = null }

/** Brief P8j item 1: the key of the photo at [p] (the box's coordinates: the grid or list fills it), or null. */
private fun photoAt(p: Offset, list: Boolean, grid: LazyGridState, rows: LazyListState): String? =
    if (list) rows.layoutInfo.visibleItemsInfo.firstOrNull { p.y >= it.offset && p.y < it.offset + it.size }?.key as? String
    else grid.layoutInfo.visibleItemsInfo.firstOrNull {
        p.x >= it.offset.x && p.x < it.offset.x + it.size.width && p.y >= it.offset.y && p.y < it.offset.y + it.size.height
    }?.key as? String

/** Brief P8i item 1: the auto-scroll's step while dragging near an edge (about one frame) */
private const val AUTO_SCROLL_FRAME_MS = 16L

/** Brief P8e item 3: item [i] is shown whole in the grid (not cut at the top or bottom edge). */
private fun LazyGridState.wholeVisible(i: Int): Boolean = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.let {
    it.offset.y >= layoutInfo.viewportStartOffset && it.offset.y + it.size.height <= layoutInfo.viewportEndOffset
} == true

private fun LazyListState.wholeVisible(i: Int): Boolean = layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.let {
    it.offset >= layoutInfo.viewportStartOffset && it.offset + it.size <= layoutInfo.viewportEndOffset
} == true

/**
 * A photo's taps, the same in the grid and the list. Brief P8f item 4 (desktop's model, [LtSelection]): a tap selects only
 * that photo, a tap on the selected photo or a double tap opens it; in multi-select a tap toggles. Brief P8f item 5: a long
 * press opens the quick rating and tagging sheet ([quick]).
 */
@Composable
private fun Modifier.photoClicks(r: LibraryImage, ui: LighttableUi, a: LighttableActions, quick: (LibraryImage) -> Unit): Modifier {
    val selected = r.key in ui.selection
    fun go(t: Pair<LtSelection, Boolean>) {
        val (s, open) = t
        if (s != ui.sel) a.onSelect(s.keys, s.multi)
        if (open) a.onOpen(r)
    }
    return combinedClickable(
        onClick = { a.onTap(r); go(ui.sel.tap(r.key)) },
        // in multi-select a second tap is a toggle, not half of a double tap
        onDoubleClick = if (ui.sel.multiActive) null else ({ a.onTap(r); go(ui.sel.doubleTap(r.key)) }),
        // brief P8i item 2: with "select" the grid's drag selection takes the long press (dragSelect); else per the setting
        // brief X3: with custom sort the long press picks the photo up (reorderDrag)
        onLongClick = if (ui.sort.isCustom) null else when (ui.longPress) {
            app.dtandroid.darkroom.LongPressAction.SELECT -> null
            app.dtandroid.darkroom.LongPressAction.QUICK -> ({ a.onTap(r); quick(r) })
            // P12b: the full-screen preview from this photo (over the selection when it is part of one)
            app.dtandroid.darkroom.LongPressAction.PREVIEW -> ({
                LtPreview.start(ui.rows.map { it.key }, if (r.key in ui.selection) ui.selection else emptySet(), r.key)?.let(a.onPreview)
            })
            app.dtandroid.darkroom.LongPressAction.ACTIONS -> ({
                a.onTap(r)
                val sel = if (ui.sel.multiActive && r.key in ui.selection) ui.sel else LtSelection(setOf(r.key))
                if (sel != ui.sel) a.onSelect(sel.keys, sel.multi)
                if (RightModule.ACTIONS !in ui.rightModules) a.onRightModule(RightModule.ACTIONS)
                a.onRight(true)
            })
        },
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
    Row(modifier.clipToBounds(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        if (r.edited) Badge("edited", Modifier.semantics { contentDescription = "edited ${r.fileName}" })
        if (r.version > 0) Badge("v${r.version}")
        if (r.key in ui.lplWaiting) Box(
            Modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.thumbOverlay).padding(horizontal = DtTheme.space.hair)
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
    DtText(text, DtTheme.type.small, DtTheme.colors.textStrong, modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
        .background(DtTheme.colors.thumbOverlay).padding(horizontal = DtTheme.space.hair))
}

/**
 * A photo's tile. Brief P8e item 4: three bands: the badge chips on top, the image area, the stars and labels below; the
 * picture is fitted into the image area, centred and letterboxed (it never runs under the stars). Without overlays the
 * image area is the whole tile.
 */
@Composable
private fun Cell(r: LibraryImage, ui: LighttableUi, a: LighttableActions, thumbnail: @Composable (LibraryImage, Modifier) -> Unit,
                 quick: (LibraryImage) -> Unit, first: Boolean = false) {
    val c = DtTheme.colors
    val selected = r.key in ui.selection
    Column(
        (if (first) Modifier.tourAnchor(TourAnchor.LT_PHOTO) else Modifier).fillMaxWidth().aspectRatio(1f).background(groundOf(r, ui, c.thumbCell))
            .photoClicks(r, ui, a, quick).selectionRim(selected).padding(DtTheme.sizes.thumbGap),
    ) {
        if (ui.showOverlays) Badges(r, ui, Modifier.fillMaxWidth().height(DtTheme.sizes.cellOverlay))
        val frame = DtTheme.shapes.thumbFrame
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().alpha(if (r.rating < 0) DtTheme.alpha.rejected else 1f)
            .semantics { contentDescription = "image area ${r.fileName}" }, contentAlignment = Alignment.Center) {
            if (frame == "instant") InstantFrame(r) { thumbnail(r, it) } else thumbnail(r, Modifier.fillMaxSize())
            // brief P12c: the grade skin's gel: a see-through tag in the grade colour of the rating (0 stars: grade 00)
            if (frame == "gel" && r.rating >= 0) Box(Modifier.align(Alignment.TopStart).padding(DtTheme.space.hair).size(DtTheme.space.s4)
                .clip(RoundedCornerShape(DtTheme.sizes.radiusMark))
                .background(c.grade[r.rating.coerceIn(0, c.grade.size - 1)].copy(alpha = GEL_ALPHA))
                .semantics { contentDescription = "grade ${r.rating} of ${r.fileName}" })
            if (selected && ui.sel.multiActive) CheckCircle(Modifier.align(Alignment.TopEnd).padding(DtTheme.space.hair))
            // brief P11h (owner): the photo open in the darkroom says so on its tile, unlike a selected one
            if (r.key == ui.darkroomKey) DarkroomBadge(Modifier.align(Alignment.BottomStart).padding(DtTheme.space.hair))
        }
        if (ui.showOverlays) Row(Modifier.fillMaxWidth().height(DtTheme.sizes.cellOverlay).padding(horizontal = DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically) {
            DtText(stars(r.rating), DtTheme.type.small, if (r.rating < 0) c.textStrong else c.star, Modifier.weight(1f)
                .semantics { contentDescription = "rating ${r.rating} of ${r.fileName}" })
            for (n in 0..4) if (r.colorLabels and (1 shl n) != 0)
                Box(Modifier.padding(start = DtTheme.space.hair).size(DtTheme.sizes.labelDot).clip(CircleShape).background(c.label(n)))
        }
    }
}

/** Brief P12c: how much of the grade colour a gel tag lets through (the photo shows under it) */
private const val GEL_ALPHA = 0.75f

/**
 * Brief P12c, the instant skin: the photo in an instant-film frame (`color.thumbFrame`): a narrow edge on three sides and
 * the wide bottom edge with the file's name handwritten (`type.caption`, `color.thumbFrameInk`).
 */
@Composable
private fun InstantFrame(r: LibraryImage, picture: @Composable (Modifier) -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).background(c.thumbFrame)
        .padding(start = DtTheme.space.s1, top = DtTheme.space.s1, end = DtTheme.space.s1)) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) { picture(Modifier.fillMaxSize()) }
        DtText(r.fileName.substringBeforeLast('.'), DtTheme.type.caption, c.thumbFrameInk,
            Modifier.fillMaxWidth().height(DtTheme.space.s5).padding(horizontal = DtTheme.space.hair), maxLines = 1)
    }
}

/** Brief P8h item 2: a tile of a photo still arriving: its name, and a small bar ("waiting" while queued). */
@Composable
private fun ArrivingCell(t: ArrivingTile) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth().aspectRatio(1f).background(c.thumbCell).padding(DtTheme.space.s1)
        .semantics { contentDescription = "arriving ${t.label}" }, verticalArrangement = Arrangement.Center) {
        DtText(t.label, DtTheme.type.small, c.textMuted, Modifier.fillMaxWidth(), middle = true)
        if (t.fraction != null) ThinBar(t.fraction, Modifier.padding(top = DtTheme.space.s1))
        else DtText(stringResource(R.string.lt_waiting), DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.hair))
    }
}

/**
 * Brief P11h: the mark of the photo open in the darkroom: a pill in the text's colour (not the selection's accent) with the
 * darkroom's pencil and, on a tile, the word "darkroom".
 */
@Composable
private fun DarkroomBadge(modifier: Modifier = Modifier, label: Boolean = true) {
    val c = DtTheme.colors
    Row(modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.textBright)
        .padding(horizontal = DtTheme.space.s1, vertical = DtTheme.space.hair).semantics { contentDescription = "open in the darkroom now" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        DtIconImage(DtIcon.Edit, null, c.bg, DtTheme.sizes.badgeIcon)
        if (label) DtText(Dt10n.tr("darkroom"), DtTheme.type.small, c.bg)
    }
}

/** Brief P8h item 5: the check circle of a selected photo in multi-select. */
@Composable
private fun CheckCircle(modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Box(modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(c.accent).semantics { contentDescription = "checked" },
        contentAlignment = Alignment.Center) { DtIconImage(DtIcon.Check, null, c.bg, DtTheme.sizes.badgeIcon) }
}

/** Brief P8d item 3: the list view: one row per photo with its thumbnail, name, stars, labels and badges. */
@Composable
private fun PhotoRows(ui: LighttableUi, a: LighttableActions, state: LazyListState, thumbnail: @Composable (LibraryImage, Modifier) -> Unit,
                      quick: (LibraryImage) -> Unit, reorder: LtReorder? = null) {
    val c = DtTheme.colors
    if (ui.rows.isEmpty()) { Grid(ui, a, rememberLazyGridState(), thumbnail, quick); return }
    LazyColumn(Modifier.fillMaxSize().semantics { contentDescription = "lighttable list" }, state) {
        items(ui.rows, key = { it.key }) { r -> ReorderMark(r.key, reorder) { Column {
            val selected = r.key in ui.selection
            Row(
                (if (r.key == ui.rows.firstOrNull()?.key) Modifier.tourAnchor(TourAnchor.LT_PHOTO) else Modifier)
                    .fillMaxWidth().height(DtTheme.sizes.listRow).background(groundOf(r, ui, c.bg))
                    .photoClicks(r, ui, a, quick).selectionRim(selected).padding(horizontal = DtTheme.space.page),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
            ) {
                Box(Modifier.size(DtTheme.sizes.listThumb).background(c.thumbCell).alpha(if (r.rating < 0) DtTheme.alpha.rejected else 1f)) {
                    thumbnail(r, Modifier.fillMaxSize())
                    if (selected && ui.sel.multiActive) CheckCircle(Modifier.align(Alignment.TopEnd).padding(DtTheme.space.hair))
                    if (r.key == ui.darkroomKey) DarkroomBadge(Modifier.align(Alignment.BottomStart).padding(DtTheme.space.hair), label = false)
                }
                Column(Modifier.weight(1f)) {
                    DtText(r.fileName + if (r.version > 0) " (v${r.version})" else "", DtTheme.type.label, c.textStrong, middle = true)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                        DtText(stars(r.rating), DtTheme.type.small, if (r.rating < 0) c.textStrong else c.star,
                            Modifier.semantics { contentDescription = "rating ${r.rating} of ${r.fileName}" })
                        for (n in 0..4) if (r.colorLabels and (1 shl n) != 0)
                            Box(Modifier.size(DtTheme.sizes.labelDot).clip(CircleShape).background(c.label(n)))
                    }
                    Badges(r, ui, Modifier.fillMaxWidth())
                }
            }
            Divider()
        } } }
    }
}

/** darktable's stars: ✕ for rejected, ★ for each star, ☆ for the rest. */
fun stars(rating: Int): String = if (rating < 0) "✕" else "★".repeat(rating.coerceIn(0, 5)) + "☆".repeat(5 - rating.coerceIn(0, 5))

// ------------------------------------------------------------------ drawers

// ------------------------------------------------------------------ brief P11c: drawers that follow the finger

/** How long a drawer takes to slide open or shut when let go (or opened by a button). */
private const val DRAWER_MS = 200

/** A drawer let go past this share of its width (or flung) finishes the move; else it goes back. */
private const val DRAWER_COMMIT = 0.25f

/**
 * Brief P11c: the two drawers' shown amounts (0 shut, 1 open), animated; a swipe sets them as the finger moves
 * ([set]) and [end] lets go: the drawer slides the rest of the way and the app is told it is open or shut.
 */
@androidx.compose.runtime.Stable
internal class Drawers(
    val left: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    val right: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    var widthPx = 1f
    var onOpen: (Boolean, Boolean) -> Unit = { _, _ -> }
    val leftShown by androidx.compose.runtime.derivedStateOf { left.value > 0f }
    val rightShown by androidx.compose.runtime.derivedStateOf { right.value > 0f }

    fun anim(isLeft: Boolean) = if (isLeft) left else right
    fun begin() {}
    fun set(isLeft: Boolean, shown: Float) { scope.launch { anim(isLeft).snapTo(shown.coerceIn(0f, 1f)) } }
    fun end(isLeft: Boolean, open: Boolean) {
        scope.launch { anim(isLeft).animateTo(if (open) 1f else 0f, androidx.compose.animation.core.tween(DRAWER_MS)) }
        onOpen(isLeft, open)
    }
}

@Composable
private fun rememberDrawers(ui: LighttableUi, a: LighttableActions, widthPx: Float): Drawers {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val d = remember {
        Drawers(androidx.compose.animation.core.Animatable(if (ui.leftOpen) 1f else 0f), androidx.compose.animation.core.Animatable(if (ui.rightOpen) 1f else 0f), scope)
    }
    val act by rememberUpdatedState(a)
    d.widthPx = widthPx.coerceAtLeast(1f)
    d.onOpen = { l, open -> if (l) act.onLeft(open) else act.onRight(open) }
    // opened or shut by a button, back or a tap outside: slide
    LaunchedEffect(ui.leftOpen) { d.left.animateTo(if (ui.leftOpen) 1f else 0f, androidx.compose.animation.core.tween(DRAWER_MS)) }
    LaunchedEffect(ui.rightOpen) { d.right.animateTo(if (ui.rightOpen) 1f else 0f, androidx.compose.animation.core.tween(DRAWER_MS)) }
    return d
}

/** What a swipe that started somewhere does once its direction is known. */
private sealed interface SwipePlan {
    /** the drawer on [left] follows the finger, opening (or closing) */
    data class Track(val left: Boolean, val opening: Boolean) : SwipePlan
    /** an action at [DtTheme.sizes.gestureSwipe]; true when it did something */
    class Fire(val run: () -> Boolean) : SwipePlan
}

/** The plan for gesture [g] in the lighttable: a closed drawer follows the finger; other actions fire at the distance. */
private fun ltPlan(u: LighttableUi, a: LighttableActions, g: NavGesture, wide: Boolean): SwipePlan? =
    when (u.gestures.action(NavView.LIGHTTABLE, g)) {
        NavAction.NONE -> null
        NavAction.LEFT_PANEL -> if (wide || u.leftOpen) null else SwipePlan.Track(left = true, opening = true)
        NavAction.RIGHT_PANEL -> if (wide || u.rightOpen) null else SwipePlan.Track(left = false, opening = true)
        else -> SwipePlan.Fire { ltGesture(u, a, g, wide) }
    }

/**
 * Brief P11c: one finger swiping from where [startHere] allows: once it moved past the touch slop its direction picks a
 * [SwipePlan] ([plan]; null: the swipe is left alone, a vertical move too). Tracking, the drawer follows the finger and
 * the touch is consumed (no scroll, no tap underneath); let go past [DRAWER_COMMIT] of its width or flung, it finishes.
 */
@Composable
private fun Modifier.drawerSwipe(drawers: Drawers, startHere: (Offset, androidx.compose.ui.unit.IntSize) -> Boolean = { _, _ -> true },
                                 plan: (SwipeDir) -> SwipePlan?): Modifier {
    val min = DtTheme.sizes.gestureSwipe
    val pick by rememberUpdatedState(plan)
    val start by rememberUpdatedState(startHere)
    val haptic = LocalHapticFeedback.current
    return pointerInput(drawers) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!start(down.position, size)) return@awaitEachGesture
            val vt = androidx.compose.ui.input.pointer.util.VelocityTracker()
            vt.addPosition(down.uptimeMillis, down.position)
            var moved = Offset.Zero
            var dir = SwipeDir.NONE
            var mode: SwipePlan? = null
            var fired = false
            fun along(o: Offset) = when (dir) { SwipeDir.LEFT -> -o.x; SwipeDir.RIGHT -> o.x; SwipeDir.UP -> -o.y; SwipeDir.DOWN -> o.y; SwipeDir.NONE -> 0f }
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id }
                if (ch == null || !ch.pressed) break
                if (mode == null && (ev.changes.count { it.pressed } > 1 || ch.isConsumed)) return@awaitEachGesture
                moved += ch.positionChange()
                vt.addPosition(ch.uptimeMillis, ch.position)
                when (val m = mode) {
                    null -> {
                        if (moved.getDistance() < viewConfiguration.touchSlop) continue
                        if (kotlin.math.abs(moved.x) < 2 * kotlin.math.abs(moved.y)) return@awaitEachGesture
                        dir = if (moved.x < 0) SwipeDir.LEFT else SwipeDir.RIGHT
                        val p = pick(dir) ?: return@awaitEachGesture
                        mode = p
                        if (p is SwipePlan.Track) { drawers.begin(); ev.changes.forEach { it.consume() } }
                    }
                    is SwipePlan.Track -> {
                        ev.changes.forEach { it.consume() }
                        val f = (along(moved) / drawers.widthPx).coerceIn(0f, 1f)
                        drawers.set(m.left, if (m.opening) f else 1f - f)
                    }
                    is SwipePlan.Fire -> {
                        if (fired) { ev.changes.forEach { it.consume() }; continue }
                        if (along(moved) >= min.toPx()) {
                            if (!m.run()) return@awaitEachGesture
                            fired = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            ev.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            val m = mode as? SwipePlan.Track ?: return@awaitEachGesture
            val v = vt.calculateVelocity().let { along(Offset(it.x, it.y)) }
            val done = along(moved) > drawers.widthPx * DRAWER_COMMIT || v > min.toPx() * FLING_PER_SWIPE
            drawers.end(m.left, if (m.opening) done else !done)
        }
    }
}

/** A fling: this many swipe distances ([DtTheme.sizes.gestureSwipe]) a second. */
private const val FLING_PER_SWIPE = 5f

/** Brief P11c/P11f: one finger sideways over the photos ("swipe right/left over the photos"), anywhere but the very edges. */
@Composable
private fun Modifier.edgeDrawerSwipe(ui: LighttableUi, a: LighttableActions, drawers: Drawers): Modifier {
    // brief P11f (owner): a sideways swipe works from anywhere over the photos (it did nothing there), not only from a
    // strip by the edges; only the very edges stay Android's back gesture. Up and down still scroll, and a drag to
    // select (which consumes) is never taken: drawerSwipe leaves both alone.
    // In multi-select a sideways swipe on the photos selects them (P10h): then only the old strips by the edges open.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val i = with(density) { DtTheme.sizes.edgeSwipeInset.toPx() }
    val w = with(density) { DtTheme.sizes.edgeSwipeWidth.toPx() }
    val now by rememberUpdatedState(ui)
    return drawerSwipe(drawers, { p, size ->
        p.x >= i && p.x <= size.width - i && (!now.sel.multiActive || p.x <= i + w || p.x >= size.width - i - w)
    }) { d ->
        when (d) {
            SwipeDir.RIGHT -> ltPlan(now, a, NavGesture.EDGE_LEFT, wide = false)
            SwipeDir.LEFT -> ltPlan(now, a, NavGesture.EDGE_RIGHT, wide = false)
            else -> null
        }
    }
}

/** Brief P11c: a swipe across the top bar or the lighttable's bottom bar. */
@Composable
private fun Modifier.barDrawerSwipe(ui: LighttableUi, a: LighttableActions, drawers: Drawers, top: Boolean, wide: Boolean): Modifier {
    val now by rememberUpdatedState(ui)
    return drawerSwipe(drawers) { d -> barGesture(top, d)?.let { ltPlan(now, a, it, wide) } }
}

/**
 * A drawer over the screen, sliding with [drawers]; a tap on the dimmed rest closes it. Brief P11b/P11c: a swipe on it
 * closes it when settings › gestures says so (the opposite swipe, the same one, or either): sideways with one finger the
 * drawer follows the finger; up or down with two fingers it closes at the distance.
 */
@Composable
private fun BoxScope.Drawer(left: Boolean, drawers: Drawers, ui: LighttableUi, a: LighttableActions, content: @Composable () -> Unit) {
    val c = DtTheme.colors
    val panel = if (left) NavAction.LEFT_PANEL else NavAction.RIGHT_PANEL
    val now by rememberUpdatedState(ui)
    val onClose = { if (left) a.onLeft(false) else a.onRight(false) }
    val shown = drawers.anim(left)
    Box(Modifier.matchParentSize()
        .drawerSwipe(drawers) { d -> if (now.gestures.closes(NavView.LIGHTTABLE, panel, d)) SwipePlan.Track(left, opening = false) else null }
        .swipeAcross(vertical = true, anyFingers = true) { d ->
            if ((d == SwipeDir.UP || d == SwipeDir.DOWN) && now.gestures.closes(NavView.LIGHTTABLE, panel, d)) { onClose(); true } else false
        }) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = shown.value }.background(c.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .semantics { contentDescription = "close panel" })
        // brief P8d item 4: on a phone a drawer takes most of the width (`ratio.drawerShare`)
        Column(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).fillMaxWidth(DtTheme.sizes.drawerShare).fillMaxHeight()
            .graphicsLayer { translationX = (1f - shown.value) * size.width * (if (left) -1f else 1f) }
            .background(c.panel).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .semantics { contentDescription = if (left) "left panel" else "right panel" }) { content() }
    }
}

/**
 * Brief P11a/P11b: do what gesture [g] is set to in the lighttable; false when it did nothing. [wide]: the panels are
 * pinned beside the grid (no drawer opens).
 */
private fun ltGesture(u: LighttableUi, a: LighttableActions, g: NavGesture, wide: Boolean): Boolean {
    when (u.gestures.action(NavView.LIGHTTABLE, g)) {
        NavAction.LEFT_PANEL -> if (wide || u.leftOpen) return false else a.onLeft(true)
        NavAction.RIGHT_PANEL -> if (wide || u.rightOpen) return false else a.onRight(true)
        NavAction.SWITCH_VIEW -> if (u.canDarkroom) a.onDarkroom() else return false
        NavAction.SETTINGS -> a.onSettings()
        NavAction.SELECT_ALL -> u.sel.selectAll(u.rows.map { it.key }).let { a.onSelect(it.keys, it.multi) }
        NavAction.SELECT_NONE -> a.onSelect(emptySet(), false)
        NavAction.GRID_LIST -> a.onListView(!u.listView)
        // P12b: the full-screen preview of the selection, else of the photo last tapped, else of the first photo
        NavAction.FULL_PREVIEW -> if (u.preview == null) u.previewFrom()?.let(a.onPreview) ?: return false else return false
        else -> return false
    }
    return true
}

/** Brief P11b: a swipe across the top or the bottom bar: the gesture of that bar and direction. */
private fun barGesture(top: Boolean, dir: SwipeDir): NavGesture? = when (dir) {
    SwipeDir.LEFT -> if (top) NavGesture.TOP_LEFT else NavGesture.BOTTOM_LEFT
    SwipeDir.RIGHT -> if (top) NavGesture.TOP_RIGHT else NavGesture.BOTTOM_RIGHT
    else -> null
}

/**
 * Brief P11a: two fingers on the grid: four swipes (left, right, up, down: at least [DtTheme.sizes.gestureSwipe], with the
 * fingers' distance kept, so a pinch is not one) and a tap, each doing what settings › gestures says. The edge swipes
 * are [edgeDrawerSwipe] since brief P11c. The events are only watched (never consumed).
 */
@Composable
private fun Modifier.navGestures(ui: LighttableUi, actions: LighttableActions, wide: Boolean): Modifier {
    val swipe = DtTheme.sizes.gestureSwipe
    // brief P8j item 1: keyed on nothing (the actions are new at each recomposition and restarted it each time)
    val a by rememberUpdatedState(actions)
    val now by rememberUpdatedState(ui)
    val isWide by rememberUpdatedState(wide)
    val haptic = LocalHapticFeedback.current
    fun fire(g: NavGesture) { if (ltGesture(now, a, g, isWide)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // brief P11a: two fingers: how far their middle moved, how much their distance changed, how long they were down
            var most = 1
            var twoFrom = -1L
            var twoTo = 0L
            var pan = Offset.Zero
            var travel = 0f
            var zoom = 1f
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = ev.changes.count { it.pressed }
                if (pressed == 0) break
                most = maxOf(most, pressed)
                if (pressed == 2) {
                    val t = ev.changes.maxOf { it.uptimeMillis }
                    if (twoFrom < 0) twoFrom = t
                    twoTo = t
                    val p = ev.calculatePan()
                    pan += p
                    travel += p.getDistance()
                    zoom *= ev.calculateZoom()
                }
            }
            if (most != 2 || twoFrom < 0) return@awaitEachGesture
            if (kotlin.math.abs(zoom - 1f) > TWO_SWIPE_ZOOM_TOLERANCE) return@awaitEachGesture
            val swipeG = NavGesture.twoFingerSwipe(pan.x, pan.y, swipe.toPx())
            if (swipeG != null) fire(swipeG)
            else if (travel < viewConfiguration.touchSlop && twoTo - twoFrom < TWO_TAP_MS) fire(NavGesture.TWO_TAP)
        }
    }
}

/**
 * Brief P8g item 1: a drawer module's header band as on desktop: the name (accent, with the accent bar at the left edge,
 * while open), the app's [chip] where the module is not desktop's, then reset and presets icons where the module has
 * those actions (none: no icon), and the chevron (right: closed, down: open). A tap on the band toggles the module.
 */
@Composable
private fun ModuleHeader(label: String, open: Boolean, onToggle: () -> Unit, onReset: (() -> Unit)? = null,
                         onPresets: (() -> Unit)? = null, chip: String? = null, onHelp: (() -> Unit)? = null, helpOn: Boolean = false,
                         onAdd: Pair<String, () -> Unit>? = null, onSettings: (() -> Unit)? = null, onDictionary: (() -> Unit)? = null) {
    val c = DtTheme.colors
    // P10i (owner: "no visual distinction"): the header is a band of its own colour (`color.moduleHeader`), open or folded;
    // an open module has the accent bar at the left edge; the name stays the strongest text of the panel
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.moduleHeader).background(c.moduleHeader).activeTab(open, vertical = true)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = "module $label ${if (open) "open" else "closed"}" }
            .padding(start = DtTheme.space.page, end = DtTheme.space.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            DtText(label, DtTheme.type.moduleName, c.textStrong, Modifier.weight(1f, fill = false), maxLines = 1)
            chip?.let {
                DtText(it, DtTheme.type.small, c.textMuted, Modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusMark)).border(DtTheme.sizes.border, c.border, RoundedCornerShape(DtTheme.sizes.radiusMark))
                    .padding(horizontal = DtTheme.space.s1).semantics { contentDescription = "$it module" })
            }
        }
        // owner (9 Dec): collections' "add rule" is a + beside reset, as desktop keeps it out of the rule list
        onAdd?.let { (desc, run) -> DtIconButton(DtIcon.Add, desc, c.textMuted, run) }
        onReset?.let { DtIconButton(DtIcon.Reset, "reset $label", c.textMuted, it) }
        onPresets?.let { DtIconButton(DtIcon.More, "presets $label", c.textMuted, it) }
        // brief X2: desktop's ☰ › preferences of a module (the metadata editor's fields)
        onSettings?.let { DtIconButton(DtIcon.Settings, "preferences $label", c.textMuted, it) }
        // brief X4: the tagging module's dictionary, a page of its own
        onDictionary?.let { DtIconButton(DtIcon.Tag, "tag dictionary", c.textMuted, it) }
        onHelp?.let { DtIconButton(DtIcon.Info, "help $label", if (helpOn) c.textStrong else c.textMuted, it) }
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, if (open) Modifier else Modifier.rotate(-90f))
    }
}

/**
 * Brief P8f item 3 / P8g item 1: a drawer module as on desktop: the header band ([ModuleHeader]); open, the content
 * indented under the band (`space.moduleIndent`). P10i: every module is one block: its body on `color.panel`, then a gap
 * (`size.moduleSpacing`, `color.moduleGap`) before the next band. [help]: the module's explanation, shown only when the
 * header's ⓘ is on (no paragraphs in the panel otherwise).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DrawerModule(label: String, open: Boolean, onToggle: () -> Unit, onReset: (() -> Unit)? = null, chip: String? = null,
                         help: String? = null, onAdd: Pair<String, () -> Unit>? = null, onSettings: (() -> Unit)? = null,
                         onDictionary: (() -> Unit)? = null, scrollToTop: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = DtTheme.colors
    var helpOn by rememberSaveable(label) { mutableStateOf(false) }
    // brief X8b: desktop's "scroll utility modules to the top when expanded": a module that opens is brought into the
    // panel's view (one taller than the panel is shown from its top)
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (open && !wasOpen && scrollToTop) { withFrameNanos { }; bring.bringIntoView() }
        wasOpen = open
    }
    Column(Modifier.fillMaxWidth().background(c.panel).bringIntoViewRequester(bring)) {
        ModuleHeader(label, open, onToggle, onReset, chip = chip,
            onHelp = help?.let { { helpOn = !helpOn; if (!open && helpOn) onToggle() } }, helpOn = helpOn, onAdd = onAdd, onSettings = onSettings,
            onDictionary = onDictionary)
        if (open) Column(Modifier.fillMaxWidth().padding(start = DtTheme.space.moduleIndent, top = DtTheme.space.s1, bottom = DtTheme.space.s2)
            .semantics { contentDescription = "module $label content" }) {
            if (helpOn && help != null) PanelHelp(help)
            content()
        }
    }
    Box(Modifier.fillMaxWidth().height(DtTheme.sizes.moduleSpacing).background(c.moduleGap))
}

/** P10i: a module's explanation (its header's ⓘ): small text on the gap colour, a bar at the left, at the module's inset. */
@Composable
private fun PanelHelp(text: String) {
    val c = DtTheme.colors
    DtText(text, DtTheme.type.small, c.text, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .background(c.moduleGap).activeTab(true, vertical = true).padding(horizontal = DtTheme.space.s2, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "help" }, maxLines = 10)
}

/** P10i: a setting row of a panel module: the name left, the value right with ▾ (opens a list or sheet). */
@Composable
internal fun PanelChoice(label: String, value: String, enabled: Boolean = true, description: String? = null, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).clickable(enabled = enabled, role = Role.DropdownList, onClick = onClick)
        .then(if (description != null) Modifier.semantics(mergeDescendants = true) { contentDescription = description } else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        DtText(label, DtTheme.type.label, if (enabled) c.text else c.textDisabled, Modifier.weight(1f), maxLines = 1)
        DtText(value, DtTheme.type.label, if (enabled) c.textStrong else c.textDisabled, Modifier.weight(1f, fill = false), middle = true)
        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
    }
}

/** P10i: an on/off row of a panel module: the name left, darktable's check box right; the row's height as [PanelChoice]. */
@Composable
internal fun PanelToggle(label: String, on: Boolean, onToggle: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).clickable(role = Role.Checkbox, onClick = onToggle)
        .semantics { stateDescription = if (on) "on" else "off" }, verticalAlignment = Alignment.CenterVertically) {
        DtText(label, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 1)
        Box(Modifier.size(DtTheme.sizes.checkbox).border(DtTheme.sizes.border, c.textMuted).background(if (on) c.header else c.sliderTrack),
            contentAlignment = Alignment.Center) {
            if (on) DtIconImage(DtIcon.Check, null, c.textStrong, DtTheme.sizes.checkbox)
        }
    }
}

/** Brief P8g item 2: the left panel in desktop's order; every part is a module. */
@Composable
private fun LeftPanel(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    // P10h: darktable's background jobs, pinned at the bottom of the left panel (LightPhotoLibrary's are in its module)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { LeftModules(ui, a, open) }
        BackgroundJobsList(ui.jobs.filter { !it.lpl })
    }
}

@Composable
private fun LeftModules(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        for (m in LeftModule.entries) {
            if (m == LeftModule.LPL && ui.lpl == null) continue
            val reset: (() -> Unit)? = when (m) {
                LeftModule.COLLECTIONS -> ({ a.onCollection(Collection()) })
                LeftModule.FILTERS -> ({ a.onFilters(Filters()) })
                else -> null
            }
            // P10i: the explanations behind the header's ⓘ
            val help = when (m) {
                LeftModule.IMPORT -> stringResource(R.string.p10h_import_note)
                LeftModule.COLLECTIONS -> stringResource(R.string.p10h_folder_hint)
                else -> null
            }
            // owner (9 Dec): "add rule" in the collections header (opens the module too, so the new rule shows)
            val add = if (m == LeftModule.COLLECTIONS && ui.collection.narrow.size < Collection.MAX_NARROW)
                ("add rule" to { if (m !in ui.leftModules) a.onLeftModule(m); open(LtSheet.RuleKind(ui.collection.rules.size)) }) else null
            DrawerModule(Dt10n.tr(m.label), m in ui.leftModules, { a.onLeftModule(m) }, reset, chip = if (m == LeftModule.LPL) stringResource(R.string.lt_addon_chip) else null, help = help, onAdd = add, scrollToTop = ui.utilityScroll) {
                when (m) {
                    LeftModule.IMPORT -> {
                        Buttons(fill = true) {
                            DtTextButton(stringResource(R.string.lt_add_to_library), a.onAddFolder, Modifier.weight(1f), compact = true)
                            DtTextButton(stringResource(R.string.lt_copy_import), a.onCopyIn, Modifier.weight(1f), compact = true)
                        }
                        // brief P9j: "ignore non-raw files" for what comes in next (a folder added keeps it as its own setting,
                        // changed later from the folder's long press in collections; a copy & import skips non-raw files)
                        // P10h: one column of rows at the same inset and height, as desktop's module rows
                        PanelSection(stringResource(R.string.p10i_options))
                        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                            PanelToggle(stringResource(R.string.lt_ignore_non_raw), ui.ignoreNonRaw) { a.onIgnoreNonRaw(!ui.ignoreNonRaw) }
                            PanelToggle(stringResource(R.string.lt_include_subfolders), ui.includeSubfolders) { a.onIncludeSubfolders(!ui.includeSubfolders) }
                            // brief P9l: desktop's "parameters" and "naming rules" parts of the import dialog, in a sheet
                            PanelLink(stringResource(R.string.lt_parameters_dots)) { open(LtSheet.ImportParameters) }
                        }
                    }
                    LeftModule.LPL -> ui.lpl?.let { l -> LplModule(l, ui, a) }
                    LeftModule.COLLECTIONS -> CollectionsModule(ui, a, open)
                    LeftModule.FILTERS -> Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) { FilterRules(ui.filters, a, open, ui = ui) }
                    LeftModule.RECENT -> {
                        if (ui.recent.isEmpty()) Line(stringResource(R.string.lt_none_yet))
                        // owner (9 Dec): each rule as its property's icon and its value (not "folder" over and over); two
                        // entries that would read the same (the same folder name) show once, the newest
                        for (r in recentShown(ui.recent)) Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { a.onRecent(r) }
                            .semantics(mergeDescendants = true) { contentDescription = "recent ${r.collection.describe()}" }
                            .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                            for ((j, rule) in r.collection.rules.withIndex()) {
                                if (j > 0) DtText(if (rule.mode == RuleMode.AND) "·" else Dt10n.tr(rule.mode.word), DtTheme.type.small, c.textMuted)
                                DtIconImage(kindIcon(rule.kind), null, c.textMuted, DtTheme.sizes.icon)
                                DtText(ruleValueLabel(rule), DtTheme.type.label, c.text, Modifier.weight(1f, fill = false), maxLines = 1)
                            }
                        }
                    }
                    LeftModule.INFO -> InfoModule(ui.info, ui, a)
                }
            }
        }
    }
}

/**
 * Brief P8h item 1: the LightPhotoLibrary module, the one place for the add-on: the status line with its dot, the photos
 * coming in (count, bar, file, "show them", "stop"), the edits going out (step and bar, "n edits not synced yet"), "sync
 * now" and "settings…", and with a selection of LightPhotoLibrary photos "sync selected" and "open in LPL".
 */
@Composable
private fun LplModule(l: LplLine, ui: LighttableUi, a: LighttableActions) {
    val c = DtTheme.colors
    val pad = Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair)
    // P10h: the status as a headline (the connection) with the dot, then its other parts one per line, muted
    val (head, rest) = lplStatusParts(l.text)
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .semantics(mergeDescendants = true) { contentDescription = "LightPhotoLibrary status" }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            val dot = when (l.state) { LplState.OK -> c.syncDone; LplState.WAITING -> c.syncWaiting; LplState.PROBLEM -> c.labelRed }
            Box(Modifier.size(DtTheme.sizes.versionDot).clip(CircleShape).background(dot)
                .semantics { contentDescription = "LightPhotoLibrary state ${l.state.name.lowercase(Locale.ROOT)}" })
            DtText(head, DtTheme.type.label, c.textStrong, Modifier.weight(1f), maxLines = 2)
        }
        for (p in rest) DtText(p, DtTheme.type.small, c.textMuted, Modifier.padding(start = DtTheme.sizes.versionDot + DtTheme.space.s2), maxLines = 2)
    }
    l.incoming?.let { i ->
        PanelSection(stringResource(R.string.lt_incoming))
        Column(pad.semantics { contentDescription = "LightPhotoLibrary incoming" }) {
            DtText(i.stoppedLine ?: i.headline, DtTheme.type.label, c.textStrong)
            if (i.running) ThinBar(i.fraction, Modifier.padding(vertical = DtTheme.space.hair))
            i.fileLine?.let { DtText(it, DtTheme.type.small, c.textMuted, middle = true) }
        }
        Buttons {
            DtTextButton(stringResource(R.string.lt_show_them), a.onLplShowArrived, compact = true, enabled = i.done > 0)
            // brief P8j item 3: "stop all": everything coming in (running, waiting, kept for later) ends as stopped and is
            // never sent again; "dismiss": a stopped or finished batch leaves the module and the strip
            if (i.running) DtTextButton(stringResource(R.string.lt_stop_all), a.onLplStop, compact = true)
            else DtTextButton(stringResource(R.string.lt_dismiss), a.onLplDismiss, compact = true)
        }
    }
    // P10h: "n edits not synced yet" only next to edits being sent (the status line says it otherwise)
    if (l.outgoing.isNotEmpty()) {
        PanelSection(stringResource(R.string.lt_outgoing))
        for (o in l.outgoing) Column(pad.semantics { contentDescription = "LightPhotoLibrary sending ${o.name}" }) {
            DtText("${o.name} · ${o.step}", DtTheme.type.label, c.text, middle = true)
            ThinBar(o.fraction, Modifier.padding(vertical = DtTheme.space.hair))
        }
        if (l.notSynced > 0) DtText(pluralStringResource(R.plurals.lt_not_synced, l.notSynced, l.notSynced), DtTheme.type.label, c.text,
            pad.semantics { contentDescription = "LightPhotoLibrary not synced" })
    }
    Buttons(fill = true) {
        l.action?.let { h -> DtTextButton(h.label, h.run, Modifier.weight(1f), enabled = h.enabled, compact = true) }
        DtTextButton(stringResource(R.string.lt_settings_dots), a.onLplSettings, Modifier.weight(1f), compact = true)
    }
    // what the right panel's section did, for LightPhotoLibrary photos among the selection
    val lplSel = ui.rows.filter { it.key in ui.selection && (it.key in ui.lplWaiting || it.key in ui.lplSynced) }
    if (lplSel.isNotEmpty()) {
        PanelSection(stringResource(R.string.lt_lpl_selected, lplSel.size))
        Buttons {
            DtTextButton(stringResource(R.string.lt_sync_selected), { a.onSyncPhotos(lplSel) }, compact = true, enabled = lplSel.any { it.key in ui.lplWaiting })
            DtTextButton(stringResource(R.string.lt_open_in_lpl), { a.onOpenInLpl(lplSel[0]) }, compact = true, enabled = lplSel.size == 1)
        }
    }
}

/**
 * Brief P8f item 2: darktable's collections module: one row per rule (its and / or / except, its property, its value, a
 * remove control) and the folder tree under a folder rule; "add rule" is the + in the module's header.
 */
@Composable
private fun CollectionsModule(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit) {
    val c = DtTheme.colors
    val col = ui.collection
    val rules = col.rules
    for ((i, r) in rules.withIndex()) {
        // P10h: one row per rule as desktop's collections module: [and/or/except] the property ▾, its value ▾, ✕
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).padding(start = DtTheme.space.page, end = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            if (i > 0) DtPill(Dt10n.tr(r.mode.word), r.mode != RuleMode.AND, { open(LtSheet.RuleCombine(i)) }, description = "rule ${i + 1} mode ${r.mode.label}")
            // owner (9 Dec): the property is a muted chip with its icon, so it reads apart from the value beside it
            Box(Modifier.weight(0.45f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.moduleHeader)
                    .border(DtTheme.sizes.border, c.border, RoundedCornerShape(DtTheme.sizes.radiusControl))
                    .clickable(role = Role.DropdownList) { open(LtSheet.RuleKind(i)) }
                    .semantics(mergeDescendants = true) { contentDescription = "rule ${i + 1} property ${r.kind.label}" }
                    .padding(horizontal = DtTheme.space.s2, vertical = DtTheme.space.s1),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                    DtIconImage(kindIcon(r.kind), null, c.textMuted, DtTheme.sizes.icon)
                    DtText(Dt10n.tr(r.kind.label), DtTheme.type.small, c.textMuted, Modifier.weight(1f, fill = false), maxLines = 1)
                    DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
                }
            }
            Row(Modifier.weight(0.55f).fillMaxHeight().clickable(role = Role.DropdownList) { open(LtSheet.RuleValue(i)) }
                .semantics(mergeDescendants = true) { contentDescription = "rule ${i + 1} value ${ruleValueLabel(r)}" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                DtText(ruleValueLabel(r), DtTheme.type.label, c.textStrong, Modifier.weight(1f, fill = false), middle = true)
                DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon)
            }
            if (rules.size > 1) DtIconButton(DtIcon.Close, "remove rule ${i + 1}", c.textMuted, { a.onCollection(removeRule(col, i)) })
        }
    }
    if (col.rule.kind == CollectionKind.FOLDER) {
        PanelSection(stringResource(R.string.p10i_folders))
        if (ui.folders.isEmpty()) Line(stringResource(R.string.lt_no_folders))
        for (n in ui.folders) FolderRow(n, 0, col.rule.value, { open(LtSheet.Folder(it)) }) { p -> a.onCollection(col.copy(rule = col.rule.copy(value = p))) }
    }
}

/** owner (9 Dec): the icon of a collection property (the rule picker, the rule row, recently used collections) */
internal fun kindIcon(k: CollectionKind): DtIcon = when (k) {
    CollectionKind.FILM_ROLL -> DtIcon.FilmRoll
    CollectionKind.FOLDER -> DtIcon.Folder
    CollectionKind.FILENAME, CollectionKind.FORMAT -> DtIcon.File
    CollectionKind.TAG -> DtIcon.Tag
    CollectionKind.COLOR_LABEL -> DtIcon.ColorLabel
    CollectionKind.RATING -> DtIcon.Favorite
    CollectionKind.TITLE, CollectionKind.DESCRIPTION -> DtIcon.Text
    CollectionKind.DATE_TAKEN, CollectionKind.IMPORT_DATE, CollectionKind.MODIFIED -> DtIcon.Calendar
    CollectionKind.CAMERA -> DtIcon.Camera
    CollectionKind.LENS, CollectionKind.APERTURE, CollectionKind.FOCAL_LENGTH -> DtIcon.Aperture
    CollectionKind.EXPOSURE -> DtIcon.Timer
    CollectionKind.ISO -> DtIcon.Sensor
    CollectionKind.HISTORY -> DtIcon.History
    CollectionKind.GROUPING -> DtIcon.Instances
    CollectionKind.LPL -> DtIcon.PhotoLibrary
    // brief X3
    CollectionKind.GEOTAGGING -> DtIcon.ImageInfo
    CollectionKind.CREATOR, CollectionKind.PUBLISHER, CollectionKind.RIGHTS, CollectionKind.NOTES, CollectionKind.VERSION_NAME -> DtIcon.Text
    CollectionKind.EXPORT_TIME, CollectionKind.PRINT_TIME -> DtIcon.Calendar
    CollectionKind.EXPOSURE_BIAS -> DtIcon.Timer
    CollectionKind.ASPECT_RATIO -> DtIcon.AspectFlip
    CollectionKind.WHITE_BALANCE -> DtIcon.GroupWhiteBalance
    CollectionKind.FLASH -> DtIcon.Bulb
    CollectionKind.EXPOSURE_PROGRAM -> DtIcon.Camera
    CollectionKind.METERING_MODE -> DtIcon.Sensor
    CollectionKind.IMAGE_ID -> DtIcon.Info
    CollectionKind.MODULE -> DtIcon.Modules
    CollectionKind.MODULE_ORDER -> DtIcon.Sort
    CollectionKind.DIMENSIONS -> DtIcon.AspectFlip
}

/** owner (9 Dec): the recently used collections as listed: one entry per way it reads (newest kept) */
internal fun recentShown(recent: List<RecentCollection>): List<RecentCollection> =
    recent.distinctBy { rc -> rc.collection.rules.map { Triple(it.mode, it.kind, ruleValueLabel(it)) } }

/** the collection without rule [i] (the second rule becomes the first when the first goes) */
private fun removeRule(c: Collection, i: Int): Collection {
    val left = c.rules.filterIndexed { j, _ -> j != i }
    return Collection(left[0].copy(mode = RuleMode.AND), left.drop(1))
}

private fun ruleValueLabel(r: CollectionRule) = when {
    r.kind == CollectionKind.FOLDER -> r.value.substringAfterLast('/').ifEmpty { AppText.or(R.string.lt_all_folders, "all folders") }
    r.kind == CollectionKind.FILM_ROLL -> r.value.substringAfterLast('/').ifEmpty { allWord() }
    r.kind == CollectionKind.LPL && r.value == CollectionRule.LPL_ANY -> AppText.or(R.string.lt_all_servers, "all servers")
    r.kind == CollectionKind.COLOR_LABEL -> r.value.toIntOrNull()?.let { LABEL_NAMES.getOrNull(it)?.let { n -> Dt10n.tr(n) } } ?: AppText.or(R.string.lt_any, "any")
    r.kind == CollectionKind.RATING -> r.value.toIntOrNull()?.let { stars(it) } ?: AppText.or(R.string.lt_any, "any")
    // brief X3: darktable's words for the states; a picked text value shows without its quotes
    r.value.isEmpty() -> AppText.or(R.string.lt_any, "any")
    r.kind.isText && r.value.length > 1 && r.value.startsWith("\"") && r.value.endsWith("\"") && TextPattern.split(r.value).size == 1 -> r.value.removeSurrounding("\"")
    else -> ruleWord(r.kind, r.value)
}

@Composable
private fun FolderRow(n: FolderNode, depth: Int, chosen: String, onMenu: (String) -> Unit, onChoose: (String) -> Unit) {
    var expanded by remember(n.path) { mutableStateOf(depth == 0 || chosen.startsWith(n.path + "/")) }
    val c = DtTheme.colors
    Row(
        // brief P9h: a long press opens the folder's sheet (rename, remove)
        Modifier.fillMaxWidth().background(if (n.path == chosen) c.selected else c.panel)
            // owner, 10 Dec 2026: a double tap on a folder with subfolders opens or closes it (a single tap still chooses it)
            .combinedClickable(role = Role.Button, onLongClickLabel = "folder actions", onLongClick = { onMenu(n.path) },
                onDoubleClick = if (n.children.isEmpty()) null else ({ expanded = !expanded })) { onChoose(n.path) }
            // P10h: the chevron's drawing (not its touch box) on the module's inset, as the rows above
            .padding(start = DtTheme.space.page - (DtTheme.sizes.button - DtTheme.sizes.icon) / 2 + DtTheme.space.s3 * depth, end = DtTheme.space.page)
            .semantics { contentDescription = "folder ${n.name} ${n.count}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (n.children.isNotEmpty()) DtIconButton(DtIcon.ChevronDown, if (expanded) "collapse ${n.name}" else "expand ${n.name}", c.textMuted,
            { expanded = !expanded }, Modifier.rotate(if (expanded) 0f else -90f))
        else Box(Modifier.size(DtTheme.sizes.button))
        DtText(n.name, DtTheme.type.label, c.text, Modifier.weight(1f), middle = true)
        DtText("${n.count}", DtTheme.type.small, c.textMuted)
    }
    if (expanded) for (k in n.children) FolderRow(k, depth + 1, chosen, onMenu, onChoose)
}

@Composable
private fun InfoModule(img: LibraryImage?, ui: LighttableUi = LighttableUi(), a: LighttableActions = LighttableActions()) {
    if (img == null) { Line(stringResource(R.string.lt_tap_a_photo)); return }
    // brief X2: the engine's fields of this photo (GPS, flash, exposure bias, timestamps…) are asked for once it is shown
    LaunchedEffect(img.key, img.xmpMtime) { a.onDetails(img) }
    for ((k, v) in infoRows(img, if (ui.detailsKey == img.key) ui.details else emptyMap())) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair)) {
        DtText(k, DtTheme.type.label, DtTheme.colors.textMuted, Modifier.weight(0.4f))
        DtText(v ?: "-", DtTheme.type.label, DtTheme.colors.text, Modifier.weight(0.6f), maxLines = 6)
    }
}

/** P9g: the app's diagnostic line about an LPL photo's place, by the folder it is held in (set by the app; none = no line). */
object LplSendInfo {
    @Volatile var of: (java.io.File) -> String? = { null }
}

/** P9f: desktop's image information fields of a photo: film roll, folders (the LPL place or NAS folder for LPL photos), paths, EXIF, dates, rating, labels, tags. */
internal fun infoRows(img: LibraryImage, details: Map<String, String?> = emptyMap()): List<Pair<String, String?>> {
    fun f(v: Double?, fmt: String) = v?.let { String.format(Locale.ROOT, fmt, it) }
    val exposure = img.exposureTime?.let { if (it < 1.0) "1/${Math.round(1.0 / it)}" else String.format(Locale.ROOT, "%.1f″", it) }
    val lpl = img.source is app.dtandroid.library.PhotoSourceKind.Lpl
    val rating = when { img.rating < 0 -> Dt10n.tr(AppText.or(R.string.lt_info_rejected, "rejected")); img.rating == 0 -> AppText.or(R.string.lt_info_unstarred, "unstarred"); else -> "${img.rating}★" }
    val labels = LABEL_NAMES.filterIndexed { i, _ -> img.colorLabels and (1 shl i) != 0 }.map { Dt10n.tr(it) }.joinToString(", ").ifEmpty { null }
    fun date(ms: Long) = if (ms > 0) java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(java.util.Date(ms)) else null
    return listOf(
        Dt10n.tr("filmroll") to img.rollFolder.substringAfterLast('/'), Dt10n.tr("filename") to img.fileName, Dt10n.tr("version") to "${img.version}",
        Dt10n.tr("folder") to img.rollFolder,
        (if (lpl) AppText.or(R.string.lt_info_place, "LPL place / NAS folder") else AppText.or(R.string.lt_info_source, "source")) to (if (lpl) img.nasFolder ?: AppText.or(R.string.lt_info_unknown, "(not known yet)") else AppText.or(R.string.lt_info_phone_folder, "phone folder")),
        // P9g: what the phone knows of the photo's place and its last send (null for other photos: the row is left out)
        "LPL send" to (if (lpl) runCatching { LplSendInfo.of(java.io.File(img.folder)) }.getOrNull() ?: "place: none · last send: none recorded" else null),
        AppText.or(R.string.lt_info_path_phone, "path on phone") to img.folder, Dt10n.tr("full path") to img.path,
        Dt10n.tr("datetime") to img.dateTaken, AppText.or(R.string.lt_info_modified, "file modified") to date(img.fileMtime), Dt10n.tr("camera") to img.camera, Dt10n.tr("lens") to img.lens, Dt10n.tr("aperture") to f(img.aperture, "f/%.1f"),
        Dt10n.tr("exposure") to exposure, Dt10n.tr("focal length") to f(img.focalLength, "%.0f mm"), "ISO" to img.iso?.toString(),
        Dt10n.tr("width") to img.width?.toString(), Dt10n.tr("height") to img.height?.toString(), Dt10n.tr("rating") to rating, AppText.or(R.string.lt_info_labels, "color labels") to labels,
        Dt10n.tr("title") to img.title, Dt10n.tr("description") to img.description, Dt10n.tr("tags") to img.tags.joinToString(", ").ifEmpty { null },
    ).filterNot { it.first == "LPL send" && it.second == null }.let { withDetails(it, details) }
}

/**
 * Brief X2: desktop's image information fields the engine gives ([DETAIL_KEYS], darktable's names as keys), each placed
 * after the row desktop shows it after; without details (not read yet) the list is as before.
 */
private fun withDetails(rows: List<Pair<String, String?>>, details: Map<String, String?>): List<Pair<String, String?>> {
    if (details.isEmpty()) return rows
    val out = rows.toMutableList()
    fun after(anchor: String, keys: List<String>) {
        val add = keys.filter { details.containsKey(it) }.map { Dt10n.tr(it) to details[it] }
        if (add.isEmpty()) return
        val i = out.indexOfFirst { it.first == Dt10n.tr(anchor) }
        if (i < 0) out.addAll(add) else out.addAll(i + 1, add)
    }
    after("filmroll", listOf("image id", "group id"))
    after("full path", listOf("import timestamp", "change timestamp", "export timestamp", "print timestamp", "flags"))
    after("exposure", listOf("exposure bias", "exposure program", "white balance", "flash", "metering mode"))
    after("focal length", listOf("crop factor", "focus distance"))
    after("height", listOf("latitude", "longitude", "elevation"))
    after("description", listOf("creator", "publisher", "rights", "notes", "version name", "preserved filename"))
    return out
}

/** Brief X2: the keys of [LighttableUi.details], darktable's names of the image information fields. */
val DETAIL_KEYS = listOf("image id", "group id", "import timestamp", "change timestamp", "export timestamp", "print timestamp", "flags",
    "exposure bias", "exposure program", "white balance", "flash", "metering mode", "crop factor", "focus distance",
    "latitude", "longitude", "elevation", "creator", "publisher", "rights", "notes", "version name", "preserved filename")

/**
 * Brief P8g item 3: the right panel in desktop's order: selected images, actions on selection (images | metadata), history
 * stack, styles, metadata editor, tagging and export, under the "acting on" line (brief P8h item 1: LightPhotoLibrary's
 * section moved into the left panel's module).
 */
@Composable
private fun RightPanel(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, confirmDelete: (List<LibraryImage>) -> Unit) {
    val act = ui.actOn
    val c = DtTheme.colors
    var metadataTab by remember { mutableStateOf(false) }
    fun select(s: LtSelection) = a.onSelect(s.keys, s.multi)
    fun selectKeys(k: Set<String>) = select(LtSelection(k, multi = k.size > 1))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // P10i: what the panel acts on, a caption over the modules
        DtText(if (ui.selection.isNotEmpty()) stringResource(R.string.lt_acting_n, act.size) else if (act.isNotEmpty()) stringResource(R.string.lt_acting_one, act[0].fileName) else stringResource(R.string.lt_acting_none),
            DtTheme.type.small, c.textMuted, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
                .semantics { contentDescription = "acting on" }, maxLines = 1, middle = false)
        for (m in RightModule.entries) {
            // brief P10b: neural restore only while AI is on
            if (m == RightModule.NEURAL && ui.neural == null) continue
            DrawerModule(Dt10n.tr(m.label), m in ui.rightModules, { a.onRightModule(m) },
                help = if (m == RightModule.ACTIONS) stringResource(R.string.lt_actions_note) else null,
                onSettings = if (m == RightModule.METADATA) ({ open(LtSheet.MetadataPrefs) }) else null,
                onDictionary = if (m == RightModule.TAGGING) ({ a.onTagDictionary(act) }) else null, scrollToTop = ui.utilityScroll) {
                when (m) {
                    RightModule.SELECTED -> {
                        val all = ui.rows.map { it.key }
                        val rolls = act.map { it.rollFolder }.toSet()
                        ButtonGrid(2, listOf(
                            GridButton(Dt10n.tr("select all")) { select(ui.sel.selectAll(all)) },
                            GridButton(Dt10n.tr("select none")) { select(ui.sel.none()) },
                            GridButton(Dt10n.tr("invert selection")) { select(ui.sel.invert(all)) },
                            // desktop's "select film roll": every photo of the acted-on photos' folders
                            GridButton(Dt10n.tr("select film roll"), act.isNotEmpty()) { selectKeys(ui.rows.filter { it.rollFolder in rolls }.map { it.key }.toSet()) },
                            GridButton(Dt10n.tr("image information"), act.size == 1) { act.singleOrNull()?.let { open(LtSheet.Info(it.key)) } },
                            GridButton(Dt10n.tr("select untouched"), ui.rows.any { !it.edited }) { selectKeys(ui.rows.filter { !it.edited }.map { it.key }.toSet()) },
                        ))
                    }
                    RightModule.ACTIONS -> {
                        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                            DtTab(Dt10n.tr("images"), !metadataTab, { metadataTab = false }, Modifier.weight(1f))
                            DtTab(Dt10n.tr("metadata"), metadataTab, { metadataTab = true }, Modifier.weight(1f))
                        }
                        if (!metadataTab) {
                            val keys = act.map { it.key }.toSet()
                            ButtonGrid(3, listOf(
                                GridButton(Dt10n.tr("remove"), act.isNotEmpty()) { open(LtSheet.RemoveConfirm(keys)) },
                                GridButton(stringResource(R.string.lt_delete_dots), act.isNotEmpty(), destructive = true) { confirmDelete(act) },
                                GridButton(Dt10n.tr("duplicate"), act.isNotEmpty()) { a.onDuplicate(act) },
                            ))
                            // brief X2: desktop's rotation row (↺ ↻ and reset rotation) as a flip item in each photo's history,
                            // copy… / move… to another folder, group / ungroup; two columns so the words fit (Italian too)
                            ButtonGrid(2, listOf(
                                GridButton(stringResource(R.string.x2_rotate_ccw), act.isNotEmpty(), description = "rotate ccw") { a.onRotate(act, 0) },
                                GridButton(stringResource(R.string.x2_rotate_cw), act.isNotEmpty(), description = "rotate cw") { a.onRotate(act, 1) },
                                GridButton(Dt10n.tr("reset rotation"), act.isNotEmpty()) { a.onRotate(act, 2) },
                                GridButton(Dt10n.tr("copy..."), act.isNotEmpty()) { open(LtSheet.CopyConfirm(keys)) },
                                GridButton(Dt10n.tr("move..."), act.isNotEmpty()) { open(LtSheet.MoveConfirm(keys)) },
                                GridButton(Dt10n.tr("group"), act.size > 1) { a.onGroup(act) },
                                GridButton(Dt10n.tr("ungroup"), act.isNotEmpty()) { a.onUngroup(act) },
                            ))
                        } else {
                            // brief P8d item 4: the acted-on photos' current values in the accent (mixed: outline), spread over the row
                            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                                for (n in -1..5) DtChoice(if (n < 0) "✕" else if (n == 0) "0" else "$n★", choiceOf(act) { it.rating == n }, { a.onRate(act, n) },
                                    Modifier.weight(1f), enabled = act.isNotEmpty(), description = if (n < 0) "reject" else "rate $n")
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                                horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                                for (n in 0..4) DtChoice("", choiceOf(act) { it.colorLabels and (1 shl n) != 0 }, { a.onLabel(act, n) }, Modifier.weight(1f),
                                    enabled = act.isNotEmpty(), description = "toggle ${LABEL_NAMES[n]}") {
                                    Box(Modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(c.label(n)))
                                }
                            }
                            MetadataActions(ui, a, act, open)
                        }
                    }
                    RightModule.HISTORY -> {
                        ButtonGrid(2, listOf(
                            GridButton(Dt10n.tr("copy"), act.size == 1) { act.singleOrNull()?.let(a.onCopyHistory) },
                            GridButton(stringResource(R.string.lt_selective_copy), act.size == 1) { act.singleOrNull()?.let(a.onSelectiveCopy) },
                            GridButton(Dt10n.tr("paste"), ui.canPaste && act.isNotEmpty()) { a.onPaste(act) },
                            GridButton(stringResource(R.string.lt_selective_paste), ui.canPaste && act.isNotEmpty()) { a.onSelectivePaste(act) },
                            GridButton(AppText.t("compress history"), act.isNotEmpty()) { a.onCompressHistory(act) },
                            GridButton(stringResource(R.string.lt_discard_dots), act.isNotEmpty()) { open(LtSheet.Discard) },
                            // brief X2: desktop's last two buttons of the module
                            GridButton(Dt10n.tr("load sidecar file..."), act.isNotEmpty()) { a.onLoadSidecar(act) },
                            GridButton(Dt10n.tr("write sidecar files"), act.isNotEmpty()) { a.onWriteSidecars(act) },
                        ))
                        // P10i: the paste mode is a setting: a row, not a button among the actions
                        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                            PanelChoice(stringResource(R.string.p10i_paste_mode), Dt10n.tr(ui.pasteMode), description = "paste mode", onClick = a.onPasteMode)
                        }
                    }
                    RightModule.STYLES -> {
                        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                            PanelChoice(stringResource(R.string.p10i_style_mode), Dt10n.tr(ui.styleMode), description = "style mode", onClick = a.onStyleMode)
                            // brief X5: desktop's "create duplicate": the style goes on a new version of each photo
                            PanelToggle(stringResource(R.string.x5_create_duplicate), ui.styleDuplicate, a.onStyleDuplicate)
                        }
                        ButtonGrid(2, listOf(
                            GridButton(stringResource(R.string.lt_create_dots), act.size == 1) { open(LtSheet.NewStyle) },
                            GridButton(stringResource(R.string.lt_import_dots)) { a.onImportStyles() },
                            GridButton(stringResource(R.string.x5_export_dots), ui.styles.isNotEmpty()) { open(LtSheet.StyleExport) },
                        ))
                        ui.styleNote?.let { Line(it, muted = true) }
                        StyleTree(ui.styles, act.isNotEmpty(), onInfo = { open(LtSheet.StyleInfo(it)) }) { a.onApplyStyle(act, it) }
                    }
                    // brief P8d item 4: the fields inside the panel's inset, as every other row
                    RightModule.METADATA -> Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                        // brief X2: only the fields the preferences show (header ⚙), version name and preserved filename included
                        for (k in ui.visibleFields) {
                            val v = ui.metadata[k]
                            val shown = if (ui.metadata.containsKey(k) && v == null) "<leave unchanged>" else v.orEmpty()
                            PanelChoice(fieldLabel(k), shown, act.isNotEmpty(), description = "field $k") { open(LtSheet.Field(k)) }
                        }
                    }
                    RightModule.TAGGING -> {
                        if (ui.attachedTags.isEmpty()) Line(stringResource(R.string.lt_no_tags))
                        for ((t, n) in ui.attachedTags) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
                            DtText(t + if (n < act.size) " ($n)" else "", DtTheme.type.label, c.text, Modifier.weight(1f), middle = true)
                            DtTextButton(Dt10n.tr("detach"), { a.onDetachTag(act, t) }, compact = true)
                        }
                        if (ui.tagSuggestions.isNotEmpty()) PanelSection(stringResource(R.string.lt_recent_tags))
                        for (t in ui.tagSuggestions.filter { s -> ui.attachedTags.none { it.first == s } }.take(MAX_SUGGESTIONS))
                            Row(Modifier.fillMaxWidth().clickable(enabled = act.isNotEmpty(), role = Role.Button) { a.onAttachTag(act, t) }
                                .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)) {
                                DtText(stringResource(R.string.lt_plus_tag, t), DtTheme.type.label, c.text, middle = true)
                            }
                        Buttons {
                            DtTextButton(stringResource(R.string.lt_new_tag_dots), { open(LtSheet.NewTag()) }, compact = true, enabled = act.isNotEmpty())
                            // brief X4: the whole dictionary (tree or list, search, rename, delete, properties, tag files)
                            DtTextButton(stringResource(R.string.x4_dictionary_button), { a.onTagDictionary(act) }, compact = true)
                        }
                    }
                    RightModule.NEURAL -> ui.neural?.let { n ->
                        NeuralRestorePanel(n, act.size, { a.onRawDenoise(act) }, { a.onDenoise(act) })
                        AiJobsPanel(ui.aiJobs, a.onAiCancel, a.onAiClear)
                    }
                    RightModule.GEOTAGGING -> GeotaggingPanel(ui, a, GEO_EDIT) { open(LtSheet.Geo(it)) }
                    RightModule.EXPORT -> ButtonGrid(2, listOf(GridButton(stringResource(R.string.lt_export_dots), act.isNotEmpty()) { a.onExport(act) }))
                }
            }
        }
    }
}

/** Brief P8g item 3: a button of a module's grid. */
internal class GridButton(val label: String, val enabled: Boolean = true, val destructive: Boolean = false, val description: String? = null,
                         val onClick: () -> Unit)

/** Brief P8g item 3: buttons in [columns] equal columns, as desktop's lighttable modules lay them out. */
@Composable
internal fun ButtonGrid(columns: Int, buttons: List<GridButton>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        for (row in buttons.chunked(columns)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for (b in row) DtTextButton(b.label, b.onClick, Modifier.weight(1f).then(b.description?.let { d -> Modifier.semantics { contentDescription = d } } ?: Modifier),
                enabled = b.enabled, compact = true, destructive = b.destructive)
            repeat(columns - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** Brief P8d item 4: on when every acted-on photo has it, mixed when only some do. */
fun choiceOf(act: List<LibraryImage>, has: (LibraryImage) -> Boolean): ChoiceState {
    val n = act.count(has)
    return when { act.isEmpty() || n == 0 -> ChoiceState.OFF; n == act.size -> ChoiceState.ON; else -> ChoiceState.MIXED }
}

/**
 * Brief X2: the rest of desktop's metadata tab under the rating and label rows: copy / paste / clear, the "what to copy"
 * toggles (ratings, colors, tags, geo tags, metadata), the mode (merge / overwrite), refresh EXIF, monochrome / color.
 * Clear asks first, as delete does.
 */
@Composable
private fun MetadataActions(ui: LighttableUi, a: LighttableActions, act: List<LibraryImage>, open: (LtSheet) -> Unit) {
    val w = ui.metaWhat
    ButtonGrid(3, listOf(
        GridButton(Dt10n.tr("copy"), act.size == 1, description = "copy metadata") { act.singleOrNull()?.let(a.onCopyMeta) },
        GridButton(Dt10n.tr("paste"), ui.canPasteMeta && act.isNotEmpty() && w.any, description = "paste metadata") { a.onPasteMeta(act) },
        GridButton(Dt10n.tr("clear"), act.isNotEmpty() && w.any, destructive = true, description = "clear metadata") {
            open(LtSheet.ClearMetaConfirm(act.map { it.key }.toSet()))
        },
    ))
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
        PanelToggle(Dt10n.tr("ratings"), w.ratings) { a.onMetaWhat(w.copy(ratings = !w.ratings)) }
        PanelToggle(Dt10n.tr("colors"), w.colors) { a.onMetaWhat(w.copy(colors = !w.colors)) }
        PanelToggle(Dt10n.tr("tags"), w.tags) { a.onMetaWhat(w.copy(tags = !w.tags)) }
        PanelToggle(Dt10n.tr("geo tags"), w.geo) { a.onMetaWhat(w.copy(geo = !w.geo)) }
        PanelToggle(Dt10n.tr("metadata"), w.metadata) { a.onMetaWhat(w.copy(metadata = !w.metadata)) }
        val next = if (ui.metaMode == app.dtandroid.library.MetaMode.MERGE) app.dtandroid.library.MetaMode.OVERWRITE else app.dtandroid.library.MetaMode.MERGE
        PanelChoice(Dt10n.tr("mode"), Dt10n.tr(ui.metaMode.key), description = "metadata mode") { a.onMetaMode(next) }
    }
    ButtonGrid(2, listOf(
        GridButton(Dt10n.tr("refresh EXIF"), act.isNotEmpty()) { a.onRefreshExif(act) },
        GridButton(Dt10n.tr("monochrome"), act.isNotEmpty()) { a.onMonochrome(act, true) },
        GridButton(Dt10n.tr("color"), act.isNotEmpty()) { a.onMonochrome(act, false) },
    ))
}

/** P12: the styles panel's view (list or grid) and the folders that are open, kept while the app runs. */
internal object StylePanelState {
    var grid by mutableStateOf(false)
    var open by mutableStateOf(emptySet<String>())

    /** back to a list with every folder closed (tests) */
    fun reset() { grid = false; open = emptySet() }
}

/**
 * Brief P8d item 4: the styles grouped by folder as darktable's styles module (`|` separates folders, `_l10n_` prefixes
 * dropped as `dt_util_localize_segmented_name` does without a translation), folders collapsed; the darkroom's [NameTree].
 * P12: a search line over the names (folders included) with a list / grid switch; the folders come first, each a card
 * of its own with its count, then the styles that are in no folder. A search opens every folder that has a match.
 */
@Composable
private fun StyleTree(names: List<String>, enabled: Boolean, onInfo: (String) -> Unit = {}, onApply: (String) -> Unit) {
    val c = DtTheme.colors
    val st = StylePanelState
    var query by rememberSaveable { mutableStateOf("") }
    val q = query.trim().lowercase(Locale.ROOT)
    // search line and view switch
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        Row(Modifier.weight(1f).height(DtTheme.sizes.touch).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.sliderTrack)
            .padding(start = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
            DtIconImage(DtIcon.Search, null, c.textMuted, DtTheme.sizes.icon)
            Box(Modifier.weight(1f).padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) DtText(stringResource(R.string.p12_search_styles), DtTheme.type.label, c.textMuted)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = DtTheme.type.label.copy(color = c.textBright),
                    cursorBrush = SolidColor(c.textBright),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "search styles" },
                )
            }
            if (query.isNotEmpty()) DtIconButton(DtIcon.Close, "clear search", c.text, onClick = { query = "" })
        }
        DtIconButton(if (st.grid) DtIcon.ViewList else DtIcon.ViewGrid, if (st.grid) "styles as list" else "styles as grid", c.text,
            onClick = { st.grid = !st.grid })
    }
    if (names.isEmpty()) { Line(stringResource(R.string.lt_no_styles)); return }
    val shown = remember(names, q) { if (q.isEmpty()) names else names.filter { DtNames.display(it).lowercase(Locale.ROOT).contains(q) } }
    if (shown.isEmpty()) { Line(stringResource(R.string.p12_no_style_matches), muted = true); return }
    val rows = remember(shown, st.open, q) { NameTree.rows(shown, st.open, allOpen = q.isNotEmpty()) }
    // a folder at the top level and the rows under it; the styles that are in no folder
    val folders = ArrayList<Pair<TreeRow.Group, List<TreeRow>>>()
    val loose = ArrayList<TreeRow.Leaf>()
    var i = 0
    while (i < rows.size) {
        val r = rows[i++]
        if (r is TreeRow.Group && r.depth == 0) {
            val inside = ArrayList<TreeRow>()
            while (i < rows.size && rows[i].depth > 0) inside += rows[i++]
            folders += r to inside
        } else if (r is TreeRow.Leaf) loose += r
    }
    val toggle = { g: TreeRow.Group -> st.open = if (g.open) st.open - g.path else st.open + g.path }
    if (folders.isNotEmpty()) {
        PanelSection(stringResource(R.string.p12_style_folders, folders.size))
        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
            verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for ((g, inside) in folders) {
                val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
                Column(Modifier.fillMaxWidth().clip(shape).background(c.header).border(DtTheme.sizes.border, if (g.open) c.accentTab else c.border, shape)) {
                    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(role = Role.Button) { toggle(g) }
                        .semantics { contentDescription = "style folder ${g.label} ${if (g.open) "open" else "closed"}" }
                        .padding(horizontal = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                        DtIconImage(DtIcon.Folder, null, activeTabText(g.open, c.textMuted), DtTheme.sizes.icon)
                        DtText(g.label, DtTheme.type.label, activeTabText(g.open, c.textStrong), Modifier.weight(1f), middle = true)
                        DtText("${g.count}", DtTheme.type.small, c.textMuted)
                        DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, if (g.open) Modifier else Modifier.rotate(-90f))
                    }
                    if (g.open && inside.isNotEmpty()) {
                        Divider()
                        Column(Modifier.fillMaxWidth().background(c.panel).padding(vertical = DtTheme.space.s1)) {
                            StyleRows(inside, enabled, st.grid, onApply, onInfo, toggle)
                        }
                    }
                }
            }
        }
    }
    if (loose.isNotEmpty()) {
        PanelSection(stringResource(R.string.p12_loose_styles, loose.size))
        Column(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1)) { StyleRows(loose, enabled, st.grid, onApply, onInfo, toggle) }
    }
}

/** P12: rows inside a folder card or the loose styles: sub-folders as folding rows, styles as rows or as tiles in two columns. */
@Composable
private fun StyleRows(rows: List<TreeRow>, enabled: Boolean, grid: Boolean, onApply: (String) -> Unit, onInfo: (String) -> Unit, toggle: (TreeRow.Group) -> Unit) {
    val c = DtTheme.colors
    var i = 0
    while (i < rows.size) {
        val r = rows[i]
        // the card already insets its rows: one step less than the depth
        val inset = DtTheme.space.s2 + DtTheme.space.s3 * maxOf(0, r.depth - 1)
        when (r) {
            is TreeRow.Group -> {
                Row(Modifier.fillMaxWidth().height(DtTheme.sizes.row)
                    .clickable(role = Role.Button) { toggle(r) }
                    .semantics { contentDescription = "style folder ${r.label} ${if (r.open) "open" else "closed"}" }
                    .padding(start = inset, end = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                    DtIconImage(DtIcon.ChevronDown, null, activeTabText(r.open, c.textMuted), DtTheme.sizes.icon, if (r.open) Modifier else Modifier.rotate(-90f))
                    DtIconImage(DtIcon.Folder, null, c.textMuted, DtTheme.sizes.icon)
                    DtText(r.label, DtTheme.type.label, activeTabText(r.open, c.text), Modifier.weight(1f), middle = true)
                    DtText("${r.count}", DtTheme.type.small, c.textMuted)
                }
                i++
            }
            is TreeRow.Leaf -> if (!grid) {
                // brief X5: a long press opens the style's page (content, preview, edit, export), desktop's hover
                Row(Modifier.fillMaxWidth().height(DtTheme.sizes.row)
                    .combinedClickable(role = Role.Button, onLongClickLabel = "style page", onLongClick = { onInfo(r.name) }) { if (enabled) onApply(r.name) }
                    .semantics { contentDescription = "apply style ${r.name}" }
                    .padding(start = inset + DtTheme.sizes.icon + DtTheme.space.s1, end = DtTheme.space.s2), verticalAlignment = Alignment.CenterVertically) {
                    DtText(r.label, DtTheme.type.label, if (enabled) c.text else c.textDisabled, middle = true)
                }
                i++
            } else {
                // the styles side by side until the next folder row
                val run = ArrayList<TreeRow.Leaf>()
                while (i < rows.size && rows[i] is TreeRow.Leaf && rows[i].depth == r.depth) run += rows[i++] as TreeRow.Leaf
                Column(Modifier.fillMaxWidth().padding(start = inset, end = DtTheme.space.s2, top = DtTheme.space.hair, bottom = DtTheme.space.hair),
                    verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                    for (pair in run.chunked(STYLE_GRID_COLUMNS)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                        for (l in pair) {
                            val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
                            Box(Modifier.weight(1f).height(DtTheme.sizes.touch + DtTheme.space.s3).clip(shape).background(c.sliderTrack)
                                .border(DtTheme.sizes.border, c.border, shape)
                                .combinedClickable(role = Role.Button, onLongClickLabel = "style page", onLongClick = { onInfo(l.name) }) { if (enabled) onApply(l.name) }
                                .semantics { contentDescription = "apply style ${l.name}" }
                                .padding(horizontal = DtTheme.space.s2), contentAlignment = Alignment.CenterStart) {
                                DtText(l.label, DtTheme.type.small, if (enabled) c.text else c.textDisabled, maxLines = 2)
                            }
                        }
                        repeat(STYLE_GRID_COLUMNS - pair.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

private const val STYLE_GRID_COLUMNS = 2

// ------------------------------------------------------------------ sheets

@Composable
private fun BoxScope.Sheets(s: LtSheet, ui: LighttableUi, a: LighttableActions, pendingDelete: List<LibraryImage>, open: (LtSheet) -> Unit,
                            filterInDrawer: Boolean, close: () -> Unit) {
    val maxW = DtTheme.sizes.formMaxWidth
    // the filter rules' own sheets go back to the filter sheet (from the drawer's module: they just close)
    val back = { if (filterInDrawer) close() else open(LtSheet.Filter) }
    val f = ui.filters
    // brief X8: with desktop's "ask before …" off, the action runs without its question
    unasked(s, ui, pendingDelete)?.let { run -> LaunchedEffect(s) { run(a); close() }; return }
    when (s) {
        LtSheet.Filter -> FilterSheet(ui, a, open, close)
        LtSheet.FilterAdd -> Sheet(stringResource(R.string.lt_add_filter_rule), back, maxW) {
            for (p in FilterProp.entries) SheetItem(Dt10n.tr(p.label), f.rules.size < Filters.MAX_RULES) { a.onFilters(f.add(FilterRule.new(p))); back() }
        }
        is LtSheet.RatingPresets -> f.rules.getOrNull(s.index)?.let { r ->
            Sheet(Dt10n.tr("rating"), back, maxW) {
                for (p in RatingFilter.CHOICES) SheetItem(p.label, true, selected = r.rating == p) {
                    a.onFilters(f.set(s.index, r.copy(on = true, min = p.min, max = p.max))); back()
                }
            }
        }
        is LtSheet.FilterText -> f.rules.getOrNull(s.index)?.let { r ->
            TextEntrySheet(stringResource(R.string.lt_text_search), stringResource(R.string.lt_text_search_hint), r.value, number = false, onClose = back) { t ->
                a.onFilters(f.set(s.index, r.copy(on = true, value = t.trim()))); back(); null
            }
        }
        is LtSheet.FilterValue -> f.rules.getOrNull(s.index)?.let { r ->
            fun set(v: String) { a.onFilters(f.set(s.index, r.copy(on = true, value = v))); back() }
            Sheet(Dt10n.tr(r.prop.label), back, maxW) {
                SheetItem(allWord(), true, selected = r.value.isEmpty()) { set("") }
                when (r.prop) {
                    FilterProp.FILE_TYPE -> {
                        for (v in listOf(FilterRule.FILE_RAW, FilterRule.FILE_NON_RAW)) SheetItem(fileTypeWord(v), true, selected = r.value == v) { set(v) }
                        for ((v, n) in ui.values[CollectionKind.FORMAT].orEmpty()) SheetItem("$v ($n)", true, selected = r.value == v) { set(v) }
                    }
                    FilterProp.DATE_TAKEN -> { for (n in dateTree(ui.values[CollectionKind.DATE_TAKEN].orEmpty())) DateRow(n, 0, r.value) { set(it) } }
                    else -> {
                        val kind = r.prop.kind ?: CollectionKind.ISO
                        for ((v, n) in choices(kind, ui)) SheetItem("${ruleWord(kind, v)} ($n)", true, selected = r.value == v) { set(v) }
                    }
                }
            }
        }
        LtSheet.Sort -> SortSheet(ui.sort, a.onSort, close)
        // brief P8f item 2: desktop's grouped property list
        is LtSheet.RuleKind -> Sheet(stringResource(R.string.lt_collection_property), close, maxW) {
            val cur = ui.collection.rules.getOrNull(s.index)
            for (g in CollectionGroup.entries) {
                SheetSection(Dt10n.tr(g.label))
                for (k in CollectionKind.entries.filter { it.group == g && it.inCollectionsModule && (ui.lplIncluded || it != CollectionKind.LPL) }) SheetItem(Dt10n.tr(k.label), true, selected = cur?.kind == k, icon = kindIcon(k)) {
                    val r = CollectionRule(k, if (k == CollectionKind.LPL) CollectionRule.LPL_ANY else "", cur?.mode ?: RuleMode.AND)
                    a.onCollection(setRule(ui.collection, s.index, r)); open(LtSheet.RuleValue(s.index))
                }
            }
        }
        is LtSheet.RuleValue -> ui.collection.rules.getOrNull(s.index)?.let { r ->
            fun set(v: String) { a.onCollection(setRule(ui.collection, s.index, r.copy(value = v))); close() }
            val vals = ui.values[r.kind].orEmpty()
            Sheet(Dt10n.tr(r.kind.label), close, maxW) {
                val any = if (r.kind == CollectionKind.LPL) CollectionRule.LPL_ANY else ""
                SheetItem(if (r.kind == CollectionKind.LPL) stringResource(R.string.lt_all_servers) else allWord(), true, selected = r.value.isEmpty() || r.value == CollectionRule.LPL_ANY) { set(any) }
                when {
                    r.kind == CollectionKind.FOLDER -> { for (n in ui.folders) FolderRow(n, 0, r.value, { open(LtSheet.Folder(it)) }) { set(it) } }
                    r.kind.isDate -> { for (n in dateTree(vals)) DateRow(n, 0, r.value) { set(it) } }
                    // film roll: a flat list of the folders by name
                    r.kind == CollectionKind.FILM_ROLL -> { for ((v, n) in vals.sortedBy { it.first.substringAfterLast('/').lowercase(Locale.ROOT) })
                        SheetItem("${v.substringAfterLast('/')} ($n)", true, selected = v == r.value) { set(v) } }
                    // brief X3: a text value picked from the list is the whole value (desktop adds wildcards to typed text)
                    r.kind.isText -> { for ((v, n) in vals) TextPattern.exact(v).let { t -> SheetItem("${ruleWord(r.kind, v)} ($n)", true, selected = t == r.value) { set(t) } } }
                    else -> { for ((v, n) in choices(r.kind, ui)) SheetItem("${ruleValueLabel(CollectionRule(r.kind, v))} ($n)", true, selected = v == r.value) { set(v) } }
                }
                // brief X3: desktop's range text for numbers and dates, and its typed pattern for every text property
                if (r.kind.isNumber || r.kind.isDate) SheetItem(stringResource(R.string.x3_range_dots), true, icon = DtIcon.Filter) { open(LtSheet.RuleRange(s.index)) }
                if (r.kind.isNumber || r.kind.isDate || r.kind.isText || r.kind == CollectionKind.FILENAME || r.kind == CollectionKind.TAG)
                    SheetItem(stringResource(R.string.x3_type_value_dots), true, icon = DtIcon.Edit) { open(LtSheet.RuleText(s.index)) }
            }
        }
        is LtSheet.RuleRange -> ui.collection.rules.getOrNull(s.index)?.let { r ->
            val m = remember(r.kind, ui.numbers, ui.values) { RangeModel.of(r.kind, ui) }
            val (lo, hi) = m.indices(r.value)
            Sheet(stringResource(R.string.x3_range_of, Dt10n.tr(r.kind.label)), close, maxW) {
                Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
                    RangeSlider(r.kind, m.stops, lo, hi, Dt10n.tr(r.kind.label)) { l, h -> a.onCollection(setRule(ui.collection, s.index, r.withRange(m, l, h))) }
                }
                Note(stringResource(R.string.x3_range_text, r.value.ifEmpty { allWord() }))
                if (r.kind.isDate) Note(stringResource(R.string.x3_date_help))
                else Note(stringResource(R.string.x3_number_help))
                SheetItem(stringResource(R.string.x3_type_value_dots), true, icon = DtIcon.Edit) { open(LtSheet.RuleText(s.index)) }
                SheetItem(stringResource(R.string.x3_done), true) { close() }
            }
        }
        is LtSheet.RuleText -> ui.collection.rules.getOrNull(s.index)?.let { r ->
            val hint = when { r.kind.isDate -> "[2024:01;2024:06]"; r.kind.isNumber -> "[100;400]"; else -> "%" }
            TextEntrySheet(Dt10n.tr(r.kind.label), hint, r.value, number = false, onClose = close) { t ->
                val v = t.trim()
                when {
                    v.isNotEmpty() && r.kind.isNumber && app.dtandroid.library.NumberQuery.parse(v) == null -> AppText.get(R.string.x3_bad_number)
                    v.isNotEmpty() && r.kind.isDate && app.dtandroid.library.DateQuery.parse(v) == null -> AppText.get(R.string.x3_bad_date)
                    else -> { a.onCollection(setRule(ui.collection, s.index, r.copy(value = v))); close(); null }
                }
            }
        }
        is LtSheet.RuleCombine -> ui.collection.rules.getOrNull(s.index)?.let { r ->
            Sheet(stringResource(R.string.lt_rule_n, s.index + 1, Dt10n.tr(r.kind.label)), close, maxW) {
                for (m in RuleMode.entries) SheetItem(Dt10n.tr(m.label), true, selected = r.mode == m) {
                    a.onCollection(setRule(ui.collection, s.index, r.copy(mode = m))); close()
                }
            }
        }
        is LtSheet.Quick -> ui.rows.firstOrNull { it.key == s.key }?.let { QuickSheet(it, ui, a, open, close) }
        is LtSheet.Info -> Sheet(Dt10n.tr("image information"), close, maxW) {
            Column(Modifier.fillMaxWidth().semantics { contentDescription = "image information" }) { InfoModule(ui.rows.firstOrNull { it.key == s.key }, ui, a) }
        }
        // brief P8i item 2: the ⋮ of the "n selected" header while a long press selects
        // brief P8j item 4: the action bar's "more"
        LtSheet.SelectionMenu -> Sheet("${ui.selection.size} selected", close, maxW) {
            val all = ui.rows.map { it.key }
            val chosen = ui.rows.filter { it.key in ui.selection }
            // P9g: from a photo selected by a tap: multi-select, keeping it (the "n selected" tab is gone while photos are selected)
            // P12b: the full-screen preview of the selection (one photo: of the collection, from that photo)
            SheetItem(stringResource(R.string.preview_full_screen), chosen.isNotEmpty()) { close(); ui.previewFrom()?.let(a.onPreview) }
            // brief X9: desktop's slideshow (of the selection) and print view
            SheetItem(Dt10n.tr("slideshow"), chosen.isNotEmpty(), icon = DtIcon.Play) {
                close(); Slideshow.start(ui.rows.map { it.key }, ui.selection, null, ui.x9.slideshowDelay)?.let(a.x9.onSlideshow)
            }
            SheetItem(stringResource(R.string.x9_print_dots), chosen.isNotEmpty(), icon = DtIcon.Print) { close(); a.x9.onPrint(chosen) }
            if (!ui.sel.multiActive) SheetItem(stringResource(R.string.lt_select_more), true) { ui.sel.enterMulti().let { a.onSelect(it.keys, it.multi) }; close() }
            SheetItem(Dt10n.tr("select all"), ui.selection.size < all.size) { ui.sel.selectAll(all).let { a.onSelect(it.keys, it.multi) }; close() }
            // none: multi-select ends with the last photo, the tab bar comes back
            SheetItem(Dt10n.tr("select none"), ui.selection.isNotEmpty()) { a.onSelect(emptySet(), false); close() }
            SheetItem(Dt10n.tr("image information"), chosen.size == 1) { chosen.singleOrNull()?.let { open(LtSheet.Info(it.key)) } }
            SheetItem(Dt10n.tr("invert selection"), all.isNotEmpty()) { ui.sel.invert(all).let { a.onSelect(it.keys, it.multi) }; close() }
            SheetItem(stringResource(R.string.lt_actions_dots), true) {
                close()
                if (RightModule.ACTIONS !in ui.rightModules) a.onRightModule(RightModule.ACTIONS)
                a.onRight(true)
            }
            SheetItem(Dt10n.tr("duplicate"), chosen.isNotEmpty()) { a.onDuplicate(chosen); close() }
            SheetItem(Dt10n.tr("paste history"), ui.canPaste && chosen.isNotEmpty()) { a.onPaste(chosen); close() }
            SheetItem(stringResource(R.string.lt_export_dots), chosen.isNotEmpty()) { a.onExport(chosen); close() }
            // brief X2: the new actions on selection, as the selection bar can hold them
            SheetItem(stringResource(R.string.x2_rotate_ccw), chosen.isNotEmpty()) { a.onRotate(chosen, 0); close() }
            SheetItem(stringResource(R.string.x2_rotate_cw), chosen.isNotEmpty()) { a.onRotate(chosen, 1); close() }
            SheetItem(Dt10n.tr("copy..."), chosen.isNotEmpty()) { open(LtSheet.CopyConfirm(chosen.map { it.key }.toSet())) }
            SheetItem(Dt10n.tr("move..."), chosen.isNotEmpty()) { open(LtSheet.MoveConfirm(chosen.map { it.key }.toSet())) }
            SheetItem(Dt10n.tr("group"), chosen.size > 1) { a.onGroup(chosen); close() }
            SheetItem(stringResource(R.string.x2_paste_metadata), ui.canPasteMeta && ui.metaWhat.any && chosen.isNotEmpty()) { a.onPasteMeta(chosen); close() }
        }
        LtSheet.Confirm -> Sheet(stringResource(R.string.lt_delete_n_q, pendingDelete.size), close, maxW) {
            // brief P8i item 4: the folders' files are deleted (File.delete: no MediaStore entry, so no Android trash), no undo
            Note(stringResource(R.string.lt_confirm_note))
            SheetItem(stringResource(R.string.common_delete), true, destructive = true) { a.onDelete(pendingDelete); close() }
            SheetItem(stringResource(R.string.lt_cancel), true) { close() }
        }
        LtSheet.Discard -> Sheet(stringResource(R.string.lt_discard_n_q, ui.actOn.size), close, maxW) {
            Note(stringResource(R.string.lt_discard_note))
            SheetItem(Dt10n.tr("discard history"), true) { a.onDiscardHistory(ui.actOn); close() }
            SheetItem(stringResource(R.string.lt_cancel), true) { close() }
        }
        LtSheet.NewStyle -> {
            var withOrder by remember { mutableStateOf(true) }
            TextEntrySheet(stringResource(R.string.lt_new_style), stringResource(R.string.lt_name_hint), "", number = false, onClose = close,
                extra = { ToggleControl(Dt10n.tr("module order"), withOrder, enabled = true) { withOrder = !withOrder } }) { t ->
                val name = t.trim()
                val one = ui.actOn.singleOrNull()
                when {
                    name.isEmpty() -> AppText.get(R.string.lt_type_name)
                    one == null -> AppText.get(R.string.lt_choose_one)
                    else -> { a.onCreateStyle(one, name, withOrder); close(); null }
                }
            }
        }
        is LtSheet.StyleInfo -> LtStyleInfoSheet(s.name, ui, a, open, close)
        is LtSheet.StyleEdit -> ui.styleDetails.firstOrNull { it.name == s.name }?.let { st ->
            StyleEditSheet(st, s.duplicate, ui.styleNote, maxW, { op -> app.dtandroid.schema.Dt10n.tr(op) }, onClose = { open(LtSheet.StyleInfo(s.name)) }) { ch ->
                a.onEditStyle(s.name, ch); open(LtSheet.StyleInfo(ch.name ?: s.name))
            }
        }
        LtSheet.StyleExport -> StyleExportSheet(ui.styleDetails, emptySet(), ui.styleNote, maxW, close) { names -> a.onExportStyles(names); close() }
        is LtSheet.StyleRemove -> Sheet(stringResource(R.string.x5_remove_style_q), close, maxW) {
            Note(stringResource(R.string.x5_remove_style_note, app.dtandroid.darkroom.DtNames.display(s.name)))
            SheetItem(Dt10n.tr("remove"), true, destructive = true) { a.onDeleteStyle(s.name); close() }
            SheetItem(stringResource(R.string.lt_cancel), true) { close() }
        }
        is LtSheet.NewTag -> TextEntrySheet(stringResource(R.string.lt_new_tag), "a|b|c", "", number = false, onClose = close) { t ->
            val name = t.trim()
            val targets = s.keys?.let { k -> ui.rows.filter { it.key in k } } ?: ui.actOn
            when {
                name.isEmpty() -> AppText.get(R.string.lt_type_name)
                name.startsWith("darktable|") || name == "darktable" -> AppText.get(R.string.lt_tag_darktable)
                else -> { a.onAttachTag(targets, name); close(); null }
            }
        }
        is LtSheet.Folder -> findFolder(ui.folders, s.path)?.let { n ->
            val phone = isPhoneFolder(n.path)
            // brief P9i: the scan's line is shown here once "rescan" or the switch was used (the drawer hides the grid's)
            var scanned by remember(n.path) { mutableStateOf(false) }
            val inherited = ui.rawOnlyFolders.firstOrNull { n.path.startsWith("$it/") }
            val rawOnly = inherited != null || n.path in ui.rawOnlyFolders
            Sheet("${n.name} · ${photos(n.count)}", close, maxW) {
                if (n.formats.isNotEmpty()) Note(n.formatLine)
                if (scanned) Note(if (ui.scanning) stringResource(R.string.lt_reading_folder) else ui.message ?: stringResource(R.string.lt_read_again))
                SheetItem(stringResource(R.string.lt_rescan), true) { scanned = true; a.onRescanFolder(n.path) }
                if (phone) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                        ToggleControl(stringResource(R.string.lt_ignore_non_raw), rawOnly, inherited == null) { scanned = true; a.onFolderRawOnly(n.path, !rawOnly) }
                    }
                    if (inherited != null) Note(stringResource(R.string.lt_set_on_parent, inherited.substringAfterLast('/')))
                    else if (rawOnly) Note(stringResource(R.string.lt_raw_only_note))
                    val flat = n.path in ui.flatFolders
                    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
                        ToggleControl(stringResource(R.string.lt_include_subfolders), !flat, true) { scanned = true; a.onFolderSubfolders(n.path, flat) }
                    }
                }
                if (!phone) Note(stringResource(R.string.lt_lpl_folder_note))
                SheetItem(stringResource(R.string.lt_rename_dots), phone) { open(LtSheet.FolderRename(n.path)) }
                // brief P9k: desktop's "update path to files…" (the files were moved or renamed outside the app)
                if (phone) SheetItem(stringResource(R.string.lt_update_path), true) { a.onUpdateFolderPath(n.path); close() }
                SheetItem(if (phone) stringResource(R.string.lt_remove_from_library) else stringResource(R.string.lt_remove_from_phone), true, destructive = true) { open(LtSheet.FolderRemove(n.path)) }
            }
        }
        is LtSheet.FolderRemove -> findFolder(ui.folders, s.path)?.let { n ->
            val phone = isPhoneFolder(n.path)
            Sheet(if (phone) stringResource(R.string.lt_remove_from_library_q, n.name) else stringResource(R.string.lt_remove_from_phone_q, n.name), close, maxW) {
                Note(if (phone) "The folder and its ${photos(n.count)} leave the library. The files stay on the phone, with their edits; add the folder again to bring it back."
                    else "Its ${photos(n.count)} are removed from this phone only; they stay in LightPhotoLibrary. Photos with edits not synced yet are kept and listed.")
                SheetItem(Dt10n.tr("remove"), true, destructive = true) { a.onRemoveFolder(n.path); close() }
                SheetItem(stringResource(R.string.lt_cancel), true) { close() }
            }
        }
        LtSheet.ImportParameters -> ImportParametersSheet(ui.importParams, a.onImportParams, close, maxW)
        is LtSheet.FolderRename -> findFolder(ui.folders, s.path)?.let { n ->
            TextEntrySheet(stringResource(R.string.lt_rename_n, n.name), stringResource(R.string.lt_folder_name), n.name, number = false, onClose = close) { t ->
                val name = t.trim()
                val problem = app.dtandroid.library.LibraryScanner.folderNameProblem(name)
                when {
                    problem != null -> problem
                    name == n.name -> { close(); null }
                    else -> { a.onRenameFolder(n.path, name); close(); null }
                }
            }
        }
        // brief X2: move takes the files away from where they are (a copy, then the originals removed): asked first
        is LtSheet.MoveConfirm -> {
            val list = ui.rows.filter { it.key in s.keys }
            Sheet(pluralStringResource(R.plurals.x2_move_q, list.size, list.size), close, maxW) {
                Note(stringResource(R.string.x2_move_note))
                SheetItem(Dt10n.tr("move..."), list.isNotEmpty(), destructive = true) { a.onMoveFiles(list); close() }
                SheetItem(stringResource(R.string.lt_cancel), true) { close() }
            }
        }
        // brief X8: desktop's "ask before removing images from the library" / "… copying images to new film roll folder"
        is LtSheet.RemoveConfirm -> {
            val list = ui.rows.filter { it.key in s.keys }
            Sheet(pluralStringResource(R.plurals.x8_remove_q, list.size, list.size), close, maxW) {
                Note(stringResource(R.string.x8_remove_note))
                SheetItem(Dt10n.tr("remove"), list.isNotEmpty(), destructive = true) { a.onRemove(list); close() }
                SheetItem(stringResource(R.string.lt_cancel), true) { close() }
            }
        }
        is LtSheet.CopyConfirm -> {
            val list = ui.rows.filter { it.key in s.keys }
            Sheet(pluralStringResource(R.plurals.x8_copy_q, list.size, list.size), close, maxW) {
                Note(stringResource(R.string.x8_copy_note))
                SheetItem(Dt10n.tr("copy..."), list.isNotEmpty()) { a.onCopyFiles(list); close() }
                SheetItem(stringResource(R.string.lt_cancel), true) { close() }
            }
        }
        is LtSheet.ClearMetaConfirm -> {
            val list = ui.rows.filter { it.key in s.keys }
            Sheet(pluralStringResource(R.plurals.x2_clear_meta_q, list.size, list.size), close, maxW) {
                Note(stringResource(R.string.x2_clear_meta_note, metaWhatWords(ui.metaWhat)))
                SheetItem(Dt10n.tr("clear"), list.isNotEmpty(), destructive = true) { a.onClearMeta(list); close() }
                SheetItem(stringResource(R.string.lt_cancel), true) { close() }
            }
        }
        // brief X2: desktop's metadata editor ☰ › preferences: per field visible and private (private: left out of exports)
        is LtSheet.Geo -> GeoSheets(s.sheet, ui, a, GEO_EDIT, close)
        LtSheet.OtherViews -> OtherViewsSheet({ v -> v == OtherView.MAP || ui.rows.isNotEmpty() }, a.x9.onOtherView, close)
        LtSheet.MetadataPrefs -> Sheet(stringResource(R.string.x2_metadata_prefs), close, maxW) {
            Note(stringResource(R.string.x2_metadata_prefs_note))
            for (k in LighttableUi.METADATA_FIELDS) {
                val p = ui.metadataPrefs[k] ?: MetaFieldPref()
                SheetSection(fieldLabel(k))
                Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page).semantics { contentDescription = "preferences $k" }) {
                    PanelToggle(Dt10n.tr("visible"), p.visible) { a.onMetadataPref(k, p.copy(visible = !p.visible)) }
                    PanelToggle(Dt10n.tr("private"), p.private) { a.onMetadataPref(k, p.copy(private = !p.private)) }
                }
            }
        }
        is LtSheet.Field -> TextEntrySheet(fieldLabel(s.name), if (ui.metadata.containsKey(s.name) && ui.metadata[s.name] == null) "<leave unchanged>" else s.name,
            ui.metadata[s.name].orEmpty(), number = false, onClose = close) { t -> a.onMetadata(ui.actOn, s.name, t); close(); null }
    }
}

/**
 * Brief X5: a style's page in the lighttable (desktop shows the content and a preview on hover): name, description, its
 * modules, the preview on the first photo acted on (made when the page opens, if "preview" is on), apply, edit, duplicate,
 * export, remove.
 */
@Composable
private fun BoxScope.LtStyleInfoSheet(name: String, ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, close: () -> Unit) {
    val st = ui.styleDetails.firstOrNull { it.name == name }
    val photo = ui.actOn.firstOrNull()
    if (ui.stylePreviewOn && photo != null && st != null) androidx.compose.runtime.LaunchedEffect(name, photo.key) { a.onStylePreview(name, photo) }
    Sheet(app.dtandroid.darkroom.DtNames.leaf(name), close, DtTheme.sizes.formMaxWidth) {
        if (st == null) Note(stringResource(R.string.sty_no_longer)) else LtStyleInfoBody(st, name, ui, a, open, photo)
    }
}

@Composable
private fun LtStyleInfoBody(st: app.dtandroid.engine.api.Style, name: String, ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit,
                            photo: LibraryImage?) {
    val c = DtTheme.colors
    run {
        DtText(app.dtandroid.darkroom.DtNames.display(st.name), DtTheme.type.label, c.textMuted, maxLines = 3)
        if (st.description.isNotEmpty()) DtText(st.description, DtTheme.type.body, c.text, Modifier.padding(top = DtTheme.space.s1), maxLines = 6)
        SheetSection(stringResource(R.string.sty_modules_n, st.items.size))
        for (it in st.items.sortedBy { i -> i.num }) {
            val l = instanceLabel(it.instanceName)
            DtText((Dt10n.tr(it.op) + if (l.isEmpty()) "" else " $l") + if (it.enabled) "" else " " + stringResource(R.string.x5_off_mark),
                DtTheme.type.body, if (it.problem == null) c.textStrong else c.textDisabled, Modifier.padding(vertical = DtTheme.space.hair))
        }
        val pv = ui.stylePreview?.takeIf { it.style == name && photo != null && it.photo == photo.xmpPath }
        if (photo != null) {
            StylePreviewBox(pv?.image?.let { remember(it) { it.toImageBitmap() } }, ui.stylePreviewOn, busy = pv?.busy == true, note = pv?.note,
                onToggle = a.onStylePreviewToggle)
        } else Note(stringResource(R.string.x5_preview_no_photo))
        ui.styleNote?.let { Note(it) }
        SheetItem(stringResource(R.string.x5_apply_n, ui.actOn.size), ui.actOn.isNotEmpty() && st.usable) { a.onApplyStyle(ui.actOn, name) }
        SheetItem(stringResource(R.string.x5_edit_dots), st.usable) { open(LtSheet.StyleEdit(name)) }
        SheetItem(stringResource(R.string.x5_duplicate_dots), st.usable) { open(LtSheet.StyleEdit(name, duplicate = true)) }
        SheetItem(stringResource(R.string.x5_export_dots), true) { a.onExportStyles(listOf(name)) }
        if (!app.dtandroid.darkroom.DtNames.shipped(name)) SheetItem(Dt10n.tr("remove"), true, destructive = true) { open(LtSheet.StyleRemove(name)) }
    }
}

/** rule [i] of [c] set to [r]; [i] = the number of rules adds it */
private fun setRule(c: Collection, i: Int, r: CollectionRule): Collection = when {
    i == 0 -> c.copy(rule = r)
    i - 1 < c.narrow.size -> c.copy(narrow = c.narrow.mapIndexed { j, o -> if (j == i - 1) r else o })
    c.narrow.size < Collection.MAX_NARROW -> c.copy(narrow = c.narrow + r)
    else -> c
}

/**
 * Brief P8f item 1: darktable's collection filters: a short list of rules, each a compact widget with its on / off and
 * remove controls, "+ add rule" and "reset". Three rules fit a 360 x 780 dp phone without scrolling.
 */
@Composable
private fun BoxScope.FilterSheet(ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, close: () -> Unit) {
    Sheet(Dt10n.tr("collection filters"), close, DtTheme.sizes.formMaxWidth) { FilterRules(ui.filters, a, open, withReset = true, ui = ui) }
}

/** Brief P8f item 1 / P8g item 2: the filter rules, "+ add rule" (and "reset" in the sheet; the module has it in its band). */
@Composable
private fun FilterRules(f: Filters, a: LighttableActions, open: (LtSheet) -> Unit, withReset: Boolean = false, ui: LighttableUi) {
    if (f.rules.isEmpty()) DtNote(stringResource(R.string.lt_no_rules))
    for ((i, r) in f.rules.withIndex()) FilterRuleBlock(i, r, f, a, open, ui)
    Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        DtTextButton(stringResource(R.string.btn_add_rule), { open(LtSheet.FilterAdd) }, Modifier.semantics { contentDescription = "add filter rule" },
            compact = true, enabled = f.rules.size < Filters.MAX_RULES)
        if (withReset) DtTextButton(Dt10n.tr("reset"), { a.onFilters(Filters()) }, compact = true, enabled = f != Filters())
    }
}

@Composable
private fun FilterRuleBlock(i: Int, r: FilterRule, f: Filters, a: LighttableActions, open: (LtSheet) -> Unit, ui: LighttableUi) {
    val c = DtTheme.colors
    val name = Dt10n.tr(r.prop.label)
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "filter rule $name" }) {
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.row), verticalAlignment = Alignment.CenterVertically) {
            DtText(name, DtTheme.type.label, if (r.on) c.textStrong else c.textDisabled, Modifier.weight(1f))
            if (r.prop == FilterProp.RATING) DtIconButton(DtIcon.More, "rating presets", c.text, { open(LtSheet.RatingPresets(i)) })
            DtIconButton(DtIcon.Power, if (r.on) "switch off $name" else "switch on $name", if (r.on) c.accent else c.textMuted,
                { a.onFilters(f.set(i, r.copy(on = !r.on))) })
            DtIconButton(DtIcon.Close, "remove $name", c.textMuted, { a.onFilters(f.remove(i)) })
        }
        Box(Modifier.fillMaxWidth().alpha(if (r.on) 1f else DtTheme.alpha.dimmed)) {
            when (r.prop) {
                FilterProp.RATING -> RatingRange(r.min, r.max) { lo, hi -> a.onFilters(f.set(i, r.copy(on = true, min = lo, max = hi))) }
                FilterProp.COLOR_LABEL -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                    for (n in 0..4) DtChoice("", if (r.labels and (1 shl n) != 0) ChoiceState.ON else ChoiceState.OFF,
                        { a.onFilters(f.set(i, r.copy(on = true, labels = r.labels xor (1 shl n)))) }, Modifier.weight(1f),
                        description = "label filter ${LABEL_NAMES[n]}") {
                        Box(Modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(c.label(n)))
                    }
                    // desktop's and / or between the labels
                    DtChoice(Dt10n.tr(if (r.allLabels) "and" else "or"), ChoiceState.OFF, { a.onFilters(f.set(i, r.copy(allLabels = !r.allLabels))) },
                        description = if (r.allLabels) "labels all of them" else "labels any of them")
                }
                FilterProp.TEXT -> ListControl(Dt10n.tr("search"), r.value.ifBlank { "type words…" }, true) { open(LtSheet.FilterText(i)) }
                FilterProp.FILE_TYPE -> ListControl(Dt10n.tr("type"), fileTypeWord(r.value), true) { open(LtSheet.FilterValue(i)) }
                // brief X3: desktop's range widgets as a two-thumb slider over the library's values (histogram behind)
                else -> if (r.prop.isRange) {
                    val kind = r.prop.kind!!
                    val m = remember(kind, ui.numbers) { RangeModel.of(kind, ui) }
                    val (lo, hi) = m.indices(r.value)
                    RangeSlider(kind, m.stops, lo, hi, name) { l, h -> a.onFilters(f.set(i, r.copy(on = true, value = m.text(l, h)))) }
                } else ListControl(Dt10n.tr("value"), r.value.ifEmpty { allWord() }.let { v -> r.prop.kind?.let { ruleWord(it, v) } ?: v }, true) { open(LtSheet.FilterValue(i)) }
            }
        }
    }
}

/** the rating range widget's cells: rejected, not rated, 1 to 5 stars */
private val RATING_CELLS = (-1..5).toList()

/**
 * Brief P8f item 1: desktop's rating range widget: rejected · not rated · ★1 … ★5 in one row; a tap on a cell chooses that
 * value alone, a drag across cells the range between them (both ends included).
 */
@Composable
private fun RatingRange(min: Int, max: Int, onChange: (Int, Int) -> Unit) {
    val c = DtTheme.colors
    var drag by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val lo = drag?.let { minOf(it.first, it.second) } ?: min
    val hi = drag?.let { maxOf(it.first, it.second) } ?: max
    val change by rememberUpdatedState(onChange)
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.ratingCell).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.raised)
            .pointerInput(Unit) {
                fun at(x: Float) = RATING_CELLS[(x / (size.width.toFloat() / RATING_CELLS.size)).toInt().coerceIn(0, RATING_CELLS.size - 1)]
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = at(down.position.x)
                    var end = start
                    drag = start to end
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val e = at(ch.position.x)
                        if (e != end) { end = e; drag = start to end }
                        ch.consume()
                    }
                    drag = null
                    change(minOf(start, end), maxOf(start, end))
                }
            }
            .semantics { contentDescription = "rating range ${RatingFilter.of(min, max).label}" },
    ) {
        for (v in RATING_CELLS) {
            val inRange = v in lo..hi
            Box(Modifier.weight(1f).fillMaxHeight().then(if (inRange) Modifier.background(c.accent) else Modifier)
                .semantics { contentDescription = "rating cell ${RatingFilter.word(v)}"; selected = inRange }, contentAlignment = Alignment.Center) {
                DtText(when { v < 0 -> "✕"; v == 0 -> "☆"; else -> "$v★" }, DtTheme.type.label, if (inRange) c.bg else c.textStrong)
            }
        }
    }
}

/** Brief P8f item 2: one row of the year › month › day tree (dates of the collection and of the date filter). */
@Composable
private fun DateRow(n: DateNode, depth: Int, chosen: String, onChoose: (String) -> Unit) {
    var expanded by remember(n.value) { mutableStateOf(chosen.startsWith(n.value) && chosen != n.value) }
    val c = DtTheme.colors
    val label = if (depth == 1) n.label.toIntOrNull()?.let { java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH).lowercase(Locale.ROOT) } ?: n.label else n.label
    Row(
        Modifier.fillMaxWidth().background(if (n.value == chosen) c.selected else c.panel)
            // owner, 10 Dec 2026: a double tap opens or closes a year or month, as a folder of the collections tree
            .combinedClickable(role = Role.Button, onDoubleClick = if (n.children.isEmpty()) null else ({ expanded = !expanded })) { onChoose(n.value) }
            .padding(start = DtTheme.space.s3 * depth).semantics { contentDescription = "date ${n.value} ${n.count}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (n.children.isNotEmpty()) DtIconButton(DtIcon.ChevronDown, if (expanded) "collapse ${n.value}" else "expand ${n.value}", c.textMuted,
            { expanded = !expanded }, Modifier.rotate(if (expanded) 0f else -90f))
        else Box(Modifier.size(DtTheme.sizes.touch))
        DtText(label, DtTheme.type.label, c.text, Modifier.weight(1f))
        DtText("${n.count}", DtTheme.type.small, c.textMuted)
    }
    if (expanded) for (k in n.children) DateRow(k, depth + 1, chosen, onChoose)
}

/**
 * Brief P8f item 5: the long-press sheet: rating (a tap on the current star sets 0, as desktop), reject, the colour labels,
 * recent tags as chips and "tag…", and "select" (multi-select with this photo). It acts on the photo, or on the selection
 * when the photo is part of a multi-selection; changes go to the XMP as the right panel's.
 */
@Composable
private fun BoxScope.QuickSheet(photo: LibraryImage, ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit, close: () -> Unit) {
    val c = DtTheme.colors
    val targets = if (ui.sel.multiActive && photo.key in ui.selection) ui.rows.filter { it.key in ui.selection } else listOf(photo)
    Sheet(if (targets.size == 1) photo.fileName else "${targets.size} selected photos", close, DtTheme.sizes.formMaxWidth) {
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1).semantics { contentDescription = "quick rating" },
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtChoice("✕", choiceOf(targets) { it.rating < 0 }, { a.onRate(targets, if (targets.all { it.rating < 0 }) 0 else -1) },
                Modifier.weight(1f), description = "reject")
            for (n in 1..5) DtChoice("$n★", choiceOf(targets) { it.rating == n }, { a.onRate(targets, app.dtandroid.darkroom.RatingTap.next(targets.map { it.rating }, n, ui.ratingKeep)) },
                Modifier.weight(1f), description = "rate $n")
        }
        Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for (n in 0..4) DtChoice("", choiceOf(targets) { it.colorLabels and (1 shl n) != 0 }, { a.onLabel(targets, n) }, Modifier.weight(1f),
                description = "toggle ${LABEL_NAMES[n]}") {
                Box(Modifier.size(DtTheme.sizes.icon).clip(CircleShape).background(c.label(n)))
            }
        }
        SheetSection(Dt10n.tr("tags"))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically) {
            for (t in ui.tagSuggestions.take(MAX_SUGGESTIONS)) DtChoice(t.substringAfterLast('|'), choiceOf(targets) { t in it.tags },
                { if (targets.all { t in it.tags }) a.onDetachTag(targets, t) else a.onAttachTag(targets, t) }, description = "tag $t")
            DtTextButton(stringResource(R.string.lt_tag_dots), { open(LtSheet.NewTag(targets.map { it.key }.toSet())) }, compact = true)
        }
        // P12b: the full-screen preview from this photo
        DtTextButton(stringResource(R.string.preview_full_screen), {
            close()
            LtPreview.start(ui.rows.map { it.key }, if (photo.key in ui.selection) ui.selection else emptySet(), photo.key)?.let(a.onPreview)
        }, Modifier.fillMaxWidth().padding(top = DtTheme.space.s2), icon = DtIcon.Eye)
        Row(Modifier.fillMaxWidth().padding(top = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            // brief P8i item 3: "select more" (the photo is already the one acted on; this starts multi-select)
            DtTextButton(stringResource(R.string.lt_select_more), { ui.sel.enterMulti(photo.key).let { a.onSelect(it.keys, it.multi) }; close() },
                Modifier.weight(1f).semantics { contentDescription = "select ${photo.fileName}" })
            DtTextButton(stringResource(R.string.btn_info), { open(LtSheet.Info(photo.key)) }, Modifier.weight(1f).semantics { contentDescription = "image information of ${photo.fileName}" })
            DtTextButton(stringResource(R.string.lt_open), { close(); ui.sel.doubleTap(photo.key).first.let { a.onSelect(it.keys, it.multi) }; a.onOpen(photo) },
                Modifier.weight(1f), enabled = !ui.sel.multiActive)
        }
    }
}

/** darktable's sort with up to three levels, each ascending or descending, and "group duplicates". */
@Composable
private fun BoxScope.SortSheet(sort: Sort, onSort: (Sort) -> Unit, close: () -> Unit) {
    var choosing by remember { mutableStateOf<Int?>(null) }
    Sheet(Dt10n.tr("sort by"), close, DtTheme.sizes.formMaxWidth) {
        val idx = choosing
        if (idx != null) {
            // brief X3: desktop's groups (files, times, metadata, darktable; the phone adds capture details)
            for (g in SortKey.GROUPS) {
                SheetSection(Dt10n.tr(g.label))
                for (k in SortKey.entries.filter { it.group == g }) SheetItem(Dt10n.tr(k.label), true, selected = sort.levels.getOrNull(idx)?.key == k) {
                    val levels = sort.levels.toMutableList()
                    if (idx < levels.size) levels[idx] = levels[idx].copy(key = k) else levels += SortLevel(k)
                    // shuffle: a new order each time it is chosen (desktop: RANDOM() on every query)
                    onSort(sort.copy(levels = levels, seed = if (k == SortKey.SHUFFLE) System.nanoTime() else sort.seed)); choosing = null
                }
            }
            return@Sheet
        }
        for ((i, l) in sort.levels.withIndex()) Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), verticalAlignment = Alignment.CenterVertically) {
            DtText("${i + 1}.", DtTheme.type.small, DtTheme.colors.textMuted)
            DtText(Dt10n.tr(l.key.label), DtTheme.type.label, DtTheme.colors.text,
                Modifier.weight(1f).clickable(role = Role.DropdownList) { choosing = i }.padding(DtTheme.space.s2).semantics { contentDescription = "sort level ${i + 1} ${l.key.label}" })
            DtTextButton(if (l.descending) stringResource(R.string.lt_descending) else stringResource(R.string.lt_ascending), {
                onSort(sort.copy(levels = sort.levels.mapIndexed { j, o -> if (j == i) o.copy(descending = !o.descending) else o }))
            }, compact = true)
            if (sort.levels.size > 1) DtTextButton(Dt10n.tr("remove"), { onSort(sort.copy(levels = sort.levels.filterIndexed { j, _ -> j != i })) }, compact = true)
        }
        // brief X3: shuffle again; how custom sort is set
        if (sort.levels.any { it.key == SortKey.SHUFFLE }) SheetItem(stringResource(R.string.x3_shuffle_again), true) { onSort(sort.copy(seed = System.nanoTime())) }
        if (sort.isCustom) Note(stringResource(R.string.x3_custom_help))
        if (sort.levels.size < Sort.MAX_LEVELS) SheetItem(stringResource(R.string.lt_add_level), true) { choosing = sort.levels.size }
        Column(Modifier.padding(horizontal = DtTheme.space.page)) {
            ToggleControl(stringResource(R.string.lt_group_duplicates), sort.groupDuplicates, true) { onSort(sort.copy(groupDuplicates = !sort.groupDuplicates)) }
        }
    }
}

// ------------------------------------------------------------------ small pieces

@Composable
private fun Buttons(fill: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row((if (fill) Modifier.fillMaxWidth() else Modifier).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) { content() }
}

@Composable
private fun Note(text: String) = DtNote(text, Modifier.padding(horizontal = DtTheme.space.page), maxLines = 6) // brief P8k: the shared help note

@Composable
internal fun Line(text: String, modifier: Modifier = Modifier, muted: Boolean = false) {
    DtText(text, DtTheme.type.label, if (muted) DtTheme.colors.textMuted else DtTheme.colors.text,
        modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.hair), maxLines = 3)
}

/**
 * P10h: a row of a panel module that opens something (a sheet, a menu): the label as the module's other rows (toggles,
 * lists), a chevron at the right; the same height and inset, so the module reads as one column.
 */
@Composable
private fun PanelLink(label: String, chevron: Boolean = true, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        DtText(label, DtTheme.type.label, if (chevron) c.text else c.textStrong, Modifier.weight(1f))
        if (chevron) DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon, Modifier.rotate(-90f))
    }
}

/** P10h: a short help line of a panel module: small and muted, at the module's inset. */
@Composable
private fun PanelNote(text: String) =
    DtText(text, DtTheme.type.small, DtTheme.colors.textMuted,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), maxLines = 4)

/** P10h: a section label inside a panel module (desktop's section labels): small muted text over a hairline. */
@Composable
internal fun PanelSection(text: String) {
    Column(Modifier.fillMaxWidth().padding(start = DtTheme.space.page, end = DtTheme.space.page, top = DtTheme.space.s3)) {
        DtText(text, DtTheme.type.small, DtTheme.colors.textMuted, Modifier.padding(bottom = DtTheme.space.hair), maxLines = 1)
        Divider()
    }
}

/**
 * P10h: LightPhotoLibrary's status line as a headline and the rest: the connection ("connected", the 2nd part of "this
 * phone is "Phone" · connected · ...") leads, the other parts follow one per line; a line of one part is all headline.
 */
internal fun lplStatusParts(text: String): Pair<String, List<String>> {
    val parts = text.split(" · ").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 2) return text to emptyList()
    return parts[1] to (listOf(parts[0]) + parts.drop(2))
}

val LABEL_NAMES = listOf("red", "yellow", "green", "blue", "purple")

private const val PINCH_STEP = 1.35f

/** brief P11a: two fingers whose distance changed by more than this (as a ratio) made a pinch, not a swipe */
private const val TWO_SWIPE_ZOOM_TOLERANCE = 0.15f

/** brief P11a: a two-finger tap: both fingers down for less than this */
private const val TWO_TAP_MS = 300L
private const val MAX_SUGGESTIONS = 8

// ------------------------------------------------------------------ brief P11g: the selection bar's actions

/** the action's icon on the selection bar */
internal fun app.dtandroid.darkroom.SelectionAction.icon(): DtIcon = when (this) {
    app.dtandroid.darkroom.SelectionAction.CLEAR -> DtIcon.Close
    app.dtandroid.darkroom.SelectionAction.RATING_TAGS -> DtIcon.Favorite
    app.dtandroid.darkroom.SelectionAction.DELETE -> DtIcon.Trash
    app.dtandroid.darkroom.SelectionAction.OPEN -> DtIcon.Edit
    app.dtandroid.darkroom.SelectionAction.SELECT_MORE -> DtIcon.Add
    app.dtandroid.darkroom.SelectionAction.SELECT_ALL -> DtIcon.ViewGrid
    app.dtandroid.darkroom.SelectionAction.SELECT_NONE -> DtIcon.Remove
    app.dtandroid.darkroom.SelectionAction.INVERT -> DtIcon.Invert
    app.dtandroid.darkroom.SelectionAction.INFO -> DtIcon.Info
    app.dtandroid.darkroom.SelectionAction.ACTIONS -> DtIcon.PanelRight
    app.dtandroid.darkroom.SelectionAction.DUPLICATE -> DtIcon.Duplicate
    app.dtandroid.darkroom.SelectionAction.PASTE -> DtIcon.Paste
    app.dtandroid.darkroom.SelectionAction.EXPORT -> DtIcon.Export
    app.dtandroid.darkroom.SelectionAction.ROTATE_CCW -> DtIcon.RotateLeft
    app.dtandroid.darkroom.SelectionAction.ROTATE_CW -> DtIcon.RotateRight
    app.dtandroid.darkroom.SelectionAction.COPY_FILES -> DtIcon.Copy
    app.dtandroid.darkroom.SelectionAction.MOVE_FILES -> DtIcon.Folder
    app.dtandroid.darkroom.SelectionAction.GROUP -> DtIcon.Link
    app.dtandroid.darkroom.SelectionAction.PASTE_META -> DtIcon.Tag
}

/** the action's name, as the "more" sheet says it */
@Composable
internal fun app.dtandroid.darkroom.SelectionAction.text(): String = when (this) {
    app.dtandroid.darkroom.SelectionAction.CLEAR -> Dt10n.tr("clear")
    app.dtandroid.darkroom.SelectionAction.RATING_TAGS -> stringResource(R.string.lt_rating_tags)
    app.dtandroid.darkroom.SelectionAction.DELETE -> stringResource(R.string.lt_delete_dots)
    app.dtandroid.darkroom.SelectionAction.OPEN -> stringResource(R.string.lt_open)
    app.dtandroid.darkroom.SelectionAction.SELECT_MORE -> stringResource(R.string.lt_select_more)
    app.dtandroid.darkroom.SelectionAction.SELECT_ALL -> Dt10n.tr("select all")
    app.dtandroid.darkroom.SelectionAction.SELECT_NONE -> Dt10n.tr("select none")
    app.dtandroid.darkroom.SelectionAction.INVERT -> Dt10n.tr("invert selection")
    app.dtandroid.darkroom.SelectionAction.INFO -> Dt10n.tr("image information")
    app.dtandroid.darkroom.SelectionAction.ACTIONS -> stringResource(R.string.lt_actions_dots)
    app.dtandroid.darkroom.SelectionAction.DUPLICATE -> Dt10n.tr("duplicate")
    app.dtandroid.darkroom.SelectionAction.PASTE -> Dt10n.tr("paste history")
    app.dtandroid.darkroom.SelectionAction.EXPORT -> stringResource(R.string.lt_export_dots)
    app.dtandroid.darkroom.SelectionAction.ROTATE_CCW -> stringResource(R.string.x2_rotate_ccw)
    app.dtandroid.darkroom.SelectionAction.ROTATE_CW -> stringResource(R.string.x2_rotate_cw)
    app.dtandroid.darkroom.SelectionAction.COPY_FILES -> Dt10n.tr("copy...")
    app.dtandroid.darkroom.SelectionAction.MOVE_FILES -> Dt10n.tr("move...")
    app.dtandroid.darkroom.SelectionAction.GROUP -> Dt10n.tr("group")
    app.dtandroid.darkroom.SelectionAction.PASTE_META -> stringResource(R.string.x2_paste_metadata)
}

/** the bar button's description (the ones from before P11g kept, the tests and talkback know them) */
private fun app.dtandroid.darkroom.SelectionAction.barDescription(): String = when (this) {
    app.dtandroid.darkroom.SelectionAction.CLEAR -> "done"
    app.dtandroid.darkroom.SelectionAction.RATING_TAGS -> "rating and tags of the selection"
    app.dtandroid.darkroom.SelectionAction.DELETE -> "delete the selection"
    app.dtandroid.darkroom.SelectionAction.OPEN -> "open in the darkroom"
    else -> "selection ${key.replace('_', ' ')}"
}

private fun selectionEnabled(act: app.dtandroid.darkroom.SelectionAction, ui: LighttableUi): Boolean {
    val n = ui.rows.count { it.key in ui.selection }
    return when (act) {
        app.dtandroid.darkroom.SelectionAction.CLEAR, app.dtandroid.darkroom.SelectionAction.ACTIONS -> true
        app.dtandroid.darkroom.SelectionAction.SELECT_MORE -> !ui.sel.multiActive
        app.dtandroid.darkroom.SelectionAction.SELECT_ALL -> ui.selection.size < ui.rows.size
        app.dtandroid.darkroom.SelectionAction.SELECT_NONE -> ui.selection.isNotEmpty()
        app.dtandroid.darkroom.SelectionAction.INVERT -> ui.rows.isNotEmpty()
        app.dtandroid.darkroom.SelectionAction.INFO, app.dtandroid.darkroom.SelectionAction.OPEN -> n == 1
        app.dtandroid.darkroom.SelectionAction.PASTE -> ui.canPaste && n > 0
        app.dtandroid.darkroom.SelectionAction.GROUP -> n > 1
        app.dtandroid.darkroom.SelectionAction.PASTE_META -> ui.canPasteMeta && ui.metaWhat.any && n > 0
        else -> n > 0
    }
}

/** what the action does, the same from the bar as from the "more" sheet */
private fun runSelection(act: app.dtandroid.darkroom.SelectionAction, ui: LighttableUi, a: LighttableActions, open: (LtSheet) -> Unit,
                         confirmDelete: (List<LibraryImage>) -> Unit) {
    val all = ui.rows.map { it.key }
    val chosen = ui.rows.filter { it.key in ui.selection }
    when (act) {
        app.dtandroid.darkroom.SelectionAction.CLEAR -> ui.sel.done().let { a.onSelect(it.keys, it.multi) }
        app.dtandroid.darkroom.SelectionAction.RATING_TAGS -> chosen.firstOrNull()?.let { open(LtSheet.Quick(it.key)) }
        app.dtandroid.darkroom.SelectionAction.DELETE -> confirmDelete(chosen)
        app.dtandroid.darkroom.SelectionAction.OPEN -> chosen.singleOrNull()?.let { a.onSelect(setOf(it.key), false); a.onOpen(it) }
        app.dtandroid.darkroom.SelectionAction.SELECT_MORE -> ui.sel.enterMulti().let { a.onSelect(it.keys, it.multi) }
        app.dtandroid.darkroom.SelectionAction.SELECT_ALL -> ui.sel.selectAll(all).let { a.onSelect(it.keys, it.multi) }
        app.dtandroid.darkroom.SelectionAction.SELECT_NONE -> a.onSelect(emptySet(), false)
        app.dtandroid.darkroom.SelectionAction.INVERT -> ui.sel.invert(all).let { a.onSelect(it.keys, it.multi) }
        app.dtandroid.darkroom.SelectionAction.INFO -> chosen.singleOrNull()?.let { open(LtSheet.Info(it.key)) }
        app.dtandroid.darkroom.SelectionAction.ACTIONS -> {
            if (RightModule.ACTIONS !in ui.rightModules) a.onRightModule(RightModule.ACTIONS)
            a.onRight(true)
        }
        app.dtandroid.darkroom.SelectionAction.DUPLICATE -> a.onDuplicate(chosen)
        app.dtandroid.darkroom.SelectionAction.PASTE -> a.onPaste(chosen)
        app.dtandroid.darkroom.SelectionAction.EXPORT -> a.onExport(chosen)
        app.dtandroid.darkroom.SelectionAction.ROTATE_CCW -> a.onRotate(chosen, 0)
        app.dtandroid.darkroom.SelectionAction.ROTATE_CW -> a.onRotate(chosen, 1)
        app.dtandroid.darkroom.SelectionAction.COPY_FILES -> open(LtSheet.CopyConfirm(chosen.map { it.key }.toSet()))
        app.dtandroid.darkroom.SelectionAction.MOVE_FILES -> open(LtSheet.MoveConfirm(chosen.map { it.key }.toSet()))
        app.dtandroid.darkroom.SelectionAction.GROUP -> a.onGroup(chosen)
        app.dtandroid.darkroom.SelectionAction.PASTE_META -> a.onPasteMeta(chosen)
    }
}
