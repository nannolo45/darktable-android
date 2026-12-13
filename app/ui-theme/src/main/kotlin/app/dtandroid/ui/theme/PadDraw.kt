// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Brief X7: what the a/b pads of color correction and monochrome draw (desktop's drawing areas): a grid of coloured
 * cells, a line between two points, filled points and a ring. Positions are fractions of the pad (x to the right, y
 * up); the screen passes the colours (cells are data, the rest tokens) and sizes in pixels. Screens do not draw lines
 * or circles themselves (CLAUDE.md rule 5).
 */
object PadDraw {
    private fun DrawScope.at(x: Float, y: Float) = Offset(x * size.width, (1f - y) * size.height)

    /** [cells][j][i]: row j from the bottom, column i from the left; [gapPx] between cells. */
    fun cells(scope: DrawScope, cells: List<List<Color>>, gapPx: Float) = with(scope) {
        val rows = cells.size
        if (rows == 0) return@with
        val cols = cells[0].size
        val w = size.width / cols
        val h = size.height / rows
        for (j in 0 until rows) for (i in 0 until cols) {
            val top = size.height - (j + 1) * h
            drawRect(cells[j][i], Offset(i * w, top), Size((w - gapPx).coerceAtLeast(1f), (h - gapPx).coerceAtLeast(1f)))
        }
    }

    fun line(scope: DrawScope, x0: Float, y0: Float, x1: Float, y1: Float, color: Color, widthPx: Float) = with(scope) {
        drawLine(color, at(x0, y0), at(x1, y1), strokeWidth = widthPx)
    }

    /** A filled point with an outline ([outline] null: none). */
    fun point(scope: DrawScope, x: Float, y: Float, radiusPx: Float, fill: Color, outline: Color?, outlinePx: Float) = with(scope) {
        val c = at(x, y)
        drawCircle(fill, radiusPx, c)
        if (outline != null) drawCircle(outline, radiusPx, c, style = Stroke(width = outlinePx))
    }

    /** A ring of [radius] (a fraction of the pad's width) around (x, y). */
    fun ring(scope: DrawScope, x: Float, y: Float, radius: Float, color: Color, widthPx: Float) = with(scope) {
        drawCircle(color, radius * size.width, at(x, y), style = Stroke(width = widthPx))
    }
}
