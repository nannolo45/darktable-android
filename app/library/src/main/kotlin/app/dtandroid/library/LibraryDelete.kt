// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import app.dtandroid.sidecars.VersionFiles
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

    /**
     * Brief P8h item 4: every photo of [list] is processed (a refusal is collected, never stops the rest); the index rows of
     * what was deleted go at once (every version when the whole photo went), so the grid, the filmstrip and the next start
     * of the app no longer show them even without a scan; then the folders are read again.
     */
    fun run(list: List<LibraryImage>, removeOne: (LibraryImage) -> Outcome): Report {
        val deleted = ArrayList<LibraryImage>()
        val refused = ArrayList<Pair<LibraryImage, Problem>>()
        val whole = HashSet<String>()
        for (r in list) {
            if (r.path in whole) { deleted += r; continue }
            when (val o = runCatching { removeOne(r) }.getOrElse { Outcome.Refused(Problem.FAILED) }) {
                is Outcome.Deleted -> { deleted += r; if (o.wholePhoto || r.version == 0) whole += r.path }
                is Outcome.Refused -> refused += r to o.problem
                Outcome.NotMine -> if (deleteFiles(r)) { deleted += r; if (r.version == 0) whole += r.path } else refused += r to Problem.FAILED
            }
        }
        index.transaction {
            for (r in deleted) if (r.path in whole) index.deletePhoto(r.path) else index.delete(r.path, r.version)
        }
        for (f in list.map { File(it.folder) to it.source }.distinct()) runCatching { scanner.scan(f.first, f.second) }
        return Report(deleted, refused)
    }

    /**
     * A version's sidecar, or the photo with every sidecar of it. True when the file is gone (a version without a sidecar
     * of its own counts as gone); false when Android refused (a folder without "all files access").
     */
    private fun deleteFiles(r: LibraryImage): Boolean {
        if (r.version > 0) { val x = File(r.xmpPath); return x.delete() || !x.exists() }
        val dir = File(r.xmpPath).parentFile ?: File(r.folder)
        for (n in VersionFiles.numbers(dir, r.fileName)) VersionFiles.file(dir, r.fileName, n).delete()
        File(r.xmpPath).delete()
        val f = File(r.path)
        return f.delete() || !f.exists()
    }
}
