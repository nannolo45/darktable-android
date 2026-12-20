// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.speed

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest

/**
 * Brief P4b: the fixed photo of "measure speed" and of the GPU check: `images/mire1.cr2` of darktable's public test set
 * (darktable-org/darktable-tests, the commit the CI tests use, tools/engine-test/darktable-tests.pin), the same RAW the
 * emulator and bridge tests render. Fetched once into the app's own storage when the owner asks for it, checked by size
 * and SHA-256, never sent anywhere.
 */
class TestRaw(private val dir: File, private val url: String = URL_MIRE1,
              /** brief P13c-2: which file: the test photo (default) or the walk's sample photo ([SAMPLE]) */
              private val spec: Spec = MIRE1,
              private val open: (String) -> InputStream = { URL(it).openStream() }) {
    /** A fixed file: its name here, its exact size and SHA-256, and what it is called in a message. */
    class Spec(val name: String, val size: Long, val sha256: String, val what: String)

    val file: File get() = File(dir, spec.name)

    /** The file is there and is the right one (size only: the hash was checked when it was fetched). */
    fun present(): Boolean = file.isFile && file.length() == spec.size

    /** Fetch it unless present; throws [IOException] with a plain reason. */
    fun ensure(progress: (Long) -> Unit = {}): File {
        if (present()) return file
        dir.mkdirs()
        val part = File(dir, "${spec.name}.part")
        part.delete()
        val md = MessageDigest.getInstance("SHA-256")
        try {
            open(url).use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var n = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r); md.update(buf, 0, r)
                        n += r
                        if (n > spec.size) throw IOException("${spec.what} is larger than expected")
                        progress(n)
                    }
                }
            }
        } catch (e: IOException) {
            part.delete()
            throw IOException("${spec.what} could not be fetched: ${e.message}", e)
        }
        val hex = md.digest().joinToString("") { "%02x".format(it) }
        if (part.length() != spec.size || hex != spec.sha256) {
            val got = part.length()
            part.delete()
            throw IOException("the fetched ${spec.what.removePrefix("the ")} is not the expected file ($got bytes, SHA-256 $hex)")
        }
        if (!part.renameTo(file)) throw IOException("${spec.what} could not be stored")
        return file
    }

    companion object {
        const val NAME = "mire1.cr2"
        const val SIZE = 15_855_600L
        const val SHA256 = "578dc1b45add995be167802f9f874a95de3113d2f133cc86d2cf931448f76f3f"
        /** darktable-tests at the pinned commit 4404dec2013aeaae2148d1a84708997b360100ae */
        const val URL_MIRE1 = "https://raw.githubusercontent.com/darktable-org/darktable-tests/4404dec2013aeaae2148d1a84708997b360100ae/images/mire1.cr2"
        val MIRE1 = Spec(NAME, SIZE, SHA256, "the test photo")

        /**
         * Brief P13c-2: the walk's sample photo, the CC0 raw of the setup's tone mapper samples (docs/credits/tone-samples.md:
         * raw.pixls.us file 3570, Fujifilm X-A10, "Creative Commons 0 - Public Domain").
         */
        const val SAMPLE_NAME = "DSCF8207.RAF"
        const val SAMPLE_SIZE = 24_745_392L
        const val SAMPLE_SHA256 = "05309c5434500cc53d5782072cc0dcdd947d2f0a34f0ddcd4656c82cc7803272"
        const val URL_SAMPLE = "https://raw.pixls.us/getfile.php/3570/nice/Fujifilm%20-%20X-A10%20-%2012bit%2012bit%20uncompressed%20(3:2).RAF"
        val SAMPLE = Spec(SAMPLE_NAME, SAMPLE_SIZE, SAMPLE_SHA256, "the sample photo")

        /** The walk's sample photo in [dir] (the app's own folder of copied photos). */
        fun sample(dir: File, open: (String) -> InputStream = ::httpOpen) = TestRaw(dir, URL_SAMPLE, SAMPLE, open)

        /** An HTTPS download with time limits and a plain client name (some file sites refuse Java's default one). */
        fun httpOpen(url: String): InputStream {
            val c = URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "dt-android")
            if (c.responseCode !in 200..299) { c.disconnect(); throw IOException("HTTP ${c.responseCode}") }
            return c.inputStream
        }

        private const val TIMEOUT_MS = 30_000
    }
}
