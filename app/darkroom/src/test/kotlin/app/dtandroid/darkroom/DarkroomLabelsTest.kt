// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.instanceLabel
import app.dtandroid.darkroom.ui.pickerLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Owner, 10 Dec 2026: a module's label shows a built-in preset's name as desktop does (no "_builtin_"), and the picked
 * colour values under the photo are a setting, off by default.
 */
class DarkroomLabelsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun instanceLabelsAsDesktop() {
        assertEquals("", instanceLabel(""))
        assertEquals("", instanceLabel("0"))
        assertEquals("scene-referred default", instanceLabel("_builtin_scene-referred default"))
        assertEquals("1", instanceLabel("1"))
        assertEquals("my label", instanceLabel("my label"))
    }

    @Test
    fun pickedValuesOnlyWhenAskedFor() {
        val armed = DarkroomState(picker = PickerState(InstanceKey("rgbcurve", 0), 0, null, readout = listOf("mean  RGB 1 2 3")))
        assertFalse(pickerLine(armed, showValues = false))
        assertTrue(pickerLine(armed, showValues = true))
        // the selection outside the picture is still said
        assertTrue(pickerLine(armed.copy(picker = armed.picker!!.copy(outside = true)), showValues = false))
        assertFalse(pickerLine(DarkroomState(), showValues = true))
    }

    @Test
    fun pickedValuesSettingIsKept() {
        val f = File(tmp.root, "settings/app.json")
        assertFalse(AppSettings(f).values.value.pickerValues)
        AppSettings(f).update { it.copy(pickerValues = true) }
        assertTrue(AppSettings(f).values.value.pickerValues)
    }
}
