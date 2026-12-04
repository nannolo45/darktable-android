// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.sidecars

// Brief P9a: how a file of the LUT folder compares with LightPhotoLibrary's copy. Plain display types, so the darkroom's
// LUT files screen shows them without the LightPhotoLibrary agent (they were in :lpl's LutSync.kt).

/** A path changed on the phone and in LPL; the server's side as last seen. */
data class LutConflict(val path: String, val serverSha: String, val serverDevice: String?, val serverChangedAt: Double)

/** A path's sync state for the LUT files screen. */
enum class LutSyncState(val json: String, val words: String) {
    SYNCED("ok", "in LightPhotoLibrary"),
    LOCAL("ok", "not sent yet"),
    CONFLICT("conflict", "changed here and in LightPhotoLibrary"),
    REMOVED("removed", "removed from this phone"),
    ONLY_LPL("ok", "in LightPhotoLibrary, not on this phone"),
    /** P6c: the phone's copy is unchanged and LightPhotoLibrary has another one; never replaced without asking */
    NEWER_IN_LPL("ok", "newer version in LightPhotoLibrary"),
    UNUSABLE("unusable", "not usable here"),
}
