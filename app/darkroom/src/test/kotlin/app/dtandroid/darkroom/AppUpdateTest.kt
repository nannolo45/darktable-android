// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner, 20 Dec 2026: which GitHub build the app offers as its update. */
class AppUpdateTest {
    private fun sha(c: Char) = c.toString().repeat(40)
    private val main = listOf(
        AppUpdate.Commit(sha('e'), "newest, still building", "2026-12-20T10:00:00Z"),
        AppUpdate.Commit(sha('d'), "fix the export", "2026-12-19T16:25:46Z"),
        AppUpdate.Commit(sha('c'), "styles panel", "2026-12-18T09:00:00Z"),
        AppUpdate.Commit(sha('b'), "older", "2026-12-17T09:00:00Z"),
    )
    private val built = setOf(sha('d'), sha('c'), sha('b'))
    private val asked = mutableListOf<String>()
    private fun apk(c: AppUpdate.Commit): AppUpdate.Apk? {
        asked += c.sha
        return if (c.sha in built) AppUpdate.Apk("https://example/${c.sha.take(12)}.apk", 123) else null
    }

    @Test
    fun versionNames() {
        assertEquals(AppUpdate.Build("a0bf132e5ea5", plain = false, noAi = false), AppUpdate.build("dt-android-a0bf132e5ea5"))
        assertEquals(AppUpdate.Build("a0bf132e5ea5", plain = true, noAi = false), AppUpdate.build("dt-android-a0bf132e5ea5-plain"))
        assertEquals(AppUpdate.Build("a0bf132e5ea5", plain = true, noAi = true), AppUpdate.build("dt-android-a0bf132e5ea5-noai-plain"))
        assertNull(AppUpdate.build("engine-local"))
        assertNull(AppUpdate.build("engine-local-plain"))
        assertNull(AppUpdate.build(null))
        assertEquals("dt-android-a0bf132e5ea5", AppUpdate.tag("a0bf132e5ea56e25b50ca2ce9346971ea40bb6c2"))
        assertEquals("darktable-arm64-v8a.apk", AppUpdate.apkName(plain = true))
        assertEquals("dt-android-arm64-v8a.apk", AppUpdate.apkName(plain = false))
    }

    @Test
    fun olderBuildGetsNewestBuiltCommit() {
        val o = AppUpdate.pick(AppUpdate.build("dt-android-" + sha('b').take(12)), main, ::apk)!!
        assertEquals(sha('d').take(12), o.sha12)
        assertEquals("fix the export", o.title)
        assertEquals(3, o.behind)
        // the newest commit has no APK yet: skipped; nothing older than the answer was asked
        assertEquals(listOf(sha('e'), sha('d')), asked)
    }

    @Test
    fun newestBuiltIsUpToDate() {
        assertNull(AppUpdate.pick(AppUpdate.build("dt-android-" + sha('d').take(12)), main, ::apk))
        // a build of the newest commit (its own release not seen yet) is up to date too
        asked.clear()
        assertNull(AppUpdate.pick(AppUpdate.build("dt-android-" + sha('e').take(12)), main, ::apk))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun branchOrLocalBuildGetsNewest() {
        val branch = AppUpdate.pick(AppUpdate.build("dt-android-0123456789ab"), main, ::apk)!!
        assertEquals(sha('d').take(12), branch.sha12)
        assertNull(branch.behind)
        assertEquals(sha('d').take(12), AppUpdate.pick(null, main, ::apk)!!.sha12)
    }

    @Test
    fun nothingBuilt() {
        assertNull(AppUpdate.pick(null, main) { null })
        assertNull(AppUpdate.pick(null, emptyList()) { error("not asked") })
    }

    @Test
    fun days() {
        assertEquals("2026-12-19", AppUpdate.day("2026-12-19T16:25:46Z"))
        assertEquals("soon", AppUpdate.day("soon"))
        assertFalse(AppUpdate.day("2026-12-19T16:25:46Z").contains("T"))
    }
}
