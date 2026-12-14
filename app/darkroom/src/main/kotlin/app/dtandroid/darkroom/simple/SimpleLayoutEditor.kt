// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.simple

import app.dtandroid.darkroom.L1Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * "manage simplified layouts" (owner, 13 Dec 2026), as "manage module layouts" ([app.dtandroid.darkroom.LayoutEditor])
 * does it: choose a layout; new, duplicate, rename, remove, import, export; reorder, add, rename and remove groups,
 * change their icons; add, remove and reorder the sliders of a group. The built-in layout can only be duplicated.
 * Layouts are kept with the l1 choices ([L1Store]); edits are kept when another layout is chosen and when the editor
 * closes, as the module layout editor does.
 */
class SimpleLayoutEditor(private val store: L1Store) {
    sealed interface Dialog {
        data object ChooseLayout : Dialog
        data class LayoutName(val action: NameAction, val initial: String) : Dialog
        data object ConfirmDelete : Dialog
        data class GroupName(val index: Int) : Dialog
        data class GroupIcon(val index: Int) : Dialog
        data class AddSlider(val index: Int) : Dialog
    }

    enum class NameAction { NEW, DUPLICATE, RENAME }

    data class State(
        val layouts: List<SimpleLayout> = emptyList(),
        val name: String = "",
        val layout: SimpleLayout = SimpleLayouts.builtin,
        val original: SimpleLayout = SimpleLayouts.builtin,
        val readOnly: Boolean = true,
        val dialog: Dialog? = null,
        val message: String? = null,
    ) {
        val changed get() = layout != original
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Every layout: the built-in one first, then the user's by name. */
    fun layouts(): List<SimpleLayout> = listOf(SimpleLayouts.builtin) + store.prefs.value.simpleLayouts.sortedBy { it.name.lowercase() }

    /** The layout simplified mode shows (the built-in one when the chosen one is gone). */
    fun current(): SimpleLayout = layouts().firstOrNull { it.name == store.prefs.value.simpleLayout } ?: SimpleLayouts.builtin

    /** Show [name] in simplified mode. */
    fun setCurrent(name: String) = store.update { it.copy(simpleLayout = name) }

    fun open() {
        _state.value = State()
        load(current().name)
    }

    /** Keep the edits of the layout being edited. */
    fun save() {
        val s = _state.value
        if (s.readOnly || !s.changed || s.name.isEmpty()) return
        writeUser(s.layout)
        _state.update { it.copy(original = it.layout) }
    }

    fun select(name: String) {
        save()
        load(name)
    }

    private fun load(name: String?) {
        val all = layouts()
        val l = all.firstOrNull { it.name == name } ?: all.first()
        _state.update { it.copy(layouts = all, name = l.name, layout = l, original = l, readOnly = l.name == SimpleLayouts.BUILTIN_NAME, dialog = null) }
    }

    private fun writeUser(l: SimpleLayout) = store.update { p -> p.copy(simpleLayouts = p.simpleLayouts.filter { it.name != l.name } + l) }

    fun ask(d: Dialog?) = _state.update { it.copy(dialog = d, message = null) }
    fun message(text: String?) = _state.update { it.copy(message = text) }

    fun defaultName(action: NameAction) = when (action) {
        NameAction.NEW -> "new"
        NameAction.DUPLICATE -> "${_state.value.name}_1"
        NameAction.RENAME -> _state.value.name
    }

    fun nameProblem(name: String): String? = when {
        name.isBlank() -> "enter a name"
        layouts().any { it.name == name } -> "a preset with this name already exists!"
        '\n' in name -> "a name is one line"
        else -> null
    }

    /** new (the built-in arrangement under a new name), duplicate, rename. Returns an error text or null when done. */
    fun applyName(action: NameAction, name: String): String? {
        val n = name.trim()
        nameProblem(n)?.let { return it }
        when (action) {
            NameAction.NEW -> { save(); writeUser(SimpleLayouts.builtin.copy(name = n)) }
            NameAction.DUPLICATE -> { writeUser(_state.value.layout.copy(name = n)); save() }
            NameAction.RENAME -> {
                val old = _state.value.name
                if (_state.value.readOnly) return "the built-in layout cannot be renamed"
                val l = _state.value.layout.copy(name = n)
                store.update { p ->
                    p.copy(simpleLayouts = p.simpleLayouts.filter { it.name != old } + l,
                        simpleLayout = if (p.simpleLayout == old) n else p.simpleLayout)
                }
            }
        }
        load(n)
        return null
    }

    /** "remove": user layouts only; simplified mode falls back to the built-in layout when it showed this one. */
    fun delete() {
        val s = _state.value
        if (s.readOnly) return
        store.update { p ->
            p.copy(simpleLayouts = p.simpleLayouts.filter { it.name != s.name },
                simpleLayout = if (p.simpleLayout == s.name) SimpleLayouts.BUILTIN_NAME else p.simpleLayout)
        }
        _state.update { it.copy(original = it.layout) }
        load(null)
    }

    fun reset() = _state.update { it.copy(layout = it.original) }

    // ------------------------------------------------------------------ groups and sliders

    private fun edit(f: (SimpleLayout) -> SimpleLayout?) = _state.update { s ->
        if (s.readOnly) s else f(s.layout)?.let { s.copy(layout = it) } ?: s
    }

    private fun editGroup(i: Int, f: (SimpleLayoutGroup) -> SimpleLayoutGroup) =
        edit { l -> l.copy(groups = l.groups.mapIndexed { j, g -> if (j == i) f(g) else g }) }

    fun addGroup() = edit { it.copy(groups = it.groups + SimpleLayoutGroup("new", "groupBasic", emptyList())) }

    /** The last group stays: simplified mode always shows one. */
    fun removeGroup(i: Int) = edit { l -> if (l.groups.size <= 1) null else l.copy(groups = l.groups.filterIndexed { j, _ -> j != i }) }

    fun moveGroup(i: Int, up: Boolean) = edit { l ->
        val j = if (up) i - 1 else i + 1
        if (i !in l.groups.indices || j !in l.groups.indices) null
        else l.copy(groups = l.groups.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t })
    }

    fun groupNameProblem(name: String): String? = when {
        name.isBlank() -> "enter a name"
        '\n' in name -> "a name is one line"
        else -> null
    }

    fun renameGroup(i: Int, name: String): String? {
        groupNameProblem(name)?.let { return it }
        editGroup(i) { it.copy(name = name.trim()) }
        return null
    }

    fun setGroupIcon(i: Int, icon: String) = editGroup(i) { it.copy(icon = icon) }

    fun addSlider(i: Int, key: String) = editGroup(i) { g -> if (key in g.sliders) g else g.copy(sliders = g.sliders + key) }

    fun removeSlider(i: Int, key: String) = editGroup(i) { g -> g.copy(sliders = g.sliders - key) }

    fun moveSlider(i: Int, key: String, up: Boolean) = editGroup(i) { g ->
        val a = g.sliders.indexOf(key)
        val b = if (up) a - 1 else a + 1
        if (a < 0 || b !in g.sliders.indices) g else g.copy(sliders = g.sliders.toMutableList().also { val t = it[a]; it[a] = it[b]; it[b] = t })
    }

    /** The sliders [i] can take: every slider not in it, in the built-in order. */
    fun sliderCandidates(i: Int): List<SimpleSlider> {
        val have = _state.value.layout.groups.getOrNull(i)?.sliders?.toSet() ?: emptySet()
        return SimpleSliders.all.filter { it.key !in have }
    }

    // ------------------------------------------------------------------ files

    fun export(): Pair<String, ByteArray> {
        save()
        val l = _state.value.layout
        return SimpleLayouts.fileName(l.name) to SimpleLayouts.writeFile(l)
    }

    /**
     * Import simplified layout files. A layout replaces a user layout of the same name; one named like the built-in
     * layout is refused. The last one imported is then edited. Returns one line per file.
     */
    fun import(files: List<Pair<String, ByteArray>>): List<String> {
        save()
        val out = ArrayList<String>()
        var last: String? = null
        for ((fileName, bytes) in files) {
            try {
                val l = SimpleLayouts.readFile(bytes)
                if (l.name == SimpleLayouts.BUILTIN_NAME) {
                    out += "$fileName: \"${l.name}\" is the name of the built-in layout"
                    continue
                }
                writeUser(l)
                out += "$fileName: imported \"${l.name}\""
                last = l.name
            } catch (e: SimpleLayouts.FileException) {
                out += "$fileName: ${e.message}"
            }
        }
        load(last ?: _state.value.name)
        message(out.joinToString("\n"))
        return out
    }
}
