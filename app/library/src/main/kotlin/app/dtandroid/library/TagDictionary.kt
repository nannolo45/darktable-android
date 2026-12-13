// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.util.Locale

/**
 * Brief X4: a tag's properties in darktable's dictionary (`data.tags`: `flags`, `synonyms`; common/tags.h). [category]:
 * DT_TF_CATEGORY, the tag (or path) is not a keyword of exported photos; [private]: DT_TF_PRIVATE, exported only when the
 * export's "private tags" is on; [synonyms]: exported with the tag when "synonyms" is on (darktable keeps them as one
 * text, `a, b`).
 */
data class TagProps(val category: Boolean = false, val private: Boolean = false, val synonyms: List<String> = emptyList()) {
    val isDefault: Boolean get() = !category && !private && synonyms.isEmpty()

    /** darktable's `flags` column */
    val flags: Int get() = (if (category) FLAG_CATEGORY else 0) or (if (private) FLAG_PRIVATE else 0)

    /** darktable's `synonyms` column (common/tags.c dt_tag_add_synonym joins with ", ") */
    val synonymText: String get() = synonyms.joinToString(", ")

    companion object {
        const val FLAG_CATEGORY = 1
        const val FLAG_PRIVATE = 2

        fun of(flags: Int, synonyms: String?): TagProps =
            TagProps(flags and FLAG_CATEGORY != 0, flags and FLAG_PRIVATE != 0, splitSynonyms(synonyms))

        /** "a, b,c" -> [a, b, c] (blank entries left out) */
        fun splitSynonyms(text: String?): List<String> =
            text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}

/** Brief X4: one tag of the dictionary: its full path (`a|b|c`), the photos that carry it, its properties. */
data class DictTag(val path: String, val count: Int, val props: TagProps = TagProps(), val darktable: Boolean = false) {
    val leaf: String get() = path.substringAfterLast('|')
}

/**
 * Brief X4: a node of the dictionary's tree (desktop's "tree" view of the tagging module). [tag]: the tag of this path,
 * null when the path is only a step to deeper tags (desktop shows those in italics and offers "set as a tag"). [total]:
 * the photos that carry this tag or one below it (each photo once).
 */
data class TagNode(val name: String, val path: String, val tag: DictTag?, val children: List<TagNode>, val total: Int)

/**
 * Brief X4: desktop's tag dictionary (src/libs/tagging.c, src/common/tags.c) on the app's library: the tags the library's
 * photos carry, joined with the tags the dictionary keeps without photos (created, imported, left after a detach) and
 * their properties ([LibraryIndex.tagDictionary]). Pure functions: the lighttable and the tests use the same ones.
 */
object TagDictionary {
    /** darktable's own tags (`darktable|format|cr2`…): shown only on request, never attached, renamed or deleted by the user */
    fun isDarktable(path: String) = path == "darktable" || path.startsWith("darktable|")

    /**
     * Every tag of [images] and of [stored], with the photos that carry it and its properties; [darktableTags]: darktable's
     * own tags with their counts (shown with "show darktable tags").
     */
    fun build(images: List<LibraryImage>, stored: Map<String, TagProps>, darktableTags: Map<String, Int> = emptyMap()): List<DictTag> {
        val counts = HashMap<String, Int>()
        for (r in images) for (t in r.tags.distinct()) counts[t] = (counts[t] ?: 0) + 1
        val names = LinkedHashSet<String>().apply { addAll(stored.keys); addAll(counts.keys) }
        val user = names.filter { !isDarktable(it) }.map { DictTag(it, counts[it] ?: 0, stored[it] ?: TagProps()) }
        val dt = darktableTags.filterKeys { isDarktable(it) }.map { (k, n) -> DictTag(k, n, darktable = true) }
        return sortByName(user + dt)
    }

    /**
     * darktable's order by path (common/tags.c dt_sort_tag, sort_type 0): `|` counts below every character, so a tag's
     * sub-tags come right after it; names compared as UTF-8 bytes (g_strcmp0).
     */
    val pathOrder: Comparator<String> = Comparator { a, b -> compareBytes(sortForm(a), sortForm(b)) }

    private fun sortForm(s: String) = s.replace('|', '\u0001').toByteArray(Charsets.UTF_8)

    private fun compareBytes(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) {
            val d = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff)
            if (d != 0) return d
        }
        return a.size - b.size
    }

    fun sortByName(tags: List<DictTag>): List<DictTag> = tags.sortedWith(compareBy(pathOrder) { it.path })

    /** desktop's "sort by count": most photos first; equal counts by path */
    fun sortByCount(tags: List<DictTag>): List<DictTag> = tags.sortedWith(compareByDescending<DictTag> { it.count }.thenBy(pathOrder) { it.path })

    /**
     * Desktop's entry over the dictionary: every word of [query] (case ignored) is in the path or in a synonym. Blank: all.
     */
    fun filter(tags: List<DictTag>, query: String): List<DictTag> {
        val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return tags
        return tags.filter { t ->
            val hay = (t.path + "\n" + t.props.synonyms.joinToString("\n")).lowercase(Locale.ROOT)
            words.all { hay.contains(it) }
        }
    }

    /**
     * The tree of [tags] (desktop's tree view): every path step is a node; [byCount] orders siblings by their photos (most
     * first), else by name as [pathOrder].
     */
    fun tree(tags: List<DictTag>, byCount: Boolean = false): List<TagNode> {
        class Mut(val name: String, val path: String) {
            var tag: DictTag? = null
            val children = LinkedHashMap<String, Mut>()
        }
        val root = Mut("", "")
        for (t in tags) {
            var n = root
            for (part in t.path.split('|')) {
                val p = if (n.path.isEmpty()) part else n.path + "|" + part
                n = n.children.getOrPut(part) { Mut(part, p) }
            }
            n.tag = t
        }
        fun total(m: Mut): Int = (m.tag?.count ?: 0) + m.children.values.sumOf { total(it) }
        fun freeze(m: Mut): TagNode {
            val kids = m.children.values.map { freeze(it) }
            val sorted = if (byCount) kids.sortedWith(compareByDescending<TagNode> { it.total }.thenBy(pathOrder) { it.path })
                else kids.sortedWith(compareBy(pathOrder) { it.path })
            return TagNode(m.name, m.path, m.tag, sorted, total(m))
        }
        return freeze(root).children
    }

    /** the tag [path] and, with [withSub], every tag below it */
    fun covers(tag: String, path: String, withSub: Boolean) = tag == path || (withSub && tag.startsWith("$path|"))

    /** the photos that carry [path] (and, with [withSub], a tag below it) */
    fun photosWith(images: List<LibraryImage>, path: String, withSub: Boolean): List<LibraryImage> =
        images.filter { r -> r.tags.any { covers(it, path, withSub) } }

    /**
     * Desktop's "change path…" (src/libs/tagging.c `_apply_rename_path`): [old] and the tags below it move to [new]; the
     * photo's other tags stay. Duplicates that the rename makes are merged.
     */
    fun renamed(tags: List<String>, old: String, new: String): List<String> =
        tags.map { if (covers(it, old, withSub = true)) new + it.removePrefix(old) else it }.distinct()

    /** desktop's "delete tag" ([withSub] false) and "delete node" (the tag and every tag below it) */
    fun deleted(tags: List<String>, path: String, withSub: Boolean): List<String> = tags.filterNot { covers(it, path, withSub) }

    /** the dictionary's names after [renamed]: old name to new name, for every tag that moves */
    fun renames(names: kotlin.collections.Collection<String>, old: String, new: String): Map<String, String> =
        names.filter { covers(it, old, withSub = true) }.associateWith { new + it.removePrefix(old) }

    /**
     * A tag name as the user typed it, cleaned as desktop does (each step trimmed), or null with [problem] set when it
     * cannot be a tag: empty, an empty step (`a||b`), darktable's own.
     */
    fun clean(text: String): String? {
        val parts = text.trim().split('|').map { it.trim() }
        if (parts.any { it.isEmpty() }) return null
        val name = parts.joinToString("|")
        return if (isDarktable(name)) null else name
    }

    enum class Problem { EMPTY, DARKTABLE, EXISTS, SAME }

    /** Why [text] cannot become the new path of [old] among [names]; null when it can. */
    fun renameProblem(names: kotlin.collections.Collection<String>, old: String, text: String): Problem? {
        val parts = text.trim().split('|').map { it.trim() }
        if (parts.any { it.isEmpty() }) return Problem.EMPTY
        val new = parts.joinToString("|")
        if (isDarktable(new)) return Problem.DARKTABLE
        if (new == old) return Problem.SAME
        // desktop: "at least one new tag name already exists, aborting"; a path into itself (a -> a|b) moves nothing apart
        val moving = renames(names, old, new)
        val staying = names.toSet() - moving.keys
        if (moving.values.any { it in staying }) return Problem.EXISTS
        return null
    }

    /** Why [text] cannot be a new tag; null when it can (an existing tag is no problem: it is attached). */
    fun newProblem(text: String): Problem? {
        val parts = text.trim().split('|').map { it.trim() }
        if (parts.any { it.isEmpty() }) return Problem.EMPTY
        return if (isDarktable(parts.joinToString("|"))) Problem.DARKTABLE else null
    }
}

/**
 * Brief X4: desktop's tag files (common/tags.c dt_tag_import / dt_tag_export): Lightroom's keyword text format. One tag
 * step per line, one tab per level; `[name]` a category, `{name}` a synonym of the tag above it (one level deeper),
 * `~name` a step that is not a tag. Private is not part of the format.
 */
object TagFile {
    /**
     * dt_tag_import on [dictionary] (path to properties, in place, in order): the tags of [text] are added; a category line
     * sets the category flag (and clears private, as dt_tag_set_flags does); the synonyms of a tag replace its synonyms.
     * Returns the number of tags the file names (desktop's count: new and existing). Differences from desktop, on
     * purpose: blank lines are skipped (darktable makes a tag of an empty name there and goes on with tag id 1), and
     * darktable's own tags are not imported.
     */
    fun import(text: String, dictionary: LinkedHashMap<String, TagProps>): Int {
        val hierarchy = ArrayList<String>()
        var count = 0
        var current: String? = null
        var previousCategoryDepth = 0
        var previousCategory = false
        var previousSynonym = false
        for (raw in text.split('\n')) {
            var start = 0
            while (start < raw.length && raw[start] in "\t ,;") start++
            val depth = start
            var end = raw.length
            while (end > start && raw[end - 1] in "\n\r,;") end--
            var s = raw.substring(start, end)
            if (s.isEmpty()) continue
            var category = false
            var synonym = false
            var skip = false
            if (s.length >= 2 && s.first() == '[' && s.last() == ']') { category = true; s = s.substring(1, s.length - 1) }
            else if (s.length >= 2 && s.first() == '{' && s.last() == '}') { synonym = true; s = s.substring(1, s.length - 1) }
            if (s.startsWith("~")) { skip = true; s = s.substring(1) }
            if (synonym) {
                current?.let { t ->
                    val p = dictionary[t] ?: TagProps()
                    // the first synonym of a run clears the tag's synonyms (export, change, import again)
                    val base = if (!previousSynonym) emptyList() else p.synonyms
                    dictionary[t] = p.copy(synonyms = (base + s.trim()).filter { it.isNotEmpty() })
                }
            } else {
                while (hierarchy.size > depth) hierarchy.removeAt(hierarchy.size - 1)
                hierarchy += s
                if (!skip) {
                    val tag = hierarchy.joinToString("|")
                    val prev = current
                    if (previousCategory && depth > previousCategoryDepth + 1 && prev != null) {
                        // desktop reuses the category's tag for the deeper step (dt_tag_rename: not when the name is taken)
                        val target = if (tag !in dictionary && !TagDictionary.isDarktable(tag)) {
                            val p = dictionary.remove(prev) ?: TagProps()
                            dictionary[tag] = p
                            tag
                        } else prev
                        if (!category) dictionary[target] = (dictionary[target] ?: TagProps()).copy(category = false, private = false)
                        current = target
                    } else if (tag.split('|').any { it.isEmpty() } || TagDictionary.isDarktable(tag)) {
                        current = null
                    } else {
                        count++
                        val p = dictionary[tag] ?: TagProps()
                        dictionary[tag] = if (category) p.copy(category = true, private = false) else p
                        current = tag
                    }
                }
            }
            previousCategoryDepth = if (category) depth else 0
            previousCategory = category
            previousSynonym = synonym
        }
        return count
    }

    /**
     * dt_tag_export: [dictionary]'s tags (darktable's own left out) in path order, each step on its own line under the
     * steps it shares with the tag before; a tag's synonyms one level deeper in braces; a category in brackets.
     */
    fun export(dictionary: Map<String, TagProps>): String {
        val out = StringBuilder()
        var hierarchy: List<String> = emptyList()
        for (tag in dictionary.keys.filter { !TagDictionary.isDarktable(it) }.sortedWith(TagDictionary.pathOrder)) {
            val props = dictionary[tag] ?: TagProps()
            val tokens = tag.split('|')
            var common = 0
            while (common < hierarchy.size && common < tokens.size && hierarchy[common] == tokens[common]) common++
            hierarchy = tokens
            for (i in common until tokens.size) {
                repeat(i) { out.append('\t') }
                if (i == tokens.size - 1) {
                    out.append(if (props.category) "[${tokens[i]}]" else tokens[i]).append('\n')
                    for (syn in props.synonymText.split(',')) {
                        if (props.synonymText.isEmpty()) break
                        repeat(i + 1) { out.append('\t') }
                        out.append('{').append(syn.removePrefix(" ")).append("}\n")
                    }
                } else out.append(tokens[i]).append('\n')
            }
        }
        return out.toString()
    }
}
