// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.ui.theme.DtTokens
import app.dtandroid.ui.theme.Skin

/**
 * Brief P8d item 8: the first modern skin (the panels layout in modern-tokens.json's colours) is no longer offered;
 * "modern" is now the phone darkroom. The panels layout stays the darktable skin's, so its full-screen tests that ran
 * in the first modern skin keep these tokens: the same layout code, the softer colours.
 */
fun panelsModernTokens(): DtTokens = DtTokens.load(Skin.DARKTABLE, false,
    DtTokens::class.java.classLoader!!.getResourceAsStream("dtandroid/theme/modern-tokens.json")!!.readBytes().decodeToString())
