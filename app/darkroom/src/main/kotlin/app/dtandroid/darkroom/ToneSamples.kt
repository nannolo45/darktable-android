// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import app.dtandroid.engine.api.PixelWorkflow

/**
 * Brief P13b-3: the sample photo of each pixel workflow for the setup's tone mapper step. One raw file (raw.pixls.us,
 * CC0; docs/credits/tone-samples.md) rendered as a new photo starts with that workflow, no edit; "none" is the flat
 * "before". They are photos, the same in every theme. This is the one file allowed to load them as resources
 * (tools/app/check-screen-rules.py, PHOTO_FILES): screens take [painter].
 */
object ToneSamples {
    /** the picture of [workflow] (a [PixelWorkflow] value); null for a value without one */
    fun drawable(workflow: String): Int? = when (workflow) {
        PixelWorkflow.SIGMOID -> R.drawable.tone_sample_sigmoid
        PixelWorkflow.FILMIC -> R.drawable.tone_sample_filmic
        PixelWorkflow.AGX -> R.drawable.tone_sample_agx
        PixelWorkflow.SPEKTRAFILM -> R.drawable.tone_sample_spektrafilm
        PixelWorkflow.DISPLAY -> R.drawable.tone_sample_display
        PixelWorkflow.NONE -> R.drawable.tone_sample_none
        else -> null
    }

    /** [drawable] as a painter for an Image; null for a value without a picture */
    @Composable
    fun painter(workflow: String): Painter? = drawable(workflow)?.let { painterResource(it) }
}
