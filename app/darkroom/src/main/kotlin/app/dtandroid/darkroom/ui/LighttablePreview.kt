// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.R
import app.dtandroid.library.LibraryImage
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme

/**
 * P12b (owner): a full-screen preview of the lighttable's photos (desktop darktable's "full preview", sticky), opened from
 * the selection's "more" menu, the long-press sheet, the long press itself or a gesture (settings › gestures), not only
 * from the darkroom. [keys] are the photos it moves through (the selection when several photos are selected, else the
 * whole collection, in the order shown); [index] is the one it opens on.
 */
data class LtPreview(val keys: List<String>, val index: Int) {
    val key: String? get() = keys.getOrNull(index)

    companion object {
        /**
         * The preview over the photos in [order] (as shown): with more than one photo in [selection] only those, else all
         * of them; it opens on [focus], else the first selected photo, else the first photo. Null when there is nothing.
         */
        fun start(order: List<String>, selection: Set<String>, focus: String? = null): LtPreview? {
            val keys = if (selection.size > 1) order.filter { it in selection } else order
            if (keys.isEmpty()) return null
            val at = focus?.let { keys.indexOf(it) }?.takeIf { it >= 0 }
                ?: keys.indexOfFirst { it in selection }.takeIf { it >= 0 } ?: 0
            return LtPreview(keys, at)
        }
    }
}

/** P12b: the preview over the lighttable from its photos as shown: the selection, else [focus], else the photo last tapped. */
fun LighttableUi.previewFrom(focus: String? = null): LtPreview? =
    LtPreview.start(rows.map { it.key }, selection, focus ?: selection.singleOrNull() ?: info?.key)

/** P12b: how far (a share of the screen's height) a photo is pulled up or down before the preview closes. */
private const val PULL_CLOSE = 0.18f
private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * P12b: the full-screen preview. Swipe sideways for the next or previous photo, pinch or double-tap to zoom (one finger then
 * moves the zoomed photo), pull the photo up or down or press back to close, tap to show or hide the bars. The top bar has
 * close, the file name and "3 / 40"; the bottom bar the rating (a tap on the current star sets 0, as desktop), image
 * information and "edit" (the darkroom). [picture] draws the photo as large as the app has it; [onPage] says which photo
 * is shown; [onClose] closes the preview.
 */
@Composable
fun BoxScope.FullPreview(
    p: LtPreview,
    ui: LighttableUi,
    a: LighttableActions,
    picture: @Composable (LibraryImage, Modifier) -> Unit,
    onPage: (String) -> Unit,
    onInfo: (String) -> Unit,
    onClose: () -> Unit,
) {
    val c = DtTheme.colors
    val byKey = remember(ui.rows) { ui.rows.associateBy { it.key } }
    // photos deleted or filtered out while the preview is open leave it
    val photos = remember(p.keys, byKey) { p.keys.mapNotNull { byKey[it] } }
    if (photos.isEmpty()) { LaunchedEffect(Unit) { onClose() }; return }
    val startAt = remember(p) { photos.indexOfFirst { it.key == p.key }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = startAt) { photos.size }
    var chrome by remember { mutableStateOf(true) }
    val page = pager.currentPage.coerceIn(0, photos.size - 1)
    val shown = photos[page]
    val pageNow by rememberUpdatedState(onPage)
    LaunchedEffect(shown.key) { pageNow(shown.key) }
    Box(Modifier.matchParentSize().background(c.bg)
        // nothing under the preview takes a touch
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        .semantics { contentDescription = "full preview" }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos[it].key }, beyondViewportPageCount = 1) { i ->
            val r = photos[i]
            ZoomablePhoto(r, picture, onTap = { chrome = !chrome }, onClose = onClose)
        }
        if (chrome) {
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(c.thumbOverlay).padding(horizontal = DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically) {
                DtIconButton(DtIcon.Close, "close preview", c.textStrong, onClose)
                Column(Modifier.weight(1f).padding(horizontal = DtTheme.space.s1)) {
                    DtText(shown.fileName + if (shown.version > 0) " · v${shown.version}" else "", DtTheme.type.label, c.textStrong,
                        Modifier.semantics { contentDescription = "preview name" }, middle = true)
                    DtText("${page + 1} / ${photos.size}", DtTheme.type.small, c.textMuted, Modifier.semantics { contentDescription = "preview position" })
                }
                // brief X9: desktop's slideshow over the photos of the preview, from the one shown
                DtIconButton(DtIcon.Play, "slideshow", c.textStrong, {
                    a.x9.onSlideshow(app.dtandroid.darkroom.Slideshow(photos.map { it.key }, page, delay = ui.x9.slideshowDelay))
                })
                DtIconButton(DtIcon.Info, "image information of ${shown.fileName}", c.textStrong, { onInfo(shown.key) })
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(c.thumbOverlay).padding(horizontal = DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                Row(Modifier.weight(1f).semantics { contentDescription = "preview rating ${shown.rating}" }) {
                    for (n in 1..5) DtText(if (shown.rating >= n) "★" else "☆", DtTheme.type.title, c.star,
                        Modifier.clickable { a.onRate(listOf(shown), app.dtandroid.darkroom.RatingTap.next(listOf(shown.rating), n, ui.ratingKeep)) }
                            .padding(DtTheme.space.s1).semantics { contentDescription = "preview rate $n" })
                }
                DtTextButton(stringResource(R.string.preview_edit), {
                    onClose()
                    a.onSelect(setOf(shown.key), false)
                    a.onOpen(shown)
                }, icon = DtIcon.Edit, compact = true)
            }
        }
    }
}

/**
 * P12b: one photo of the preview: two fingers zoom and move it; zoomed in, one finger moves it (the pager does not turn the
 * page then); not zoomed, a pull up or down past [PULL_CLOSE] closes the preview and a sideways move is left to the pager.
 * A double tap zooms in to [DOUBLE_TAP_ZOOM] or back out.
 */
@Composable
private fun ZoomablePhoto(r: LibraryImage, picture: @Composable (LibraryImage, Modifier) -> Unit, onTap: () -> Unit, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var pull by remember { mutableFloatStateOf(0f) }
    val tap by rememberUpdatedState(onTap)
    val close by rememberUpdatedState(onClose)
    Box(Modifier.fillMaxSize().clipToBounds()
        .pointerInput(Unit) {
            fun clamp(o: Offset, s: Float): Offset {
                val mx = (s - 1f) * size.width / 2f
                val my = (s - 1f) * size.height / 2f
                return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
            }
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var total = Offset.Zero
                var vertical: Boolean? = null
                while (true) {
                    val ev = awaitPointerEvent()
                    val down = ev.changes.filter { it.pressed }
                    if (down.isEmpty()) break
                    if (down.size >= 2) {
                        val s = (scale * ev.calculateZoom()).coerceIn(1f, MAX_ZOOM)
                        offset = clamp(offset + ev.calculatePan(), s)
                        scale = s
                        pull = 0f
                        vertical = false
                        ev.changes.forEach { it.consume() }
                    } else {
                        val ch = down[0]
                        val d = ch.positionChange()
                        if (scale > 1.01f) { offset = clamp(offset + d, scale); ch.consume() }
                        else {
                            total += d
                            if (vertical == null && total.getDistance() > viewConfiguration.touchSlop)
                                vertical = kotlin.math.abs(total.y) > kotlin.math.abs(total.x)
                            if (vertical == true) { pull += d.y; ch.consume() }
                        }
                    }
                }
                if (kotlin.math.abs(pull) > size.height * PULL_CLOSE) close()
                pull = 0f
                if (scale < 1.05f) { scale = 1f; offset = Offset.Zero }
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(
                onTap = { tap() },
                onDoubleTap = { at ->
                    if (scale > 1.01f) { scale = 1f; offset = Offset.Zero }
                    else {
                        scale = DOUBLE_TAP_ZOOM
                        // the tapped point moves towards the middle
                        val mid = Offset(size.width / 2f, size.height / 2f)
                        val mx = (scale - 1f) * size.width / 2f
                        val my = (scale - 1f) * size.height / 2f
                        val o = (mid - at) * (scale - 1f)
                        offset = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
                    }
                },
            )
        }
        .semantics { contentDescription = "preview photo ${r.fileName}" }) {
        picture(r, Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale
            translationX = offset.x; translationY = offset.y + pull
            alpha = 1f - (kotlin.math.abs(pull) / (size.height.coerceAtLeast(1f))).coerceIn(0f, 0.6f)
        })
    }
}
