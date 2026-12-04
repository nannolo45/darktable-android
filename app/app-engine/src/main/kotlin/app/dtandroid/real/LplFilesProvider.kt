// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import app.dtandroid.lplapi.LplApi
import java.io.File
import java.io.FileNotFoundException

/**
 * Brief P9a-2 (PLAN.md 4.7): darktable owns the photo files; the LightPhotoLibrary app reads and writes them here.
 * `content://app.dtandroid.lplfiles/work/<server>/<id>/<file>` (RAW, XMP, version XMPs, preview, thumbnail),
 * `/luts/<path>` (lut3d's folder), `/exports/<file>` (an export to send). Signature permission [LplApi.PERMISSION] in the
 * manifest; paths are checked by [app.dtandroid.sidecars.SharedPaths] (no `..`, no link out of the folder).
 * `delete` removes a file, or a photo's whole folder (`work/<server>/<id>`). Never a RAW written over (rule 4): mode "w"
 * on an existing RAW is refused; the add-on writes a new RAW to `<name>.part` and renames it with [call] "rename".
 */
class LplFilesProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileOf(uri: Uri): File {
        val segs = uri.pathSegments
        if (segs.size < 2) throw FileNotFoundException("no such file")
        val rel = segs.drop(1).joinToString("/")
        context?.applicationContext?.let { AppHost.init(it as android.app.Application) }
        return when (segs[0]) {
            LplApi.ROOT_WORK -> AddonFiles.work(rel)
            LplApi.ROOT_LUTS -> AddonFiles.luts(rel)
            LplApi.ROOT_EXPORTS -> AddonFiles.exports(rel)
            else -> null
        } ?: throw FileNotFoundException("not a file darktable shares")
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = fileOf(uri)
        val writing = mode.contains('w') || mode.contains('a')
        if (writing && f.isFile && isRaw(f)) throw SecurityException("a RAW file is never written over")
        if (writing) f.parentFile?.mkdirs()
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileOf(uri)
        val c = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, COLUMN_MTIME, COLUMN_CHILDREN))
        if (f.exists()) c.addRow(arrayOf(f.name, if (f.isFile) f.length() else 0L, f.lastModified(), f.list()?.joinToString("/") ?: ""))
        return c
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val f = fileOf(uri)
        return if (f.isDirectory) (if (f.deleteRecursively()) 1 else 0) else if (f.delete()) 1 else 0
    }

    /** "rename": arg = the new relative path under the same root (a finished download: `<name>.part` → `<name>`). */
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        if (method != "rename" || extras == null) return null
        val from = fileOf(Uri.parse(extras.getString("from") ?: return null))
        val to = fileOf(Uri.parse(extras.getString("to") ?: return null))
        to.parentFile?.mkdirs()
        val ok = from.isFile && (!to.exists() || !isRaw(to)) && from.renameTo(to)
        return android.os.Bundle().apply { putBoolean("ok", ok) }
    }

    override fun getType(uri: Uri): String = "application/octet-stream"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun isRaw(f: File) = !f.name.endsWith(".xmp", true) && !f.name.endsWith(".json", true) &&
        !f.name.endsWith(".rgba", true) && !f.name.endsWith(".jpg", true) && !f.name.endsWith(".part", true) &&
        f.path.startsWith(DarktableEditor.workRoot.path)

    companion object {
        const val COLUMN_MTIME = "mtime"
        const val COLUMN_CHILDREN = "children"
    }
}
