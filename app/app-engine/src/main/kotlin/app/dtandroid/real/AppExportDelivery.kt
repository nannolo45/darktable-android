// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.AppText
import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import app.dtandroid.darkroom.Delivered
import app.dtandroid.darkroom.ExportDelivery
import app.dtandroid.darkroom.LplOffer
import app.dtandroid.darkroom.SeriesItem
import kotlinx.coroutines.flow.Flow
import app.dtandroid.darkroom.ExportTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Brief P3g: the export screen's destinations on the phone. "this device": the shared Pictures/darktable folder
 * through MediaStore (no storage permission needed from Android 10 on, the app's minimum); "share to an app": a
 * copy in the app's cache, offered through a FileProvider, and the share sheet once the whole export is done.
 */
class AppExportDelivery(private val app: Application) : ExportDelivery {
    override val scratch: File = File(app.cacheDir, "export")
    @Volatile override var folder: String? = null
    private val shared = File(app.cacheDir, "shared")

    override suspend fun deliver(file: File, name: String, mime: String, target: ExportTarget, item: SeriesItem, replace: Boolean, progress: (Float) -> Unit): Delivered = withContext(Dispatchers.IO) {
        when (target) {
            // P10h: the folder the user picked (Android's folder picker), else Pictures/darktable; "/" in the name: subfolders.
            // X1: [replace] writes over the file of that name ("overwrite", "overwrite if changed")
            ExportTarget.DEVICE -> Delivered((folder?.let { toTree(Uri.parse(it), file, name, mime, replace) } ?: toPictures(file, name, mime, replace)).toString())
            // brief P3i (R18): the photo's own server, its id and version; a server that does not answer keeps it for the next
            // sync. Brief P9a: through the bridge's host (nothing goes out while the bridge is off)
            ExportTarget.LPL -> Lpl.host.sendExport(item, name, file, progress)
            ExportTarget.SHARE -> {
                shared.mkdirs()
                // files shared by an earlier export are dropped after an hour
                shared.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > KEEP_SHARED_MS }?.forEach { it.delete() }
                val out = File(shared, name)
                file.copyTo(out, overwrite = true)
                Delivered(FileProvider.getUriForFile(app, "${app.packageName}.exports", out).toString())
            }
        }
    }

    /** brief P3i: LightPhotoLibrary is on offer for a photo of a server whose last heartbeat answer says `exports` (P9a: not listed without the bridge) */
    override fun lplOffer(item: SeriesItem?): LplOffer = Lpl.host.exportOffer(item)

    override val lplOfferChanges: Flow<Int> get() = Lpl.host.exportOfferChanges

    /**
     * X1 ("on conflict"): the file [name] of "this device": in the picked folder through the documents provider, else in
     * Pictures/darktable through MediaStore (which lists the files this app wrote: Android shows an app only its own
     * pictures without a storage permission). Its last change in ms, or null when there is none.
     */
    override fun existing(name: String, target: ExportTarget): Long? {
        if (target != ExportTarget.DEVICE) return null
        return runCatching {
            val f = folder
            if (f != null) treeFile(Uri.parse(f), name)?.second else picturesFile(name)?.second
        }.getOrNull()
    }

    /** X1: the picked folder's document [name] (subfolders followed, none made) and its last change (ms, 0 unknown) */
    private fun treeFile(tree: Uri, name: String): Pair<Uri, Long>? {
        var dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (part in name.split('/').dropLast(1)) dir = childDir(tree, dir, part) ?: return null
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val file = name.substringAfterLast('/')
        app.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == file && c.getString(2) != DocumentsContract.Document.MIME_TYPE_DIR)
                return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)) to (if (c.isNull(3)) 0L else c.getLong(3))
        }
        return null
    }

    private fun picturesPath(name: String) =
        Environment.DIRECTORY_PICTURES + "/darktable" + name.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "/$it" }

    /** X1: this app's picture [name] in Pictures/darktable and its last change (ms) */
    private fun picturesFile(name: String): Pair<Uri, Long>? {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_MODIFIED)
        val where = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)"
        val dir = picturesPath(name)
        app.contentResolver.query(collection, cols, where, arrayOf(name.substringAfterLast('/'), dir, "$dir/"), null)?.use { c ->
            if (c.moveToFirst()) return android.content.ContentUris.withAppendedId(collection, c.getLong(0)) to (if (c.isNull(1)) 0L else c.getLong(1) * 1000)
        }
        return null
    }

    /** X1: write [file] over [uri] (truncating it) */
    private fun overwrite(uri: Uri, file: File) {
        (app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException(AppText.t("the export folder cannot be written: choose it again"))).use { o ->
            file.inputStream().use { it.copyTo(o) }
        }
    }

    private fun toPictures(file: File, name: String, mime: String, replace: Boolean): Uri {
        val cr = app.contentResolver
        if (replace) picturesFile(name)?.first?.let { uri ->
            // pending while written, so MediaStore reads the new file (its date and size) when it is released
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 1) }, null, null)
            try { overwrite(uri, file) } finally {
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
            return uri
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name.substringAfterLast('/'))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, picturesPath(name))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("Pictures/darktable cannot be written")
        try {
            (cr.openOutputStream(uri, "w") ?: throw IOException("Pictures/darktable cannot be written")).use { o ->
                file.inputStream().use { it.copyTo(o) }
            }
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /**
     * P10h: into the picked folder [tree] (its permission was kept when it was picked), through Android's documents provider:
     * the subfolders of [name] are found or made, then the file; a name already there gets the provider's " (1)".
     */
    private fun toTree(tree: Uri, file: File, name: String, mime: String, replace: Boolean): Uri {
        val cr = app.contentResolver
        if (replace) treeFile(tree, name)?.first?.let { overwrite(it, file); return it }
        var dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (part in name.split('/').dropLast(1)) dir = childDir(tree, dir, part)
            ?: DocumentsContract.createDocument(cr, dir, DocumentsContract.Document.MIME_TYPE_DIR, part)
            ?: throw IOException(AppText.t("the export folder cannot be written: choose it again"))
        val out = DocumentsContract.createDocument(cr, dir, mime, name.substringAfterLast('/'))
            ?: throw IOException(AppText.t("the export folder cannot be written: choose it again"))
        try {
            (cr.openOutputStream(out, "w") ?: throw IOException(AppText.t("the export folder cannot be written: choose it again"))).use { o ->
                file.inputStream().use { it.copyTo(o) }
            }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(cr, out) }
            throw e
        }
        return out
    }

    /** the folder [name] directly in [dir], or null */
    private fun childDir(tree: Uri, dir: Uri, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
        app.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
                return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }

    override fun finished(target: ExportTarget, mime: String, delivered: List<String>) {
        if (target != ExportTarget.SHARE || delivered.isEmpty()) return
        val uris = ArrayList(delivered.map { Uri.parse(it) })
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.startActivity(Intent.createChooser(send, AppText.t("share the export")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val KEEP_SHARED_MS = 60 * 60 * 1000L
    }
}
