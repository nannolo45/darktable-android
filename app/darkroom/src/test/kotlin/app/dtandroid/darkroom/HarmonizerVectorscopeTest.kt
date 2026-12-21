// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.engine.api.paramAt
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 5.8 parity: colour harmonizer's "import" (set from vectorscope) and the two-way sync's push to the vectorscope. */
class HarmonizerVectorscopeTest {
    @get:Rule val tmp = TemporaryFolder()

    private suspend fun waitFor(what: String, cond: () -> Boolean) =
        try { withTimeout(10_000) { while (!runCatching(cond).getOrDefault(false)) delay(5) } } catch (e: Exception) { throw AssertionError("timed out: $what") }

    @Test fun importTakesTheScopesGuideAndPushShowsTheModules() = runBlocking<Unit> {
        val (c, _) = TestSetup.controller(tmp.root, thumbnails = false)
        val key = InstanceKey("colorharmonizer", 0)
        val node = c.schema.modules.getValue("colorharmonizer").actionButtons.entries.single { it.value.choices.first().action == HARMONIZER_FROM_SCOPE }.key
        assertEquals(24, node)
        c.setEnabled(key, true)
        waitFor("on") { c.state.value.modules.first { it.key == key }.enabled }
        // the vectorscope shows a triad turned by 90 degrees: import takes it, one history item, and shows the RYB vectorscope
        c.updateViewAids { it.copy(harmony = Harmony.TRIAD, harmonyRotation = 90) }
        val n0 = c.state.value.history.items.size
        c.pressActionButton(key, node)
        waitFor("one item") { c.state.value.history.items.size == n0 + 1 }
        val m = c.state.value.modules.first { it.key == key }
        assertEquals("DT_COLORHARMONIZER_TRIAD", (m.params.paramAt("rule") as JsonPrimitive).content)
        assertEquals(0.25, (m.params.paramAt("anchor_hue") as JsonPrimitive).doubleOrNull!!, 1e-9)
        val p = c.viewAids.prefs.value
        assertTrue(p.scopeOn); assertEquals(ScopeMode.VECTORSCOPE, p.scopeMode); assertEquals(VectorType.RYB, p.vectorType)
        // the other way: the scope shows something else, the push puts the module's guide back
        c.updateViewAids { it.copy(harmony = Harmony.SQUARE, harmonyRotation = 10) }
        c.pushHarmonizerToScope(key)
        assertEquals(Harmony.TRIAD, c.viewAids.prefs.value.harmony)
        assertEquals(90, c.viewAids.prefs.value.harmonyRotation)
        // the sync setting is kept with the view aids
        assertNotNull(ViewAidsPrefs.fromJson(c.viewAids.prefs.value.copy(harmonizerSync = true).toJson()).takeIf { it.harmonizerSync })
    }
}
