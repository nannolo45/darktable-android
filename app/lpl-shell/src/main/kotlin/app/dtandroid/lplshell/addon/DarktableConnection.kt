// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplshell.addon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import app.dtandroid.lplapi.IDarktable
import app.dtandroid.lplapi.ILplAddon
import app.dtandroid.lplapi.LplApi

/**
 * Brief P9a-2 (PLAN.md 4.7): the LightPhotoLibrary app's connection to the darktable app's bound service. Binding needs
 * the signature permission; a darktable app with another API version is not used ([state] says so).
 */
class DarktableConnection(private val ctx: Context, private val addon: ILplAddon?) {
    enum class State { NOT_INSTALLED, CONNECTING, CONNECTED, OTHER_VERSION, REFUSED }

    @Volatile var state = State.CONNECTING
        private set
    @Volatile var darktable: IDarktable? = null
        private set

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val d = IDarktable.Stub.asInterface(service)
            val v = runCatching { d.setAddon(addon, LplApi.API_VERSION) }.getOrDefault(-1)
            if (v == LplApi.API_VERSION) { darktable = d; state = State.CONNECTED } else { darktable = null; state = State.OTHER_VERSION }
        }
        override fun onServiceDisconnected(name: ComponentName?) { darktable = null; state = State.CONNECTING }
    }

    /** Bind darktable's service (Android starts darktable's process for it). */
    fun bind(): State {
        val installed = runCatching { ctx.packageManager.getPackageInfo(LplApi.DARKTABLE_PACKAGE, 0) }.isSuccess
        if (!installed) { state = State.NOT_INSTALLED; return state }
        val i = Intent(LplApi.BIND_ACTION).setPackage(LplApi.DARKTABLE_PACKAGE)
        state = try {
            if (ctx.bindService(i, conn, Context.BIND_AUTO_CREATE)) State.CONNECTING else State.REFUSED
        } catch (e: SecurityException) {
            State.REFUSED // not signed with the same key
        }
        return state
    }

    fun unbind() {
        runCatching { darktable?.setAddon(null, LplApi.API_VERSION) }
        runCatching { ctx.unbindService(conn) }
        darktable = null
    }
}
