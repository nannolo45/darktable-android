// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.speed

import app.dtandroid.darkroom.AppPrefs
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.ui.ProcessingUi

/**
 * Brief P13c-1: what the setup's "your phone" page reads from the phone. The app fills it from Android (app-engine's
 * PhoneProbe); tests give made-up phones.
 *
 * [totalRam]: `ActivityManager.MemoryInfo.totalMem` (bytes; a little below the memory printed on the box). [cores]:
 * `Runtime.availableProcessors()`. [abi]: `Build.SUPPORTED_ABIS[0]`. [soc]: `Build.SOC_MODEL` (Android 12 and later;
 * null before, or when the maker leaves it "unknown"). [freeBytes]: free bytes where the app keeps its files (`StatFs`).
 * [smallestWidthDp]: the screen's smallest width. [powerSave]: battery saver is on. [gpuDriver]: an OpenCL library could
 * be loaded ([OpenClLibraries.probe]: no engine needed).
 */
data class PhoneProfile(
    val totalRam: Long,
    val cores: Int,
    val abi: String,
    val soc: String?,
    val freeBytes: Long,
    val smallestWidthDp: Int,
    val powerSave: Boolean,
    val gpuDriver: Boolean,
) {
    val ramClass: ProcessingResources.RamClass get() = ProcessingResources.ramClass(totalRam)

    /** Android's own line between phones and tablets (`sw600dp`) */
    val tablet: Boolean get() = smallestWidthDp >= PhoneAdvice.TABLET_FROM_DP
}

/** The settings the "your phone" page recommends a value for. */
enum class PhoneSetting { MEMORY, THUMBNAIL_CACHE, GPU }

/** What the GPU row says: no driver, a driver never tested, a test running, or the test's result. */
enum class GpuAdvice { NO_DRIVER, TEST, TESTING, ON, SLOWER, OFF }

/**
 * One recommendation: the [setting], its recommended and present values, whether they agree ([matches]: the row shows
 * "recommended ✓" and "use the recommended settings" leaves it), and [why], the string resource that says why.
 */
sealed class Advice {
    abstract val setting: PhoneSetting
    abstract val matches: Boolean
    abstract val why: Int

    /** darktable resources (settings › editing): applies at the next start of the app */
    data class Memory(val recommended: ProcessingResources.Choice, val current: ProcessingResources.Choice, override val why: Int) : Advice() {
        override val setting get() = PhoneSetting.MEMORY
        override val matches get() = recommended == current
    }

    /** the thumbnail cache's size (settings › library), from the free space */
    data class ThumbnailCache(val recommendedMb: Int, val currentMb: Int, override val why: Int) : Advice() {
        override val setting get() = PhoneSetting.THUMBNAIL_CACHE
        override val matches get() = recommendedMb == currentMb
    }

    /** the GPU: [state] [GpuAdvice.TEST] is the only one with something to do (the test, as settings' switch runs it) */
    data class Gpu(val state: GpuAdvice, override val why: Int) : Advice() {
        override val setting get() = PhoneSetting.GPU
        override val matches get() = state != GpuAdvice.TEST
    }
}

/**
 * Brief P13c-1: the recommendations of the "your phone" page, from the phone ([PhoneProfile]), the app's settings
 * ([AppPrefs]) and the processing settings with the GPU's state ([ProcessingUi]). Plain Kotlin; every threshold is a
 * constant here and unit-tested.
 *
 * The brief's "performance preferences" row is not here: none of the desktop preferences the phone carries trades
 * quality for speed (docs/inventory/preferences-mapping.md: "demosaicing for zoomed-out darkroom" and a "prefer
 * performance over quality" are not preferences of the pinned darktable), and no new engine setting is added.
 */
object PhoneAdvice {
    private const val GIB = 1L shl 30
    private const val MIB = 1L shl 20

    /** Below this total memory (as Android reports it: a 4 GB phone reports about 3.6 GiB, a 3 GB phone about 2.8) "small" is recommended. */
    const val SMALL_MEMORY_BELOW = 7L * GIB / 2

    /** Free space from which each thumbnail cache size is recommended (the largest that applies), and the size below the last. */
    const val CACHE_1024_FROM = 32L * GIB
    const val CACHE_512_FROM = 8L * GIB
    const val CACHE_256_FROM = 2L * GIB
    const val CACHE_SMALLEST_MB = 128

    /** Android's line between phones and tablets */
    const val TABLET_FROM_DP = 600

    /** darktable counts the memory less 1 GB on machines below 8 GB, and plans with at least 512 MB (common/darktable.c) */
    private const val COUNT_LESS_BELOW = 8L * GIB
    private const val COUNT_LESS = GIB
    private const val FLOOR = 512L * MIB

    fun memory(totalRam: Long): ProcessingResources.Choice =
        if (totalRam < SMALL_MEMORY_BELOW) ProcessingResources.Choice.LESS else ProcessingResources.Choice.NORMAL

    fun thumbnailCacheMb(freeBytes: Long): Int = when {
        freeBytes >= CACHE_1024_FROM -> 1024
        freeBytes >= CACHE_512_FROM -> 512
        freeBytes >= CACHE_256_FROM -> 256
        else -> CACHE_SMALLEST_MB
    }

    fun gpu(driver: Boolean, processing: ProcessingUi): GpuAdvice = when {
        !driver -> GpuAdvice.NO_DRIVER
        processing.busy -> GpuAdvice.TESTING
        processing.gpu -> GpuAdvice.ON
        processing.gpuSlower != null -> GpuAdvice.SLOWER
        processing.gpuNote != null -> GpuAdvice.OFF
        else -> GpuAdvice.TEST
    }

    fun recommend(profile: PhoneProfile, prefs: AppPrefs, processing: ProcessingUi): List<Advice> {
        val mem = memory(profile.totalRam)
        val cache = thumbnailCacheMb(profile.freeBytes)
        val gpu = gpu(profile.gpuDriver, processing)
        return listOf(
            Advice.Memory(mem, processing.memory,
                if (mem == ProcessingResources.Choice.LESS) R.string.phone_memory_why_small else R.string.phone_memory_why_default),
            Advice.ThumbnailCache(cache, prefs.thumbnailCacheMb, when (cache) {
                1024 -> R.string.phone_cache_why_1024
                512 -> R.string.phone_cache_why_512
                256 -> R.string.phone_cache_why_256
                else -> R.string.phone_cache_why_128
            }),
            Advice.Gpu(gpu, when (gpu) {
                GpuAdvice.NO_DRIVER -> R.string.phone_gpu_why_none
                GpuAdvice.TEST -> R.string.phone_gpu_why_test
                GpuAdvice.TESTING -> R.string.phone_gpu_why_testing
                GpuAdvice.ON -> R.string.phone_gpu_why_on
                GpuAdvice.SLOWER -> R.string.phone_gpu_why_slower
                GpuAdvice.OFF -> R.string.phone_gpu_why_off
            }),
        )
    }

    /**
     * About how much memory darktable plans with on a phone with [totalRam] and the choice [choice]: the first of the
     * plan's four resource numbers ([ProcessingResources.plan]) in 1024ths of the memory darktable counts, at least 512 MB.
     */
    fun darktableBytes(totalRam: Long, choice: ProcessingResources.Choice): Long {
        val share = ProcessingResources.plan(totalRam, choice).options.resourceValues?.split(' ')?.firstOrNull()?.toLongOrNull() ?: 0L
        val counted = (if (totalRam < COUNT_LESS_BELOW) totalRam - COUNT_LESS else totalRam).coerceAtLeast(0L)
        return maxOf(FLOOR, counted / 1024 * share).coerceAtMost(totalRam.coerceAtLeast(0L))
    }
}
