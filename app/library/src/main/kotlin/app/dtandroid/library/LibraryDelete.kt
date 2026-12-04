// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import app.dtandroid.lpl.VersionFiles
import java.io.File

/**
 * Brief P8h item 4: the lighttable's "delete" over a list of photos, pure Kotlin so it runs in JVM tests. The app gives
 * [removeOne] for photos another part of the app holds (LightPhotoLibrary's photos: the agent removes their folder);
 * every other photo's files are deleted here.
 */
class LibraryDelete(private val index: LibraryIndex, private val scanner: LibraryScanner) {
    enum class Problem(val text: String) {
        UNSYNCED("edits not synced yet"),
        OPEN("open in the darkroom"),
        FAILED("the file could not be deleted"),
    }

    sealed interface Outcome {
        /** done; [wholePhoto]: every version of the photo went (an LPL photo's folder), not only this row's */
        data class Deleted(val wholePhoto: Boolean = false) : Outcome
        data class Refused(val problem: Problem) : Outcome
        /** not a photo [removeOne] handles: its files are deleted here */
        data object NotMine : Outcome
    }

    data class Report(val deleted: List<LibraryImage>, val refused: List<Pair<LibraryImage, Problem>>) {
        val unsynced: List<LibraryImage> get() = refused.filter { it.second == Problem.UNSYNCED }.map { it.first }

        /** One line: "deleted 5 · 2 not deleted: edits not synced yet". */
        val text: String get() {
            val head = "deleted ${deleted.size}"
            if (refused.isEmpty()) return head
            val why = refused.groupBy { it.second }.entries.joinToString("; ") { (p, l) -> if (refused.size == 1) "${l[0].first.fileName}: ${p.text}" else "${l.size} ${p.text}" }
            return "$head · ${refused.size} not deleted: $why"
        }
    }

    fun run(list: List<LibraryImage>, removeOne: (LibraryImage) -> Outcome): Report {
        val deleted = ArrayList<LibraryImage>()
        val refused = ArrayList<Pair<LibraryImage, Problem>>()
        for (r in list) {
            when (val o = removeOne(r)) {
                is Outcome.Deleted -> deleted += r
                is Outcome.Refused -> { refused += r to o.problem; return Report(deleted, refused) }
                Outcome.NotMine -> { deleteFiles(r); deleted += r }
            }
        }
        for (f in list.map { File(it.folder) to it.source }.distinct()) runCatching { scanner.scan(f.first, f.second) }
        return Report(deleted, refused)
    }

    /** A version's sidecar, or the photo with every sidecar of it. */
    private fun deleteFiles(r: LibraryImage): Boolean {
        if (r.version > 0) return File(r.xmpPath).delete()
        val dir = File(r.xmpPath).parentFile ?: File(r.folder)
        for (n in VersionFiles.numbers(dir, r.fileName)) VersionFiles.file(dir, r.fileName, n).delete()
        return File(r.path).delete()
    }
}
