// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TokensTest {
    private fun res(name: String) = javaClass.classLoader!!.getResourceAsStream("dtandroid/theme/$name")!!.readBytes().decodeToString()

    @Test
    fun initialValuesAreTheSpecificationsTable() {
        val t = DtTokens.load()
        assertEquals(Color(0xFF262626), t.colors.bg)
        assertEquals(Color(0xFF303030), t.colors.panel)
        assertEquals(Color(0xFF3B3B3B), t.colors.header)
        assertEquals(Color(0xFF1B1B1B), t.colors.border)
        assertEquals(Color(0xFF777777), t.colors.surround)
        assertEquals(Color(0xFF5E5E5E), t.colors.filmstrip)
        assertEquals(Color(0xFF5E5E5E), t.colors.selected)
        assertEquals(Color(0xFFB9B9B9), t.colors.text)
        assertEquals(Color(0xFFD4D4D4), t.colors.textStrong)
        assertEquals(Color(0xFFF1F1F1), t.colors.textBright)
        assertEquals(Color(0xFFA8A8A8), t.colors.textMuted) // brief P8k: 4.5:1 on the header grey
        assertEquals(Color(0xFF848484), t.colors.textDisabled)
        assertEquals(Color(0xFF242424), t.colors.sliderTrack)
        assertEquals(Color(0xFF8A8A8A), t.colors.sliderFill)
        assertEquals(Color(0xFFFFE000), t.colors.maskOverlay)
        assertEquals(44.dp, t.sizes.touch)
        assertEquals(44.dp, t.sizes.moduleHeader)
        assertEquals(48.dp, t.sizes.sliderRow)
        assertEquals(6.dp, t.sizes.sliderTrack)
        assertEquals(4.dp, t.sizes.radiusControl)
        assertEquals(listOf(15f, 13f, 12f, 12f), listOf(t.text.body, t.text.label, t.text.small, t.text.tiny).map { it.value }) // brief P8k
    }

    @Test
    fun touchTargetsAreAtLeast44() {
        val t = DtTokens.load()
        for (s in listOf(t.sizes.touch, t.sizes.moduleHeader, t.sizes.sliderRow, t.sizes.groupTabs, t.sizes.historyRow,
            t.sizes.sheetItem, t.sizes.menuItem, t.sizes.thumbPhoneWidth, t.sizes.thumbPhoneHeight)) assertTrue("$s", s >= 44.dp)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + 0.05
        val lb = b.luminance() + 0.05
        return maxOf(la, lb).toDouble() / minOf(la, lb)
    }

    /** ui-spec.md section 5: text keeps 4.5:1 on its background. Disabled items are exempt, as in WCAG. */
    private fun checkContrast(t: DtTokens) {
        val c = t.colors
        val pairs = listOf(
            "text on bg" to (c.text to c.bg), "text on panel" to (c.text to c.panel), "text on header" to (c.text to c.header),
            "textStrong on header" to (c.textStrong to c.header), "textStrong on panel" to (c.textStrong to c.panel),
            "textBright on selected" to (c.textBright to c.selected), "textBright on header" to (c.textBright to c.header),
            "textMuted on bg" to (c.textMuted to c.bg), "textMuted on panel" to (c.textMuted to c.panel),
            "textDim on header" to (c.textDim to c.header), "textDim on bg" to (c.textDim to c.bg),
            "textStrong on banner" to (c.textStrong to c.banner),
            // P10i: the panel modules' header band
            "textStrong on moduleHeader" to (c.textStrong to c.moduleHeader), "textMuted on moduleHeader" to (c.textMuted to c.moduleHeader), "text on filmstrip? no: only thumbnails" to (c.textBright to c.bg),
        )
        val bad = pairs.filter { contrast(it.second.first, it.second.second) < 4.5 }
            .map { "${it.first}: %.2f".format(contrast(it.second.first, it.second.second)) }
        assertEquals(emptyList<String>(), bad)
    }

    @Test
    fun defaultPaletteHasReadableContrast() = checkContrast(DtTokens.load())

    @Test
    fun alternativePaletteHasReadableContrastAndOverrides() {
        val t = DtTokens.load(res("alt-tokens.json"))
        assertEquals(Color(0xFF1E2329), t.colors.bg)
        assertEquals(44.dp, t.sizes.touch) // not overridden
        assertEquals(emptyList<String>(), t.unknownOverrides)
        checkContrast(t)
    }

    @Test
    fun badOverridesAreRefused() {
        for (bad in listOf("""{"color.bg": 12}""", """{"color.bg": "#12"}""", """{"size.touch": "#ffffff"}""", "not json")) {
            try { DtTokens.load(bad); fail(bad) } catch (e: TokenException) { /* expected */ }
        }
        assertEquals(listOf("color.nope"), DtTokens.load("""{"color.nope": "#ffffff"}""").unknownOverrides)
    }

    private fun keys(json: String) = kotlinx.serialization.json.Json.parseToJsonElement(json)
        .let { it as kotlinx.serialization.json.JsonObject }.keys - "comment"

    // brief PUI2a: the modern skin
    @Test
    fun modernOverrideParsesAndEveryKeyIsAToken() {
        val modern = res("modern-tokens.json")
        assertEquals(emptyList<String>(), (keys(modern) - keys(res("tokens.json"))).toList())
        // brief P8d item 8: "modern" is modern-tokens.json and l1-tokens.json (the phone darkroom)
        val t = DtTokens.load(Skin.MODERN)
        assertEquals(emptyList<String>(), t.unknownOverrides)
        assertEquals(Color(0xFF161616), t.colors.bg)
        assertEquals(Color(0xFF1E1E1E), t.colors.panel)
        assertEquals(Color(0xFF262626), t.colors.raised)
        assertEquals(Color(0xFF333333), t.colors.border)
        assertEquals(Color(0xFFD9BEA0), t.colors.accent) // brief P12c: the softer accent
        assertEquals(Color(0xFFD9BEA0), t.colors.sliderFill)
        assertEquals(10.dp, t.sizes.radiusControl) // brief P8k
        assertEquals(16.dp, t.sizes.radiusSheet)
        assertEquals(4.dp, t.sizes.sliderTrack)
        assertEquals(15f, t.text.moduleName.value)
        assertEquals(13f, t.text.label.value)
        checkContrast(t)
    }

    /** Brief P8d item 8: light mode of both skins: every key a token, readable contrast, photo areas neutral grey. */
    @Test
    fun lightModesParseAndAreReadable() {
        for ((skin, file) in listOf(Skin.DARKTABLE to "light-tokens.json", Skin.MODERN to "modern-light-tokens.json")) {
            assertEquals(emptyList<String>(), (keys(res(file)) - keys(res("tokens.json"))).toList())
            val t = DtTokens.load(skin, light = true)
            assertEquals(emptyList<String>(), t.unknownOverrides)
            checkContrast(t)
            assertTrue("light bg is light", t.colors.bg.luminance() > 0.6f)
            for (g in listOf(t.colors.surround, t.colors.photoBackground)) assertTrue("neutral grey", g.red == g.green && g.green == g.blue)
            assertEquals(DtTokens.load(skin).l1.layout, t.l1.layout)
        }
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null))
        assertEquals(true, ThemeMode.SYSTEM.light(systemDark = false))
        assertEquals(false, ThemeMode.SYSTEM.light(systemDark = true))
        assertEquals(false, ThemeMode.DARK.light(systemDark = false))
    }

    @Test
    fun darktableSkinKeepsTodaysLooks() {
        val t = DtTokens.load()
        assertEquals(Color(0xFFF1F1F1), t.colors.accentPower) // power icon on: textBright
        assertEquals(t.colors.textBright, t.colors.accentPower)
        assertEquals(t.colors.text, t.colors.accentTab) // selected tab indicator: text
        assertEquals(t.colors.header, t.colors.raised)
        assertEquals(t.text.body, t.text.moduleName)
        assertEquals(2.dp, t.sizes.moduleGap)
        assertEquals(0.dp, t.sizes.moduleSeparator)
        assertEquals(false, t.shapes.sliderThumbRound)
        assertEquals(false, t.shapes.tabularValues)
        assertEquals(Skin.DARKTABLE, Skin.fromKey(null))
        assertEquals(Skin.DARKTABLE, Skin.fromKey("nonsense"))
        assertEquals(Skin.MODERN, Skin.fromKey("modern"))
    }

    @Test
    fun sliderThumbValues() {
        assertEquals(false, DtTokens.load("""{"shape.sliderThumb": "marker"}""").shapes.sliderThumbRound)
        assertEquals(true, DtTokens.load("""{"shape.sliderThumb": "round"}""").shapes.sliderThumbRound)
        assertEquals(true, DtTokens.load(Skin.MODERN).shapes.sliderThumbRound)
        for (bad in listOf("""{"shape.sliderThumb": "square"}""", """{"shape.sliderThumb": 3}""")) {
            try { DtTokens.load(bad); fail(bad) } catch (e: TokenException) { /* expected */ }
        }
    }

    // brief PUI3a: the l1 layout, l1-tokens.json on top of modern-tokens.json (brief P8d: the "modern" skin)
    @Test
    fun modernStacksL1OnModernAndEveryKeyIsAToken() {
        assertEquals(emptyList<String>(), (keys(res("l1-tokens.json")) - keys(res("tokens.json"))).toList())
        val t = DtTokens.load(Skin.MODERN)
        assertEquals(true, t.l1.layout)
        assertEquals(true, t.shapes.sliderThumbRound)
        assertEquals(0.95f, t.l1.panelAlpha)
        assertEquals(250, t.l1.fadeOutMs)
        assertEquals(100, t.l1.fadeInMs)
        assertTrue(t.l1.toolsRow >= 44.dp && t.l1.sectionsRow >= 44.dp && t.l1.sideColumn >= 44.dp)
        assertEquals(false, DtTokens.load().l1.layout)
    }

    @Test
    fun skinKeysRoundTrip() {
        for (s in Skin.entries) assertEquals(s, Skin.fromKey(s.key))
        assertEquals(Skin.MODERN, Skin.fromKey("l1"))
        assertEquals(listOf("darktable", "modern", "sumi", "soft", "original", "filmbox", "instant", "grade"), Skin.entries.map { it.key })
        try { DtTokens.load("""{"shape.darkroom": "tabs"}"""); fail() } catch (e: TokenException) { /* expected */ }
    }

    /** Brief P8k: one small scale in every skin and mode (docs/design/ui-consistency.md). */
    @Test
    fun theScaleIsSmallInEverySkin() {
        for (skin in Skin.entries) for (variant in Variant.entries) {
            val t = DtTokens.load(skin, variant)
            val name = "${skin.key} $variant"
            assertEquals(name, listOf(17f, 15f, 13f, 12f), listOf(t.text.title, t.text.body, t.text.label, t.text.small).map { it.value })
            assertEquals(name, t.text.body, t.text.moduleName)
            assertEquals(name, listOf(2, 4, 8, 12, 16, 24, 16), with(t.space) { listOf(hair, s1, s2, s3, s4, s5, page) }.map { it.value.toInt() })
            assertEquals(name, 44.dp, t.sizes.button)
            assertEquals(name, 36.dp, t.sizes.buttonCompact)
            assertEquals(name, 48.dp, t.sizes.row)
            assertEquals(name, 56.dp, t.sizes.topBar)
            assertEquals(name, t.sizes.buttonCompact, t.l1.chip)
            assertEquals(name, t.sizes.buttonCompact, t.l1.pillHeight)
            for (s in listOf(t.sizes.button, t.sizes.row, t.sizes.moduleHeader, t.sizes.sheetHeader, t.sizes.touch, t.l1.backRow, t.l1.historyRow))
                assertTrue("$name $s", s >= 44.dp)
            assertTrue(name, t.sizes.radiusMark <= t.sizes.radiusControl)
            // brief P12c consistency pass: a skin has one control radius; panel buttons are controls too
            assertEquals(name, t.sizes.radiusControl, t.sizes.radiusPanelButton)
            checkContrast(t)
        }
    }

    /** Brief P12a: every skin in every variant: each file's keys are tokens, text readable, photo areas neutral grey. */
    @Test
    fun everySkinHasThreeReadableVariants() {
        // owner, 13 Dec 2026: the "original darktable" skin's variants are desktop's themes (originalDarktableSkin below)
        for (skin in Skin.entries.filter { !it.desktopThemes }) {
            for (f in skin.files + listOfNotNull(skin.lightFile, skin.midFile))
                assertEquals(f, emptyList<String>(), (keys(res(f)) - keys(res("tokens.json"))).toList())
            for (v in Variant.entries) {
                val t = DtTokens.load(skin, v)
                assertEquals("${skin.key} $v", emptyList<String>(), t.unknownOverrides)
                checkContrast(t)
                for (g in listOf(t.colors.surround, t.colors.photoBackground)) assertTrue("${skin.key} $v neutral grey", g.red == g.green && g.green == g.blue)
                // the variant changes colours only: the layout stays the skin's
                assertEquals(DtTokens.load(skin).l1.layout, t.l1.layout)
                assertEquals(DtTokens.load(skin).sizes.radiusControl, t.sizes.radiusControl)
                val l = t.colors.bg.luminance()
                when (v) {
                    Variant.DARK -> assertTrue("${skin.key} dark bg $l", l < 0.05f)
                    Variant.MID -> assertTrue("${skin.key} mid bg $l", l in 0.15f..0.35f)
                    Variant.LIGHT -> assertTrue("${skin.key} light bg $l", l > 0.6f)
                }
            }
        }
    }

    /**
     * Owner, 13 Dec 2026: the "original darktable" skin: one variant per desktop theme, each file's keys are tokens, text
     * readable, photo areas desktop's middle grey, darktable's panels layout and sizes; the default is desktop's
     * darktable-elegant-grey; the [Variant] does not change it; the files carry desktop's colours where they are readable.
     */
    @Test
    fun originalDarktableSkin() {
        val skin = Skin.ORIGINAL
        assertTrue(skin.desktopThemes)
        assertEquals(Skin.ORIGINAL, Skin.fromKey("original"))
        assertEquals(DesktopTheme.ELEGANT_GREY, DesktopTheme.DEFAULT)
        assertEquals(listOf("darktable", "darktable-elegant-dark", "darktable-elegant-darker", "darktable-elegant-grey",
            "darktable-elegant-highcontrast"), DesktopTheme.entries.map { it.label })
        for (t in DesktopTheme.entries) {
            assertEquals(t, DesktopTheme.fromKey(t.key))
            assertEquals(t.file, emptyList<String>(), (keys(res(t.file)) - keys(res("tokens.json"))).toList())
            val tok = DtTokens.load(skin, Variant.DARK, t)
            assertEquals(t.key, emptyList<String>(), tok.unknownOverrides)
            checkContrast(tok)
            // desktop: "darkroom_bg_color ... middle grey to correctly work on images. And for all themes" (grey_50)
            assertEquals(t.key, Color(0xFF777777), tok.colors.surround)
            assertEquals(t.key, Color(0xFF777777), tok.colors.photoBackground)
            assertEquals(false, tok.l1.layout)
            assertEquals(DtTokens.load(Skin.DARKTABLE).sizes.radiusControl, tok.sizes.radiusControl)
            for (v in Variant.entries) assertEquals(tok.colors.bg, DtTokens.load(skin, v, t).colors.bg)
        }
        // the variant-only load gives desktop's default theme; other skins ignore the desktop theme
        assertEquals(DtTokens.load(skin, Variant.DARK, DesktopTheme.ELEGANT_GREY).colors.bg, DtTokens.load(skin, Variant.LIGHT).colors.bg)
        assertEquals(DtTokens.load(Skin.SUMI, Variant.MID).colors.bg, DtTokens.load(Skin.SUMI, Variant.MID, DesktopTheme.DARKTABLE).colors.bg)
        // desktop's colours (data/themes/*.css): general background, module boxes, colour labels
        val grey = DtTokens.load(skin, Variant.DARK, DesktopTheme.ELEGANT_GREY).colors
        assertEquals(Color(0xFF6A6A6A), grey.bg)  // @grey_45
        assertEquals(Color(0xFF717171), grey.panel)  // shade(@darkroom_bg_color, 0.95)
        val classic = DtTokens.load(skin, Variant.DARK, DesktopTheme.DARKTABLE).colors
        assertEquals(Color(0xFF262626), classic.bg)  // @grey_15
        assertEquals(Color(0xFF303030), classic.panel)  // @grey_20
        assertEquals(Color(0xFFE60000), classic.labelRed)  // rgb(230,0,0)
        val dark = DtTokens.load(skin, Variant.DARK, DesktopTheme.ELEGANT_DARK).colors
        assertEquals(Color(0xFF474747), dark.bg)  // @grey_30
        assertEquals(Color(0xFF0028FF), dark.labelBlue)  // rgb(0,40,255)
        val hc = DtTokens.load(skin, Variant.DARK, DesktopTheme.ELEGANT_HIGHCONTRAST).colors
        assertEquals(Color(0xFFF1F1F1), hc.text)  // @grey_95
        // desktop's darktable-icons* themes open their colour twins; anything else desktop's default
        assertEquals(DesktopTheme.DARKTABLE, DesktopTheme.fromKey("darktable-icons"))
        assertEquals(DesktopTheme.ELEGANT_DARKER, DesktopTheme.fromKey("darktable-icons-darker"))
        assertEquals(DesktopTheme.ELEGANT_HIGHCONTRAST, DesktopTheme.fromKey("darktable-icons-highcontrast"))
        assertEquals(DesktopTheme.ELEGANT_GREY, DesktopTheme.fromKey(null))
        assertEquals(DesktopTheme.ELEGANT_GREY, DesktopTheme.fromKey("my-theme"))
    }

    /** Brief P12a: Sumi and Soft: their typefaces, icon weights, layouts and shapes; the older skins keep theirs. */
    @Test
    fun sumiAndSoftLooks() {
        val sumi = DtTokens.load(Skin.SUMI)
        assertEquals(false, sumi.l1.layout)
        assertEquals("thin", sumi.shapes.iconWeight)
        assertEquals("shipporiMincho", sumi.shapes.fontDisplay)
        assertEquals("zenKakuGothic", sumi.shapes.fontBody)
        assertEquals(true, sumi.shapes.sliderThumbRound)
        assertEquals(sumi.colors.accent, sumi.colors.accentPower)
        val soft = DtTokens.load(Skin.SOFT)
        assertEquals(true, soft.l1.layout)
        assertEquals("bold", soft.shapes.iconWeight)
        assertEquals("plusJakarta", soft.shapes.fontBody)
        assertEquals(16.dp, soft.sizes.radiusControl)
        assertEquals(28.dp, soft.sizes.radiusSheet)
        for (s in listOf(Skin.DARKTABLE, Skin.MODERN)) {
            val t = DtTokens.load(s)
            assertEquals("regular", t.shapes.iconWeight)
            assertEquals("system", t.shapes.fontBody)
            assertEquals("system", t.shapes.fontDisplay)
        }
        try { DtTokens.load("""{"font.body": "comic"}"""); fail() } catch (e: TokenException) { /* expected */ }
        try { DtTokens.load("""{"shape.iconWeight": "heavy"}"""); fail() } catch (e: TokenException) { /* expected */ }
        assertEquals(Skin.SUMI, Skin.fromKey("sumi"))
        assertEquals(Skin.SOFT, Skin.fromKey("soft"))
    }

    /** Brief P12a: the setting `theme`: mid grey stays mid grey, follow system picks dark or light. */
    @Test
    fun themeModesPickVariants() {
        assertEquals(Variant.MID, ThemeMode.MID.variant(systemDark = true))
        assertEquals(Variant.MID, ThemeMode.MID.variant(systemDark = false))
        assertEquals(Variant.LIGHT, ThemeMode.SYSTEM.variant(systemDark = false))
        assertEquals(Variant.DARK, ThemeMode.SYSTEM.variant(systemDark = true))
        assertEquals(ThemeMode.MID, ThemeMode.fromKey("mid"))
        for (m in ThemeMode.entries) assertEquals(m, ThemeMode.fromKey(m.key))
        // the older two-argument load is the dark or light variant
        assertEquals(DtTokens.load(Skin.SUMI, Variant.LIGHT).colors.bg, DtTokens.load(Skin.SUMI, light = true).colors.bg)
    }

    /**
     * Brief P12c: the round-3 skins. Their neutral grey (mid) variants share the same greys, with no colour cast, so only
     * the typeface and the small touches tell them apart; each skin turns on its own touches.
     */
    @Test
    fun roundThreeSkins() {
        val skins = listOf(Skin.FILMBOX, Skin.INSTANT, Skin.GRADE)
        for (s in skins) assertEquals(s, Skin.fromKey(s.key))
        val mids = skins.map { DtTokens.load(it, Variant.MID).colors }
        for (m in mids) {
            for (g in listOf(m.bg, m.panel, m.header, m.raised, m.border, m.moduleHeader, m.selected, m.thumbCell))
                assertTrue("neutral grey", g.red == g.green && g.green == g.blue)
            assertEquals(mids[0].bg, m.bg)
            assertEquals(mids[0].panel, m.panel)
            assertEquals(mids[0].text, m.text)
        }
        val fonts = skins.map { DtTokens.load(it).shapes.let { sh -> sh.fontBody to sh.fontDisplay } }
        assertEquals("each skin its own typefaces", 3, fonts.toSet().size)
        assertEquals("instant", DtTokens.load(Skin.INSTANT).shapes.thumbFrame)
        assertTrue(DtTokens.load(Skin.INSTANT).shapes.tabStripe)
        assertEquals("gel", DtTokens.load(Skin.GRADE).shapes.thumbFrame)
        assertTrue(DtTokens.load(Skin.GRADE).shapes.sliderRamp)
        // the older skins keep the plain look
        for (s in listOf(Skin.DARKTABLE, Skin.MODERN, Skin.SUMI, Skin.SOFT)) with(DtTokens.load(s).shapes) {
            assertEquals("none", thumbFrame); assertTrue(!tabStripe); assertTrue(!sliderRamp)
        }
    }
}
