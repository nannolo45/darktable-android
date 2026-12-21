// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/*
 * Brief P11c: one look for every settings page (and anything else that lists settings). A page is a column of
 * [DtSection]s: a short accent title, a card of rows, and at most one muted note under the card. Every row is one of
 * three kinds and looks the same everywhere:
 *   - [DtSettingRow]: a name (wraps, never cut), its current value under it in the accent, a chevron when a tap opens
 *     something (a list to choose from, a page, an action); without a tap, an information line;
 *   - [DtSwitchRow]: a name and a switch;
 *   - any control that needs more room (a segmented choice, a slider) inside [DtSectionBody] padding.
 * Rows are separated by a hairline (the card's rows are spaced by the border's width over the border colour).
 * Owner, 20 Dec 2026: too much text in the settings. Inside the settings (where [LocalSettingsNav] is given) a section's
 * note is tucked behind an "i" by its title ([DtInfoNote] where it has none): a tap on the title or the "i" shows it.
 * Owner, 21 Dec 2026, one rule for every page: a page is a list (never tabs); every titled section folds by a tap on
 * its title, each on its own. Inside a card, rows of one kind stay together (buttons with
 * buttons, lists with lists, switches with switches); a switch that greys out a row sits right above it. A choice of a
 * look or a gesture shows its picture (the real app drawn small, as the setup does) where words alone would not do.
 */

/**
 * Owner, 21 Dec 2026: the order of the titled sections on one settings page, so each folds by its place on the page
 * (titles repeat across a page: "top bar" in the lighttable and in the darkroom).
 */
internal class SectionOrder(val page: String) { private var n = 0; fun next(): Int = n++ }

/** owner, 21 Dec 2026: given only on a settings page; there every titled section folds */
internal val LocalSectionOrder = androidx.compose.runtime.compositionLocalOf<SectionOrder?> { null }

/** A section: [title] (accent, small; null: none), the card of [content] rows, then [footer] (muted, small). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DtSection(title: String?, footer: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = DtTheme.colors
    // brief P11e: the section a settings search jumped to is scrolled into view and outlined in the accent
    val nav = LocalSettingsNav.current
    val marked = title != null && nav?.highlight == title
    val bring = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    if (marked) androidx.compose.runtime.LaunchedEffect(title) { kotlinx.coroutines.delay(SECTION_JUMP_MS); bring.bringIntoView() }
    val tuck = nav != null && footer != null
    var noteOpen by androidx.compose.runtime.saveable.rememberSaveable(footer) { androidx.compose.runtime.mutableStateOf(false) }
    // owner, 21 Dec 2026 ("all these sections should be collapsible"): on a settings page every titled section folds
    // with a tap on its title (chevron at the right, as the app's section headers); the first is open, the others
    // folded (where the app asks for it), a section a search jumped to opens; the choice holds while the app runs
    val order = LocalSectionOrder.current
    val foldable = nav != null && title != null && order != null
    val place = if (foldable) androidx.compose.runtime.remember(order) { order!!.next() } else -1
    val key = "${order?.page}#$place"
    val open = !foldable || marked || (nav!!.sectionOpen[key] ?: (!nav.collapseSections || place == 0))
    Column(modifier.fillMaxWidth().bringIntoViewRequester(bring).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2)) {
        if (title != null && foldable) Row(
            Modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.button)
                .clickable(role = Role.Button) { nav!!.sectionOpen[key] = !open }
                .semantics { contentDescription = "$title, ${if (open) "open" else "closed"}" }
                .padding(start = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        ) {
            DtText(title, DtTheme.type.small, c.accent, Modifier.weight(1f, fill = false).semantics { heading() }, maxLines = 2)
            if (tuck && open) Box(Modifier.clickable(role = Role.Button) { noteOpen = !noteOpen }
                .semantics { contentDescription = "$title, ${if (noteOpen) "hide" else "show"} note" }.padding(DtTheme.space.hair)) {
                DtIconImage(DtIcon.Info, null, if (noteOpen) c.accent else c.textMuted, DtTheme.sizes.icon)
            }
            Box(Modifier.weight(1f))
            DtIconImage(DtIcon.ChevronDown, null, if (open) c.accent else c.textMuted, DtTheme.sizes.icon, if (open) Modifier else Modifier.rotate(-90f))
        } else if (title != null && tuck) Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { noteOpen = !noteOpen }
                .semantics { contentDescription = "$title, ${if (noteOpen) "hide" else "show"} note" }
                .padding(start = DtTheme.space.s1, bottom = DtTheme.space.s1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        ) {
            DtText(title, DtTheme.type.small, c.accent, Modifier.weight(1f, fill = false).semantics { heading() }, maxLines = 2)
            DtIconImage(DtIcon.Info, null, if (noteOpen) c.accent else c.textMuted, DtTheme.sizes.icon)
        } else title?.let {
            DtText(it, DtTheme.type.small, c.accent, Modifier.padding(start = DtTheme.space.s1, bottom = DtTheme.space.s1).semantics { heading() }, maxLines = 2)
        }
        if (!open) return@Column
        Column(
            Modifier.fillMaxWidth()
                .then(if (marked) Modifier.border(DtTheme.sizes.tabIndicator, c.accent, RoundedCornerShape(DtTheme.sizes.radiusControl)) else Modifier)
                .clip(RoundedCornerShape(DtTheme.sizes.radiusControl)).background(c.border),
            verticalArrangement = Arrangement.spacedBy(DtTheme.sizes.border),
            content = content,
        )
        when {
            footer == null -> {}
            !tuck -> DtText(footer, DtTheme.type.small, c.textMuted, Modifier.padding(start = DtTheme.space.s1, end = DtTheme.space.s1, top = DtTheme.space.s1), maxLines = 12)
            title == null -> DtInfoNote(footer, Modifier.padding(top = DtTheme.space.hair))
            noteOpen -> DtText(footer, DtTheme.type.small, c.textMuted, Modifier.padding(start = DtTheme.space.s1, end = DtTheme.space.s1, top = DtTheme.space.s1), maxLines = 12)
        }
    }
}

/**
 * Owner, 20 Dec 2026: a help note tucked behind a small "i" (muted; accent while open); a tap shows the [text] beside it,
 * another hides it again. For notes that belong to no titled section.
 */
@Composable
fun DtInfoNote(text: String, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    var open by androidx.compose.runtime.saveable.rememberSaveable(text) { androidx.compose.runtime.mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }
            .semantics { contentDescription = if (open) "hide note" else "show note" }
            .heightIn(min = DtTheme.sizes.button)
            .padding(horizontal = DtTheme.space.s1, vertical = DtTheme.space.s1),
        verticalAlignment = if (open) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        DtIconImage(DtIcon.Info, null, if (open) c.accent else c.textMuted, DtTheme.sizes.icon)
        if (open) DtText(text, DtTheme.type.small, c.textMuted, Modifier.weight(1f), maxLines = 12)
    }
}

/** Room in a section's card for a control that is not a row (a segmented choice, a slider, a preview). */
@Composable
fun DtSectionBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(DtTheme.colors.panel).padding(vertical = DtTheme.space.s2),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        content = content,
    )
}

/**
 * A setting: [label], [value] under it (accent), [sub] under that (muted, for a longer explanation), [icon] before them
 * (accent). [onClick] null: an information line (no chevron). [trailing] replaces the chevron (a remove button).
 */
@Composable
fun DtSettingRow(
    label: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    sub: String? = null,
    icon: DtIcon? = null,
    enabled: Boolean = true,
    description: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** brief P11d: [value] at the right of [label], on the same line (short lists such as gestures → actions) */
    inline: Boolean = false,
) {
    val c = DtTheme.colors
    val strong = if (enabled) c.textStrong else c.textDisabled
    Row(
        modifier.fillMaxWidth().background(c.panel)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .heightIn(min = DtTheme.sizes.touch)
            .padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        icon?.let { DtIconImage(it, null, if (enabled) c.accent else c.textDisabled, DtTheme.sizes.iconLarge) }
        if (inline && value != null) {
            DtText(label, DtTheme.type.label, strong, Modifier.weight(1f), maxLines = 3)
            DtText(value, DtTheme.type.label.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End),
                if (enabled) c.accent else c.textDisabled, Modifier.weight(1f), maxLines = 3)
        } else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(label, DtTheme.type.label, strong, maxLines = 3)
            value?.let { DtText(it, DtTheme.type.small, if (enabled) c.accent else c.textDisabled, maxLines = 3) }
            sub?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 4) }
        }
        when {
            trailing != null -> trailing()
            onClick != null -> DtIconImage(DtIcon.ChevronDown, null, if (enabled) c.textMuted else c.textDisabled, DtTheme.sizes.icon, Modifier.rotate(-90f))
        }
    }
}

/** A switch setting: [label] (and [sub] under it, muted) and a switch at the right; a tap anywhere on the row switches. */
@Composable
fun DtSwitchRow(label: String, on: Boolean, onToggle: () -> Unit, sub: String? = null, enabled: Boolean = true) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().background(c.panel)
            .clickable(enabled = enabled, role = Role.Switch, onClick = onToggle)
            .semantics { stateDescription = if (on) "on" else "off" }
            .heightIn(min = DtTheme.sizes.touch)
            .padding(horizontal = DtTheme.space.s3, vertical = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s3),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            DtText(label, DtTheme.type.label, if (enabled) c.textStrong else c.textDisabled, maxLines = 3)
            sub?.let { DtText(it, DtTheme.type.small, c.textMuted, maxLines = 4) }
        }
        DtSwitch(on, enabled)
    }
}

/** The switch's look: a pill (accent when on) with the knob at the right when on, at the left when off. */
@Composable
fun DtSwitch(on: Boolean, enabled: Boolean = true) {
    val c = DtTheme.colors
    val knob = DtTheme.sizes.icon
    val track = if (!enabled) c.sliderTrack else if (on) c.accent else c.sliderTrack
    Box(
        Modifier.size(width = knob * 2, height = knob).clip(RoundedCornerShape(knob)).background(track),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.padding(DtTheme.sizes.border * 2).size(knob - DtTheme.sizes.border * 4).clip(CircleShape)
            .background(if (enabled) c.textStrong else c.textDisabled))
    }
}

/** brief P11e: the page lays out first, then the section a search jumped to is scrolled to */
private const val SECTION_JUMP_MS = 50L
