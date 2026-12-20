// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.R
import app.dtandroid.ui.theme.DtTheme

/**
 * Owner, 20 Dec 2026: the check when the app opens found a newer build on GitHub: "install" / "later" (the same row as
 * the lighttable's "photos arrived" banner). [text] is the whole line.
 */
@Composable
fun UpdateBanner(text: String, onInstall: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Row(modifier.fillMaxWidth().background(c.raised).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "update banner" }, verticalAlignment = Alignment.CenterVertically) {
        DtText(text, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 3)
        DtTextButton(stringResource(R.string.update_install_short), onInstall, compact = true)
        DtTextButton(stringResource(R.string.update_later), onLater, compact = true)
    }
}
