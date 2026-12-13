// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Brief P11g (owner: "let me rearrange this in settings"): the buttons of the lighttable's selection bar ("1 selected":
 * clear, rating & tags, delete…, open, more). Any of the "more" sheet's actions can be put on the bar, in any order, up
 * to [MAX_SLOTS]; "more" always ends the bar and always lists everything.
 */
enum class SelectionAction(val key: String) {
    CLEAR("clear"), RATING_TAGS("rating_tags"), DELETE("delete"), OPEN("open"),
    SELECT_MORE("select_more"), SELECT_ALL("select_all"), SELECT_NONE("select_none"), INVERT("invert"),
    INFO("info"), ACTIONS("actions"), DUPLICATE("duplicate"), PASTE("paste"), EXPORT("export"),
    /** brief X2: actions on selection's rotation, copy / move of files, group, paste of copied metadata */
    ROTATE_CCW("rotate_ccw"), ROTATE_CW("rotate_cw"), COPY_FILES("copy_files"), MOVE_FILES("move_files"), GROUP("group"),
    PASTE_META("paste_metadata");

    companion object {
        fun fromKey(k: String?): SelectionAction? = entries.firstOrNull { it.key == k }
    }
}

/** The bar's buttons, left to right, "more" not counted. */
data class SelectionBar(val actions: List<SelectionAction> = DEFAULT) {
    fun move(a: SelectionAction, by: Int): SelectionBar {
        val i = actions.indexOf(a); val j = i + by
        if (i < 0 || j !in actions.indices) return this
        return copy(actions = actions.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun remove(a: SelectionAction) = copy(actions = actions - a)

    fun add(a: SelectionAction) = if (a in actions || actions.size >= MAX_SLOTS) this else copy(actions = actions + a)

    /** what can still be added (in the "more" sheet's order); empty when the bar is full */
    val addable: List<SelectionAction> get() = if (actions.size >= MAX_SLOTS) emptyList() else SelectionAction.entries - actions.toSet()

    fun stored(): List<String> = actions.map { it.key }

    companion object {
        /** the bar before P11g: clear, rating & tags, delete…, open */
        val DEFAULT = listOf(SelectionAction.CLEAR, SelectionAction.RATING_TAGS, SelectionAction.DELETE, SelectionAction.OPEN)

        /** buttons besides "more" (five in all fit a phone's width with their labels) */
        const val MAX_SLOTS = 4

        /** unknown keys and repeats are dropped; nothing stored: the default */
        fun fromStored(keys: List<String>?): SelectionBar =
            if (keys == null) SelectionBar() else SelectionBar(keys.mapNotNull { SelectionAction.fromKey(it) }.distinct().take(MAX_SLOTS))
    }
}
