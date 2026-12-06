// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.sidecars

/**
 * Brief P9m: the hook through which the pure Kotlin modules (library, lpl, sidecars) hand the words they show the user
 * to the app for translation. The modules keep their English text (their tests read it); the app installs [translate]
 * at start (English text in, text in the language in use out; unknown text comes back unchanged). Nothing written to
 * disk, no key and no log line goes through it.
 */
object UiWords {
    @Volatile var translate: (String) -> String = { it }

    /** A fixed English word or sentence in the language in use. */
    fun t(english: String): String = translate(english)

    /** A sentence with `%d` / `%s` places: the translation of [format], filled in with [args]. */
    fun tf(format: String, vararg args: Any?): String = String.format(translate(format), *args)
}
