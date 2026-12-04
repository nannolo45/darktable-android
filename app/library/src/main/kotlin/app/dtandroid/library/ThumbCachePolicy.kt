// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

/**
 * Brief P9d: when a lighttable thumbnail kept on disk is the right one. The key is made from the files as they are now
 * (the sidecar's time and size, the photo's time), never from the index row, which can lag behind the files after an
 * edit; and a thumbnail made from the camera's embedded preview is never kept for a photo with history (it would be
 * shown again after every restart until the sidecar changed).
 */
object ThumbCachePolicy {
    /** Brief P8c: thumbnails cached before this were not turned by the EXIF orientation; P9d: or keyed by the index row. A new value drops them. */
    const val FORMAT = "upright2"

    /** The text the cache file's name is made from. Equal text = the same picture of the same edit. */
    fun key(path: String, version: Int, xmpMtime: Long, xmpSize: Long, fileMtime: Long): String =
        "$path|$version|$xmpMtime|$xmpSize|$fileMtime|$FORMAT"

    /** Whether a picture may be written to the cache: any for an unedited photo; only the engine's render for an edited one. */
    fun mayStore(edited: Boolean, renderedByEngine: Boolean): Boolean = !edited || renderedByEngine

    /** Whether the picture is final (nothing better will come): a placeholder for an edited photo is not, a retry follows. */
    fun isFinal(edited: Boolean, renderedByEngine: Boolean): Boolean = mayStore(edited, renderedByEngine)
}
