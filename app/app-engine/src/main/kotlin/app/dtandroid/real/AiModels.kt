// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import app.dtandroid.darkroom.AiPrefs
import app.dtandroid.darkroom.AiRepository
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ui.AiBrowseUi
import app.dtandroid.darkroom.ui.AiModelLine
import app.dtandroid.darkroom.ui.AiModelStatus
import app.dtandroid.darkroom.ui.AiOfferedLine
import app.dtandroid.darkroom.ui.AiQuestion
import app.dtandroid.darkroom.ui.AiRepoLine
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * Brief P10b: settings › AI: darktable's models on this phone. The engine cannot download (its libcurl has no TLS,
 * P10a), so the app downloads the repositories' release files, checks each against the SHA-256 the repository lists,
 * and installs them with darktable's own installer on the engine's AI thread (job "install"). Downloads go over Wi-Fi
 * (an unmetered network) unless "download over mobile data" is on; they show progress and can be cancelled.
 *
 * Brief ai-tab-parity: desktop's preferences › AI (gui/preferences_ai.c, common/ai_models.c). The model list is
 * darktable's (dtb_ai_info: the catalog and the models found on disk); a repository is read as desktop reads it
 * (releases-index.json names the release for this darktable version, its versions.json lists the models, versions and
 * digests); "check for updates" (and once per start when "automatically check for model updates" is on) asks every
 * repository; "import from file…" installs a .dtmodel picked with Android's picker; "install from repository…" lists
 * what a repository offers; desktop's per-model "enabled" is darktable's model for the task
 * (plugins/ai/models/active/<task>), which the features read. Every request respects the mobile data switch. Nothing
 * is sent but the download requests.
 */
object AiModels {
    /** what the app knows of the P10b models without the network: sizes and licences (P10a) */
    private data class Known(val bytes: Long, val licence: String)

    private val KNOWN = mapOf(
        "mask-object-sam21-small" to Known(169_639_526, "Apache-2.0"),
        "rawdenoise-nind" to Known(57_700_134, "GPL-3.0"),
        "denoise-nind" to Known(55_008_210, "GPL-3.0"),
        "upscale-realplksr" to Known(54_935_127, "MIT"),
        "mask-object-segnext-b2hq" to Known(422_711_159, "MIT"),
    )

    /** one model of darktable's list (dtb_ai_info) */
    private data class EngineModel(
        val id: String, val task: String, val isDefault: Boolean, val installed: Boolean, val name: String,
        val version: String?, val status: String, val fromCatalog: Boolean, val origin: String?, val active: Boolean,
    )

    /** a repository's compatible release and what it offers (null offered: could not be read, [error] says why) */
    private data class Listing(val tag: String?, val offered: Map<String, AiRepository.Offered>, val error: String?)

    private data class State(
        val built: Boolean = false,
        val darktable: String = "",
        val models: List<EngineModel> = emptyList(),
        val active: Map<String, String> = emptyMap(),
        /** ids a check found newer versions of */
        val updates: Set<String> = emptySet(),
        val listings: Map<String, Listing> = emptyMap(),
        /** id -> 0..1 while downloading or installing */
        val progress: Map<String, Float> = emptyMap(),
        val installing: Set<String> = emptySet(),
        val message: String? = null,
        val checking: Boolean = false,
        val browse: AiBrowseUi? = null,
        val question: AiQuestion? = null,
    )

    private val state = MutableStateFlow(State())
    private val jobs = HashMap<String, Job>()
    @Volatile private var autoChecked = false
    private var answer: ((Boolean) -> Unit)? = null

    private val prefs get() = AppHost.settings.values.value

    /** where [m] came from: the app's record, else the official repository for the catalog, else darktable's own record */
    private fun origin(m: EngineModel): String? = prefs.ai.origins[m.id]
        ?: if (m.fromCatalog) AiPrefs.OFFICIAL_REPOSITORY else m.origin

    private fun statusOf(m: EngineModel, s: State): AiModelStatus = when {
        m.status == "update_required" -> AiModelStatus.UPDATE_REQUIRED
        m.installed && (m.id in s.updates || m.status == "update_available") -> AiModelStatus.UPDATE_AVAILABLE
        m.installed -> AiModelStatus.DOWNLOADED
        else -> AiModelStatus.NOT_DOWNLOADED
    }

    private fun offeredAnywhere(id: String, s: State): AiRepository.Offered? =
        s.listings[AiPrefs.OFFICIAL_REPOSITORY]?.offered?.get(id) ?: s.listings.values.firstNotNullOfOrNull { it.offered[id] }

    /** The settings group's content for [enabled] and [mobileData] (the app's preferences). */
    fun ui(enabled: Boolean, mobileData: Boolean): AiUi = state.value.let { s ->
        val ai = prefs.ai
        AiUi(
            built = s.built, enabled = enabled, mobileData = mobileData, message = s.message,
            autoCheck = ai.autoCheckUpdates, provider = ai.provider, checking = s.checking,
            repositories = ai.repositories().map { AiRepoLine(it, it == AiPrefs.OFFICIAL_REPOSITORY) },
            browse = s.browse?.let { b -> b.copy(models = b.models.map { it.copy(progress = s.progress[it.id], installing = it.id in s.installing) }) },
            question = s.question,
            models = s.models.map { m ->
                val o = origin(m)
                val remote = offeredAnywhere(m.id, s)
                AiModelLine(
                    m.id, m.name, taskText(m.task), remote?.bytes?.takeIf { it > 0 } ?: KNOWN[m.id]?.bytes ?: 0L,
                    licence(m.id, remote), installed = m.installed, offered = m.task != "upscale" && o != AiPrefs.ORIGIN_FILE,
                    progress = s.progress[m.id], installing = m.id in s.installing,
                    status = statusOf(m, s), version = m.version,
                    source = when {
                        o == AiPrefs.ORIGIN_FILE -> AppText.get(R.string.aitm_source_file)
                        o == null -> AppText.get(R.string.aitm_source_local)
                        o != AiPrefs.OFFICIAL_REPOSITORY -> o
                        else -> null
                    },
                    isDefault = m.isDefault, enabled = m.active, taskKey = m.task,
                )
            },
        )
    }

    private fun licence(id: String, remote: AiRepository.Offered?): String =
        if (id.startsWith("mask-object-sam21")) AppText.get(R.string.aim_licence_sam) else remote?.licence ?: KNOWN[id]?.licence ?: ""

    private fun taskText(t: String) = when (t) {
        "mask" -> AppText.get(R.string.aim_task_mask); "rawdenoise" -> AppText.get(R.string.aim_task_rawdenoise)
        "denoise" -> AppText.get(R.string.aim_task_denoise); "upscale" -> AppText.get(R.string.aim_task_upscale)
        else -> t
    }

    /** a flow that changes whenever [ui] would */
    val changes: StateFlow<Any> get() = state

    fun installed(id: String) = state.value.models.any { it.id == id && it.installed }

    /**
     * Brief ai-tab-parity: whether darktable has a usable model for [task]: desktop's "enabled" box of one model of the
     * task is ticked and that model is on disk (the features use exactly that model).
     */
    fun taskReady(task: String): Boolean = state.value.let { s ->
        val id = s.active[task]?.takeIf { it.isNotEmpty() } ?: return false
        s.models.any { it.id == id && it.installed && it.status != "update_required" }
    }

    /** Read the engine's model list again. */
    fun refresh() {
        AppEngine.scope.launch { refreshNow() }
    }

    private suspend fun refreshNow() {
        if (AppHost.engineReady() == null) return
        runCatching {
            val info = Json.parseToJsonElement(AppEngine.engine.aiInfo()).jsonObject
            val built = info["built"]?.jsonPrimitive?.boolean == true
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
            fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull == true
            val models = info["models"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { o ->
                val id = o.s("id") ?: return@mapNotNull null
                EngineModel(id, o.s("task") ?: "", o.b("default"), o.b("installed"), o.s("name") ?: id, o.s("version"),
                    o.s("status") ?: if (o.b("installed")) "downloaded" else "not_downloaded", o.b("from_catalog"), o.s("origin"), o.b("active"))
            }
            val active = (info["active"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty()
            state.update { st ->
                st.copy(built = built, darktable = info["darktable_version"]?.jsonPrimitive?.contentOrNull ?: st.darktable, models = models, active = active,
                    // an update applied (or the model gone) clears its mark
                    updates = st.updates.filter { u -> models.any { it.id == u && it.installed } }.toSet())
            }
            // desktop keeps darktable's per-task model in darktablerc; the app keeps the tasks the user chose and follows
            // darktable's own changes (a deleted model's task falls back, an install fills an empty task)
            val stored = prefs.ai.active
            val synced = stored.mapValues { (t, v) -> active[t] ?: v }
            if (synced != stored) runCatching { AppHost.settings.update { it.copy(ai = it.ai.copy(active = synced)) } }
        }
    }

    fun setEnabled(on: Boolean) {
        AppHost.settings.update { it.copy(aiEnabled = on) }
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            runCatching { AppEngine.engine.aiEnable(on) }
            refreshNow()
            if (on) autoCheck()
        }
    }

    /** brief ai-tab-parity: the AI keys darktable reads (dtb_conf_set), at start and after each change */
    suspend fun pushConf() {
        for ((k, v) in prefs.ai.engineConf()) runCatching { AppEngine.engine.confSet(k, v) }
    }

    fun setAutoCheck(on: Boolean) = AppHost.settings.update { it.copy(ai = it.ai.copy(autoCheckUpdates = on)) }

    fun setProvider(p: String) {
        if (p !in AiPrefs.PROVIDERS) return
        AppHost.settings.update { it.copy(ai = it.ai.copy(provider = p)) }
        AppEngine.scope.launch { if (AppHost.engineReady() != null) pushConf() }
    }

    /** desktop's "enabled" box: on makes [id] the model of its task, off leaves the task without a model */
    fun setModelEnabled(id: String, on: Boolean) {
        val m = state.value.models.firstOrNull { it.id == id } ?: return
        if (m.task.isEmpty() || m.task !in AiPrefs.TASKS) return
        AppHost.settings.update { it.copy(ai = it.ai.copy(active = it.ai.active + (m.task to if (on) id else ""))) }
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            pushConf()
            refreshNow()
        }
    }

    private fun message(m: String?) = state.update { it.copy(message = m) }

    /** whether the network may be used now: a network, unmetered unless mobile data is allowed; null = yes */
    private fun networkAllows(ctx: Context, mobileData: Boolean): String? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return AppText.get(R.string.aim_no_network)
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return AppText.get(R.string.aim_no_internet)
        if (!mobileData && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            return AppText.get(R.string.aim_not_wifi)
        return null
    }

    private fun networkReason(): String? = networkAllows(AppHost.app, prefs.aiMobileData)

    // ---- repositories (desktop's _find_latest_compatible_release, _fetch_versions_json) ----

    /** a small JSON file; HTTP status in the error */
    private suspend fun getText(url: String): Pair<Int, String?> = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        try {
            val code = conn.responseCode
            code to if (code == 200) conn.inputStream.use { it.readBytes().decodeToString() } else null
        } finally { conn.disconnect() }
    }

    private suspend fun darktableVersion(): String {
        state.value.darktable.takeIf { it.isNotEmpty() }?.let { return it }
        refreshNow()
        return state.value.darktable
    }

    /** [repo]'s compatible release and its models, read again when [fresh] or not read yet */
    private suspend fun listing(repo: String, fresh: Boolean): Listing {
        if (!fresh) state.value.listings[repo]?.takeIf { it.error == null }?.let { return it }
        val l = runCatching {
            val dt = darktableVersion()
            val (code, index) = getText(AiRepository.indexUrl(repo))
            if (index == null) return@runCatching Listing(null, emptyMap(), if (code == 404) AppText.get(R.string.aitm_index_missing, repo)
                else AppText.get(R.string.aitm_index_http, code))
            val tag = AiRepository.releaseTag(index, dt)
                ?: return@runCatching Listing(null, emptyMap(), AppText.get(R.string.aitm_no_release, repo, AiRepository.versionPrefix(dt) ?: dt))
            val (_, versions) = getText(AiRepository.versionsUrl(repo, tag))
            if (versions == null) return@runCatching Listing(tag, emptyMap(), AppText.get(R.string.aitm_versions_failed, repo, tag))
            Listing(tag, AiRepository.offered(versions).associateBy { it.id }, null)
        }.getOrElse { e -> Listing(null, emptyMap(), AppText.get(R.string.aitm_network_error, e.message ?: e.toString())) }
        state.update { it.copy(listings = it.listings + (repo to l)) }
        return l
    }

    // ---- downloads ----

    /** download [id] (desktop's download / update) from where it came from, or the official repository */
    fun download(id: String) {
        val m = state.value.models.firstOrNull { it.id == id }
        val repo = m?.let { origin(it) }?.takeIf { it != AiPrefs.ORIGIN_FILE && AiPrefs.validRepository(it) } ?: AiPrefs.OFFICIAL_REPOSITORY
        start(id, m?.name ?: id, repo)
    }

    private fun start(id: String, name: String, repo: String, then: (suspend (Boolean) -> Unit)? = null) {
        if (jobs[id]?.isActive == true) return
        networkReason()?.let { message(AppText.get(R.string.aim_error, name, it)); AppEngine.scope.launch { then?.invoke(false) }; return }
        message(null)
        state.update { it.copy(progress = it.progress + (id to 0f)) }
        jobs[id] = AppEngine.scope.launch {
            val r = runCatching {
                val l = listing(repo, fresh = false)
                l.error?.let { error(it) }
                val offered = l.offered[id] ?: error(AppText.get(R.string.aitm_not_listed, id, repo))
                val file = withContext(Dispatchers.IO) { fetch(AppHost.app, id, AiRepository.assetUrl(repo, l.tag!!, id), offered) }
                state.update { it.copy(installing = it.installing + id) }
                try { install(file) } finally { file.delete(); state.update { it.copy(installing = it.installing - id) } }
                runCatching { AppHost.settings.update { it.copy(ai = it.ai.copy(origins = it.ai.origins + (id to repo))) } }
            }
            state.update { it.copy(progress = it.progress - id, updates = if (r.isSuccess) it.updates - id else it.updates) }
            r.exceptionOrNull()?.let { e ->
                if (e is kotlinx.coroutines.CancellationException) message(AppText.get(R.string.aim_cancelled, name))
                else message(AppText.get(R.string.aim_error, name, e.message ?: e.toString()))
            } ?: message(AppText.get(R.string.aim_installed, name))
            refreshNow()
            browseRefresh()
            then?.invoke(r.isSuccess)
        }
    }

    fun cancel(id: String) { jobs[id]?.cancel() }

    /** desktop's "download / update default": every default model of the catalog not on disk or outdated */
    fun downloadDefault() {
        val s = state.value
        val todo = s.models.filter { it.isDefault && it.fromCatalog && it.task != "upscale" && statusOf(it, s) != AiModelStatus.DOWNLOADED }.map { it.id }
        if (todo.isEmpty()) { message(AppText.get(R.string.aitm_up_to_date)); return }
        chain(todo)
    }

    /** one after the other; a failure or a cancel leaves the rest alone (desktop) */
    private fun chain(ids: List<String>) {
        val id = ids.firstOrNull() ?: return
        val m = state.value.models.firstOrNull { it.id == id }
        val repo = m?.let { origin(it) }?.takeIf { it != AiPrefs.ORIGIN_FILE && AiPrefs.validRepository(it) } ?: AiPrefs.OFFICIAL_REPOSITORY
        start(id, m?.name ?: id, repo) { ok -> if (ok) chain(ids.drop(1)) }
    }

    fun delete(id: String) {
        val m = state.value.models.firstOrNull { it.id == id } ?: return
        AppEngine.scope.launch {
            if (AppHost.engineReady() == null) return@launch
            val r = runCatching { AppEngine.engine.aiModelDelete(id) }
            if (r.isSuccess) runCatching { AppHost.settings.update { it.copy(ai = it.ai.copy(origins = it.ai.origins - id)) } }
            message(r.exceptionOrNull()?.let { AppText.get(R.string.aim_error, m.name, it.message ?: "") } ?: AppText.get(R.string.aim_deleted, m.name))
            refreshNow()
            browseRefresh()
        }
    }

    // ---- check for updates (desktop's dt_ai_models_check_updates and its result dialog) ----

    /** once per start, when AI is on and "automatically check for model updates" is; quiet, and only where the network may be used */
    fun autoCheck() {
        val p = prefs
        if (autoChecked || !p.aiEnabled || !p.ai.autoCheckUpdates || networkReason() != null) return
        autoChecked = true
        runCheck(force = false)
    }

    fun checkUpdates() {
        networkReason()?.let { message(it); return }
        runCheck(force = true)
    }

    private fun runCheck(force: Boolean) {
        if (state.value.checking) return
        state.update { it.copy(checking = true, message = if (force) null else it.message) }
        AppEngine.scope.launch {
            refreshNow()
            var failed = 0
            val found = HashSet<String>()
            for (repo in prefs.ai.repositories()) {
                val l = listing(repo, fresh = true)
                if (l.error != null) { failed++; continue }
                for (m in state.value.models) if (m.installed && AiRepository.hasUpdate(m.version, origin(m), repo, l.offered[m.id])) found += m.id
            }
            state.update { it.copy(checking = false, updates = found) }
            if (!force) return@launch
            val s = state.value
            val available = s.models.filter { statusOf(it, s) == AiModelStatus.UPDATE_AVAILABLE }.map { it.id }
            val required = s.models.filter { statusOf(it, s) == AiModelStatus.UPDATE_REQUIRED && it.fromCatalog }.map { it.id }
            val n = available.size + required.size
            if (n == 0) {
                message(if (failed > 0) AppText.plural(R.plurals.aitm_unreachable, failed, failed) else AppText.get(R.string.aitm_up_to_date))
                return@launch
            }
            val parts = listOfNotNull(
                available.size.takeIf { it > 0 }?.let { AppText.plural(R.plurals.aitm_available, it, it) },
                required.size.takeIf { it > 0 }?.let { AppText.plural(R.plurals.aitm_required, it, it) },
                failed.takeIf { it > 0 }?.let { AppText.plural(R.plurals.aitm_partial, it, it) },
            )
            ask(AiQuestion("update", AppText.get(R.string.aitm_check_title), parts.joinToString("\n\n"), AppText.get(R.string.aitm_update_now))) { yes ->
                if (yes) chain(available + required)
            }
        }
    }

    // ---- questions (desktop's dialogs) ----

    private fun ask(q: AiQuestion, then: (Boolean) -> Unit) {
        answer = then
        state.update { it.copy(question = q) }
    }

    fun answer(key: String, yes: Boolean) {
        if (state.value.question?.key != key) return
        val a = answer
        answer = null
        state.update { it.copy(question = null) }
        a?.invoke(yes)
    }

    // ---- import from file ----

    /** desktop's "import from file…": a .dtmodel picked with Android's picker, installed with darktable's installer */
    fun importFile(uri: Uri) {
        AppEngine.scope.launch {
            val ctx = AppHost.app
            val name = runCatching {
                ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment ?: "model.dtmodel"
            if (!name.lowercase().endsWith(".dtmodel")) { message(AppText.get(R.string.aitm_import_not_dtmodel)); return@launch }
            val dir = File(ctx.cacheDir, "ai-downloads").apply { mkdirs() }
            val file = File(dir, "picked.dtmodel")
            val copied = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { i -> file.outputStream().use { o -> i.copyTo(o) } } != null }.getOrDefault(false)
            }
            if (!copied) { message(AppText.get(R.string.aitm_import_unreadable)); return@launch }
            // the archive's top folder is the model's id (common/ai_models.c _zip_top_dir)
            val id = withContext(Dispatchers.IO) {
                runCatching { ZipFile(file).use { z -> z.entries().asSequence().map { it.name.substringBefore('/') }.firstOrNull { it.isNotEmpty() } } }.getOrNull()
            }
            if (id == null || !AiRepository.validModelId(id)) { file.delete(); message(AppText.get(R.string.aitm_import_not_dtmodel)); return@launch }
            state.update { it.copy(installing = it.installing + id) }
            val r = runCatching { install(file) }
            file.delete()
            state.update { it.copy(installing = it.installing - id) }
            if (r.isSuccess) runCatching { AppHost.settings.update { it.copy(ai = it.ai.copy(origins = it.ai.origins + (id to AiPrefs.ORIGIN_FILE))) } }
            message(r.exceptionOrNull()?.let { AppText.get(R.string.aim_error, name, it.message ?: it.toString()) } ?: AppText.get(R.string.aim_installed, id))
            refreshNow()
        }
    }

    // ---- install from repository and the repositories ----

    /** desktop's "install models from repository": what [repo] offers beyond the catalog the main list manages */
    fun browse(repo: String) {
        state.update { it.copy(browse = AiBrowseUi(repo, loading = true)) }
        networkReason()?.let { r -> state.update { it.copy(browse = AiBrowseUi(repo, error = r)) }; return }
        AppEngine.scope.launch {
            val l = listing(repo, fresh = true)
            if (state.value.browse?.repository != repo) return@launch
            state.update { it.copy(browse = AiBrowseUi(repo, error = l.error, models = offeredLines(repo, l))) }
        }
    }

    private fun browseRefresh() {
        val b = state.value.browse ?: return
        val l = state.value.listings[b.repository] ?: return
        state.update { it.copy(browse = b.copy(models = offeredLines(b.repository, l))) }
    }

    private fun offeredLines(repo: String, l: Listing): List<AiOfferedLine> {
        val s = state.value
        val official = repo == AiPrefs.OFFICIAL_REPOSITORY
        return l.offered.values.mapNotNull { o ->
            val known = s.models.firstOrNull { it.id == o.id }
            // the main list downloads every catalog model from the official repository (desktop)
            if (official && known?.fromCatalog == true) return@mapNotNull null
            val status = when {
                known == null || !known.installed -> AiModelStatus.NOT_DOWNLOADED
                o.version != null && AiRepository.compareVersions(known.version, o.version) < 0 -> AiModelStatus.UPDATE_AVAILABLE
                else -> AiModelStatus.DOWNLOADED
            }
            AiOfferedLine(o.id, o.name ?: known?.name ?: o.id, o.version, taskText(o.task ?: known?.task ?: ""), o.bytes, o.licence, status)
        }
    }

    fun closeBrowse() = state.update { it.copy(browse = null) }

    fun installOffered(id: String) {
        val b = state.value.browse ?: return
        val o = state.value.listings[b.repository]?.offered?.get(id) ?: return
        if (o.task == "upscale") { message(AppText.get(R.string.aitm_upscale)); return }
        val existing = state.value.models.firstOrNull { it.id == id && (it.installed || it.status == "update_required") }
        val owner = existing?.let { origin(it) }
        val same = existing == null || owner == b.repository
        if (same) { start(id, o.name ?: id, b.repository); return }
        // desktop's "replace installed model?"
        val ownerText = when (owner) {
            AiPrefs.OFFICIAL_REPOSITORY -> AppText.get(R.string.aitm_official)
            AiPrefs.ORIGIN_FILE, null -> AppText.get(R.string.aitm_local_install)
            else -> owner
        }
        ask(AiQuestion("replace", AppText.get(R.string.aitm_replace_title), AppText.get(R.string.aitm_replace, id, ownerText, b.repository),
            AppText.get(R.string.aitm_replace_yes))) { yes -> if (yes) start(id, o.name ?: id, b.repository) }
    }

    /** desktop's "add" in "repositories": the shape, not listed yet, answers with models, then the trust question */
    fun addRepository(repo: String) {
        if (!AiPrefs.validRepository(repo)) { message(AppText.get(R.string.aitm_repo_malformed)); return }
        if (repo in prefs.ai.repositories()) { message(AppText.get(R.string.aitm_repo_listed)); return }
        networkReason()?.let { message(it); return }
        message(AppText.get(R.string.aitm_repo_checking, repo))
        AppEngine.scope.launch {
            val l = listing(repo, fresh = true)
            val n = l.offered.size
            if (l.error != null || n == 0) {
                message(AppText.get(R.string.aitm_repo_unusable, l.error ?: AppText.get(R.string.aitm_repo_none)))
                return@launch
            }
            message(null)
            ask(AiQuestion("add", AppText.get(R.string.aitm_add_title), AppText.plural(R.plurals.aitm_add, n, repo, n), AppText.get(R.string.aitm_add_yes))) { yes ->
                if (yes) runCatching {
                    AppHost.settings.update { it.copy(ai = it.ai.copy(thirdPartyRepositories = (it.ai.thirdPartyRepositories + repo).distinct())) }
                }
            }
        }
    }

    fun removeRepository(repo: String) {
        if (repo == AiPrefs.OFFICIAL_REPOSITORY) return
        AppHost.settings.update { it.copy(ai = it.ai.copy(thirdPartyRepositories = it.ai.thirdPartyRepositories - repo)) }
        if (state.value.browse?.repository == repo) closeBrowse()
    }

    // ---- darktable's installer and the download itself ----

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

    /** the release file, streamed to the cache with its SHA-256 checked; progress, cancellable */
    private suspend fun fetch(ctx: Context, id: String, url: String, o: AiRepository.Offered): File {
        val dir = File(ctx.cacheDir, "ai-downloads").apply { mkdirs() }
        val part = File(dir, "$id.dtmodel.part")
        val out = File(dir, "$id.dtmodel")
        part.delete()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        try {
            if (conn.responseCode != 200) error("download: HTTP ${conn.responseCode}")
            val total = o.bytes.takeIf { it > 0 } ?: conn.contentLengthLong.takeIf { it > 0 } ?: KNOWN[id]?.bytes ?: 1L
            val md = MessageDigest.getInstance("SHA-256")
            var n = 0L
            var last = 0L
            conn.inputStream.use { input ->
                part.outputStream().buffered(1 shl 16).use { os ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        if (!coroutineContext.isActive) throw kotlinx.coroutines.CancellationException("cancelled")
                        val k = input.read(buf)
                        if (k < 0) break
                        os.write(buf, 0, k)
                        md.update(buf, 0, k)
                        n += k
                        if (n - last > 1_000_000) {
                            last = n
                            state.update { it.copy(progress = it.progress + (id to (n.toFloat() / total).coerceIn(0f, 1f))) }
                        }
                    }
                }
            }
            check(md.digest().joinToString("") { "%02x".format(it) } == o.sha256) { AppText.get(R.string.aim_damaged) }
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
