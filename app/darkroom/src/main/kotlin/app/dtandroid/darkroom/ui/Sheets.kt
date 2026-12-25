// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.dtandroid.darkroom.ui.l1.L1FileMenuOverlay
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.DarkroomState
import app.dtandroid.darkroom.HostAction
import app.dtandroid.darkroom.HostKind
import app.dtandroid.darkroom.Overlay
import app.dtandroid.schema.Binding
import app.dtandroid.schema.Control
import app.dtandroid.schema.ValueFormat
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlinx.serialization.json.JsonPrimitive

/**
 * The bottom sheet over the screen: a scrim that closes it, a title, "close", then content. Brief P6j: an optional
 * [footer] stays under the content, always visible (the content scrolls above it).
 */
@Composable
fun BoxScope.Sheet(
    title: String, onClose: () -> Unit, maxWidth: androidx.compose.ui.unit.Dp?, scroll: Boolean = true,
    footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val c = DtTheme.colors
    Box(
        Modifier.matchParentSize().background(c.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .semantics { contentDescription = "Close menu" },
    )
    var col = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
    if (maxWidth != null) col = col.widthIn(max = maxWidth)
    Column(
        col.clip(RoundedCornerShape(topStart = DtTheme.sizes.radiusSheet, topEnd = DtTheme.sizes.radiusSheet))
            .background(c.panel)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .imePadding()
            .padding(start = DtTheme.space.page, end = DtTheme.space.page, top = DtTheme.space.s2, bottom = DtTheme.space.s5),
    ) {
        SheetHeader(title, onClose)
        // with a footer the content takes what is left above it (the footer is never pushed off a short screen)
        val body = if (footer != null) Modifier.weight(1f, fill = false) else Modifier
        if (scroll) Column(body.heightIn(max = DtTheme.sizes.sheetMaxHeight).verticalScroll(rememberScrollState())) {
            content()
        } else Column(body) { content() }
        footer?.let { Column { it() } }
    }
}

/**
 * Brief P8k: the one sheet header: `size.sheetHeader` high, the title in `type.title` at the start, then [trailing] (a
 * caption) and the text button "close" (`type.label`, accent, `size.button` high) at the end; [onBack] puts a back button
 * before the title. Every sheet and drop-down menu uses it (Sheet, the styles and presets panel, the l1 file menu).
 */
@Composable
fun SheetHeader(title: String, onClose: (() -> Unit)?, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null,
                backDescription: String = "back", middle: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    val c = DtTheme.colors
    Row(modifier.fillMaxWidth().height(DtTheme.sizes.sheetHeader), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) DtIconButton(app.dtandroid.ui.icons.DtIcon.Back, backDescription, c.text, onBack)
        DtText(title, DtTheme.type.title, c.textStrong, Modifier.weight(1f), middle = middle)
        trailing?.invoke()
        if (onClose != null) Box(
            Modifier.height(DtTheme.sizes.button).clickable(role = Role.Button, onClick = onClose).padding(start = DtTheme.space.s3),
            contentAlignment = Alignment.CenterEnd,
        ) { DtText(stringResource(R.string.common_close), DtTheme.type.label, c.accent) }
    }
}

/** A section heading inside a list (darktable's combobox sections, brief P2j); brief P8k: the shared subheading. */
@Composable
fun SheetSection(label: String) = DtSubHeading(label)

@Composable
fun SheetItem(label: String, enabled: Boolean, selected: Boolean = false, destructive: Boolean = false, icon: DtIcon? = null, onClick: () -> Unit) {
    val c = DtTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.border).background(c.header))
        Row(
            Modifier.fillMaxWidth().height(DtTheme.sizes.row).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { this.selected = selected }
                .padding(horizontal = DtTheme.space.hair),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
        ) {
            // owner, 21 Dec 2026: the current choice of a list must show: in the accent with a check at the right, as
            // every chosen option in settings and the setup (a brighter white alone could not be told apart)
            val tint = when {
                !enabled -> c.textDisabled
                destructive -> c.destructive
                selected -> c.accent
                else -> c.textStrong
            }
            // owner (9 Dec): an optional icon before the label (the collection properties)
            icon?.let { DtIconImage(it, null, if (selected || !enabled) tint else c.textMuted, DtTheme.sizes.icon) }
            DtText(label, DtTheme.type.body, tint, Modifier.weight(1f))
            if (selected) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon)
        }
    }
}

/** owner (10 Dec 2026): the icon of a host entry of the photo menu, as the l1 file menu draws it. */
fun hostIcon(kind: HostKind): DtIcon = when (kind) {
    HostKind.SYNC -> DtIcon.Sync
    HostKind.OPEN_IN_LPL -> DtIcon.PhotoLibrary
    HostKind.SHARE -> DtIcon.Share
    HostKind.JPEG_FILE -> DtIcon.SaveFile
    HostKind.SAVE_XMP -> DtIcon.Sidecar
    HostKind.TAGGING -> DtIcon.Tag
    HostKind.OTHER -> DtIcon.More
}

/** Whatever overlay the state asks for. On tablets the instances menu is inline in the list instead. */
@Composable
fun BoxScope.Overlays(controller: DarkroomController, s: DarkroomState, tablet: Boolean, actions: List<HostAction> = emptyList()) {
    val o = s.overlay ?: return
    val close = { controller.setOverlay(null) }
    val maxW = if (tablet) DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel else null
    when (o) {
        is Overlay.Instances -> if (!tablet) {
            val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority } ?: return
            Sheet(stringResource(R.string.sh_instances, fullName(m)), close, maxW) {
                for (it in instanceMenu(controller, s, m)) SheetItem(it.label, it.enabled, onClick = it.run)
            }
        }
        // brief P3b: the presets list and the styles are StylesOverlays' (StylesSheets.kt)
        is Overlay.Presets, Overlay.Styles -> Unit
        // brief P3g: the export screen is drawn over the whole darkroom (ExportScreen.kt)
        Overlay.Export -> Unit
        // brief P3f: the versions sheet and its questions are VersionsOverlays' (VersionsSheet.kt)
        Overlay.Versions, is Overlay.VersionName, is Overlay.VersionDelete -> Unit
        // brief P6d: lens correction's picker and value list are LensOverlays' (LensPanel.kt)
        is Overlay.LensPicker, is Overlay.LensValue -> Unit
        // brief P6e: the colour dialog and watermark's lists are FramingWatermarkOverlays' (FramingWatermarkPanel.kt)
        is Overlay.ColorDialog, is Overlay.WatermarkFiles, is Overlay.WatermarkFonts -> Unit
        // brief DT58-composite: the overlay photo chooser is CompositeOverlays' (CompositePanel.kt)
        is Overlay.CompositeImages -> Unit
        is Overlay.ListEntries -> {
            val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority } ?: return
            val ms = controller.schema.modules[m.op] ?: return
            val c = ms.control(o.controlId) as? Control.ComboBox ?: return
            // brief P2f: crop's aspect list: darktable's entries in its order; an entry sets ratio and frame
            ms.aspect?.takeIf { c.binding == Binding.Aspect && it.controlId == c.id }?.let { spec ->
                fun int(n: String) = (m.params[n] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: -1
                // the aspect the row shows: the crop tool's while it is open, else the photo's own or the last one chosen
                val (rd, rn) = controller.cropRatioShown(s, o.key, int(spec.ratioD), int(spec.ratioN))
                val cur = app.dtandroid.schema.CropAspect.entryOf(spec, rd, rn)
                Sheet("${fullName(m)} · ${c.label ?: ""}", close, maxW) {
                    for ((i, e) in spec.entries.withIndex()) {
                        SheetItem(e.label, !s.readOnly, selected = i == cur) {
                            controller.setOverlay(null)
                            controller.launch { chooseAspect(o.key, i) }
                        }
                    }
                }
                return
            }
            // brief P2j: a computed list: its entries for these parameters; an entry writes what desktop's callback writes
            (ms.computed[c.id] as? app.dtandroid.schema.ComputedList)?.takeIf { c.binding == Binding.Computed }?.let { model ->
                val cur = model.current(m.params)
                Sheet("${fullName(m)} · ${c.label ?: ""}", close, maxW) {
                    for ((i, e) in model.entries(m.params).withIndex()) {
                        if (e.section) { SheetSection(e.label); continue }
                        SheetItem(e.label, e.enabled && !s.readOnly, selected = i == cur) {
                            controller.setOverlay(null)
                            controller.launch { chooseComputed(o.key, c.id, i) }
                        }
                    }
                }
                return
            }
            // brief P3c deliverable 5: a list the engine gives for this photo
            if (c.binding == Binding.ActionList) {
                val model = ms.actionLists[c.id] ?: return
                val entries = model.entries(s.actionLists[o.key to c.id])
                val cur = model.currentIndex(entries)
                Sheet("${fullName(m)} · ${c.label ?: ""}", close, maxW) {
                    for ((i, e) in entries.withIndex()) {
                        // brief P6a: headings, entries that cannot be chosen (with the reason)
                        if (model.isSection(e)) { SheetSection(model.label(e)); continue }
                        val why = model.whyDisabled(e)
                        SheetItem(if (why != null) "${model.label(e)} ($why)" else model.label(e), why == null && !s.readOnly, selected = i == cur) {
                            controller.setOverlay(null)
                            controller.launch { chooseActionList(o.key, c.id, i) }
                        }
                    }
                }
                return
            }
            // brief P3c: a picker setting (exposure's area mode, ...): the app's own value, nothing written to the engine
            (c.binding as? Binding.Setting)?.let { sb ->
                val setting = ms.pickerSettings[c.id] ?: return
                val cur = setting.entryOf(controller.settingValue(s, o.key.op, sb.key))
                Sheet("${fullName(m)} · ${c.label ?: ""}", close, maxW) {
                    for ((i, e) in setting.entries.withIndex()) {
                        val why = setting.unwritable[e.first]
                        SheetItem(if (why != null) "${e.first} ($why)" else e.first, why == null && !s.readOnly, selected = i == cur) {
                            controller.setOverlay(null)
                            controller.launch { chooseSetting(o.key, c.id, i) }
                        }
                    }
                }
                return
            }
            val b = c.binding as? Binding.Param ?: return
            val field = ms.params[b.path]
            val cur = app.dtandroid.schema.ParamRuleInputs(ms, m.params).param(b.path)
            Sheet("${fullName(m)} · ${c.label ?: ""}", close, maxW) {
                for (e in c.entries) {
                    SheetItem(e.label, e.sensitive && !s.readOnly, selected = e.value == cur) {
                        val v: JsonPrimitive? = when (c.paramType) {
                            "enum" -> field?.enumValues?.entries?.firstOrNull { it.value == e.value }?.key?.let { JsonPrimitive(it) }
                            "bool" -> JsonPrimitive(e.value != 0)
                            else -> JsonPrimitive(e.value)
                        }
                        controller.setOverlay(null)
                        if (v != null) controller.launch { setParam(o.key, b.path, v) }
                    }
                }
            }
        }
        is Overlay.NumberEntry -> {
            val ms = controller.schema.modules[o.key.op] ?: return
            // brief P6a: with the limits the engine gives per state (white balance's fine tuning)
            val c = (ms.control(o.controlId) as? Control.Slider)?.let { controller.withActionRange(s, o.key, it) } ?: return
            val cur = controller.sliderValue(s, o.key, c, emptyMap()) ?: c.default
            val lo = ValueFormat.numberText(c, minOf(c.hardMin, c.hardMax))
            val hi = ValueFormat.numberText(c, maxOf(c.hardMin, c.hardMax))
            // owner, 13 Dec 2026: − and + step the value (the slider's step; held, they repeat, then go ten steps at a
            // time), applied at once as a slider drag (one history item for each press), within the range; the last value
            // stepped to is kept exactly, not as rounded text
            var raw by remember(o) { mutableStateOf(cur) }
            TextEntrySheet(
                title = "${c.label ?: ""}${c.format}",
                hint = stringResource(R.string.sh_hint_range, lo, hi, c.format),
                initial = ValueFormat.numberText(c, cur),
                number = true,
                onClose = close,
                step = { text, by ->
                    val base = if (text.trim() == ValueFormat.numberText(c, raw)) raw else ValueFormat.parse(c, text) ?: raw
                    val v = ValueFormat.stepped(c, base, by)
                    raw = v
                    if (!s.readOnly) controller.drag(o.key, c.id, c.binding, v, c.integer)
                    ValueFormat.numberText(c, v)
                },
                stepEnd = { if (!s.readOnly) controller.endDrag(o.key, c.id, c.binding, c.integer) },
            ) { text ->
                val v = ValueFormat.parse(c, text)
                if (v == null) AppText.get(R.string.sh_enter_number, lo, hi) else {
                    controller.setOverlay(null)
                    controller.launch { setSlider(o.key, c.binding, v, c.integer, c.id) }
                    null
                }
            }
        }
        is Overlay.SimpleNumberEntry -> {
            // owner, 14 Dec 2026: a simplified slider typed in, with − and + as the modules' sliders have them
            val sl = app.dtandroid.darkroom.simple.SimpleSliders.all.getOrNull(o.sliderId) ?: return
            val inp = controller.simpleInput(s)
            val c = controlOf(sl, sl.neutralIn(inp))
            val cur = sl.read(inp).value
            val lo = ValueFormat.numberText(c, c.hardMin)
            val hi = ValueFormat.numberText(c, c.hardMax)
            var raw by remember(o) { mutableStateOf(cur) }
            TextEntrySheet(
                title = "${AppText.t(sl.label)}${c.format}",
                hint = stringResource(R.string.sh_hint_range, lo, hi, c.format),
                initial = ValueFormat.numberText(c, cur),
                number = true,
                onClose = close,
                step = { text, by ->
                    val base = if (text.trim() == ValueFormat.numberText(c, raw)) raw else ValueFormat.parse(c, text) ?: raw
                    val v = ValueFormat.stepped(c, base, by)
                    raw = v
                    if (!s.readOnly) controller.simpleDrag(sl, v)
                    ValueFormat.numberText(c, v)
                },
                stepEnd = { if (!s.readOnly) controller.simpleEndDrag(sl) },
            ) { text ->
                val v = ValueFormat.parse(c, text)
                if (v == null) AppText.get(R.string.sh_enter_number, lo, hi) else {
                    controller.setOverlay(null)
                    if (!s.readOnly) controller.launch { simpleSet(sl, v) }
                    null
                }
            }
        }
        // brief X6: the view sheet and the global colour picker (ViewAidsSheets.kt)
        Overlay.ViewAids -> ViewAidsSheet(controller, close, maxW)
        Overlay.ColorPicker -> ColorPickerSheet(controller, close, maxW)
        Overlay.Layouts -> Sheet(AppText.t("module layouts"), close, maxW) {
            // owner, 13 Dec 2026: simplified mode first (Lightroom-style sliders over the modules), then desktop's presets
            // menu next to the module groups: built-in layouts first, then the user's
            val prefs = controller.l1.prefs.collectAsState().value
            // owner, 13 Dec 2026: modules or simplified sliders is chosen in settings; this menu lists the layouts of the
            // kind in use and manages them (import and export are in the manage screens)
            if (prefs.simplified) {
                val current = app.dtandroid.darkroom.simple.SimpleLayouts.current(prefs.simpleLayouts, prefs.simpleLayout).name
                for (l in controller.simpleLayouts.layouts()) {
                    val label = if (l.name == app.dtandroid.darkroom.simple.SimpleLayouts.BUILTIN_NAME) AppText.t("simplified") else l.name
                    SheetItem(label, enabled = true, selected = l.name == current) { controller.chooseSimpleLayout(l.name) }
                }
                SheetItem(AppText.t("manage simplified layouts…"), enabled = true) { controller.openSimpleLayoutEditor() }
            } else {
                for (l in s.layoutList) {
                    SheetItem(l.name, enabled = true, selected = l.name == s.layoutName) { controller.launch { chooseLayout(l.name) } }
                }
                SheetItem(AppText.t("manage module layouts…"), enabled = true) { controller.launch { openLayoutEditor() } }
            }
        }
        // brief P8b section 5: the l1 phone layout's ⋮ is the file menu, dropping from the top bar
        Overlay.HostMenu -> if (!tablet && DtTheme.l1.layout) L1FileMenuOverlay(controller, s, actions)
        else Sheet(s.current?.fileName ?: "photo", close, maxW) {
            // brief P3b: the styles, as desktop's quick styles button in the darkroom
            SheetItem(AppText.t("styles…"), enabled = s.info != null, icon = DtIcon.Styles) { controller.setOverlay(Overlay.Styles) }
            // brief P3g: the export screen (darktable's export module, with progress)
            SheetItem(AppText.t("export…"), enabled = s.info != null, icon = DtIcon.Export) { controller.setOverlay(Overlay.Export) }
            // brief P3j: copy and paste of the history (l1 has them in its `more` tool)
            if (tablet || !DtTheme.l1.layout) CopyPasteItems(controller, s) { controller.setOverlay(null) }
            // owner, 9 Dec 2026: the unedited picture, here instead of a "before" button on the top bar (darktable has none;
            // the snapshots in the history tab compare side by side)
            if (tablet || !DtTheme.l1.layout) {
                SheetItem(AppText.t(if (s.before) "show the edit" else "show original"), enabled = s.info != null, selected = s.before, icon = DtIcon.Compare) {
                    controller.setOverlay(null); controller.launch { setBefore(!s.before) }
                }
            }
            // brief X6: desktop's bottom toolbar (indicators, guides, focus peaking), scopes and navigation zoom; and the
            // global colour picker of desktop's left panel
            SheetItem(AppText.t("view…"), enabled = s.info != null, icon = DtIcon.Eye) { controller.setOverlay(Overlay.ViewAids) }
            SheetItem(AppText.t("colour picker…"), enabled = s.info != null, icon = DtIcon.ColorPicker) { controller.setOverlay(Overlay.ColorPicker) }
            // brief P3f: the l1 skin has no versions chip: its "more" opens the same sheet as "duplicate"
            if (!tablet && DtTheme.l1.layout && s.versionsAvailable) {
                SheetItem(AppText.t("duplicate…"), enabled = s.info != null, icon = DtIcon.Duplicate) { controller.launch { openVersions() } }
            }
            for (a in actions) SheetItem(a.label, a.enabled, icon = hostIcon(a.kind)) { controller.setOverlay(null); a.run() }
        }
        is Overlay.SimpleMaskName -> {
            TextEntrySheet(AppText.t("rename mask"), AppText.t("mask name"), o.name, number = false, onClose = close) { text ->
                controller.launch { simpleRenameMask(o.name, text)?.let { why -> showMessage(why) } }
                null
            }
        }
        is Overlay.Rename -> {
            val m = s.modules.firstOrNull { it.op == o.key.op && it.priority == o.key.priority } ?: return
            TextEntrySheet(stringResource(R.string.sh_rename, fullName(m)), AppText.t("instance name"), m.instanceName, number = false, onClose = close) { text ->
                controller.launch { instanceRename(o.key, text.trim()) }
                null
            }
        }
    }
}

/**
 * A − or + button of the number entry: a tap is one step; held, it repeats after a moment, and after ten repeats it
 * goes ten steps at a time ([onStep] gets the number of steps); [onEnd] when the finger lifts.
 */
@Composable
private fun StepButton(label: String, description: String, modifier: Modifier, onEnd: () -> Unit, onStep: (Int) -> Unit) {
    val c = DtTheme.colors
    val current by rememberUpdatedState(onStep)
    val end by rememberUpdatedState(onEnd)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    // the steps taken while held; the tap on release adds none then
    var repeated by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // owner, 14 Dec 2026: the repeat got stuck at times (it ran on the button's pressed state, which can miss its
    // release); it now belongs to the gesture itself: watched on the initial pass (the tap still goes to clickable), it
    // stops in `finally` when the last finger lifts, the touch is cancelled or the button leaves the screen
    val hold = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            repeated = false
            val repeat = scope.launch {
                delay(STEP_REPEAT_AFTER_MS)
                var n = 0
                while (isActive) {
                    repeated = true
                    current(if (n >= STEP_COARSE_AFTER) STEP_COARSE else 1)
                    n++
                    delay(STEP_REPEAT_EVERY_MS)
                }
            }
            try {
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                } while (ev.changes.any { it.pressed })
            } finally {
                repeat.cancel()
                // held and then cancelled (no tap on release): the drag still ends; after a tap the click has ended it
                if (repeated) scope.launch {
                    delay(STEP_END_CHECK_MS)
                    if (repeated) { repeated = false; end() }
                }
            }
        }
    }
    Box(
        modifier
            .height(DtTheme.sizes.button)
            .clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
            .background(if (pressed) c.selected else c.raised)
            .then(hold)
            .clickable(interactionSource = source, indication = null, role = Role.Button) {
                if (!repeated) current(1)
                repeated = false
                end()
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        DtText(label, DtTheme.type.title, if (pressed) c.textBright else c.textStrong)
    }
}

private const val STEP_REPEAT_AFTER_MS = 400L
private const val STEP_REPEAT_EVERY_MS = 80L
private const val STEP_COARSE_AFTER = 10
private const val STEP_COARSE = 10
/** after a held press ends without a tap (cancelled): when the drag is ended, once a tap would have been seen */
private const val STEP_END_CHECK_MS = 100L

/** A sheet with one text field; [onSet] returns an error text or null when done; [extra]: more choices above "set". */
@Composable
internal fun BoxScope.TextEntrySheet(title: String, hint: String, initial: String, number: Boolean, onClose: () -> Unit,
                                     extra: (@Composable () -> Unit)? = null,
                                     /** − / + buttons: the text after stepping [text] by a number of steps (negative: down) */
                                     step: ((text: String, by: Int) -> String)? = null,
                                     /** the finger lifts from − or + */
                                     stepEnd: () -> Unit = {},
                                     onSet: (String) -> String?) {
    val c = DtTheme.colors
    var text by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    Sheet(title, onClose, DtTheme.sizes.tabletRightPanel + DtTheme.sizes.tabletLeftPanel) {
        Box(
            Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it; error = null },
                singleLine = true,
                textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright),
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { error = onSet(text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        DtText(error ?: hint, DtTheme.type.small, if (error != null) c.textStrong else c.textMuted, Modifier.padding(vertical = DtTheme.space.s2))
        if (step != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                StepButton("−", AppText.t("decrease"), Modifier.weight(1f), stepEnd) { n -> text = step(text, -n); error = null }
                StepButton("+", AppText.t("increase"), Modifier.weight(1f), stepEnd) { n -> text = step(text, n); error = null }
            }
        }
        extra?.invoke()
        SheetItem(stringResource(R.string.common_set), enabled = true) { error = onSet(text) }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
