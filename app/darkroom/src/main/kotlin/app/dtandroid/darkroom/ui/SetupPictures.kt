// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import app.dtandroid.darkroom.CueKind
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.InterfacePreview
import app.dtandroid.darkroom.L1Prefs
import app.dtandroid.darkroom.SwipeDir
import app.dtandroid.darkroom.TourAnchor
import app.dtandroid.darkroom.TourCue
import app.dtandroid.engine.api.PixelWorkflow
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.folderTree
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme
import kotlin.math.atan2
import kotlin.math.roundToInt

/*
 * Brief P13b-2: the setup's pictures. Owner, 13 Dec 2026: "every picture must be the real app drawn small, never abstract
 * blocks". A [Miniature] lays the real screen ([LighttableScreen] with the sample series, [DarkroomScreen] on the
 * stand-in engine) out on a phone of `size.miniPhoneWidth` x `size.miniPhoneHeight` and draws it scaled into a phone
 * outline, in the theme in use, with touch taken away from it. On top, a [FingerMark] taps, holds, swipes or drags, and
 * the screen answers (a tile is selected, a panel slides in, a sheet rises). The finger finds the real elements by the
 * same marks the guided tour uses (`Modifier.tourAnchor`), recorded inside the miniature only.
 */

/**
 * Brief P13b-2: whether the setup's pictures and the tours' cues move. The host turns it off when the system's animator
 * duration scale is 0 ("remove animations"); then every picture shows its result frame, with the finger at rest and an
 * arrow for the direction. The screenshot tests turn it off too, so their pictures do not depend on time.
 */
val LocalTutorialMotion = compositionLocalOf { true }

/** The system's "remove animations": false when the animator duration scale is 0. */
@Composable
fun rememberSystemMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) > 0f
    }
}

/**
 * Brief P13b-2: the module layout choices a darkroom shows, in place of its own store's (a picture of each choice of the
 * setup's layout step, on one stand-in darkroom). Null everywhere else: the darkroom shows its store's choices.
 */
val LocalL1PrefsShown = staticCompositionLocalOf<L1Prefs?> { null }

/** The module layout choices the darkroom shows: [LocalL1PrefsShown] in a setup picture, else the store's. */
@Composable
fun DarkroomController.l1Shown(): L1Prefs {
    val stored by l1.prefs.collectAsState()
    return LocalL1PrefsShown.current ?: stored
}

// ------------------------------------------------------------------ time

/** one loop of a picture: the gesture and the answer, then a rest before it starts again */
private const val LOOP_MS = 3200
private const val MOVE_MS = 2400

/**
 * The progress of a picture's loop, 0 (before the finger comes down) to 1 (the result). [fixed] (tests) holds it at one
 * value; with motion off, or while the picture is off screen, it stays at 1, the result frame.
 */
@Composable
internal fun pictureProgress(fixed: Float?, visible: Boolean): State<Float> {
    if (fixed != null) return rememberUpdatedState(fixed)
    if (!LocalTutorialMotion.current || !visible) return rememberUpdatedState(1f)
    val t = rememberInfiniteTransition(label = "setup picture")
    return t.animateFloat(0f, 1f, loopSpec, label = "loop")
}

private val loopSpec: InfiniteRepeatableSpec<Float> = infiniteRepeatable(keyframes<Float> { durationMillis = LOOP_MS; 0f at 0; 1f at MOVE_MS }, RepeatMode.Restart)

// ------------------------------------------------------------------ the finger

/** Where the finger is at a moment of its loop and how it looks: [press] 0 up to 1 down, [ring] a hold's growing ring. */
internal data class FingerFrame(val at: Offset, val press: Float, val alpha: Float, val ring: Float)

private fun ramp(p: Float, from: Float, to: Float) = ((p - from) / (to - from)).coerceIn(0f, 1f)

/**
 * The finger of [kind] at progress [p] (0..1) on a path from [from] to [to] (the same point for a tap or a hold). Pure,
 * so the start and the result frame are checked without a screen: at 1 the finger rests at [to], lifted.
 */
internal fun fingerFrame(kind: CueKind, p: Float, from: Offset, to: Offset): FingerFrame {
    val appear = ramp(p, 0f, 0.1f)
    fun pressBetween(a: Float, b: Float) = if (p in a..b) 1f else 0f
    return when (kind) {
        CueKind.TAP -> FingerFrame(to, pressBetween(0.2f, 0.32f), appear, 0f)
        CueKind.DOUBLE_TAP -> FingerFrame(to, maxOf(pressBetween(0.18f, 0.26f), pressBetween(0.34f, 0.42f)), appear, 0f)
        CueKind.TWO_TAP -> FingerFrame(to, pressBetween(0.2f, 0.34f), appear, 0f)
        CueKind.HOLD -> FingerFrame(to, pressBetween(0.15f, 0.62f), appear, ramp(p, 0.15f, 0.5f) * (if (p <= 0.62f) 1f else 0f))
        CueKind.HOLD_DRAG -> {
            val t = ramp(p, 0.42f, 0.82f)
            FingerFrame(lerp(from, to, t), pressBetween(0.15f, 0.84f), appear, ramp(p, 0.15f, 0.4f) * (if (p <= 0.84f) 1f else 0f))
        }
        CueKind.SWIPE, CueKind.DRAG, CueKind.TWO_SWIPE -> {
            val t = ramp(p, 0.22f, 0.66f)
            FingerFrame(lerp(from, to, t), pressBetween(0.18f, 0.68f), appear, 0f)
        }
    }
}

private fun lerp(a: Offset, b: Offset, t: Float) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/** a direction as a unit step: x to the right, y down */
internal fun SwipeDir.step(): Offset = when (this) {
    SwipeDir.LEFT -> Offset(-1f, 0f); SwipeDir.RIGHT -> Offset(1f, 0f); SwipeDir.UP -> Offset(0f, -1f); SwipeDir.DOWN -> Offset(0f, 1f)
    SwipeDir.NONE -> Offset.Zero
}

private fun SwipeDir.degrees(): Float = when (this) { SwipeDir.DOWN -> 90f; SwipeDir.LEFT -> 180f; SwipeDir.UP -> 270f; else -> 0f }

/**
 * The path a cue's finger takes over an element at [target] in an [area] (both in the same pixels): from where to where.
 * A tap or a hold rests beside the element's centre (below it, so the mark never hides what it points at); a swipe or
 * a drag runs [distance] along its direction, beside the centre. Edge swipes start at the screen's edge ([inset] in),
 * swipes across a bar at the bar ([bottomBar] for the bottom one), two-finger swipes over the middle of [area].
 */
internal fun cuePath(cue: TourCue, target: Rect, area: Size, finger: Float, distance: Float, inset: Float, bottomBar: Float,
                      onTarget: Boolean = false): Pair<Offset, Offset> {
    val step = cue.dir.step()
    // two fingers sit side by side across the move: further away, so neither hides the element
    val beside = finger * (if (cue.kind.fingers == 2) BESIDE_TWO else BESIDE)
    val g = cue.gesture
    val centre = when {
        g == app.dtandroid.darkroom.NavGesture.EDGE_LEFT -> Offset(inset + distance / 2f, area.height / 2f)
        g == app.dtandroid.darkroom.NavGesture.EDGE_RIGHT -> Offset(area.width - inset - distance / 2f, area.height / 2f)
        g == app.dtandroid.darkroom.NavGesture.BOTTOM_LEFT || g == app.dtandroid.darkroom.NavGesture.BOTTOM_RIGHT ->
            Offset(area.width / 2f, area.height - bottomBar / 2f)
        // two fingers anywhere: over the middle of the screen
        cue.kind == CueKind.TWO_SWIPE || cue.kind == CueKind.TWO_TAP -> Offset(area.width / 2f, area.height / 2f)
        else -> target.center
    }
    if (!cue.kind.moves) {
        // P13c (owner's screenshots): on the real screen a tap rests on its element's lower right corner, so the ring
        // overlaps the element (never the neighbouring button below it) and still leaves its centre in sight; in a small
        // picture it rests below the element
        val rest = if (onTarget && cue.gesture == null && cue.kind.fingers == 1)
            Offset((target.center.x + finger * ON_TARGET).coerceAtMost(area.width - finger / 2f), (target.center.y + finger * ON_TARGET).coerceAtMost(area.height - finger / 2f))
            else Offset(centre.x, centre.y + beside)
        return rest to rest
    }
    // beside the line through the centre: below a horizontal move, to the right of a vertical one
    val side = if (step.y == 0f) Offset(0f, beside) else Offset(beside, 0f)
    val half = Offset(step.x * distance / 2f, step.y * distance / 2f)
    val from = if (cue.kind == CueKind.HOLD_DRAG) centre + side else centre - half + side
    val to = if (cue.kind == CueKind.HOLD_DRAG) centre + half * 2f + side else centre + half + side
    return from to to
}

/**
 * A tour's finger kept clear of its card. A move that would end under [card] (the finger hidden behind the text) is
 * drawn the other way along its line (a split line or a module is dragged up as well as down; the sentence says both).
 * A tap that would rest under the card rests beside the element ([target], in [area]) instead, right of it or, when
 * there is no room, left of it. Anything outside the card is left as it is.
 */
internal fun clearOfCard(path: Pair<Offset, Offset>, card: Rect?, target: Rect? = null, area: Size = Size.Zero, finger: Float = 0f,
                         onTarget: Boolean = false): Pair<Offset, Offset> {
    val (from, to) = path
    if (card == null || !card.contains(to)) return path
    if (from != to) return from to (from - (to - from))
    if (target == null) return path
    // P13d: a tap resting on its element's lower corner (cuePath's onTarget) moves up onto the element's own row, then to
    // its upper corner, before it goes beside it (where it sat on the next button: the layouts' ▾ beside the search field;
    // the upper corner of a thin field is already the row above it)
    if (onTarget) {
        for (y in listOf(target.center.y, (target.center.y - finger * ON_TARGET).coerceAtLeast(finger / 2f))) {
            val up = Offset(to.x, y)
            if (!card.contains(up)) return up to up
        }
    }
    val right = target.right + finger * BESIDE
    val x = if (right + finger / 2f <= area.width) right else target.left - finger * BESIDE
    val rest = Offset(x, target.center.y)
    return if (card.contains(rest)) path else rest to rest
}

/** how far beside an element's centre the finger rests, in finger sizes */
private const val BESIDE = 0.8f
/** how far right and down of an element's centre a tour's tap rests, in finger sizes (more than half: the centre stays in sight) */
private const val ON_TARGET = 0.6f
private const val BESIDE_TWO = 1.5f

/**
 * The finger mark over a picture or a screen: a ring (two for two fingers) that comes down, holds, moves and lifts as
 * [progress] says, and once it rests an arrow for the direction it moved. [path] gives the from and to points in the
 * pixels of the box this is placed in (null: the element is not laid out yet, nothing is drawn).
 */
@Composable
internal fun BoxScope.FingerMark(cue: TourCue, path: () -> Pair<Offset, Offset>?, progress: State<Float>, size: Dp, description: String? = null) {
    val c = DtTheme.colors
    val px = with(LocalDensity.current) { size.toPx() }
    val rim = DtTheme.sizes.selectRim
    val two = cue.kind.fingers == 2
    val step = cue.dir.step()
    for (n in 0 until cue.kind.fingers) {
        // the second finger beside the first, across the direction of the move
        val spread = if (!two) Offset.Zero else if (step.y == 0f) Offset(0f, px * (n - 0.5f) * 1.2f) else Offset(px * (n - 0.5f) * 1.2f, 0f)
        Box(
            Modifier.offset {
                val (from, to) = path() ?: return@offset IntOffset(-10_000, -10_000)
                val f = fingerFrame(cue.kind, progress.value, from, to)
                IntOffset((f.at.x + spread.x - px / 2f).roundToInt(), (f.at.y + spread.y - px / 2f).roundToInt())
            }.size(size).graphicsLayer {
                val f = fingerFrame(cue.kind, progress.value, Offset.Zero, Offset.Zero)
                alpha = f.alpha
                val s = 1f - PRESS_SHRINK * f.press
                scaleX = s; scaleY = s
            }.clip(CircleShape).background(c.accent.copy(alpha = FINGER_FILL)).border(rim, c.accent, CircleShape)
                .then(if (description != null && n == 0) Modifier.clearAndSetSemantics { contentDescription = description } else Modifier),
        )
    }
    // a hold: a ring that grows around the finger while it stays down
    if (cue.kind == CueKind.HOLD || cue.kind == CueKind.HOLD_DRAG) Box(
        Modifier.offset {
            val (from, to) = path() ?: return@offset IntOffset(-10_000, -10_000)
            val f = fingerFrame(cue.kind, progress.value, from, to)
            IntOffset((f.at.x - px / 2f).roundToInt(), (f.at.y - px / 2f).roundToInt())
        }.size(size).graphicsLayer {
            val f = fingerFrame(cue.kind, progress.value, Offset.Zero, Offset.Zero)
            alpha = f.ring
            val s = 1f + HOLD_RING * f.ring
            scaleX = s; scaleY = s
        }.border(rim, c.accent, CircleShape),
    )
    // the direction, shown once the finger rests (and always in the result frame); taken from the path, which a tour
    // may turn the other way to keep it clear of its card
    if (cue.kind.moves) DtIconImage(DtIcon.ArrowRight, null, c.accent, size,
        Modifier.offset {
            val (from, to) = path() ?: return@offset IntOffset(-10_000, -10_000)
            val d = pathStep(from, to) ?: step
            // behind the resting finger, on its path
            val back = Offset(to.x - d.x * px * 1.1f, to.y - d.y * px * 1.1f)
            val mid = if ((back - from).getDistance() < px) to else back
            IntOffset((mid.x - px / 2f).roundToInt(), (mid.y - px / 2f).roundToInt())
        }.graphicsLayer {
            alpha = ramp(progress.value, 0.66f, 0.8f)
            val p = path()
            val d = p?.let { pathStep(it.first, it.second) }
            rotationZ = if (d == null) cue.dir.degrees() else Math.toDegrees(atan2(d.y.toDouble(), d.x.toDouble())).toFloat()
        })
}

/** the unit step from [from] to [to], or null when they are the same point */
internal fun pathStep(from: Offset, to: Offset): Offset? {
    val v = to - from
    val l = v.getDistance()
    return if (l < 0.5f) null else Offset(v.x / l, v.y / l)
}

private const val PRESS_SHRINK = 0.2f
private const val HOLD_RING = 0.7f
private const val FINGER_FILL = 0.35f

// ------------------------------------------------------------------ the miniature

/** Where the marked elements of a miniature are, in the pixels of the miniature's own box. */
class MiniAnchors internal constructor(private val anchors: TourAnchors, private val origin: () -> Offset) {
    /** the element [id] (a [TourAnchor] id), or null while it is not laid out */
    fun bounds(id: String): Rect? = anchors.bounds[id]?.translate(-origin().x, -origin().y)
}

/**
 * The real app drawn small: [content] is laid out on a phone of `size.miniPhoneWidth` x `size.miniPhoneHeight` and drawn
 * [width] wide in a phone outline. Touch inside is taken away (a scroll of the page over it still scrolls), and its
 * texts and buttons are hidden from accessibility and tests: the picture is one element, [description].
 * [overlay] draws over it (the finger), with the marked elements' places; [highlight] draws the outline in the accent.
 */
@Composable
internal fun Miniature(width: Dp, description: String, modifier: Modifier = Modifier, highlight: () -> Boolean = { false },
                       heightShare: Float = 1f,
                       overlay: @Composable BoxScope.(MiniAnchors) -> Unit = {}, content: @Composable () -> Unit) {
    val c = DtTheme.colors
    val z = DtTheme.sizes
    val scale = width / z.miniPhoneWidth
    // the top [heightShare] of the phone's screen (a listing of a few lines needs no whole phone)
    val height = width * (z.miniPhoneHeight / z.miniPhoneWidth) * heightShare
    val outer = LocalDensity.current
    val shape = RoundedCornerShape(z.radiusSheet)
    val anchors = remember { TourAnchors() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    // one holder for the miniature's life: the overlay is not composed again for a new one
    val mini = remember(anchors) { MiniAnchors(anchors) { origin } }
    val rim = with(outer) { z.selectRim.toPx() }
    val radius = with(outer) { z.radiusSheet.toPx() }
    Box(
        modifier.size(width, height).clearAndSetSemantics { contentDescription = description }
            .drawWithContent {
                drawContent()
                // the phone's outline, in the accent while the picture shows its answer
                drawRoundRect(if (highlight()) c.accent else c.border, Offset(rim / 2f, rim / 2f), Size(size.width - rim, size.height - rim),
                    CornerRadius(radius, radius), style = Stroke(rim))
            },
    ) {
        Box(Modifier.fillMaxSize().padding(z.selectRim).clip(shape).background(c.bg).onGloballyPositioned { origin = it.positionInRoot() }) {
            CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, outer.fontScale), LocalTourAnchors provides anchors) {
                Box(Modifier.fillMaxSize()) { content() }
            }
        }
        // the picture takes no touch: its screen is a picture (the page under it still scrolls)
        Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
        Box(Modifier.matchParentSize().padding(z.selectRim)) { overlay(mini) }
    }
}

/** A picture with its caption under it (never cut: the picture never carries the meaning alone, and Italian names are long). */
@Composable
internal fun Captioned(width: Dp, caption: String, modifier: Modifier = Modifier, picture: @Composable () -> Unit) {
    Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
        picture()
        DtText(caption, DtTheme.type.small.copy(textAlign = TextAlign.Center), DtTheme.colors.textMuted, Modifier.fillMaxWidth(), maxLines = Int.MAX_VALUE)
    }
}

/** Whether a picture is on screen now (its loop runs only then). */
@Composable
internal fun Modifier.trackVisible(onChange: (Boolean) -> Unit): Modifier = onGloballyPositioned { lc ->
    val r = lc.boundsInWindow()
    onChange(r.width > 0f && r.height > 0f)
}

// ------------------------------------------------------------------ what the miniatures show

/**
 * The lighttable's photos in the setup's pictures: the interface preview's sample series (twelve photos of the stand-in
 * engine), in a folder "Holiday" as the photos step's example says.
 */
internal object SetupSamples {
    const val ROOT = "/storage/emulated/0/DCIM"
    const val FOLDER = "$ROOT/Holiday"
    private val RATINGS = listOf(0, 3, 1, 4, 2, 5)

    val rows: List<LibraryImage> = (0 until InterfacePreview.COUNT).map { i ->
        val name = InterfacePreview.fileName(i)
        LibraryImage(
            path = "$FOLDER/$name", xmpPath = "$FOLDER/$name.xmp", folder = FOLDER, fileName = name, format = "raf", size = 1, fileMtime = 1,
            dateTaken = "2026:06:01 18:%02d:00".format(i), camera = "Generic Camera", lens = "23 mm f/1.4",
            rating = RATINGS[i % RATINGS.size], colorLabels = if (i % 4 == 1) 1 else 0, edited = i % 3 == 0,
        )
    }

    /** the lighttable as a fresh library with the sample folder shows it */
    val ui: LighttableUi = LighttableUi(
        rows = rows, inCollection = rows.size,
        collection = Collection(CollectionRule(CollectionKind.FOLDER, FOLDER)),
        folders = folderTree(rows, listOf(ROOT)),
        info = rows[0], canDarkroom = true,
    )

    /** the sample photo's index in the series, by its file name */
    fun index(r: LibraryImage): Int = (0 until InterfacePreview.COUNT).firstOrNull { InterfacePreview.fileName(it) == r.fileName } ?: 0
}

/**
 * The thumbnails of the sample series as the stand-in darkroom rendered them (the same generated pictures the interface
 * preview shows); empty until it has (the tiles then show their ground).
 */
@Composable
internal fun rememberSampleThumbnails(controller: DarkroomController?): Map<Int, ImageBitmap> {
    if (controller == null) return emptyMap()
    val s by controller.state.collectAsState()
    return remember(s.thumbnails) { s.thumbnails.mapValues { (_, img) -> img.toImageBitmap() } }
}

/** The real lighttable with the sample series, as a miniature's content. */
@Composable
internal fun MiniLighttable(ui: LighttableUi, thumbs: Map<Int, ImageBitmap>, quickSheet: String? = null) {
    LighttableScreen(ui, LighttableActions(), quickSheet = quickSheet) { r, m ->
        val b = thumbs[SetupSamples.index(r)]
        if (b != null) Image(b, null, m, contentScale = ContentScale.Crop) else Box(m.background(DtTheme.colors.sliderTrack))
    }
}

/** The real darkroom on the stand-in engine with [l1]'s layout choices, as a miniature's content (null: not ready yet). */
@Composable
internal fun MiniDarkroom(controller: DarkroomController?, l1: L1Prefs) {
    if (controller == null) {
        Box(Modifier.fillMaxSize().background(DtTheme.colors.bg))
        return
    }
    CompositionLocalProvider(LocalL1PrefsShown provides l1) {
        DarkroomScreen(controller, onBack = {}, onDone = {}, layout = DarkroomLayout.PHONE)
    }
}

/** the miniature's finger: a fingertip on that phone, drawn as small as the phone is */
@Composable
internal fun fingerSize(width: Dp): Dp = DtTheme.sizes.touch * (width / DtTheme.sizes.miniPhoneWidth)

/**
 * A miniature with a finger on it: [cue] over the element [anchor] (null: over the whole screen), running its loop; the
 * screen answers through [content], which reads the progress (it should read it only through `derivedStateOf`, so the
 * screen is laid out again only when its answer changes).
 */
@Composable
internal fun GesturePicture(width: Dp, description: String, cue: TourCue, anchor: String?, fixed: Float? = null,
                            modifier: Modifier = Modifier, highlight: (Float) -> Boolean = { false },
                            content: @Composable (State<Float>) -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val progress = pictureProgress(fixed, visible)
    val finger = fingerSize(width)
    val z = DtTheme.sizes
    val density = LocalDensity.current
    val scale = width / z.miniPhoneWidth
    Miniature(width, description, modifier.trackVisible { visible = it }, highlight = { highlight(progress.value) }, overlay = { a ->
        var area by remember { mutableStateOf(Size.Zero) }
        Box(Modifier.matchParentSize().onGloballyPositioned { area = Size(it.size.width.toFloat(), it.size.height.toFloat()) })
        val px = with(density) { finger.toPx() }
        val distance = with(density) { (z.miniPhoneWidth * SWIPE_SHARE * scale).toPx() }
        val inset = with(density) { (z.edgeSwipeInset * scale).toPx() }
        val bar = with(density) { (z.bottomTabs * scale).toPx() }
        FingerMark(cue, {
            if (area == Size.Zero) null
            else {
                val target = if (anchor == null) Rect(Offset.Zero, area) else a.bounds(anchor)
                target?.let { cuePath(cue, it, area, px, distance, inset, bar) }
            }
        }, progress, finger)
    }) { content(progress) }
}

/** how far a swipe in a picture goes, as a share of the phone's width */
private const val SWIPE_SHARE = 0.4f

// ------------------------------------------------------------------ the tone mapper's sample photos

/**
 * Brief P13b-3: a real render of the sample photo with [workflow] (new photo, that workflow's defaults, nothing else), when
 * the app carries it (`drawable-nodpi/tone_sample_<key>.jpg`); null when it does not. Looked up by name, so this builds
 * whether or not the pictures are in the app yet; never an invented picture.
 */
@Composable
internal fun rememberToneSample(workflow: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(workflow, context) {
        val key = toneSampleKey(workflow) ?: return@remember null
        val id = context.resources.getIdentifier("tone_sample_$key", "drawable", context.packageName)
        if (id == 0) null else runCatching { BitmapFactory.decodeResource(context.resources, id)?.asImageBitmap() }.getOrNull()
    }
}

/** the file name part of a workflow's sample picture */
internal fun toneSampleKey(workflow: String): String? = when (workflow) {
    PixelWorkflow.SIGMOID -> "sigmoid"; PixelWorkflow.FILMIC -> "filmic"; PixelWorkflow.AGX -> "agx"
    PixelWorkflow.SPEKTRAFILM -> "spektrafilm"; PixelWorkflow.DISPLAY -> "display"; PixelWorkflow.NONE -> "none"
    else -> null
}

/** A sample photo, cropped to [width] x two thirds of it, with its caption. */
@Composable
internal fun ToneSamplePicture(bitmap: ImageBitmap, width: Dp, caption: String, description: String) {
    Captioned(width, caption) {
        Image(bitmap, description, Modifier.size(width, width * TONE_ASPECT).clip(RoundedCornerShape(DtTheme.sizes.radiusControl)),
            contentScale = ContentScale.Crop)
    }
}

private const val TONE_ASPECT = 2f / 3f

/** A row of pictures, centred, with the gap of a page. */
@Composable
internal fun PictureRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}
