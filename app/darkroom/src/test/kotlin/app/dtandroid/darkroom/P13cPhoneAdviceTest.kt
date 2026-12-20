// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import app.dtandroid.darkroom.speed.Advice
import app.dtandroid.darkroom.speed.GpuAdvice
import app.dtandroid.darkroom.speed.PhoneAdvice
import app.dtandroid.darkroom.speed.PhoneProfile
import app.dtandroid.darkroom.speed.PhoneSetting
import app.dtandroid.darkroom.speed.ProcessingResources
import app.dtandroid.darkroom.speed.ProcessingResources.Choice
import app.dtandroid.darkroom.speed.ProcessingResources.RamClass
import app.dtandroid.darkroom.ui.ProcessingUi
import app.dtandroid.darkroom.ui.SetupActions
import app.dtandroid.darkroom.ui.SetupGpu
import app.dtandroid.darkroom.ui.SetupUi
import app.dtandroid.darkroom.ui.setupActionsOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Brief P13c-1: the "your phone" step's recommendations, every class and boundary. */
class P13cPhoneAdviceTest {
    private val gib = 1L shl 30

    private fun phone(ram: Long = 12 * gib, free: Long = 64 * gib, driver: Boolean = true, sw: Int = 390, powerSave: Boolean = false) =
        PhoneProfile(ram, 8, "arm64-v8a", "SM8550", free, sw, powerSave, driver)

    private fun advice(p: PhoneProfile, prefs: AppPrefs = AppPrefs(), proc: ProcessingUi = ProcessingUi()) = PhoneAdvice.recommend(p, prefs, proc)

    @Test fun memoryDefaultForEveryClassAndSmallBelowThreeAndAHalfGib() {
        val small = 7 * gib / 2
        assertEquals(Choice.LESS, PhoneAdvice.memory(small - 1))
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(small))
        assertEquals(Choice.LESS, PhoneAdvice.memory(0))
        // a 4 GB phone reports about 3.6 GiB: small class, default
        val fourGb = 3_860_000_000L
        assertEquals(RamClass.SMALL, ProcessingResources.ramClass(fourGb))
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(fourGb))
        // a 3 GB phone reports about 2.8 GiB: small
        assertEquals(Choice.LESS, PhoneAdvice.memory(3_000_000_000L))
        // medium and large classes, at their lower edges: default
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(ProcessingResources.MEDIUM_FROM_BYTES))
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(ProcessingResources.MEDIUM_FROM_BYTES - 1))
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(ProcessingResources.LARGE_FROM_BYTES))
        assertEquals(Choice.NORMAL, PhoneAdvice.memory(16 * gib))
    }

    @Test fun thumbnailCacheByFreeSpaceAtEveryBoundary() {
        assertEquals(1024, PhoneAdvice.thumbnailCacheMb(32 * gib))
        assertEquals(1024, PhoneAdvice.thumbnailCacheMb(500 * gib))
        assertEquals(512, PhoneAdvice.thumbnailCacheMb(32 * gib - 1))
        assertEquals(512, PhoneAdvice.thumbnailCacheMb(8 * gib))
        assertEquals(256, PhoneAdvice.thumbnailCacheMb(8 * gib - 1))
        assertEquals(256, PhoneAdvice.thumbnailCacheMb(2 * gib))
        assertEquals(128, PhoneAdvice.thumbnailCacheMb(2 * gib - 1))
        assertEquals(128, PhoneAdvice.thumbnailCacheMb(0))
        // every recommendation is a size the settings offer; 512 is the default
        for (free in listOf(0L, 2 * gib, 8 * gib, 32 * gib)) assertTrue(PhoneAdvice.thumbnailCacheMb(free) in AppPrefs.THUMBNAIL_CACHE_CHOICES_MB)
        assertEquals(AppPrefs.THUMBNAIL_CACHE_DEFAULT_MB, PhoneAdvice.thumbnailCacheMb(8 * gib))
    }

    @Test fun gpuStates() {
        assertEquals(GpuAdvice.NO_DRIVER, PhoneAdvice.gpu(false, ProcessingUi(gpu = true)))
        assertEquals(GpuAdvice.TEST, PhoneAdvice.gpu(true, ProcessingUi()))
        assertEquals(GpuAdvice.TESTING, PhoneAdvice.gpu(true, ProcessingUi(gpuBusy = "rendering on the GPU")))
        assertEquals(GpuAdvice.ON, PhoneAdvice.gpu(true, ProcessingUi(gpu = true, gpuNote = "GPU on")))
        assertEquals(GpuAdvice.SLOWER, PhoneAdvice.gpu(true, ProcessingUi(gpuNote = "GPU off: slower", gpuSlower = "slower")))
        assertEquals(GpuAdvice.OFF, PhoneAdvice.gpu(true, ProcessingUi(gpuNote = "GPU off: the pictures differ")))
        // only a driver never tested asks for something
        for (s in GpuAdvice.entries) assertEquals(s != GpuAdvice.TEST, Advice.Gpu(s, 0).matches)
    }

    @Test fun recommendationsAndWhetherTheyMatch() {
        // a 12 GB phone with 64 GB free and a driver, fresh settings: memory as recommended, cache and GPU not
        val a = advice(phone())
        assertEquals(listOf(PhoneSetting.MEMORY, PhoneSetting.THUMBNAIL_CACHE, PhoneSetting.GPU), a.map { it.setting })
        val mem = a[0] as Advice.Memory
        assertEquals(Choice.NORMAL, mem.recommended); assertTrue(mem.matches); assertEquals(R.string.phone_memory_why_default, mem.why)
        val cache = a[1] as Advice.ThumbnailCache
        assertEquals(1024, cache.recommendedMb); assertEquals(512, cache.currentMb); assertFalse(cache.matches)
        assertEquals(R.string.phone_cache_why_1024, cache.why)
        assertEquals(GpuAdvice.TEST, (a[2] as Advice.Gpu).state)

        // a 3 GB phone, 1 GB free, no driver, "large" chosen: small, 128 MB, not available
        val b = advice(phone(ram = 3_000_000_000L, free = gib, driver = false), AppPrefs(thumbnailCacheMb = 128), ProcessingUi(memory = Choice.MORE))
        val bm = b[0] as Advice.Memory
        assertEquals(Choice.LESS, bm.recommended); assertFalse(bm.matches); assertEquals(R.string.phone_memory_why_small, bm.why)
        assertTrue((b[1] as Advice.ThumbnailCache).matches)
        assertEquals(R.string.phone_cache_why_128, b[1].why)
        assertEquals(GpuAdvice.NO_DRIVER, (b[2] as Advice.Gpu).state); assertTrue(b[2].matches)
        assertEquals(R.string.phone_gpu_why_none, b[2].why)
    }

    @Test fun darktablesShareOfTheMemory() {
        // 12 GB phone, default: 384/1024 of 11 GiB (about 4.1 GiB)
        val big = 11L * gib
        assertEquals(big / 1024 * 384, PhoneAdvice.darktableBytes(big, Choice.NORMAL))
        // below 8 GB darktable counts 1 GB less: a 6 GB phone (5.6 GiB) default plans with 256/1024 of 4.6 GiB
        val six = 56L * gib / 10
        assertEquals((six - gib) / 1024 * 256, PhoneAdvice.darktableBytes(six, Choice.NORMAL))
        // never less than 512 MB, never more than the phone has
        assertEquals(512L shl 20, PhoneAdvice.darktableBytes(2 * gib, Choice.LESS))
        assertEquals(256L shl 20, PhoneAdvice.darktableBytes(256L shl 20, Choice.LESS))
        // more memory chosen, more for darktable
        assertTrue(PhoneAdvice.darktableBytes(big, Choice.MORE) > PhoneAdvice.darktableBytes(big, Choice.NORMAL))
        assertTrue(PhoneAdvice.darktableBytes(big, Choice.NORMAL) > PhoneAdvice.darktableBytes(big, Choice.LESS))
    }

    @Test fun phoneOrTablet() {
        assertFalse(phone(sw = 599).tablet)
        assertTrue(phone(sw = 600).tablet)
    }

    @Test fun setupGpuState() {
        assertEquals(SetupGpu.UNAVAILABLE, SetupGpu.of(phone(driver = false), ProcessingUi()))
        assertEquals(SetupGpu.ON, SetupGpu.of(phone(), ProcessingUi(gpu = true)))
        assertEquals(SetupGpu.OFF, SetupGpu.of(phone(), ProcessingUi()))
        // the phone not read yet: what the processing settings say
        assertEquals(SetupGpu.ON, SetupGpu.of(null, ProcessingUi(gpu = true)))
        assertEquals(SetupGpu.OFF, SetupGpu.of(null, ProcessingUi()))
    }

    @Test fun useTheRecommendedSettingsAppliesEveryOneNotFollowed() {
        val settings = AppSettings(null)
        var memory: Choice? = null
        var tests = 0
        val a = setupActionsOn(settings, L1Store(), TutorialStore(null), SetupActions(onMemory = { memory = it }, onGpuTest = { tests++ }))
        val small = phone(ram = 3_000_000_000L, free = 3 * gib)
        val ui = SetupUi(prefs = settings.values.value, phone = small, processing = ProcessingUi(memory = Choice.NORMAL))
        a.useRecommended(ui.advice)
        assertEquals(Choice.LESS, memory)
        assertEquals(256, settings.values.value.thumbnailCacheMb)
        assertEquals(1, tests)

        // everything as recommended: nothing is called
        memory = null; tests = 0
        val done = SetupUi(prefs = settings.values.value, phone = small, processing = ProcessingUi(memory = Choice.LESS, gpu = true))
        assertTrue(done.advice.all { it.matches })
        a.useRecommended(done.advice)
        assertEquals(null, memory); assertEquals(0, tests)
        // the phone not read yet: no advice
        assertTrue(SetupUi().advice.isEmpty())
    }
}
