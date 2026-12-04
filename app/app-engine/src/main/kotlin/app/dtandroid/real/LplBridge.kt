// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.ArrivingTile
import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LplLine
import app.dtandroid.darkroom.ui.LplOutgoing
import app.dtandroid.darkroom.ui.LplStrip
import app.dtandroid.darkroom.ui.lplStripLine
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.lpl.BatchView
import app.dtandroid.lpl.PhotoRecord
import app.dtandroid.lpl.PhotoStatus
import app.dtandroid.lpl.ServerOrigin
import app.dtandroid.lpl.Step
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Brief P8h item 6: the LightPhotoLibrary bridge as an add-on, switched on and off in Settings › add-ons. This is the one
 * host interface the rest of the app asks: whether the bridge is on, what the lighttable shows of it (the module, the
 * activity strip, the arrival banner, tiles of photos still arriving), and what happens when a photo arrives. Off: no
 * heartbeat, no network, no sync service, no background job; photos already on the phone stay and open as they are.
 * See docs/design/lpl-addon.md for the boundary and what a separate add-on app would need.
 */
object LplBridge {
    private val _on = MutableStateFlow(false)
    /** Whether the bridge is on now (collected by the screens). */
    val enabled: StateFlow<Boolean> = _on.asStateFlow()

    /** Whether the bridge is on (for code that does not collect). */
    val on: Boolean get() = _on.value

    private var arrivals: Job? = null

    /**
     * At the app's start: the setting, written once for an install from before P8h (on when a server is set up, so an
     * existing setup keeps working; a fresh install is off).
     */
    @Synchronized
    fun init() {
        val prefs = AppHost.settings.values.value
        val hasServer = runCatching { AppHost.servers.list().isNotEmpty() }.getOrDefault(false)
        if (prefs.lplBridge == null) runCatching { AppHost.settings.update { it.copy(lplBridge = hasServer) } }
        _on.value = AppHost.settings.values.value.lplBridgeOn(hasServer)
        if (_on.value) collectArrivals()
    }

    /** Settings › add-ons › "LightPhotoLibrary bridge". Throws [java.io.IOException] when the setting cannot be stored. */
    @Synchronized
    fun setOn(on: Boolean) {
        AppHost.settings.update { it.copy(lplBridge = on) }
        _on.value = on
        if (on) { collectArrivals(); AppHost.foreground() } else { arrivals?.cancel(); arrivals = null; AppHost.bridgeOff() }
    }

    // ------------------------------------------------------------------ item 3: arrivals

    private val _arrivedOutside = MutableStateFlow<Set<String>>(emptySet())
    /** Brief P8h item 3: photos (paths) that arrived while outside the lighttable's collection, until "show them" or "not now". */
    val arrivedOutside: StateFlow<Set<String>> = _arrivedOutside.asStateFlow()

    private fun collectArrivals() {
        if (arrivals?.isActive == true) return
        arrivals = AppEngine.scope.launch {
            AppHost.agent.arrivals.collect { (o, id) -> arrived(o, id) }
        }
    }

    /** A photo's original is on the phone: index its folder now; note it when the lighttable's collection does not show it. */
    private fun arrived(o: ServerOrigin, id: Long) {
        AppLibrary.arrived(AppHost.work.folder(o, id), o.key) { rows ->
            val c = AppHost.lighttable.state.value.collection
            val outside = rows.filter { it.version == 0 && !c.matches(it) }.map { it.path }
            if (outside.isNotEmpty()) _arrivedOutside.update { it + outside }
        }
    }

    /** "show them": the collection becomes LightPhotoLibrary's photos (every server). */
    fun showArrived() {
        AppHost.lighttable.setCollection(Collection(CollectionRule(CollectionKind.LPL, CollectionRule.LPL_ANY)))
        _arrivedOutside.value = emptySet()
    }

    fun dismissArrived() { _arrivedOutside.value = emptySet() }

    /** "N photos arrived from LightPhotoLibrary · they aren't in the current collection"; null when none waits. */
    fun bannerText(n: Int): String? = if (n <= 0) null else
        "$n photo${if (n == 1) "" else "s"} arrived from LightPhotoLibrary · ${if (n == 1) "it isn't" else "they aren't"} in the current collection"

    // ------------------------------------------------------------------ items 1 and 2: what the lighttable shows

    /** when each download was first seen, and its bytes then (for the estimate of the time left) */
    private val firstSeen = java.util.concurrent.ConcurrentHashMap<Pair<ServerOrigin, Long>, Pair<Long, Long>>()

    /** Brief P8h item 1: the incoming part from the batches of every server; null when no batch is running or just stopped. */
    fun incoming(batches: Map<ServerOrigin, BatchView>, progress: Map<Pair<ServerOrigin, Long>, app.dtandroid.lpl.Progress>,
                 records: List<PhotoRecord>, now: Long = System.currentTimeMillis()): LplIncoming? {
        firstSeen.keys.retainAll(progress.keys)
        for ((k, p) in progress) firstSeen.putIfAbsent(k, now to p.done)
        val views = batches.values.filter { it.running || it.stopped }
        if (views.isEmpty()) return null
        val total = views.sumOf { it.total }
        val processed = views.sumOf { it.processed }
        val done = views.sumOf { it.onPhone }
        val running = views.any { it.running }
        // the file being copied now: the first download in progress
        val cur = progress.entries.firstOrNull()
        val name = cur?.let { (k, _) -> records.firstOrNull { it.server == k.first && it.id == k.second }?.filename }
        val eta = cur?.let { (k, p) ->
            val (t0, b0) = firstSeen[k] ?: return@let null
            val secs = (now - t0) / 1000.0
            val rate = (p.done - b0) / secs
            if (p.total <= 0 || secs < ETA_AFTER_S || rate <= 0) null else ((p.total - p.done) / rate).toLong()
        }
        return LplIncoming(done = done, total = total, fraction = if (total > 0) processed.toFloat() / total else 0f, running = running,
            file = name, bytesDone = cur?.value?.done ?: 0L, bytesTotal = cur?.value?.total ?: 0L, etaSeconds = eta,
            stoppedLine = views.firstNotNullOfOrNull { it.stoppedLine })
    }

    /** Brief P8h item 1: the edits being sent now, with their step. */
    fun outgoing(steps: Map<Pair<ServerOrigin, Long>, Step>, records: List<PhotoRecord>): List<LplOutgoing> =
        steps.entries.filter { it.value.step != Step.DOWNLOADING }.mapNotNull { (k, s) ->
            val r = records.firstOrNull { it.server == k.first && it.id == k.second } ?: return@mapNotNull null
            // the step words are LPL's own (R16): "sending edit", "rendering preview", "sending preview", "exporting"
            LplOutgoing(r.filename, s.step, s.progress?.toFloat())
        }

    /** Brief P8h item 2: the strip while something moves; null when the setting is off or nothing runs. */
    fun strip(show: Boolean, incoming: LplIncoming?, outgoing: List<LplOutgoing>): LplStrip? {
        if (!show) return null
        val line = lplStripLine(incoming, outgoing.size) ?: return null
        val fraction = incoming?.takeIf { it.running }?.fraction ?: outgoing.firstOrNull()?.fraction
        return LplStrip(line, fraction)
    }

    /** Brief P8h item 2: tiles for the photos being copied now, and one for those still waiting in the batch. */
    fun arrivingTiles(incoming: LplIncoming?, progress: Map<Pair<ServerOrigin, Long>, app.dtandroid.lpl.Progress>,
                      records: List<PhotoRecord>): List<ArrivingTile> {
        if (incoming == null || !incoming.running) return emptyList()
        val now = progress.mapNotNull { (k, p) ->
            records.firstOrNull { it.server == k.first && it.id == k.second && it.status == PhotoStatus.DOWNLOADING }?.let {
                ArrivingTile(it.filename, if (p.total > 0) (p.done.toFloat() / p.total).coerceIn(0f, 1f) else null)
            }
        }
        val waiting = (incoming.total - incoming.done - now.size).coerceAtLeast(0)
        return now + if (waiting > 0) listOf(ArrivingTile("$waiting more", null)) else emptyList()
    }

    /** The module's line with its parts (the status line, its action and dot are made by the lighttable page as before). */
    fun line(base: LplLine, incoming: LplIncoming?, outgoing: List<LplOutgoing>, notSynced: Int): LplLine =
        base.copy(incoming = incoming, outgoing = outgoing, notSynced = notSynced)

    /** brief P8h item 1: an estimate of the time left is shown only after a few seconds of copying */
    private const val ETA_AFTER_S = 3.0
}
