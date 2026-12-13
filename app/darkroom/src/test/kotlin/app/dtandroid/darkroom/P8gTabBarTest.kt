// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.darkroom.ui.activeFilterRules
import app.dtandroid.darkroom.ui.lighttableSummary
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
import app.dtandroid.library.Filters
import app.dtandroid.library.Sort
import org.junit.Assert.assertEquals
import org.junit.Test

/** Brief P8g: the tab bar's summary line and filter badge, and the drawers' module order (desktop's). */
class P8gTabBarTest {
    @Test fun summaryAndBadge() {
        val raw = Filters(listOf(FilterRule(FilterProp.RATING, min = 1, max = 5), FilterRule(FilterProp.FILE_TYPE, value = FilterRule.FILE_RAW)))
        assertEquals("17 of 17 · filename ↑", lighttableSummary(17, 17, 0, Filters(), Sort()))
        assertEquals("3 selected of 9 · ★1+ · raw · filename ↑", lighttableSummary(9, 17, 3, raw, Sort()))
        assertEquals(0, activeFilterRules(Filters()))
        assertEquals(2, activeFilterRules(raw))
        assertEquals(1, activeFilterRules(raw.set(0, raw.rules[0].copy(on = false))))
    }

    @Test fun moduleOrder() {
        assertEquals(listOf("import", "LightPhotoLibrary", "collections", "collection filters", "recently used collections", "image information"),
            LeftModule.entries.map { it.label })
        // brief P8h item 1: LightPhotoLibrary is in the left panel only
        // brief P10b: neural restore between tagging and export, as desktop's panel (shown only while AI is on)
        // brief X9: geotagging (libs/geotagging.c position 450) between tagging (500) and neural restore (400)
        assertEquals(listOf("selected image[s]", "actions on selection", "history stack", "styles", "metadata editor", "tagging",
            "geotagging", "neural restore", "export"), RightModule.entries.map { it.label })
    }
}
