// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

/**
 * LightPhotoLibrary's sync words (brief P2i). Brief P8d item 1 removed the photo list screen these came from; the
 * lighttable's LightPhotoLibrary section and the darkroom's sync line still use them.
 */
object SyncWords {
    /** Brief P2i: the status line's words while the "sync automatically" switch is off. */
    const val AUTO_SYNC_OFF = "automatic sync is off"

    /** Brief P2i: a photo's status when its edit stays on the phone because automatic sync is off. */
    const val NOT_SYNCED_HERE = "edited here, not synced yet"

    /**
     * The LightPhotoLibrary status line: this device's name, the connection, brief P2i: whether automatic
     * sync is off, and how many photos have something not sent yet.
     */
    fun serverLine(deviceName: String, connection: String, unsent: Int, autoSync: Boolean): String =
        "this phone is \"$deviceName\" · $connection" +
            (if (!autoSync) " · $AUTO_SYNC_OFF" else "") +
            (if (unsent > 0) " · ${app.dtandroid.darkroom.Words.count(unsent, "photo")} ${if (autoSync) "waiting to sync" else "not synced"}" else "")
}
