// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.History
import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.engine.api.ModuleInstance
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.engine.api.UndoState
import app.dtandroid.engine.api.StoredLayout
import app.dtandroid.schema.layout.Layout
import app.dtandroid.schema.layout.QuickAccess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One photo of the series the darkroom was opened with, in the caller's order. */
data class SeriesItem(
    val fileName: String,
    val rawPath: String,
    /** where this photo's sidecar lives; it may not exist yet */
    val xmpPath: String,
    /** brief P3f: which version [xmpPath] is (0 = the photo's own edit, `NAME.EXT.xmp`; n = `NAME_nn.EXT.xmp`) */
    val version: Int = 0,
)

data class Series(val name: String, val items: List<SeriesItem>)

/**
 * Brief P2e: where photos of the series come from when they are not on the phone yet (LightPhotoLibrary).
 * The darkroom asks [prepare] before opening a photo whose RAW file does not exist, and tells the
 * source when it opened and left a photo. Without a source every photo is a local file (P2b).
 */
interface PhotoSource {
    /**
     * Make [item]'s files ready (download them) and return the item with its final paths. [progress]
     * takes a short text to show ("downloading NAME… 40 %") and the share done (0..1) when known (brief
     * P2f: a thin progress bar). Throws [PhotoSourceException] with a text for the user when the photo
     * cannot be opened now.
     */
    suspend fun prepare(item: SeriesItem, progress: (String, Float?) -> Unit): SeriesItem

    /** The darkroom opened [item]; [next] is the photo after it in the series (worth fetching ahead). */
    fun opened(item: SeriesItem, next: SeriesItem?) {}

    /** The darkroom left [item] after writing its edit to its sidecar. */
    fun left(item: SeriesItem) {}
}

class PhotoSourceException(message: String) : Exception(message)

/** A module instance as the list addresses it. */
data class InstanceKey(val op: String, val priority: Int)

val ModuleInstance.key get() = InstanceKey(op, priority)

/** Simplified mode: the key its sliders' live drag values are kept under (no module has this name). */
val SIMPLE_KEY = InstanceKey("@simplified", 0)

/**
 * What the module list shows, as darktable's module groups bar
 * (`src/libs/modulegroups.c`): the active modules, the quick access panel, one
 * of the layout's groups (by position: names may repeat), or, after tapping the
 * selected tab again, all modules of all groups (`DT_MODULEGROUP_NONE`).
 */
sealed interface GroupTab {
    data object Active : GroupTab
    data object Quick : GroupTab
    data object AllModules : GroupTab
    data class Group(val index: Int) : GroupTab
}

/** Brief P3d: MASKS is the masks tab (phone: the third bottom tab; tablet: beside the history). */
enum class BottomView { MODULES, HISTORY, MASKS }

/** A menu or sheet over the screen. */
sealed interface Overlay {
    data class Instances(val key: InstanceKey) : Overlay
    data class Presets(val key: InstanceKey) : Overlay
    /** the entries of a list control */
    data class ListEntries(val key: InstanceKey, val controlId: Int) : Overlay
    /** exact numeric entry for a slider */
    data class NumberEntry(val key: InstanceKey, val controlId: Int) : Overlay
    data class Rename(val key: InstanceKey) : Overlay
    /** owner, 13 Dec 2026: rename a simplified mask (all its instances) */
    data class SimpleMaskName(val name: String) : Overlay
    /** owner, 14 Dec 2026: a simplified slider's typed value (long press), by its id */
    data class SimpleNumberEntry(val sliderId: Int) : Overlay
    /** owner, 20 Dec 2026: what modules and sliders are and how they work together (the (i) beside the switch) */
    /** the layouts menu next to the group tabs: choose a layout, "manage module layouts…" */
    data object Layouts : Overlay
    /** the app's own photo menu ("more" in the top bar): export, save XMP, timings (brief P2b) */
    data object HostMenu : Overlay
    /** brief P3b: the styles list ("styles…" in the photo menu); its pages are [StylesPresets]' */
    data object Styles : Overlay
    /** brief P3g: the export screen (mockup B3-Export) */
    data object Export : Overlay
    /** brief P3f: the versions sheet (thumbnail, number, name, edited, sync dot; duplicate and virgin duplicate) */
    data object Versions : Overlay
    /** brief P3f: the name of version [n] (a text sheet) */
    data class VersionName(val n: Int) : Overlay
    /** brief P3f: "delete version [n]?" */
    data class VersionDelete(val n: Int) : Overlay
    /** brief P6d: lens correction's full-screen camera or lens picker ([LensByHand]) */
    data class LensPicker(val key: InstanceKey, val pick: LensPick) : Overlay
    /** brief P6d: lens correction's list of focal lengths, apertures or distances, with typed entry */
    data class LensValue(val key: InstanceKey, val kind: LensValueKind) : Overlay
    /** brief P6e: the colour dialog of a colour row (framing's border and frame line, watermark's text colour) */
    data class ColorDialog(val key: InstanceKey, val target: ColorTarget) : Overlay
    /** brief P6e: watermark's marker list */
    data class WatermarkFiles(val key: InstanceKey) : Overlay
    /** brief P6e: watermark's font list */
    data class WatermarkFonts(val key: InstanceKey) : Overlay
    /** brief DT58-composite: composite's overlay photo chooser (the filmstrip's photos) */
    data class CompositeImages(val key: InstanceKey) : Overlay
    /** brief X6: the view sheet (scopes, indicators, guides, focus peaking, colour assessment, zoom) */
    data object ViewAids : Overlay
    /** brief X6: the global colour picker (live sample, mode, statistic, saved samples) */
    data object ColorPicker : Overlay
}

/** An entry of the app's photo menu, given to the darkroom screen by the app (brief P2b). */
data class HostAction(
    val label: String,
    val enabled: Boolean = true,
    /** brief P8b section 5: what the entry is, so the l1 file menu puts it in its section with its icon */
    val kind: HostKind = HostKind.OTHER,
    /** brief P8b section 5: the row's value, read when the menu shows (the photo's sync state) */
    val value: () -> String? = { null },
    /** brief P8b section 5: whether the l1 file menu shows it now (LightPhotoLibrary entries: only for its photos) */
    val shown: () -> Boolean = { true },
    val run: () -> Unit,
)

/** Brief P8b section 5: the host's photo menu entries the l1 file menu knows. */
/** brief X4: TAGGING, the tag dictionary page for the open photo */
enum class HostKind { SYNC, OPEN_IN_LPL, SHARE, JPEG_FILE, SAVE_XMP, TAGGING, OTHER }

/** A rendered picture and where it sits in the processed image at its scale. */
class PhotoLayer(val image: RenderedImage, val x: Int, val y: Int, val scale: Double)

/** Everything the darkroom screens show. */
data class DarkroomState(
    val loading: Boolean = true,
    val series: Series = Series("", emptyList()),
    val index: Int = 0,
    val info: ImageInfo? = null,
    val readOnlyReason: String? = null,
    val modules: List<ModuleInstance> = emptyList(),
    val history: History = History(0, emptyList()),
    val undo: UndoState = UndoState(false, false),
    /** values read through module_action for controls bound to an action, by instance */
    val actionValues: Map<InstanceKey, JsonObject> = emptyMap(),
    val preview: PhotoLayer? = null,
    val region: PhotoLayer? = null,
    /** Brief P1b part 2: [region] is a region of the crop tool's uncropped picture (drawn only while the tool shows it) */
    val regionOfCropTool: Boolean = false,
    /** Brief P2i: the sharp region of a zoomed-in view is being rendered (the screen says "rendering…") */
    val regionPending: Boolean = false,
    val beforePreview: PhotoLayer? = null,
    val before: Boolean = false,
    /** brief P3h: the open photo's snapshots and the split view (memory only, dropped when the photo changes) */
    val snapshots: SnapshotsState = SnapshotsState(),
    val thumbnails: Map<Int, RenderedImage> = emptyMap(),
    val filmstrip: Boolean = false,
    val group: GroupTab = GroupTab.Active,
    /** the current module layout's name and content (PLAN.md 3.9) */
    val layoutName: String = "",
    val layout: Layout = Layout(),
    /** every layout, for the layouts menu */
    val layoutList: List<StoredLayout> = emptyList(),
    /** the layout's quick access entries resolved against the control schema, in the layout's order */
    val quick: List<QuickAccess.Entry> = emptyList(),
    /** the search line's text (only when the layout shows the search line) */
    val search: String = "",
    /** a module shown alone because "go to the full module" found it in no group */
    val forceShow: InstanceKey? = null,
    /** "manage module layouts" is open */
    val layoutEditor: Boolean = false,
    val expanded: InstanceKey? = null,
    /** brief X8b: modules open besides [expanded] (desktop's "expand a single processing module at a time" off, or kept in other groups) */
    val alsoOpen: Set<InstanceKey> = emptySet(),
    val view: BottomView = BottomView.MODULES,
    val overlay: Overlay? = null,
    /** last engine error, shown until the next action */
    val message: String? = null,
    /**
     * Brief P2f: the best picture already available while the photo opens or its preview renders (its
     * last picture or thumbnail, kept from an earlier visit), shown scaled instead of a black frame.
     */
    val placeholder: RenderedImage? = null,
    /** Brief P2f: what the darkroom is doing for the photo, in plain words ("downloading… 40 %", "opening", "rendering"). */
    val working: String? = null,
    /** Brief P2f: the share done of [working] (0..1) when known, for a thin progress bar. */
    val workingProgress: Float? = null,
    /** Brief P2f (R16): the open photo's sync step in plain words while it runs ("syncing: sending the edit"), set by the app */
    val syncStep: String? = null,
    val syncProgress: Float? = null,
    /** Brief P2f (R15): the open photo's last edit in one line, set by the app; null = nothing known */
    val lastEdit: String? = null,
    /** Brief P3a: the crop tool on the photo while crop's panel is open; null when it is not open */
    val cropTool: CropToolState? = null,
    /** Brief P3c: the colour picker armed on a control of the open module; null when none is */
    val picker: PickerState? = null,
    /**
     * Brief P9c: the tone equalizer's cursor on the photo (desktop's hover cursor): where the finger touched (fractions
     * of the picture) and the exposure of the module's mask there (EV, null while it is being read). The graph marks
     * that exposure; the photo shows it at the finger.
     */
    val toneEqCursor: ToneEqCursor? = null,
    /**
     * Brief P3c: the pickers' settings by key (exposure's target lightness, ...), as desktop keeps them in its
     * configuration: for the app's run, every photo; a key not here has its default.
     */
    val pickerSettings: Map<String, JsonPrimitive> = emptyMap(),
    /**
     * Brief P6g: what a module's panel remembers between picks on desktop (color balance's patches), by instance and
     * argument name ([app.dtandroid.schema.PickerAction.panelState]); for the app's run, cleared by the module's reset
     * (desktop's gui_reset).
     */
    val panelState: Map<Pair<InstanceKey, String>, kotlinx.serialization.json.JsonElement> = emptyMap(),
    /** Brief P3c deliverable 5: the answers of the list actions of action lists (input profiles, ...), by instance and control */
    val actionLists: Map<Pair<InstanceKey, Int>, kotlinx.serialization.json.JsonElement> = emptyMap(),
    /** Brief P3c: the page chosen in a module's tabs, by instance and tabs control (a picker reads its channel there) */
    val tabs: Map<Pair<InstanceKey, Int>, Int> = emptyMap(),
    /** Brief P3d: each instance's mask mode as blend_get names it ("off", "uniform", "drawn", "flexi", ...), for the indicator */
    val maskModes: Map<InstanceKey, String> = emptyMap(),
    /** Brief P3d: "show mask" is on for this instance: the photo is the engine's mask display (engine-api.md 6.8) */
    val showMask: InstanceKey? = null,
    /** P12d: a module's own view is on (its "display mask" button or quad): the photo is that view (dtbridge.h module_view) */
    val moduleView: ModuleView? = null,
    /** Brief P3f: the app supports versions for the open photo (the versions chip and the sheet are shown) */
    val versionsAvailable: Boolean = false,
    /** Brief P3f: the rows of the versions sheet, refreshed when it opens and after each change */
    val versionRows: List<VersionUiRow> = emptyList(),
    /** Brief P3f: a line the versions sheet shows ("version 2 made: IMG_01_02.RAF.xmp") */
    val versionNote: String? = null,
    /** Brief P3f: "hold to peek": the version held on the sheet, shown over the photo for as long as it is held */
    val peek: RenderedImage? = null,
    val peekNote: String? = null,
    /** Strip versions: by series index, the versions of each photo that has more than one (the filmstrip's badge) */
    val stripVersions: Map<Int, List<StripVersion>> = emptyMap(),
    /** Strip versions: the series index whose versions are shown in the filmstrip; null = none expanded */
    val stripExpanded: Int? = null,
    /** simplified mode (owner, 13 Dec 2026): the group shown, the colour mixer's colour and colour grading's range */
    /** the shown group of the simplified layout, by its place (light in the built-in layout) */
    val simpleGroup: Int = app.dtandroid.darkroom.simple.SimpleGroup.LIGHT.ordinal,
    /** owner, 13 Dec 2026: "manage simplified layouts" is open */
    val simpleLayoutEditor: Boolean = false,
    /** owner, 13 Dec 2026 (mockup M2): the mask the sliders work in (its name), null = the whole photo */
    val simpleScope: String? = null,
    /** the "+ mask" choices are open */
    val simpleNewMask: Boolean = false,
    val simpleColour: app.dtandroid.darkroom.simple.MixerColour = app.dtandroid.darkroom.simple.MixerColour.RED,
    val simpleRange: app.dtandroid.darkroom.simple.GradingRange = app.dtandroid.darkroom.simple.GradingRange.SHADOWS,
) {
    val current: SeriesItem? get() = series.items.getOrNull(index)
    val readOnly: Boolean get() = info?.readOnly == true
}

/** Brief P9c: see [DarkroomState.toneEqCursor]. [ev] is not clamped: outside -8..0 EV desktop draws the mark in orange at the edge. */
data class ToneEqCursor(val key: InstanceKey, val px: Float, val py: Float, val ev: Double?)

/** P12d: a module's own view: [view] as dtbridge.h's "module_view" names it ("mask", "clipped", "shadows", ...). */
data class ModuleView(val key: InstanceKey, val view: String)
