// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onAllNodesWithText
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.schema.Dt10n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief LANG: the darkroom's module list in German and in French (the phone set to the language, no app translation of
 * its own): module names and module groups from darktable's own po/de.po and po/fr.po; the app's own words in English.
 */
abstract class LangModuleListBase(private val code: String) : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    @After fun english() { Dt10n.use("en"); AppText.clear() }

    protected fun moduleList(expectExposure: String) {
        // the shared test schema (TestSetup.schema, built once for every test of this JVM) is built in English first:
        // the other tests find controls by their English labels. The list's module and group names are translated
        // where they are shown, so this screen is in German / French all the same.
        check(TestSetup.schema.modules.isNotEmpty())
        Dt10n.use(code)
        assertEquals(code, Dt10n.language)
        assertEquals(expectExposure, Dt10n.module("exposure"))
        // darktable's opening group of its default layout, as the phone shows it first
        val c = show(group = null)
        val s = c.state.value
        fun shown(t: String) = compose.onAllNodesWithText(t).fetchSemanticsNodes().isNotEmpty()
        // the module names the list shows are darktable's translations, none left in English when a translation exists
        val names = s.modules.map { it.name }.distinct().filter { Dt10n.module(it) != it }
        val translated = names.filter { shown(Dt10n.module(it)) }
        val english = names.filter { shown(it) && !shown(Dt10n.module(it)) }
        assertTrue("$code: no translated module name on screen of $names", translated.isNotEmpty())
        assertTrue("$code: module names left in English: $english", english.isEmpty())
        // the group tabs carry darktable's names of the built-in groups (C_("modulegroup", ...))
        val groups = s.layout.groups.map { it.name }.filter { Dt10n.group(it) != it }
        assertTrue("$code: no translated group of ${s.layout.groups.map { it.name }}", groups.any { shown(Dt10n.group(it)) })
        capture("phone-$code-lang-module-list")
    }
}

@Config(sdk = [35], qualifiers = "de-w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LangModuleListGermanScreenshotTest : LangModuleListBase("de") {
    @Test fun moduleListInGerman() = moduleList("Belichtung")
}

@Config(sdk = [35], qualifiers = "fr-w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LangModuleListFrenchScreenshotTest : LangModuleListBase("fr") {
    @Test fun moduleListInFrench() = moduleList("Exposition")
}
