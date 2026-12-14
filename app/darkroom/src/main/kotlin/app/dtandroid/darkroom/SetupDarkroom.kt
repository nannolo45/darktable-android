// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EnginePaths
import app.dtandroid.engine.api.FileLayoutStore
import app.dtandroid.engine.fake.FakeEngine
import app.dtandroid.schema.SchemaLoader
import app.dtandroid.schema.UiSchema
import app.dtandroid.schema.layout.BuiltinLayouts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Brief P13b-2: the darkroom the setup's pictures show: the real darkroom screens on the stand-in engine with the
 * interface preview's sample series, as the screenshot tests build it. Never the real engine: nothing of darktable runs
 * for a picture, and nothing of the person's photos or edits is touched ([dir] is the app's cache).
 */
object SetupDarkroom {
    /** the preview size the pictures ask for (they are small) and the thumbnails of the sample series */
    private const val PREVIEW = 480
    private const val THUMBNAIL = 160

    /**
     * Makes it in the background; [schema] and [builtins] may be the app's own (already read), else they are read from
     * the app's resources. The engine's catalog reads the schema's text once more (the stand-in needs its fields).
     */
    suspend fun create(dir: File, scope: CoroutineScope, schema: UiSchema? = null, builtins: BuiltinLayouts? = null): DarkroomController =
        withContext(Dispatchers.Default) {
            dir.mkdirs()
            val engine = InterfacePreview.engine(SchemaLoader.schemaTextFromResources(), FakeEngine.Timing.NONE)
            engine.init(EnginePaths(dir.path, dir.path, dir.path, dir.path, dir.path))
            val b = builtins ?: BuiltinLayouts.fromResources()
            val layouts = FileLayoutStore(File(dir, "layouts/layouts.json"), { wf -> b.presets(wf).map { it.name to it.params } },
                b.defaultWorkflow, b.fallbackLayout)
            val c = DarkroomController(engine, schema ?: SchemaLoader.fromResources(), b, layouts, scope, previewMaxSize = PREVIEW,
                thumbnailSize = THUMBNAIL)
            c.start(InterfacePreview.series(File(dir, "series")), 0, filmstrip = false, thumbnails = true)
            c
        }
}
