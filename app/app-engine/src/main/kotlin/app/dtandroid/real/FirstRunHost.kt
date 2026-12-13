// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.content.Context
import app.dtandroid.darkroom.TutorialPart
import app.dtandroid.darkroom.TutorialStore
import java.io.File

/**
 * Brief P13a section 1: the tutorial's store on this phone (`settings/tutorial.json`) and whether the setup is due:
 * it was never finished or skipped. Brief P8a-2's rule ("no folder and no server") and its marker file
 * `settings/first-run-done` are no longer consulted, so people who already use the app see the new setup once too, with
 * their present values filled in. A hand-off link from LightPhotoLibrary does not start it (MainActivity).
 */
object FirstRun {
    @Volatile private var kept: TutorialStore? = null

    fun store(ctx: Context): TutorialStore = kept ?: synchronized(this) {
        kept ?: TutorialStore(File(ctx.applicationContext.filesDir, "settings/tutorial.json")).also { kept = it }
    }

    fun due(ctx: Context): Boolean = store(ctx).state.value.setupDue

    /** The instrumented tests ([HangGuard]): the setup and both tours count as gone through. */
    fun markDone(ctx: Context) = store(ctx).markAllDone()

    /** Settings › about › tutorial › "run the setup again" */
    fun reset(ctx: Context) = store(ctx).clear(TutorialPart.SETUP)
}
