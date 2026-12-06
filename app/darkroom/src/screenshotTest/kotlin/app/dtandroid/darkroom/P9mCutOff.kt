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
    val seen = ArrayList<String>()
    val cut = nodes.mapNotNull { n ->
        val out = ArrayList<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        val r = out.firstOrNull() ?: return@mapNotNull null
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: "?"
        val ellipsized = (0 until r.lineCount).any { r.isLineEllipsized(it) }
        // a clip at maxLines leaves no ellipsis: the box was full and the text went on
        val clipped = r.layoutInput.maxLines != Int.MAX_VALUE && r.lineCount >= r.layoutInput.maxLines && r.didOverflowHeight
        if (r.hasVisualOverflow) seen += "$text [ellipsis=$ellipsized clipped=$clipped width=${r.didOverflowWidth} height=${r.didOverflowHeight} lines=${r.lineCount}/${r.layoutInput.maxLines}]"
        if (ellipsized || clipped) text else null
    }
    lastSeen = seen
    return cut.filter { !byDesign.matches(it) }
}

/** every text with `hasVisualOverflow`, with the reason: the reviewer's list of what the check does not count */
var lastSeen: List<String> = emptyList()

fun ComposeContentTestRule.assertNoCutOff(outDir: File, name: String) {
    waitForIdle()
    val cut = cutOffTexts()
    File(outDir, "it-overflow-$name.txt").writeText(cut.joinToString("\n", postfix = "\n") + "--- hasVisualOverflow, all:\n" + lastSeen.joinToString("\n", postfix = "\n"))
    assertTrue("$name: cut-off text in Italian: $cut", cut.isEmpty())
}
