// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.speed

import app.dtandroid.engine.api.DarktableEngine
import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.ParamValue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min

/**
 * Brief P4b deliverable 2: Settings › processing › "measure speed". A fixed sequence on the public test RAW
 * ([TestRaw]), so numbers from different phones and app versions compare: two edits (darktable's default edit, and a
 * heavier one: [HEAVY]), two views (the whole photo fitted into [FIT_W] x [FIT_H], and a [REGION] x [REGION] region at
 * 100 %), on the CPU and, when the GPU is on, on the GPU; [RUNS] runs each after a small exposure change (the time a
 * slider move costs: darktable recomputes the modules from exposure on), plus the first render after opening (RAW
 * decode included). The edit lives only in the engine's memory; nothing is written. The result is text the owner can
 * copy; nothing is sent.
 */
class SpeedBenchmark(
    private val engine: DarktableEngine,
    private val testRaw: String,
    /** run the GPU half too (the setting is on and its check passed) */
    private val gpu: Boolean,
    /** lines that describe the device and app, put first (no phone model unless the caller adds it) */
    private val header: List<String> = emptyList(),
    /** brief P4e: one more (untimed) render per case with darktable's per-module log caught ([PerfLog]) */
    private val trace: Boolean = gpu,
    /** brief P6h item 6: also diffuse or sharpen alone, on the CPU, with the app's threads and with [ThreadsCheck.many] */
    private val threadsCheck: ThreadsCheck? = null,
) {
    /**
     * Brief P6h item 6: PLAN 2 pins the engine to the fast cores (as many threads as fast cores) because 8 threads were
     * slower at G0; diffuse or sharpen is the slowest module, so the owner can measure it again on the phone. [pinned]:
     * the CPUs the app pins the engine to now (empty: not pinned); [many] threads on every CPU the app may use for the
     * second half. The app's setting is put back afterwards; the default is not changed.
     */
    class ThreadsCheck(val pinned: List<Int>, val many: Int = 8)

    data class Row(val device: String, val edit: String, val view: String, val firstMs: Long, val runsMs: List<Long>, val ranOn: String,
                   /** brief P4e: the per-module table of one render after an exposure change; null = not traced */
                   val perf: String? = null) {
        val medianMs: Long get() = runsMs.sorted()[runsMs.size / 2]
    }

    class Result(val rows: List<Row>, val text: String, val notes: List<String>) {
        /** brief P4e: the per-module tables, for "copy GPU details" too */
        val perf: String get() = rows.mapNotNull { it.perf }.joinToString("")
    }

    suspend fun run(progress: (String) -> Unit = {}): Result {
        val rows = ArrayList<Row>()
        val notes = ArrayList<String>()
        val devices = if (gpu) listOf("cpu", "gpu") else listOf("cpu")
        try {
            for (d in devices) {
                setGpu(d == "gpu", notes)
                for (edit in listOf("default", "heavy")) {
                    for (view in listOf("fit", "100%")) {
                        progress("$d, $edit edit, $view")
                        rows += measure(d, edit, view, notes)
                    }
                }
            }
            threadsCheck?.let { tc ->
                setGpu(false, notes)
                // the app's threads (pinned to the fast cores, or unpinned), then [many] threads on every CPU
                for (many in listOf(false, true)) {
                    if (many) { engine.setThreadCpus(emptyList()); engine.setThreads(tc.many) }
                    val n = engine.engineInfo().threads
                    val label = "cpu ${n}t" + if (!many && tc.pinned.isNotEmpty()) " pinned" else ""
                    for (view in listOf("fit", "100%")) {
                        progress("$label, diffuse, $view")
                        rows += measure(label, "diffuse", view, notes)
                    }
                }
            }
        } finally {
            // brief P6h: the app's threads and pinning back
            threadsCheck?.let { tc ->
                runCatching {
                    if (tc.pinned.isEmpty()) { engine.setThreads(0) }
                    else { engine.setThreads(tc.pinned.size); engine.setThreadCpus(tc.pinned) }
                }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            }
            runCatching { engine.close() }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            // the GPU as the setting says
            if (gpu) runCatching { engine.openclSet(true) }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        }
        return Result(rows, format(rows, notes), notes)
    }

    private suspend fun setGpu(on: Boolean, notes: MutableList<String>) {
        try { engine.openclSet(on) } catch (e: EngineException) {
            if (on) throw e
            // an engine without OpenCL renders on the CPU anyway
        }
    }

    private suspend fun measure(device: String, edit: String, view: String, notes: MutableList<String>): Row {
        runCatching { engine.close() }.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        engine.cacheDrop()
        engine.open(testRaw, null)
        if (edit == "heavy") heavy()
        if (edit == "diffuse") heavy(listOf("diffuse"))
        val info = engine.imageInfo()
        val fit = min(FIT_W.toDouble() / info.width, FIT_H.toDouble() / info.height)
        val fs = engine.renderSize(fit)
        val rw = min(REGION, info.width); val rh = min(REGION, info.height)
        suspend fun render() {
            if (view == "fit") engine.renderRegion(0, 0, fs.w, fs.h, fit)
            else engine.renderRegion((info.width - rw) / 2, (info.height - rh) / 2, rw, rh, 1.0)
        }
        val first = timed { render() }
        val exp0 = (engine.modules().firstOrNull { it.op == "exposure" && it.priority == 0 }?.params?.get("exposure") as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val runs = (1..RUNS).map { i ->
            engine.paramSet("exposure", 0, "exposure", ParamValue.of(exp0 + i * EXPOSURE_STEP))
            engine.historySeal()
            timed { render() }
        }
        val ranOn = (engine.openclInfo().lastRender.takeIf { it != "none" } ?: "cpu").let { if (it == "cpu" && device.startsWith("cpu")) device else it }
        if (device == "gpu" && ranOn != "gpu") notes += "$edit, $view: asked for the GPU, ran as \"$ranOn\""
        // brief P4e: one more render after an exposure change, not timed, with darktable's per-module log caught
        val perf = if (!trace) null else {
            engine.paramSet("exposure", 0, "exposure", ParamValue.of(exp0 + (RUNS + 1) * EXPOSURE_STEP))
            engine.historySeal()
            engine.renderTrace(arm = true)
            val ms = timed { render() }
            PerfLog.table("$device $edit $view (one render after an exposure change, $ms ms with the log on)", engine.renderTrace(arm = false))
        }
        engine.close()
        return Row(device, edit, view, first, runs, ranOn, perf)
    }

    /**
     * The heavier edit: diffuse or sharpen with the parameters of darktable's preset "lens deblur | medium" (iop/diffuse.c
     * init_presets; set as parameters, so the edit is the same whatever presets the phone's database holds), local
     * contrast, color calibration and sigmoid with their defaults.
     */
    private suspend fun heavy(ops: List<String> = HEAVY) {
        // brief P4c: darktable's built-in preset by the name desktop shows (stored as "_builtin_lens deblur | medium");
        // its parameters directly only if this engine has no such preset
        val stored = app.dtandroid.darkroom.DtNames.storedName(engine.presets("diffuse", 0).filter { it.builtin && it.usable }.map { it.name }, HEAVY_DIFFUSE_PRESET)
        if (stored != null) engine.presetApply("diffuse", 0, stored)
        else engine.paramsSet("diffuse", 0, HEAVY_DIFFUSE)
        engine.setEnabled("diffuse", 0, true)
        for (op in ops.drop(1)) engine.setEnabled(op, 0, true)
        engine.historySeal()
    }

    private inline fun timed(block: () -> Unit): Long {
        val t0 = System.nanoTime()
        block()
        return (System.nanoTime() - t0) / 1_000_000
    }

    private fun format(rows: List<Row>, notes: List<String>): String = buildString {
        append("dt-android speed (brief P4b): public test RAW mire1.cr2 (darktable-tests), measured on this device\n")
        for (h in header) append(h).append('\n')
        append("fit = whole photo in $FIT_W x $FIT_H; 100% = $REGION x $REGION at 100 %; heavy = default + ${HEAVY.joinToString(" + ")} (diffuse as its preset \"lens deblur | medium\")\n")
        append("times in ms: first render after opening (RAW decode included) | $RUNS renders after an exposure change | median\n")
        if (threadsCheck != null) append("diffuse = default + diffuse or sharpen alone (preset \"lens deblur | medium\"), CPU, with the app's threads, then ${threadsCheck.many} threads on every CPU (brief P6h)\n")
        for (r in rows) {
            append(String.format(Locale.ROOT, "%-3s %-7s %-4s first %6d | %s | median %d", r.device, r.edit, r.view, r.firstMs,
                r.runsMs.joinToString(" "), r.medianMs))
            if (r.ranOn != r.device) append(" (ran: ${r.ranOn})")
            append('\n')
        }
        for (n in notes.distinct()) append("note: ").append(n).append('\n')
        for (r in rows) r.perf?.let { append(it) }
    }

    companion object {
        const val RUNS = 3
        /** the fit view's box: the target phone's screen (2400 x 1080) held sideways */
        const val FIT_W = 2400
        const val FIT_H = 1080
        /** the 100 % region's side: the target phone's screen width */
        const val REGION = 1080
        const val EXPOSURE_STEP = 0.02
        /** the built-in preset of diffuse or sharpen the heavy edit applies, as desktop shows its name */
        const val HEAVY_DIFFUSE_PRESET = "lens deblur | medium"
        /** darktable's "lens deblur | medium" (iop/diffuse.c, init_presets) */
        val HEAVY_DIFFUSE: Map<String, JsonPrimitive> = mapOf(
            "iterations" to ParamValue.of(16), "radius_center" to ParamValue.of(0), "radius" to ParamValue.of(10),
            "first" to ParamValue.of(-0.25), "second" to ParamValue.of(0.125), "third" to ParamValue.of(-0.5), "fourth" to ParamValue.of(0.25),
            "anisotropy_first" to ParamValue.of(1.0), "anisotropy_second" to ParamValue.of(0.0), "anisotropy_third" to ParamValue.of(1.0),
            "anisotropy_fourth" to ParamValue.of(0.0), "sharpness" to ParamValue.of(0.0), "regularization" to ParamValue.of(3.0),
            "variance_threshold" to ParamValue.of(1.0), "threshold" to ParamValue.of(0.0),
        )
        /** the heavier edit's modules, after the default edit (darktable's names: diffuse or sharpen, local contrast, color calibration, sigmoid) */
        val HEAVY = listOf("diffuse", "bilat", "channelmixerrgb", "sigmoid")
    }
}
