// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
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

/** Brief P13a section 1: what of the tutorial was gone through, and from that what is due. */
data class Tutorial(val marks: Map<TutorialPart, TutorialMark> = emptyMap()) {
    operator fun get(part: TutorialPart): TutorialMark? = marks[part]

    /** the setup shows at the next plain launch: it was never finished or skipped */
    val setupDue: Boolean get() = TutorialPart.SETUP !in marks

    /** the lighttable tour starts when the lighttable is shown (the setup comes first) */
    val lighttableTourDue: Boolean get() = !setupDue && TutorialPart.TOUR_LIGHTTABLE !in marks

    /** the darkroom tour starts when the darkroom is shown with a photo loaded (the setup comes first) */
    val darkroomTourDue: Boolean get() = !setupDue && TutorialPart.TOUR_DARKROOM !in marks
}

/**
 * Brief P13a section 1: the tutorial's one store, `settings/tutorial.json`:
 * `{"version": 1, "setup": "done|skipped", "tour_lighttable": "done|skipped", "tour_darkroom": "done|skipped"}`.
 * A missing key, a missing file and a file that cannot be read all mean "never gone through". Written whole and
 * atomically, as [AppSettings]; [file] null keeps it in memory (tests). A write that fails keeps the change for this
 * run (the setup is then shown again at the next start, which is the safe side).
 */
class TutorialStore(private val file: File?) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Tutorial> = _state.asStateFlow()

    private fun load(): Tutorial {
        val f = file?.takeIf { it.isFile } ?: return Tutorial()
        val o = runCatching { Json.parseToJsonElement(f.readText()) as JsonObject }.getOrNull() ?: return Tutorial()
        return Tutorial(TutorialPart.entries.mapNotNull { p ->
            TutorialMark.fromKey((o[p.key] as? JsonPrimitive)?.contentOrNull)?.let { p to it }
        }.toMap())
    }

    @Synchronized
    private fun change(f: (Map<TutorialPart, TutorialMark>) -> Map<TutorialPart, TutorialMark>) {
        val v = Tutorial(f(_state.value.marks))
        _state.value = v
        file?.let { out ->
            runCatching {
                out.parentFile?.mkdirs()
                val tmp = File(out.path + ".tmp")
                tmp.writeText(buildJsonObject {
                    put("version", VERSION)
                    for (p in TutorialPart.entries) v.marks[p]?.let { put(p.key, it.key) }
                }.toString())
                if (!tmp.renameTo(out)) { out.delete(); tmp.renameTo(out) }
            }
        }
    }

    fun set(part: TutorialPart, mark: TutorialMark) = change { it + (part to mark) }

    /** [part] is due again (settings › about › tutorial) */
    fun clear(part: TutorialPart) = change { it - part }

    /**
     * The setup's last step. [tour] true ("show me around"): the setup is done and both tours are due, also when they
     * were gone through before; false ("skip the tour"): the setup is done and both tours are skipped.
     */
    fun finishSetup(tour: Boolean) = change {
        if (tour) it - TutorialPart.TOUR_LIGHTTABLE - TutorialPart.TOUR_DARKROOM + (TutorialPart.SETUP to TutorialMark.DONE)
        else it + (TutorialPart.SETUP to TutorialMark.DONE) + (TutorialPart.TOUR_LIGHTTABLE to TutorialMark.SKIPPED) +
            (TutorialPart.TOUR_DARKROOM to TutorialMark.SKIPPED)
    }

    /** "skip setup": the setup and both tours are skipped (settings › about › tutorial shows each again) */
    fun skipSetup() = change { TutorialPart.entries.associateWith { TutorialMark.SKIPPED } }

    /** The instrumented tests: nothing of the tutorial shows. */
    fun markAllDone() = change { TutorialPart.entries.associateWith { TutorialMark.DONE } }

    companion object { const val VERSION = 1 }
}
