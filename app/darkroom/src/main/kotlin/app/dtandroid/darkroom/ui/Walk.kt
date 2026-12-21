// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.darkroom.FirstStep
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P13c-2: the end of the walk after the setup ("you're set") and the first steps card on the lighttable.
 */

/**
 * The walk's closing card over the lighttable: "you're set", where the tour lives again, and that the first steps card
 * comes next. The screen under it is dimmed and takes no touch until [onDone].
 */
@Composable
fun BoxScope.WalkClosing(onDone: () -> Unit) {
    ProvideAppText()
    val c = DtTheme.colors
    val sp = DtTheme.space
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    Box(
        Modifier.matchParentSize().background(c.scrim)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(sp.page),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = DtTheme.sizes.drawerWidth).clip(shape).background(c.panel).border(DtTheme.sizes.border, c.border, shape)
                .verticalScroll(rememberScrollState()).padding(horizontal = sp.s3, vertical = sp.s2)
                .semantics { contentDescription = "walk closing card" },
            verticalArrangement = Arrangement.spacedBy(sp.s2),
        ) {
            DtText(stringResource(R.string.walk_done_title), DtTheme.type.title, c.textStrong, maxLines = 2)
            DtText(stringResource(R.string.walk_done_1, stringResource(R.string.setup_settings_path, SettingsCategory.ABOUT.text())),
                DtTheme.type.label, c.text, maxLines = Int.MAX_VALUE)
            DtText(stringResource(R.string.walk_done_2), DtTheme.type.label, c.text, maxLines = Int.MAX_VALUE)
            // P13d: new builds arrive in the app
            DtText(stringResource(R.string.walk_done_3, stringResource(R.string.setup_settings_path, SettingsCategory.ABOUT.text())),
                DtTheme.type.label, c.text, maxLines = Int.MAX_VALUE)
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                DtTextButton(stringResource(R.string.tour_finish), onDone, selected = true)
            }
        }
    }
}

/**
 * The first steps card under the lighttable's header: what to try, each ticked by the app when it sees it done ([done]),
 * each saying where it is ([l1]: the modern and soft themes' phone darkroom). The header folds the list ("first steps ·
 * 2 of 5"); [onHide] hides the card (settings › about › tutorial shows it again).
 */
@Composable
fun FirstStepsCard(done: Set<FirstStep>, l1: Boolean, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    val sp = DtTheme.space
    var open by rememberSaveable { mutableStateOf(true) }
    Column(
        modifier.fillMaxWidth().background(c.panel).padding(horizontal = sp.page, vertical = sp.s1)
            .semantics { contentDescription = "first steps card" },
        verticalArrangement = Arrangement.spacedBy(sp.s1),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DtText(stringResource(R.string.fs_title, done.size, FirstStep.entries.size), DtTheme.type.body, c.textStrong,
                Modifier.weight(1f).semantics { contentDescription = "first steps ${done.size} of ${FirstStep.entries.size}" })
            DtIconButton(DtIcon.ChevronDown, stringResource(if (open) R.string.fs_fold else R.string.fs_unfold), c.textMuted, { open = !open },
                Modifier.rotate(if (open) HALF_TURN else NO_TURN))
            DtTextButton(stringResource(R.string.fs_hide), onHide, compact = true)
        }
        if (open) for (step in FirstStep.entries) {
            val ticked = step in done
            Row(
                Modifier.fillMaxWidth().semantics { stateDescription = if (ticked) "done" else "to do"; contentDescription = "first step ${step.key}" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(sp.s2),
            ) {
                Box(Modifier.size(DtTheme.sizes.icon), contentAlignment = Alignment.Center) {
                    if (ticked) DtIconImage(DtIcon.Check, null, c.accent, DtTheme.sizes.icon)
                    else Box(Modifier.size(DtTheme.sizes.icon).padding(sp.hair).border(DtTheme.sizes.border, c.textMuted, CircleShape))
                }
                Column(Modifier.weight(1f)) {
                    DtText(stringResource(step.title), DtTheme.type.label, if (ticked) c.textMuted else c.text, maxLines = Int.MAX_VALUE)
                    DtText(stringResource(if (l1) step.whereL1 else step.where), DtTheme.type.small, c.textMuted, maxLines = Int.MAX_VALUE)
                }
            }
        }
    }
}

private const val HALF_TURN = 180f
private const val NO_TURN = 0f
