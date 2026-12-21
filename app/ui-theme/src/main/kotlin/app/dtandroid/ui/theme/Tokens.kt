// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Theme tokens (PLAN.md 3.6, ui-spec.md section 5), read from
 * `ui-theme/tokens.json`. Screens take every colour and size from here.
 */
class DtColors(t: TokenSource) {
    val bg = t.color("color.bg")
    val panel = t.color("color.panel")
    val header = t.color("color.header")
    val border = t.color("color.border")
    val surround = t.color("color.surround")
    val filmstrip = t.color("color.filmstrip")
    val selected = t.color("color.selected")
    val text = t.color("color.text")
    val textStrong = t.color("color.textStrong")
    val textBright = t.color("color.textBright")
    val textMuted = t.color("color.textMuted")
    val textDisabled = t.color("color.textDisabled")
    val textDim = t.color("color.textDim")
    val sliderTrack = t.color("color.sliderTrack")
    val sliderFill = t.color("color.sliderFill")
    val maskOverlay = t.color("color.maskOverlay")
    val scrim = t.color("color.scrim")
    val photoBackground = t.color("color.photoBackground")
    val banner = t.color("color.banner")
    /** brief P3a, crop tool (mockup B3-Crop): the picture outside the frame, the frame, its grid, its handles */
    val cropDim = t.color("color.cropDim")
    val cropFrame = t.color("color.cropFrame")
    val cropGrid = t.color("color.cropGrid")
    val cropHandle = t.color("color.cropHandle")
    val cropHandleFill = t.color("color.cropHandleFill")
    /** brief P3e, graph editors: the graph's ground and grid, the curve, a node and its fill, the histogram behind, the R, G, B channel lines */
    val curveBg = t.color("color.curveBg")
    val curveGrid = t.color("color.curveGrid")
    val curveLine = t.color("color.curveLine")
    val curveNode = t.color("color.curveNode")
    val curveNodeFill = t.color("color.curveNodeFill")
    val curveHistogram = t.color("color.curveHistogram")
    val curveRed = t.color("color.curveRed")
    val curveGreen = t.color("color.curveGreen")
    val curveBlue = t.color("color.curveBlue")
    /** the picker on tone curve / rgb curve's graph: the band from the picked minimum to maximum, the line at the mean */
    val curvePickBand = t.color("color.curvePickBand")
    val curvePickLine = t.color("color.curvePickLine")
    /** brief P6f, saturation curve: the brilliance curve (desktop 1.0, 0.65, 0.2), and the ends of the strip under the graph (no saturation, full saturation: desktop white and 0.5, 0, 0.5) */
    val curveSecond = t.color("color.curveSecond")
    val curveSatLow = t.color("color.curveSatLow")
    val curveSatHigh = t.color("color.curveSatHigh")
    /** brief P3c, colour picker on the photo: its area or point, drawn light over a dark outline (desktop: dashed) */
    val pickerFrame = t.color("color.pickerFrame")
    val pickerShadow = t.color("color.pickerShadow")
    /** brief P3d, masks on the photo: a shape's outline (light over a dark edge); the fill is `maskOverlay` */
    val maskLine = t.color("color.maskLine")
    val maskShadow = t.color("color.maskShadow")
    /** brief P3m: a retouch shape's source outline (the target is drawn as `maskLine`) */
    val retouchSource = t.color("color.retouchSource")
    /** brief P3m, colour look up table's patch grid: its ground, the outline of an altered patch (light, then dark inside), the selected patch's mark on dark and on light patches (desktop: grey 0.2, 0.8 and 0.2, white or black) */
    val patchBg = t.color("color.patchBg")
    val patchAltered = t.color("color.patchAltered")
    val patchAlteredInner = t.color("color.patchAlteredInner")
    val patchMarkLight = t.color("color.patchMarkLight")
    val patchMarkDark = t.color("color.patchMarkDark")
    /** brief P3n, rotate and perspective's structure lines, desktop's colours (ashift.c gui_post_expose, alpha 0.8 applied
     *  when drawn): vertical used green, vertical left out red, horizontal used blue, horizontal left out yellow, other
     *  grey; the shift+drag area's dashed frame */
    val guideVerticalUsed = t.color("color.guideVerticalUsed")
    val guideVerticalOutlier = t.color("color.guideVerticalOutlier")
    val guideHorizontalUsed = t.color("color.guideHorizontalUsed")
    val guideHorizontalOutlier = t.color("color.guideHorizontalOutlier")
    val guideOther = t.color("color.guideOther")
    val guideArea = t.color("color.guideArea")
    /** brief X6: desktop's guide overlay colours at full strength (dt_guides_set_overlay_colors; drawn at the contrast's
     *  bright and dark amounts), colour assessment's white frame and mid grey surround (ISO 12646), the scope box's ground */
    val overlayGray = t.color("color.overlayGray")
    val overlayRed = t.color("color.overlayRed")
    val overlayGreen = t.color("color.overlayGreen")
    val overlayYellow = t.color("color.overlayYellow")
    val overlayCyan = t.color("color.overlayCyan")
    val overlayMagenta = t.color("color.overlayMagenta")
    val assessmentWhite = t.color("color.assessmentWhite")
    val assessmentGrey = t.color("color.assessmentGrey")
    val scopeBg = t.color("color.scopeBg")
    /** brief X6: the scopes' channel colours (desktop draws red, green and blue added over its ground) */
    val scopeRed = t.color("color.scopeRed")
    val scopeGreen = t.color("color.scopeGreen")
    val scopeBlue = t.color("color.scopeBlue")
    /** brief P3h, snapshot split view: the divider line and its round handle (light over a dark edge) */
    val splitLine = t.color("color.splitLine")
    val splitShadow = t.color("color.splitShadow")
    /** brief PUI2a: the accent and where it is used; the darktable skin sets each to today's colour of that use */
    val accent = t.color("color.accent")
    val accentPower = t.color("color.accentPower")
    val accentTab = t.color("color.accentTab")
    /** raised surfaces: an open module's header and the text buttons */
    val raised = t.color("color.raised")
    /** brief P3f: the dot of a version's sync state on the versions sheet: synced, waiting to sync */
    val syncDone = t.color("color.syncDone")
    val syncWaiting = t.color("color.syncWaiting")
    /** brief P8i item 4: destructive actions (delete): the text and icon of the button, and the confirm item */
    val destructive = t.color("color.destructive")
    /** P10i: a lighttable panel module's header band, and the gap between two modules (each module reads as one block) */
    val moduleHeader = t.color("color.moduleHeader")
    val moduleGap = t.color("color.moduleGap")
    /** brief P8a-2, lighttable: darktable's colour labels (0 red .. 4 purple), the stars, the scrim under a cell's overlay, an empty cell */
    val labelRed = t.color("color.labelRed")
    val labelYellow = t.color("color.labelYellow")
    val labelGreen = t.color("color.labelGreen")
    val labelBlue = t.color("color.labelBlue")
    val labelPurple = t.color("color.labelPurple")
    val star = t.color("color.star")
    val thumbOverlay = t.color("color.thumbOverlay")
    val thumbCell = t.color("color.thumbCell")
    /** brief P8e item 3: the tile of the photo open in the darkroom when it is not the selection (lighter than [thumbCell]) */
    val thumbCellDarkroom = t.color("color.thumbCellDarkroom")

    /** brief P12c: the instant frame around a lighttable photo and its handwritten caption (`shape.thumbFrame` instant) */
    val thumbFrame = t.color("color.thumbFrame")
    val thumbFrameInk = t.color("color.thumbFrameInk")
    /** brief P12c: the rainbow stripe's five colours (`shape.tabIndicator` stripe) */
    val stripe: List<Color> = (1..5).map { t.color("color.stripe$it") }
    /** brief P12c: the grade ramp, soft to hard (`shape.sliderFill` ramp, `shape.thumbFrame` gel: a rating 0..5 as its grade) */
    val grade: List<Color> = (0..5).map { t.color("color.grade$it") }

    /** darktable's label number (0 red .. 4 purple) as its colour */
    fun label(n: Int) = when (n) { 0 -> labelRed; 1 -> labelYellow; 2 -> labelGreen; 3 -> labelBlue; else -> labelPurple }
}

class DtSizes(t: TokenSource) {
    val touch = t.dp("size.touch")
    /** brief P8a-2, lighttable: gap between cells, a label dot, a cell's overlay line, the drawers' width, where an edge
     * swipe may start (inside Android's back gesture area it does not) and how wide its strip is, the header, and the
     * window width from which both panels are pinned beside the grid */
    val thumbGap = t.dp("size.thumbGap")
    val labelDot = t.dp("size.labelDot")
    val cellOverlay = t.dp("size.cellOverlay")
    /** brief P8e item 1: the widest a pill of the lighttable's bottom bar gets (its words are shortened at a word) */
    val barPill = t.dp("size.barPill")
    /** brief P8f item 7: one segment of the grid / list control */
    val segment = t.dp("size.segment")
    /** brief P8f item 1: the height of the rating range widget's cells */
    val ratingCell = t.dp("size.ratingCell")
    /** brief P8e item 4: an icon among a tile's badge chips (the not-synced mark) */
    val badgeIcon = t.dp("size.badgeIcon")
    val drawerWidth = t.dp("size.drawerWidth")
    val edgeSwipeInset = t.dp("size.edgeSwipeInset")
    val edgeSwipeWidth = t.dp("size.edgeSwipeWidth")
    /** brief P11a: how far a navigation swipe (two fingers anywhere, one finger across the darkroom's photo) must go */
    val gestureSwipe = t.dp("size.gestureSwipe")
    val lighttableHeader = t.dp("size.lighttableHeader")
    val wideLayout = t.dp("size.wideLayout")
    val moduleHeader = t.dp("size.moduleHeader")
    val sliderRow = t.dp("size.sliderRow")
    val sliderTrack = t.dp("size.sliderTrack")
    val radiusControl = t.dp("radius.control")
    val radiusSheet = t.dp("radius.sheet")
    /** brief P8k: small marks (a module's instance chip, badges) */
    val radiusMark = t.dp("radius.mark")
    /** brief P8k: one height per kind: every button (text, icon, choice, pill, tab), chips, list rows, top bars */
    val button = t.dp("size.button")
    val buttonCompact = t.dp("size.buttonCompact")
    /** P10i: a lighttable panel's setting row, the gap between two modules, a panel button's corners */
    val panelRow = t.dp("size.panelRow")
    val moduleSpacing = t.dp("size.moduleSpacing")
    val radiusPanelButton = t.dp("radius.panelButton")
    val row = t.dp("size.row")
    val topBar = t.dp("size.topBar")
    val border = t.dp("size.border")
    val icon = t.dp("size.icon")
    val iconLarge = t.dp("size.iconLarge")
    val tabIndicator = t.dp("size.tabIndicator")
    val sliderMarkerWidth = t.dp("size.sliderMarkerWidth")
    val sliderMarkerHeight = t.dp("size.sliderMarkerHeight")
    val sliderGap = t.dp("size.sliderGap")
    val checkbox = t.dp("size.checkbox")
    val infoLine = t.dp("size.infoLine")
    val groupTabs = t.dp("size.groupTabs")
    /** owner, 10 Dec 2026: the darkroom's module groups as a strip beside the list: its width and an entry's height */
    val groupStrip = t.dp("size.groupStrip")
    val groupStripItem = t.dp("size.groupStripItem")
    val bottomTabs = t.dp("size.bottomTabs")
    /** brief P8i item 1: drag to select: the band at the top and bottom of the grid that scrolls, and the fastest scroll per frame */
    val dragScrollEdge = t.dp("size.dragScrollEdge")
    val dragScrollSpeed = t.dp("size.dragScrollSpeed")
    val historyRow = t.dp("size.historyRow")
    val historyNumber = t.dp("size.historyNumber")
    val sheetHeader = t.dp("size.sheetHeader")
    val sheetItem = t.dp("size.sheetItem")
    val sheetMaxHeight = t.dp("size.sheetMaxHeight")
    val menuItem = t.dp("size.menuItem")
    val panelHeader = t.dp("size.panelHeader")
    val tabletTopBar = t.dp("size.tabletTopBar")
    val tabletLeftPanel = t.dp("size.tabletLeftPanel")
    val tabletRightPanel = t.dp("size.tabletRightPanel")
    val tabletInfoLabel = t.dp("size.tabletInfoLabel")
    val filmstripPhone = t.dp("size.filmstripPhone")
    val filmstripTablet = t.dp("size.filmstripTablet")
    val thumbPhoneWidth = t.dp("size.thumbPhoneWidth")
    val thumbPhoneHeight = t.dp("size.thumbPhoneHeight")
    val thumbTabletWidth = t.dp("size.thumbTabletWidth")
    val thumbTabletHeight = t.dp("size.thumbTabletHeight")
    val thumbRing = t.dp("size.thumbRing")
    /** brief P3f: a version's thumbnail on the versions sheet, and its sync dot */
    val versionThumbWidth = t.dp("size.versionThumbWidth")
    val versionThumbHeight = t.dp("size.versionThumbHeight")
    val versionDot = t.dp("size.versionDot")
    val photoPhoneHeight = t.dp("size.photoPhoneHeight")
    /** window size from which the tablet layout is used (width and height) */
    val tabletMinWidth = t.dp("size.tabletMinWidth")
    val tabletMinHeight = t.dp("size.tabletMinHeight")
    /** widest a column of text and fields gets on large screens (the LightPhotoLibrary shell's native screens) */
    val formMaxWidth = t.dp("size.formMaxWidth")
    /** brief P2f: the thin bar of a download, a sync or a photo that opens */
    val progressLine = t.dp("size.progressLine")
    /** brief P2f: the thumbnail and the height of a row of the photo list */
    val listThumb = t.dp("size.listThumb")
    val listRow = t.dp("size.listRow")
    /** brief P3a, crop tool: frame and grid lines, the corner handles (square, outlined), the side handles (bars) */
    val cropFrameLine = t.dp("size.cropFrameLine")
    val cropGridLine = t.dp("size.cropGridLine")
    val cropHandle = t.dp("size.cropHandle")
    val cropHandleLine = t.dp("size.cropHandleLine")
    val cropSideHandleLength = t.dp("size.cropSideHandleLength")
    val cropSideHandleWidth = t.dp("size.cropSideHandleWidth")
    /** brief P3e, graph editors: the tallest a graph grows (it is square, as wide as the panel), its curve and grid lines, a node's drawn size */
    val curveMaxHeight = t.dp("size.curveMaxHeight")
    /** brief DT58-composite: the overlay photo area (desktop: 150 x 150) */
    val compositeArea = t.dp("size.compositeArea")
    val curveLine = t.dp("size.curveLine")
    val curveGridLine = t.dp("size.curveGridLine")
    val curveNode = t.dp("size.curveNode")
    /** brief P3c, colour picker: the area's line, its corner handles, the point's cross (half its length) */
    val pickerLine = t.dp("size.pickerLine")
    val pickerHandle = t.dp("size.pickerHandle")
    val pickerPoint = t.dp("size.pickerPoint")
    /** brief P3h: the split view's divider line and its drawn handle (the touch target is `touch`) */
    val splitLine = t.dp("size.splitLine")
    /** brief X6: a guide overlay's line and its dashes (desktop: 1 and 5 px), the scope box (histogram / waveform; vectorscope
     *  square), a saved sample's swatch */
    val overlayLine = t.dp("size.overlayLine")
    val guideDash = t.dp("size.guideDash")
    val scopeWidth = t.dp("size.scopeWidth")
    val scopeHeight = t.dp("size.scopeHeight")
    val scopeVector = t.dp("size.scopeVector")
    val sampleSwatch = t.dp("size.sampleSwatch")
    /** brief X6: colour assessment's grey margin around the picture and the white frame in it (desktop: preference
     *  "border around image in darkroom", the frame a part of it) */
    val assessmentBorder = t.dp("size.assessmentBorder")
    val assessmentFrame = t.dp("size.assessmentFrame")
    val splitHandle = t.dp("size.splitHandle")
    /** brief P3d: a shape's outline on the photo, its point handles, the mask indicator in a module header, an add-shape button */
    val maskLine = t.dp("size.maskLine")
    val maskHandle = t.dp("size.maskHandle")
    val maskIndicator = t.dp("size.maskIndicator")
    /** brief P3n: a structure line, one near the finger (desktop draws it thicker), a corner's ring and a grabbed one */
    val guideLine = t.dp("size.guideLine")
    val guideLineNear = t.dp("size.guideLineNear")
    val guideHandle = t.dp("size.guideHandle")
    val guideHandleNear = t.dp("size.guideHandleNear")
    /** brief P3m: the gap between look up table patches, an altered patch's outline, the selected patch's mark inset, retouch's fill colour swatch */
    val patchGap = t.dp("size.patchGap")
    val patchOutline = t.dp("size.patchOutline")
    val patchMarkInset = t.dp("size.patchMarkInset")
    val fillSwatch = t.dp("size.fillSwatch")
    /** brief P6e: the colour dialog's saturation/value field, its hue strip and the cursor on them */
    val colorField = t.dp("size.colorField")
    val colorHue = t.dp("size.colorHue")
    val colorCursor = t.dp("size.colorCursor")
    val shapeButton = t.dp("size.shapeButton")
    /** brief P3d stage 2b: the markers of a four-marker range slider (a diamond) and the line of an open one */
    val rangeMarker = t.dp("size.rangeMarker")
    val rangeMarkerLine = t.dp("size.rangeMarkerLine")
    /** brief PUI2a: gap between modules (a bar in the page colour), the hairline between them, the round slider thumb */
    val moduleGap = t.dp("size.moduleGap")
    val moduleSeparator = t.dp("size.moduleSeparator")
    val sliderThumbRound = t.dp("size.sliderThumbRound")
    /** brief P8d: a phone drawer's share of the screen width (the lighttable's panels), the larger touch target where two
     *  targets sit side by side and must not be confused (a module row's power icon), the rim around a selected photo */
    val drawerShare: Float = t.number("ratio.drawerShare").toFloat()
    val touchLarge = t.dp("size.touchLarge")
    val selectRim = t.dp("size.selectRim")
    /** brief P13b-2: the setup's and the tours' pictures are the real app drawn small: the phone it is laid out on
     *  (then scaled into the picture), an option's picture, a step's main picture, a card of the gesture grid */
    val miniPhoneWidth = t.dp("size.miniPhoneWidth")
    val miniPhoneHeight = t.dp("size.miniPhoneHeight")
    val pictureOption = t.dp("size.pictureOption")
    val pictureMain = t.dp("size.pictureMain")
    val pictureCard = t.dp("size.pictureCard")
}

class DtSpace(t: TokenSource) {
    /** no space: for code that needs an explicit zero (paddings, offsets) */
    val none: Dp = 0.dp
    /** brief P8k: the scale (4 / 8 / 12 / 16 / 24), the side inset of every page, sheet and drawer, and a hairline offset */
    val s1 = t.dp("space.s1")
    val s2 = t.dp("space.s2")
    val s3 = t.dp("space.s3")
    val s4 = t.dp("space.s4")
    val s5 = t.dp("space.s5")
    val page = t.dp("space.page")
    val hair = t.dp("space.hair")
    // brief P8k: the older names, aliases of the scale, for screens not migrated yet (LightPhotoLibrary's)
    val xxs: Dp get() = hair
    val xs: Dp get() = s1
    val s: Dp get() = s2
    val m: Dp get() = s2
    val l: Dp get() = s3
    val xl: Dp get() = s3
    val panel: Dp get() = page
    val xxl: Dp get() = s4
    val xxxl: Dp get() = s5
    val menuIndent = t.dp("space.menuIndent")
    /** brief P8f item 3: a drawer module's content, indented under its header band */
    val moduleIndent = t.dp("space.moduleIndent")
    /** brief P8f item 3: the gap under a drawer module's content, before the next module's divider */
    val moduleGap = t.dp("space.moduleGap")
}

class DtTextSizes(t: TokenSource) {
    val body: TextUnit = t.sp("type.body")
    val label: TextUnit = t.sp("type.label")
    val small: TextUnit = t.sp("type.small")
    val tiny: TextUnit = t.sp("type.tiny")
    /** brief P8k: top bars and sheet titles */
    val title: TextUnit = t.sp("type.title")
    val moduleName: TextUnit = t.sp("type.moduleName")
}

/** Component styles chosen by name in the tokens (brief PUI2a). */
class DtShapes(t: TokenSource) {
    /** `marker` (a triangle under the track) or `round` (a circle on it, in the accent colour) */
    val sliderThumbRound = t.choice("shape.sliderThumb", SLIDER_THUMBS) == "round"
    /** `tabular`: values with tabular figures */
    val tabularValues = t.choice("shape.valueFigures", VALUE_FIGURES) == "tabular"
    /** brief P12a: the stroke weight of the icons: `regular`, `thin` or `bold` (ui-icons draws each icon in all three) */
    val iconWeight: String = t.choice("shape.iconWeight", ICON_WEIGHTS)
    /** brief P12a: the typeface of body text and labels, and of titles and module names: `system` or a packed font */
    val fontBody: String = t.choice("font.body", FONTS)
    val fontDisplay: String = t.choice("font.display", FONTS)
    /** brief P12c: the typeface of the instant frame's handwritten caption */
    val fontCaption: String = t.choice("font.caption", FONTS)
    /** brief P12c: `none`, `instant` or `gel`: how a lighttable photo's tile is dressed */
    val thumbFrame: String = t.choice("shape.thumbFrame", THUMB_FRAMES)
    /** brief P12c: the open tab's mark is the rainbow stripe instead of the accent line */
    val tabStripe = t.choice("shape.tabIndicator", TAB_INDICATORS) == "stripe"
    /** brief P12c: a plain slider's fill is the grade ramp instead of `color.sliderFill` */
    val sliderRamp = t.choice("shape.sliderFill", SLIDER_FILLS) == "ramp"

    companion object {
        val THUMB_FRAMES = setOf("none", "instant", "gel")
        val TAB_INDICATORS = setOf("line", "stripe")
        val SLIDER_FILLS = setOf("plain", "ramp")
        val SLIDER_THUMBS = setOf("marker", "round")
        val VALUE_FIGURES = setOf("proportional", "tabular")
        val ICON_WEIGHTS = setOf("regular", "thin", "bold")
        /** brief P12a: the typefaces packed into ui-theme (res/font, SIL Open Font License, see fonts/README.md) */
        val FONTS = setOf("system", "shipporiMincho", "zenKakuGothic", "plusJakarta", "libreFranklin", "nunitoSans", "figtree", "newsreader", "caveat")
    }
}

class DtAlpha(t: TokenSource) {
    /** history steps above the current one */
    val dimmed: Float = t.number("alpha.dimmed").toFloat()
    /** colour stops of a slider's track: desktop paints them at 0.4 (bauhaus.c, _draw_baseline) */
    val sliderGradient: Float = t.number("alpha.sliderGradient").toFloat()
    /** brief P3d: the mask colour over the photo while a shape is drawn or shown (the mockup's 0.45) */
    val maskFill: Float = t.number("alpha.maskFill").toFloat()
    /** brief P8a-2: a rejected photo's thumbnail in the lighttable */
    val rejected: Float = t.number("alpha.rejected").toFloat()
}

/**
 * Brief PUI3a: the darkroom's l1 phone layout. [layout] is true in the `l1` skin (token `shape.darkroom`); the
 * other values are the layout's own sizes, colours and fade times. The other skins carry defaults for them.
 */
class DtL1(t: TokenSource) {
    /** `panels` (the darktable and modern phone layout) or `l1` */
    val layout = t.choice("shape.darkroom", DARKROOMS) == "l1"
    /** the soft shade under the top bar that floats over the photo */
    val shade = t.color("color.l1Shade")
    /** the `module · control · value` pill while a slider is dragged */
    val pill = t.color("color.l1Pill")
    val pillHeight = t.dp("size.l1Pill")
    /** upright: the panel's height cap; sideways: its width */
    val panelMaxHeight = t.dp("size.l1PanelMaxHeight")
    val panelWidth = t.dp("size.l1PanelWidth")
    /** opacity of the panel's colour */
    val panelAlpha: Float = t.number("alpha.l1Panel").toFloat()
    val toolsRow = t.dp("size.l1ToolsRow")
    val sectionsRow = t.dp("size.l1SectionsRow")
    /** sideways: the width of the sections column and of the tools column */
    val sideColumn = t.dp("size.l1SideColumn")
    /** the short mark under a group that holds an enabled, non-default module */
    val sectionMark = t.dp("size.l1SectionMark")
    val sectionMarkWidth = t.dp("size.l1SectionMarkWidth")
    /** while a slider is dragged: how long the chrome takes to fade out and to come back, in milliseconds */
    val fadeOutMs: Int = t.number("time.l1FadeOut").toInt()
    val fadeInMs: Int = t.number("time.l1FadeIn").toInt()
    /** up to this many sections the row shows labels only; with more, icons and short labels */
    val sectionsFull: Int = t.number("count.l1SectionsFull").toInt()
    /** brief P8b: the handle row between photo and panel (grabber, panel title, the photo's sync line) */
    val handleRow = t.dp("size.l1HandleRow")
    val grabber = t.dp("size.l1Grabber")
    val grabberHeight = t.dp("size.l1GrabberHeight")
    /** the photo's strip at the "full tools" stop */
    val photoStrip = t.dp("size.l1PhotoStrip")
    /** the filmstrip shows only while the photo has at least this height */
    val filmstripRoom = t.dp("size.l1FilmstripRoom")
    /** a release closer than this to the stop the drag began at stays there */
    val snapHysteresis = t.dp("size.l1SnapHysteresis")
    /** how far below the "photo" stop the handle is pulled for "full photo" */
    val fullPhotoPull = t.dp("size.l1FullPhotoPull")
    /** the "tools" stop: this share of the space between top bar and bottom bar */
    val toolsShare: Float = t.number("ratio.l1ToolsShare").toFloat()
    /** "‹ more" and "‹ group" rows above a page opened from somewhere else */
    val backRow = t.dp("size.l1BackRow")
    /** the history tab's compact rows */
    val historyRow = t.dp("size.l1HistoryRow")
    /** the history scrubber's track and thumb */
    val scrubTrack = t.dp("size.l1ScrubTrack")
    val scrubThumb = t.dp("size.l1ScrubThumb")
    /** "more" as an icon grid: a tile's height and the tiles per row */
    val moreTile = t.dp("size.l1MoreTile")
    val moreColumns: Int = t.number("count.l1MoreColumns").toInt()
    /** tiles and chips on the panel (more, module and style tiles, snapshot chips, the rail) */
    val tile = t.color("color.l1Tile")
    /** the history tab's snapshot chips: the newest this many */
    val snapshotChips: Int = t.number("count.l1SnapshotChips").toInt()
    /** the modules tab's rail of groups (width), its tiles (height, per row), the group chips, a tile's outline when on */
    val rail = t.dp("size.l1Rail")
    val moduleTile = t.dp("size.l1ModuleTile")
    /** owner, 10 Dec 2026: a rail entry's height (lower than a tile, so the narrower rail keeps its proportions) */
    val railItem = t.dp("size.groupStripItem")
    val tileColumns: Int = t.number("count.l1TileColumns").toInt()
    val chip = t.dp("size.l1Chip")
    val tileOutline = t.dp("size.l1TileOutline")

    companion object {
        val DARKROOMS = setOf("panels", "l1")
    }
}

/** All tokens of one palette. */
class DtTokens(source: TokenSource) {
    val colors = DtColors(source)
    val sizes = DtSizes(source)
    val space = DtSpace(source)
    val text = DtTextSizes(source)
    val alpha = DtAlpha(source)
    val shapes = DtShapes(source)
    val l1 = DtL1(source)
    /** brief P3e-b: the band editor */
    val band = DtBand(source)
    /** names in an override file that are not tokens (reported, otherwise ignored) */
    val unknownOverrides: List<String> = source.unknownOverrides

    companion object {
        /** The tokens packed into the app (ui-theme/tokens.json) with an optional override file's text on top. */
        fun load(overrideJson: String? = null, loader: ClassLoader = DtTokens::class.java.classLoader): DtTokens =
            load(Skin.DARKTABLE, overrideJson, loader)

        /**
         * Brief PUI2a: the tokens of a skin (its files on top of tokens.json, in order; brief PUI3a: `l1` stacks two),
         * then an override file's text.
         */
        fun load(skin: Skin, overrideJson: String? = null, loader: ClassLoader = DtTokens::class.java.classLoader): DtTokens =
            load(skin, false, overrideJson, loader)

        /** Brief P8d item 8: a skin in dark or [light] mode (the light file of the skin goes on top, before an override). */
        fun load(skin: Skin, light: Boolean, overrideJson: String? = null, loader: ClassLoader = DtTokens::class.java.classLoader): DtTokens =
            load(skin, if (light) Variant.LIGHT else Variant.DARK, overrideJson, loader)

        /** Brief P12a: a skin in one of its variants (the variant's file of the skin goes on top, before an override). */
        fun load(skin: Skin, variant: Variant, overrideJson: String? = null, loader: ClassLoader = DtTokens::class.java.classLoader): DtTokens =
            load(skin, variant, DesktopTheme.DEFAULT, overrideJson, loader)

        /**
         * Owner, 13 Dec 2026: a skin in its variant; the "original darktable" skin takes [desktopTheme] (desktop's GTK
         * theme) as its variant instead, and the other skins ignore it.
         */
        fun load(skin: Skin, variant: Variant, desktopTheme: DesktopTheme, overrideJson: String? = null,
                 loader: ClassLoader = DtTokens::class.java.classLoader): DtTokens {
            val base = loader.getResourceAsStream("dtandroid/theme/tokens.json")?.use { it.readBytes().decodeToString() }
                ?: throw TokenException("tokens.json is not packed into the app")
            val layers = skin.layers(variant, desktopTheme).map { f ->
                loader.getResourceAsStream("dtandroid/theme/$f")?.use { it.readBytes().decodeToString() }
                    ?: throw TokenException("$f is not packed into the app")
            } + listOfNotNull(overrideJson)
            return DtTokens(TokenSource.parse(base, layers))
        }
    }
}

/**
 * The interface skins (brief PUI2a; brief P8d item 8: two of them; brief P12a: four). [key] is the stored value of the
 * app setting `interface`, [files] the token files loaded on top of tokens.json, in order (they are the dark variant),
 * [lightFile] and [midFile] the light and mid-grey variants' colours on top of those, and [label] the name the settings
 * screen shows. "modern" is the phone darkroom (brief PUI3a's l1 layout on the modern colours); the first modern skin
 * (panels layout, M1 colours) is gone, and its stored value opens this one. Brief P12a, from round 2 of the theme
 * mockups: "sumi" (ink on washi, thin icons, Shippori Mincho and Zen Kaku Gothic New, darktable's panels layout) and
 * "soft" (tonal peach, large radii, bold icons, Plus Jakarta Sans, the modern phone darkroom).
 */
enum class Skin(val key: String, val files: List<String>, val lightFile: String?, val midFile: String?, val label: String) {
    DARKTABLE("darktable", emptyList(), "light-tokens.json", "mid-tokens.json", "darktable"),
    MODERN("modern", listOf("modern-tokens.json", "l1-tokens.json"), "modern-light-tokens.json", "modern-mid-tokens.json", "modern"),
    SUMI("sumi", listOf("sumi-tokens.json"), "sumi-light-tokens.json", "sumi-mid-tokens.json", "sumi"),
    SOFT("soft", listOf("modern-tokens.json", "l1-tokens.json", "soft-tokens.json"), "soft-light-tokens.json", "soft-mid-tokens.json", "soft"),
    /**
     * Owner, 13 Dec 2026 (X8b question 2): desktop darktable's own themes bundled as one skin, darktable's panels layout.
     * Its variants are [DesktopTheme]s (desktop's preferences › general › theme), not dark / mid grey / light.
     */
    ORIGINAL("original", emptyList(), null, null, "original darktable"),
    /**
     * Brief P12c, from round 3 of the theme mockups (one named object each, calm and plain, the object only in small
     * touches), darktable's panels layout; each has a neutral grey variant whose greys are the same in all three, so
     * only the typeface and the touches tell them apart. "film box" (the Kodak Tri-X 400 box): warm paper greys, its
     * yellow as the one accent, square corners, Libre Franklin. "instant" (Polaroid 600 film): lighttable photos in
     * instant frames with a handwritten caption, the rainbow stripe under the open tab, Nunito Sans. "grade" (Ilford
     * Multigrade filters): slider fills in the yellow-to-magenta grade ramp, a see-through gel tag in the grade of a
     * photo's rating, Newsreader titles over Figtree.
     */
    FILMBOX("filmbox", listOf("filmbox-tokens.json"), "filmbox-light-tokens.json", "filmbox-mid-tokens.json", "film box"),
    INSTANT("instant", listOf("instant-tokens.json"), "instant-light-tokens.json", "instant-mid-tokens.json", "instant"),
    GRADE("grade", listOf("grade-tokens.json"), "grade-light-tokens.json", "grade-mid-tokens.json", "grade");

    /** whether the variants of this skin are desktop's themes ([DesktopTheme]) instead of [Variant]s */
    val desktopThemes: Boolean get() = this == ORIGINAL

    /** brief P12a: the file of a variant on top of [files] (none: the dark variant is [files] themselves) */
    fun variantFile(v: Variant): String? = when (v) { Variant.DARK -> null; Variant.MID -> midFile; Variant.LIGHT -> lightFile }

    /** the token files on top of tokens.json, in order: the skin's, then its variant's (or its desktop theme's) */
    fun layers(v: Variant, theme: DesktopTheme = DesktopTheme.DEFAULT): List<String> =
        files + listOfNotNull(if (desktopThemes) theme.file else variantFile(v))

    companion object {
        /** stored values: the keys; brief P8d: "l1" (the phone darkroom's first name) is modern too */
        fun fromKey(k: String?): Skin = when (k) { "modern", "l1" -> MODERN; "sumi" -> SUMI; "soft" -> SOFT; "original" -> ORIGINAL; "filmbox" -> FILMBOX; "instant" -> INSTANT; "grade" -> GRADE; else -> DARKTABLE }
    }
}

/**
 * Owner, 13 Dec 2026: the variants of the "original darktable" skin: desktop's GTK themes at the pinned commit
 * (data/themes, one .css file each), named as desktop's preferences › general › theme names them. [file] is written from the CSS by
 * tools/theme/desktop-themes.py. Desktop's five darktable-icons* themes are these colours with the module group tabs
 * drawn as icons; they add no colours, so a stored icons theme opens its colour twin ([fromKey]). Desktop's default is
 * darktable-elegant-grey.
 */
enum class DesktopTheme(val key: String, val file: String) {
    DARKTABLE("darktable", "original-classic-tokens.json"),
    ELEGANT_DARK("darktable-elegant-dark", "original-elegant-dark-tokens.json"),
    ELEGANT_DARKER("darktable-elegant-darker", "original-elegant-darker-tokens.json"),
    ELEGANT_GREY("darktable-elegant-grey", "original-elegant-grey-tokens.json"),
    ELEGANT_HIGHCONTRAST("darktable-elegant-highcontrast", "original-elegant-highcontrast-tokens.json");

    /** desktop shows the theme's file name; so does the app, in every language */
    val label: String get() = key

    companion object {
        val DEFAULT = ELEGANT_GREY

        /** a stored value or a desktop darktablerc `ui_last/theme`; unknown: desktop's default */
        fun fromKey(k: String?): DesktopTheme {
            entries.firstOrNull { it.key == k }?.let { return it }
            if (k == "darktable-icons") return DARKTABLE
            if (k != null && k.startsWith("darktable-icons-")) return entries.firstOrNull { it.key == "darktable-elegant-" + k.removePrefix("darktable-icons-") } ?: DEFAULT
            return DEFAULT
        }
    }
}

/** Brief P12a: the three variants every skin has: dark, mid grey (the interface around the photo in middle grey), light. */
enum class Variant { DARK, MID, LIGHT }

/**
 * Brief P8d item 8: the app setting `theme`: dark (the default), light, or as the system is set; brief P12a: mid grey.
 * Follow system picks dark or light (Android has no mid-grey mode).
 */
enum class ThemeMode(val key: String, val label: String) {
    DARK("dark", "dark"), MID("mid", "mid grey"), LIGHT("light", "light"), SYSTEM("system", "follow system");

    fun variant(systemDark: Boolean): Variant = when (this) {
        DARK -> Variant.DARK; MID -> Variant.MID; LIGHT -> Variant.LIGHT
        SYSTEM -> if (systemDark) Variant.DARK else Variant.LIGHT
    }

    fun light(systemDark: Boolean): Boolean = variant(systemDark) == Variant.LIGHT

    companion object {
        fun fromKey(k: String?): ThemeMode = entries.firstOrNull { it.key == k } ?: DARK
    }
}

class TokenException(message: String) : Exception(message)

/** Token values by name: the base file, then an override file's values on top. */
class TokenSource private constructor(private val values: Map<String, JsonPrimitive>, val unknownOverrides: List<String>) {

    fun color(name: String): Color = parseColor(name, string(name))

    fun dp(name: String): Dp = number(name).toFloat().dp

    fun sp(name: String): TextUnit = number(name).toFloat().sp

    fun number(name: String): Double {
        val v = values[name] ?: throw TokenException("token $name missing")
        if (v.isString) throw TokenException("token $name must be a number")
        return v.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 } ?: throw TokenException("token $name must be a number >= 0")
    }

    /** a token whose value is one of [allowed] words */
    fun choice(name: String, allowed: Set<String>): String {
        val v = string(name)
        if (v !in allowed) throw TokenException("token $name must be one of ${allowed.sorted().joinToString()}")
        return v
    }

    private fun string(name: String): String {
        val v = values[name] ?: throw TokenException("token $name missing")
        if (!v.isString) throw TokenException("token $name must be a colour string")
        return v.content
    }

    companion object {
        fun parse(baseJson: String, overrideJson: String? = null): TokenSource = parse(baseJson, listOfNotNull(overrideJson))

        /** the base file, then each override file's values on top, in order */
        fun parse(baseJson: String, overrides: List<String>): TokenSource {
            val base = tokens(baseJson)
            val over = LinkedHashMap<String, JsonPrimitive>()
            for (o in overrides) over.putAll(tokens(o))
            val unknown = over.keys.filter { it !in base }.sorted()
            for ((k, v) in over) {
                val b = base[k] ?: continue
                if (b.isString != v.isString) throw TokenException("override of $k has the wrong kind of value")
                if (v.isString && !isChoice(k)) parseColor(k, v.content)
            }
            return TokenSource(base + over.filterKeys { it in base }, unknown)
        }

        /** names that hold a word, not a colour (brief P12a: the typefaces, `font.*`, too) */
        private fun isChoice(name: String) = name.startsWith("shape.") || name.startsWith("font.")

        private fun tokens(json: String): Map<String, JsonPrimitive> {
            val o = try {
                Json.parseToJsonElement(json).jsonObject
            } catch (e: Exception) {
                throw TokenException("not a JSON object: ${e.message}")
            }
            return o.filterKeys { it != "comment" }.mapValues { (k, v) ->
                v as? JsonPrimitive ?: throw TokenException("token $k must be a string or a number")
            }
        }

        fun parseColor(name: String, s: String): Color {
            val hex = s.removePrefix("#")
            val argb = when (hex.length) {
                6 -> hex.toLongOrNull(16)?.let { it or 0xFF000000L }
                8 -> hex.toLongOrNull(16)
                else -> null
            } ?: throw TokenException("token $name: \"$s\" is not #rrggbb or #aarrggbb")
            return Color(argb.toInt())
        }
    }
}

internal fun JsonObject.keysWithout(k: String) = keys - k
