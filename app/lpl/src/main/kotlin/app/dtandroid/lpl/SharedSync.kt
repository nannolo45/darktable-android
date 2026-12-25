// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import app.dtandroid.sidecars.UiWords

import app.dtandroid.sidecars.atomicWrite
import app.dtandroid.sidecars.readWhole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Where the app's shared items live (the engine's data.db for presets and styles, layouts.json for layouts).
 * The app implements it with the engine and its layout store; tests with a map.
 */
interface SharedPort {
    /** Every item this device would share now, with its own hash (4.5 "Finding local changes"). */
    suspend fun snapshot(): List<SharedLocal>
    /** Store a body (insert or replace); false = it needs a newer darktable, nothing was written. */
    suspend fun apply(body: JsonObject): Boolean
    /** Remove the item of [key]; nothing happens if there is none. */
    suspend fun delete(key: SharedKey)
    /** The engine's version; when it changes, items marked `unusable` are offered again (4.5). Null = not known yet. */
    suspend fun engineVersion(): String? = null
}

/**
 * PLAN.md 4.5 "Not shared": darktable's shipped styles (names starting `_l10n_`) and desktop's "last modified layout"
 * in every translation, from docs/design/R11-excluded-names.json (packed as a resource). The one place the phone
 * applies the exclusions: neither uploaded nor offered.
 */
class SharedExclusions(val stylePrefix: String, val layoutNames: Set<String>) {
    fun excluded(k: SharedKey) = when (k.kind) {
        SharedKind.STYLE -> k.name.startsWith(stylePrefix)
        SharedKind.LAYOUT -> k.name in layoutNames
        SharedKind.PRESET -> false
    }

    companion object {
        fun parse(text: String): SharedExclusions {
            val o = Json.parseToJsonElement(text) as JsonObject
            return SharedExclusions(o["style_prefix"].str() ?: error("no style_prefix"),
                o["layout_names"].arr()?.mapNotNull { it.str() }?.toSet() ?: error("no layout_names"))
        }

        val default: SharedExclusions by lazy {
            val text = SharedExclusions::class.java.getResourceAsStream("/dtandroid/lpl/R11-excluded-names.json")?.use { it.readBytes().decodeToString() }
                ?: error("R11-excluded-names.json is not packed")
            parse(text)
        }
    }
}

/**
 * The phone's settings for sharing (Settings › LightPhotoLibrary): on or off, which kinds, and what happens when
 * the same item was changed on two devices. Kept in `<file>`, written whole; null = in memory only.
 */
class SharedSettings(private val file: File?) {
    data class Values(
        val on: Boolean = true,
        val styles: Boolean = true,
        val presets: Boolean = true,
        val layouts: Boolean = true,
        val policy: SharedPolicy = SharedPolicy.ASK,
    ) {
        fun enabled(kind: SharedKind) = on && when (kind) {
            SharedKind.STYLE -> styles
            SharedKind.PRESET -> presets
            SharedKind.LAYOUT -> layouts
        }
    }

    private val _values = MutableStateFlow(load())
    val values: StateFlow<Values> = _values.asStateFlow()

    private fun load(): Values {
        val f = file ?: return Values()
        val o = readWhole(f)?.let { runCatching { Json.parseToJsonElement(it.decodeToString()) as JsonObject }.getOrNull() } ?: return Values()
        return Values(o["on"].bool() ?: true, o["styles"].bool() ?: true, o["presets"].bool() ?: true, o["layouts"].bool() ?: true,
            SharedPolicy.of(o["policy"].str()))
    }

    /** Throws [java.io.IOException] when the settings cannot be stored. */
    @Synchronized
    fun set(v: Values) {
        file?.let { f ->
            f.parentFile?.mkdirs()
            atomicWrite(f, buildJsonObject {
                put("on", v.on); put("styles", v.styles); put("presets", v.presets); put("layouts", v.layouts); put("policy", v.policy.json)
            }.toString().toByteArray())
        }
        _values.value = v
    }
}

/** What 4.5 says a device keeps per item ("What a device keeps"); [sentHash] = the hash of a copy the server holds as a conflict candidate (null for a deletion). */
data class SharedEntry(
    val id: Long,
    val key: SharedKey,
    val rev: Int,
    /** this device's own hash of the item right after the last upload or update; null = the device does not have it */
    val localHash: String?,
    val state: SharedState,
    val sentHash: String? = null,
)

/** One line of the review sheet. */
data class SharedRow(
    val meta: SharedMeta,
    val change: Change,
    /** for [Change.CONFLICT]: this device's side */
    val conflict: SharedConflict? = null,
    /** why this revision could not be taken in when it was last tried, null = it was not tried or nothing went wrong */
    val problem: String? = null,
) {
    enum class Change { NEW, CHANGED, DELETED, CONFLICT, UNUSABLE }

    val waits: Boolean get() = change != Change.UNUSABLE
    /** this revision of the item, for [SharedSync.hide] */
    val tag: String get() = "${meta.id}:${meta.rev}"
}

/** A line of "Sent from this phone". */
data class SharedSent(val name: String, val kind: SharedKind, val what: String, val at: Double)

/** What the screens show for one server. */
data class SharedView(
    val rows: List<SharedRow> = emptyList(),
    /** when the server was last asked; 0 = not yet */
    val checkedAt: Double = 0.0,
    /** what the last update did ("3 taken in · 1 still waiting"), null until one ran */
    val lastUpdate: String? = null,
    val sent: List<SharedSent> = emptyList(),
    /** the server lists `shared` and the phone shares */
    val active: Boolean = false,
    val error: String? = null,
    /** brief P6j: the update under way (or waiting for the server), null when none */
    val progress: SharedProgress? = null,
    /** the user hid the lighttable's banner, and nothing new came since */
    val hidden: Boolean = false,
) {
    val waiting: List<SharedRow> get() = rows.filter { it.waits }
    /** the devices the waiting changes come from, in the order first seen */
    val devices: List<String> get() = waiting.map { it.meta.deviceName.ifEmpty { UiWords.t("another device") } }.distinct()
}

/**
 * Brief P6j: where an update stands: [done] of [total] chosen items, the one under way ([current]); [waiting] = the
 * server did not answer, the update goes on by itself when it does.
 */
data class SharedProgress(val done: Int, val total: Int, val current: String? = null, val waiting: Boolean = false) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

    /** "Updating 37 of 216", or "Waiting for LightPhotoLibrary · 36 of 216 done" */
    val words: String get() = if (waiting) UiWords.tf("Waiting for LightPhotoLibrary · %d of %d done", done, total) else UiWords.tf("Updating %d of %d", minOf(done + 1, total), total)
}

/** The user's answers in the review sheet: items to take in, deletions (true = delete here too, false = keep), conflicts (`mine`, `theirs`, `both`). */
data class SharedChoices(
    val take: Set<Long> = emptySet(),
    val deletions: Map<Long, Boolean> = emptyMap(),
    val conflicts: Map<Long, String> = emptyMap(),
)

/**
 * Brief P3l, PLAN.md 4.5 (R11): the phone's side of shared styles, presets and module layouts, per server.
 * Uploads are automatic (not while "sync automatically" is off); taking in happens only in [update], when the user
 * asks. Comparisons are with the device's own hash, never the server's (4.5). Every call is blocking network work
 * on [Dispatchers.IO]; one server at a time (a mutex per server).
 */
class SharedSync(
    private val servers: ServerStore,
    private val dir: File?,
    private val clientOf: (ServerOrigin) -> LplClient,
    /** the server's last `server_caps`, null = not known yet */
    private val serverCaps: (ServerOrigin) -> Set<String>?,
    private val autoSync: () -> Boolean,
    val settings: SharedSettings = SharedSettings(null),
    private val clock: () -> Double = { System.currentTimeMillis() / 1000.0 },
    private val trace: (String) -> Unit = {},
    private val exclusions: () -> SharedExclusions = { SharedExclusions.default },
) {
    @Volatile var port: SharedPort? = null

    /** Brief P6j: bodies fetched together during an update ([PARALLEL]; 1 = one after the other, for measuring). */
    @Volatile var parallel: Int = PARALLEL

    private class Book(
        var since: Long = 0,
        val entries: MutableMap<Long, SharedEntry> = LinkedHashMap(),
        val meta: MutableMap<Long, SharedMeta> = LinkedHashMap(),
        val conflicts: MutableMap<Long, SharedConflict> = LinkedHashMap(),
        var checkedAt: Double = 0.0,
        var lastUpdate: String? = null,
        val sent: ArrayDeque<SharedSent> = ArrayDeque(),
        var stateSent: Boolean = false,
        var policySent: SharedPolicy? = null,
        var engineVersion: String? = null,
        /** brief P6j: the update chosen in the review sheet and not finished yet (kept on disk with the book) */
        var job: UpdateJob? = null,
        /** the items ([SharedRow.tag]) that waited when the user hid the banner: it stays hidden until another one waits */
        @Volatile var hidden: Set<String> = emptySet(),
        /**
         * Items that could not be taken in, by id: the revision and why. Following LPL does not try that revision again
         * (Review can). Not kept on disk: the next start of the app tries once more.
         */
        val failed: MutableMap<Long, Pair<Int, String>> = HashMap(),
    ) {
        fun entryOf(k: SharedKey) = entries.values.firstOrNull { it.key == k }
        fun metaOf(k: SharedKey) = meta.values.firstOrNull { it.key == k }
    }

    /**
     * Brief P6j: an update under way, kept in the book (one atomic write per item done): what is left of the user's
     * choices, in their order, and the counts so far. [fix] = items taken in whose own hash is read from the engine's
     * snapshot when the job ends (until then the server's hash stands in for it; nothing is uploaded meanwhile).
     */
    private class UpdateJob(
        val conflicts: LinkedHashMap<Long, String> = LinkedHashMap(),
        val take: ArrayList<Long> = ArrayList(),
        val deletions: LinkedHashMap<Long, Boolean> = LinkedHashMap(),
        val fix: LinkedHashSet<Long> = LinkedHashSet(),
        var total: Int = 0,
        var done: Int = 0,
        var taken: Int = 0,
        var unusable: Int = 0,
        var deleted: Int = 0,
        var kept: Int = 0,
        var failed: Int = 0,
        /** the user hid the banner: no progress and no summary in it */
        @Volatile var quiet: Boolean = false,
        /** it stopped once (the process ended, or the server did not answer) */
        var interrupted: Boolean = false,
        var waiting: Boolean = false,
        var current: String? = null,
    ) {
        /** Choices of a new Update while one is pending: those not in it yet are added at its end. */
        fun add(c: SharedChoices) {
            for ((id, ch) in c.conflicts) if (id !in conflicts) { conflicts[id] = ch; total++ }
            for (id in c.take) if (id !in take) { take += id; total++ }
            for ((id, d) in c.deletions) if (id !in deletions) { deletions[id] = d; total++ }
        }

        val progress get() = SharedProgress(done, total, current, waiting)

        fun toJson() = buildJsonObject {
            put("conflicts", buildJsonObject { for ((id, ch) in conflicts) put("$id", ch) })
            put("take", buildJsonArray { for (id in take) add(JsonPrimitive(id)) })
            put("deletions", buildJsonObject { for ((id, d) in deletions) put("$id", d) })
            put("fix", buildJsonArray { for (id in fix) add(JsonPrimitive(id)) })
            put("total", total); put("done", done); put("taken", taken); put("unusable", unusable); put("deleted", deleted); put("kept", kept); put("failed", failed); put("quiet", quiet)
            put("waiting", waiting)
        }

        companion object {
            fun fromJson(o: JsonObject?): UpdateJob? {
                o ?: return null
                val j = UpdateJob(total = o["total"].num()?.toInt() ?: 0, done = o["done"].num()?.toInt() ?: 0,
                    taken = o["taken"].num()?.toInt() ?: 0, unusable = o["unusable"].num()?.toInt() ?: 0,
                    deleted = o["deleted"].num()?.toInt() ?: 0, kept = o["kept"].num()?.toInt() ?: 0,
                    failed = o["failed"].num()?.toInt() ?: 0, quiet = o["quiet"].bool() ?: false,
                    // read from disk: the process that ran it ended
                    interrupted = true, waiting = o["waiting"].bool() ?: false)
                (o["conflicts"] as? JsonObject)?.forEach { (k, v) -> val id = k.toLongOrNull(); val ch = v.str(); if (id != null && ch != null) j.conflicts[id] = ch }
                o["take"].arr()?.forEach { v -> v.long()?.let { j.take += it } }
                (o["deletions"] as? JsonObject)?.forEach { (k, v) -> val id = k.toLongOrNull(); val d = v.bool(); if (id != null && d != null) j.deletions[id] = d }
                o["fix"].arr()?.forEach { v -> v.long()?.let { j.fix += it } }
                return j
            }
        }
    }

    private val books = ConcurrentHashMap<ServerOrigin, Book>()
    private val locks = ConcurrentHashMap<ServerOrigin, Mutex>()
    private val lastPoll = ConcurrentHashMap<ServerOrigin, Long>()

    private val _views = MutableStateFlow<Map<ServerOrigin, SharedView>>(emptyMap())
    /** Per server: what waits, the conflicts, what was sent. */
    val views: StateFlow<Map<ServerOrigin, SharedView>> = _views.asStateFlow()

    /** Whether the phone shares with [o]: the switch is on and the server listed `shared` in `server_caps`. */
    fun active(o: ServerOrigin): Boolean = settings.values.value.on && serverCaps(o)?.contains("shared") == true

    /** What the heartbeat to [o] adds to `caps`. */
    fun caps(o: ServerOrigin): List<String> = if (active(o)) listOf("shared") else emptyList()

    private fun lock(o: ServerOrigin) = locks.getOrPut(o) { Mutex() }

    // ------------------------------------------------------------------ the book on disk

    private fun file(o: ServerOrigin) = dir?.let { File(it, "${o.key}.json") }

    private fun book(o: ServerOrigin): Book = books.getOrPut(o) { load(o) }

    private fun load(o: ServerOrigin): Book {
        val f = file(o) ?: return Book()
        val obj = readWhole(f)?.let { runCatching { Json.parseToJsonElement(it.decodeToString()) as JsonObject }.getOrNull() } ?: return Book()
        val b = Book(since = obj["since"].long() ?: 0, checkedAt = obj["checked_at"].num() ?: 0.0, lastUpdate = obj["last_update"].str(),
            engineVersion = obj["engine_version"].str(), job = UpdateJob.fromJson(obj["job"] as? JsonObject),
            hidden = obj["hidden"].arr()?.mapNotNull { it.str() }?.toSet() ?: emptySet())
        for (e in obj["entries"].arr().orEmpty()) {
            val x = e as? JsonObject ?: continue
            val kind = SharedKind.of(x["kind"].str()) ?: continue
            val id = x["id"].long() ?: continue
            b.entries[id] = SharedEntry(id, SharedKey(kind, x["operation"].str() ?: "", x["op_version"].num()?.toInt() ?: 0, x["name"].str() ?: continue),
                x["rev"].num()?.toInt() ?: 0, x["local_hash"].str(), SharedState.of(x["state"].str()) ?: SharedState.OK, x["sent_hash"].str())
        }
        for (e in obj["meta"].arr().orEmpty()) SharedMeta.fromJson(e)?.let { b.meta[it.id] = it }
        for (e in obj["conflicts"].arr().orEmpty()) SharedConflict.fromJson(e)?.let { b.conflicts[it.itemId] = it }
        for (e in obj["sent"].arr().orEmpty()) {
            val x = e as? JsonObject ?: continue
            b.sent += SharedSent(x["name"].str() ?: continue, SharedKind.of(x["kind"].str()) ?: continue, x["what"].str() ?: "", x["at"].num() ?: 0.0)
        }
        return b
    }

    private fun save(o: ServerOrigin, b: Book) {
        val f = file(o) ?: return
        val obj = buildJsonObject {
            put("format", 1); put("since", b.since); put("checked_at", b.checkedAt)
            put("last_update", b.lastUpdate?.let { JsonPrimitive(it) } ?: JsonNull)
            put("engine_version", b.engineVersion?.let { JsonPrimitive(it) } ?: JsonNull)
            put("entries", buildJsonArray {
                for (e in b.entries.values) add(buildJsonObject {
                    put("id", e.id); put("kind", e.key.kind.json); put("operation", e.key.operation); put("op_version", e.key.opVersion)
                    put("name", e.key.name); put("rev", e.rev); put("local_hash", e.localHash?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("state", e.state.json); put("sent_hash", e.sentHash?.let { JsonPrimitive(it) } ?: JsonNull)
                })
            })
            put("meta", JsonArray(b.meta.values.map { it.toJson() }))
            put("conflicts", JsonArray(b.conflicts.values.map { it.toJson() }))
            put("sent", buildJsonArray { for (s in b.sent) add(buildJsonObject { put("name", s.name); put("kind", s.kind.json); put("what", s.what); put("at", s.at) }) })
            b.job?.let { put("job", it.toJson()) }
            put("hidden", buildJsonArray { for (t in b.hidden) add(JsonPrimitive(t)) })
        }
        runCatching { f.parentFile?.mkdirs(); atomicWrite(f, obj.toString().toByteArray()) }
            .onFailure { trace("shared: state of ${o.url} not written: ${it.message}") }
    }

    // ------------------------------------------------------------------ rules

    private fun enabled(k: SharedKind) = settings.values.value.enabled(k)
    private fun shared(k: SharedKey) = enabled(k.kind) && !exclusions().excluded(k)

    /** 4.5: a device clears its `unusable` marks when its engine version changes, so those items are offered again. */
    private fun engineChanged(b: Book, version: String?): Boolean {
        if (version == null || version == b.engineVersion) return false
        val first = b.engineVersion == null
        b.engineVersion = version
        if (first) return false
        var cleared = 0
        for (e in b.entries.values.toList()) if (e.state == SharedState.UNUSABLE) {
            b.entries[e.id] = e.copy(state = SharedState.OK, rev = 0); cleared++
        }
        if (cleared > 0) trace("shared: engine now $version: $cleared items that needed a newer darktable are offered again")
        return cleared > 0
    }

    /** The review sheet's lines (4.5 "Waiting"), and the greyed ones that need a newer darktable. */
    private fun rows(b: Book): List<SharedRow> {
        val out = ArrayList<SharedRow>()
        for (m in b.meta.values) {
            if (!shared(m.key)) continue
            val e = b.entries[m.id]
            val cf = b.conflicts[m.id]
            val problem = b.failed[m.id]?.takeIf { it.first == m.rev }?.second
            when {
                cf != null -> out += SharedRow(m, SharedRow.Change.CONFLICT, cf)
                e != null && e.rev >= m.rev -> if (e.state == SharedState.UNUSABLE && !m.deleted) out += SharedRow(m, SharedRow.Change.UNUSABLE)
                m.deleted -> if (e != null && e.localHash != null) out += SharedRow(m, SharedRow.Change.DELETED)
                e == null || e.localHash == null -> out += SharedRow(m, SharedRow.Change.NEW, problem = problem)
                else -> out += SharedRow(m, SharedRow.Change.CHANGED, problem = problem)
            }
        }
        return out.sortedWith(compareBy({ it.meta.key.kind.ordinal }, { it.meta.key.name }))
    }

    private fun publish(o: ServerOrigin, b: Book, error: String? = null) {
        val rows = rows(b)
        val waiting = rows.filter { it.waits }
        val hidden = b.job?.quiet ?: (waiting.isNotEmpty() && waiting.all { it.tag in b.hidden })
        val v = SharedView(rows, b.checkedAt, b.lastUpdate, b.sent.toList(), active(o), error, b.job?.progress, hidden)
        _views.update { it + (o to v) }
    }

    private fun merge(b: Book, items: List<SharedMeta>) { for (m in items) b.meta[m.id] = m }

    /**
     * After a poll: adopt items both sides already have alike (first sync, no conflict), and learn how a conflict was
     * resolved elsewhere (4.5 "Uploads": a `theirs` resolution is seen because the conflict is gone and the current hash
     * is not this device's; the item then waits, and the local copy is not a local change until the update).
     */
    private fun reconcile(b: Book, locals: Map<SharedKey, SharedLocal>) {
        for (m in b.meta.values) {
            if (!shared(m.key)) continue
            val l = locals[m.key]
            val e = b.entries[m.id]
            if (e == null) {
                if (!m.deleted && l != null && l.hash == m.hash) b.entries[m.id] = SharedEntry(m.id, m.key, m.rev, l.hash, SharedState.OK)
                continue
            }
            if (e.state == SharedState.CONFLICT && m.id !in b.conflicts) {
                b.entries[m.id] = when {
                    e.sentHash != null && !m.deleted && m.hash == e.sentHash -> e.copy(rev = m.rev, localHash = e.sentHash, state = SharedState.OK, sentHash = null)
                    e.sentHash == null && m.deleted -> e.copy(rev = m.rev, localHash = null, state = SharedState.OK)
                    else -> e.copy(state = SharedState.OK, localHash = l?.hash, sentHash = null)
                }
            } else if (e.state == SharedState.OK && !m.deleted && l != null && l.hash == m.hash && e.rev < m.rev) {
                // the same content arrived by another way (imported by hand, or the same change on both sides)
                b.entries[m.id] = e.copy(rev = m.rev, localHash = l.hash)
            }
        }
        for (cf in b.conflicts.values) b.entries[cf.itemId]?.let { e -> if (e.state != SharedState.CONFLICT) b.entries[cf.itemId] = e.copy(state = SharedState.CONFLICT) }
    }

    private fun noteSent(b: Book, key: SharedKey, what: String) {
        b.sent.addFirst(SharedSent(key.name, key.kind, what, clock()))
        while (b.sent.size > 20) b.sent.removeLast()
    }

    /** 4.5 "Uploads": PUT or DELETE every local change; true if anything was sent. */
    private fun upload(b: Book, locals: Map<SharedKey, SharedLocal>, c: LplClient, agent: String): Boolean {
        var sent = false
        for (l in locals.values) {
            val e = b.entryOf(l.key)
            val base = when {
                e == null -> {
                    val m = b.metaOf(l.key)
                    if (m != null && !m.deleted && m.hash == l.hash) continue
                    0
                }
                e.state == SharedState.CONFLICT -> continue
                e.localHash == l.hash -> continue
                else -> e.rev
            }
            val w = try {
                c.sharedPut(agent, l, clock(), base)
            } catch (x: LplException) {
                // 400 {"error": "hash_mismatch"}: the server computed another hash from the body. A bug on one side, not a
                // conflict: logged, the item is left as it is and tried again at the next pass
                if (x.failure != LplFailure.REFUSED || x.status != 400) throw x
                trace("shared: ${l.key.kind.json} '${l.key.name}' refused by the server (${x.message}); hash ${l.hash}")
                continue
            }
            sent = true
            when (w) {
                is SharedWrite.Stored -> {
                    val keepRev = w.decided == "theirs"
                    b.entries[w.id] = SharedEntry(w.id, l.key, if (keepRev) (e?.rev ?: 0) else w.rev, l.hash, SharedState.OK)
                    noteSent(b, l.key, if (keepRev) "not taken: the other device's change was newer" else if (e == null || e.localHash == null) "new" else "changed")
                    trace("shared: sent ${l.key.kind.json} '${l.key.name}' rev ${w.rev}" + (w.decided?.let { " (decided: $it)" } ?: ""))
                }
                is SharedWrite.Conflict -> {
                    val m = w.item
                    if (m != null) b.meta[m.id] = m
                    val id = m?.id ?: e?.id ?: continue
                    b.entries[id] = SharedEntry(id, l.key, e?.rev ?: 0, e?.localHash, SharedState.CONFLICT, l.hash)
                    b.conflicts[id] = SharedConflict(id, clock(), false)
                    trace("shared: ${l.key.kind.json} '${l.key.name}' changed elsewhere too: conflict")
                }
            }
        }
        for (e in b.entries.values.toList()) {
            if (!shared(e.key) || e.state == SharedState.CONFLICT || e.state == SharedState.UNUSABLE || e.localHash == null) continue
            if (e.key in locals) continue
            val m = b.meta[e.id]
            if (m != null && m.deleted) { b.entries[e.id] = e.copy(localHash = null, rev = maxOf(e.rev, m.rev)); continue }
            val w = c.sharedDelete(agent, e.id, e.rev, clock())
            sent = true
            when (w) {
                is SharedWrite.Stored -> {
                    b.entries[e.id] = e.copy(rev = w.rev, localHash = null, state = SharedState.OK)
                    noteSent(b, e.key, "deleted")
                    trace("shared: deleted ${e.key.kind.json} '${e.key.name}'")
                }
                is SharedWrite.Conflict -> {
                    w.item?.let { b.meta[it.id] = it }
                    b.entries[e.id] = e.copy(state = SharedState.CONFLICT, sentHash = null)
                    b.conflicts[e.id] = SharedConflict(e.id, clock(), true)
                }
            }
        }
        return sent
    }

    private fun sendState(b: Book, c: LplClient, agent: String) {
        val policy = settings.values.value.policy
        c.sharedState(agent, b.entries.values.associate { it.id to (it.rev to it.state) }, policy)
        b.stateSent = true
        b.policySent = policy
    }

    // ------------------------------------------------------------------ passes

    /**
     * One pass with [o]: ask what changed, compare with this phone's items, send local changes (unless automatic sync is
     * off or [upload] is false) and the state. Does nothing while sharing is not active with [o]. Network failures are
     * kept in the view and thrown as [LplException] only to callers that want them ([throwing]).
     */
    suspend fun pass(o: ServerOrigin, upload: Boolean = true, throwing: Boolean = false): Unit = withContext(Dispatchers.IO) {
        val port = port ?: return@withContext
        if (!active(o) || servers.get(o) == null) { _views.update { m -> m[o]?.let { m + (o to it.copy(active = false)) } ?: m }; return@withContext }
        lock(o).withLock {
            val b = book(o)
            val c = clientOf(o)
            val agent = servers.installId
            try {
                // brief P6j: an update that stopped (process ended, server gone) goes on first, without asking again
                if (b.job != null && runJob(o, b, port) == null) return@withLock
                val list = c.sharedList(agent, b.since)
                merge(b, list.items)
                b.since = list.seq
                b.conflicts.clear(); for (cf in list.conflicts) b.conflicts[cf.itemId] = cf
                b.checkedAt = clock()
                lastPoll[o] = System.currentTimeMillis()
                val locals = port.snapshot().filter { shared(it.key) }.associateBy { it.key }
                val cleared = engineChanged(b, port.engineVersion())
                reconcile(b, locals)
                // once on start, before anything is uploaded: the server then knows this phone's policy for a conflict
                if (!b.stateSent || cleared || b.policySent != settings.values.value.policy) sendState(b, c, agent)
                val sent = upload && autoSync() && b.job == null && upload(b, locals, c, agent)
                if (sent) sendState(b, c, agent)
                save(o, b)
                publish(o, b)
                // LPL's copy is followed (Tom, 19 Dec 2026): new and changed items come in by themselves, as if Update
                // had been pressed for them; deletions, conflicts and unusable items stay in the review sheet
                if (list.auto && autoSync() && b.job == null) {
                    // an item that could not be taken in is not tried again every minute: it waits in the review sheet
                    val rows = rows(b).filter { (it.change == SharedRow.Change.NEW || it.change == SharedRow.Change.CHANGED) && it.problem == null }
                    val take = rows.map { it.meta.id }
                    if (take.isNotEmpty()) {
                        trace("shared: following LPL, taking in ${take.size} new or changed")
                        b.job = UpdateJob(quiet = rows.all { it.tag in b.hidden }).also { it.add(SharedChoices(take = take.toSet())) }
                        save(o, b)
                        publish(o, b)
                        runJob(o, b, port)
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                save(o, b)
                publish(o, b, errorText(e))
                if (throwing) throw e
            }
        }
    }

    /** [pass] with every added server that shares. */
    suspend fun passAll(upload: Boolean = true) { for (s in servers.list()) pass(s.origin, upload) }

    /** At most once a minute per server while the app is open (4.5: polling). */
    suspend fun pollIfDue(nowMs: Long = System.currentTimeMillis()) {
        for (s in servers.list()) {
            val last = lastPoll[s.origin] ?: 0L
            // brief P6j: an update waiting for the server is tried again sooner
            val every = if (books[s.origin]?.job != null) RETRY_MS else POLL_MS
            if (nowMs - last >= every) { lastPoll[s.origin] = nowMs; pass(s.origin) }
        }
    }

    /** The view from disk, before any call (for the list right after the app starts). */
    fun showStored() { for (s in servers.list()) { val b = book(s.origin); publish(s.origin, b) } }

    /** Brief P6j: whether an update chosen in the review sheet is not finished, with any server (the sync service runs for it). */
    fun hasJob(): Boolean = servers.list().any { book(it.origin).job != null }

    /** Brief P6j: whether such an update waits because its server did not answer. */
    fun jobWaiting(): Boolean = servers.list().any { book(it.origin).job?.waiting == true }

    /** Brief P6j: every pending update goes on (at start, on reconnection, from the sync service and the background job). */
    suspend fun resumeAll() { for (s in servers.list()) if (book(s.origin).job != null) pass(s.origin) }

    /**
     * Brief P3l: "Update" in the review sheet. Resolves the conflicts as chosen, takes in the chosen items, deletes or
     * keeps the chosen deletions, then reports the state. Returns the summary the list's banner shows.
     *
     * Brief P6j: the choices are first stored with the book as a job, and the book is saved after every item, so a
     * process that ends or a server that stops answering leaves the rest to be done: [pass] carries it on without asking
     * again. Returns null when the server stopped answering (the job waits; the view says so), throws on other failures
     * (the job is dropped, the items stay offered). [onStored] is told once the job is on disk (the app starts its sync
     * service then, which keeps the process while the update runs).
     */
    suspend fun update(o: ServerOrigin, choices: SharedChoices, onStored: () -> Unit = {}): String? = withContext(Dispatchers.IO) {
        val port = port ?: throw IllegalStateException("no engine for shared items")
        lock(o).withLock {
            val b = book(o)
            b.job = (b.job ?: UpdateJob()).also { it.add(choices); it.quiet = false }
            save(o, b)
            publish(o, b)
            runCatching(onStored)
            try {
                runJob(o, b, port)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                publish(o, b, errorText(e))
                throw e
            }
        }
    }

    /** Fetch the bodies of [ids] at once (brief P6j: at most [parallel] requests together; LPL has no call for several). */
    private suspend fun fetch(c: LplClient, ids: List<Long>): List<Result<Pair<SharedMeta, JsonObject>>> = coroutineScope {
        ids.map { id -> async(Dispatchers.IO) { runCatching { c.sharedGet(id) } } }.awaitAll()
    }

    /** Whether a failure leaves the job waiting (as the photo sync waits: no answer, password, certificate). */
    private fun waits(e: Exception) = e is LplException && (e.transient || e.failure == LplFailure.UNAUTHORIZED || e.failure == LplFailure.TLS)

    /** Carry out [b]'s job under the lock; the summary, or null when it waits for the server. */
    private suspend fun runJob(o: ServerOrigin, b: Book, port: SharedPort): String? {
        val job = b.job ?: return null
        val c = clientOf(o)
        val agent = servers.installId
        job.waiting = false
        publish(o, b)
        fun step() { job.done++; save(o, b); publish(o, b) }
        // one item that cannot be fetched or stored is left out and the others go on (it used to end the whole update,
        // which then began again with the same item a minute later: "1 of 4" for hours, owner, 25 Dec 2026)
        fun failed(id: Long, rev: Int, e: Throwable) {
            trace("shared: '${b.meta[id]?.key?.name}' not taken in: ${e.message}")
            b.failed[id] = rev to ((e as? LplException)?.userText ?: e.message ?: e.javaClass.simpleName)
            job.failed++
            job.take.remove(id)
            step()
        }
        try {
            val present = port.snapshot().associateBy { it.key }
            while (job.conflicts.isNotEmpty()) {
                val (id, choice) = job.conflicts.entries.first()
                val before = b.meta[id]
                job.current = before?.key?.name
                val changed = try {
                    c.sharedResolve(agent, id, choice)
                } catch (e: LplException) {
                    // after an interruption the answer may have been lost after the server resolved it: no open conflict now
                    if (!job.interrupted || waits(e) || e.failure != LplFailure.REFUSED) throw e
                    trace("shared: conflict on '${before?.key?.name}' was resolved before the interruption (${e.message})")
                    null
                }
                job.conflicts.remove(id)
                b.conflicts.remove(id)
                if (changed == null) {
                    if (choice == "theirs" && id !in job.take) job.take += id else job.done++
                    save(o, b); publish(o, b)
                    continue
                }
                merge(b, changed)
                val m = b.meta[id]
                if (m == null) { step(); continue }
                val e = b.entries[id] ?: SharedEntry(id, m.key, 0, present[m.key]?.hash, SharedState.OK)
                var moved = false
                when (choice) {
                    "mine" -> b.entries[id] = e.copy(rev = m.rev, localHash = e.sentHash, state = SharedState.OK, sentHash = null)
                    "both" -> {
                        b.entries[id] = e.copy(rev = m.rev, localHash = e.sentHash, state = SharedState.OK, sentHash = null)
                        for (x in changed) if (x.id != id && !x.deleted && x.id !in job.take) { job.take += x.id; job.total++ }
                    }
                    else -> {
                        b.entries[id] = e.copy(state = SharedState.OK, localHash = present[m.key]?.hash, sentHash = null)
                        if (m.deleted) {
                            if (present[m.key] != null) { job.deletions[id] = true; moved = true }
                            else b.entries[id] = e.copy(rev = m.rev, localHash = null, state = SharedState.OK, sentHash = null)
                        } else if (id !in job.take) { job.take += id; moved = true }
                    }
                }
                trace("shared: conflict on '${before?.key?.name ?: m.key.name}' resolved: $choice")
                // "theirs" goes on as the item it brings (taken in or deleted): counted there
                if (moved) { save(o, b); publish(o, b) } else step()
            }
            while (job.take.isNotEmpty()) {
                // fetched together, applied one by one in the user's order; the book is saved after each
                val chunk = job.take.take(parallel.coerceAtLeast(1))
                val got = fetch(c, chunk)
                for ((i, id) in chunk.withIndex()) {
                    val (m, body) = got[i].getOrElse { e ->
                        if (e !is Exception || e is kotlinx.coroutines.CancellationException || waits(e)) throw e
                        job.current = b.meta[id]?.key?.name
                        failed(id, b.meta[id]?.rev ?: 0, e)
                        null
                    } ?: continue
                    job.current = m.key.name
                    b.meta[m.id] = m
                    if (!m.deleted && shared(m.key)) {
                        val stored = try {
                            port.apply(body)
                        } catch (e: IllegalStateException) {
                            throw e // cancelled, or no engine: nothing to do with this item
                        } catch (e: Exception) {
                            failed(id, m.rev, e)
                            continue
                        }
                        b.failed.remove(m.id)
                        if (stored) {
                            b.entries[m.id] = SharedEntry(m.id, m.key, m.rev, m.hash, SharedState.OK)
                            job.fix += m.id
                            job.taken++
                        } else {
                            val e = b.entries[m.id] ?: SharedEntry(m.id, m.key, 0, present[m.key]?.hash, SharedState.OK)
                            b.entries[m.id] = e.copy(rev = m.rev, state = SharedState.UNUSABLE)
                            job.unusable++
                        }
                    }
                    job.take.remove(id)
                    step()
                }
            }
            while (job.deletions.isNotEmpty()) {
                val (id, del) = job.deletions.entries.first()
                val m = b.meta[id]
                if (m != null) {
                    job.current = m.key.name
                    val e = b.entries[id] ?: SharedEntry(id, m.key, 0, present[m.key]?.hash, SharedState.OK)
                    if (del) {
                        port.delete(m.key)
                        b.entries[id] = e.copy(rev = m.rev, localHash = null, state = SharedState.OK)
                        job.deleted++
                    } else {
                        b.entries[id] = e.copy(rev = m.rev, state = SharedState.KEPT)
                        job.kept++
                    }
                }
                job.deletions.remove(id)
                step()
            }
            // this phone's own hash of what it took in (4.5: comparisons are with the device's own hash)
            if (job.fix.isNotEmpty()) {
                val after = port.snapshot().associateBy { it.key }
                for (id in job.fix) b.entries[id]?.let { e -> if (e.state == SharedState.OK) b.entries[id] = e.copy(localHash = after[e.key]?.hash) }
                job.fix.clear()
                save(o, b)
            }
            job.current = null
            sendState(b, c, agent)
            b.job = null
            val still = rows(b).count { it.waits }
            b.lastUpdate = listOfNotNull(
                "${job.taken} taken in".takeIf { job.taken > 0 || (job.deleted == 0 && job.kept == 0 && job.failed == 0) },
                "${job.deleted} deleted here".takeIf { job.deleted > 0 },
                "${job.kept} kept on this phone".takeIf { job.kept > 0 },
                "${job.unusable} need a newer darktable".takeIf { job.unusable > 0 },
                "${job.failed} could not be taken in".takeIf { job.failed > 0 },
                "$still still waiting".takeIf { still > 0 },
            ).joinToString(" · ")
            val summary = b.lastUpdate!!
            if (job.quiet) b.lastUpdate = null
            save(o, b)
            publish(o, b)
            return summary
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) { save(o, b); throw e }
            if (waits(e)) {
                job.waiting = true
                job.interrupted = true
                save(o, b)
                publish(o, b, errorText(e))
                trace("shared: update waits for ${o.url} at ${job.done} of ${job.total}: ${e.message}")
                return null
            }
            b.job = null
            save(o, b)
            throw e
        }
    }

    private fun errorText(e: Exception) = (e as? LplException)?.userText ?: UiWords.tf("styles, presets or layouts could not be read or written here: %s", e.message)

    /**
     * The user hid the lighttable's banner: it stays away, also while these items are taken in, until another item or a
     * newer revision waits. The items stay in the review sheet and in the settings. Shown at once; written when the
     * update under way (if any) lets go of the book, which itself writes it with every item.
     */
    suspend fun hide(o: ServerOrigin) {
        val b = books[o] ?: return
        // from the published view: the book itself may be changing under an update
        b.hidden = _views.value[o]?.waiting?.map { it.tag }?.toSet().orEmpty()
        b.job?.quiet = true
        _views.update { m -> m[o]?.let { m + (o to it.copy(hidden = true)) } ?: m }
        withContext(Dispatchers.IO) { lock(o).withLock { save(o, b); publish(o, b, _views.value[o]?.error) } }
    }

    /** Forget the "after an update" line. */
    fun dismissSummary(o: ServerOrigin) {
        val b = books[o] ?: return
        b.lastUpdate = null
        save(o, b)
        publish(o, b)
    }

    companion object {
        const val POLL_MS = 60_000L
        /** brief P6j: how soon an update waiting for its server is tried again while the app is open */
        const val RETRY_MS = 10_000L
        /** brief P6j: bodies fetched together (LPL has no call for several items; PLAN.md 4.5 is not changed) */
        const val PARALLEL = 4
    }
}
