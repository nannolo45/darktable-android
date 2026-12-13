// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import java.io.File

/*
 * Owner, 13 Dec 2026 (X8b question 3): the LUT 3D root folder is choosable, as desktop's preferences › processing ›
 * "LUT 3D root folder" (`plugins/darkroom/lut3d/def_path`). darktable opens the files itself (iop/lut3d.c), so the
 * folder must be a real path, not an Android document address. Android's folder picker gives a path for folders of the
 * phone's storage and memory cards (PickFolder.treePath, as the library's folders), and the app may read and write
 * there only with "all files access". Without it, or for a folder with no path (a cloud or network folder), the app
 * keeps its own folder and offers to copy LUT files into it. The default is the app's own folder; LightPhotoLibrary's
 * LUT sync and "Add from phone…" write into the folder in use.
 */

/** Why a picked folder cannot be the LUT folder. */
enum class LutRootProblem {
    /** the picked folder has no phone path (a cloud, network or other app's folder) */
    NO_PATH,
    /** the folder is in shared storage and the app lacks "all files access" */
    NEEDS_ACCESS,
    /** the path is not a folder the app can read */
    NOT_READABLE,
}

/** What the folder picker's answer means. */
sealed interface LutRootPick {
    /** use [path] as the LUT folder (null: the app's own folder, when the user picked that one) */
    data class Use(val path: String?) : LutRootPick
    data class Refused(val problem: LutRootProblem, val path: String?) : LutRootPick
}

object LutRoot {
    /**
     * The picker's answer: [treePath] is the picked folder's path (null: it has none), [appFolder] the app's own LUT
     * folder, [appStorage] the app's private folders (no access needed there), [allFilesAccess] Android's permission.
     */
    fun resolve(treePath: String?, allFilesAccess: Boolean, appFolder: File, appStorage: List<File> = emptyList(),
                isDirectory: (File) -> Boolean = { it.isDirectory }): LutRootPick {
        val path = treePath?.trimEnd('/')?.takeIf { it.startsWith("/") } ?: return LutRootPick.Refused(LutRootProblem.NO_PATH, null)
        val f = File(path)
        if (same(f, appFolder)) return LutRootPick.Use(null)
        val private = (appStorage + appFolder).any { inside(f, it) }
        if (!private && !allFilesAccess) return LutRootPick.Refused(LutRootProblem.NEEDS_ACCESS, path)
        if (!isDirectory(f)) return LutRootPick.Refused(LutRootProblem.NOT_READABLE, path)
        return LutRootPick.Use(path)
    }

    /**
     * The folder in use for the stored setting [stored] (null: the app's own, [appFolder]). A chosen folder that cannot
     * be used now (the access was taken back, the memory card is out) gives the app's folder, without changing the
     * setting: the chosen folder comes back when it can be read again. The second value says why it was not used.
     */
    fun effective(stored: String?, allFilesAccess: Boolean, appFolder: File, appStorage: List<File> = emptyList(),
                  isDirectory: (File) -> Boolean = { it.isDirectory }): Pair<File, LutRootProblem?> {
        if (stored == null) return appFolder to null
        return when (val r = resolve(stored, allFilesAccess, appFolder, appStorage, isDirectory)) {
            is LutRootPick.Use -> (r.path?.let { File(it) } ?: appFolder) to null
            is LutRootPick.Refused -> appFolder to r.problem
        }
    }

    private fun same(a: File, b: File) = a.absoluteFile.normalize() == b.absoluteFile.normalize()

    private fun inside(f: File, dir: File): Boolean {
        val a = f.absoluteFile.normalize().path
        val d = dir.absoluteFile.normalize().path
        return a == d || a.startsWith(d.trimEnd('/') + "/")
    }
}
