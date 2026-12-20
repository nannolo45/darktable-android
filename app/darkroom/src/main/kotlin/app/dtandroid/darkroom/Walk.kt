// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/*
 * Brief P13c-2: the guided walk after the setup's "show me around". The lighttable's and the darkroom's tours become
 * one walk with action stops: a stop that waits for the person to do something ([TourStop.waitFor]) instead of a
 * "next" button. The app reports what it sees happen ([TourEvent]); the running tour advances when its stop waits for
 * that event, and a tour that is not running (its screen was left) has its saved position moved on by the tutorial's
 * store ([TutorialStore.event]). The same events tick the first steps card ([FirstStep]).
 */

/** What the app reports to the walk and to the first steps card. */
enum class TourEvent {
    /** the darkroom shows a photo */
    DARKROOM_OPENED,
    /** an edit was made on the open photo (a history item added) */
    EDITED,
    /** undo took an edit back */
    UNDONE,
    /** an export ended with at least one picture written */
    EXPORTED,
    /** the lighttable shows */
    LIGHTTABLE_SHOWN,
    /** the library holds at least one photo */
    PHOTOS_PRESENT,
    /** not a stop's: the first steps card's "see the original" (the darkroom shows the unedited picture) */
    ORIGINAL_SHOWN,
    /** not a stop's: the first steps card's "apply a style" */
    STYLE_APPLIED,
}

/** The walk's action stops: their ids, what each waits for and the stop after it, also while its tour is not running. */
object WalkStops {
    /** lighttable, no photo yet: the way to add a folder (and the sample photo) */
    const val ADD = "lt.add"
    /** lighttable, the last stop: open a photo */
    const val OPEN = "lt.open"
    /** darkroom: move a slider */
    const val TRY = "dr.try"
    const val UNDO = "dr.undo"
    const val EXPORT = "dr.try.export"
    /** darkroom, the last stop: back to the lighttable */
    const val BACK = "dr.back"

    /** what each action stop waits for */
    val waits: Map<String, TourEvent> = mapOf(
        ADD to TourEvent.PHOTOS_PRESENT, OPEN to TourEvent.DARKROOM_OPENED, TRY to TourEvent.EDITED,
        UNDO to TourEvent.UNDONE, EXPORT to TourEvent.EXPORTED, BACK to TourEvent.LIGHTTABLE_SHOWN,
    )

    /**
     * The stop that follows an action stop once its event happened while its tour was not running; null: it was its
     * tour's last stop (the tour is done). After [ADD] the lighttable's tour goes on at its first stop.
     */
    val after: Map<String, String?> = mapOf(
        ADD to "lt.views", OPEN to null, TRY to UNDO, UNDO to EXPORT, EXPORT to BACK, BACK to null,
    )

    /** action stops that also show "next" (the person may go on without doing it) */
    val optional: Set<String> = setOf(UNDO, EXPORT)
}

/**
 * Brief P13c-2: the first steps card on the lighttable: things to try, each ticked when the app sees it done. [key] is
 * its name in `settings/tutorial.json`; [event] what ticks it; [title] and [where] its two lines ([whereL1] in the
 * modern and soft themes' phone darkroom, where the buttons differ).
 */
enum class FirstStep(val key: String, val event: TourEvent, val title: Int, val where: Int, val whereL1: Int = where) {
    OPEN("open", TourEvent.DARKROOM_OPENED, R.string.fs_open, R.string.fs_open_where),
    EDIT("edit", TourEvent.EDITED, R.string.fs_edit, R.string.fs_edit_where),
    ORIGINAL("original", TourEvent.ORIGINAL_SHOWN, R.string.fs_original, R.string.fs_original_where, R.string.fs_original_where_l1),
    EXPORT("export", TourEvent.EXPORTED, R.string.fs_export, R.string.fs_export_where, R.string.fs_export_where_l1),
    STYLE("style", TourEvent.STYLE_APPLIED, R.string.fs_style, R.string.fs_style_where, R.string.fs_style_where_l1);

    companion object {
        fun fromKey(k: String?): FirstStep? = entries.firstOrNull { it.key == k }
        fun of(e: TourEvent): FirstStep? = entries.firstOrNull { it.event == e }
    }
}

/**
 * What the darkroom shows, as far as the walk's events go: which photo ([photo], null: none), whether it is still
 * opening, its history (end and length), what undo and redo can do, and whether the original is shown.
 */
data class EditMark(
    val photo: String?,
    val loading: Boolean,
    val historyEnd: Int,
    val historySize: Int,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val original: Boolean,
) {
    private val ready: Boolean get() = photo != null && !loading

    /**
     * The events between [before] and this (pure, unit tested). Nothing while a photo opens or when the photo changed:
     * the history a photo opens with is not an edit. An edit leaves nothing to redo; undo leaves something to redo.
     */
    fun eventsSince(before: EditMark?): Set<TourEvent> {
        if (before == null || !ready || !before.ready || before.photo != photo) return emptySet()
        val out = HashSet<TourEvent>()
        val changed = historyEnd != before.historyEnd || historySize != before.historySize
        if (changed && canUndo && !canRedo) out += TourEvent.EDITED
        if (canRedo && (changed || !before.canRedo)) out += TourEvent.UNDONE
        if (original && !before.original) out += TourEvent.ORIGINAL_SHOWN
        return out
    }
}

/** An export that ended between [before] and [after] with at least one picture written. */
fun exportEnded(before: ExportJob?, after: ExportJob?): Boolean =
    after != null && after.phase == ExportPhase.DONE && after.finished > 0 && (before == null || before.phase != ExportPhase.DONE || before != after)

/** A lighttable style job that ended between [before] and [after] with at least one photo done. */
fun styleJobEnded(before: LighttableBatch.Job?, after: LighttableBatch.Job?): Boolean =
    after != null && !after.running && after.done > 0 && after.what.startsWith(LighttableBatch.STYLE_JOB) && before != after
