// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

/**
 * Darktable's own text in the user's language (briefs P9m, LANG).
 *
 * The engine is built without NLS, so everything it gives the app (module names, control labels, combobox
 * entries, tooltips, the names of the presets and styles darktable ships) is English: the msgid of darktable's
 * translation. `tools/l10n/dt-l10n.py` compiles upstream's `po/<language>.po` (never typed by hand) into
 * `dtandroid/schema/l10n/`: `keys.txt` (one `msgctxt TAB msgid` per line, only the msgids the app can show) and one
 * `<code>.txt` per language (line i: the translation of key i, empty for none). [tr] looks a string up as desktop's
 * gettext does, with the context desktop's source gives ([tr] with `context`, [trModule] for the schema). A string the
 * table does not have is returned as it is, which is what darktable does too (what stays English in desktop darktable
 * stays English here). Only the chosen language is read, when it is chosen.
 */
object Dt10n {
    /** one of darktable's languages: [code] as in po/LINGUAS ("C" is English), [name] as desktop lists it, [tag] for Android */
    data class Language(val code: String, val name: String, val tag: String)

    private const val DIR = "dtandroid/schema/l10n"
    private const val EOT = '\u0004'

    /** desktop's list of languages (preferences › general › interface language), in desktop's order, English included */
    val languages: List<Language> by lazy {
        val text = resource(Dt10n::class.java.classLoader, "languages.tsv") ?: return@lazy listOf(Language("C", "English", "en"))
        text.lineSequence().mapNotNull { l -> l.split('\t').takeIf { it.size >= 3 }?.let { Language(it[0], it[1], it[2]) } }.toList()
    }

    /** the codes that have a table, and "en" (English needs none) */
    val LANGUAGES: List<String> get() = listOf("en") + languages.map { it.code }.filter { it != "C" }

    /**
     * The table for a locale of the phone ([language], [script], [country] as `java.util.Locale` gives them): as gettext
     * picks a catalogue for LANGUAGE=ll_CC (first `ll_CC`, then `ll`), with Android's own names mapped to darktable's
     * (Serbian in Latin script is sr@latin; Chinese in Simplified script zh_CN, Traditional zh_TW; Norwegian no is nb;
     * Hebrew iw is he). English, and any language darktable has no translation for, is "en".
     */
    fun resolve(language: String?, script: String?, country: String?): String {
        val have = LANGUAGES.toSet()
        val lang = when (val l = language?.lowercase().orEmpty()) { "iw" -> "he"; "no" -> "nb"; else -> l }
        if (lang.isEmpty() || lang == "en") return "en"
        val cc = country?.uppercase().orEmpty()
        val tries = buildList {
            if (lang == "sr" && script.equals("Latn", ignoreCase = true)) add("sr@latin")
            if (lang == "zh") when {
                script.equals("Hans", ignoreCase = true) -> add("zh_CN")
                script.equals("Hant", ignoreCase = true) -> add("zh_TW")
            }
            if (cc.isNotEmpty()) add("${lang}_$cc")
            add(lang)
            // darktable names Korean ko_KR only: a phone in Korean without a region still gets it
            have.filter { it.startsWith("${lang}_") }.singleOrNull()?.let { add(it) }
        }
        return tries.firstOrNull { it in have } ?: "en"
    }

    @Volatile private var table: Map<String, String> = emptyMap()
    @Volatile private var contexts: Map<String, String> = emptyMap()

    /** the language in use now, a code of [LANGUAGES] */
    @Volatile var language: String = "en"
        private set

    /** Use [code] (a code of [LANGUAGES]; "C", unknown codes and failures are English). Cheap when the language does not change. */
    @Synchronized
    fun use(code: String, loader: ClassLoader = Dt10n::class.java.classLoader) {
        val c = if (code in LANGUAGES) code else "en"
        if (c == language && (c == "en" || table.isNotEmpty())) return
        table = if (c == "en") emptyMap() else load(loader, c)
        if (contexts.isEmpty() && c != "en") contexts = loadContexts(loader)
        language = if (table.isEmpty()) "en" else c
    }

    /** the number of translated keys of the table in use */
    val size: Int get() = table.size

    /** darktable's translation of [s] (gettext's `_()`), or [s]. */
    fun tr(s: String): String = if (table.isEmpty()) s else table[s] ?: s

    /** darktable's translation of [s] in [context] (gettext's `C_(context, s)`); a context the table lacks falls back to none. */
    fun tr(s: String, context: String?): String =
        if (table.isEmpty()) s else if (context.isNullOrEmpty()) tr(s) else table["$context$EOT$s"] ?: table[s] ?: s

    /** a module's name: desktop's name() functions give some with the context "modulename" (sharpen, white balance) */
    fun module(name: String): String = tr(name, "modulename")

    /** a module group's name of darktable's built-in layouts (C_("modulegroup", ...) in libs/modulegroups.c) */
    fun group(name: String): String = tr(name, "modulegroup")

    /** a blend mode's name (NC_("blendmode", ...) in develop/blend_gui.c) */
    fun blendMode(name: String): String = tr(name, "blendmode")

    @JvmName("trNullable")
    fun tr(s: String?): String? = if (s == null) null else tr(s)

    /**
     * A string of module [op]'s control schema: the schema lost darktable's contexts, `contexts.tsv` gives back the one
     * desktop's source uses there. [role] "name" (the module's name), "section" (a section label) or "*" (anything else).
     */
    fun trModule(op: String, role: String, s: String?): String? {
        if (s == null || table.isEmpty()) return s
        val ctx = contexts["$op\t$role\t$s"] ?: (if (role != "*") contexts["$op\t*\t$s"] else null)
        return tr(s, ctx)
    }

    /** The table of [code]: {key: translation}, key `msgid` or `msgctxt EOT msgid`; empty when the files do not agree. */
    fun load(loader: ClassLoader, code: String): Map<String, String> {
        val keys = resource(loader, "keys.txt") ?: return emptyMap()
        val text = resource(loader, "$code.txt") ?: return emptyMap()
        return parse(keys, text)
    }

    /** keys.txt and a language's file as the tool writes them (see `tools/l10n/dt-l10n.py`). */
    fun parse(keys: String, text: String): Map<String, String> {
        val k = keys.split('\n').let { if (it.lastOrNull().isNullOrEmpty()) it.dropLast(1) else it }
        val lines = text.split('\n')
        // the first line names the keys' hash; a file made for other keys is not used rather than shown wrong
        if (lines.size < k.size + 1 || !lines[0].startsWith("# ")) return emptyMap()
        val m = HashMap<String, String>(k.size * 2)
        val plain = HashSet<String>(k.size * 2)
        for (line in k) if (line.startsWith('\t')) plain.add(unescape(line.substring(1)))
        // a msgid darktable has only with contexts is also answered without one (the schema has none): with the
        // first of its contexts in keys.txt's (sorted) order that is not "preferences"
        val fallback = HashMap<String, String>()
        for ((i, line) in k.withIndex()) {
            val tab = line.indexOf('\t')
            if (tab < 0) continue
            val ctx = unescape(line.substring(0, tab))
            val id = unescape(line.substring(tab + 1))
            val t = lines[i + 1]
            if (ctx.isEmpty()) { if (t.isNotEmpty()) m[id] = unescape(t); continue }
            if (t.isNotEmpty()) m["$ctx$EOT$id"] = unescape(t)
            if (id !in plain) {
                val prev = fallback[id]
                if (prev == null || (prev == "preferences" && ctx != "preferences")) {
                    fallback[id] = ctx
                    if (t.isNotEmpty()) m[id] = unescape(t) else m.remove(id)
                }
            }
        }
        return m
    }

    private fun loadContexts(loader: ClassLoader): Map<String, String> {
        val text = resource(loader, "contexts.tsv") ?: return emptyMap()
        val m = HashMap<String, String>()
        for (l in text.lineSequence()) {
            val p = l.split('\t')
            if (p.size == 4) m["${p[0]}\t${p[1]}\t${unescape(p[2])}"] = unescape(p[3])
        }
        return m
    }

    private fun resource(loader: ClassLoader, name: String): String? =
        loader.getResourceAsStream("$DIR/$name")?.use { it.readBytes().decodeToString() }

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
                    'r' -> b.append('\r')
                    else -> b.append(n)
                }
                i += 2
            } else { b.append(c); i++ }
        }
        return b.toString()
    }
}
