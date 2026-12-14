// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.LutRoot
import app.dtandroid.darkroom.LutRootPick
import app.dtandroid.darkroom.LutRootProblem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File

/**
 * Owner, 13 Dec 2026: the LUT 3D root folder in use (desktop's `plugins/darkroom/lut3d/def_path`), from settings ›
 * LUT files. The setting (`AppPrefs.lutFolder`) holds a real path or null (the app's own folder); [LutRoot] decides
 * whether it can be used now. The one [app.dtandroid.sidecars.LutFolder] of the app (LightPhotoLibrary's LUT sync,
 * "Add from phone…", lut 3D's chooser) is pointed at it, and the engine is told through the darkroom's watch of the folder.
 */
object AppLutFolder {
    /** the app's own LUT folder: the one LightPhotoLibrary's agent was made with (files/lpl/luts) */
    val appFolder: File get() = Lpl.host.luts.folder.defaultRoot

    @Volatile private var pickProblem: LutRootProblem? = null
    @Volatile private var useProblem: LutRootProblem? = null
    private val _problem = MutableStateFlow<LutRootProblem?>(null)
    /** why a picked folder was refused, or why the chosen one is not used now; null when all is well */
    val problem: StateFlow<LutRootProblem?> = _problem.asStateFlow()

    private fun publish() { _problem.value = pickProblem ?: useProblem }

    /** the app's private folders: no permission is needed there */
    private fun appStorage(): List<File> = listOfNotNull(AppHost.app.filesDir, AppHost.app.cacheDir, AppHost.app.getExternalFilesDir(null))

    /** The folder to use now for the stored setting. */
    fun current(): File {
        val (f, p) = LutRoot.effective(AppHost.settings.values.value.lutFolder, AppLibrary.allFilesAccess(), appFolder, appStorage())
        useProblem = p
        publish()
        return f
    }

    /** Point the app's LUT folder at [current] (the darkroom then tells the engine). */
    fun apply() {
        val f = current()
        runCatching { Lpl.host.luts.folder.moveTo(if (f == appFolder) null else f) }
    }

    /** Follow the setting from now on (called once, at the app's start). */
    fun start() {
        apply()
        AppEngine.scope.launch {
            AppHost.settings.values.map { it.lutFolder }.distinctUntilChanged().collect { apply() }
        }
    }

    /** Android's folder picker answered with [treePath] (the picked folder's path, null: it has none). */
    fun picked(treePath: String?) {
        when (val r = LutRoot.resolve(treePath, AppLibrary.allFilesAccess(), appFolder, appStorage())) {
            is LutRootPick.Use -> {
                pickProblem = null
                publish()
                runCatching { AppHost.settings.update { it.copy(lutFolder = r.path) } }
            }
            is LutRootPick.Refused -> { pickProblem = r.problem; publish() }
        }
    }

    /** "back to the default" and "use the app's folder" */
    fun backToDefault() {
        pickProblem = null
        publish()
        runCatching { AppHost.settings.update { it.copy(lutFolder = null) } }
    }
}
