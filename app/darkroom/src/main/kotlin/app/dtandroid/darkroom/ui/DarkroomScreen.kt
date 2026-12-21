// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.BottomView
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.InstanceKey
import app.dtandroid.darkroom.Overlay
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/** Which layout a window gets: decided by its size, not by the kind of device (ui-spec.md 1). */
enum class DarkroomLayout { PHONE, TABLET }

/**
 * The darkroom. Phone portrait and tablet landscape layouts share all logic
 * ([DarkroomController]); the tablet layout is used from the window size in
 * the tokens `size.tabletMinWidth` x `size.tabletMinHeight` upwards.
 */
@Composable
fun DarkroomScreen(
    controller: DarkroomController,
    onBack: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    layout: DarkroomLayout? = null,
    /** import and export of module layouts; null where there is no file picker (tests) */
    layoutFiles: LayoutFiles? = null,
    /** the app's photo menu ("more" in the top bar), after the darkroom's own "styles…" */
    actions: List<HostAction> = emptyList(),
    /** brief P3b: import of .dtstyle and .dtpreset files; null where there is no file picker (tests) */
    importFiles: ImportFiles? = null,
) {
    app.dtandroid.darkroom.ProvideAppText()
    val s by controller.state.collectAsState()
    val live by controller.liveValues.collectAsState()
    // brief P3b: the styles are read in the background once, so the list opens without a wait
    LaunchedEffect(s.info != null) { if (s.info != null) controller.stylesPresets.prefetch() }
    if (s.layoutEditor) {
        LayoutEditorScreen(controller, layoutFiles, modifier)
        return
    }
    if (s.simpleLayoutEditor) {
        SimpleLayoutEditorScreen(controller, layoutFiles, modifier)
        return
    }
    BoxWithConstraints(modifier.fillMaxSize().background(DtTheme.colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val tablet = when (layout) {
            null -> maxWidth >= DtTheme.sizes.tabletMinWidth && maxHeight >= DtTheme.sizes.tabletMinHeight
            else -> layout == DarkroomLayout.TABLET
        }
        // brief PUI3a: the l1 skin has its own phone layout (upright and sideways); the tablet layout stays
        val l1 = !tablet && DtTheme.l1.layout
        // brief P3b: the photo menu always has "styles…"
        when {
            tablet -> TabletLayout(controller, s, live, onBack, onDone, menu = true, importFiles)
            l1 -> app.dtandroid.darkroom.ui.l1.L1Darkroom(controller, s, live, onBack, actions, importFiles, sideways = maxWidth > maxHeight)
            else -> PhoneLayout(controller, s, live, onBack, onDone, menu = true)
        }
        Overlays(controller, s, tablet, actions)
        VersionsOverlays(controller, s, tablet) // brief P3f
        StylesOverlays(controller, s, tablet, importFiles, stylesInPanel = tablet || l1)
        CopyPasteOverlays(controller, s, tablet) // brief P3j
        // brief P3d: the masks tab's sheets
        val ms by controller.masks.state.collectAsState()
        MasksOverlays(controller, s, ms, tablet)
        ParametricOverlays(controller, s, tablet) // brief P3d stage 2b
        LensOverlays(controller, s, tablet) // brief P6d
        FramingWatermarkOverlays(controller, s, tablet) // brief P6e
        CompositeOverlays(controller, s, tablet) // brief DT58-composite
        // brief P3g: the export screen over the whole darkroom
        if (s.overlay == Overlay.Export) ExportScreen(controller, s, tablet)
    }
}

// ----------------------------------------------------------------------- phone

/** the info line's chevron points up: a tap folds the area under the photo away */
private const val FOLD_UP_DEGREES = 180f

@Composable
private fun PhoneLayout(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, onBack: () -> Unit, onDone: () -> Unit, menu: Boolean) {
    // owner, 9 Dec 2026 (as LightPhotoLibrary's phone app): a swipe up or down on the info line or the module group tabs
    // makes the photo smaller or larger and the panel under it the other way; kept while the app runs
    var photoHeight by rememberSaveable { mutableStateOf(Float.NaN) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        // the photo's height in pixels (NaN: the theme's height until the first swipe)
        val shown = if (photoHeight.isNaN()) DtTheme.sizes.photoPhoneHeight else with(density) { photoHeight.toDp() }
        val minH = maxHeight * MIN_PHOTO_SHARE
        val maxH = maxHeight * MAX_PHOTO_SHARE
        val split = Modifier.draggable(rememberDraggableState { d ->
            val now = if (photoHeight.isNaN()) with(density) { shown.toPx() } else photoHeight
            photoHeight = (now + d).coerceIn(with(density) { minH.toPx() }, with(density) { maxH.toPx() })
        }, Orientation.Vertical)
        Column(Modifier.fillMaxSize()) {
            PhoneTopBar(controller, s, onBack, onDone, menu)
            PhotoView(controller, s, DtTheme.space.s2, twoFingerUndo = true, Modifier.fillMaxWidth().height(shown.coerceIn(minH, maxH)).tourAnchor(TourAnchor.DR_PHOTO))
            // owner, 13 Dec 2026: a tap on the info line folds it, the last edit line and the filmstrip away (kept in the
            // l1 settings); a tap on the slim bar left in their place brings them back. The crop tool's and the colour
            // picker's lines stay: they belong to the tool in use
            val under by controller.l1.prefs.collectAsState()
            val folded = under.underPhotoFolded
            val fold = { controller.l1.update { it.copy(underPhotoFolded = !it.underPhotoFolded) } }
            val toolLine = s.cropTool != null || pickerLine(s, controller.showPickedValues)
            if (folded && !toolLine) {
                Box(
                    split.tourAnchor(TourAnchor.DR_SPLIT).fillMaxWidth().height(DtTheme.sizes.icon)
                        .clickable(role = Role.Button, onClickLabel = AppText.t("show the info and filmstrip")) { fold() }
                        .semantics { contentDescription = AppText.t("show the info and filmstrip") },
                    contentAlignment = Alignment.Center,
                ) { DtIconImage(DtIcon.ChevronDown, null, DtTheme.colors.textMuted, DtTheme.sizes.icon) }
            } else {
                Box(
                    split.tourAnchor(TourAnchor.DR_SPLIT)
                        .clickable(enabled = !toolLine, role = Role.Button, onClickLabel = AppText.t("fold away the info and filmstrip")) { fold() }
                        .semantics { contentDescription = "drag up or down to resize the photo" },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    InfoLine(s, controller.showPickedValues, controller.desktopPrefs)
                    if (!toolLine) DtIconImage(DtIcon.ChevronDown, null, DtTheme.colors.textMuted, DtTheme.sizes.icon,
                        Modifier.padding(end = DtTheme.space.page).rotate(FOLD_UP_DEGREES))
                }
            }
            // brief P3a deliverable 4: rotation and straighten while the crop tool is open
            CropRotationRow(controller, s)
            if (!folded) {
                LastEditLine(s)
                if (s.filmstrip) Filmstrip(controller, s, DtTheme.sizes.filmstripPhone, DtTheme.sizes.thumbPhoneWidth, DtTheme.sizes.thumbPhoneHeight, centered = false)
            }
            Notices(s)
            // brief P3d: while a shape is drawn the tool panel replaces the bottom panel and its tabs
            val ms by controller.masks.state.collectAsState()
            val draw = ms.draw
            if (draw != null) {
                DrawPanel(controller, s, draw, Modifier.weight(1f))
                return@Column
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (s.view) {
                    // owner, 10 Dec 2026: modern's workspace (layout name, search, groups) adapted to this theme; the
                    // groups as tabs or a strip as settings › look › module layout says
                    BottomView.MODULES -> {
                        val l1Prefs = controller.l1Shown()
                        val strip = l1Prefs.groupsPlacement == app.dtandroid.darkroom.GroupsPlacement.STRIP
                        // owner, 13 Dec 2026: "simplified" in the module layouts menu: sliders in place of the module list
                        if (l1Prefs.simplified) SimpleWorkspace(controller, s, live, strip = strip, split = split, modifier = Modifier.fillMaxSize(), side = l1Prefs.groupsSide)
                        else PhoneWorkspace(controller, s, live, strip = strip, split = split, modifier = Modifier.fillMaxSize(), side = l1Prefs.groupsSide)
                    }
                    BottomView.HISTORY -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        HistoryView(controller, s)
                    }
                    BottomView.MASKS -> MasksTab(controller, s, ms, Modifier.fillMaxSize())
                }
            }
            BottomTabs(controller, s)
        }
    }
}

/** The phone photo's height, as a share of the darkroom's height, at least and at most (swipe on the info line). */
private const val MIN_PHOTO_SHARE = 0.15f
private const val MAX_PHOTO_SHARE = 0.75f

@Composable
private fun PhoneTopBar(controller: DarkroomController, s: DarkroomState, onBack: () -> Unit, onDone: () -> Unit, menu: Boolean) {
    val c = DtTheme.colors
    // brief P8k: the shared top bar; brief P11b: a swipe across it does what settings › gestures says ("top bar")
    // Owner, 9 Dec 2026: as darktable and the lighttable, the view switch at the top ("lighttable" leaves, as "done"
    // and the back arrow did); no "before" button (darktable has none: snapshots, or "show original" in the menu);
    // the photo's name on its own row, so it is readable
    Column(Modifier.fillMaxWidth().darkroomTopSwipe(controller)) {
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.lighttableHeader).padding(horizontal = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically) {
            // owner, 10 Dec 2026: the switch's words must not move between the views: the same widths around it as the
            // lighttable's header (left panel icon | switch | settings, right panel icons)
            Spacer(Modifier.width(DtTheme.sizes.button))
            ViewSwitch(onDone, Modifier.weight(1f).tourAnchor(TourAnchor.DR_LEAVE))
            // owner, 20 Dec 2026: the settings cog at the very place of the lighttable's
            SettingsButton(controller)
            if (menu) MoreButton(controller) else Spacer(Modifier.width(DtTheme.sizes.button))
        }
        DtTopBar {
            Row(
                Modifier.weight(1f).height(DtTheme.sizes.touch)
                    .clickable(role = Role.Button) { controller.toggleFilmstrip() }
                    .semantics {
                        contentDescription = (if (s.filmstrip) "Hide" else "Show") + " filmstrip for ${s.series.name}"
                        stateDescription = if (s.filmstrip) "expanded" else "collapsed"
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                    // brief P2f: shortened in the middle, so the number at the end of the name stays visible
                    DtText(s.current?.fileName ?: "", DtTheme.type.title, c.textStrong, middle = true)
                    DtText(seriesLine(s), DtTheme.type.small, c.textMuted)
                }
                DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon,
                    Modifier.padding(start = DtTheme.space.s1).rotate(if (s.filmstrip) HALF_TURN else NO_TURN))
            }
            ExportIndicator(controller, s, compact = true) // brief P3g: the numbers only, the photo's name keeps its room
            OriginalShown(controller, s, compact = true)
            // owner, 9 Dec 2026: the versions are a tab at the bottom (BottomTabs), not a chip here
        }
    }
}

/** The "lighttable | darkroom" switch of the lighttable's header, darkroom active: "lighttable" leaves the darkroom. */
@Composable
private fun ViewSwitch(onLighttable: () -> Unit, modifier: Modifier = Modifier) =
    DtViewSwitch(darkroom = true, onLighttable = onLighttable, onDarkroom = {}, modifier)

/** Settings, as the lighttable's header has it (same icon, same colour, same place after the view switch). */
@Composable
private fun SettingsButton(controller: DarkroomController) =
    DtIconButton(DtIcon.Settings, "settings", DtTheme.colors.text, { controller.openSettings() }, Modifier.tourAnchor(TourAnchor.DR_SETTINGS))

/** Brief P2f: the photo menu behind an icon, so the title keeps its room. */
@Composable
private fun MoreButton(controller: DarkroomController) {
    DtIconButton(DtIcon.More, "more", DtTheme.colors.text, { controller.setOverlay(Overlay.HostMenu) }, Modifier.tourAnchor(TourAnchor.DR_MENU), iconSize = DtTheme.sizes.iconLarge)
}

private const val HALF_TURN = 180f
private const val NO_TURN = 0f

fun seriesLine(s: DarkroomState) =
    if (s.series.items.isEmpty()) "" else "${s.series.name} · ${s.index + 1} of ${s.series.items.size}"

/** While the unedited picture is shown ("show original" in the menu): a mark that says so; a tap shows the edit again. */
@Composable
private fun OriginalShown(controller: DarkroomController, s: DarkroomState, compact: Boolean = false) {
    if (!s.before) return
    DtTextButton(AppText.t("original"), { controller.launch { setBefore(false) } }, selected = true, compact = compact,
        modifier = Modifier.semantics { contentDescription = "original shown, tap to show the edit" })
}

@Composable
private fun BottomTabs(controller: DarkroomController, s: DarkroomState) {
    Column(Modifier.fillMaxWidth().tourAnchor(TourAnchor.DR_TABS)) {
        Divider()
        Row(Modifier.fillMaxWidth().height(DtTheme.sizes.bottomTabs)) {
            for ((v, label) in listOf(BottomView.MODULES to "modules", BottomView.MASKS to "masks", BottomView.HISTORY to "history · ${s.history.end}")) {
                val sel = s.view == v && s.overlay != Overlay.Versions
                // brief P8d item 10: the shared open-tab mark (accent underline and text)
                Column(Modifier.weight(1f).fillMaxHeight().activeTab(sel).clickable(role = Role.Tab) { controller.setView(v) }) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DtText(label, DtTheme.type.label, activeTabText(sel, DtTheme.colors.textDim))
                    }
                }
            }
            // owner, 9 Dec 2026: the versions next to modules, masks and history; it opens the versions sheet (duplicate
            // manager), as the top bar's chip did
            if (s.versionsAvailable && s.info != null) {
                Column(Modifier.weight(1f).fillMaxHeight().activeTab(s.overlay == Overlay.Versions)
                    .clickable(role = Role.Tab) { controller.launch { openVersions() } }
                    .semantics(mergeDescendants = true) { contentDescription = "versions, v${s.current?.version ?: 0}" }) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DtText("${AppText.t("versions")} · v${s.current?.version ?: 0}", DtTheme.type.label,
                            activeTabText(s.overlay == Overlay.Versions, DtTheme.colors.textDim))
                    }
                }
            }
        }
    }
}

/** The read-only banner and the last engine error. */
@Composable
internal fun Notices(s: DarkroomState) {
    val c = DtTheme.colors
    s.readOnlyReason?.let {
        Box(Modifier.fillMaxWidth().background(c.banner).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)
            .semantics { contentDescription = "read only" }) {
            DtText(it, DtTheme.type.label, c.textStrong, maxLines = 4)
        }
    }
    s.message?.let {
        Box(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)) {
            DtText(it, DtTheme.type.small, c.textMuted, maxLines = 3)
        }
    }
    // brief P2f: the open photo's sync, while it runs (R16)
    s.syncStep?.let {
        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)) {
            DtText(it, DtTheme.type.small, c.textMuted)
            ProgressLine(s.syncProgress ?: 0f, Modifier.padding(top = DtTheme.space.hair))
        }
    }
}

/** Brief P2f (R15): the last edit as LightPhotoLibrary reports it, on the phone under the info line. */
@Composable
internal fun LastEditLine(s: DarkroomState) {
    s.lastEdit?.let {
        Box(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page), contentAlignment = Alignment.Center) {
            DtText(it, DtTheme.type.small, DtTheme.colors.textMuted)
        }
    }
}

// ----------------------------------------------------------------------- tablet

@Composable
private fun TabletLayout(controller: DarkroomController, s: DarkroomState, live: Map<Pair<InstanceKey, Int>, Double>, onBack: () -> Unit, onDone: () -> Unit, menu: Boolean,
                         importFiles: ImportFiles?) {
    val sp by controller.stylesPresets.state.collectAsState()
    Column(Modifier.fillMaxSize()) {
        TabletTopBar(controller, s, onBack, onDone, menu)
        Divider()
        Row(Modifier.weight(1f).fillMaxWidth()) {
            // brief P3d: the left panel holds the history and, in a second tab, the masks; the tool panel while drawing
            val ms by controller.masks.state.collectAsState()
            val draw = ms.draw
            Column(Modifier.width(DtTheme.sizes.tabletLeftPanel).fillMaxHeight().tourAnchor(TourAnchor.DR_TABLET_LEFT)) {
                if (draw != null) DrawPanel(controller, s, draw, Modifier.weight(1f))
                else {
                    val masksShown = s.view == BottomView.MASKS
                    DtTabRow(listOf(BottomView.HISTORY, BottomView.MASKS), if (masksShown) BottomView.MASKS else BottomView.HISTORY,
                        { controller.setView(it) }, DtTheme.sizes.groupTabs) { v, sel ->
                        DtText(if (v == BottomView.MASKS) "masks" else "history · ${s.history.end}", DtTheme.type.label,
                            if (sel) DtTheme.colors.textBright else DtTheme.colors.textDim)
                    }
                    if (masksShown) MasksTab(controller, s, ms, Modifier.weight(1f))
                    else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        SnapshotsSection(controller, s) // brief P3h: above the history, as desktop's left panel
                        PanelHeading("history")
                        HistoryRows(controller, s)
                        HistoryActions(controller, s, withUndo = false)
                        PanelHeading("image information")
                        ImageInformation(s)
                    }
                }
            }
            VerticalDivider(Modifier.fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Notices(s)
                PhotoView(controller, s, DtTheme.space.s4, twoFingerUndo = false, Modifier.weight(1f).fillMaxWidth().tourAnchor(TourAnchor.DR_PHOTO))
                CropRotationRow(controller, s) // brief P3a deliverable 4
                if (pickerLine(s, controller.showPickedValues)) InfoLine(s, controller.showPickedValues) // brief P3c deliverable 4: the picked values under the photo
                if (s.filmstrip) Filmstrip(controller, s, DtTheme.sizes.filmstripTablet, DtTheme.sizes.thumbTabletWidth, DtTheme.sizes.thumbTabletHeight, centered = true)
            }
            VerticalDivider(Modifier.fillMaxHeight())
            Column(Modifier.width(DtTheme.sizes.tabletRightPanel).fillMaxHeight()) {
                // brief P3b deliverable 5: presets and styles beside the photo, in place of the module list
                if (stylesPanelWanted(s, sp)) StylesPanel(controller, s, importFiles, Modifier.weight(1f))
                else {
                    val l1Prefs = controller.l1Shown()
                    if (l1Prefs.simplified) {
                        SimpleWorkspace(controller, s, live, strip = l1Prefs.groupsPlacement == app.dtandroid.darkroom.GroupsPlacement.STRIP,
                            split = Modifier, modifier = Modifier.weight(1f), side = l1Prefs.groupsSide)
                    } else {
                        GroupTabs(controller, s)
                        ModuleList(controller, s, live, tablet = true, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TabletTopBar(controller: DarkroomController, s: DarkroomState, onBack: () -> Unit, onDone: () -> Unit, menu: Boolean) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.tabletTopBar).padding(start = DtTheme.space.s2, end = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        ViewSwitch(onDone, Modifier.tourAnchor(TourAnchor.DR_LEAVE)) // owner, 9 Dec 2026: the view switch replaces the back arrow and "done"
        SettingsButton(controller) // owner, 20 Dec 2026: beside the switch, as in the lighttable's header
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3, Alignment.CenterHorizontally),
        ) {
            DtText(s.current?.fileName ?: "", DtTheme.type.title, c.textStrong, middle = true)
            // brief P3a: with the crop tool open, the size the cropped picture will have
            DtText(s.cropTool?.let { cropNote(it) } ?: infoLineText(s, controller.desktopPrefs), DtTheme.type.label, // brief X8
                if (s.cropTool != null) c.text else c.textMuted)
            Row(
                Modifier.height(DtTheme.sizes.touch).clickable(role = Role.Button) { controller.toggleFilmstrip() }
                    .semantics { stateDescription = if (s.filmstrip) "expanded" else "collapsed" }
                    .padding(horizontal = DtTheme.space.s2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DtText(seriesLine(s), DtTheme.type.label, c.textMuted)
                DtIconImage(DtIcon.ChevronDown, null, c.textMuted, DtTheme.sizes.icon,
                    Modifier.padding(start = DtTheme.space.s1).rotate(if (s.filmstrip) HALF_TURN else NO_TURN))
            }
        }
        ExportIndicator(controller, s) // brief P3g
        DtIconButton(DtIcon.Undo, "undo", c.textStrong, enabled = s.undo.canUndo, onClick = { controller.launch { undo() } },
            modifier = Modifier.tourAnchor(TourAnchor.DR_UNDO)) // brief P13c-2: the walk's undo stop
        DtIconButton(DtIcon.Redo, "redo", c.textStrong, enabled = s.undo.canRedo, onClick = { controller.launch { redo() } })
        VersionsChip(controller, s) // brief P3f
        OriginalShown(controller, s)
        if (menu) MoreButton(controller)
    }
}

@Composable
internal fun ImageInformation(s: DarkroomState) {
    val c = DtTheme.colors
    val e = s.info?.exif
    val rows = listOfNotNull(
        "filename" to (s.current?.fileName ?: ""),
        "series" to s.series.name,
        s.current?.let { "version" to "${it.version}" },
        s.current?.let { c -> java.io.File(c.rawPath).parentFile?.let { "film roll" to it.name } },
        s.current?.let { c -> java.io.File(c.rawPath).parentFile?.let { "folder" to it.path } },
        s.current?.let { "full path" to it.rawPath },
        e?.let { "camera" to cameraName(it) },
        e?.let { "lens" to it.lens },
        e?.let { "exposure" to exifLine(it, withCamera = false) },
        s.info?.let { "size" to "${it.width} × ${it.height}" },
        s.lastEdit?.let { "last edit" to it },
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s3),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for ((k, v) in rows) Row {
            DtText(k, DtTheme.type.label, c.textMuted, Modifier.width(DtTheme.sizes.tabletInfoLabel))
            DtText(v, DtTheme.type.label, c.text, Modifier.weight(1f))
        }
        Spacer(Modifier.height(DtTheme.space.s2))
    }
}

/** Brief P11b: a swipe left or right across the darkroom's top bar: the gesture set for it in settings › gestures. */
@Composable
internal fun Modifier.darkroomTopSwipe(controller: DarkroomController): Modifier = swipeAcross { d ->
    when (d) {
        app.dtandroid.darkroom.SwipeDir.LEFT -> controller.navGesture(app.dtandroid.darkroom.NavGesture.TOP_LEFT)
        app.dtandroid.darkroom.SwipeDir.RIGHT -> controller.navGesture(app.dtandroid.darkroom.NavGesture.TOP_RIGHT)
        else -> false
    }
}
