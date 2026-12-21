// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * Brief P10a: settings › about › "AI benchmark". Gets darktable's four default AI models (once; into the engine's
 * own files, never the APK), installs them with darktable's installer and runs the engine's benchmark
 * (dtb_ai_benchmark): per task, model load time, run time, peak memory; per execution provider (CPU, XNNPACK,
 * NNAPI) whether it works. The result is plain text for the owner to copy.
 *
 * Models: with the network permission (the LightPhotoLibrary build) the app downloads them from darktable-ai's
 * release; the plain build has no network permission (brief P9b), so it takes the same files from the phone's
 * Download folder (all files access) where the owner saved them from the browser. Either way each file is checked
 * against the SHA-256 darktable-ai's versions.json lists.
 */
object AiBench {
    data class Ui(val busy: Boolean = false, val text: String? = null)

    private val state = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = state

    private data class Model(val id: String, val sha256: String, val bytes: Long)

    private const val RELEASE = "https://github.com/darktable-org/darktable-ai/releases/download/nightly-5.7.0"
    private val MODELS = listOf(
        Model("mask-object-sam21-small", "cc06374f8aa59956e1677b71aa735ffb4d6cc99be744e0833012bdf98dad44ea", 169_639_526),
        Model("denoise-nind", "e5de1f541a3b429599444e4b99b505bd984f44d7cb9ed1e23d1187bd910eb988", 55_008_210),
        Model("rawdenoise-nind", "445e009ba9664ff65cf9d57f44a2a93272c6fcf3b876498b50c8bddc432940e8", 57_700_134),
        Model("upscale-realplksr", "175898960bfe32bb0b6d9f44aee031ef55457d5b28a66f9e33849c25e838e06e", 54_935_127),
    )

    fun run(scope: CoroutineScope, ctx: Context) {
        if (state.value.busy) return
        state.value = Ui(true, AppText.t("starting…"))
        scope.launch {
            val text = try { benchmark(ctx.applicationContext) } catch (e: Throwable) { AppText.get(R.string.ai_failed, e.message ?: e) }
            state.value = Ui(false, text)
        }
    }

    private fun status(s: String) { state.value = Ui(true, s) }

    private suspend fun benchmark(ctx: Context): String {
        val engine = AppEngine.engine
        val info = Json.parseToJsonElement(engine.aiInfo()).jsonObject
        if (info["built"]?.jsonPrimitive?.boolean != true)
            return AppText.t("This build's engine has no AI features (darktable's USE_AI is off in it). An APK built from the engine with AI is needed.")
        val installed = info["models"]?.jsonArray.orEmpty().map { it.jsonObject }
            .filter { it["installed"]?.jsonPrimitive?.boolean == true }.map { it["id"]!!.jsonPrimitive.content }.toSet()
        val network = ctx.checkSelfPermission(Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
        val notes = StringBuilder()
        for (m in MODELS.filter { it.id !in installed }) {
            val file = withContext(Dispatchers.IO) { if (network) download(ctx, m) else fromDownloads(m) }
            status(AppText.get(R.string.aibench_installing, m.id))
            val r = Json.parseToJsonElement(engine.aiModelInstall(file.absolutePath)).jsonObject
            notes.append("installed ${m.id} (${mb(m.bytes)}) in ${r["install_ms"]?.jsonPrimitive?.content} ms\n")
            if (network) file.delete()
        }
        status(AppText.t("running the benchmark: several minutes, the phone may get warm. The engine does nothing else meanwhile."))
        val t0 = System.nanoTime()
        val res = Json.parseToJsonElement(engine.aiBenchmark("{\"source\":\"synthetic\",\"providers\":[\"CPU\",\"XNNPACK\",\"NNAPI\"]}")).jsonObject
        val seconds = (System.nanoTime() - t0) / 1e9
        val emulator = Build.HARDWARE.contains("ranchu") || Build.FINGERPRINT.contains("generic")
        return buildString {
            append("device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.firstOrNull()}")
            append(if (emulator) " (EMULATOR: these are not phone numbers)\n" else "\n")
            append(notes)
            append(res["text"]?.jsonPrimitive?.content ?: "(no text)")
            append(String.format(Locale.ROOT, "whole benchmark: %.0f s\n", seconds))
        }
    }

    private fun mb(b: Long) = String.format(Locale.ROOT, "%.0f MB", b / 1e6)

    /** the release file, streamed to the cache with its SHA-256 checked */
    private fun download(ctx: Context, m: Model): File {
        val dir = File(ctx.cacheDir, "ai-downloads").apply { mkdirs() }
        val out = File(dir, "${m.id}.dtmodel")
        val part = File(dir, "${m.id}.dtmodel.part")
        val conn = URL("$RELEASE/${m.id}.dtmodel").openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        try {
            if (conn.responseCode != 200) error("download of ${m.id}: HTTP ${conn.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            var last = 0L
            conn.inputStream.use { input ->
                part.outputStream().buffered(1 shl 16).use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val k = input.read(buf)
                        if (k < 0) break
                        o.write(buf, 0, k)
                        md.update(buf, 0, k)
                        n += k
                        if (n - last > 4_000_000) { last = n; status(AppText.get(R.string.aibench_downloading, m.id, mb(n), mb(m.bytes))) }
                    }
                }
            }
            check(hex(md.digest()) == m.sha256) { "download of ${m.id}: checksum differs" }
            check(part.renameTo(out)) { "cannot move $part" }
            return out
        } finally {
            conn.disconnect()
        }
    }

    /** the plain build: the file the owner saved in Download, checked */
    private fun fromDownloads(m: Model): File {
        val f = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "${m.id}.dtmodel")
        if (!f.canRead()) error(
            "this build has no network permission. Save the four model files from $RELEASE/ (${MODELS.joinToString { it.id + ".dtmodel" }}) in the phone's Download folder, allow all files access (settings › library), and run the benchmark again. Missing: ${f.name}"
        )
        status(AppText.get(R.string.ai_checking, f.name))
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered(1 shl 16).use { s -> val b = ByteArray(1 shl 16); while (true) { val k = s.read(b); if (k < 0) break; md.update(b, 0, k) } }
        check(hex(md.digest()) == m.sha256) { "${f.name} in Download is not the release file (checksum differs)" }
        return f
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
