// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

/**
 * Briefs P9m, LANG: the schema with darktable's own translation applied ([Dt10n]): module names and aliases, control labels
 * and tooltips, combobox entries, button and aspect labels. Done after the override files, which find controls by
 * their English labels. Identifiers, parameter names, units and the app's own notes are not touched.
 */
fun UiSchema.localized(): UiSchema =
    if (Dt10n.language == "en") this else copy(modules = modules.mapValues { (op, m) -> ModuleText(op).module(m) })

/**
 * Brief LANG: the strings of module [op], each looked up with the gettext context desktop's source uses for it in that
 * module ([Dt10n.trModule]: "modulename" for a few names, "section" for section labels, ...).
 */
private class ModuleText(val op: String) {
    fun t(s: String): String = Dt10n.trModule(op, "*", s) ?: s
    @JvmName("tNullable") fun t(s: String?): String? = Dt10n.trModule(op, "*", s)
    fun section(s: String): String = Dt10n.trModule(op, "section", s) ?: s
    @JvmName("sectionNullable") fun section(s: String?): String? = Dt10n.trModule(op, "section", s)

    fun module(m: ModuleSchema): ModuleSchema = m.copy(
        name = Dt10n.trModule(op, "name", m.name) ?: m.name,
        // search matches what the user sees and darktable's English words (desktop matches the localized aliases)
        aliases = listOf(Dt10n.tr(m.aliases), m.aliases).filter { it.isNotEmpty() }.distinct().joinToString(","),
        controls = m.controls.map { control(it) },
        aspect = m.aspect?.let { a -> a.copy(entries = a.entries.map { it.copy(label = t(it.label)) }, flipLabel = t(a.flipLabel)) },
    )

    fun page(p: Control.Page): Control.Page = p.copy(label = t(p.label), tooltip = t(p.tooltip), children = p.children.map { control(it) })

    fun control(c: Control): Control = when (c) {
        is Control.Slider -> c.copy(label = t(c.label), tooltip = t(c.tooltip))
        is Control.ComboBox -> c.copy(label = t(c.label), tooltip = t(c.tooltip), entries = c.entries.map { it.copy(label = t(it.label)) })
        is Control.Toggle -> c.copy(label = t(c.label), tooltip = t(c.tooltip))
        is Control.Section -> c.copy(label = section(c.label), tooltip = t(c.tooltip))
        is Control.Collapsible -> c.copy(label = t(c.label), tooltip = t(c.tooltip), children = c.children.map { control(it) })
        is Control.Page -> page(c)
        is Control.Tabs -> c.copy(pages = c.pages.map { page(it) })
        is Control.Stack -> c.copy(pages = c.pages.map { page(it) })
        is Control.Group -> c.copy(children = c.children.map { control(it) })
        is Control.Label -> c.copy(label = t(c.label), tooltip = t(c.tooltip))
        is Control.Unsupported -> c.copy(label = t(c.label), tooltip = t(c.tooltip))
        is Control.ButtonRow -> c.copy(label = t(c.label), tooltip = t(c.tooltip), buttons = c.buttons.map { it.copy(label = t(it.label)) })
    }
}
