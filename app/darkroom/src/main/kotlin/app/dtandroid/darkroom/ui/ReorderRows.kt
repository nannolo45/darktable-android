// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Owner, 14 Dec 2026 ("easily organizable"): rows of a short list (the masks tab) dragged by a grip into a new order.
 * The row follows the finger; each time it passes half a collapsed row ([DtTheme.sizes.touch] high, with its border)
 * it changes place with its neighbour, so the list reorders under the finger.
 */
class RowDrag {
    var held by mutableStateOf<String?>(null)
    var moved by mutableStateOf(0f)
}

@Composable
fun rememberRowDrag(): RowDrag = remember { RowDrag() }

/** The held row drawn where the finger has taken it, above the others. */
fun Modifier.dragged(d: RowDrag, id: String): Modifier =
    graphicsLayer { translationY = if (d.held == id) d.moved else 0f }.zIndex(if (d.held == id) 1f else 0f)

/** The grip of row [id] among [ids] (top to bottom); [onMove] puts it at a new index. [onStart] runs when it is taken. */
@Composable
fun DragGrip(d: RowDrag, id: String, ids: List<String>, description: String, onStart: () -> Unit = {}, onMove: (Int) -> Unit) {
    val stepPx = with(LocalDensity.current) { (DtTheme.sizes.touch + DtTheme.sizes.border).toPx() }
    val latest by rememberUpdatedState(ids)
    val move by rememberUpdatedState(onMove)
    val start by rememberUpdatedState(onStart)
    Box(
        Modifier.size(DtTheme.sizes.touch)
            .pointerInput(id) {
                detectDragGestures(
                    onDragStart = { d.held = id; d.moved = 0f; start() },
                    onDragEnd = { d.held = null; d.moved = 0f },
                    onDragCancel = { d.held = null; d.moved = 0f },
                    onDrag = { ch, delta ->
                        ch.consume()
                        d.moved += delta.y
                        val i = latest.indexOf(id)
                        if (d.moved > stepPx / 2 && i in 0 until latest.size - 1) { move(i + 1); d.moved -= stepPx }
                        else if (d.moved < -stepPx / 2 && i > 0) { move(i - 1); d.moved += stepPx }
                    },
                )
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { DtIconImage(DtIcon.DragHandle, null, DtTheme.colors.textMuted, DtTheme.sizes.icon) }
}
