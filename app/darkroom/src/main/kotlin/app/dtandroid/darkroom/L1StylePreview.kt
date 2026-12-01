// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.RenderedImage
import app.dtandroid.engine.api.StyleMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Brief P8b item 4: the l1 styles grid's thumbnails (the open photo rendered with each style) and the preview of a
 * style on the photo with cancel · append · apply.
 *
 * Both apply the style inside a history group (engine-api.md 6.9). A thumbnail cancels the group at once, after a
 * small render, as background work ([DarkroomController.bg]: only while the darkroom is quiet, put back for anything
 * the user does). The preview keeps the group open while its bar shows: cancel ends it without the changes, append
 * keeps them (one undo step), apply ends it and applies the style in overwrite mode (darktable's two modes). A
 * cancelled group leaves no trace in the edit: its history, and (bridge test C60) the style's tag and the change
 * time, are those of before.
 */
class L1StylePreview internal constructor(private val c: DarkroomController) {
    data class State(
        /** the thumbnails ready, by [L1StyleKeys.key] */
        val thumbs: Map<String, RenderedImage> = emptyMap(),
        /** the style shown on the photo with the preview bar; null: none */
        val previewing: String? = null,
        /** a preview is being started or ended */
        val busy: Boolean = false,
        /** ms of the last thumbnail (apply, small render, cancel), for the timings and the tests */
        val lastThumbMs: Long? = null,
        /** ms from the tap to the style applied on the photo's state (the preview render follows) */
        val lastPreviewMs: Long? = null,
        val note: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null
    private val order = ArrayDeque<String>()

    /** The cache key of [style]'s thumbnail for the photo and its edit as they are in [s]. */
    fun key(s: DarkroomState, style: String): String =
        L1StyleKeys.key(style, s.current?.xmpPath ?: "", L1StyleKeys.editHash(s.history.end, s.history.items, s.modules))

    /**
     * Make the thumbnails of [styles] that are missing for the photo's edit now, one after the other in the
     * background; a new request replaces the one before (the grid asks for what it shows).
     */
    fun request(styles: List<String>) {
        job?.cancel()
        val s0 = c.state.value
        if (s0.info == null || s0.readOnly || _state.value.previewing != null) return
        val want = styles.filter { key(s0, it) !in _state.value.thumbs }
        if (want.isEmpty()) return
        job = c.launch {
            for (name in want) {
                val s = c.state.value
                if (s.info == null || s.readOnly || _state.value.previewing != null) return@launch
                val k = key(s, name)
                if (k in _state.value.thumbs) continue
                val t0 = System.nanoTime()
                val img = try {
                    c.bg("style thumbnail") { e -> thumbnail(e, name) }
                } catch (x: EngineException) {
                    null
                } ?: continue
                // the edit may have changed meanwhile: keep the thumbnail only for the state it was made from
                if (key(c.state.value, name) != k) return@launch
                store(k, img, (System.nanoTime() - t0) / 1_000_000)
            }
        }
    }

    private suspend fun thumbnail(e: app.dtandroid.engine.api.DarktableEngine, name: String): RenderedImage? {
        e.historyGroupBegin()
        try {
            e.styleApply(name, StyleMode.APPEND)
            return e.renderPreview(THUMB_PX)
        } finally {
            // also when the render is cancelled for interactive work: the photo goes back at once
            withContext(NonCancellable) { e.historyGroupEnd(false) }
        }
    }

    private fun store(k: String, img: RenderedImage, ms: Long) = _state.update { st ->
        order.remove(k)
        order.addLast(k)
        var thumbs = st.thumbs + (k to img)
        while (order.size > CACHE) thumbs = thumbs - order.removeFirst()
        st.copy(thumbs = thumbs, lastThumbMs = ms)
    }

    /** Stop making thumbnails (the grid left). */
    fun stop() { job?.cancel(); job = null }

    /** Show [name] on the photo with the preview bar; the history is not changed until append or apply. */
    suspend fun preview(name: String) {
        val s = c.state.value
        if (s.info == null || s.readOnly || _state.value.previewing != null || _state.value.busy) return
        stop()
        _state.update { it.copy(busy = true, note = null) }
        val t0 = System.nanoTime()
        var ok = false
        c.engineChange { e ->
            e.historyGroupBegin()
            try {
                e.styleApply(name, StyleMode.APPEND)
                ok = true
            } catch (x: EngineException) {
                withContext(NonCancellable) { e.historyGroupEnd(false) }
                throw x
            }
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        _state.update { it.copy(busy = false, previewing = if (ok) name else null, lastPreviewMs = if (ok) ms else it.lastPreviewMs) }
    }

    /** cancel: the photo as before the preview. */
    suspend fun cancel() = end { e -> e.historyGroupEnd(false) }

    /** append: the style stays, on top of the edit (one undo step). */
    suspend fun append() = end { e ->
        e.historyGroupEnd(true)
        _state.value.previewing?.let { c.stylesPresets.noteApplied(it, StyleMode.APPEND) }
    }

    /** apply: the edit replaced by the style (darktable's overwrite mode; one undo step). */
    suspend fun apply() = end { e ->
        val name = _state.value.previewing
        e.historyGroupEnd(false)
        if (name != null) {
            e.styleApply(name, StyleMode.OVERWRITE)
            c.stylesPresets.noteApplied(name, StyleMode.OVERWRITE)
        }
    }

    private suspend fun end(block: suspend (app.dtandroid.engine.api.DarktableEngine) -> Unit) {
        if (_state.value.previewing == null || _state.value.busy) return
        _state.update { it.copy(busy = true) }
        try {
            c.engineChange { e -> block(e) }
        } finally {
            _state.update { it.copy(busy = false, previewing = null) }
        }
    }

    /** System back, leaving the photo: an open preview is cancelled. False when there was none. */
    fun cancelIfPreviewing(): Boolean {
        if (_state.value.previewing == null) return false
        c.launch { cancel() }
        return true
    }

    companion object {
        /** the thumbnails' longer side, px */
        const val THUMB_PX = 192
        /** thumbnails kept in memory */
        const val CACHE = 240
    }
}
