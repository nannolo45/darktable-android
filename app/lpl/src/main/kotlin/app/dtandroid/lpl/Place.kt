// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

/**
 * Brief P9d (R21): where in LightPhotoLibrary a photo was sent from: the folder's path, or the series path down to the frame
 * or strip (`Grecia / Athens / Bnw / 02`). The lighttable shows it as the photo's folder tree and its last part as the film
 * roll. The server sends it as `place` (a list of names) in an edit job's payload, and the hand-off link may carry it as
 * `place=<names joined by "/">`; both are made safe here again whatever the sender did.
 */
object Place {
    const val MAX_PARTS = 12
    const val MAX_PART = 80
    private val unsafe = Regex("""[\\/:*?"<>|\u0000-\u001f]""")

    /** One name as a safe file name: no separators or characters Android's file systems refuse, not empty, not `.` or `..`. */
    fun clean(name: String): String? {
        val n = unsafe.replace(name, "_").trim().trimEnd('.').trim().take(MAX_PART).trim()
        return n.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    /** The cleaned names (empty ones dropped, at most [MAX_PARTS]) joined by `/`; null when nothing is left. */
    fun join(parts: List<String>?): String? =
        parts?.mapNotNull { clean(it) }?.take(MAX_PARTS)?.takeIf { it.isNotEmpty() }?.joinToString("/")

    /** A `place` link parameter: names separated by `/`. */
    fun fromLink(text: String?): String? = join(text?.split('/'))
}
