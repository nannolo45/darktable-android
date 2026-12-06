// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertTrue
import java.io.File

/**
 * Brief P9m: the texts on screen that do not fit (ellipsized, or wider than the box it is in; `hasVisualOverflow` also counts a line box taller than its row, which cuts nothing). File names and paths are
 * cut by design and are not counted. The list goes to `it-overflow-<name>.txt`; [assertNoCutOff] fails the test with it.
 */
private val byDesign = Regex("""(^|.*[ ·])[\w\-]+\.(cr2|raf|nef|arw|dng|jpg|jpeg|xmp)\b.*|.*/storage/.*|.*/Pictures/.*""", RegexOption.IGNORE_CASE)

fun ComposeContentTestRule.cutOffTexts(): List<String> {
    val nodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)).fetchSemanticsNodes()
    return nodes.mapNotNull { n ->
        val out = ArrayList<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        if (out.firstOrNull()?.let { r -> r.didOverflowWidth || (0 until r.lineCount).any { r.isLineEllipsized(it) } } == true) n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "?" else null
    }.filter { !byDesign.matches(it) }
}

fun ComposeContentTestRule.assertNoCutOff(outDir: File, name: String) {
    waitForIdle()
    val cut = cutOffTexts()
    File(outDir, "it-overflow-$name.txt").writeText(cut.joinToString("\n", postfix = "\n"))
    assertTrue("$name: cut-off text in Italian: $cut", cut.isEmpty())
}
