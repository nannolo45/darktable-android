// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Intent
import android.net.Uri
import android.os.FileObserver
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Library folders on a network share, read in place through another app's document provider (PFM, Tom's file manager,
 * shares its SMB / SFTP / WebDAV folders this way; any folder Android's picker gives without a phone path works too).
 *
 * The library and the engine work on files, so a network folder has a *shadow* in the app's own storage
 * (`files/net/<key>/<folder name>`) with the same tree:
 * - a photo is a **placeholder** until it is needed: a sparse file of the photo's size and date (no space used), so the
 *   scan sees it as it is on the share. EXIF and the embedded preview are read from the share piece by piece
 *   ([exif]); the engine gets the whole file first ([prepare], called by the engine before it opens a photo), and the
 *   downloaded photos are kept up to [KEEP_BYTES], the least recently used turned back into placeholders.
 * - sidecars (.xmp) are copied both ways: a newer one on the share comes down at each [sync] (an edit made on another
 *   computer), and one the app writes goes up at once ([watch]).
 * - deleting a photo in the library deletes it on the share ([afterDelete]).
 */
object NetFolders {
    private val app get() = AppHost.app
    private val root get() = File(app.filesDir, "net")

    /** Downloaded photos kept in the shadows before the least recently used become placeholders again. */
    private const val KEEP_BYTES = 4L shl 30

    data class Entry(
        /** the document's id in its provider (to build its address under [Folder.tree]) */
        val docId: String,
        val size: Long,
        val modified: Long,
        /** a photo: whether the whole file is here (false: a placeholder) */
        val fetched: Boolean = false,
        /** when the photo was last opened (for [KEEP_BYTES]) */
        val used: Long = 0,
    )

    data class Folder(
        val tree: String,
        /** the shadow folder: the library folder's path */
        val local: String,
        val name: String,
        /** path relative to [local] -> the share's file */
        val files: Map<String, Entry> = emptyMap(),
    )

    private val folders = HashMap<String, Folder>()
    private var loaded = false
    private val registry get() = File(root, "folders.json")

    @Synchronized
    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(registry.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val fo = o.getJSONObject("files")
                val files = fo.keys().asSequence().associateWith { k ->
                    val e = fo.getJSONObject(k)
                    Entry(e.getString("id"), e.getLong("size"), e.getLong("modified"), e.optBoolean("fetched"), e.optLong("used"))
                }
                val f = Folder(o.getString("tree"), o.getString("local"), o.getString("name"), files)
                folders[f.local] = f
            }
        }
    }

    @Synchronized
    private fun save() {
        root.mkdirs()
        val tmp = File(root, "folders.json.tmp")
        val a = JSONArray()
        for (f in folders.values) {
            val fo = JSONObject()
            for ((k, e) in f.files) fo.put(k, JSONObject().put("id", e.docId).put("size", e.size).put("modified", e.modified).put("fetched", e.fetched).put("used", e.used))
            a.put(JSONObject().put("tree", f.tree).put("local", f.local).put("name", f.name).put("files", fo))
        }
        tmp.writeText(a.toString())
        tmp.renameTo(registry)
    }

    /** The network folder whose shadow holds [path] (a photo, a sidecar or a folder), or null for a phone folder. */
    @Synchronized
    fun folderOf(path: String): Folder? {
        load()
        return folders.values.firstOrNull { path == it.local || path.startsWith(it.local + "/") }
    }

    fun isNetwork(path: String): Boolean = folderOf(path) != null

    /** The share's name of a shadow folder (for the settings' folder list), else null. */
    fun label(path: String): String? = folderOf(path)?.takeIf { it.local == path }?.let { "${it.name} · network" }

    private fun rel(f: Folder, path: String) = path.removePrefix(f.local).trimStart('/')

    private fun docUri(f: Folder, e: Entry): Uri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(f.tree), e.docId)

    /**
     * A folder picked without a phone path: kept with its rights, given a shadow and read once. Returns the shadow's path
     * (the library folder to add), or null when it cannot be read.
     */
    fun add(tree: Uri): String? {
        runCatching {
            app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = runCatching {
            app.contentResolver.query(top, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.replace('/', '_')?.ifBlank { null } ?: return null
        val local = File(File(root, hash(tree.toString())), name).path
        synchronized(this) {
            load()
            if (folders[local] == null) folders[local] = Folder(tree.toString(), local, name)
            save()
        }
        return if (runCatching { sync(local) }.isSuccess) local else null
    }

    /** The library forgot the folder: its shadow goes too (nothing on the share changes). */
    fun remove(path: String) {
        val f = synchronized(this) { load(); folders.remove(path)?.also { save() } } ?: return
        File(f.local).parentFile?.deleteRecursively()
    }

    /** Every network folder brought up to date ([sync]); one that cannot be reached is left as it was. */
    fun syncAll(): List<String> {
        val all = synchronized(this) { load(); folders.keys.toList() }
        return all.mapNotNull { p -> runCatching { sync(p) }.exceptionOrNull()?.let { "${File(p).name}: ${it.message}" } }
    }

    /**
     * The shadow of [local] made like the share: new photos become placeholders, a photo that changed on the share is a
     * placeholder again, newer sidecars come down, what went from the share goes from the shadow. Hidden files and NAS
     * system folders ("@eaDir", "#recycle") are skipped.
     */
    fun sync(local: String) {
        val f = synchronized(this) { load(); folders[local] } ?: return
        val tree = Uri.parse(f.tree)
        val seen = HashMap<String, Entry>()
        fun walk(docId: String, rel: String) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
            val rows = app.contentResolver.query(children, cols, null, null, null)?.use { c ->
                buildList<List<String>> { while (c.moveToNext()) add(listOf<String>(c.getString(0), c.getString(1), c.getString(2), if (c.isNull(3)) "0" else c.getLong(3).toString(), if (c.isNull(4)) "0" else c.getLong(4).toString())) }
            } ?: throw java.io.IOException("the folder cannot be read")
            for ((id, name, mime, size, modified) in rows) {
                if (name.startsWith(".") || name.startsWith("@") || name.startsWith("#")) continue
                val r = if (rel.isEmpty()) name else "$rel/$name"
                if (mime == Document.MIME_TYPE_DIR) { File(f.local, r).mkdirs(); walk(id, r); continue }
                seen[r] = Entry(id, size.toLong(), modified.toLong())
            }
        }
        File(f.local).mkdirs()
        walk(DocumentsContract.getTreeDocumentId(tree), "")
        val old = f.files
        val now = HashMap<String, Entry>()
        for ((r, remote) in seen) {
            val file = File(f.local, r)
            val before = old[r]
            if (r.endsWith(".xmp", ignoreCase = true)) {
                // a sidecar: down when the share's is newer than the one last seen (or there is none here)
                if (before == null || !file.isFile || remote.modified > before.modified || remote.size != before.size) {
                    download(f, remote, file)
                }
                now[r] = remote.copy(fetched = true)
            } else {
                val same = before != null && before.size == remote.size && before.modified == remote.modified && file.isFile && file.length() == remote.size
                if (same) now[r] = before!!.copy(docId = remote.docId)
                else { placeholder(file, remote); now[r] = remote }
            }
        }
        // gone from the share: gone here (the scan then drops the rows)
        for (r in old.keys - seen.keys) File(f.local, r).delete()
        synchronized(this) { folders[local] = f.copy(files = now); save() }
        watch(f)
    }

    private fun placeholder(file: File, e: Entry) {
        file.parentFile?.mkdirs()
        RandomAccessFile(file, "rw").use { it.setLength(0); it.setLength(e.size) }
        if (e.modified > 0) file.setLastModified(e.modified)
    }

    private fun download(f: Folder, e: Entry, file: File) {
        file.parentFile?.mkdirs()
        val part = File(file.parentFile, ".${file.name}.part")
        try {
            app.contentResolver.openInputStream(docUri(f, e))!!.use { i -> part.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
            if (!part.renameTo(file)) throw java.io.IOException("rename failed")
            if (e.modified > 0) file.setLastModified(e.modified)
        } finally { part.delete() }
    }

    /**
     * Called before the engine opens [rawPath]: a placeholder is downloaded whole (the engine reads photos as files), and
     * the oldest downloaded photos beyond [KEEP_BYTES] become placeholders again. Nothing for a phone folder's photo.
     */
    fun prepare(rawPath: String) {
        val f = folderOf(rawPath) ?: return
        val r = rel(f, rawPath)
        val e = f.files[r] ?: return
        if (!e.fetched) download(f, e, File(rawPath))
        synchronized(this) {
            val cur = folders[f.local] ?: return
            folders[f.local] = cur.copy(files = cur.files + (r to e.copy(fetched = true, used = System.currentTimeMillis())))
            evict()
            save()
        }
    }

    @Synchronized
    private fun evict() {
        val fetched = folders.values.flatMap { f -> f.files.filter { it.value.fetched && !it.key.endsWith(".xmp", true) }.map { Triple(f, it.key, it.value) } }
        var total = fetched.sumOf { it.third.size }
        for ((f, r, e) in fetched.sortedBy { it.third.used }) {
            if (total <= KEEP_BYTES) break
            if (System.currentTimeMillis() - e.used < 60_000) continue
            placeholder(File(f.local, r), e)
            val cur = folders[f.local] ?: continue
            folders[f.local] = cur.copy(files = cur.files + (r to e.copy(fetched = false)))
            total -= e.size
        }
    }

    /**
     * EXIF of [file]: for a placeholder read from the share piece by piece (the header and the embedded preview, not the
     * whole photo); null when [file] is not a placeholder (the caller reads the file).
     */
    fun <T> exif(file: File, read: (ExifInterface) -> T): T? {
        val f = folderOf(file.path) ?: return null
        val e = f.files[rel(f, file.path)]?.takeIf { !it.fetched } ?: return null
        return app.contentResolver.openFileDescriptor(docUri(f, e), "r")?.use { pfd -> read(ExifInterface(pfd.fileDescriptor)) }
    }

    /** A placeholder (a photo of a network folder not downloaded): its bytes are not the photo's. */
    fun isPlaceholder(file: File): Boolean {
        val f = folderOf(file.path) ?: return false
        return f.files[rel(f, file.path)]?.fetched == false
    }

    /** After the library deleted photos: what went from a shadow goes from the share (photos and sidecars). */
    fun afterDelete(paths: List<String>) {
        for (p in paths) {
            val f = folderOf(p) ?: continue
            val r = rel(f, p)
            val e = f.files[r] ?: continue
            if (File(p).exists()) continue
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, docUri(f, e)) }
            synchronized(this) { folders[f.local]?.let { cur -> folders[f.local] = cur.copy(files = cur.files - r); save() } }
        }
    }

    // ------------------------------------------------------------------ sidecars up

    private val observers = HashMap<String, FileObserver>()

    /** Sidecars the app writes in a shadow go up to the share as soon as they are closed. */
    @Synchronized
    private fun watch(f: Folder) {
        File(f.local).walkTopDown().filter { it.isDirectory }.forEach { dir ->
            if (observers.containsKey(dir.path)) return@forEach
            @Suppress("DEPRECATION")
            val o = object : FileObserver(dir.path, CLOSE_WRITE or MOVED_TO) {
                override fun onEvent(event: Int, name: String?) {
                    if (name == null || !name.endsWith(".xmp", true) || name.startsWith(".")) return
                    AppEngine.scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { upload(File(dir, name)) } }
                }
            }
            o.startWatching()
            observers[dir.path] = o
        }
    }

    private fun upload(file: File) {
        val f = folderOf(file.path) ?: return
        val r = rel(f, file.path)
        val known = f.files[r]
        val tree = Uri.parse(f.tree)
        val uri = if (known != null) docUri(f, known) else {
            // a new sidecar: made in the share's folder of the photo
            val parentRel = r.substringBeforeLast('/', "")
            val parentId = if (parentRel.isEmpty()) DocumentsContract.getTreeDocumentId(tree)
            else f.files.entries.firstOrNull { it.key.substringBeforeLast('/', "") == parentRel }?.value?.docId?.let { sib -> parentOfDoc(tree, sib) } ?: return
            DocumentsContract.createDocument(app.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, parentId), "application/octet-stream", file.name) ?: return
        }
        app.contentResolver.openOutputStream(uri, "wt")!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        // what the share holds now, so the next sync does not bring it down again
        val id = DocumentsContract.getDocumentId(uri)
        val (size, modified) = app.contentResolver.query(uri, arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
            if (c.moveToFirst()) (if (c.isNull(0)) file.length() else c.getLong(0)) to (if (c.isNull(1)) 0L else c.getLong(1)) else null
        } ?: (file.length() to 0L)
        synchronized(this) { folders[f.local]?.let { cur -> folders[f.local] = cur.copy(files = cur.files + (r to Entry(id, size, modified, fetched = true))); save() } }
    }

    /** The folder holding a document, from a sibling's id: PFM's ids are paths ("n:<conn>:/a/b/c"); others are asked. */
    private fun parentOfDoc(tree: Uri, siblingId: String): String? =
        if (siblingId.startsWith("n:") || siblingId.startsWith("f:")) siblingId.substringBeforeLast('/').let { if (it.endsWith(":")) "$it/" else it }
        else runCatching {
            DocumentsContract.findDocumentPath(app.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, siblingId))?.path?.dropLast(1)?.lastOrNull()
        }.getOrNull()

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)
}
