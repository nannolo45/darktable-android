// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Brief ai-tab-parity: desktop's preferences › AI kept by the app (defaults of data/darktableconfig.xml.in, storage)
 * and the repository files read as common/ai_models.c reads them. The JSON below has the shape of darktable-ai's
 * releases-index.json and nightly-5.7.0 versions.json (fetched 13 Dec 2026; two models kept, one entry without a
 * digest and one with a bad id added).
 */
class AiTabParityTest {
    @get:Rule val tmp = TemporaryFolder()

    private val index = """{"schema": 1, "compatible_releases": {"5.6.0": "release-5.6.0", "5.7.0": "nightly-5.7.0", "5.8.0": "release-5.8.0"}}"""
    private val versions = """
        {"schema": 1, "models": {
          "denoise-nind": {"version": "1.0", "name": "denoise nind", "description": "UNet denoiser trained on NIND dataset",
            "task": "denoise", "license": "GPL-3.0", "sha256": "sha256:E5DE1F541A3B429599444E4B99B505BD984F44D7CB9ED1E23D1187BD910EB988", "size": 55008210},
          "mask-object-sam21-small": {"version": "1.1", "task": "mask", "sha256": "sha256:cc06374f8aa59956e1677b71aa735ffb4d6cc99be744e0833012bdf98dad44ea"},
          "no-digest": {"version": "1.0", "task": "mask"},
          "..": {"version": "1.0", "sha256": "sha256:00"}
        }}
    """.trimIndent()

    @Test
    fun desktopDefaults() {
        val p = AiPrefs()
        assertTrue("plugins/ai/auto_check_updates defaults to true", p.autoCheckUpdates)
        assertEquals("auto", p.provider)
        assertEquals(listOf("darktable-org/darktable-ai"), p.repositories())
        assertTrue(p.thirdPartyRepositories.isEmpty())
        // nothing chosen: darktable picks the task's default model; only the provider goes to the engine
        assertEquals(listOf("plugins/ai/provider" to "auto"), p.engineConf())
        assertEquals(listOf("auto", "CPU"), AiPrefs.PROVIDERS)
    }

    @Test
    fun storedAndReadBack() {
        val f = File(tmp.root, "settings.json")
        val s = AppSettings(f)
        assertEquals(AiPrefs(), s.values.value.ai)
        val changed = AiPrefs(autoCheckUpdates = false, thirdPartyRepositories = listOf("someone/models"),
            active = mapOf("mask" to "mask-object-segnext-b2hq", "denoise" to ""), provider = "CPU",
            origins = mapOf("x-model" to "file", "mask-object-segnext-b2hq" to "darktable-org/darktable-ai"))
        s.update { it.copy(ai = changed) }
        assertEquals(changed, AppSettings(f).values.value.ai)
        assertEquals(listOf("darktable-org/darktable-ai", "someone/models"), changed.repositories())
        assertEquals(setOf("plugins/ai/models/active/mask" to "mask-object-segnext-b2hq", "plugins/ai/models/active/denoise" to "",
            "plugins/ai/provider" to "CPU"), changed.engineConf().toSet())
    }

    @Test
    fun malformedStoredValuesAreDropped() {
        val f = File(tmp.root, "settings.json")
        f.writeText("""{"ai_prefs": {"third_party_repositories": ["ok/repo", "not a repo", "ok/repo", "darktable-org/darktable-ai"],
            "provider": "CUDA", "active": {"colorize": "x", "mask": "m"}}}""")
        val p = AppSettings(f).values.value.ai
        assertEquals(listOf("ok/repo"), p.thirdPartyRepositories)
        assertEquals("auto", p.provider)
        assertEquals(mapOf("mask" to "m"), p.active)
        assertTrue(p.autoCheckUpdates)
    }

    @Test
    fun repositoryShapeAsDesktop() {
        assertTrue(AiPrefs.validRepository("darktable-org/darktable-ai"))
        assertTrue(AiPrefs.validRepository("a.b_c-d/e.f"))
        assertFalse(AiPrefs.validRepository("owner"))
        assertFalse(AiPrefs.validRepository("owner/repo/extra"))
        assertFalse(AiPrefs.validRepository("owner/re po"))
        assertFalse(AiPrefs.validRepository("https://github.com/owner/repo"))
    }

    @Test
    fun releaseForThisDarktable() {
        assertEquals("5.7.0", AiRepository.versionPrefix("5.7.0+156~gabcdef-dirty"))
        assertEquals("nightly-5.7.0", AiRepository.releaseTag(index, "5.7.0+1093~g04477d32a0"))
        assertEquals("release-5.6.0", AiRepository.releaseTag(index, "5.6.0"))
        assertNull(AiRepository.releaseTag(index, "5.9.0"))
        assertNull(AiRepository.releaseTag("not json", "5.7.0"))
        assertNull(AiRepository.releaseTag(index, "nightly"))
        // the phone's engine reports the bare pinned commit (shallow submodule, no tags): the pinned line's release
        assertEquals(AiRepository.PINNED_LINE, AiRepository.versionPrefix("f3d0530"))
        assertEquals("release-5.8.0", AiRepository.releaseTag(index, "f3d0530"))
        assertEquals("release-5.8.0", AiRepository.releaseTag(index, "f3d0530-dirty"))
        assertNull(AiRepository.versionPrefix("unknown"))
        assertEquals("https://raw.githubusercontent.com/o/r/HEAD/releases-index.json", AiRepository.indexUrl("o/r"))
        assertEquals("https://github.com/o/r/releases/download/t/versions.json", AiRepository.versionsUrl("o/r", "t"))
        assertEquals("https://github.com/o/r/releases/download/t/m.dtmodel", AiRepository.assetUrl("o/r", "t", "m"))
    }

    @Test
    fun versionsJsonAsDesktopReadsIt() {
        val o = AiRepository.offered(versions)
        assertEquals(listOf("denoise-nind", "mask-object-sam21-small"), o.map { it.id })
        val d = o[0]
        assertEquals("1.0", d.version)
        assertEquals("e5de1f541a3b429599444e4b99b505bd984f44d7cb9ed1e23d1187bd910eb988", d.sha256)
        assertEquals(55_008_210L, d.bytes)
        assertEquals("GPL-3.0", d.licence)
        assertEquals("denoise nind", d.name)
        val m = o[1]
        assertNull(m.name)
        assertEquals(0L, m.bytes)
        assertTrue(AiRepository.offered("{}").isEmpty())
        assertTrue(AiRepository.offered("garbage").isEmpty())
    }

    @Test
    fun versionsCompareAsDesktop() {
        assertEquals(-1, AiRepository.compareVersions("1.0", "1.1"))
        assertEquals(0, AiRepository.compareVersions("1.0", "1"))
        assertEquals(1, AiRepository.compareVersions("2.0", "1.9"))
        assertEquals(-1, AiRepository.compareVersions("1.9", "1.10"))
        assertEquals(-1, AiRepository.compareVersions(null, "0.1"))
    }

    @Test
    fun updateOnlyFromTheModelsOwnRepository() {
        val sam = AiRepository.offered(versions).first { it.id == "mask-object-sam21-small" }
        val official = AiPrefs.OFFICIAL_REPOSITORY
        assertTrue(AiRepository.hasUpdate("1.0", official, official, sam))
        assertTrue("no record: the official repository", AiRepository.hasUpdate("1.0", null, official, sam))
        assertFalse(AiRepository.hasUpdate("1.1", official, official, sam))
        assertFalse(AiRepository.hasUpdate("1.2", official, official, sam))
        assertFalse("another repository's versions.json speaks only for itself", AiRepository.hasUpdate("1.0", "someone/models", official, sam))
        assertFalse("a model imported from a file has no repository to go back to", AiRepository.hasUpdate("1.0", AiPrefs.ORIGIN_FILE, official, sam))
        assertFalse(AiRepository.hasUpdate("1.0", official, official, null))
    }
}
