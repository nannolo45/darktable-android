// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.Application
import app.dtandroid.darkroom.robust.CrashLog
import app.dtandroid.darkroom.robust.ExitReasons
import app.dtandroid.darkroom.robust.MemoryTrim
import kotlinx.coroutines.launch

/** Starts the engine as soon as the process starts, so unpacking overlaps with the first screen (also when the background sync job starts the process). */
class RealApp : Application() {
    /** brief P4a: Android asks for memory back; the darkroom's edit stays (AppHost.trimMemory) */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppHost.trimMemory(level)
    }

    @Deprecated("Android still calls it on older versions")
    override fun onLowMemory() {
        @Suppress("DEPRECATION") super.onLowMemory()
        AppHost.trimMemory(MemoryTrim.LOW_MEMORY)
    }

    override fun onCreate() {
        super.onCreate()
        AppHost.init(this)
        app.dtandroid.sidecars.UiWords.translate = { app.dtandroid.darkroom.AppText.t(it) }
        app.dtandroid.darkroom.AppText.use(AppLanguages.wrap(this).resources)
        // brief P9m: darktable's own text in the app's language, before the schema is built
        AppLanguages.useFor(this)
        // brief P4a: uncaught exceptions are written to the crash log before the process dies; how the last runs
        // ended (native crashes, ANRs, low-memory kills) is read from Android and added, off the main thread
        AppHost.crashLog.install()
        Thread({ ExitReasons.collect(this, AppHost.crashLog) }, "dta-exit-reasons").start()
        AppEngine.start(this)
        // brief P4a: a failed engine start is logged too (the start page says it; the log keeps it)
        AppEngine.scope.launch {
            AppEngine.status.collect { st -> if (st is AppEngine.Status.Failed) AppHost.crashLog.append(CrashLog.KIND_START, st.text) }
        }
    }
}
