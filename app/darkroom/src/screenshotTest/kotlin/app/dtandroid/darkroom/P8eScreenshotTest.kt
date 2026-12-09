// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.dtandroid.ui.icons.DtIconImage
import app.dtandroid.darkroom.ui.LighttableActions
import app.dtandroid.darkroom.ui.LighttableScreen
import app.dtandroid.darkroom.ui.LighttableUi
import app.dtandroid.darkroom.ui.filterShort
import app.dtandroid.darkroom.ui.fitAtWord
import app.dtandroid.darkroom.ui.key
import app.dtandroid.darkroom.ui.sortShort
import app.dtandroid.library.Filters
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import app.dtandroid.ui.icons.DtIcon
import app.dtandroid.ui.theme.DtTheme
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Brief P8e: the lighttable's bottom bar at 360 and 411 dp (grid and list; nothing cut, everything inside the screen and
 * in its order), the cog, the darkroom photo after the return from the darkroom, a portrait tile. Example data only.
 */
abstract class P8eBase(private val widthDp: Int) : P8a2LighttableBase() {
    // one setContent per test: tokens, content and actions are states it shows
    private val tokensState = mutableStateOf(DtTokens.load())
    private val uiState = mutableStateOf(LighttableUi())
    private val actionsState = mutableStateOf(LighttableActions())
    private var started = false

    /** a portrait (2:3) and a landscape (3:2) picture, as the app's thumbnails: [Image] with [ContentScale.Fit] */
    private fun picture(w: Int, h: Int, light: Boolean) = ImageBitmap(w, h).also { bmp ->
        Canvas(bmp).drawRect(Rect(0f, 0f, w.toFloat(), h.toFloat()), Paint().apply {
            color = if (light) androidx.compose.ui.graphics.Color.LightGray else androidx.compose.ui.graphics.Color.Gray
        })
    }
    private val portrait = picture(200, 300, true)
    private val landscape = picture(300, 200, false)

    protected fun snap(name: String, ui: LighttableUi, actions: LighttableActions = LighttableActions(), tokens: DtTokens = DtTokens.load()) {
        tokensState.value = tokens; uiState.value = ui; actionsState.value = actions
        if (!started) {
            started = true
            compose.setContent {
                DtTheme(tokensState.value) {
                    LighttableScreen(uiState.value, actionsState.value) { r, m ->
                        Image(if (r.fileName.endsWith("3.CR2") || r.fileName.endsWith("6.CR2")) portrait else landscape, r.fileName, m,
                            alignment = Alignment.Center, contentScale = ContentScale.Fit)
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "$name.png").path)
    }

    protected fun bounds(description: String, unmerged: Boolean = false) =
        compose.onNodeWithContentDescription(description, substring = true, useUnmergedTree = unmerged).getBoundsInRoot()

    /** the bar's parts, left to right, each inside the screen and not over the next one */
    protected fun assertBarFits(list: Boolean) {
        val root = compose.onRoot().getBoundsInRoot()
        assertEquals(widthDp.toFloat(), (root.right - root.left).value, 1f)
        val parts = listOf(if (list) "show as grid" else "show as list", "filter ", "sort ") + if (list) emptyList() else listOf("columns ")
        val boxes = parts.map { bounds(it) }
        for ((p, b) in parts.zip(boxes)) assertTrue("$p inside the screen: $b", b.left >= root.left && b.right <= root.right)
        for (i in 1 until boxes.size) assertTrue("${parts[i - 1]} before ${parts[i]}", boxes[i - 1].right <= boxes[i].left)
        val bar = bounds("lighttable bottom bar")
        assertTrue("count line in the bar", bounds("lighttable count").bottom <= bar.bottom)
        assertEquals("bar at the bottom", root.bottom.value, bar.bottom.value, 1f)
    }

    private val longFilter = Filters(RatingFilter.All, labels = 0b10011)
    private val longSort = Sort(listOf(SortLevel(SortKey.MODIFIED, descending = true), SortLevel(SortKey.FILENAME)))

    @Test fun bottomBarGridAndList() {
        for (skin in Skin.entries) {
            snap("phone-p8e-01-bar-${widthDp}dp-grid-${skin.key}", base, tokens = DtTokens.load(skin))
            assertBarFits(list = false)
        }
        snap("phone-p8e-02-bar-${widthDp}dp-grid-long-words", base.copy(filters = longFilter, sort = longSort))
        assertBarFits(list = false)
        snap("phone-p8e-03-bar-${widthDp}dp-list", base.copy(listView = true, filters = longFilter, sort = longSort))
        assertBarFits(list = true)
        snap("phone-p8e-04-bar-${widthDp}dp-grid-8-per-row", base.copy(columns = LighttableUi.MAX_COLUMNS))
        assertBarFits(list = false)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
class P8eBar360ScreenshotTest : P8eBase(360) {
    /** the cog: large and at its size in the header, beside the old drawing's place */
    @Test fun cog() {
        compose.setContent {
            DtTheme(DtTokens.load()) {
                Row(Modifier.background(DtTheme.colors.bg), verticalAlignment = Alignment.CenterVertically) {
                    DtIconImage(DtIcon.Settings, "settings large", DtTheme.colors.textStrong, 96.dp)
                    Box(Modifier.size(16.dp))
                    DtIconImage(DtIcon.Settings, "settings", DtTheme.colors.text, DtTheme.sizes.icon)
                    Box(Modifier.size(16.dp))
                    DtIconImage(DtIcon.SyncOff, "sync off", DtTheme.colors.text, 48.dp)
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(outDir, "phone-p8e-05-cog.png").path)
    }

    /** the header of the lighttable with the cog */
    @Test fun headerCog() {
        snap("phone-p8e-06-header-cog", base)
        compose.onNodeWithContentDescription("settings").assertExists()
    }

    /**
     * Back from the darkroom on photo 14 (below the fold): it is the selection and scrolled into view; then the user
     * selects another photo and photo 14 keeps the lighter ground.
     */
    @Test fun darkroomPhotoAfterReturn() {
        val k = rows[13].key
        var revealed = 0
        snap("phone-p8e-07-back-from-darkroom", base.copy(columns = 2, selection = setOf(k), info = rows[13], darkroomKey = k, revealDarkroom = true),
            LighttableActions(onRevealed = { revealed++ }))
        assertEquals(1, revealed)
        compose.onNodeWithContentDescription("photo IMG_0014.CR2 selected").assertExists()
        val grid = bounds("lighttable grid")
        val tile = bounds("photo IMG_0014.CR2 selected")
        assertTrue("darkroom photo shown whole: $tile in $grid", tile.top >= grid.top && tile.bottom <= grid.bottom)
        snap("phone-p8e-08-darkroom-photo-other-selected", base.copy(columns = 2, selection = setOf(rows[12].key), info = rows[12], darkroomKey = k))
        compose.onNodeWithContentDescription("photo IMG_0013.CR2 selected").assertExists()
        compose.onNodeWithContentDescription("photo IMG_0014.CR2").assertExists()
        // brief P11h: the darkroom's photo carries its own mark, the selected one does not
        assertEquals(1, compose.onAllNodesWithContentDescription("open in the darkroom now", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    /** a portrait and a landscape tile: the picture inside the image area, between the badge chips and the stars */
    @Test fun portraitTile() {
        snap("phone-p8e-09-portrait-tile", base.copy(columns = 3))
        for (n in listOf("IMG_0003.CR2", "IMG_0006.CR2", "IMG_0001.CR2", "IMG_0004.CR2")) {
            // the tile's parts are merged into its click target: their own bounds are in the unmerged tree
            val area = bounds("image area $n", unmerged = true)
            val stars = bounds("of $n", unmerged = true)
            assertTrue("$n: image area above its stars ($area, $stars)", area.bottom <= stars.top)
        }
        compose.onNodeWithContentDescription("not synced yet IMG_0015.CR2").assertExists()
    }

    @Test fun shortWords() {
        assertEquals("all + ✕", filterShort(Filters(RatingFilter.All)))
        assertEquals("↓ last modification …", sortShort(Sort(listOf(SortLevel(SortKey.MODIFIED, true), SortLevel(SortKey.FILENAME)))))
        // shortened at a word, separators dropped before the "…"
        assertEquals("★3+…", fitAtWord("★3+ · red, blue") { it.length <= 5 })
        assertEquals("↓ last…", fitAtWord("↓ last modification") { it.length <= 8 })
        assertEquals("all", fitAtWord("all") { false })
        assertEquals("all…", fitAtWord("all + ✕") { it.length <= 5 })
        assertEquals("★3+ · red…", fitAtWord("★3+ · red, blue") { it.length <= 11 })
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xhdpi")
class P8eBar411ScreenshotTest : P8eBase(411)
