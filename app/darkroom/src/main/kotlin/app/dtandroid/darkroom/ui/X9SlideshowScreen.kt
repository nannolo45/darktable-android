// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.Slideshow
import app.dtandroid.library.LibraryImage
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.delay

/**
 * Brief X9: desktop's slideshow view (views/slideshow.c) on the phone: the photos full screen on the photo background,
 * each for the delay (desktop's preference "waiting time between each image in slideshow", 1 .. 60 s). A tap pauses and
 * shows the controls (desktop: space "start and stop"); the controls are close, the name and "3 / 40", step back, start /
 * stop, step forward and the delay with − / + (desktop's "speed up" / "slow down"). A swipe sideways steps (desktop: the
 * arrow keys, a click). At the last photo it stops ("end of images"). The screen stays on while it shows. [picture]
 * draws a photo as the full-screen preview does (the engine's picture, cached); the next photo is loaded ahead.
 */
@Composable
fun BoxScope.SlideshowScreen(
    show: Slideshow,
    photos: Map<String, LibraryImage>,
    picture: @Composable (LibraryImage, Modifier) -> Unit,
    onChange: (Slideshow) -> Unit,
    onClose: () -> Unit,
    /** tests: start with the controls shown */
    controls: Boolean = false,
) {
    ProvideAppText()
    val c = DtTheme.colors
    var chrome by remember { mutableStateOf(controls) }
    val change by rememberUpdatedState(onChange)
    val now by rememberUpdatedState(show)
    // keep the screen on while the slideshow shows
    val view = LocalView.current
    DisposableEffect(view) {
        val was = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = was }
    }
    // auto-advance: the delay restarts on every photo, a pause or a new delay
    LaunchedEffect(show.index, show.playing, show.delay, show.keys) {
        if (!show.playing) return@LaunchedEffect
        delay(show.delay * 1000L)
        change(now.next())
    }
    val shown = show.key?.let { photos[it] }
    if (shown == null) { LaunchedEffect(Unit) { onClose() }; return }
    Box(Modifier.matchParentSize().background(c.photoBackground)
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        .semantics { contentDescription = "slideshow" }) {
        var drag by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    if (now.playing) { change(now.copy(playing = false)); chrome = true } else chrome = !chrome
                })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onHorizontalDrag = { ch, d -> drag += d; ch.consume() },
                    onDragEnd = {
                        val limit = size.width * SWIPE_SHARE
                        if (drag < -limit) change(now.next()) else if (drag > limit) change(now.previous())
                        drag = 0f
                    },
                )
            }) {
            Crossfade(shown, label = "slideshow photo") { r -> picture(r, Modifier.fillMaxSize()) }
        }
        // the next photo is loaded ahead (drawn nowhere)
        show.keys.getOrNull(show.index + 1)?.let { photos[it] }?.let { next -> Box(Modifier.size(DtTheme.sizes.border)) { picture(next, Modifier.size(DtTheme.sizes.border)) } }
        if (show.ended) DtText(Dt10n.tr("end of images"), DtTheme.type.label, c.textStrong,
            Modifier.align(Alignment.Center).background(c.thumbOverlay).padding(DtTheme.space.s3).semantics { contentDescription = "end of images" })
        if (chrome) SlideshowControls(show, shown, change, onClose, onPlay = { chrome = false })
    }
}

private const val SWIPE_SHARE = 0.12f

/** the slideshow's controls over the photo (top: close, name, position; bottom: steps, start / stop, delay) */
@Composable
private fun BoxScope.SlideshowControls(show: Slideshow, shown: LibraryImage, change: (Slideshow) -> Unit, onClose: () -> Unit, onPlay: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(c.thumbOverlay).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
        DtIconButton(DtIcon.Close, Dt10n.tr("exit slideshow"), c.textStrong, onClose)
        Column(Modifier.weight(1f).padding(horizontal = DtTheme.space.s1)) {
            DtText(shown.fileName + if (shown.version > 0) " · v${shown.version}" else "", DtTheme.type.label, c.textStrong,
                Modifier.semantics { contentDescription = "slideshow name" }, middle = true)
            DtText("${show.index + 1} / ${show.keys.size}", DtTheme.type.small, c.textMuted, Modifier.semantics { contentDescription = "slideshow position" })
        }
    }
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(c.thumbOverlay).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = DtTheme.space.s1, vertical = DtTheme.space.s1)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            DtIconButton(DtIcon.StepBack, Dt10n.tr("step back"), c.textStrong, { change(show.previous()) }, enabled = !show.atStart)
            DtIconButton(if (show.playing) DtIcon.Pause else DtIcon.Play, Dt10n.tr("start and stop"), c.textBright, {
                val t = show.toggle()
                change(t)
                if (t.playing) onPlay()
            }, iconSize = DtTheme.sizes.iconLarge)
            DtIconButton(DtIcon.StepForward, Dt10n.tr("step forward"), c.textStrong, { change(show.next()) }, enabled = !show.atEnd)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            DtIconButton(DtIcon.Remove, Dt10n.tr("speed up"), c.textStrong, { change(show.withDelay(show.delay - 1)) }, enabled = show.delay > Slideshow.MIN_DELAY)
            DtText(stringResource(R.string.x9_slideshow_delay, show.delay), DtTheme.type.label, c.textStrong,
                Modifier.padding(horizontal = DtTheme.space.s3).semantics { contentDescription = "slideshow delay" })
            DtIconButton(DtIcon.Add, Dt10n.tr("slow down"), c.textStrong, { change(show.withDelay(show.delay + 1)) }, enabled = show.delay < Slideshow.MAX_DELAY)
        }
    }
}
