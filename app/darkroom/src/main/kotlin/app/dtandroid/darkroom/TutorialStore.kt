// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/** Brief P13a: a part of the tutorial; [key] is its name in `settings/tutorial.json`. */
enum class TutorialPart(val key: String) {
    SETUP("setup"), TOUR_LIGHTTABLE("tour_lighttable"), TOUR_DARKROOM("tour_darkroom")
}

/** Brief P13a: how a part of the tutorial ended; a part that is not in the file was never gone through. */
enum class TutorialMark(val key: String) {
    DONE("done"), SKIPPED("skipped");

    companion object { fun fromKey(k: String?): TutorialMark? = entries.firstOrNull { it.key == k } }
}

/** Brief P13c-2: the walk after the setup's "show me around": under way, or ended. Missing: never started. */
enum class WalkMark(val key: String) {
    RUNNING("running"), DONE("done"), SKIPPED("skipped");

    companion object { fun fromKey(k: String?): WalkMark? = entries.firstOrNull { it.key == k } }
}

/**
 * Brief P13a section 1: what of the tutorial was gone through, and from that what is due. Brief P13c-2: [walk] (the
 * walk after the setup), [at] (the stop each tour was left at: it starts there again), [firstSteps] (what the first
 * steps card has ticked) and [firstStepsCard] (true: shown, false: hidden by the person, null: never offered).
 */
data class Tutorial(
    val marks: Map<TutorialPart, TutorialMark> = emptyMap(),
    val walk: WalkMark? = null,
    val at: Map<TourView, String> = emptyMap(),
    val firstSteps: Set<FirstStep> = emptySet(),
    val firstStepsCard: Boolean? = null,
) {
    operator fun get(part: TutorialPart): TutorialMark? = marks[part]

    /** the setup shows at the next plain launch: it was never finished or skipped */
    val setupDue: Boolean get() = TutorialPart.SETUP !in marks

    /** the lighttable tour starts when the lighttable is shown (the setup comes first) */
    val lighttableTourDue: Boolean get() = !setupDue && TutorialPart.TOUR_LIGHTTABLE !in marks

    /** the darkroom tour starts when the darkroom is shown with a photo loaded (the setup comes first) */
    val darkroomTourDue: Boolean get() = !setupDue && TutorialPart.TOUR_DARKROOM !in marks

    /** brief P13c-2: the tours are the walk's (they end with action stops) */
    val walking: Boolean get() = !setupDue && walk == WalkMark.RUNNING

    /** brief P13c-2: the walk's closing card is due: both tours ended while the walk was under way */
    val closingDue: Boolean get() = walking && TutorialPart.TOUR_LIGHTTABLE in marks && TutorialPart.TOUR_DARKROOM in marks

    /** brief P13c-2: the first steps card shows on the lighttable: offered, not hidden, not all done, the walk not under way */
    val firstStepsShown: Boolean get() = !setupDue && firstStepsCard == true && !walking && !firstSteps.containsAll(FirstStep.entries)

    /**
     * Brief P13c-2: [e] happened. The first steps card ticks what it names; a tour that is not running and was left at an
     * action stop waiting for [e] goes on at the stop after it, or is done when it was its last ([advance] false: only
     * the ticks, the running tour advanced itself).
     */
    fun after(e: TourEvent, advance: Boolean = true): Tutorial {
        var t = FirstStep.of(e)?.let { if (setupDue) null else copy(firstSteps = firstSteps + it) } ?: this
        if (!advance) return t
        for ((v, id) in at) {
            if (WalkStops.waits[id] != e || v.part in t.marks) continue
            val next = WalkStops.after[id]
            t = if (next == null) t.copy(marks = t.marks + (v.part to TutorialMark.DONE), at = t.at - v) else t.copy(at = t.at + (v to next))
        }
        return t
    }
}

/**
 * Brief P13a section 1: the tutorial's one store, `settings/tutorial.json`:
 * `{"version": 1, "setup": "done|skipped", "tour_lighttable": "done|skipped", "tour_darkroom": "done|skipped"}`; brief
 * P13c-2 adds `"walk": "running|done|skipped"`, `"stop_at": {"lighttable": "<stop id>", "darkroom": "<stop id>"}`,
 * `"first_steps": ["open", "edit", ...]` and `"first_steps_card": "shown|hidden"`. Keys it does not know (a newer app's)
 * are kept as they are when it writes. A missing key, a missing file and a file that cannot be read all mean "never gone
 * through". Written whole and atomically, as [AppSettings]; [file] null keeps it in memory (tests). A write that fails
 * keeps the change for this run (the setup is then shown again at the next start, which is the safe side).
 */
class TutorialStore(private val file: File?) {
    /** what the file holds that this store does not know, written back unchanged */
    private var unknown: Map<String, JsonElement> = emptyMap()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Tutorial> = _state.asStateFlow()

    private fun load(): Tutorial {
        val f = file?.takeIf { it.isFile } ?: return Tutorial()
        val o = runCatching { Json.parseToJsonElement(f.readText()) as JsonObject }.getOrNull() ?: return Tutorial()
        fun str(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        unknown = o.filterKeys { it !in KNOWN }
        return Tutorial(
            marks = TutorialPart.entries.mapNotNull { p -> TutorialMark.fromKey(str(p.key))?.let { p to it } }.toMap(),
            walk = WalkMark.fromKey(str(WALK)),
            at = (o[STOP_AT] as? JsonObject)?.let { a ->
                TourView.entries.mapNotNull { v -> (a[v.key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { v to it } }.toMap()
            } ?: emptyMap(),
            firstSteps = (o[FIRST_STEPS] as? JsonArray)?.mapNotNull { FirstStep.fromKey((it as? JsonPrimitive)?.contentOrNull) }?.toSet() ?: emptySet(),
            firstStepsCard = when (str(FIRST_STEPS_CARD)) { SHOWN -> true; HIDDEN -> false; else -> null },
        )
    }

    @Synchronized
    private fun change(f: (Tutorial) -> Tutorial) {
        val old = _state.value
        val v = f(old)
        if (v == old) return
        _state.value = v
        file?.let { out ->
            runCatching {
                out.parentFile?.mkdirs()
                val tmp = File(out.path + ".tmp")
                tmp.writeText(buildJsonObject {
                    put("version", VERSION)
                    for (p in TutorialPart.entries) v.marks[p]?.let { put(p.key, it.key) }
                    v.walk?.let { put(WALK, it.key) }
                    if (v.at.isNotEmpty()) put(STOP_AT, buildJsonObject { for ((view, id) in v.at) put(view.key, id) })
                    if (v.firstSteps.isNotEmpty()) put(FIRST_STEPS, JsonArray(FirstStep.entries.filter { it in v.firstSteps }.map { JsonPrimitive(it.key) }))
                    v.firstStepsCard?.let { put(FIRST_STEPS_CARD, if (it) SHOWN else HIDDEN) }
                    for ((k, e) in unknown) put(k, e)
                }.toString())
                if (!tmp.renameTo(out)) { out.delete(); tmp.renameTo(out) }
            }
        }
    }

    private fun marks(f: (Map<TutorialPart, TutorialMark>) -> Map<TutorialPart, TutorialMark>) = change { t ->
        val m = f(t.marks)
        // a tour that ended, or is due again, starts from its first stop
        t.copy(marks = m, at = t.at.filterKeys { v -> m[v.part] == null && t.marks[v.part] == null })
    }

    fun set(part: TutorialPart, mark: TutorialMark) = marks { it + (part to mark) }

    /** [part] is due again (settings › about › tutorial) */
    fun clear(part: TutorialPart) = marks { it - part }

    /**
     * The setup's last step. [tour] true ("show me around"): the setup is done, both tours are due, also when they were
     * gone through before, and they are the walk's; false ("skip the tour"): the setup is done and both tours are
     * skipped. Either way the first steps card is offered (brief P13c-2) unless the person hid it before.
     */
    fun finishSetup(tour: Boolean) = change { t ->
        val card = t.firstStepsCard ?: true
        if (tour) t.copy(
            marks = t.marks - TutorialPart.TOUR_LIGHTTABLE - TutorialPart.TOUR_DARKROOM + (TutorialPart.SETUP to TutorialMark.DONE),
            walk = WalkMark.RUNNING, at = emptyMap(), firstStepsCard = card,
        )
        else t.copy(
            marks = t.marks + (TutorialPart.SETUP to TutorialMark.DONE) + (TutorialPart.TOUR_LIGHTTABLE to TutorialMark.SKIPPED) +
                (TutorialPart.TOUR_DARKROOM to TutorialMark.SKIPPED),
            walk = if (t.walk == WalkMark.RUNNING) WalkMark.SKIPPED else t.walk, at = emptyMap(), firstStepsCard = card,
        )
    }

    /** "skip setup": the setup and both tours are skipped (settings › about › tutorial shows each again) */
    fun skipSetup() = change { t ->
        t.copy(marks = TutorialPart.entries.associateWith { TutorialMark.SKIPPED }, at = emptyMap(),
            walk = if (t.walk == WalkMark.RUNNING) WalkMark.SKIPPED else t.walk)
    }

    /** The instrumented tests: nothing of the tutorial shows (no walk, no first steps card). */
    fun markAllDone() = change { t ->
        t.copy(marks = TutorialPart.entries.associateWith { TutorialMark.DONE }, at = emptyMap(), walk = WalkMark.DONE, firstStepsCard = false)
    }

    /** Brief P13c-2: the stop a running tour of [view] shows now: it starts there again if left in the middle. */
    fun at(view: TourView, stop: String) = change { t -> if (view.part in t.marks) t else t.copy(at = t.at + (view to stop)) }

    /** Brief P13c-2: [e] happened (see [Tutorial.after]). */
    fun event(e: TourEvent, advance: Boolean = true) = change { it.after(e, advance) }

    /** Brief P13c-2: "skip the tour" during the walk: the walk ends, both tours are skipped where not ended. */
    fun skipWalk() = change { t ->
        t.copy(marks = t.marks + listOf(TutorialPart.TOUR_LIGHTTABLE, TutorialPart.TOUR_DARKROOM).filter { it !in t.marks }.associateWith { TutorialMark.SKIPPED },
            at = emptyMap(), walk = WalkMark.SKIPPED)
    }

    /** Brief P13c-2: the closing card's button: the walk is done. */
    fun endWalk() = change { t -> t.copy(walk = WalkMark.DONE) }

    /**
     * Brief P13c-2: the first steps card's "hide" (false) and settings' "show the first steps card" (true; a card whose
     * steps were all done starts again with none ticked).
     */
    fun showFirstSteps(on: Boolean) = change { t ->
        t.copy(firstStepsCard = on, firstSteps = if (on && t.firstSteps.containsAll(FirstStep.entries)) emptySet() else t.firstSteps)
    }

    companion object {
        const val VERSION = 1
        private const val WALK = "walk"
        private const val STOP_AT = "stop_at"
        private const val FIRST_STEPS = "first_steps"
        private const val FIRST_STEPS_CARD = "first_steps_card"
        private const val SHOWN = "shown"
        private const val HIDDEN = "hidden"
        private val KNOWN = setOf("version", WALK, STOP_AT, FIRST_STEPS, FIRST_STEPS_CARD) + TutorialPart.entries.map { it.key }
    }
}
