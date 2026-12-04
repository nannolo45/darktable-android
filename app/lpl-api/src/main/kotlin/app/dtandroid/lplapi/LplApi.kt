// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lplapi

/** Brief P9a-2 (PLAN.md 4.7): the names and numbers both apps use. No logic. */
object LplApi {
    /** Raised on any incompatible change of IDarktable / ILplAddon; a side that sees another number does not connect. */
    const val API_VERSION = 1

    const val DARKTABLE_PACKAGE = "app.dtandroid"
    const val ADDON_PACKAGE = "app.dtandroid.lplshell"

    /** signature permission declared by the darktable app: both APKs are signed with the same key */
    const val PERMISSION = "app.dtandroid.permission.LPL_ADDON"

    /** the bound service of the darktable app */
    const val BIND_ACTION = "app.dtandroid.lplapi.BIND_DARKTABLE"

    /** darktable's provider of the photo files: content://AUTHORITY/work/<server key>/<id>/<file>, /luts/<path> */
    const val AUTHORITY = "app.dtandroid.lplfiles"
    const val ROOT_WORK = "work"
    const val ROOT_LUTS = "luts"
    const val ROOT_EXPORTS = "exports"

    /** the migration of an install from before P9a: the shell's activity that takes the server store (with consent) */
    const val MIGRATE_ACTION = "app.dtandroid.lplshell.MIGRATE"

    // ILplAddon.remove
    const val REMOVED = 0
    const val UNSYNCED = 1
    const val OPEN_IN_DARKROOM = 2
    const val FAILED = 3

    // IDarktable.status bundle keys
    const val S_LINE_TEXT = "line_text"
    const val S_LINE_ACTION = "line_action"       // 0 sync now, 1 enter password; absent: no server
    const val S_LINE_ENABLED = "line_enabled"
    const val S_LINE_STATE = "line_state"         // LplState ordinal
    const val S_NOT_SYNCED = "not_synced"
    const val S_WAITING = "waiting"               // ArrayList<String> of raw paths
    const val S_INCOMING = "incoming"             // Bundle: done, total, fraction, running, file, bytes_done, bytes_total, eta, stopped
    const val S_OUTGOING = "outgoing"             // ArrayList<Bundle>: name, step, fraction
    const val S_ARRIVING = "arriving"             // ArrayList<Bundle>: label, fraction
    const val S_SERVERS = "servers"               // ArrayList<Bundle>: key, title, line
    const val S_AUTO_SYNC = "auto_sync"
}
