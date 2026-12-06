// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import app.dtandroid.schema.Dt10n
import androidx.compose.ui.res.stringResource
import app.dtandroid.darkroom.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import app.dtandroid.library.ImportNaming
import app.dtandroid.library.ImportParams
import app.dtandroid.ui.theme.DtTheme
import java.time.LocalDateTime

/**
 * Brief P9l: import's "parameters…" sheet. Desktop keeps these in the import dialog's collapsible "parameters" and
 * "naming rules" parts: initial rating, apply metadata (title, description, creator, publisher, rights, tags), and the
 * naming rules of copy & import (import job, override today's date, film roll name, keep original filename, file naming
 * pattern). Every change is stored at once and applies to photos that come into the library from then on.
 */
@Composable
internal fun BoxScope.ImportParametersSheet(p: ImportParams, onChange: (ImportParams) -> Unit, onClose: () -> Unit, maxWidth: androidx.compose.ui.unit.Dp?) {
    Sheet(stringResource(R.string.imp_title), onClose, maxWidth) {
        DtSubHeading(Dt10n.tr("initial rating"))
        Row(Modifier.fillMaxWidth().semantics { contentDescription = "initial rating" }, horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            for (n in 0..5) DtTextButton(n.toString(), { onChange(p.copy(initialRating = n)) }, Modifier.weight(1f).semantics { contentDescription = "initial rating $n" },
                selected = p.initialRating == n, compact = true)
        }
        DtNote(stringResource(R.string.imp_rating_note))

        DtSubHeading(Dt10n.tr("metadata"))
        ToggleControl(Dt10n.tr("apply metadata"), p.applyMetadata, true) { onChange(p.copy(applyMetadata = !p.applyMetadata)) }
        if (p.applyMetadata) {
            ParamField(Dt10n.tr("title"), p.title) { onChange(p.copy(title = it)) }
            ParamField(Dt10n.tr("description"), p.description) { onChange(p.copy(description = it)) }
            ParamField(Dt10n.tr("creator"), p.creator) { onChange(p.copy(creator = it)) }
            ParamField(Dt10n.tr("publisher"), p.publisher) { onChange(p.copy(publisher = it)) }
            ParamField(Dt10n.tr("rights"), p.rights) { onChange(p.copy(rights = it)) }
            ParamField(Dt10n.tr("tags"), p.tags) { onChange(p.copy(tags = it)) }
            DtNote(stringResource(R.string.imp_tags_note))
        }
        DtNote(stringResource(R.string.imp_written_note))

        DtSubHeading(stringResource(R.string.imp_naming_heading))
        ParamField(Dt10n.tr("import job"), p.jobName) { onChange(p.copy(jobName = it)) }
        ToggleControl(Dt10n.tr("override today's date"), p.overrideDate, true) { onChange(p.copy(overrideDate = !p.overrideDate)) }
        if (p.overrideDate) ParamField(stringResource(R.string.imp_date_time), p.overrideDateText, "2026-12-06 14:30:00") { onChange(p.copy(overrideDateText = it)) }
        ParamField(stringResource(R.string.imp_film_roll_name), p.filmRollPattern) { onChange(p.copy(filmRollPattern = it)) }
        ToggleControl(Dt10n.tr("keep original filename"), p.keepOriginalName, true) { onChange(p.copy(keepOriginalName = !p.keepOriginalName)) }
        if (!p.keepOriginalName) ParamField(Dt10n.tr("file naming pattern"), p.filePattern) { onChange(p.copy(filePattern = it)) }

        val example = remember(p) { example(p) }
        DtNote(stringResource(R.string.imp_copy_lands, example))
        val unknown = remember(p.filmRollPattern, p.filePattern, p.keepOriginalName) {
            ImportNaming.unknownIn(p.filmRollPattern) + if (p.keepOriginalName) emptySet() else ImportNaming.unknownIn(p.filePattern)
        }
        if (unknown.isNotEmpty()) DtNote(stringResource(R.string.imp_unknown, unknown.joinToString(", ") { "\$($it)" }))
        p.problem()?.let { DtNote(it) }
        DtNote("Variables: \$(YEAR) \$(MONTH) \$(DAY) \$(HOUR) \$(MINUTE) \$(SECOND) \$(JOBCODE) \$(SEQUENCE) \$(FILE_NAME) \$(FILE_EXTENSION) \$(EXIF.YEAR) and the other EXIF dates, \$(EXIF.ISO) \$(EXIF.MODEL) \$(EXIF.LENS). The base folder is the app's own copy folder.")
    }
}

private fun example(p: ImportParams): String {
    val c = ImportNaming.Context(ImportNaming.today(p, LocalDateTime.now()), jobcode = p.jobName.ifBlank { ImportParams.DEFAULT_JOB }, sequence = 1, fileName = "IMG_0042.CR2")
    return ImportNaming.rollFolder(p.filmRollPattern, c) + "/" + ImportNaming.fileName(p, c, 0)
}

/** A label over a one-line text field in the sheet's look; every edit goes to [onChange]. */
@Composable
private fun ParamField(label: String, value: String, hint: String = "", onChange: (String) -> Unit) {
    val c = DtTheme.colors
    var text by remember { mutableStateOf(value) }
    DtText(label, DtTheme.type.small, c.textMuted, Modifier.padding(top = DtTheme.space.s1))
    Box(
        Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it; onChange(it) },
            singleLine = true,
            textStyle = DtTheme.type.body.copy(color = c.textBright),
            cursorBrush = SolidColor(c.textBright),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner -> if (text.isEmpty() && hint.isNotEmpty()) DtText(hint, DtTheme.type.body, c.textDisabled); inner() },
        )
    }
}
