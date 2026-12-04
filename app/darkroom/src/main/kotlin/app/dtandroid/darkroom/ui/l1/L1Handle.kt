// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui.l1

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.L1Divider
import app.dtandroid.darkroom.L1Stop
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P8b item 1: the row between photo and panel: the grabber, the panel's title and the photo's sync line. It is
 * the only place the divider is dragged from (the panel keeps its own vertical scrolling). While the finger moves,
 * the stop it would land on is named in the middle. Double tap: split ↔ tools. For screen readers each stop is a
 * custom action.
 */
@Composable
internal fun L1Handle(
    title: String,
    status: String?,
    stop: L1Stop,
    /** the stop named while dragging; null when not dragging */
    snapping: L1Stop?,
    fade: Float,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onStop: (L1Stop) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = DtTheme.colors
    val l1 = DtTheme.l1
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val current by rememberUpdatedState(stop)
    val choose by rememberUpdatedState(onStop)
    val bg = c.panel.copy(alpha = c.panel.alpha * l1.panelAlpha * fade)
    Column(
        modifier.fillMaxWidth().height(l1.handleRow).background(bg)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { start() },
                    onDragEnd = { end() },
                    onDragCancel = { end() },
                ) { change, dy -> change.consume(); move(dy) }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { choose(L1Divider.toggle(current)) }) }
            .semantics {
                contentDescription = "panel handle"
                stateDescription = stop.label
                customActions = L1Stop.entries.filter { it != stop }.map { s -> CustomAccessibilityAction(s.label) { choose(s); true } }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.padding(top = DtTheme.space.s1).size(l1.grabber, l1.grabberHeight).clip(CircleShape).background(c.textMuted)
        )
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = DtTheme.space.page).alpha(fade),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
        ) {
            DtText(title, DtTheme.type.label, c.textStrong)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                snapping?.let { DtText(it.label, DtTheme.type.small, c.accent) }
            }
            status?.let { DtText(it, DtTheme.type.small, c.textMuted) }
        }
    }
}
