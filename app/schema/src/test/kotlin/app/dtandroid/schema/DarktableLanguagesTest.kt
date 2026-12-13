// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Brief LANG: darktable's 37 translations (schema/l10n, made by tools/l10n/dt-l10n.py from upstream's po/<language>.po files), looked up
 * by msgid and msgctxt as desktop's gettext does.
 */
class DarktableLanguagesTest {
    @After fun back() = Dt10n.use("en")

    @Test fun desktopsListOfLanguages() {
        val l = Dt10n.languages
        assertEquals(38, l.size) // English and po/LINGUAS
        assertEquals(l.map { it.name.lowercase() }, l.map { it.name.lowercase() }.sortedWith(compareBy { it })) // desktop sorts by name
        assertEquals("English", l.first { it.code == "C" }.name)
        assertEquals("Deutsch (de)", l.first { it.code == "de" }.name)
        assertEquals("Français (fr)", l.first { it.code == "fr" }.name)
        assertEquals("sr-Latn", l.first { it.code == "sr@latin" }.tag)
        assertEquals("pt-BR", l.first { it.code == "pt_BR" }.tag)
        assertEquals(38, Dt10n.LANGUAGES.size)
    }

    @Test fun everyLanguageLoads() {
        for (code in Dt10n.LANGUAGES.filter { it != "en" }) {
            Dt10n.use(code)
            assertEquals(code, code, Dt10n.language)
            assertTrue("$code: ${Dt10n.size}", Dt10n.size > 50)
        }
    }

    @Test fun germanAndFrenchByMsgid() {
        Dt10n.use("de")
        assertEquals("Belichtung", Dt10n.tr("exposure"))
        assertEquals("Basiskurve", Dt10n.tr("base curve"))
        assertEquals("not darktable's", Dt10n.tr("not darktable's"))
        Dt10n.use("fr")
        assertEquals("Exposition", Dt10n.tr("exposure"))
        assertEquals("Courbe de base", Dt10n.tr("base curve"))
    }

    @Test fun contextsAsDesktop() {
        Dt10n.use("de")
        // C_("modulename", "sharpen") is the module's name, _("sharpen") a preset of atrous: two translations
        assertEquals("Schärfen", Dt10n.module("sharpen"))
        assertEquals("schärfen", Dt10n.tr("sharpen"))
        assertEquals("Schärfen", Dt10n.trModule("sharpen", "name", "sharpen"))
        // a context darktable does not have falls back to the plain msgid
        assertEquals("Belichtung", Dt10n.tr("exposure", "no such context"))
        assertEquals("Multiplikation", Dt10n.blendMode("multiply"))
        assertEquals("Basisbearbeitung", Dt10n.group("base"))
    }

    @Test fun theSchemaUsesTheModulesContext() {
        Dt10n.use("de")
        val s = SchemaLoader.fromResources()
        assertEquals("Schärfen", s.modules.getValue("sharpen").name)
        assertEquals("Belichtung", s.modules.getValue("exposure").name)
    }

    @Test fun parseFollowsTheKeysAndFallsBackForContextOnlyMsgids() {
        val keys = "\tplain\nblendmode\tonly ctx\npreferences\tpref only\nsection\tboth\n\tboth\n"
        val text = "# xx 0\nP\nO\nX\nS\nB\n"
        val m = Dt10n.parse(keys, text)
        assertEquals("P", m["plain"])
        assertEquals("O", m["only ctx"])        // only with a context: answered without one too
        assertEquals("X", m["pref only"])
        assertEquals("B", m["both"])            // the plain entry wins without a context
        assertEquals("S", m["section\u0004both"])
        // a file that does not belong to these keys is not used
        assertTrue(Dt10n.parse(keys, "P\nO\n").isEmpty())
    }

    @Test fun phoneLocales() {
        assertEquals("de", Dt10n.resolve("de", "", "AT"))
        assertEquals("pt_BR", Dt10n.resolve("pt", "", "BR"))
        assertEquals("pt_PT", Dt10n.resolve("pt", "", "PT"))
        assertEquals("sr@latin", Dt10n.resolve("sr", "Latn", "RS"))
        assertEquals("sr", Dt10n.resolve("sr", "", "RS"))
        assertEquals("zh_CN", Dt10n.resolve("zh", "Hans", ""))
        assertEquals("zh_TW", Dt10n.resolve("zh", "Hant", "HK"))
        assertEquals("ko_KR", Dt10n.resolve("ko", "", ""))
        assertEquals("he", Dt10n.resolve("iw", "", "IL"))
        assertEquals("nb", Dt10n.resolve("no", "", ""))
        assertEquals("en", Dt10n.resolve("en", "", "GB"))
        assertEquals("en", Dt10n.resolve("xx", "", ""))
    }
}
