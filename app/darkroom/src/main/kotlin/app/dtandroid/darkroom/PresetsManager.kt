// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.EngineException
import app.dtandroid.engine.api.Preset
import app.dtandroid.engine.api.PresetChanges
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.Locale

/**
 * Brief X8b: desktop's preferences › presets tab (gui/preferences.c init_tab_presets): every preset of every processing
 * module in one list, by module, with the columns name, model, maker, lens, ISO, exposure, aperture, focal length and
 * auto; a user preset opens the edit preset dialog (X5's sheet: rename, description, auto-apply, filter, export, delete);
 * import… and export… (every user preset as a .dtpreset file) work on the whole list. darktable's own presets are listed
 * and cannot be changed, as on desktop.
 */
class PresetsManager(private val c: DarkroomController) {
    data class Entry(val op: String, val module: String, val preset: Preset) {
        val key: String get() = "$op/${preset.name}"
    }

    data class State(
        val loading: Boolean = false,
        val entries: List<Entry> = emptyList(),
        /** the preset whose edit sheet is open */
        val editing: Entry? = null,
        /** the preset asked about before it is deleted */
        val deleting: Entry? = null,
        val note: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Every module's presets, in the schema's module order by name; a module without presets is left out. */
    suspend fun load() {
        _state.update { it.copy(loading = true) }
        val out = ArrayList<Entry>()
        val modules = c.schema.modules.values.sortedBy { it.name.lowercase(Locale.ROOT) }
        for (m in modules) {
            val list = try { c.engineRead { e -> e.presets(m.op, 0) } } catch (e: EngineException) { continue }
            // one row per name (darktable keeps a preset once per module version)
            for (p in list.groupBy { it.name }.values.map { v -> v.firstOrNull { it.usable } ?: v.first() })
                out += Entry(m.op, m.name, p)
        }
        _state.update { it.copy(loading = false, entries = out) }
    }

    fun edit(e: Entry?) = _state.update { it.copy(editing = e?.takeIf { !it.preset.builtin }, deleting = null) }
    fun askDelete(e: Entry?) = _state.update { it.copy(deleting = e?.takeIf { !it.preset.builtin }) }
    fun note(text: String?) = _state.update { it.copy(note = text) }

    /** the edit sheet's "save" (X5: a new name is a rename first, as desktop's dialog does) */
    suspend fun save(e: Entry, newName: String, changes: PresetChanges) {
        val ok = c.stylesPresets.editPreset(InstanceKey(e.op, 0), e.preset.name, newName, changes)
        _state.update { it.copy(editing = if (ok) null else it.editing, note = c.stylesPresets.state.value.note) }
        if (ok) load()
    }

    suspend fun delete(e: Entry) {
        c.stylesPresets.deletePreset(InstanceKey(e.op, 0), e.preset.name)
        _state.update { it.copy(deleting = null, editing = null, note = c.stylesPresets.state.value.note) }
        load()
    }

    /** one preset as a .dtpreset file (the host's save dialog) */
    suspend fun export(e: Entry) {
        c.stylesPresets.exportPreset(e.op, e.preset.name)
        _state.update { it.copy(note = c.stylesPresets.state.value.note) }
    }

    /** desktop's "export…": every user preset as a .dtpreset file, into a folder the host asks for */
    suspend fun exportAll(workDir: File): Int {
        val users = _state.value.entries.filter { !it.preset.builtin }
        val dir = File(workDir, "presets-export-${System.nanoTime()}").apply { mkdirs() }
        val files = ArrayList<Pair<String, ByteArray>>()
        try {
            for (u in users) {
                runCatching { c.engineRead { e -> e.presetExport(u.op, u.preset.name, dir.path) } }.getOrNull()?.let { path ->
                    val f = File(path)
                    files += "${u.op}_${f.name}" to f.readBytes()
                }
            }
        } finally {
            dir.deleteRecursively()
        }
        _state.update { it.copy(note = AppText.or(R.string.x8b_presets_exported, "%1\$d of %2\$d presets exported", files.size, users.size)) }
        if (files.isNotEmpty()) c.stylesPresets.saver?.save(files)
        return files.size
    }

    /**
     * desktop's "import…": .dtpreset files ([files]: name and bytes from Android's picker), each stored with darktable's
     * importer; a name that exists is left as it is and said so (the module's own presets list asks about overwriting)
     */
    suspend fun import(files: List<Pair<String, ByteArray>>, workDir: File): List<String> {
        val dir = File(workDir, "presets-import-${System.nanoTime()}").apply { mkdirs() }
        val lines = ArrayList<String>()
        try {
            for ((i, f) in files.withIndex()) {
                val (shown, bytes) = f
                val file = File(dir, "$i.dtpreset").apply { writeBytes(bytes) }
                lines += try {
                    val r = c.engineRead { e -> e.presetImport(file.path, overwrite = false) }
                    "$shown: ${DtNames.display(r.name)}" + if (r.usable) "" else " (${AppText.t("not usable by this version")})"
                } catch (e: EngineException) {
                    "$shown: ${e.detail}"
                }
            }
        } finally {
            dir.deleteRecursively()
        }
        _state.update { it.copy(note = lines.joinToString("\n")) }
        load()
        return lines
    }

    companion object {
        /** desktop's columns for a preset (gui/preferences.c tree_insert_presets): model, maker, lens, ISO, exposure, aperture, focal length */
        fun columns(p: Preset): List<String> {
            val m = p.match
            fun any(s: String) = if (s.isBlank() || s == "%") "" else s
            fun range(r: app.dtandroid.engine.api.PresetRange, fmt: (Double) -> String): String =
                if (r.min <= 0.0 && r.max == null) "" else "${fmt(r.min)} – ${r.max?.let(fmt) ?: "∞"}"
            val num = { v: Double -> if (v == Math.floor(v)) String.format(Locale.ROOT, "%.0f", v) else String.format(Locale.ROOT, "%.1f", v) }
            val exposure = { v: Double -> if (v > 0 && v < 1) "1/${Math.round(1 / v)}" else num(v) }
            val focalMax = m.focalLength.max
            val focal = if (m.focalLength.min <= 0.0 && (focalMax == null || focalMax >= 1000.0)) "" else range(m.focalLength, num)
            if (!p.autoapply && !p.filter) return List(7) { "" }
            return listOf(any(m.model), any(m.maker), any(m.lens), range(m.iso, num), range(m.exposure, exposure), range(m.aperture) { "f/" + num(it) }, focal)
        }

        /** the presets whose name, module or columns contain [query] (case ignored) */
        fun filter(entries: List<Entry>, query: String): List<Entry> {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return entries
            return entries.filter { e ->
                e.preset.name.lowercase(Locale.ROOT).contains(q) || e.module.lowercase(Locale.ROOT).contains(q) ||
                    columns(e.preset).any { it.lowercase(Locale.ROOT).contains(q) }
            }
        }
    }
}
