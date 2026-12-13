// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.setupActionsOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Brief P13b-1: the side of the module groups ([L1Prefs.groupsSide]): its default (left, where the strip and the rail
 * always were), how it is stored (`groups_side`), files written before it existed, and when the choice shows.
 */
class P13bGroupsSideTest {
    @Test
    fun theDefaultIsLeftWhereTheGroupsWere() {
        assertEquals(GroupsSide.LEFT, L1Prefs().groupsSide)
        assertEquals(GroupsSide.LEFT, L1Prefs.fromJson(null).groupsSide)
        assertEquals(GroupsSide.LEFT, L1Store().prefs.value.groupsSide)
    }

    @Test
    fun storedUnderGroupsSideAndReadBack() {
        val right = L1Prefs(groupsSide = GroupsSide.RIGHT)
        assertTrue(right.toJson(), right.toJson().contains("\"groups_side\":\"right\""))
        assertTrue(L1Prefs().toJson().contains("\"groups_side\":\"left\""))
        assertEquals(right, L1Prefs.fromJson(right.toJson()))
        for (s in GroupsSide.entries) assertEquals(s, GroupsSide.fromKey(s.key))
    }

    @Test
    fun aFileWithoutTheKeyOrWithAnUnknownValueIsLeftAndKeepsItsOtherChoices() {
        // a file as the app wrote it before this choice existed
        val old = """{"bar":["styles","modules","masks","history","more"],"labels":"always","stop_per_tab":false,"stop":"split","stops":{},""" +
            """"more_as_list":false,"modules_view":"rail","styles_view":"list","groups_placement":"strip","simplified":true}"""
        val p = L1Prefs.fromJson(old)
        assertEquals(GroupsSide.LEFT, p.groupsSide)
        assertEquals(GroupsPlacement.STRIP, p.groupsPlacement)
        assertEquals(L1ModulesView.RAIL, p.modulesView)
        assertTrue(p.simplified)
        assertEquals(GroupsSide.LEFT, L1Prefs.fromJson("""{"groups_side":"middle"}""").groupsSide)
        assertEquals(GroupsSide.LEFT, L1Prefs.fromJson("""{"groups_side":7}""").groupsSide)
        assertEquals(GroupsSide.LEFT, GroupsSide.fromKey(null))
    }

    @Test
    fun theStoreWritesItAndASecondStoreReadsIt() {
        val f = File(kotlin.io.path.createTempDirectory("p13b").toFile(), "settings/l1.json")
        val a = L1Store().also { it.file = f }
        a.update { it.copy(groupsSide = GroupsSide.RIGHT) }
        assertTrue(f.readText().contains("\"groups_side\":\"right\""))
        val b = L1Store().also { it.file = f }
        assertEquals(GroupsSide.RIGHT, b.prefs.value.groupsSide)
        // the other choices are untouched by it
        assertEquals(L1Prefs().copy(groupsSide = GroupsSide.RIGHT), b.prefs.value)
    }

    @Test
    fun theSetupsChoiceChangesTheSetting() {
        val l1 = L1Store()
        val a = setupActionsOn(AppSettings(null), l1, TutorialStore(null), SetupActions())
        a.groupsSide(GroupsSide.RIGHT)
        assertEquals(GroupsSide.RIGHT, l1.prefs.value.groupsSide)
        a.groupsSide(GroupsSide.LEFT)
        assertEquals(GroupsSide.LEFT, l1.prefs.value.groupsSide)
    }

    @Test
    fun theChoiceShowsOnlyWhileTheGroupsAreBesideTheList() {
        // the panels layout (darktable, sumi): with the strip, not with the tabs
        assertFalse(L1Prefs().groupsBeside(l1Layout = false))
        assertTrue(L1Prefs(groupsPlacement = GroupsPlacement.STRIP).groupsBeside(l1Layout = false))
        // the rail view belongs to the phone darkroom only
        assertFalse(L1Prefs(modulesView = L1ModulesView.RAIL).groupsBeside(l1Layout = false))
        // the phone darkroom (modern, soft): with the rail, not with the list or the grid
        assertFalse(L1Prefs().groupsBeside(l1Layout = true))
        assertFalse(L1Prefs(modulesView = L1ModulesView.GRID).groupsBeside(l1Layout = true))
        assertTrue(L1Prefs(modulesView = L1ModulesView.RAIL).groupsBeside(l1Layout = true))
        // the strip chosen in another theme shows there only in simplified mode, whose sliders follow it
        assertFalse(L1Prefs(groupsPlacement = GroupsPlacement.STRIP).groupsBeside(l1Layout = true))
        assertTrue(L1Prefs(groupsPlacement = GroupsPlacement.STRIP, simplified = true).groupsBeside(l1Layout = true))
    }
}
