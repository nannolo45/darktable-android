// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ui.AiModelLine
import app.dtandroid.darkroom.ui.AiUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Brief P10b: settings › AI: darktable's models on this phone. The engine cannot download (its libcurl has no TLS,
 * P10a), so the app downloads darktable-ai's release files, checks each against the SHA-256 darktable-ai lists, and
 * installs them with darktable's own installer on the engine's AI thread (job "install"). Downloads go over Wi-Fi (an
 * unmetered network) unless "download over mobile data" is on; they show progress and can be cancelled. Nothing is
 * sent but the download requests.
 */
object AiModels {
    /** A model the app knows: darktable-ai's release (nightly-5.7.0, the engine's line), sizes and licences from P10a. */
    data class Model(
        val id: String, val name: String, val task: String, val bytes: Long, val sha256: String, val licence: String,
        /** false: not offered on phones (upscale: too slow, brief P10b item 5) */
        val offered: Boolean = true,
        val note: String? = null,
    )

    const val RELEASE = "https://github.com/darktable-org/darktable-ai/releases/download/nightly-5.7.0"

    val MODELS = listOf(
        Model("mask-object-sam21-small", "SAM 2.1 small", "mask", 169_639_526,
            "cc06374f8aa59956e1677b71aa735ffb4d6cc99be744e0833012bdf98dad44ea",
            "Apache-2.0 (training data SA-1B: research licence, see the model card)"),
        Model("rawdenoise-nind", "RawNIND", "rawdenoise", 57_700_134,
            "445e009ba9664ff65cf9d57f44a2a93272c6fcf3b876498b50c8bddc432940e8", "GPL-3.0"),
        Model("denoise-nind", "NIND UNet", "denoise", 55_008_210,
            "e5de1f541a3b429599444e4b99b505bd984f44d7cb9ed1e23d1187bd910eb988", "GPL-3.0"),
        Model("upscale-realplksr", "RealPLKSR", "upscale", 54_935_127,
            "175898960bfe32bb0b6d9f44aee031ef55457d5b28a66f9e33849c25e838e06e", "MIT", offered = false),
    )

    private data class State(
        val built: Boolean = false,
        val installed: Set<String> = emptySet(),
        /** id -> 0..1 while downloading or installing */
        val progress: Map<String, Float> = emptyMap(),
        val installing: Set<String> = emptySet(),
        val message: String? = null,
    )

    private val state = MutableStateFlow(State())
    private val jobs = HashMap<String, Job>()

    /** The settings group's content for [enabled] and [mobileData] (the app's preferences). */
    fun ui(enabled: Boolean, mobileData: Boolean): AiUi = state.value.let { s ->
        AiUi(
            built = s.built, enabled = enabled, mobileData = mobileData, message = s.message,
            models = MODELS.map { m ->
                AiModelLine(m.id, m.name, taskText(m.task), m.bytes, if (m.id.startsWith("mask-")) AppText.get(R.string.aim_licence_sam) else m.licence, installed = m.id in s.installed, offered = m.offered,
                    note = m.note, progress = s.progress[m.id], installing = m.id in s.installing)
            },
        )
    }

    private fun taskText(t: String) = AppText.get(when (t) {
        "mask" -> R.string.aim_task_mask; "rawdenoise" -> R.string.aim_task_rawdenoise
        "denoise" -> R.string.aim_task_denoise; else -> R.string.aim_task_upscale
    })

    /** a flow that changes whenever [ui] would */
    val changes: StateFlow<Any> get() = state

    fun installed(id: String) = id in state.value.installed

    /** Read the engine's model list again. */
    fun refresh() {
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            runCatching {
                val info = Json.parseToJsonElement(AppEngine.engine.aiInfo()).jsonObject
                val built = info["built"]?.jsonPrimitive?.boolean == true
                val inst = info["models"]?.jsonArray.orEmpty().map { it.jsonObject }
                    .filter { it["installed"]?.jsonPrimitive?.boolean == true }.mapNotNull { it["id"]?.jsonPrimitive?.contentOrNull }.toSet()
                state.update { it.copy(built = built, installed = inst) }
            }
        }
    }

    fun setEnabled(on: Boolean) {
        AppHost.settings.update { it.copy(aiEnabled = on) }
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            runCatching { AppEngine.engine.aiEnable(on) }
            refresh()
        }
    }

    private fun message(m: String?) = state.update { it.copy(message = m) }

    /** whether a download may start now: a network, unmetered unless mobile data is allowed */
    private fun networkAllows(ctx: Context, mobileData: Boolean): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return AppText.get(R.string.aim_no_network)
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return AppText.get(R.string.aim_no_internet)
        if (!mobileData && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            return AppText.get(R.string.aim_not_wifi)
        return null
    }

    fun download(id: String) {
        val m = MODELS.firstOrNull { it.id == id } ?: return
        if (jobs[id]?.isActive == true) return
        val ctx = AppHost.app
        val prefs = AppHost.settings.values.value
        networkAllows(ctx, prefs.aiMobileData)?.let { message(AppText.get(R.string.aim_error, m.name, it)); return }
        message(null)
        state.update { it.copy(progress = it.progress + (id to 0f)) }
        jobs[id] = AppEngine.scope.launch {
            val r = runCatching {
                val file = withContext(Dispatchers.IO) { fetch(ctx, m) }
                state.update { it.copy(installing = it.installing + id) }
                try { install(file) } finally { file.delete(); state.update { it.copy(installing = it.installing - id) } }
            }
            state.update { it.copy(progress = it.progress - id) }
            r.exceptionOrNull()?.let { e ->
                if (e is kotlinx.coroutines.CancellationException) message(AppText.get(R.string.aim_cancelled, m.name))
                else message(AppText.get(R.string.aim_error, m.name, e.message ?: e.toString()))
            } ?: message(AppText.get(R.string.aim_installed, m.name))
            refresh()
        }
    }

    fun cancel(id: String) { jobs[id]?.cancel() }

    fun delete(id: String) {
        val m = MODELS.firstOrNull { it.id == id } ?: return
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            val r = runCatching { AppEngine.engine.aiModelDelete(id) }
            message(r.exceptionOrNull()?.let { AppText.get(R.string.aim_error, m.name, it.message ?: "") } ?: AppText.get(R.string.aim_deleted, m.name))
            refresh()
        }
    }

    /** darktable's installer on the engine's AI thread */
    private suspend fun install(file: File) {
        val e = AppEngine.engine
        val start = Json.parseToJsonElement(e.aiJobStart("install", buildJsonObject { put("path", file.path) }.toString())).jsonObject
        val job = start["job"]!!.jsonPrimitive.int
        while (true) {
            val st = withContext(Dispatchers.IO) { Json.parseToJsonElement(e.aiJobStatus(job, 500)).jsonObject }
            val s = st["state"]?.jsonPrimitive?.contentOrNull
            if (s != "queued" && s != "running") break
        }
        val end = Json.parseToJsonElement(e.aiJobEnd(job)).jsonObject
        if (end["state"]?.jsonPrimitive?.contentOrNull != "done") error(end["error"]?.jsonPrimitive?.contentOrNull ?: "not installed")
    }

    /** the release file, streamed to the cache with its SHA-256 checked; resumable progress, cancellable */
    private suspend fun fetch(ctx: Context, m: Model): File {
        val dir = File(ctx.cacheDir, "ai-downloads").apply { mkdirs() }
        val part = File(dir, "${m.id}.dtmodel.part")
        val out = File(dir, "${m.id}.dtmodel")
        part.delete()
        val conn = URL("$RELEASE/${m.id}.dtmodel").openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        try {
            if (conn.responseCode != 200) error("download: HTTP ${conn.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            var last = 0L
            conn.inputStream.use { input ->
                part.outputStream().buffered(1 shl 16).use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("cancelled")
                        val k = input.read(buf)
                        if (k < 0) break
                        o.write(buf, 0, k)
                        md.update(buf, 0, k)
                        n += k
                        if (n - last > 1_000_000) {
                            last = n
                            state.update { it.copy(progress = it.progress + (m.id to (n.toFloat() / m.bytes).coerceIn(0f, 1f))) }
                        }
                    }
                }
            }
            check(md.digest().joinToString("") { "%02x".format(it) } == m.sha256) { AppText.get(R.string.aim_damaged) }
            out.delete()
            check(part.renameTo(out)) { "cannot keep the download" }
            return out
        } catch (t: Throwable) {
            part.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }
}
