// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import android.content.res.Resources

/**
 * Brief P9m: the app's own text for code that is not a composable (messages the app builds, notes, job lines).
 * Composables use `stringResource` / `pluralStringResource`, which follow the activity's language by themselves; this
 * object holds the [Resources] of the language in use, set by the activity at start ([use]) and again when the
 * language changes. One way for all non-composable code in every module that has Android resources; modules without
 * them (pure Kotlin) hand their text to the app as words that the app turns into text.
 */
object AppText {
    @Volatile private var resources: Resources? = null

    fun use(r: Resources) { if (resources !== r) byName.clear(); resources = r }

    /** Tests: forget the resources (back to the English fallbacks of [or]). */
    fun clear() { resources = null }

    val ready: Boolean get() = resources != null

    fun get(id: Int, vararg args: Any?): String {
        val r = resources ?: return "?"
        return if (args.isEmpty()) r.getString(id) else r.getString(id, *args)
    }

    /**
     * Text for functions that are not composables and have unit tests without Android: the resource when the app (or a
     * Robolectric screen) has given [use] its resources, else [english] (formatted with [args] as `%1$s`).
     */
    fun or(id: Int, english: String, vararg args: Any?): String {
        if (resources != null) return get(id, *args)
        return if (args.isEmpty()) english else String.format(english, *args)
    }

    /** The plural of [id] for [n] ([n] is the first format argument), else English: [one] for 1, [other] for the rest. */
    fun pluralOr(id: Int, n: Int, one: String, other: String): String {
        if (resources != null) return plural(id, n)
        return String.format(if (n == 1) one else other, n)
    }

    private val byName = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The resource name of a plain English label: `t_` and the label with every run of other characters as `_` (cut at 60). */
    fun key(english: String): String = "t_" + english.replace("…", "_dots_").replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(60)

    /**
     * Brief P9m: a fixed English label (an enum's label, a word a pure Kotlin module returns) in the language in use. The
     * resource is found by [key]; no resources or no such key gives [english] unchanged, so English tests and code that
     * runs before the app starts see the same text as before.
     */
    fun t(english: String): String {
        val r = resources ?: return english
        val k = key(english)
        val id = byName.getOrPut(k) { r.getIdentifier(k, "string", r.getResourcePackageName(R.string.skin_modern)) }
        return if (id == 0) english else r.getString(id)
    }

    /** "1 photo" / "3 photos": the plural of [id] for [n], [n] first among the format arguments. */
    fun plural(id: Int, n: Int, vararg args: Any?): String {
        val r = resources ?: return n.toString()
        return r.getQuantityString(id, n, n, *args)
    }
}

/**
 * Brief P9m: hands the language of the composition to [AppText] (screens call it once at their top, so the text that
 * click handlers build is in the language the screen is shown in; the activity does the same at start).
 */
@androidx.compose.runtime.Composable
fun ProvideAppText() {
    val r = androidx.compose.ui.platform.LocalContext.current.resources
    AppText.use(r) // an assignment of the same object: harmless to repeat, and in place before the text below is built
}
