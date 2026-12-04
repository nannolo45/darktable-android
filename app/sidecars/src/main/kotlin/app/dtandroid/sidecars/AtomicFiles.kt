// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.sidecars

import java.io.File
import java.util.UUID

/**
 * The one rule for every small file the app keeps (photo states, the server list, the install id):
 * - all writes and reads of one file go through one lock (per file path, for the whole process);
 * - each write goes to its own temporary file in the same folder (`.<name>.<random>.tmp`), is flushed to
 *   storage, and replaces the file in one atomic rename, so the file is always either the old or the new
 *   content, never half of one;
 * - a failed write throws [java.io.IOException] and leaves the old file as it was; callers decide what to do
 *   (the agent keeps the state in memory and writes it again later, see `LplAgent`).
 * Before P2e's follow-up every write used the same temporary name, so two writers could take each other's
 * temporary file away ("cannot replace state.json", emulator run 44558499134).
 */
object AtomicFiles {
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    fun lockOf(f: File): Any = locks.getOrPut(f.absoluteFile.normalize().path) { Any() }

    fun write(f: File, bytes: ByteArray) {
        synchronized(lockOf(f)) {
            val dir = f.absoluteFile.parentFile ?: throw java.io.IOException("no folder for ${f.name}")
            dir.mkdirs()
            val tmp = File(dir, ".${f.name}.${UUID.randomUUID()}.tmp")
            try {
                java.io.FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
                java.nio.file.Files.move(tmp.toPath(), f.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (e: java.io.IOException) {
                tmp.delete()
                throw e
            } catch (e: RuntimeException) {
                // java.nio reports some failures as unchecked exceptions; to callers they are failed writes
                tmp.delete()
                throw java.io.IOException("cannot write ${f.name}: ${e.javaClass.simpleName}", e)
            }
        }
    }

    /** The whole file, or null when there is none. Never a half-written one (see [write]). */
    fun read(f: File): ByteArray? = synchronized(lockOf(f)) { if (f.isFile) f.readBytes() else null }

    /** Temporary files a write left behind when the process died during it. */
    fun isLeftover(name: String) = name.startsWith(".") && name.endsWith(".tmp")
}

/** [AtomicFiles.write]. */
fun atomicWrite(f: File, bytes: ByteArray) = AtomicFiles.write(f, bytes)

/** [AtomicFiles.read]. */
fun readWhole(f: File): ByteArray? = AtomicFiles.read(f)
