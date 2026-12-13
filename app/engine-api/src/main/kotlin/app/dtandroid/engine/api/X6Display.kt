// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.engine.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Brief X6: the darkroom's viewing aids for one render (render option "display", dtbridge.h 6.1). Each is darktable's
 * own: the clipping indicator is iop/overexposed.c, the raw overexposed indicator iop/rawoverexposed.c, focus peaking
 * common/focus_peaking.h. Nothing outside the one render changes.
 */
data class DisplayAids(
    val clipping: ClippingIndicator? = null,
    val rawOverexposed: RawIndicator? = null,
    val focusPeaking: Boolean = false,
) {
    val isNone: Boolean get() = clipping == null && rawOverexposed == null && !focusPeaking

    fun toJson(): JsonObject = buildJsonObject {
        clipping?.let { put("clipping", it.toJson()) }
        rawOverexposed?.let { put("raw_overexposed", it.toJson()) }
        if (focusPeaking) put("focus_peaking", true)
    }
}

/**
 * Desktop's clipping indicator (darkroom › overexposed popover): [mode] "gamut" | "any_rgb" | "luminance" | "saturation",
 * [scheme] "black_white" | "red_blue" | "purple_green", [lower] in EV (-30..0), [upper] in % (0..100).
 */
data class ClippingIndicator(val mode: String = "gamut", val scheme: String = "red_blue", val lower: Double = -12.69, val upper: Double = 99.99) {
    fun toJson(): JsonObject = buildJsonObject {
        put("mode", mode); put("scheme", scheme); put("lower", lower); put("upper", upper)
    }
}

/**
 * Desktop's raw overexposed indicator: [mode] "cfa" | "solid" | "false_color", [color] "red" | "green" | "blue" | "black",
 * [threshold] 0..2 (1: the white point). Raw images with a colour filter array only.
 */
data class RawIndicator(val mode: String = "cfa", val color: String = "red", val threshold: Double = 1.0) {
    fun toJson(): JsonObject = buildJsonObject {
        put("mode", mode); put("color", color); put("threshold", threshold)
    }
}
