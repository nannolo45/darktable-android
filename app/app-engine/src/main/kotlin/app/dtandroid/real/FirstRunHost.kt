// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import java.io.File

/**
 * Brief P8a-2: whether the first run is due: never finished or skipped, and the app has neither a library folder nor a
 * LightPhotoLibrary server (an install that already works is left alone). A hand-off link from LightPhotoLibrary skips it.
 */
object FirstRun {
    private fun marker(ctx: Context) = File(ctx.applicationContext.filesDir, "settings/first-run-done")

    fun due(ctx: Context): Boolean =
        !marker(ctx).exists() && AppHost.servers.list().isEmpty() && AppLibrary.index.folders().isEmpty()

    fun markDone(ctx: Context) { runCatching { marker(ctx).apply { parentFile?.mkdirs() }.writeText("done\n") } }

    /** Settings › library › "show the first run again" */
    fun reset(ctx: Context) { marker(ctx).delete() }
}
