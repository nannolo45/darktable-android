// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.ui.icons

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

/** Draw an icon from the registry, tinted. The only way screens draw icons. */
@Composable
fun DtIconImage(icon: DtIcon, contentDescription: String?, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(icon.drawable(LocalDtIconWeight.current)),
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier.size(size),
    )
}

/**
 * Brief P12a: the stroke weight a skin draws its icons in (token `shape.iconWeight`): regular as the SVG files are
 * drawn, thin (0.6 of the stroke) or bold (1.3). Every icon is generated in all three.
 */
enum class IconWeight(val key: String) {
    REGULAR("regular"), THIN("thin"), BOLD("bold");

    companion object {
        fun fromKey(k: String?): IconWeight = entries.firstOrNull { it.key == k } ?: REGULAR
    }
}

/** Brief P12a: the icon weight in use; DtTheme provides the skin's. */
val LocalDtIconWeight = staticCompositionLocalOf { IconWeight.REGULAR }
