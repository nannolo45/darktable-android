// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Brief P9l: the import module's parameters written to the photos that came into the library without a sidecar
 * ([ImportApply]): one background job at a time, with progress and stop. A folder can hold thousands of photos, so each
 * photo is a piece of background work of its own ([DarkroomController.bg]): the darkroom stays usable, a photo in hand
 * is put back when the user works, and nothing is opened (dtb_metadata_set needs no session). A photo that got a
 * sidecar meanwhile is left as it is. Jobs asked while one runs wait for it.
 */
class ImportJob internal constructor(private val c: DarkroomController) {
    data class Job(val total: Int, val done: Int = 0, val failed: Int = 0, val running: Boolean = true, val message: String? = null) {
        val label: String get() = if (running) "import parameters · photo ${minOf(done + failed + 1, total)} of $total"
            else message ?: "import parameters: ${Words.count(done, "photo")}"
        val fraction: Float get() = if (total == 0) 1f else (done + failed).toFloat() / total
    }

    private val _job = MutableStateFlow<Job?>(null)
    val job: StateFlow<Job?> = _job.asStateFlow()

    @Volatile private var stop = false
    private val queue = java.util.concurrent.ConcurrentLinkedQueue<Batch>()
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    private class Batch(val items: List<SeriesItem>, val values: (SeriesItem) -> JsonObject?, val after: (written: List<SeriesItem>, all: List<SeriesItem>) -> Unit)

    fun stop() { stop = true }
    fun dismiss() { if (_job.value?.running != true) _job.value = null }

    /**
     * Write [values] of each of [items] to its sidecar (a photo whose values are null, or that has a sidecar, is skipped).
     * [after] gets the photos written and all those asked, once the batch has ended (also when stopped or failed).
     */
    fun submit(items: List<SeriesItem>, values: (SeriesItem) -> JsonObject?, after: (written: List<SeriesItem>, all: List<SeriesItem>) -> Unit = { _, _ -> }) {
        if (items.isEmpty()) return
        queue.add(Batch(items, values, after))
        if (running.compareAndSet(false, true)) c.launch { drain() }
    }

    private suspend fun drain() {
        try {
            while (true) {
                val b = queue.poll() ?: break
                runBatch(b)
            }
        } finally {
            running.set(false)
            // a batch added between the last poll and the flag
            if (queue.isNotEmpty() && running.compareAndSet(false, true)) c.launch { drain() }
        }
    }

    private suspend fun runBatch(b: Batch) {
        stop = false
        var done = 0; var failed = 0; var last: String? = null
        val written = ArrayList<SeriesItem>()
        _job.value = Job(b.items.size)
        try {
            for (it in b.items) {
                if (stop) break
                try {
                    val v = b.values(it)
                    val x = File(it.xmpPath)
                    if (v != null && !x.isFile) {
                        c.bg("import parameters on ${it.fileName}") { e ->
                            x.parentFile?.mkdirs()
                            e.metadataSet(it.rawPath, it.xmpPath, v)
                        }
                        written += it
                    }
                    done++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: app.dtandroid.engine.api.EngineException) {
                    failed++; last = "${it.fileName}: ${e.message}"
                }
                _job.update { j -> j?.copy(done = done, failed = failed) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            last = e.message
        }
        val msg = buildString {
            append("import parameters: ${Words.count(written.size, "photo")}")
            if (failed > 0) append(" · $failed not changed")
            if (stop) append(" · stopped")
            last?.let { append(" · ").append(it) }
        }
        _job.value = Job(b.items.size, done, failed, running = false, message = msg)
        runCatching { b.after(written, b.items) }
    }
}
