// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import app.dtandroid.darkroom.AppLanguage
import app.dtandroid.schema.Dt10n
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.util.Locale

/**
 * Briefs P9m, LANG: which language the app is in. Default: the phone's (Android picks the resources of its language; a
 * language the app has no text of its own for gets English, Italian has its own). Settings › look › language chooses
 * one of desktop darktable's languages for the app:
 *  - Android 13 and later: Android's per-app language ([LocaleManager]; `locales_config.xml` makes Android's own
 *    "app languages" page list the same languages, and a choice made there is the choice here);
 *  - Android 10 to 12: the activity's context is given the chosen locale ([wrap]), the choice kept in settings/app.json.
 * The setting is also written to settings/app.json on every version (the stored key `language`), which the older
 * Android versions read before anything is shown ([readStored]), and which tells apart the darktable languages that
 * share an Android tag (English and English "truecase").
 * Darktable's own text ([Dt10n]) follows the chosen language, or the phone's when none is chosen ([darktableCode]).
 */
object AppLanguages {
    /** The language chosen now: from Android's per-app language on 13 and later, from the stored setting before. */
    fun chosen(context: Context): AppLanguage {
        val stored = readStored(context)
        if (Build.VERSION.SDK_INT >= 33) {
            val locale = context.getSystemService(LocaleManager::class.java)?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)
                ?: return AppLanguage.SYSTEM
            // the stored choice when it is the language Android has (a choice made on Android's page wins otherwise)
            val storedTag = stored.code
            if (storedTag != null && Locale.forLanguageTag(storedTag).toLanguageTag() == locale.toLanguageTag()) return stored
            val dt = Dt10n.resolve(locale.language, locale.script, locale.country)
            return AppLanguage.fromKey(dt).takeIf { it != AppLanguage.SYSTEM } ?: AppLanguage.ENGLISH
        }
        return stored
    }

    /** The language the stored setting says (older Android; also what 13 and later keeps in step). */
    fun readStored(context: Context): AppLanguage {
        val f = File(context.filesDir, "settings/app.json")
        val o = runCatching { Json.parseToJsonElement(f.readText()) as JsonObject }.getOrNull() ?: return AppLanguage.SYSTEM
        return AppLanguage.fromKey((o["language"] as? JsonPrimitive)?.contentOrNull)
    }

    /** Tell Android (13 and later) the app's language; on older versions the activity starts again and [wrap] does it. */
    fun apply(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT < 33) return
        val lm = context.getSystemService(LocaleManager::class.java) ?: return
        lm.applicationLocales = if (language.code == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language.code)
    }

    /** Android 10 to 12: [base] with the chosen locale (a no-op on 13 and later, and for "phone's language"). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val code = readStored(base).code ?: return base
        val locale = Locale.forLanguageTag(code)
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    /** darktable's language: the chosen one, or the phone's for "phone's language" */
    fun darktableCode(context: Context): String = chosen(context).let { if (it == AppLanguage.SYSTEM) systemCode() else it.dt }

    /** the phone's own language (not the app's), for "phone's language" */
    private fun systemCode(): String = android.content.res.Resources.getSystem().configuration.locales[0].let { Dt10n.resolve(it.language, it.script, it.country) }

    /**
     * Darktable's own text in the app's language (briefs P9m, LANG); the schema is rebuilt when it changes. Called at start
     * and when the language is chosen.
     */
    fun useFor(context: Context) {
        val code = darktableCode(context)
        if (code != Dt10n.language) AppHost.useLanguage(code)
    }
}
