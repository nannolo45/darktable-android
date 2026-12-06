// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

/**
 * Brief P9m: the schema with darktable's own translation applied ([Dt10n]): module names and aliases, control labels
 * and tooltips, combobox entries, button and aspect labels. Done after the override files, which find controls by
 * their English labels. Identifiers, parameter names, units and the app's own notes are not touched.
 */
fun UiSchema.localized(): UiSchema =
    if (Dt10n.language == "en") this else copy(modules = modules.mapValues { (_, m) -> m.localized() })

private fun ModuleSchema.localized(): ModuleSchema {
    val translated = Dt10n.tr(name)
    return copy(
        name = translated,
        // search matches what the user sees and darktable's English words (desktop matches the localized aliases)
        aliases = listOf(Dt10n.tr(aliases), aliases).filter { it.isNotEmpty() }.distinct().joinToString(","),
        controls = controls.map { it.localized() },
        aspect = aspect?.let { a -> a.copy(entries = a.entries.map { it.copy(label = Dt10n.tr(it.label)) }, flipLabel = Dt10n.tr(a.flipLabel)) },
    )
}

private fun Control.Page.localizedPage(): Control.Page =
    copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip), children = children.map { it.localized() })

private fun Control.localized(): Control = when (this) {
    is Control.Slider -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip))
    is Control.ComboBox -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip), entries = entries.map { it.copy(label = Dt10n.tr(it.label)) })
    is Control.Toggle -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip))
    is Control.Section -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip))
    is Control.Collapsible -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip), children = children.map { it.localized() })
    is Control.Page -> localizedPage()
    is Control.Tabs -> copy(pages = pages.map { it.localizedPage() })
    is Control.Stack -> copy(pages = pages.map { it.localizedPage() })
    is Control.Group -> copy(children = children.map { it.localized() })
    is Control.Label -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip))
    is Control.Unsupported -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip))
    is Control.ButtonRow -> copy(label = Dt10n.tr(label), tooltip = Dt10n.tr(tooltip), buttons = buttons.map { it.copy(label = Dt10n.tr(it.label)) })
}
