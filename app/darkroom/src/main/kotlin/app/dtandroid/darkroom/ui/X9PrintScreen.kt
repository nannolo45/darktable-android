// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.PaperSize
import app.dtandroid.darkroom.PrintPage
import app.dtandroid.darkroom.PrintSettings
import app.dtandroid.darkroom.PrintUnit
import app.dtandroid.darkroom.ProvideAppText
import app.dtandroid.darkroom.R
import app.dtandroid.library.LibraryImage
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme

/** Brief X9: what the print screen shows: the photos to print (one page each), the settings, the styles to offer, a state line. */
data class PrintUi(
    val photos: List<LibraryImage> = emptyList(),
    val settings: PrintSettings = PrintSettings(),
    val styles: List<String> = emptyList(),
    /** null: ready; else what is happening ("rendering 2 / 5") or what went wrong */
    val status: String? = null,
    val busy: Boolean = false,
)

class PrintActions(
    val onClose: () -> Unit = {},
    val onSettings: (PrintSettings) -> Unit = {},
    /** render the photos and open Android's print dialog */
    val onPrint: () -> Unit = {},
)

/** the print screen's sheets */
private enum class PrintSheet { PAPER, UNIT, PROFILE, INTENT, STYLE, DPI, TOP, BOTTOM, LEFT, RIGHT }

/** desktop's export profiles offered for print (the rendered image's profile; the printer's own is Android's business) */
internal val PRINT_PROFILES = listOf("image" to "image settings", "srgb" to "sRGB (web-safe)", "adobergb" to "Adobe RGB (compatible)", "displayp3" to "Display P3")
internal val PRINT_INTENTS = listOf("image" to "image settings", "perceptual" to "perceptual", "relative" to "relative colorimetric",
    "saturation" to "saturation", "absolute" to "absolute colorimetric")

/**
 * Brief X9: desktop's print view (views/print.c with libs/print_settings.c) as one screen: the page preview (paper,
 * image area, photo) above desktop's print settings: paper size and orientation, unit, margins (with the lock), the
 * 3 x 3 image alignment, fit or fill, the rendered image's profile and intent, a style and its mode, the resolution;
 * "print" renders each photo with darktable's export and hands the pages to Android's print service. Printer profile,
 * printer intent, black point compensation and media are the print service's: listed as not applicable.
 */
@Composable
fun PrintScreen(ui: PrintUi, a: PrintActions, modifier: Modifier = Modifier, thumbnail: @Composable (LibraryImage, Modifier) -> Unit = { _, _ -> }) {
    ProvideAppText()
    val c = DtTheme.colors
    val s = ui.settings
    var sheet by remember { mutableStateOf<PrintSheet?>(null) }
    val set: (PrintSettings) -> Unit = a.onSettings
    Box(modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // owner, 21 Dec 2026: the same top bar as export and every other page (back arrow, title, the photo under it)
            DtTopBar {
                DtIconButton(DtIcon.Back, "close print", c.text, a.onClose, iconSize = DtTheme.sizes.iconLarge)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                    DtText(Dt10n.tr("print settings"), DtTheme.type.title, c.textStrong)
                    DtText(if (ui.photos.size == 1) ui.photos[0].fileName else stringResource(R.string.x9_print_pages, ui.photos.size),
                        DtTheme.type.small, c.textMuted, middle = true)
                }
            }
            Divider()
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                PagePreview(ui, thumbnail)
                PanelSection(Dt10n.tr("printer"))
                Line(stringResource(R.string.x9_print_printer), muted = true)
                PanelSection(Dt10n.tr("page"))
                PanelChoice(Dt10n.tr("paper size"), s.paperSize.label, description = "paper size") { sheet = PrintSheet.PAPER }
                PanelChoice(Dt10n.tr("orientation"), Dt10n.tr(if (s.landscape) "landscape" else "portrait"), description = "orientation") {
                    set(s.copy(landscape = !s.landscape))
                }
                PanelChoice(Dt10n.tr("measurement units"), unitLabel(s.unit), description = "measurement units") { sheet = PrintSheet.UNIT }
                PanelChoice(Dt10n.tr("top margin"), PrintPage.show(s.top, s.unit), description = "top margin") { sheet = PrintSheet.TOP }
                PanelChoice(Dt10n.tr("bottom margin"), PrintPage.show(s.bottom, s.unit), description = "bottom margin") { sheet = PrintSheet.BOTTOM }
                PanelChoice(Dt10n.tr("left margin"), PrintPage.show(s.left, s.unit), description = "left margin") { sheet = PrintSheet.LEFT }
                PanelChoice(Dt10n.tr("right margin"), PrintPage.show(s.right, s.unit), description = "right margin") { sheet = PrintSheet.RIGHT }
                PanelToggle(stringResource(R.string.x9_print_lock), s.lockMargins) {
                    set(if (s.lockMargins) s.copy(lockMargins = false) else s.copy(lockMargins = true, bottom = s.top, left = s.top, right = s.top))
                }
                PanelSection(Dt10n.tr("image layout"))
                AlignGrid(s.align) { set(s.copy(align = it)) }
                PanelChoice(stringResource(R.string.x9_print_scale), Dt10n.tr(if (s.fill) "fill" else "fit"), description = "fit or fill") {
                    set(s.copy(fill = !s.fill))
                }
                PanelChoice(stringResource(R.string.x9_print_dpi), "${s.dpi}", description = "resolution") { sheet = PrintSheet.DPI }
                PanelSection(Dt10n.tr("print settings"))
                PanelChoice(Dt10n.tr("profile"), Dt10n.tr(PRINT_PROFILES.firstOrNull { it.first == s.profile }?.second ?: s.profile),
                    description = "profile") { sheet = PrintSheet.PROFILE }
                PanelChoice(Dt10n.tr("intent"), Dt10n.tr(PRINT_INTENTS.firstOrNull { it.first == s.intent }?.second ?: s.intent),
                    description = "intent") { sheet = PrintSheet.INTENT }
                PanelChoice(Dt10n.tr("style"), s.style?.substringAfterLast('|') ?: Dt10n.tr("none"), description = "style") { sheet = PrintSheet.STYLE }
                PanelChoice(Dt10n.tr("mode"), Dt10n.tr(if (s.styleAppend) "append history" else "replace history"), enabled = s.style != null,
                    description = "style mode") { set(s.copy(styleAppend = !s.styleAppend)) }
                DtNote(stringResource(R.string.x9_print_note), Modifier.padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1))
            }
            Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                DtText(ui.status ?: "", DtTheme.type.small, c.textMuted, Modifier.weight(1f).semantics { contentDescription = "print status" }, maxLines = 2)
                DtTextButton(Dt10n.tr("print"), a.onPrint, enabled = !ui.busy && ui.photos.isNotEmpty(), icon = DtIcon.Print)
            }
        }
        when (val sh = sheet) {
            null -> {}
            PrintSheet.PAPER -> Sheet(Dt10n.tr("paper size"), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                for (p in PaperSize.ALL) SheetItem(p.label + "  " + PrintPage.show(p.widthMm, s.unit) + " × " + PrintPage.show(p.heightMm, s.unit) +
                    " " + unitLabel(s.unit), true, selected = p.key == s.paper) { set(s.copy(paper = p.key)); sheet = null }
            }
            PrintSheet.UNIT -> Sheet(Dt10n.tr("measurement units"), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                for (u in PrintUnit.entries) SheetItem(unitLabel(u), true, selected = u == s.unit) { set(s.copy(unit = u)); sheet = null }
            }
            PrintSheet.DPI -> Sheet(stringResource(R.string.x9_print_dpi), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                for (d in PrintSettings.DPIS) SheetItem("$d", true, selected = d == s.dpi) { set(s.copy(dpi = d)); sheet = null }
            }
            PrintSheet.PROFILE -> Sheet(Dt10n.tr("profile"), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                for ((k, l) in PRINT_PROFILES) SheetItem(Dt10n.tr(l), true, selected = k == s.profile) { set(s.copy(profile = k)); sheet = null }
            }
            PrintSheet.INTENT -> Sheet(Dt10n.tr("intent"), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                for ((k, l) in PRINT_INTENTS) SheetItem(Dt10n.tr(l), true, selected = k == s.intent) { set(s.copy(intent = k)); sheet = null }
            }
            PrintSheet.STYLE -> Sheet(Dt10n.tr("style"), { sheet = null }, DtTheme.sizes.formMaxWidth) {
                SheetItem(Dt10n.tr("none"), true, selected = s.style == null) { set(s.copy(style = null)); sheet = null }
                for (st in ui.styles) SheetItem(st.replace("|", " | "), true, selected = st == s.style) { set(s.copy(style = st)); sheet = null }
            }
            else -> {
                val (title, now) = when (sh) {
                    PrintSheet.TOP -> "top margin" to s.top
                    PrintSheet.BOTTOM -> "bottom margin" to s.bottom
                    PrintSheet.LEFT -> "left margin" to s.left
                    else -> "right margin" to s.right
                }
                val bad = stringResource(R.string.x9_print_margin_bad)
                TextEntrySheet(Dt10n.tr(title), unitLabel(s.unit), PrintPage.show(now, s.unit), number = true, onClose = { sheet = null }) { text ->
                    val mm = PrintPage.parse(text, s.unit) ?: return@TextEntrySheet bad
                    set(when {
                        s.lockMargins -> s.copy(top = mm, bottom = mm, left = mm, right = mm)
                        sh == PrintSheet.TOP -> s.copy(top = mm)
                        sh == PrintSheet.BOTTOM -> s.copy(bottom = mm)
                        sh == PrintSheet.LEFT -> s.copy(left = mm)
                        else -> s.copy(right = mm)
                    })
                    sheet = null
                    null
                }
            }
        }
    }
}

private fun unitLabel(u: PrintUnit): String = Dt10n.tr(u.key)

/** the page as it will print: the paper, the image area's outline, the photo (cut by the area with fill) */
@Composable
private fun PagePreview(ui: PrintUi, thumbnail: @Composable (LibraryImage, Modifier) -> Unit) {
    val c = DtTheme.colors
    val s = ui.settings
    val photo = ui.photos.firstOrNull()
    val pw = photo?.width?.toDouble() ?: 3.0
    val ph = photo?.height?.toDouble() ?: 2.0
    val lay = PrintPage.layout(s, pw, ph)
    Box(Modifier.fillMaxWidth().height(DtTheme.sizes.photoPhoneHeight).background(c.surround).padding(DtTheme.space.s3),
        contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio((lay.pageW / lay.pageH).toFloat()).background(c.assessmentWhite).semantics { contentDescription = "print page" }) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val k = maxWidth / lay.pageW.toFloat()
                val area = lay.area
                Box(Modifier.offset(k * area.x.toFloat(), k * area.y.toFloat()).size(k * area.w.toFloat(), k * area.h.toFloat())
                    .border(DtTheme.sizes.border, c.border).clipToBounds().semantics { contentDescription = "image area" }) {
                    val img = lay.image
                    Box(Modifier.offset(k * (img.x - area.x).toFloat(), k * (img.y - area.y).toFloat()).size(k * img.w.toFloat(), k * img.h.toFloat())
                        .background(c.thumbCell).semantics { contentDescription = "printed photo ${lay.pixelsW} x ${lay.pixelsH}" }) {
                        photo?.let { thumbnail(it, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
    }
    DtText(stringResource(R.string.x9_print_size, PrintPage.show(lay.visible.w, s.unit), PrintPage.show(lay.visible.h, s.unit), unitLabel(s.unit),
        lay.pixelsW, lay.pixelsH), DtTheme.type.small, c.textMuted,
        Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1).semantics { contentDescription = "print size" })
}

/** desktop's 3 x 3 alignment buttons */
@Composable
private fun AlignGrid(align: Int, onPick: (Int) -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1), verticalAlignment = Alignment.CenterVertically) {
        DtText(Dt10n.tr("alignment"), DtTheme.type.label, c.text, Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
            for (row in 0 until 3) Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
                for (col in 0 until 3) {
                    val i = row * 3 + col
                    val on = i == align.coerceIn(0, 8)
                    Box(Modifier.size(DtTheme.sizes.button).background(if (on) c.accent else c.raised)
                        .clickable(role = Role.Button) { onPick(i) }
                        .semantics { contentDescription = "alignment ${i + 1}" + if (on) " selected" else "" })
                }
            }
        }
    }
}
