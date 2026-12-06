// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import app.dtandroid.sidecars.UiWords

/**
 * Brief P9l: the import module's "parameters" (desktop keeps them in the import dialog's "parameters" and "naming rules"
 * parts; the keys are darktable's: `ui_last/import_initial_rating`, `ui_last/import_apply_metadata` with its fields and
 * tags, `ui_last/import_jobcode`, `session/sub_directory_pattern`, `session/use_filename`, `session/filename_pattern`).
 * Every value applies to photos that come into the library from now on; photos already in it never change.
 */
data class ImportParams(
    /** desktop "initial rating" (0 to 5, default 1): for a new photo without a sidecar */
    val initialRating: Int = DEFAULT_INITIAL_RATING,
    /** desktop "apply metadata": the fields below are written once to each new photo that has no sidecar */
    val applyMetadata: Boolean = false,
    val title: String = "",
    val description: String = "",
    val creator: String = "",
    val publisher: String = "",
    val rights: String = "",
    /** desktop "tags": comma separated, a|b|c for a hierarchy */
    val tags: String = "",
    /** copy & import: desktop "import job" (the $(JOBCODE) of the patterns) */
    val jobName: String = DEFAULT_JOB,
    /** copy & import: desktop "override today's date": the date of [overrideDateText] stands for today in the patterns */
    val overrideDate: Boolean = false,
    val overrideDateText: String = "",
    /** copy & import: desktop's `session/sub_directory_pattern` (the film roll's name) */
    val filmRollPattern: String = DEFAULT_FILM_ROLL_PATTERN,
    /** copy & import: desktop's `session/use_filename`; on here (desktop: off) because the app kept original names until now */
    val keepOriginalName: Boolean = true,
    /** copy & import: desktop's `session/filename_pattern`; used when [keepOriginalName] is off */
    val filePattern: String = DEFAULT_FILE_PATTERN,
) {
    /** the tags of [tags] as names (blank entries and duplicates left out) */
    fun tagList(): List<String> = tags.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** why a value cannot be used (null = all usable); shown in the parameters sheet */
    fun problem(): String? = when {
        initialRating !in 0..5 -> UiWords.t("the initial rating is 0 to 5 stars")
        applyMetadata && tagList().any { it == "darktable" || it.startsWith("darktable|") } -> UiWords.t("tags starting with \"darktable|\" are darktable's own")
        overrideDate && ImportNaming.parseDate(overrideDateText) == null -> UiWords.t("the date is not usable: write it as 2026-12-06 14:30:00")
        else -> null
    }

    companion object {
        const val DEFAULT_INITIAL_RATING = 1
        const val DEFAULT_JOB = "no_name"
        const val DEFAULT_FILM_ROLL_PATTERN = "\$(YEAR)\$(MONTH)\$(DAY)_\$(JOBCODE)"
        const val DEFAULT_FILE_PATTERN = "\$(YEAR)\$(MONTH)\$(DAY)_\$(SEQUENCE).\$(FILE_EXTENSION)"
    }
}
