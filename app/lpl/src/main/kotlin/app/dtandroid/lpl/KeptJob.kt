// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.lpl

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * P9f: a job kept on disk while the app is in the background (one line), run when the screen is back. The line carries the
 * job's place (R21: "the place travels with the job"); before P9f it was dropped, so a strip sent while the app was in the
 * background was filed without its place.
 */
object KeptJob {
    fun line(origin: ServerOrigin, job: Job): String =
        "${origin.url} ${job.id} ${job.kind} ${if (job.all) "all" else job.ids.joinToString(",")} ${if (job.open) "open" else "closed"}" +
            (job.place?.let { " p:" + URLEncoder.encode(it, "UTF-8") } ?: "") + "\n"

    fun parse(l: String): Pair<ServerOrigin, Job>? {
        val p = l.trim().split(' ')
        if (p.size < 4 || p.size > 6) return null
        val o = ServerOrigin.parseExact(p[0]) ?: return null
        val id = p[1].toLongOrNull() ?: return null
        val all = p[3] == "all"
        val place = p.getOrNull(5)?.takeIf { it.startsWith("p:") }?.let { URLDecoder.decode(it.substring(2), "UTF-8") }
        return o to Job(id, p[2], if (all) emptyList() else p[3].split(',').mapNotNull { it.toLongOrNull() },
            all, open = p.getOrNull(4) != "closed", place = place)
    }
}
