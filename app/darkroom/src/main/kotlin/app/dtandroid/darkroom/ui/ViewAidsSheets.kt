// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ClipMode
import app.dtandroid.darkroom.ClipScheme
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.GuideFlip
import app.dtandroid.darkroom.GuideStroke
import app.dtandroid.darkroom.GuideType
import app.dtandroid.darkroom.Guides
import app.dtandroid.darkroom.Harmony
import app.dtandroid.darkroom.HarmonyWidth
import app.dtandroid.darkroom.OverlayColor
import app.dtandroid.darkroom.Overlay
import app.dtandroid.darkroom.PickerMode
import app.dtandroid.darkroom.PickerStat
import app.dtandroid.darkroom.RawColor
import app.dtandroid.darkroom.RawMode
import app.dtandroid.darkroom.SampleStats
import app.dtandroid.darkroom.ScopeMode
import app.dtandroid.darkroom.Scopes
import app.dtandroid.darkroom.VectorType
import app.dtandroid.darkroom.ViewAidsPrefs
import app.dtandroid.darkroom.ViewColor
import app.dtandroid.darkroom.ZoomPreset
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.schema.PickSelection
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/*
 * Brief X6: the darkroom's viewing aids. Desktop has them in the bottom toolbar (raw overexposed and clipping
 * indicators, soft proofing, gamut check, guides, focus peaking, colour assessment), in the scopes module and in the
 * global colour picker; here they are two sheets reached from the photo menu (⋮): "view…" and "colour picker…".
 * Each long press of desktop's toolbar buttons (their settings popovers) is the part of a section under its switch.
 */

/** The "view…" sheet: every viewing aid with its desktop settings, then the zoom chips (desktop: the navigation module). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.ViewAidsSheet(controller: DarkroomController, close: () -> Unit, maxW: Dp?) {
    val p by controller.viewAids.prefs.collectAsState()
    val set: ((ViewAidsPrefs) -> ViewAidsPrefs) -> Unit = { controller.updateViewAids(it) }
    Sheet(AppText.t("view"), close, maxW) {
        // brief order of value: the indicators first, then guides, scopes, focus peaking, colour assessment, zoom
        DtSection(AppText.t("raw overexposed indicator")) {
            DtSwitchRow(AppText.t("show raw overexposed"), p.rawOn, { set { it.copy(rawOn = !it.rawOn) } },
                sub = AppText.t("marks the photo sites whose raw value reaches the clipping threshold"))
            if (p.rawOn) DtSectionBody {
                ViewChips(AppText.t("mode"), RawMode.entries, p.rawMode, { it.label }) { v -> set { it.copy(rawMode = v) } }
                if (p.rawMode == RawMode.SOLID) ViewChips(AppText.t("color scheme"), RawColor.entries, p.rawColor, { it.label }) { v -> set { it.copy(rawColor = v) } }
                MaskSlider(maskSlider(SLIDER_RAW_THRESHOLD, AppText.t("clipping threshold"), 0.0, 2.0, 1.0, 1.0, 3, ""), p.rawThreshold, true, live = false) { v ->
                    set { it.copy(rawThreshold = v.coerceIn(0.0, 2.0)) }
                }
            }
        }
        DtSection(AppText.t("clipping indicator")) {
            DtSwitchRow(AppText.t("show clipping"), p.clipOn, { set { it.copy(clipOn = !it.clipOn) } },
                sub = AppText.t("marks the pixels that are too dark or too bright for the display"))
            if (p.clipOn) DtSectionBody {
                ViewChips(AppText.t("clipping preview mode"), ClipMode.entries, p.clipMode, { it.label }) { v -> set { it.copy(clipMode = v) } }
                ViewChips(AppText.t("color scheme"), ClipScheme.entries, p.clipScheme, { it.label }) { v -> set { it.copy(clipScheme = v) } }
                MaskSlider(maskSlider(SLIDER_CLIP_LOWER, AppText.t("lower threshold"), -30.0, 0.0, -12.69, 1.0, 2, " EV"), p.clipLower, true, live = false) { v ->
                    set { it.copy(clipLower = v.coerceIn(-30.0, 0.0)) }
                }
                MaskSlider(maskSlider(SLIDER_CLIP_UPPER, AppText.t("upper threshold"), 0.0, 100.0, 99.99, 1.0, 2, " %"), p.clipUpper, true, live = false) { v ->
                    set { it.copy(clipUpper = v.coerceIn(0.0, 100.0)) }
                }
            }
        }
        DtSection(AppText.t("guides")) {
            DtSwitchRow(AppText.t("show guides"), p.guidesOn, { set { it.copy(guidesOn = !it.guidesOn) } })
            if (p.guidesOn) DtSectionBody {
                ViewChips(AppText.t("type"), GuideType.entries, p.guide, { it.label }) { v -> set { it.copy(guide = v) } }
                if (p.guide == GuideType.GRID) {
                    MaskSlider(maskSlider(SLIDER_GRID_H, AppText.t("horizontal lines"), 0.0, 12.0, 3.0, 1.0, 0, ""), p.gridH.toDouble(), true, live = true) { v ->
                        set { it.copy(gridH = v.roundToInt().coerceIn(0, ViewAidsPrefs.GRID_MAX)) }
                    }
                    MaskSlider(maskSlider(SLIDER_GRID_V, AppText.t("vertical lines"), 0.0, 12.0, 3.0, 1.0, 0, ""), p.gridV.toDouble(), true, live = true) { v ->
                        set { it.copy(gridV = v.roundToInt().coerceIn(0, ViewAidsPrefs.GRID_MAX)) }
                    }
                    MaskSlider(maskSlider(SLIDER_GRID_SUB, AppText.t("subdivisions"), 0.0, 10.0, 3.0, 1.0, 0, ""), p.gridSub.toDouble(), true, live = true) { v ->
                        set { it.copy(gridSub = v.roundToInt().coerceIn(0, ViewAidsPrefs.SUBDIV_MAX)) }
                    }
                }
                if (p.guide.flips) ViewChips(AppText.t("flip"), GuideFlip.entries, p.flip, { it.label }) { v -> set { it.copy(flip = v) } }
                ViewChips(AppText.t("overlay color"), OverlayColor.entries, p.overlayColor, { it.label }) { v -> set { it.copy(overlayColor = v) } }
                MaskSlider(maskSlider(SLIDER_CONTRAST, AppText.t("contrast"), 0.0, 1.0, 0.5, 100.0, 0, " %"), p.contrast, true, live = true) { v ->
                    set { it.copy(contrast = v.coerceIn(0.0, 1.0)) }
                }
            }
        }
        DtSection(AppText.t("scopes"), footer = AppText.t("a tap on the scope shows the next one; drag it to move it")) {
            DtSwitchRow(AppText.t("show scope on the photo"), p.scopeOn, { set { it.copy(scopeOn = !it.scopeOn) } })
            if (p.scopeOn) DtSectionBody {
                ViewChips(AppText.t("scope"), ScopeMode.entries, p.scopeMode, { it.label }) { v -> set { it.copy(scopeMode = v) } }
                when (p.scopeMode) {
                    ScopeMode.HISTOGRAM -> ViewChips(AppText.t("scale"), listOf(false, true), p.scopeLog, { if (it) "logarithmic" else "linear" }) { v -> set { it.copy(scopeLog = v) } }
                    ScopeMode.WAVEFORM -> ViewChips(AppText.t("orientation"), listOf(false, true), p.waveVertical, { if (it) "vertical" else "horizontal" }) { v -> set { it.copy(waveVertical = v) } }
                    ScopeMode.PARADE -> {}
                    ScopeMode.VECTORSCOPE -> {
                        ViewChips(AppText.t("color space"), VectorType.entries, p.vectorType, { it.label }) { v -> set { it.copy(vectorType = v) } }
                        ViewChips(AppText.t("scale"), listOf(false, true), p.vectorLog, { if (it) "logarithmic" else "linear" }) { v -> set { it.copy(vectorLog = v) } }
                        if (p.vectorType == VectorType.RYB) {
                            ViewChips(AppText.t("color harmony"), Harmony.entries, p.harmony, { it.label }) { v -> set { it.copy(harmony = v) } }
                            if (p.harmony != Harmony.NONE) {
                                ViewChips(AppText.t("width"), HarmonyWidth.entries, p.harmonyWidth, { it.label }) { v -> set { it.copy(harmonyWidth = v) } }
                                MaskSlider(maskSlider(SLIDER_HARMONY_ROTATION, AppText.t("rotation"), 0.0, 359.0, 0.0, 1.0, 0, "°"), p.harmonyRotation.toDouble(), true, live = true) { v ->
                                    set { it.copy(harmonyRotation = v.roundToInt().coerceIn(0, 359)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        DtSection(AppText.t("focus peaking")) {
            DtSwitchRow(AppText.t("show focus peaking"), p.focusPeaking, { set { it.copy(focusPeaking = !it.focusPeaking) } },
                sub = AppText.t("outlines the sharp edges of the photo"))
        }
        DtSection(AppText.t("color assessment"), footer = AppText.t("soft proofing and gamut check are not available yet")) {
            DtSwitchRow(AppText.t("color assessment"), p.assessment, { set { it.copy(assessment = !it.assessment) } },
                sub = AppText.t("the photo on mid grey inside a white frame (ISO 12646)"))
        }
        DtSection(AppText.t("zoom")) {
            DtSectionBody {
                FlowRow(Modifier.padding(horizontal = DtTheme.space.s3), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
                    verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
                    ZoomPreset.entries.forEach { z ->
                        DtChoice(AppText.t(z.label), ChoiceState.OFF, { controller.zoomTo(z); close() })
                    }
                }
            }
        }
    }
}

/** A labelled row of choice chips (the desktop combobox's entries); wraps on a narrow phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ViewChips(label: String, items: List<T>, chosen: T, name: (T) -> String, onPick: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.s3), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        DtText(label, DtTheme.type.small, DtTheme.colors.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            items.forEach { v -> DtChoice(AppText.t(name(v)), if (v == chosen) ChoiceState.ON else ChoiceState.OFF, { onPick(v) }) }
        }
    }
}

// ------------------------------------------------------------------ the global colour picker

/**
 * The "colour picker…" sheet: desktop's global colour picker (libs/colorpicker.c). "pick on the photo" closes the
 * sheet so that a tap (a point) or a drag (an area) samples the photo; the values follow the mode and statistic; samples
 * are kept for this session and can be shown on the photo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoxScope.ColorPickerSheet(controller: DarkroomController, close: () -> Unit, maxW: Dp?) {
    val p by controller.viewAids.prefs.collectAsState()
    val gp by controller.viewAids.picker.collectAsState()
    val clean by controller.cleanPreview.collectAsState()
    val c = DtTheme.colors
    Sheet(AppText.t("color picker"), close, maxW) {
        DtSection(null, footer = AppText.t("on the photo: a tap picks a point, a drag picks an area")) {
            DtSwitchRow(AppText.t("pick on the photo"), gp.armed, {
                val arm = !gp.armed
                controller.updateGlobalPicker { it.copy(armed = arm) }
                if (arm) close()
            })
            val live = gp.live
            val stats = rememberSample(clean, live)
            DtSettingRow(
                AppText.t("picked color"),
                value = when {
                    live == null -> AppText.t("nothing picked yet")
                    stats == null -> "…"
                    else -> sampleText(stats, p.pickerMode, p.pickerStat).ifEmpty { "—" }
                },
                trailing = { stats?.let { Swatch(it.of(p.pickerStat)) } },
            )
            DtSectionBody {
                ViewChips(AppText.t("color mode"), PickerMode.entries, p.pickerMode, { it.label }) { v -> controller.updateViewAids { it.copy(pickerMode = v) } }
                ViewChips(AppText.t("statistic"), PickerStat.entries, p.pickerStat, { it.label }) { v -> controller.updateViewAids { it.copy(pickerStat = v) } }
                Row(Modifier.padding(horizontal = DtTheme.space.s3)) {
                    DtTextButton(AppText.t("add sample"), {
                        controller.updateGlobalPicker { g -> g.live?.let { g.copy(samples = g.samples + it) } ?: g }
                    }, enabled = live != null)
                }
            }
        }
        DtSection(AppText.t("live samples")) {
            DtSwitchRow(AppText.t("display samples on image"), p.showSamples, { controller.updateViewAids { it.copy(showSamples = !it.showSamples) } })
            if (gp.samples.isEmpty()) DtSettingRow(AppText.t("no samples"), sub = AppText.t("pick on the photo, then add the sample"))
            gp.samples.forEachIndexed { i, sel ->
                val st = rememberSample(clean, sel)
                Row(
                    Modifier.fillMaxWidth().background(c.panel).heightIn(min = DtTheme.sizes.touch).padding(horizontal = DtTheme.space.s3),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
                ) {
                    st?.let { Swatch(it.of(p.pickerStat)) }
                    DtText(st?.let { sampleText(it, p.pickerMode, p.pickerStat) } ?: "…", DtTheme.type.label, c.textStrong, Modifier.weight(1f))
                    DtIconButton(DtIcon.Trash, AppText.t("remove sample"), c.text, {
                        controller.updateGlobalPicker { g -> g.copy(samples = g.samples.filterIndexed { k, _ -> k != i }) }
                    })
                }
            }
        }
    }
}

/** A sample's values in the chosen mode and statistic ("" for mode none). */
fun sampleText(s: SampleStats, mode: PickerMode, stat: PickerStat): String = ViewColor.text(mode, s.of(stat))

/** A sample's statistics, worked out away from the main thread (an area may cover a million preview pixels). */
@Composable
fun rememberSample(img: RenderedImage?, sel: PickSelection?): SampleStats? {
    val v by produceState<SampleStats?>(null, img, sel) {
        value = if (img == null || sel == null) null else withContext(Dispatchers.Default) { Scopes.sample(img.rgba, img.width, img.height, sel) }
    }
    return v
}

/** The sample's colour in a small square (a token's colour with the sample's channels). */
@Composable
fun Swatch(rgb: DoubleArray, modifier: Modifier = Modifier) {
    val col = DtTheme.colors.assessmentWhite.copy(
        red = rgb[0].toFloat().coerceIn(0f, 1f), green = rgb[1].toFloat().coerceIn(0f, 1f), blue = rgb[2].toFloat().coerceIn(0f, 1f),
    )
    Box(modifier.size(DtTheme.sizes.sampleSwatch).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(col))
}

/**
 * On the photo while the global picker is armed: the picked values (or how to pick), a tap opens the sheet; the close
 * button disarms it.
 */
@Composable
fun BoxScope.GlobalPickerBar(controller: DarkroomController, modifier: Modifier = Modifier) {
    val p by controller.viewAids.prefs.collectAsState()
    val gp by controller.viewAids.picker.collectAsState()
    if (!gp.armed) return
    val clean by controller.cleanPreview.collectAsState()
    val stats = rememberSample(clean, gp.live)
    val c = DtTheme.colors
    Row(
        modifier.align(Alignment.TopCenter).padding(DtTheme.space.s2).clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
            .background(c.scopeBg).clickable { controller.setOverlay(Overlay.ColorPicker) }
            .padding(start = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        stats?.let { Swatch(it.of(p.pickerStat)) }
        DtText(
            if (gp.live == null) AppText.t("tap or drag on the photo to pick")
            else stats?.let { sampleText(it, p.pickerMode, p.pickerStat) } ?: "…",
            DtTheme.type.label, c.textStrong,
        )
        DtIconButton(DtIcon.Close, AppText.t("stop picking"), c.text, { controller.updateGlobalPicker { it.copy(armed = false) } })
    }
}

// ------------------------------------------------------------------ guides and colour assessment over the photo

/** The guide overlay's colour (desktop's overlay colour at full strength), its line width and dash, from the tokens. */
class GuideOverlayLook(val base: Color, val line: Dp, val dash: Dp)

@Composable
fun guideOverlayLook(c: OverlayColor): GuideOverlayLook {
    val t = DtTheme.colors
    val base = when (c) {
        OverlayColor.GRAY -> t.overlayGray
        OverlayColor.RED -> t.overlayRed
        OverlayColor.GREEN -> t.overlayGreen
        OverlayColor.YELLOW -> t.overlayYellow
        OverlayColor.CYAN -> t.overlayCyan
        OverlayColor.MAGENTA -> t.overlayMagenta
    }
    return GuideOverlayLook(base, DtTheme.sizes.overlayLine, DtTheme.sizes.guideDash)
}

/** [base] at [amount] of its strength (dt_draw_set_color_overlay: each channel times the amount). */
private fun scaled(base: Color, amount: Double): Color =
    base.copy(red = (base.red * amount).toFloat(), green = (base.green * amount).toFloat(), blue = (base.blue * amount).toFloat())

/**
 * Desktop's guides over the picture at [left], [top], [w] x [h] (gui/guides.c): each line dark and solid at 0.8 alpha,
 * then bright and dashed at full alpha; the grid's main lines at 0.5 and subdivisions at 0.3, alternately dashed.
 */
fun DrawScope.drawGuides(p: ViewAidsPrefs, left: Float, top: Float, w: Float, h: Float, look: GuideOverlayLook) {
    val lw = look.line.toPx()
    val dash = look.dash.toPx()
    val dark = scaled(look.base, Guides.overlayAmount(false, p.contrast))
    val bright = scaled(look.base, Guides.overlayAmount(true, p.contrast))
    val r = left + w
    val b = top + h
    for (s in Guides.strokes(p, left, top, w, h)) {
        val pts: List<Pair<Float, Float>> = when (s) {
            is GuideStroke.Line -> Guides.clip(s, left, top, r, b)?.let { listOf(it.x0 to it.y0, it.x1 to it.y1) } ?: continue
            is GuideStroke.Arc -> Guides.points(s)
        }
        when (s.weight) {
            0 -> { polyline(pts, lw, dark, 0.8f, null); polyline(pts, lw, bright, 1f, dash) }
            1 -> { polyline(pts, lw, dark, 0.5f, null); polyline(pts, lw, bright, 0.5f, dash) }
            else -> polyline(pts, lw, bright, 0.3f, dash)
        }
    }
}

/** A polyline of [segment]s; [dash]: dashes and gaps of that length along the whole line, else solid. */
private fun DrawScope.polyline(pts: List<Pair<Float, Float>>, width: Float, color: Color, alpha: Float, dash: Float?) {
    var along = 0f
    for (i in 1 until pts.size) {
        val (x0, y0) = pts[i - 1]
        val (x1, y1) = pts[i]
        val len = kotlin.math.hypot(x1 - x0, y1 - y0)
        if (len <= 0f) continue
        if (dash == null || dash <= 0f) { segment(x0, y0, x1, y1, width, color, alpha); continue }
        var t = 0f
        while (t < len) {
            val phase = (along + t) % (2 * dash)
            val step = minOf(len - t, if (phase < dash) dash - phase else 2 * dash - phase)
            if (phase < dash) {
                val a = t / len; val e = (t + step) / len
                segment(x0 + (x1 - x0) * a, y0 + (y1 - y0) * a, x0 + (x1 - x0) * e, y0 + (y1 - y0) * e, width, color, alpha)
            }
            t += step
        }
        along += len
    }
}

/** Colour assessment's white frame around the picture (ISO 12646; the grey surround is the photo area's background). */
fun DrawScope.drawAssessmentFrame(left: Float, top: Float, w: Float, h: Float, frame: Float, white: Color) {
    drawRect(white, Offset(left - frame / 2, top - frame / 2), Size(w + frame, h + frame), style = Stroke(frame))
}

// ------------------------------------------------------------------ the scope box on the photo

/**
 * The scope in a small box over the photo, computed from the clean preview (without the engine's indicators) away from
 * the main thread, and only while it is shown. A tap shows the next scope (desktop's cycle), a drag moves the box; its
 * place is kept as fractions of the room.
 */
@Composable
fun BoxScope.ScopeOverlay(controller: DarkroomController) {
    val p by controller.viewAids.prefs.collectAsState()
    if (!p.scopeOn) return
    val img by controller.cleanPreview.collectAsState()
    val c = DtTheme.colors
    val vector = p.scopeMode == ScopeMode.VECTORSCOPE
    val boxW = if (vector) DtTheme.sizes.scopeVector else DtTheme.sizes.scopeWidth
    val boxH = if (vector) DtTheme.sizes.scopeVector else DtTheme.sizes.scopeHeight
    val density = LocalDensity.current
    val histW = with(density) { boxW.roundToPx() }
    val histH = with(density) { boxH.roundToPx() }
    val pal = Scopes.Palette(c.scopeBg.copy(alpha = 1f).toArgb(), c.scopeRed.toArgb(), c.scopeGreen.toArgb(), c.scopeBlue.toArgb())
    val key = listOf(p.scopeMode, p.scopeLog, p.waveVertical, p.vectorType, p.vectorLog)
    val bitmap by produceState<ImageBitmap?>(null, img, key, histW, histH) {
        val src = img
        value = if (src == null) null else withContext(Dispatchers.Default) {
            Scopes.image(p, src.rgba, src.width, src.height, histW, histH, pal)?.let { si ->
                Bitmap.createBitmap(si.argb, si.w, si.h, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
        }
    }
    val prefs by rememberUpdatedState(p)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val roomW = with(density) { (maxWidth - boxW).toPx() }.coerceAtLeast(0f)
        val roomH = with(density) { (maxHeight - boxH).toPx() }.coerceAtLeast(0f)
        var drag by remember { mutableStateOf<Offset?>(null) }
        val at = drag ?: Offset((p.scopeX * roomW).toFloat(), (p.scopeY * roomH).toFloat())
        val line = c.textMuted
        val lineW = DtTheme.sizes.overlayLine
        Box(
            Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }.size(boxW, boxH)
                .clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.scopeBg)
                .semantics { contentDescription = "scope"; stateDescription = prefs.scopeMode.label }
                .pointerInput(roomW, roomH) {
                    detectTapGestures { controller.updateViewAids { it.copy(scopeMode = it.scopeMode.next()) } }
                }
                .pointerInput(roomW, roomH) {
                    detectDragGestures(
                        onDragStart = { drag = Offset((prefs.scopeX * roomW).toFloat(), (prefs.scopeY * roomH).toFloat()) },
                        onDragEnd = {
                            val d = drag
                            if (d != null) controller.updateViewAids {
                                it.copy(scopeX = if (roomW > 0f) (d.x / roomW).toDouble().coerceIn(0.0, 1.0) else 0.0,
                                    scopeY = if (roomH > 0f) (d.y / roomH).toDouble().coerceIn(0.0, 1.0) else 0.0)
                            }
                            drag = null
                        },
                        onDragCancel = { drag = null },
                    ) { ch, amount ->
                        ch.consume()
                        val d = drag ?: return@detectDragGestures
                        drag = Offset((d.x + amount.x).coerceIn(0f, roomW), (d.y + amount.y).coerceIn(0f, roomH))
                    }
                },
        ) {
            bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
            Canvas(Modifier.fillMaxSize()) { drawScopeGraticule(prefs, line, lineW.toPx()) }
        }
    }
}

/**
 * The scope's guide lines (desktop draws them under the scope): histogram and waveform quarters, the vectorscope's
 * rings and axes, and the colour harmony's sectors over the RYB vectorscope.
 */
fun DrawScope.drawScopeGraticule(p: ViewAidsPrefs, line: Color, w: Float) {
    val W = size.width
    val H = size.height
    when (p.scopeMode) {
        ScopeMode.HISTOGRAM -> for (k in 1..3) segment(W * k / 4, 0f, W * k / 4, H, w, line, GRATICULE_ALPHA)
        ScopeMode.WAVEFORM, ScopeMode.PARADE -> {
            // 0 %, 50 % and 100 % (1.0 sits at 8/9 of the height, as desktop's waveform)
            for (v in listOf(0.0, 0.5, 1.0)) {
                val f = (8.0 / 9.0 * v).toFloat()
                if (p.scopeMode == ScopeMode.WAVEFORM && p.waveVertical) segment(W * f, 0f, W * f, H, w, line, GRATICULE_ALPHA)
                else segment(0f, H * (1 - f), W, H * (1 - f), w, line, GRATICULE_ALPHA)
            }
            if (p.scopeMode == ScopeMode.PARADE) for (k in 1..2) segment(W * k / 3, 0f, W * k / 3, H, w, line, GRATICULE_ALPHA)
        }
        ScopeMode.VECTORSCOPE -> {
            val cx = W / 2; val cy = H / 2; val r = minOf(W, H) / 2
            for (q in listOf(0.25, 0.5, 0.75, 1.0)) {
                val rr = r * (if (p.vectorLog) Scopes.radiusLog(q) else q).toFloat()
                ring(cx, cy, rr, w, line, GRATICULE_ALPHA)
            }
            segment(cx - r, cy, cx + r, cy, w, line, GRATICULE_ALPHA)
            segment(cx, cy - r, cx, cy + r, w, line, GRATICULE_ALPHA)
            if (p.vectorType == VectorType.RYB && p.harmony != Harmony.NONE) {
                for ((i, sec) in p.harmony.sectors(p.harmonyRotation.toDouble(), p.harmonyWidth.halfTurns).withIndex()) {
                    val len = r * p.harmony.lengths[i].toFloat()
                    val a0 = 2 * Math.PI * sec.first
                    val a1 = 2 * Math.PI * sec.second
                    val pts = (0..HARMONY_PIECES).map { k ->
                        val a = a0 + (a1 - a0) * k / HARMONY_PIECES
                        (cx + len * Math.cos(a).toFloat()) to (cy + len * Math.sin(a).toFloat())
                    }
                    val all = listOf(cx to cy) + pts + listOf(cx to cy)
                    for (k in 1 until all.size) segment(all[k - 1].first, all[k - 1].second, all[k].first, all[k].second, w * 2, line, 1f)
                }
            }
        }
    }
}

private fun DrawScope.ring(cx: Float, cy: Float, r: Float, w: Float, col: Color, alpha: Float) {
    var px = cx + r; var py = cy
    for (k in 1..RING_PIECES) {
        val a = 2 * Math.PI * k / RING_PIECES
        val x = cx + r * Math.cos(a).toFloat(); val y = cy + r * Math.sin(a).toFloat()
        segment(px, py, x, y, w, col, alpha)
        px = x; py = y
    }
}

private const val GRATICULE_ALPHA = 0.5f
private const val RING_PIECES = 48
private const val HARMONY_PIECES = 12

// MaskSlider ids of the view sheet (unique among the sliders of one composition)
private const val SLIDER_RAW_THRESHOLD = 601
private const val SLIDER_CLIP_LOWER = 602
private const val SLIDER_CLIP_UPPER = 603
private const val SLIDER_GRID_H = 604
private const val SLIDER_GRID_V = 605
private const val SLIDER_GRID_SUB = 606
private const val SLIDER_CONTRAST = 607
private const val SLIDER_HARMONY_ROTATION = 608
