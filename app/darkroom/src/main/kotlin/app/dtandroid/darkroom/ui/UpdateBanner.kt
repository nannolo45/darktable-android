// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
fun UpdateBanner(text: String, onInstall: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier,
                 news: List<String> = emptyList()) {
    val c = DtTheme.colors
    Column(modifier.fillMaxWidth().background(c.raised).padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s1)
        .semantics { contentDescription = "update banner" }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DtText(text, DtTheme.type.label, c.text, Modifier.weight(1f), maxLines = 3)
            DtTextButton(stringResource(R.string.update_install_short), onInstall, compact = true)
            DtTextButton(stringResource(R.string.update_later), onLater, compact = true)
        }
        // owner, 21 Dec 2026: what the new build brings, a few short lines
        if (news.isNotEmpty()) UpdateNews(news, Modifier.padding(bottom = DtTheme.space.s1))
    }
}

/** Owner, 21 Dec 2026: "what's new:" and one bulleted line per change (the banner and settings › app updates). */
@Composable
fun UpdateNews(news: List<String>, modifier: Modifier = Modifier) {
    val c = DtTheme.colors
    Column(modifier.fillMaxWidth().semantics { contentDescription = "what's new" }, verticalArrangement = Arrangement.spacedBy(DtTheme.space.hair)) {
        DtText(stringResource(R.string.update_news), DtTheme.type.small, c.textMuted, maxLines = 1)
        for (line in news) DtText("• $line", DtTheme.type.small, c.text, maxLines = 2)
    }
}
