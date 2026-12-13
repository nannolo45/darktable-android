// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import androidx.compose.ui.Alignment
import app.dtandroid.darkroom.ui.infoLineText
import app.dtandroid.darkroom.ui.topInfoLine
import app.dtandroid.engine.api.Exif
import app.dtandroid.engine.api.ImageClass
import app.dtandroid.engine.api.ImageInfo
import app.dtandroid.engine.api.Preset
import app.dtandroid.engine.api.PresetMatch
import app.dtandroid.engine.api.PresetRange
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief X8b: desktop's choices the phone had fixed or merged, with desktop's defaults (darktableconfig.xml.in, gui/gtk.c),
 * stored under their darktablerc keys; how modules open (single, group only); the font points; the five info line
 * positions; the presets tab's columns and search.
 */
class X8bPreferencesRecheckTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun defaultsAreDesktops() {
        val d = DesktopPrefs()
        assertTrue("gui/gtk.c: use_system_font is on when never set", d.useSystemFont)
        assertEquals(12f, d.fontSize)
        assertTrue(d.diskBackend)
        assertFalse(d.diskBackendFull)
        assertFalse(d.utilitySingle)
        assertFalse(d.utilityScroll)
        assertTrue(d.singleModule)
        assertTrue(d.singleModuleGroupOnly)
        assertFalse(d.activateExpand)
        assertTrue(d.scrollToModule)
        assertTrue(d.loadingScreen)
        assertEquals("default", d.openclProfile)
        assertFalse(d.openclFast)
        assertFalse(d.runCrawlerOnStart)
        assertEquals(listOf("default", "multiple GPUs", "very fast GPU"), OpenclProfile.CHOICES)
    }

    @Test fun storedUnderDarktableKeysAndReadBack() {
        val f = File(tmp.root, "app.json")
        val changed = DesktopPrefs(useSystemFont = false, fontSize = 14.2f, diskBackend = false, diskBackendFull = true,
            utilitySingle = true, utilityScroll = true, singleModule = false, singleModuleGroupOnly = false, activateExpand = true,
            scrollToModule = false, loadingScreen = false, openclProfile = "very fast GPU", openclFast = true, runCrawlerOnStart = true,
            infoPosition = InfoLinePosition.TOP_CENTER)
        AppSettings(f).update { it.copy(desktop = changed) }
        assertEquals(changed, AppSettings(f).values.value.desktop)
        val text = f.readText()
        for (k in listOf("\"use_system_font\":false", "\"font_size\":14.2", "\"cache_disk_backend\":false", "\"cache_disk_backend_full\":true",
                         "\"lighttable/ui/single_module\":true", "\"lighttable/ui/scroll_to_module\":true", "\"darkroom/ui/single_module\":false",
                         "\"darkroom/ui/single_module_group_only\":false", "\"darkroom/ui/activate_expand\":true",
                         "\"darkroom/ui/scroll_to_module\":false", "\"darkroom/ui/loading_screen\":false",
                         "\"opencl_scheduling_profile\":\"very fast GPU\"", "\"opencl_fast\":\"true\"", "\"run_crawler_on_start\":true",
                         "\"plugins/darkroom/image_infos_position\":\"top center\""))
            assertTrue("$k in $text", text.contains(k))
        val conf = changed.engineConf().toMap()
        assertEquals("very fast GPU", conf["opencl_scheduling_profile"])
        assertEquals("true", conf["opencl_fast"])
    }

    @Test fun unknownValuesFallBack() {
        val d = DesktopPrefs.fromJson(JsonObject(mapOf(
            DesktopPrefs.OPENCL_PROFILE to JsonPrimitive("fastest"),
            DesktopPrefs.FONT_SIZE to JsonPrimitive(25.0), // desktop reads above 20 as 12
            DesktopPrefs.SINGLE to JsonPrimitive("sometimes"),
        )))
        assertEquals("default", d.openclProfile)
        assertEquals(12f, d.fontSize)
        assertTrue(d.singleModule)
        assertEquals(5f, FontPoints.read(5f))
        assertEquals(12f, FontPoints.read(4.8f))
        assertEquals(12f, FontPoints.read(null))
    }

    @Test fun infoLineHasDesktopsFivePositions() {
        assertEquals(listOf("top left", "top right", "top center", "bottom", "hidden"), InfoLinePosition.entries.map { it.key })
        assertEquals(InfoLinePosition.BOTTOM, DesktopPrefs().infoPosition)
        for (p in InfoLinePosition.entries) assertEquals(p, InfoLinePosition.fromKey(p.key))
        assertEquals(setOf(InfoLinePosition.TOP_LEFT, InfoLinePosition.TOP_RIGHT, InfoLinePosition.TOP_CENTER), InfoLinePosition.entries.filter { it.top }.toSet())
    }

    @Test fun infoLineAtTheTopOrUnderThePhoto() {
        val e = Exif("Canon", "EOS 40D", "EF 50mm f/1.8", 200.0, 1.8, 0.004, 50.0, "2024:05:18 10:07:00")
        val info = ImageInfo(width = 3000, height = 2000, rawWidth = 3888, rawHeight = 2592, imageClass = ImageClass.BAYER,
            readOnly = false, exif = e, rating = 3, colorLabels = emptyList())
        val s = DarkroomState(info = info)
        val d = DesktopPrefs(infoPattern = "ISO \$(EXIF.ISO)")
        assertEquals("ISO 200", infoLineText(s, d))
        assertNull(topInfoLine(s, d))
        assertEquals("ISO 200" to Alignment.TopStart, topInfoLine(s, d.copy(infoPosition = InfoLinePosition.TOP_LEFT)))
        assertEquals("ISO 200" to Alignment.TopEnd, topInfoLine(s, d.copy(infoPosition = InfoLinePosition.TOP_RIGHT)))
        assertEquals("ISO 200" to Alignment.TopCenter, topInfoLine(s, d.copy(infoPosition = InfoLinePosition.TOP_CENTER)))
        assertEquals("not under the photo when at the top", "", infoLineText(s, d.copy(infoPosition = InfoLinePosition.TOP_CENTER)))
        assertEquals("", infoLineText(s, d.copy(infoPosition = InfoLinePosition.HIDDEN)))
        assertNull(topInfoLine(s, d.copy(infoPosition = InfoLinePosition.HIDDEN)))
    }

    @Test fun fontPoints() {
        assertEquals(1f, FontPoints.scale(false, 12f, 1.3f), 0f)
        assertEquals(1.5f, FontPoints.scale(false, 18f, 1.3f), 1e-6f)
        assertEquals("the system's size with the switch on", 1.3f, FontPoints.scale(true, 18f, 1.3f), 0f)
        assertEquals(14.2f, FontPoints.parse("14,2")!!, 1e-4f)
        assertEquals(14.2f, FontPoints.parse("14.25")!!, 1e-4f)
        assertEquals(30f, FontPoints.parse("30")!!, 0f)
        assertNull(FontPoints.parse("4.9"))
        assertNull(FontPoints.parse("31"))
        assertNull(FontPoints.parse("big"))
    }

    private val a = InstanceKey("exposure", 0)
    private val b = InstanceKey("colorbalancergb", 0)
    private val other = InstanceKey("lens", 0)
    private val group = setOf(a, b)

    @Test fun singleModuleOnClosesTheOthersOfTheGroup() {
        // a open, lens (another group) open too
        val now = ModuleExpand.Open(a, setOf(other))
        val r = ModuleExpand.toggle(now, b, single = true, groupOnly = true) { it in group }
        assertEquals(b, r.focused)
        assertEquals("only the group's modules close", setOf(other), r.also)
        val all = ModuleExpand.toggle(now, b, single = true, groupOnly = false) { it in group }
        assertEquals(ModuleExpand.Open(b, emptySet()), all)
    }

    @Test fun singleModuleOffKeepsEveryModuleOpen() {
        val r = ModuleExpand.toggle(ModuleExpand.Open(a, emptySet()), b, single = false, groupOnly = true) { it in group }
        assertEquals(ModuleExpand.Open(b, setOf(a)), r)
        // closing the focused one leaves the others open, without focus
        assertEquals(ModuleExpand.Open(null, setOf(a)), ModuleExpand.toggle(r, b, single = false, groupOnly = true) { true })
        // closing one that is open without focus keeps the focus where it is
        assertEquals(ModuleExpand.Open(b, emptySet()), ModuleExpand.toggle(r, a, single = false, groupOnly = true) { true })
    }

    @Test fun utilityModules() {
        assertEquals(setOf(1, 2), ModuleExpand.toggleUtility(setOf(1), 2, single = false))
        assertEquals(setOf(2), ModuleExpand.toggleUtility(setOf(1), 2, single = true))
        assertEquals(emptySet<Int>(), ModuleExpand.toggleUtility(setOf(2), 2, single = true))
    }

    private fun preset(name: String, builtin: Boolean = false, auto: Boolean = false, filter: Boolean = false, match: PresetMatch = PresetMatch()) =
        Preset(name, "", builtin, 1, true, true, auto, filter, match, null, null, null)

    @Test fun presetsTabColumnsAndSearch() {
        assertEquals(List(7) { "" }, PresetsManager.columns(preset("plain")))
        val m = PresetMatch(model = "EOS 40D", maker = "Canon", iso = PresetRange(100.0, 800.0), exposure = PresetRange(0.004, 1.0),
            aperture = PresetRange(1.8, 8.0))
        val cols = PresetsManager.columns(preset("auto", auto = true, match = m))
        assertEquals(listOf("EOS 40D", "Canon", "", "100 – 800", "1/250 – 1", "f/1.8 – f/8", ""), cols)
        val entries = listOf(
            PresetsManager.Entry("exposure", "exposure", preset("bright")),
            PresetsManager.Entry("colorbalancergb", "color balance rgb", preset("basic colorfulness", builtin = true)),
            PresetsManager.Entry("denoiseprofile", "denoise (profiled)", preset("canon", auto = true, match = m)),
        )
        assertEquals(entries, PresetsManager.filter(entries, "  "))
        assertEquals(listOf("bright"), PresetsManager.filter(entries, "BRIGHT").map { it.preset.name })
        assertEquals("by module", listOf("basic colorfulness"), PresetsManager.filter(entries, "balance").map { it.preset.name })
        assertEquals("by a column", listOf("canon"), PresetsManager.filter(entries, "eos 40").map { it.preset.name })
    }
}
