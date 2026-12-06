// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

/**
 * Darktable's own text in the user's language (brief P9m).
 *
 * The engine is built without NLS, so everything it gives the app (module names, control labels, combobox
 * entries, tooltips, the names of the presets and styles darktable ships) is English: the msgid of darktable's
 * translation. The table of a language (`dtandroid/schema/l10n/<language>.tsv`, made from upstream's `po/<language>.po` by
 * `tools/l10n/po-to-table.py`, never typed by hand) maps a msgid to darktable's own translation, and [tr] looks a
 * string up. A string the table does not have is returned as it is, which is what darktable does too (what stays
 * English in Italian desktop darktable stays English here).
 */
object Dt10n {
    /** the languages that have a table; English needs none */
    val LANGUAGES = listOf("en", "it")

    @Volatile private var table: Map<String, String> = emptyMap()

    /** the language in use now, a code of [LANGUAGES] */
    @Volatile var language: String = "en"
        private set

    /** Use [code] ("en", "it"; anything else is English). Cheap when the language does not change. */
    @Synchronized
    fun use(code: String, loader: ClassLoader = Dt10n::class.java.classLoader) {
        val c = if (code in LANGUAGES) code else "en"
        if (c == language && (c == "en" || table.isNotEmpty())) return
        table = if (c == "en") emptyMap() else load(loader, c)
        language = c
    }

    /** the number of entries of the table in use */
    val size: Int get() = table.size

    /** darktable's translation of [s], or [s]. */
    fun tr(s: String): String = if (table.isEmpty()) s else table[s] ?: s

    @JvmName("trNullable")
    fun tr(s: String?): String? = if (s == null) null else tr(s)

    /** The table of [code] as the tool writes it. */
    fun load(loader: ClassLoader, code: String): Map<String, String> {
        val text = loader.getResourceAsStream("dtandroid/schema/l10n/$code.tsv")?.use { it.readBytes().decodeToString() } ?: return emptyMap()
        return parse(text)
    }

    /** `msgid TAB msgstr` per line, backslash, newline and tab escaped as \\ \n \t. */
    fun parse(text: String): Map<String, String> {
        val m = HashMap<String, String>(text.length / 60)
        for (line in text.lineSequence()) {
            val i = line.indexOf('\t')
            if (i <= 0) continue
            m[unescape(line.substring(0, i))] = unescape(line.substring(i + 1))
        }
        return m
    }

    private fun unescape(s: String): String {
        if (s.indexOf('\\') < 0) return s
        val b = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> b.append('\n')
                    't' -> b.append('\t')
                    else -> b.append(n)
                }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }
}
