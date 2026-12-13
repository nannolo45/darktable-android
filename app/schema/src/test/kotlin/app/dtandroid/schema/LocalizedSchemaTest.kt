// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.schema

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P9m: darktable's own Italian (upstream's po/it.po, as a table) applied to the control schema. */
class LocalizedSchemaTest {
    @After fun back() = Dt10n.use("en")

    @Test fun englishIsUntouched() {
        Dt10n.use("en")
        val m = SchemaLoader.fromResources().modules.getValue("exposure")
        assertEquals("exposure", m.name)
        assertTrue(m.allControls().filterIsInstance<Control.Slider>().any { it.label == "exposure" })
    }

    @Test fun theTableIsDarktablesOwnItalian() {
        Dt10n.use("it")
        // brief LANG: only the msgids the app can show are kept (about 3000 keys; Italian translates about 2500)
        assertTrue("table has ${Dt10n.size} entries", Dt10n.size > 2000)
        // these three are entries of upstream's po/it.po
        assertEquals("Esposizione", Dt10n.tr("exposure"))
        assertEquals("Curva base", Dt10n.tr("base curve"))
        assertEquals("Manuale", Dt10n.tr("manual"))
        // what is not in the table stays as it is
        assertEquals("no such string in darktable", Dt10n.tr("no such string in darktable"))
        // multi-line msgids keep their line breaks
        assertTrue(Dt10n.parse("\ta\\nb\n", "# x 0\nc\\td\n")["a\nb"] == "c\td")
    }

    @Test fun theSchemaCarriesItalian() {
        Dt10n.use("en")
        val en = SchemaLoader.fromResources()
        Dt10n.use("it")
        val it = SchemaLoader.fromResources()
        assertEquals(en.modules.keys, it.modules.keys)
        assertEquals("Esposizione", it.modules.getValue("exposure").name)
        // same tree, same ids, same bindings: only text differs
        for ((op, m) in en.modules) {
            val l = it.modules.getValue(op)
            assertEquals(op, m.allControls().map { c -> c.id }.toList(), l.allControls().map { c -> c.id }.toList())
            assertEquals(op, m.controls.size, l.controls.size)
            assertEquals(op, m.editableCount, l.editableCount)
        }
        val labels = it.modules.getValue("exposure").allControls().mapNotNull { c -> c.label }.toList()
        assertTrue(labels.toString(), labels.any { l -> l != l.lowercase() }) // translated labels start with a capital
        val enLabels = en.modules.getValue("exposure").allControls().mapNotNull { c -> c.label }.toList()
        assertNotEquals(enLabels, labels)
        // some entries of the lists are translated too
        val entries = it.modules.getValue("exposure").allControls().filterIsInstance<Control.ComboBox>().flatMap { c -> c.entries.map { e -> e.label } }.toList()
        assertTrue(entries.toString(), "Manuale" in entries)
    }
}
