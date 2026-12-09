// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.api

/**
 * Brief P11e: darktable's preference "auto-apply pixel workflow defaults" (`plugins/darkroom/workflow`, preferences ›
 * processing), spelt as darktable stores it. It decides the tone mapper a photo without an edit starts with.
 */
object PixelWorkflow {
    const val SIGMOID = "scene-referred (sigmoid)"
    const val FILMIC = "scene-referred (filmic)"
    const val AGX = "scene-referred (AgX)"
    const val SPEKTRAFILM = "scene-referred (spektrafilm)"
    const val DISPLAY = "display-referred (legacy)"
    const val NONE = "none"

    /** darktable's order (darktableconfig.xml.in); the first is its default */
    val values = listOf(SIGMOID, FILMIC, AGX, SPEKTRAFILM, DISPLAY, NONE)
    const val DEFAULT = SIGMOID
}
