// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner, 13 Dec 2026: the folded area under the phone darkroom's photo is kept (`under_photo_folded`), unfolded by default. */
class UnderPhotoFoldTest {
    @Test
    fun unfoldedByDefaultAndKept() {
        assertFalse(L1Prefs().underPhotoFolded)
        assertFalse(L1Prefs.fromJson(null).underPhotoFolded)
        assertFalse("a file from before", L1Prefs.fromJson("""{"simplified":true}""").underPhotoFolded)
        val text = L1Prefs(underPhotoFolded = true).toJson()
        assertTrue(text.contains("\"under_photo_folded\":true"))
        assertTrue(L1Prefs.fromJson(text).underPhotoFolded)
        val store = L1Store()
        store.update { it.copy(underPhotoFolded = !it.underPhotoFolded) }
        assertTrue(store.prefs.value.underPhotoFolded)
    }
}
