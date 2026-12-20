// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.text
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.ui.theme.DtTheme

/** One line of text in the theme's style; long text ends in an ellipsis rather than wrapping. */
@Composable
fun DtText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    /** brief P2f: file names are shortened in the middle, so the number at their end stays visible */
    middle: Boolean = false,
) {
    BasicText(
        text = text,
        style = style.copy(color = color),
        modifier = modifier,
        maxLines = if (middle) 1 else maxLines,
        overflow = if (middle) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
    )
}

/** A square icon button with a touch target of `size.button` (brief P8k: every button is that high). */
@Composable
fun DtIconButton(
    icon: DtIcon,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = DtTheme.sizes.icon,
    /** keep [tint] when disabled, for icons that show a state (the power icon of a read-only photo) */
    keepTint: Boolean = false,
) {
    val c = DtTheme.colors
    Box(
        modifier = modifier
            .size(DtTheme.sizes.button)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        DtIconImage(icon, null, if (enabled || keepTint) tint else c.textDisabled, iconSize)
    }
}

/** darktable's flat text button: header grey, `radius.control`, `size.button` high, `type.label` (brief P8k: every button). */
@Composable
fun DtTextButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    /** brief P2f: less padding, where a title needs the room (the phone's top bar) */
    compact: Boolean = false,
    /** brief P8i item 4: an icon before the label (the trash of "delete") */
    icon: DtIcon? = null,
    /** brief P8i item 4: a destructive action (delete): label and icon in `color.destructive` */
    destructive: Boolean = false,
) {
    val c = DtTheme.colors
    // pressed feedback from tokens: the pressed button takes the selected colour (a tap is seen at once)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier = modifier
            .height(DtTheme.sizes.button)
            .clip(RoundedCornerShape(DtTheme.sizes.radiusControl))
            .background(if (selected || pressed) c.selected else c.raised)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (compact) DtTheme.space.s2 else DtTheme.space.s3),
        contentAlignment = Alignment.Center,
    ) {
        val tint = when {
            !enabled -> c.textDisabled
            destructive -> c.destructive
            selected -> c.textBright
            else -> c.textStrong
        }
        if (icon == null) DtText(label, DtTheme.type.label, tint)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            DtIconImage(icon, null, tint, DtTheme.sizes.icon)
            DtText(label, DtTheme.type.label, tint)
        }
    }
}

/** A row of equal tabs with darktable's underline for the selected one. */
@Composable
fun <T> DtTabRow(
    items: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    height: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (T, Boolean) -> Unit,
) {
    val c = DtTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.Start) {
            for (item in items) {
                val sel = item == selected
                Column(
                    Modifier
                        .weight(1f)
                        .height(height)
                        .background(if (sel) c.header else c.bg)
                        .activeTab(sel)
                        .clickable(role = Role.Tab) { onSelect(item) },
                ) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { content(item, sel) }
                }
            }
        }
        Divider()
    }
}

/** A separator line in `color.border`. */
@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(DtTheme.sizes.border).background(DtTheme.colors.border))
}

@Composable
fun VerticalDivider(modifier: Modifier = Modifier) {
    Box(modifier.width(DtTheme.sizes.border).background(DtTheme.colors.border))
}

/** A panel heading as on the tablet's left panel ("history", "image information"). */
@Composable
fun PanelHeading(text: String) {
    Box(
        Modifier.fillMaxWidth().height(DtTheme.sizes.moduleHeader).background(DtTheme.colors.header)
            .padding(horizontal = DtTheme.space.page),
        contentAlignment = Alignment.CenterStart,
    ) { DtText(text, DtTheme.type.moduleName, DtTheme.colors.textStrong) }
}

/**
 * The settings' theme choice (brief PUI2a: one button per skin; brief P12a: a card per theme). Each card shows the
 * theme's own colours in the [variant] in use (page, panel, text, accent) and its name in its own title typeface; the
 * chosen one has the accent outline. Two cards to a row.
 */
@Composable
fun SkinChooser(chosen: app.dtandroid.ui.theme.Skin, onChoose: (app.dtandroid.ui.theme.Skin) -> Unit, modifier: Modifier = Modifier,
                variant: app.dtandroid.ui.theme.Variant = app.dtandroid.ui.theme.Variant.DARK,
                desktopTheme: app.dtandroid.ui.theme.DesktopTheme = app.dtandroid.ui.theme.DesktopTheme.DEFAULT) {
    Column(modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2), verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
        for (row in app.dtandroid.ui.theme.Skin.entries.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            for (s in row) SkinCard(s, variant, desktopTheme, s == chosen, { onChoose(s) }, Modifier.weight(1f))
            if (row.size == 1) Box(Modifier.weight(1f))
        }
    }
}

/** Brief P12a: one theme's card: a strip of its colours, then its name in its title typeface. */
@Composable
private fun SkinCard(skin: app.dtandroid.ui.theme.Skin, variant: app.dtandroid.ui.theme.Variant, desktopTheme: app.dtandroid.ui.theme.DesktopTheme, chosen: Boolean, onClick: () -> Unit,
                     modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    // the card's colours are the theme's tokens, not literals: the same files the app loads when it is chosen
    val t = remember(skin, variant, desktopTheme) { app.dtandroid.ui.theme.DtTokens.load(skin, variant, desktopTheme) }
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    Column(
        modifier.clip(shape)
            .border(if (chosen) DtTheme.sizes.tabIndicator else DtTheme.sizes.border, if (chosen) c.accentTab else c.border, shape)
            .background(if (chosen) c.raised else c.bg)
            .semantics { selected = chosen; stateDescription = if (chosen) "chosen" else "not chosen" }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(DtTheme.space.s2),
        verticalArrangement = Arrangement.spacedBy(DtTheme.space.s2),
    ) {
        Row(Modifier.fillMaxWidth().height(DtTheme.space.s5).clip(RoundedCornerShape(minOf(t.sizes.radiusControl, DtTheme.sizes.radiusControl)))
            .border(DtTheme.sizes.border, c.border, RoundedCornerShape(minOf(t.sizes.radiusControl, DtTheme.sizes.radiusControl)))) {
            for (col in listOf(t.colors.bg, t.colors.header, t.colors.text, t.colors.accentPower))
                Box(Modifier.weight(1f).height(DtTheme.space.s5).background(col))
        }
        DtText(skin.text(), DtTheme.type.body.copy(fontFamily = app.dtandroid.ui.theme.dtFontFamily(t.shapes.fontDisplay)),
            if (chosen) c.textStrong else c.text)
    }
}

// ------------------------------------------------------------------ brief P8d item 10: the open tab in the accent

/**
 * Brief P8d item 10: the one way a tab-like control shows which one is open: the accent underline (`size.tabIndicator`
 * in `color.accentTab`) at the bottom, or at the start edge for [vertical] lists. Every tab row, view switch, open section
 * header and skin choice uses this (or [DtTab], [DtSectionHeader], [DtChoice], which use it).
 */
@Composable
fun Modifier.activeTab(active: Boolean, vertical: Boolean = false, atEnd: Boolean = false): Modifier {
    if (!active) return this
    val color = DtTheme.colors.accentTab
    val px = DtTheme.sizes.tabIndicator
    // brief P12c: the instant skin marks the open tab with the rainbow stripe, five equal bands along the same line
    val stripe = if (DtTheme.shapes.tabStripe) DtTheme.colors.stripe else null
    return this.semantics { selected = true }.drawBehind {
        val w = px.toPx()
        if (stripe == null) {
            if (vertical) drawRect(color, Offset(if (atEnd) size.width - w else 0f, 0f), Size(w, size.height))
            else drawRect(color, Offset(0f, size.height - w), Size(size.width, w))
        } else {
            val n = stripe.size
            stripe.forEachIndexed { i, col ->
                if (vertical) drawRect(col, Offset(if (atEnd) size.width - w else 0f, size.height * i / n), Size(w, size.height / n))
                else drawRect(col, Offset(size.width * i / n, size.height - w), Size(size.width / n, w))
            }
        }
    }
}

/** Brief P8d item 10: the text colour of a tab-like control: the accent when open, else [inactive]. */
@Composable
fun activeTabText(active: Boolean, inactive: Color = DtTheme.colors.text): Color = if (active) DtTheme.colors.accentTab else inactive

/** Brief P8d item 10: one text tab (a view switch such as `lighttable | darkroom`): accent text and underline when open. */
@Composable
fun DtTab(label: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
          style: TextStyle = DtTheme.type.label) {
    Box(
        modifier.height(DtTheme.sizes.button).activeTab(active)
            .clickable(enabled = enabled && !active, role = Role.Tab, onClick = onClick)
            .padding(horizontal = DtTheme.space.s2),
        contentAlignment = Alignment.Center,
    ) { DtText(label, style, if (!enabled) DtTheme.colors.textDisabled else activeTabText(active, DtTheme.colors.text)) }
}

/**
 * The `lighttable | darkroom` switch of both views' headers, one composable so the words sit at the same place in both
 * (owner, 10 Dec 2026: "they move when switching"). [darkroom]: the darkroom is the open view.
 */
@Composable
fun DtViewSwitch(darkroom: Boolean, onLighttable: () -> Unit, onDarkroom: () -> Unit, modifier: Modifier = Modifier,
                 darkroomEnabled: Boolean = true,
                 /** brief X9: the open view when it is one of desktop's other views ("map"): shown third, active */
                 other: String? = null,
                 /** brief X9: desktop's "other ▾" (map, print, slideshow): a chevron after the words; null: none */
                 onOther: (() -> Unit)? = null) {
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        DtTab(AppText.t("lighttable"), active = !darkroom && other == null, onClick = onLighttable, style = DtTheme.type.title)
        DtText("|", DtTheme.type.title, DtTheme.colors.textMuted)
        DtTab(AppText.t("darkroom"), active = darkroom, onClick = onDarkroom, enabled = darkroomEnabled, style = DtTheme.type.title)
        if (other != null) {
            DtText("|", DtTheme.type.title, DtTheme.colors.textMuted)
            DtTab(other, active = true, onClick = {}, style = DtTheme.type.title)
        }
        // the chevron's room is kept where there is none, so the words stay at the same place in every header
        if (onOther != null) DtIconButton(app.dtandroid.ui.icons.DtIcon.ChevronDown, "other views", DtTheme.colors.textMuted, onOther)
        else Box(Modifier.size(DtTheme.sizes.button))
    }
}

/**
 * Brief P8d items 10 and 11: a collapsible section header (lighttable drawer modules, settings groups): `size.moduleHeader`
 * high and `type.moduleName` as a darkroom module header (brief P8k), the page inset `space.panel` on both sides, the accent mark at its start edge and accent text while open.
 */
@Composable
fun DtSectionHeader(label: String, open: Boolean, description: String, onToggle: () -> Unit) {
    val c = DtTheme.colors
    Row(
        Modifier.fillMaxWidth().height(DtTheme.sizes.moduleHeader).background(c.header).activeTab(open, vertical = true)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = description }
            .padding(horizontal = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DtText(label, DtTheme.type.moduleName, activeTabText(open, c.textStrong), Modifier.weight(1f))
        DtIconImage(DtIcon.ChevronDown, null, if (open) c.accentTab else c.textMuted, DtTheme.sizes.icon, if (open) Modifier else Modifier.rotate(-90f))
    }
    Divider()
}

/** Brief P8d item 4: a choice's state: on (accent fill), mixed (only some of the selected photos have it: accent outline), off. */
enum class ChoiceState { ON, MIXED, OFF }

/**
 * Brief P8d items 4 and 10: a choice button that shows its current value: [ChoiceState.ON] filled with the accent,
 * [ChoiceState.MIXED] with an accent outline and no fill, [ChoiceState.OFF] as a plain text button. [content] replaces the
 * label (a colour label's dot).
 */
@Composable
fun DtChoice(label: String, state: ChoiceState, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
             description: String? = null, content: (@Composable () -> Unit)? = null) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    Box(
        modifier.height(DtTheme.sizes.button).clip(shape)
            .background(when (state) { ChoiceState.ON -> c.accent; ChoiceState.MIXED -> c.bg; ChoiceState.OFF -> c.raised })
            .then(if (state == ChoiceState.MIXED) Modifier.border(DtTheme.sizes.tabIndicator, c.accent, shape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                if (description != null) contentDescription = description
                stateDescription = when (state) { ChoiceState.ON -> "on"; ChoiceState.MIXED -> "mixed"; ChoiceState.OFF -> "off" }
                selected = state == ChoiceState.ON
            }
            .padding(horizontal = DtTheme.space.s2),
        contentAlignment = Alignment.Center,
    ) {
        if (content != null) content()
        else DtText(label, DtTheme.type.label, when {
            !enabled -> c.textDisabled
            // on the accent fill: the page colour (the darktable skin's accent is as light as textBright)
            state == ChoiceState.ON -> c.bg
            state == ChoiceState.MIXED -> c.accent
            else -> c.textStrong
        })
    }
}

/**
 * Brief P8d item 3: a toolbar pill with its current state in words ("all", "★3+ · red", "filename ↑"), as LightPhotoLibrary's
 * phone toolbar: `size.touch` high, `radius.control` corners, the accent outline and text while [active] (a filter is set).
 */
@Composable
fun DtPill(text: String, active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, description: String = text) {
    val c = DtTheme.colors
    val shape = RoundedCornerShape(DtTheme.sizes.radiusControl)
    Row(
        modifier.height(DtTheme.sizes.button).clip(shape).background(c.raised)
            .then(if (active) Modifier.border(DtTheme.sizes.tabIndicator, c.accent, shape) else Modifier)
            .clickable(role = Role.DropdownList, onClick = onClick)
            .semantics { contentDescription = description; if (active) stateDescription = "active" }
            .padding(horizontal = DtTheme.space.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
    ) {
        DtText(text, DtTheme.type.label, if (active) c.accent else c.textStrong)
        DtIconImage(DtIcon.ChevronDown, null, if (active) c.accent else c.textMuted, DtTheme.sizes.icon)
    }
}

// ------------------------------------------------------------------ brief P8k: one pattern per kind

/**
 * Brief P8k: every screen's top bar (darkroom, settings, export, lens lists, module layouts, crash log): at least
 * `size.topBar` high, `space.s1` before the back button and `space.page` after the last item, items `space.s1` apart.
 */
@Composable
fun DtTopBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = DtTheme.sizes.topBar).padding(start = DtTheme.space.s1, end = DtTheme.space.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1),
        content = content,
    )
}

/** Brief P8k: a top bar's title (`type.title`) with an optional muted second line (`type.small`). */
@Composable
fun RowScope.DtTopBarTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier, middle: Boolean = false) {
    Column(modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        DtText(title, DtTheme.type.title, DtTheme.colors.textStrong, middle = middle)
        subtitle?.let { DtText(it, DtTheme.type.small, DtTheme.colors.textMuted, middle = middle) }
    }
}

/** Brief P8k: a help note (muted `type.label`, the same everywhere); [modifier] carries the inset of where it sits. */
@Composable
fun DtNote(text: String, modifier: Modifier = Modifier, maxLines: Int = 8) {
    DtText(text, DtTheme.type.label, DtTheme.colors.textMuted, modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1), maxLines = maxLines)
}

/** Brief P8k: a subheading inside a sheet, a panel or a settings group (`type.subheading`, muted), the same everywhere. */
@Composable
fun DtSubHeading(text: String, modifier: Modifier = Modifier) {
    DtText(text, DtTheme.type.subheading, DtTheme.colors.textMuted, modifier.fillMaxWidth().padding(top = DtTheme.space.s3, bottom = DtTheme.space.s1))
}
