// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.sidecars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Brief P9a-2: darktable's provider gives the add-on only files under its own folders. */
class P9aSharedPathsTest {
    private val root = Files.createTempDirectory("p9a").toFile()

    @Test fun pathsInsideResolve() {
        assertEquals(File(root, "srv/12/IMG_1.RAF").path, SharedPaths.resolve(root, "srv/12/IMG_1.RAF")?.path)
        assertNotNull(SharedPaths.resolve(root, "film/warm.cube"))
    }

    @Test fun escapesAreRefused() {
        for (p in listOf("", "/etc/passwd", "../x", "a/../../x", "a/./b", "a//b", "a\\b", "a\u0000b", "..", "a/"))
            assertNull(p, SharedPaths.resolve(root, p))
    }

    @Test fun aLinkOutOfTheFolderIsRefused() {
        val outside = Files.createTempDirectory("p9a-out").toFile()
        val link = File(root, "link")
        runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.getOrNull() ?: return
        assertNull(SharedPaths.resolve(root, "link/secret"))
    }

    @Test fun relativeIsTheInverse() {
        assertEquals("srv/12/IMG_1.RAF", SharedPaths.relative(root, File(root, "srv/12/IMG_1.RAF")))
        assertNull(SharedPaths.relative(root, File("/tmp/elsewhere")))
    }
}
