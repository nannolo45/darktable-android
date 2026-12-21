// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.robust.CrashEntry
import app.dtandroid.darkroom.robust.CrashLog
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P4a deliverable 4: Settings › About › crash log. The entries newest first (heading: time, kind, app version;
 * the first lines of the text, all of it after a tap), "copy" (the whole log as text to the clipboard), "clear" (asks
 * first). Stateless apart from which entries are opened and the clear question; the app reads the [CrashLog].
 */
@Composable
fun CrashLogScreen(entries: List<CrashEntry>, onCopy: () -> Unit, onClear: () -> Unit, onBack: () -> Unit) {
    val c = DtTheme.colors
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        DtTopBar(Modifier.padding(start = DtTheme.space.s3)) {
            DtTopBarTitle(AppText.t("crash log"))
            DtTextButton(stringResource(R.string.btn_copy), onCopy, enabled = entries.isNotEmpty(), compact = true)
            DtTextButton(stringResource(R.string.btn_clear), { asking = true }, enabled = entries.isNotEmpty(), compact = true)
            DtTextButton(stringResource(R.string.btn_back), onBack, compact = true)
        }
        Divider()
        if (asking) {
            Column(Modifier.fillMaxWidth().background(c.header).padding(DtTheme.space.page).semantics { contentDescription = "clear question" }) {
                DtText(stringResource(R.string.crash_delete_q, entries.size), DtTheme.type.label, c.textStrong, maxLines = 3)
                Row(Modifier.padding(top = DtTheme.space.s2), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
                    DtTextButton(stringResource(R.string.common_delete), { asking = false; onClear() })
                    DtTextButton(stringResource(R.string.btn_keep), { asking = false })
                }
            }
            Divider()
        }
        DtText(
            stringResource(R.string.crash_note),
            DtTheme.type.small, c.textMuted, Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2), maxLines = 6,
        )
        if (entries.isEmpty()) {
            DtText(AppText.t("no entries"), DtTheme.type.label, c.text,
                Modifier.fillMaxWidth().padding(DtTheme.space.page).semantics { contentDescription = "crash log empty" })
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth().semantics { contentDescription = "crash log entries: ${entries.size}" }) {
                items(entries.asReversed(), key = { "${it.time}-${it.kind}-${it.text.hashCode()}" }) { e -> Entry(e) }
            }
        }
    }
}

@Composable
private fun Entry(e: CrashEntry) {
    val c = DtTheme.colors
    var open by rememberSaveable(e.time, e.kind) { mutableStateOf(false) }
    val lines = e.text.trimEnd().lines()
    Column(
        Modifier.fillMaxWidth().clickable { open = !open }
            .padding(horizontal = DtTheme.space.page, vertical = DtTheme.space.s2),
    ) {
        DtText(CrashLog.heading(e), DtTheme.type.label, c.textStrong, maxLines = 2)
        DtText(
            (if (open) lines else lines.take(PREVIEW_LINES)).joinToString("\n"),
            DtTheme.type.small, c.text, Modifier.fillMaxWidth().padding(top = DtTheme.space.hair),
            maxLines = if (open) Int.MAX_VALUE else PREVIEW_LINES,
        )
        if (!open && lines.size > PREVIEW_LINES) DtText("… ${lines.size - PREVIEW_LINES} more lines", DtTheme.type.small, c.textMuted)
    }
    Divider()
}

private const val PREVIEW_LINES = 6
