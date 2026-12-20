// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import app.dtandroid.darkroom.speed.OpenClLibraries
import app.dtandroid.darkroom.speed.PhoneProfile

/**
 * Brief P13c-1: the phone as the setup's "your phone" step reads it. Every part that cannot be read stays at a safe
 * value (0 bytes, no GPU driver) rather than stopping the setup. Reads files and loads the OpenCL library: call it off
 * the main thread.
 */
object PhoneProbe {
    fun read(ctx: Context): PhoneProfile {
        val app = ctx.applicationContext
        val total = runCatching {
            val am = app.getSystemService(ActivityManager::class.java)
            ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem
        }.getOrDefault(0L)
        val free = runCatching { StatFs(app.filesDir.path).availableBytes }.getOrDefault(0L)
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } else null
        val power = runCatching { app.getSystemService(PowerManager::class.java).isPowerSaveMode }.getOrDefault(false)
        // the same tries as the GPU switch makes before darktable starts its OpenCL (no engine needed)
        val driver = runCatching { OpenClLibraries({ System.loadLibrary(it) }).probe().preferred.isNotEmpty() }.getOrDefault(false)
        return PhoneProfile(
            totalRam = total,
            cores = Runtime.getRuntime().availableProcessors(),
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "?",
            soc = soc,
            freeBytes = free,
            smallestWidthDp = app.resources.configuration.smallestScreenWidthDp,
            powerSave = power,
            gpuDriver = driver,
        )
    }
}
