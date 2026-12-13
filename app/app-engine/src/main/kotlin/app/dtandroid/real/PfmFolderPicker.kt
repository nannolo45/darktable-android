// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Folder picking with PFM (the owner's file manager, package `dev.litefiles`): when it is installed and settings › library ›
 * "choose folders with PFM" is on, every folder picker of the app opens PFM's own folder chooser
 * (`dev.litefiles.action.PICK_FOLDER`) instead of Android's. PFM answers like Android's picker does: a tree address
 * (`content://dev.litefiles.places/tree/f:<path>`) with lasting read and write rights, plus the path in [EXTRA_PATH].
 * Without PFM (or with the setting off) this is Android's [ActivityResultContracts.OpenDocumentTree].
 */
class PickFolder(private val usePfm: () -> Boolean) : ActivityResultContract<Uri?, Uri?>() {
    private val system = ActivityResultContracts.OpenDocumentTree()

    override fun createIntent(context: Context, input: Uri?): Intent =
        if (usePfm() && pfmInstalled(context)) pfmIntent()
        else system.createIntent(context, input)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null

    companion object {
        const val PFM_PACKAGE = "dev.litefiles"
        const val ACTION_PICK_FOLDER = "dev.litefiles.action.PICK_FOLDER"
        const val EXTRA_PATH = "dev.litefiles.extra.PATH"
        /** PFM's folder provider; its document ids are "f:" + an absolute path */
        const val PFM_AUTHORITY = "dev.litefiles.places"

        private fun pfmIntent() = Intent(ACTION_PICK_FOLDER).setPackage(PFM_PACKAGE)

        /** whether an installed PFM knows how to choose a folder (older PFM builds do not) */
        fun pfmInstalled(context: Context): Boolean =
            context.packageManager.resolveActivity(pfmIntent(), PackageManager.MATCH_DEFAULT_ONLY) != null

        /**
         * A picked folder's path, for folders read in place: Android's own tree addresses (`primary:DCIM/Camera` is
         * `/storage/emulated/0/DCIM/Camera`, another volume `/storage/<id>/…`) and PFM's (`f:/storage/…`, from PFM's chooser
         * or from PFM inside Android's picker). null for any other provider.
         */
        fun treePath(uri: Uri): String? = runCatching {
            val id = android.provider.DocumentsContract.getTreeDocumentId(uri)
            when (uri.authority) {
                PFM_AUTHORITY -> id.removePrefix("f:").takeIf { id.startsWith("f:/") }
                "com.android.externalstorage.documents" -> {
                    val volume = id.substringBefore(':')
                    val rel = id.substringAfter(':', "")
                    val base = if (volume == "primary") android.os.Environment.getExternalStorageDirectory().path else "/storage/$volume"
                    if (rel.isEmpty()) base else "$base/$rel"
                }
                else -> null
            }
        }.getOrNull()
    }
}
