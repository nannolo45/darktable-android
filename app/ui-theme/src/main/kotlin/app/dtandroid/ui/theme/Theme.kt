// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.PlatformTextStyle

/**
 * Brief P12a: the typefaces a skin can name (tokens `font.body`, `font.display`): `system` (Roboto on Android) or one
 * packed in res/font (Latin subsets of OFL fonts, see fonts/README.md).
 */
fun dtFontFamily(key: String): FontFamily = when (key) {
    "shipporiMincho" -> FontFamily(Font(R.font.shippori_mincho_400, FontWeight.Normal), Font(R.font.shippori_mincho_500, FontWeight.Medium))
    "zenKakuGothic" -> FontFamily(Font(R.font.zen_kaku_gothic_new_400, FontWeight.Normal), Font(R.font.zen_kaku_gothic_new_500, FontWeight.Medium))
    "plusJakarta" -> FontFamily(Font(R.font.plus_jakarta_sans_400, FontWeight.Normal), Font(R.font.plus_jakarta_sans_600, FontWeight.SemiBold),
        Font(R.font.plus_jakarta_sans_800, FontWeight.ExtraBold))
    // brief P12c: the round-3 skins' typefaces (fonts/README.md)
    "libreFranklin" -> FontFamily(Font(R.font.libre_franklin_400, FontWeight.Normal), Font(R.font.libre_franklin_500, FontWeight.Medium))
    "nunitoSans" -> FontFamily(Font(R.font.nunito_sans_400, FontWeight.Normal), Font(R.font.nunito_sans_500, FontWeight.Medium))
    "figtree" -> FontFamily(Font(R.font.figtree_400, FontWeight.Normal), Font(R.font.figtree_500, FontWeight.Medium))
    "newsreader" -> FontFamily(Font(R.font.newsreader_500, FontWeight.Normal), Font(R.font.newsreader_500, FontWeight.Medium))
    "caveat" -> FontFamily(Font(R.font.caveat_500, FontWeight.Normal), Font(R.font.caveat_500, FontWeight.Medium))
    else -> FontFamily.Default
}

/** Text styles built from the tokens (brief P12a: in the skin's typefaces; system font, Roboto on Android, by default). */
class DtTextStyles(t: DtTokens) {
    private val bodyFamily = dtFontFamily(t.shapes.fontBody)
    private val displayFamily = dtFontFamily(t.shapes.fontDisplay)

    private fun base(size: androidx.compose.ui.unit.TextUnit, family: FontFamily = bodyFamily) = TextStyle(
        fontFamily = family,
        fontSize = size,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    // brief P8k: the type scale (docs/design/ui-consistency.md): title 17, body 15, label 13, small 12
    /** rows, menu and sheet items, module and section headers */
    val body = base(t.text.body)
    /** every button, chip, pill, tab, slider label and value; help notes; subheadings */
    val label = base(t.text.label)
    /** captions: badges, tab bar labels, second lines, counts */
    val small = base(t.text.small)
    /** brief P8k: an alias of [small] (the scale has no smaller size) */
    val tiny = base(t.text.tiny)
    /** top bars (screen titles, the photo's name) and sheet titles: `type.title`, medium weight */
    val title = base(t.text.title, displayFamily).copy(fontWeight = FontWeight.Medium)
    /** brief P8k: a subheading inside a sheet, a panel or a settings group: label size, medium weight */
    val subheading = label.copy(fontWeight = FontWeight.Medium)
    /** history step numbers */
    val number = label.copy(fontFamily = FontFamily.Monospace)
    /** module names in the module headers (brief PUI2a: its own size token) */
    val moduleName = base(t.text.moduleName, displayFamily)
    /** brief P12c: the instant frame's handwritten caption: body size (a script face reads small), the caption typeface */
    val caption = base(t.text.body, dtFontFamily(t.shapes.fontCaption))
    /** slider values: tabular figures when the skin asks for them (brief PUI2a) */
    val value = if (t.shapes.tabularValues) label.copy(fontFeatureSettings = "tnum") else label
}

private val LocalDtTokens = staticCompositionLocalOf<DtTokens> { error("DtTheme is not set up") }
private val LocalDtTextStyles = staticCompositionLocalOf<DtTextStyles> { error("DtTheme is not set up") }

/**
 * Provides the tokens to everything inside. Brief X8b: [fontScale], when given, replaces the system's font scale for the
 * text inside (desktop's "use system font size" off and its "font size in points"); null keeps the system's.
 */
@Composable
fun DtTheme(tokens: DtTokens, fontScale: Float? = null, content: @Composable () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides
            (if (fontScale == null) density else androidx.compose.ui.unit.Density(density.density, fontScale)),
        LocalDtTokens provides tokens,
        // brief P12a: the skin's icon weight for every DtIconImage inside
        app.dtandroid.ui.icons.LocalDtIconWeight provides app.dtandroid.ui.icons.IconWeight.fromKey(tokens.shapes.iconWeight),
        LocalDtTextStyles provides DtTextStyles(tokens),
        content = content,
    )
}

/** Access to the current tokens: `DtTheme.colors.bg`, `DtTheme.sizes.touch`, `DtTheme.type.body`. */
object DtTheme {
    val tokens: DtTokens
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current
    val colors: DtColors
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.colors
    val sizes: DtSizes
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.sizes
    val space: DtSpace
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.space
    val shapes: DtShapes
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.shapes
    val alpha: DtAlpha
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.alpha
    /** brief PUI3a: the l1 layout's tokens */
    val l1: DtL1
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.l1
    /** brief P3e-b: the band editor's tokens */
    val band: DtBand
        @Composable @ReadOnlyComposable get() = LocalDtTokens.current.band
    val type: DtTextStyles
        @Composable @ReadOnlyComposable get() = LocalDtTextStyles.current
}
