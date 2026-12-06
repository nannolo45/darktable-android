// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.work

import app.dtandroid.darkroom.Series
import app.dtandroid.darkroom.SeriesItem
import app.dtandroid.library.ExifData
import app.dtandroid.library.ImportNaming
import app.dtandroid.library.ImportParams
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.io.InputStream
import java.security.MessageDigest

/**
 * The app's private working folder (brief P2b, before LightPhotoLibrary): photos come in through
 * Android's file picker as copies, each with its sidecar `<file name>.xmp` next to it, the way
 * darktable names sidecars. The filmstrip shows what is in this folder.
 *
 * Rules
 * - A photo keeps its original file name: darktable needs the extension, and the XMP refers to it.
 * - A photo whose name is already in the folder: the same bytes are kept as they are (its edit stays);
 *   different bytes get a new name, `<name>_2.<ext>`, `_3`, ...
 * - An `.xmp` picked together with photos belongs to the photo it names (`IMG_1.RAF.xmp`, or
 *   `IMG_1.xmp` as other programs write it). If the photo already has a sidecar with other content,
 *   that sidecar is kept as `<sidecar>.bak` before the picked one replaces it.
 * - Brief P9l: with [Naming] (copy & import's naming rules) a copy goes into a film roll folder of this folder, named by the
 *   film roll pattern, and under its own name or the file naming pattern's; the rules about names that are taken stay.
 * - Copies are written to a temporary file and renamed, so an interrupted copy leaves nothing behind.
 *   The copy of a photo is made read-only: nothing in the app writes to a RAW.
 */
class WorkFolder(val dir: File) {

    /** A file chosen in the picker: its display name and a way to read it. */
    class Incoming(val name: String, val open: () -> InputStream)

    data class Result(val imported: List<SeriesItem>, val messages: List<String>)

    /**
     * Brief P9l: copy & import's naming rules: [params] (job name, override date, film roll pattern, keep original
     * filename, file naming pattern), [today] (now), and how to read a copy's EXIF ([exifOf]; null = none).
     */
    class Naming(val params: ImportParams, val today: LocalDateTime = LocalDateTime.now(), val exifOf: (File) -> ExifData? = { null })

    private fun isSidecar(name: String) = name.endsWith(".xmp", ignoreCase = true)
    private fun isInternal(name: String) = name.startsWith(".") || name.endsWith(".tmp") || name.endsWith(".bak")

    /** The photos in the folder, by name. */
    fun items(): List<SeriesItem> =
        (dir.listFiles() ?: emptyArray()).filter { it.isFile && !isSidecar(it.name) && !isInternal(it.name) }
            .sortedBy { it.name.lowercase() }
            .map { item(it.name) }

    /** [name] is a file of the folder, or `film roll/file` (brief P9l) */
    fun item(name: String) = SeriesItem(name.substringAfterLast('/'), File(dir, name).path, File(dir, "$name.xmp").path)

    fun series(name: String = "working folder") = Series(name, items())

    /** Copy [files] into the folder; see the class rules. */
    fun import(files: List<Incoming>, naming: Naming? = null): Result {
        dir.mkdirs()
        val messages = ArrayList<String>()
        val imported = ArrayList<SeriesItem>()
        // original name -> name in the folder (with its film roll, brief P9l)
        val placed = LinkedHashMap<String, String>()
        // desktop: the photos in the order of their names; the sequence number counts them from 1
        var sequence = 0
        for (f in if (naming == null) files.filter { !isSidecar(it.name) } else files.filter { !isSidecar(it.name) }.sortedBy { it.name.lowercase() }) {
            val name = safeName(f.name)
            if (name == null) { messages += "skipped \"${f.name}\": not a usable file name"; continue }
            try {
                val (tmp, hash) = copyToTemp(f)
                val params = naming?.params
                // the film roll's folder (brief P9l), relative to this folder; "" without naming rules
                val ctx: ImportNaming.Context? = if (naming == null) null else {
                    sequence++
                    val e = naming.exifOf(tmp)
                    val photoTime = ImportNaming.parsePhotoTime(e?.dateTaken)
                        ?: LocalDateTime.ofInstant(Instant.ofEpochMilli(tmp.lastModified()), ZoneId.systemDefault())
                    ImportNaming.Context(ImportNaming.today(naming.params, naming.today), photoTime, naming.params.jobName.ifBlank { ImportParams.DEFAULT_JOB },
                        sequence, name, 0, e)
                }
                val rel = if (ctx == null || params == null) "" else ImportNaming.rollFolder(params.filmRollPattern, ctx) + "/"
                val folder = if (rel.isEmpty()) dir else File(dir, rel).also { it.mkdirs() }
                fun nameFor(conflict: Int, plain: String): String = if (ctx == null || params == null) plain else ImportNaming.fileName(params, ctx, conflict)
                var conflict = 0
                var target = File(folder, nameFor(0, name))
                var n = 2
                var same = false
                while (target.exists()) {
                    if (target.length() == tmp.length() && sha256(target) == hash) { same = true; break }
                    target = File(folder, if (ctx != null) nameFor(++conflict, name) else numbered(name, n++))
                }
                if (same) {
                    tmp.delete()
                    messages += "${target.name} is already in ${if (rel.isEmpty()) "the working folder" else rel.trimEnd('/')}; its edit is kept"
                } else {
                    if (!tmp.renameTo(target)) { tmp.delete(); throw java.io.IOException("cannot move the copy to ${target.name}") }
                    target.setWritable(false, false)
                    if (naming == null && target.name != name) messages += "${f.name}: another file of that name is already here, copied as ${target.name}"
                    else if (naming != null && target.name != name) messages += "${f.name}: copied as ${target.name} in ${rel.trimEnd('/')}"
                }
                placed[name] = rel + target.name
                imported += item(rel + target.name)
            } catch (e: Exception) {
                messages += "could not copy ${f.name}: ${e.message}"
            }
        }
        val existing = items().map { it.fileName }
        for (f in files.filter { isSidecar(it.name) }) {
            val photo = photoFor(f.name, placed, existing)
            if (photo == null) { messages += "${f.name}: no photo of that name was picked or is in the working folder"; continue }
            try {
                val (tmp, hash) = copyToTemp(f)
                val sidecar = File(dir, "$photo.xmp")
                if (sidecar.exists()) {
                    if (sha256(sidecar) == hash) { tmp.delete(); continue }
                    val bak = File(dir, "$photo.xmp.bak")
                    bak.delete()
                    sidecar.renameTo(bak)
                    messages += "$photo: the previous edit was kept as ${bak.name}"
                }
                if (!tmp.renameTo(sidecar)) { tmp.delete(); throw java.io.IOException("cannot move the copy to ${sidecar.name}") }
            } catch (e: Exception) {
                messages += "could not copy ${f.name}: ${e.message}"
            }
        }
        return Result(imported.distinctBy { it.fileName }, messages)
    }

    /** Remove a photo and its sidecar from the folder (the original elsewhere is untouched). */
    fun remove(item: SeriesItem) {
        File(item.rawPath).delete()
        File(item.xmpPath).delete()
    }

    private fun photoFor(xmpName: String, placed: Map<String, String>, existing: List<String>): String? {
        val base = xmpName.dropLast(4) // without ".xmp"
        placed[base]?.let { return it }
        existing.firstOrNull { it == base }?.let { return it }
        // "IMG_1.xmp" as other programs write it: the photo whose name without extension matches
        val stem = { n: String -> n.substringBeforeLast('.', n) }
        placed.entries.firstOrNull { stem(it.key) == base }?.let { return it.value }
        return existing.firstOrNull { stem(it) == base }
    }

    private fun copyToTemp(f: Incoming): Pair<File, String> {
        val tmp = File.createTempFile("import-", ".tmp", dir)
        val md = MessageDigest.getInstance("SHA-256")
        try {
            f.open().use { input ->
                tmp.outputStream().buffered(1 shl 16).use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return tmp to md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().buffered(1 shl 16).use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** The picker's display name as a plain file name, or null when nothing usable is left. */
        fun safeName(name: String): String? {
            val n = name.substringAfterLast('/').substringAfterLast('\\').trim()
            if (n.isEmpty() || n == "." || n == ".." || n.startsWith(".")) return null
            return n.replace(Regex("[\\u0000-\\u001f]"), "_")
        }

        /** `IMG_1.RAF`, 2 -> `IMG_1_2.RAF` */
        fun numbered(name: String, n: Int): String {
            val dot = name.lastIndexOf('.')
            return if (dot <= 0) "${name}_$n" else name.substring(0, dot) + "_$n" + name.substring(dot)
        }
    }
}
