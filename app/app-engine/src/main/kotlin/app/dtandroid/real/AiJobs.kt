// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ui.AiJobLine
import app.dtandroid.darkroom.ui.NeuralRestoreUi
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.PhotoSourceKind
import app.dtandroid.library.RawFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Brief P10b: the AI jobs of the app, one queue for all (neural restore's raw denoise and denoise, as desktop's
 * neural restore module): each photo is one job, run one at a time on the engine's AI thread (dtbridge.h 13.2), so the
 * darkroom stays usable. While one runs, [AiJobService] keeps the process in the foreground with a notification
 * (progress, cancel). A job's output (a DNG or a TIFF) goes next to its photo, or into the app's folder for copied and
 * LightPhotoLibrary photos and folders the app cannot write; it comes into the library index grouped with its photo.
 */
object AiJobs {
    enum class Kind(val task: String, private val res: Int) {
        RAW_DENOISE("rawdenoise", R.string.aij_raw_denoise), DENOISE("denoise", R.string.aij_denoise);
        val label: String get() = AppText.get(res)
    }

    data class Item(
        val key: Long,
        val kind: Kind,
        val photo: LibraryImage,
        /** waiting, running, done, failed, cancelled */
        val state: String = "waiting",
        val step: String? = null,
        val progress: Float? = null,
        val engineJob: Int? = null,
        val out: String? = null,
    ) {
        val active get() = state == "waiting" || state == "running"
        val title get() = AppText.get(R.string.aij_title, kind.label, photo.fileName)
    }

    private val keys = AtomicLong(1)
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items
    private var runner: Job? = null

    /** RGB denoise on the phone (brief P10b): 23.8 s per megapixel on a Snapdragon 865 class phone */
    const val DENOISE_S_PER_MP = 23.8
    /** raw denoise: about 0.9 s per sensor megapixel (model), plus reading and writing */
    const val RAW_DENOISE_S_PER_MP = 1.2

    fun lines(): List<AiJobLine> = _items.value.map { i ->
        AiJobLine(i.key, i.title, i.state, i.step, i.progress)
    }

    /** neural restore for [act] (null: AI is off or the engine has none) */
    fun neuralUi(act: List<LibraryImage>): NeuralRestoreUi? {
        val p = AppHost.settings.values.value
        if (!p.aiEnabled) return null
        // brief ai-tab-parity: desktop's per-model "enabled": the model darktable uses for the task, if any
        val rawModel = AiModels.taskReady("rawdenoise")
        val dnModel = AiModels.taskReady("denoise")
        val raws = act.count { RawFormats.isRaw(it.fileName) }
        val mp = act.sumOf { (it.width ?: 0).toLong() * (it.height ?: 0) } / 1e6
        return NeuralRestoreUi(
            rawDenoise = rawModel && raws > 0,
            denoise = dnModel,
            rawNote = when {
                !rawModel -> AppText.get(R.string.aij_need_raw_model)
                act.isNotEmpty() && raws == 0 -> AppText.get(R.string.aij_only_raw)
                act.isNotEmpty() && raws < act.size -> AppText.get(R.string.aij_some_not_raw, act.size - raws)
                else -> null
            },
            denoiseNote = if (!dnModel) AppText.get(R.string.aij_need_dn_model) else null,
            denoiseEstimate = if (mp > 0) estimate(mp) else null,
        )
    }

    fun estimate(mp: Double): String {
        val s = mp * DENOISE_S_PER_MP
        return if (s < 90) AppText.get(R.string.aij_estimate_s, s.toInt())
        else AppText.get(R.string.aij_estimate_min, (s / 60).toInt(), mp.toInt())
    }

    /** Queue [photos] for [kind]; a message for the screen. */
    fun add(kind: Kind, photos: List<LibraryImage>): String {
        if (!AppHost.settings.values.value.aiEnabled) return AppText.get(R.string.aij_off)
        val list = if (kind == Kind.RAW_DENOISE) photos.filter { RawFormats.isRaw(it.fileName) } else photos
        if (list.isEmpty()) return AppText.get(R.string.aij_no_raw)
        _items.update { old -> old + list.map { Item(keys.getAndIncrement(), kind, it) } }
        AppHost.askNotifications?.invoke()
        AiJobService.start(AppHost.app)
        ensureRunner()
        val mp = list.sumOf { (it.width ?: 0).toLong() * (it.height ?: 0) } / 1e6
        return AppText.get(R.string.aij_queued, kind.label, list.size) + if (kind == Kind.DENOISE && mp > 0) " · ${estimate(mp)}" else ""
    }

    fun cancel(key: Long) {
        val i = _items.value.firstOrNull { it.key == key } ?: return
        if (i.state == "waiting") set(key) { it.copy(state = "cancelled", step = null) }
        else if (i.state == "running") {
            set(key) { it.copy(step = AppText.get(R.string.aij_cancelling)) }
            i.engineJob?.let { j -> runCatching { AppEngine.engine.aiJobCancel(j) } }
        }
    }

    /** the notification's cancel: the running job and the waiting ones */
    fun cancelAll() { for (i in _items.value.filter { it.active }) cancel(i.key) }

    fun clear() = _items.update { l -> l.filter { it.active } }

    private fun set(key: Long, f: (Item) -> Item) = _items.update { l -> l.map { if (it.key == key) f(it) else it } }

    private fun ensureRunner() {
        if (runner?.isActive == true) return
        runner = AppEngine.scope.launch {
            while (true) {
                val next = _items.value.firstOrNull { it.state == "waiting" } ?: break
                runOne(next)
            }
        }
    }

    private fun outDir(p: LibraryImage): File {
        val own = File(AppHost.app.filesDir, "work/neural-restore")
        val dir = File(p.folder)
        return if (p.source == PhotoSourceKind.Folder && dir.isDirectory && dir.canWrite()) dir else own
    }

    private suspend fun runOne(item: Item) {
        set(item.key) { it.copy(state = "running", step = AppText.get(R.string.aij_starting), progress = 0f) }
        if (AppHost.engineReady() == null) { set(item.key) { it.copy(state = "failed", step = AppText.get(R.string.aij_no_engine)) }; return }
        val e = AppEngine.engine
        val dir = outDir(item.photo).also { it.mkdirs() }
        val args = buildJsonObject {
            put("raw", item.photo.path)
            put("xmp", item.photo.xmpPath)
            put("out_dir", dir.path)
            put("out_xmp_dir", AppLibrary.sidecarFolder(dir).also { it.mkdirs() }.path)
        }
        val job = try {
            Json.parseToJsonElement(e.aiJobStart(item.kind.task, args.toString())).jsonObject["job"]!!.jsonPrimitive.int
        } catch (ex: Exception) {
            set(item.key) { it.copy(state = "failed", step = ex.message ?: AppText.get(R.string.aij_failed)) }
            return
        }
        set(item.key) { it.copy(engineJob = job) }
        // a cancel asked while the job was being started
        val cancelling = AppText.get(R.string.aij_cancelling)
        if (_items.value.firstOrNull { it.key == item.key }?.step == cancelling) runCatching { e.aiJobCancel(job) }
        while (true) {
            val st = withContext(Dispatchers.IO) { runCatching { Json.parseToJsonElement(e.aiJobStatus(job, 1000)).jsonObject }.getOrNull() } ?: break
            val state = st["state"]?.jsonPrimitive?.contentOrNull
            if (state != "queued" && state != "running") break
            val p = st["progress"]?.jsonPrimitive?.doubleOrNull?.toFloat()
            val phase = st["phase"]?.jsonPrimitive?.contentOrNull
            set(item.key) { it.copy(step = if (it.step == cancelling) it.step else phase, progress = p) }
        }
        val end: JsonObject = try {
            Json.parseToJsonElement(e.aiJobEnd(job)).jsonObject
        } catch (ex: Exception) {
            set(item.key) { it.copy(state = "failed", step = ex.message ?: AppText.get(R.string.aij_failed)) }
            return
        }
        when (end["state"]?.jsonPrimitive?.contentOrNull) {
            "done" -> {
                val out = end["out"]?.jsonPrimitive?.contentOrNull
                if (out != null) AppLibrary.neuralOutput(item.photo, File(out))
                set(item.key) { it.copy(state = "done", step = AppText.get(R.string.aij_written, out?.let { File(it).name } ?: ""), progress = 1f, out = out) }
            }
            "cancelled" -> set(item.key) { it.copy(state = "cancelled", step = AppText.get(R.string.aij_cancelled_nothing)) }
            else -> set(item.key) { it.copy(state = "failed", step = end["error"]?.jsonPrimitive?.contentOrNull ?: AppText.get(R.string.aij_failed)) }
        }
    }
}
