// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import app.dtandroid.darkroom.ui.DarkroomLayout
import app.dtandroid.engine.api.ExportFormat
import app.dtandroid.engine.api.ExportIntent
import app.dtandroid.engine.api.ExportMetadata
import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * X1 (export parity), phone, stand-in engine: the export screen's new rows (on conflict, set size by print size, allow
 * upscaling, intent, style and mode, metadata, TIFF's compression, level and grayscale), the size choices, the metadata
 * sheet and the variables sheet with tap-to-insert. One screen per test.
 */
@Config(sdk = [35], qualifiers = "w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneX1ExportScreenshots : ScreenshotBase() {
    override val layout = DarkroomLayout.PHONE

    private fun open(change: (ExportSettings) -> ExportSettings): DarkroomController = show(tokens = DtTokens.load(Skin.MODERN)) {
        exports.set(change)
        exports.open()
    }

    /** the row's own click (the screen's rows may sit under the export button at the bottom edge) */
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick)

    /** [t] is shown (once at least); else the screen's tree in the message */
    private fun exists(t: String) {
        if (compose.onAllNodesWithText(t).fetchSemanticsNodes().isEmpty())
            throw AssertionError("no '$t' in:\n" + compose.onRoot().printToString(maxDepth = 60).take(20_000))
    }

    @Test fun rowsOfTiffInPrintSize() {
        val c = open { it.withFormat(ExportFormat.TIFF).copy(sizeMode = ExportSizeMode.CM, printWidth = 20.0, printHeight = 30.0, dpi = 300,
            intent = ExportIntent.PERCEPTUAL, style = "folder|warm", styleAppend = true, tiffCompression = 1, upscale = true) }
        settle(c)
        capture("phone-x1-export-tiff-print-modern")
        for (t in listOf("on conflict", "create unique filename", "compression", "deflate", "compression level", "B&W as grayscale",
                "20 × 30 cm · 300 dpi", "allow upscaling", "intent", "perceptual", "style", "warm", "mode", "append history", "metadata"))
            exists(t)
        assertEquals(2363, c.exports.settings.value.options().maxWidth)
    }

    @Test fun sizeListHasQuickChoicesAndModes() {
        val c = open { it }
        compose.onNodeWithText("original size").tap()
        compose.waitForIdle()
        for (t in listOf("long edge 2048 px", "long edge 3840 px", "in pixels…", "in percent…", "in print size, cm…", "in print size, inch…"))
            compose.onNodeWithText(t).assertExists()
        compose.onNodeWithText("in percent…").tap()
        compose.waitForIdle()
        capture("phone-x1-export-size-percent-modern")
        compose.onNodeWithText("done").tap()
        compose.waitForIdle()
        assertEquals(ExportSizeMode.PERCENT, c.exports.settings.value.sizeMode)
        assertEquals(1.0, c.exports.settings.value.options().scale!!, 1e-9)
    }

    @Test fun metadataSheetTogglesDesktopsFlags() {
        val c = open { it }
        compose.onNodeWithText("metadata").tap()
        compose.waitForIdle()
        for (t in listOf("EXIF data", "geo tags", "tags", "private tags", "synonyms", "omit hierarchy", "hierarchical tags", "develop history"))
            exists(t)
        compose.onNodeWithText("develop history").tap()
        compose.waitForIdle()
        capture("phone-x1-export-metadata-modern")
        assertEquals(ExportMetadata.DEFAULT and ExportMetadata.DT_HISTORY.inv(), c.exports.settings.value.metadataFlags)
    }

    @Test fun variablesSheetInsertsOnTap() {
        val c = open { it }
        compose.onNodeWithText("file name").tap()
        compose.waitForIdle()
        compose.onNodeWithText("\$(EXIF.ISO)").tap()
        compose.waitForIdle()
        capture("phone-x1-export-variables-modern")
        assertTrue(c.exports.settings.value.namePattern, c.exports.settings.value.namePattern.endsWith("\$(EXIF.ISO)"))
        compose.onNodeWithContentDescription("file name example").assertExists()
    }
}
