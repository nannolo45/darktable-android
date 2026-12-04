// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import app.dtandroid.lplapi.IDarktable
import app.dtandroid.lplapi.ILplAddon
import app.dtandroid.lplapi.LplApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.File

/**
 * Brief P9a-2 (PLAN.md 4.7): the darktable app's bound service for the LightPhotoLibrary app (the add-on). Protected by
 * the signature permission [LplApi.PERMISSION] (manifest), so only an app signed with the same key binds. Android starts
 * darktable's process for it even when darktable's screen is closed; the engine starts on the first call that needs it
 * (previews, shared items). Calls arrive on binder threads and may block them; none runs on the main thread.
 */
class DarktableBridgeService : Service() {
    override fun onCreate() {
        super.onCreate()
        AppHost.init(application)
    }

    override fun onBind(intent: Intent): IBinder? =
        if (intent.action == LplApi.BIND_ACTION) Binder else null

    override fun onUnbind(intent: Intent): Boolean {
        AddonLink.set(null, 0)
        return false
    }

    private object Binder : IDarktable.Stub() {
        private fun work(rel: String?): File = AddonFiles.work(rel) ?: throw SecurityException("not a path of darktable's work folder")

        override fun apiVersion() = LplApi.API_VERSION

        override fun setAddon(addon: ILplAddon?, addonApiVersion: Int): Int {
            AddonLink.set(if (addonApiVersion == LplApi.API_VERSION) addon else null, addonApiVersion)
            return LplApi.API_VERSION
        }

        override fun isOpen(raw: String?) = DarktableEditor.isOpen(work(raw))
        override fun darkroomOpen() = DarktableEditor.darkroomOpen()
        override fun openVersion(raw: String?) = DarktableEditor.openVersion(work(raw))
        override fun xmpReadOnly(xmp: String?) = runBlocking { DarktableEditor.xmpReadOnly(work(xmp)) }
        override fun writeIfOpen(raw: String?, xmp: String?) = runBlocking { DarktableEditor.writeIfOpen(work(raw)); true }
        override fun reloadIfOpen(raw: String?, xmp: String?) = runBlocking { DarktableEditor.reloadIfOpen(work(raw), work(xmp)); true }
        override fun renderPreview(raw: String?, xmp: String?, target: String?) =
            runBlocking { DarktableEditor.renderPreview(work(raw), work(xmp), work(target)) }

        override fun sharedSnapshot(): String = runBlocking { DarktableEditor.sharedSnapshotJson() }

        override fun sharedApply(body: String?): Boolean = runBlocking {
            val o = runCatching { Json.parseToJsonElement(body ?: "") as JsonObject }.getOrNull() ?: return@runBlocking false
            when (DarktableEditor.str(o, "kind")) {
                "layout" -> {
                    val row = o["row"] as? JsonObject ?: return@runBlocking false
                    // the add-on sends the layout's name and its params as text (SharedLayout.params on its side)
                    val name = DarktableEditor.str(row, "name") ?: return@runBlocking false
                    val params = DarktableEditor.str(o, "params_text") ?: return@runBlocking false
                    DarktableEditor.applyLayout(name, params)
                }
                "style", "preset" -> DarktableEditor.applyEngine(o, DarktableEditor.str(o, "kind") == "style")
                else -> false
            }
        }

        override fun sharedDelete(key: String?) = runBlocking {
            val k = runCatching { Json.parseToJsonElement(key ?: "") as JsonObject }.getOrNull() ?: return@runBlocking
            val kind = DarktableEditor.str(k, "kind") ?: return@runBlocking
            val name = DarktableEditor.str(k, "name") ?: return@runBlocking
            if (kind == "layout") DarktableEditor.deleteLayout(name)
            else DarktableEditor.deleteEngine(kind, DarktableEditor.str(k, "operation") ?: "", (k["op_version"] as? JsonPrimitive)?.intOrNull ?: 0, name)
        }

        override fun engineVersion(): String? = DarktableEditor.engineVersion()
        override fun versionText(): String = AppHost.versionText()

        override fun photoArrived(serverKey: String?, id: Long) {
            val key = serverKey ?: return
            AddonFiles.work("$key/$id")?.let { Lpl.host.onArrived?.invoke(it, key) }
        }

        override fun photoRemoved(serverKey: String?, id: Long) { AppLibrary.rescan(ownOnly = true) }

        override fun status(status: Bundle?) { AddonLink.status(status) }

        override fun openRequest(requestId: Int, title: String?, raws: MutableList<String>?, start: Int, edit: Boolean) {
            val files = raws.orEmpty().mapNotNull { AddonFiles.work(it) }
            AddonLink.openRequest(AddonLink.OpenRequest(requestId, title ?: "LightPhotoLibrary", files, start, edit))
        }
    }
}

/** Brief P9a-2: the add-on that bound darktable's service, and what it told darktable last. */
object AddonLink {
    @Volatile var addon: ILplAddon? = null
        private set
    @Volatile var addonApiVersion = 0
        private set

    private val _status = MutableStateFlow<Bundle?>(null)
    /** the lighttable's model as the add-on sent it last (keys LplApi.S_*) */
    val status: StateFlow<Bundle?> = _status

    class OpenRequest(val id: Int, val title: String, val raws: List<File>, val start: Int, val edit: Boolean)

    private val _open = kotlinx.coroutines.flow.MutableSharedFlow<OpenRequest>(extraBufferCapacity = 8)
    val openRequests: kotlinx.coroutines.flow.SharedFlow<OpenRequest> = _open

    private val _connected = MutableStateFlow(false)
    /** brief P9a-2b: an add-on with this app's API version is registered now */
    val connected: StateFlow<Boolean> = _connected

    fun set(a: ILplAddon?, version: Int) {
        addon = a; addonApiVersion = version
        _connected.value = a != null
        if (a == null) _status.value = null
    }
    fun status(b: Bundle?) { _status.value = b }
    fun openRequest(r: OpenRequest) { _open.tryEmit(r) }
}

/** Brief P9a-2: darktable's folders the add-on reaches (provider and service), by relative path. */
object AddonFiles {
    fun work(rel: String?): File? = rel?.let { app.dtandroid.sidecars.SharedPaths.resolve(DarktableEditor.workRoot, it) }
    fun luts(rel: String?): File? = rel?.let { app.dtandroid.sidecars.SharedPaths.resolve(DarktableEditor.lutRoot, it) }
    fun exports(rel: String?): File? = rel?.let { app.dtandroid.sidecars.SharedPaths.resolve(DarktableEditor.exportRoot, it) }
}
