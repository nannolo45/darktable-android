// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Brief ai-tab-parity: desktop's preferences › AI that the app keeps (the engine cannot reach the network, P10a, so
 * the app checks repositories and downloads). Desktop's keys and defaults (data/darktableconfig.xml.in):
 * - [autoCheckUpdates]: plugins/ai/auto_check_updates, default on ("automatically check for model updates");
 * - [thirdPartyRepositories]: plugins/ai/third_party_repositories, default none ("owner/repo" each); the official
 *   repository (plugins/ai/repository, default darktable-org/darktable-ai) is fixed, as in desktop's dialog;
 * - [active]: plugins/ai/models/active/<task>: desktop's per-model "enabled" (one model per task, "" = none); only the
 *   tasks the user chose are kept, the others follow darktable (its default model for the task);
 * - [provider]: plugins/ai/provider ("AI acceleration"), default auto; here auto or CPU;
 * - [origins]: where each installed model came from ("owner/repo" or [ORIGIN_FILE]), desktop's
 *   plugins/ai/models/<id>/repository (darktable's own record says "file" for everything the app installs).
 */
data class AiPrefs(
    val autoCheckUpdates: Boolean = true,
    val thirdPartyRepositories: List<String> = emptyList(),
    val active: Map<String, String> = emptyMap(),
    val provider: String = PROVIDER_DEFAULT,
    val origins: Map<String, String> = emptyMap(),
) {
    /** official first, then the additional ones, malformed and doubled entries left out (desktop's get_repositories) */
    fun repositories(): List<String> = (listOf(OFFICIAL_REPOSITORY) + thirdPartyRepositories).filter { validRepository(it) }.distinct()

    /** darktablerc keys the engine takes (dtb_conf_set), sent at start and at every change */
    fun engineConf(): List<Pair<String, String>> =
        active.filterKeys { it in TASKS }.map { (t, id) -> "$ACTIVE_PREFIX$t" to id } + (PROVIDER_KEY to provider)

    fun toJson(): JsonObject = buildJsonObject {
        put("auto_check_updates", autoCheckUpdates)
        put("third_party_repositories", JsonArray(thirdPartyRepositories.map { JsonPrimitive(it) }))
        put("active", buildJsonObject { for ((k, v) in active) put(k, v) })
        put("provider", provider)
        put("origins", buildJsonObject { for ((k, v) in origins) put(k, v) })
    }

    companion object {
        const val OFFICIAL_REPOSITORY = "darktable-org/darktable-ai"
        const val ORIGIN_FILE = "file"
        const val ACTIVE_PREFIX = "plugins/ai/models/active/"
        const val PROVIDER_KEY = "plugins/ai/provider"
        const val PROVIDER_DEFAULT = "auto"
        /** desktop's combo on this platform (ai/backend_common.c dt_ai_providers_bundled): auto and CPU */
        val PROVIDERS = listOf("auto", "CPU")
        /** the tasks darktable dispatches on (common/ai_models.c _task_labels) */
        val TASKS = listOf("mask", "denoise", "rawdenoise", "upscale")
        private val REPO = Regex("^[a-zA-Z0-9._-]+/[a-zA-Z0-9._-]+$")

        /** desktop's DT_AI_REPO_PATTERN */
        fun validRepository(r: String) = REPO.matches(r)

        fun fromJson(o: JsonObject?): AiPrefs {
            if (o == null) return AiPrefs()
            fun map(k: String) = (o[k] as? JsonObject)?.mapNotNull { (a, b) -> (b as? JsonPrimitive)?.contentOrNull?.let { a to it } }?.toMap().orEmpty()
            return AiPrefs(
                autoCheckUpdates = (o["auto_check_updates"] as? JsonPrimitive)?.booleanOrNull ?: true,
                thirdPartyRepositories = (o["third_party_repositories"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.filter { validRepository(it) && it != OFFICIAL_REPOSITORY }?.distinct().orEmpty(),
                active = map("active").filterKeys { it in TASKS },
                provider = (o["provider"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in PROVIDERS } ?: PROVIDER_DEFAULT,
                origins = map("origins"),
            )
        }
    }
}

/**
 * Brief ai-tab-parity: what desktop reads from a model repository (common/ai_models.c): releases-index.json names the
 * release for this darktable version, versions.json lists its models. Pure functions, so the unit tests can run them.
 */
object AiRepository {
    data class Offered(
        val id: String, val version: String?, val sha256: String, val name: String?, val description: String?,
        val task: String?, val licence: String?, val bytes: Long,
    )

    /** raw.githubusercontent.com/<repo>/HEAD/releases-index.json (desktop's _find_latest_compatible_release) */
    fun indexUrl(repo: String) = "https://raw.githubusercontent.com/$repo/HEAD/releases-index.json"
    fun versionsUrl(repo: String, tag: String) = "https://github.com/$repo/releases/download/$tag/versions.json"
    fun assetUrl(repo: String, tag: String, id: String) = "https://github.com/$repo/releases/download/$tag/$id.dtmodel"

    /**
     * The darktable line of the pinned upstream commit. The engine is built from a shallow submodule without tags, so
     * darktable reports its version as the bare commit ("04477d3", "04477d3-dirty") and desktop's X.Y.Z prefix is
     * missing; that commit is on the 5.7 development line (git describe: 5.7.0+1093~g04477d32a0). Update it with the
     * upstream pin (owner, 21 Dec 2026: model download answered "no compatible release ... for darktable 04477d3").
     */
    const val PINNED_LINE = "5.7.0"

    /**
     * "5.7.0+156~gabc" -> "5.7.0" (desktop's _get_darktable_version_prefix); a bare commit id -> [PINNED_LINE];
     * null otherwise
     */
    fun versionPrefix(darktable: String): String? = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(darktable)?.value
        ?: PINNED_LINE.takeIf { Regex("^g?[0-9a-f]{7,40}(-dirty)?$").matches(darktable.trim()) }

    /** the release tag compatible with [darktableVersion], or null */
    fun releaseTag(indexJson: String, darktableVersion: String): String? = runCatching {
        val v = versionPrefix(darktableVersion) ?: return null
        (Json.parseToJsonElement(indexJson).jsonObject["compatible_releases"] as? JsonObject)?.get(v)?.let { (it as? JsonPrimitive)?.contentOrNull }
    }.getOrNull()

    /**
     * versions.json's models; entries without a "sha256:" digest or with an id that cannot name a folder are dropped,
     * as desktop does (dt_ai_models_fetch_repository_list); sorted by id
     */
    fun offered(versionsJson: String): List<Offered> = runCatching {
        val models = Json.parseToJsonElement(versionsJson).jsonObject["models"] as? JsonObject ?: return emptyList()
        models.mapNotNull { (id, v) ->
            val o = v as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
            val sha = s("sha256")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:") ?: return@mapNotNull null
            if (!validModelId(id)) return@mapNotNull null
            Offered(id, s("version"), sha.lowercase(), s("name"), s("description"), s("task"), s("license"),
                (o["size"] as? JsonPrimitive)?.longOrNull ?: (o["size"] as? JsonPrimitive)?.intOrNull?.toLong() ?: 0L)
        }.sortedBy { it.id }
    }.getOrElse { emptyList() }

    /** common/ai_models.c _valid_model_id */
    fun validModelId(id: String) = id.isNotEmpty() && '/' !in id && '\\' !in id && id != "." && id != ".."

    /** desktop's _version_compare: "X.Y" numerically; -1, 0, 1 */
    fun compareVersions(a: String?, b: String?): Int {
        fun parts(s: String?): Pair<Int, Int> {
            val p = (s ?: "").split('.')
            return (p.getOrNull(0)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0) to (p.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0)
        }
        val (ax, ay) = parts(a)
        val (bx, by) = parts(b)
        return when { ax != bx -> if (ax < bx) -1 else 1; ay != by -> if (ay < by) -1 else 1; else -> 0 }
    }

    /**
     * Desktop's _apply_updates: an installed model has an update when the repository it came from (no record: the
     * official one) publishes a newer version; models imported from a file have no repository to go back to.
     */
    fun hasUpdate(installedVersion: String?, origin: String?, repo: String, offered: Offered?): Boolean {
        if (offered == null || origin == AiPrefs.ORIGIN_FILE) return false
        if ((origin ?: AiPrefs.OFFICIAL_REPOSITORY) != repo) return false
        return offered.version != null && compareVersions(installedVersion, offered.version) < 0
    }
}
