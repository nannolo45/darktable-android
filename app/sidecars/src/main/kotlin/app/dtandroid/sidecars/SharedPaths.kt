// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.sidecars

import java.io.File

/**
 * Brief P9a-2: a path another app names in darktable's provider (`work/<server>/<id>/<file>`, `luts/<path>`), resolved
 * under one of darktable's folders. Refused (null): empty, absolute, `..`, `.`, a backslash, a control character, or a
 * path that leaves the folder after symbolic links are followed.
 */
object SharedPaths {
    fun resolve(root: File, relative: String): File? {
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains('\\')) return null
        if (relative.any { it.isISOControl() }) return null
        val parts = relative.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val base = root.canonicalFile
        val f = File(base, relative)
        val canon = runCatching { f.canonicalFile }.getOrNull() ?: return null
        return if (canon.path.startsWith(base.path + File.separator)) f else null
    }

    /** The relative path of [f] under [root]; null when it is not under it. */
    fun relative(root: File, f: File): String? {
        val base = root.absoluteFile.normalize().path + File.separator
        val p = f.absoluteFile.normalize().path
        return if (p.startsWith(base)) p.substring(base.length).replace(File.separatorChar, '/') else null
    }
}
