// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.DarktableEngine
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.StyleMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/**
 * Brief P8a-2 (follow-up): the lighttable's history-stack and style jobs on photos that are not open: apply a style
 * (append or overwrite, as darktable), discard history, compress history. Each photo gets an engine session of its
 * own (the darkroom's photo is saved and closed first, as the paste job does); the sidecar is written by darktable's
 * writer. A sidecar that fails the version guard is never rewritten (CLAUDE.md rule 4). One job at a time; stop ends it
 * after the photo in hand.
 */
class LighttableBatch internal constructor(private val c: DarkroomController) {
    data class Job(val what: String, val total: Int, val done: Int = 0, val failed: Int = 0, val running: Boolean = true, val message: String? = null) {
        val label: String get() = if (running) "$what · photo ${minOf(done + failed + 1, total)} of $total"
            else message ?: "$what: ${Words.count(done, "photo")}"
        val fraction: Float get() = if (total == 0) 1f else (done + failed).toFloat() / total
    }

    private val _job = MutableStateFlow<Job?>(null)
    val job: StateFlow<Job?> = _job.asStateFlow()

    @Volatile private var stop = false

    fun stop() { stop = true }
    fun dismiss() { if (_job.value?.running != true) _job.value = null }

    /** darktable's "apply" of the styles module on the selection. */
    fun applyStyle(items: List<SeriesItem>, name: String, mode: StyleMode, after: (List<SeriesItem>) -> Unit = {}) =
        run(STYLE_JOB + DtNames.display(name), items, after) { e, it -> e.styleApply(name, mode); e.xmpWrite(it.xmpPath) }

    /** darktable's "compress history" of the history stack module. */
    fun compress(items: List<SeriesItem>, after: (List<SeriesItem>) -> Unit = {}) =
        run("compress history", items, after) { e, it -> e.historyCompress(); e.xmpWrite(it.xmpPath) }

    /**
     * darktable's "discard history": back to the default edit, as a first import shows it; rating, colour labels, tags and
     * the metadata fields stay (read with dtb_metadata_get before, set again after).
     */
    fun discard(items: List<SeriesItem>, after: (List<SeriesItem>) -> Unit = {}) =
        run("discard history", items, after) { e, it ->
            val keep = if (File(it.xmpPath).isFile) e.metadataGet(it.rawPath, it.xmpPath) else null
            e.close()
            e.open(it.rawPath, null)
            e.xmpWrite(it.xmpPath)
            e.close()
            if (keep != null) e.metadataSet(it.rawPath, it.xmpPath, keep)
            e.open(it.rawPath, it.xmpPath)
        }

    private fun run(what: String, items: List<SeriesItem>, after: (List<SeriesItem>) -> Unit,
                    each: suspend (DarktableEngine, SeriesItem) -> Unit): Boolean {
        if (items.isEmpty() || _job.value?.running == true) return false
        stop = false
        _job.value = Job(what, items.size)
        c.launch {
            var done = 0; var failed = 0; var last: String? = null
            val changed = ArrayList<SeriesItem>()
            try {
                c.withPhotoClosed("$what…") { e ->
                    for (it in items) {
                        if (stop) break
                        try {
                            val x = File(it.xmpPath)
                            if (x.isFile && !e.xmpCheck(it.xmpPath).ok) throw EngineException(app.dtandroid.engine.api.EngineError.READ_ONLY, READ_ONLY)
                            e.open(it.rawPath, if (x.isFile) it.xmpPath else null)
                            try { each(e, it) } finally { runCatching { e.close() } }
                            done++; changed += it
                        } catch (x: EngineException) {
                            failed++; last = "${it.fileName}: ${x.message}"
                        }
                        _job.update { j -> j?.copy(done = done, failed = failed) }
                    }
                }
                for (it in changed) c.source?.left(it)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e.message
            }
            val msg = buildString {
                append("$what: ${Words.count(done, "photo")}")
                if (failed > 0) append(" · $failed not changed")
                if (stop) append(" · stopped")
                last?.let { append(" · ").append(it) }
            }
            _job.value = Job(what, items.size, done, failed, running = false, message = msg)
            after(changed)
        }
        return true
    }

    companion object {
        const val READ_ONLY = "edited with a newer darktable or an unknown module: its sidecar is not changed here"

        /** brief P13c-2: how a style job's name starts (the first steps card ticks "apply a style" when one ends) */
        const val STYLE_JOB = "style "
    }
}
