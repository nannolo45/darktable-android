// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.LplIncoming
import app.dtandroid.darkroom.ui.LtSelection
import app.dtandroid.darkroom.ui.etaWords
import app.dtandroid.darkroom.ui.lplStripLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Brief P8h: the bridge add-on's setting and its migration, the activity strip's words, "select" in the bottom bar. */
class P8hLplAddonTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun bridgeSettingMigratesOlderInstallsAndIsKept() {
        val f = File(tmp.root, "settings/app.json")
        // an install from before P8h: no value stored; on only where a server is set up
        f.parentFile!!.mkdirs(); f.writeText("""{"interface":"darktable"}""")
        val old = AppSettings(f).values.value
        assertNull(old.lplBridge)
        assertTrue(old.lplBridgeOn(hasServer = true))
        assertFalse("a fresh install is off", old.lplBridgeOn(hasServer = false))
        assertTrue("the strip is on by default", old.lplProgressInLighttable)
        AppSettings(f).update { it.copy(lplBridge = false, lplProgressInLighttable = false) }
        val b = AppSettings(f).values.value
        assertEquals(false, b.lplBridge)
        assertFalse("switched off by the user: off even with a server", b.lplBridgeOn(hasServer = true))
        assertFalse(b.lplProgressInLighttable)
    }

    @Test fun stripLine() {
        val i = LplIncoming(done = 3, total = 12, fraction = 0.25f, running = true)
        assertEquals("↓ 3 of 12 from LPL · ↑ 1 edit sending", lplStripLine(i, 1))
        assertEquals("↑ 2 edits sending", lplStripLine(i.copy(running = false), 2))
        assertNull(lplStripLine(null, 0))
        assertEquals("↓ 3 of 12 photos", i.headline)
        assertEquals("IMG_0042.CR2 · 12.3 / 25.1 MB · about 2 min left",
            i.copy(file = "IMG_0042.CR2", bytesDone = 12_300_000, bytesTotal = 25_100_000, etaSeconds = 100).fileLine)
        assertEquals("about 40 s left", etaWords(40))
        assertEquals("about 1 min left", etaWords(60))
    }

    @Test fun selectFromTheBarKeepsTheSelection() {
        assertEquals(LtSelection(emptySet(), multi = true), LtSelection().enterMulti())
        val one = LtSelection(setOf("a#0"))
        val m = one.enterMulti()
        assertTrue(m.multiActive)
        assertEquals(setOf("a#0"), m.keys)
        assertEquals(setOf("a#0", "b#0") to false, m.tap("b#0").let { it.first.keys to it.second })
    }
}
