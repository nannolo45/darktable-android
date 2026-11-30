// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

/**
 * Brief P8c: the orientation buttons (flip module, schema/overrides/flip.json) start from the photo's own
 * orientation when the parameter is "auto" (`ORIENTATION_NULL`), as desktop's `do_rotate`, `_flip_h` and `_flip_v`
 * in src/iop/flip.c do with `dt_image_orientation()`. The engine reports that orientation in image_info.
 */
object FlipAuto {
    /** darktable's dt_image_orientation_t constants by value (flip bits; aliases share a value, any name maps the same). */
    private val names = listOf(
        "ORIENTATION_NONE", "ORIENTATION_FLIP_Y", "ORIENTATION_FLIP_X", "ORIENTATION_ROTATE_180_DEG",
        "ORIENTATION_SWAP_XY", "ORIENTATION_ROTATE_CW_90_DEG", "ORIENTATION_ROTATE_CCW_90_DEG", "ORIENTATION_TRANSVERSE",
    )

    /** The constant a button's table is looked up with: [current], or the image's orientation for "auto". */
    fun start(current: String?, imageOrientation: Int): String? =
        if (current == "ORIENTATION_NULL") names[imageOrientation.coerceIn(0, 7)] else current
}
