// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.Delivered
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.LutHost
import app.dtandroid.darkroom.PhotoSource
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.darkroom.VersionHost
import app.dtandroid.darkroom.ui.ArrivingTile
import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LplOutgoing
import app.dtandroid.darkroom.ui.LplState
import app.dtandroid.darkroom.ui.ServerLine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Brief P9a item 2, P9b: the one way the darktable side of the app reaches the LightPhotoLibrary add-on
 * (docs/design/lpl-addon.md). Nothing here is a type of the agent (`:lpl`): photos are darkroom items, the lighttable's
 * model is the darkroom's display types. [Lpl.host] is defined by each build: in the lpl build the bridge in this process
 * (src/lpl, LplBridge), in the plain build an add-on that is never there (src/plain, NoLpl).
 *
 * Darktable-side files use only [Lpl.host]; tools/app/check-lpl-boundary.py fails the build otherwise.
 */
interface LplHost {
    /** The bridge is there and switched on: anything of LightPhotoLibrary shows only then. */
    val enabled: StateFlow<Boolean>

    /** At the app's start (the setting, written once for an install from before P8h). */
    fun init()

    /** Settings › add-ons. Throws [java.io.IOException] when the setting cannot be stored. */
    fun setOn(on: Boolean)

    // ------------------------------------------------------------------ the lighttable

    /** What the LightPhotoLibrary module, the activity strip, the arrival banner and the arriving tiles show. */
    val status: StateFlow<LplStatus>

    /** Whether [item] is a photo from LightPhotoLibrary (its sidecar goes back there). */
    fun isLpl(item: SeriesItem): Boolean

    /** The module's "sync now" for photos (the selection); "sync now" for everything waiting. */
    fun syncNow(items: List<SeriesItem>)
    fun syncAll()

    /**
     * The module's "stop all": no more photos come in from the running, waiting or kept batches (brief P8j item 3: they
     * are never run again, also after an update).
     */
    fun stopIncoming()

    /** Brief P8j item 3: the module's "dismiss": batches that ended leave the module and the strip. */
    fun dismissIncoming()

    /** The lighttable's delete of an LPL photo; null when [item] is not one. */
    suspend fun remove(item: SeriesItem, evenUnsynced: Boolean): LplRemove?

    /** An LPL photo's sidecar changed outside the darkroom (rating, tags…): it goes back as an edit does. */
    fun edited(item: SeriesItem)

    /** Folders of LPL photos on the phone with their server key, for the library's scan (`lpl:<key>` sources). */
    fun photoRoots(): List<Pair<File, String>>

    /** Brief P9d: the NAS folder of the LPL photo held in this directory (null = unknown); the lighttable shows it as folder and film roll. */
    fun nasFolderOf(dir: File): String?

    /** P9g: the image information's diagnostic line of the LPL photo held in this directory ("place: … · last send: …"). */
    fun sendNoteOf(dir: File): String?

    /** Brief P9e: ticks when an LPL photo's folder (place or NAS folder) changed or a photo arrived: the library scans its LPL rows again. */
    val foldersChanged: kotlinx.coroutines.flow.Flow<Unit>

    /** Brief P9d: photos taken before the app kept their NAS folder ask LightPhotoLibrary for it (when it is reachable); how many got one. */
    suspend fun backfillFolders(): Int

    /** LPL photos on the phone as darkroom items (their thumbnails are kept fresh by the app). */
    fun photosOnPhone(): List<SeriesItem>

    /** A photo arrived (its folder, its server key): the app indexes it ([LplArrivals]). Set by the app at its start. */
    var onArrived: ((File, String) -> Unit)?

    // ------------------------------------------------------------------ settings (the LightPhotoLibrary group)

    /** The servers as Settings lists them (with the number of their photos on the phone). */
    fun servers(): List<ServerLine>
    fun hasServer(): Boolean
    val autoSync: StateFlow<Boolean>
    fun setAutoSync(on: Boolean)

    // ------------------------------------------------------------------ the darkroom

    /** Versions of LPL photos (sync state, cover); with the bridge off a photo behaves as a local one. */
    val versions: VersionHost

    /** Photos not on the phone are fetched when the darkroom opens them. */
    val source: PhotoSource

    /** lut 3D's LUT folder and "get from LightPhotoLibrary". */
    val luts: LutHost

    /** The darkroom was made: the bridge follows the open photo (sync step, last edit) and exports to LightPhotoLibrary. */
    fun attachDarkroom(c: DarkroomController)

    /** The folder an LPL photo's thumbnail and last picture live in; null for any other photo. */
    fun photoFolder(item: SeriesItem): File?

    /** Write into an LPL photo's folder only while the bridge holds the photo. */
    fun writeIfHeld(item: SeriesItem, what: String, write: (File) -> Unit)

    /** The file menu's sync line for the open photo; null when it is not from LightPhotoLibrary or the bridge is off. */
    fun syncText(item: SeriesItem): String?

    /** The file menu's "sync now": a short result for the darkroom's message line. */
    suspend fun syncOne(item: SeriesItem): String

    /** "done" in the darkroom: the photo's sync goes on (the sync service starts while the screen is visible). */
    fun leavingDarkroom(item: SeriesItem?): AutoCloseable

    /** The darkroom closed a photo: what waited for the engine is sent now. */
    suspend fun afterDarkroom()

    /** The activity is visible / goes to the background. */
    fun foreground()
    fun pausing()
    fun background()

    // ------------------------------------------------------------------ export

    suspend fun sendExport(item: SeriesItem, name: String, file: File, progress: (Float) -> Unit): Delivered
    fun exportOffer(item: SeriesItem?): LplOffer
    val exportOfferChanges: Flow<Int>

    /** Where "open in LightPhotoLibrary" goes for [item] (`<server>/?photo=<id>`); null when it is not an LPL photo. */
    fun webAddress(item: SeriesItem): String?
}

/** What the lighttable shows of LightPhotoLibrary (brief P8h items 1 to 3), as plain display values. */
data class LplStatus(
    /** the module's status line; null when no server is set up or the bridge is off */
    val line: LplModuleLine? = null,
    val incoming: LplIncoming? = null,
    val outgoing: List<LplOutgoing> = emptyList(),
    /** photos with an edit LightPhotoLibrary does not have */
    val notSynced: Int = 0,
    /** RAW paths of photos whose edit waits to be sent */
    val waiting: Set<String> = emptySet(),
    /** tiles of photos still arriving */
    val arriving: List<ArrivingTile> = emptyList(),
)

/** The module's line: words, its button and the dot. */
data class LplModuleLine(val text: String, val action: LplLineAction, val actionEnabled: Boolean, val state: LplState)

enum class LplLineAction { SYNC_NOW, ENTER_PASSWORD }

/** The lighttable's delete of an LPL photo (LplAgent.RemoveResult). */
enum class LplRemove { REMOVED, UNSYNCED, OPEN_IN_DARKROOM, FAILED }

/**
 * Brief P8h item 3, darktable's side since P9a: photos that arrived while outside the lighttable's collection, the banner
 * "N photos arrived from LightPhotoLibrary" with "show them" / "not now", and the activity strip's line.
 */
object LplArrivals {
    private val _outside = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    /** library paths of photos that arrived outside the collection, until "show them" or "not now" */
    val outside: StateFlow<Set<String>> = _outside

    /** [LplHost.onArrived]: index the photo's folder now; note it when the lighttable's collection does not show it. */
    fun arrived(folder: File, serverKey: String) {
        AppLibrary.arrived(folder, serverKey) { rows ->
            val c = AppHost.lighttable.state.value.collection
            val out = rows.filter { it.version == 0 && !c.matches(it) }.map { it.path }
            if (out.isNotEmpty()) _outside.value = _outside.value + out
        }
    }

    /** "show them": the collection becomes LightPhotoLibrary's photos (every server). */
    fun show() {
        AppHost.lighttable.setCollection(app.dtandroid.library.Collection(
            app.dtandroid.library.CollectionRule(app.dtandroid.library.CollectionKind.LPL, app.dtandroid.library.CollectionRule.LPL_ANY)))
        _outside.value = emptySet()
    }

    fun dismiss() { _outside.value = emptySet() }

    /** "N photos arrived from LightPhotoLibrary · they aren't in the current collection"; null when none waits. */
    fun bannerText(n: Int): String? = if (n <= 0) null else
        "$n photo${if (n == 1) "" else "s"} arrived from LightPhotoLibrary · ${if (n == 1) "it isn't" else "they aren't"} in the current collection"

    /** Brief P8h item 2: the strip while something moves; null when the setting is off or nothing runs. */
    fun strip(show: Boolean, s: LplStatus): app.dtandroid.darkroom.ui.LplStrip? {
        if (!show) return null
        val line = app.dtandroid.darkroom.ui.lplStripLine(s.incoming, s.outgoing.size) ?: return null
        val fraction = s.incoming?.takeIf { it.running }?.fraction ?: s.outgoing.firstOrNull()?.fraction
        return app.dtandroid.darkroom.ui.LplStrip(line, fraction)
    }
}
