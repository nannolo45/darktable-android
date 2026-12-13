// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

/**
 * Brief P8a: the database under the index. The app gives Android's SQLite (SQLiteDatabase), the JVM tests the SQLite
 * JDBC driver: both run the same SQL. Arguments are bound (never formatted into the text); values are String, Long,
 * Int, Double or null.
 */
interface Sql {
    fun exec(sql: String, args: List<Any?> = emptyList())
    fun <T> query(sql: String, args: List<Any?> = emptyList(), row: (SqlRow) -> T): List<T>
    fun <T> transaction(block: () -> T): T
}

/** One result row, by column index. */
interface SqlRow {
    fun string(i: Int): String?
    fun long(i: Int): Long?
    fun double(i: Int): Double?
}

/** Where a photo of the index comes from (brief P8a): a library folder, a LightPhotoLibrary server, or copied into the app. */
sealed interface PhotoSourceKind {
    val key: String
    data object Folder : PhotoSourceKind { override val key = "folder" }
    data object Copied : PhotoSourceKind { override val key = "copied" }
    data class Lpl(val server: String) : PhotoSourceKind { override val key = "lpl:$server" }

    companion object {
        fun of(key: String): PhotoSourceKind = when {
            key == "folder" -> Folder
            key == "copied" -> Copied
            key.startsWith("lpl:") -> Lpl(key.removePrefix("lpl:"))
            else -> Folder
        }
    }
}

/**
 * Brief P8a: one row of the index: one image and version. [rating]: -1 rejected, 0..5. [colorLabels]: bit set (0 red,
 * 1 yellow, 2 green, 3 blue, 4 purple). [tags]: darktable's hierarchical tags. [added]: when the photo entered the
 * library (darktable's import time), ms. Times are ms since 1970; [xmpMtime] 0 = no sidecar.
 */
data class LibraryImage(
    val id: Long = 0,
    val path: String,
    val version: Int = 0,
    val xmpPath: String,
    val folder: String,
    val fileName: String,
    val format: String,
    val size: Long,
    val fileMtime: Long,
    val xmpMtime: Long = 0,
    val dateTaken: String? = null,
    val camera: String? = null,
    val lens: String? = null,
    val focalLength: Double? = null,
    val aperture: Double? = null,
    val exposureTime: Double? = null,
    val iso: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    val rating: Int = 0,
    val colorLabels: Int = 0,
    val tags: List<String> = emptyList(),
    val title: String? = null,
    val description: String? = null,
    val edited: Boolean = false,
    val source: PhotoSourceKind = PhotoSourceKind.Folder,
    val added: Long = 0,
    /** EXIF was read (from the file, or from the engine when the file had none it could read) */
    val exifRead: Boolean = false,
    /**
     * brief P9d: for a LightPhotoLibrary photo, the NAS folder it lies in (the path relative to the NAS root, `2026/2026-11-28_Safelight`),
     * as the lighttable shows its folder and film roll; null = not known (yet) or not an LPL photo: [folder] is shown then.
     */
    val nasFolder: String? = null,
    // brief X3: what desktop's collections module and sort also use. From EXIF (the scan's ExifReader):
    val exposureBias: Double? = null,
    /** exiv2's words, as desktop stores them ([ExifWords]); null = not set */
    val flash: String? = null,
    val whiteBalance: String? = null,
    val exposureProgram: String? = null,
    val meteringMode: String? = null,
    /** degrees; null = not geotagged (EXIF GPS, or the sidecar's `exif:GPSLatitude` desktop's geotagging writes) */
    val latitude: Double? = null,
    val longitude: Double? = null,
    // from the sidecar:
    val creator: String? = null,
    val publisher: String? = null,
    val rights: String? = null,
    val notes: String? = null,
    val versionName: String? = null,
    /** the operations of the enabled history items up to history_end (`exposure`, `colorbalancergb`…) */
    val modules: List<String> = emptyList(),
    /** desktop's history state: [CollectionKind.HISTORY_BASIC], [CollectionKind.HISTORY_AUTO] or [CollectionKind.HISTORY_ALTERED] */
    val historyState: String? = null,
    /** `darktable:iop_order_version` (0 custom .. 5 v5.0 JPEG); null = none */
    val moduleOrder: Int? = null,
    /** ms since 1970; 0 = never */
    val exportTime: Long = 0,
    val printTime: Long = 0,
    /**
     * brief X3: desktop's `position` (custom sort): set by drag and drop in the grid; 0 = never moved, then the photo's
     * place is its id (desktop's default position is `id << 32`)
     */
    val position: Long = 0,
) {
    /** brief X3: the position the custom sort uses */
    val sortPosition: Long get() = if (position != 0L) position else id shl 32
    /** What the lighttable shows and collects as the photo's folder; its last part is the film roll's name (brief P9d). */
    val rollFolder: String get() = nasFolder ?: folder
}

/**
 * Brief P8a: the library index in SQLite: one row per image and version, the folders the user added. The scan
 * ([LibraryScanner]) fills it; the lighttable reads it. Rows of LightPhotoLibrary photos and copied photos join with
 * their [PhotoSourceKind].
 */
class LibraryIndex(private val db: Sql) {
    init {
        db.exec("""CREATE TABLE IF NOT EXISTS images (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            path TEXT NOT NULL, version INTEGER NOT NULL, xmp_path TEXT NOT NULL, folder TEXT NOT NULL, file_name TEXT NOT NULL,
            format TEXT NOT NULL, size INTEGER NOT NULL, file_mtime INTEGER NOT NULL, xmp_mtime INTEGER NOT NULL,
            date_taken TEXT, camera TEXT, lens TEXT, focal_length REAL, aperture REAL, exposure_time REAL, iso INTEGER,
            width INTEGER, height INTEGER, rating INTEGER NOT NULL DEFAULT 0, color_labels INTEGER NOT NULL DEFAULT 0,
            tags TEXT NOT NULL DEFAULT '', title TEXT, description TEXT, edited INTEGER NOT NULL DEFAULT 0,
            source TEXT NOT NULL, added INTEGER NOT NULL, exif_read INTEGER NOT NULL DEFAULT 0,
            UNIQUE(path, version))""")
        // brief P9d: a column added to indexes made before it
        val cols = db.query("PRAGMA table_info(images)") { it.string(1) }
        if (cols.none { it == "nas_folder" }) db.exec("ALTER TABLE images ADD COLUMN nas_folder TEXT")
        // brief X3: the columns of the new collection properties and sort keys; rows made before them are read again once
        // (their files and sidecars), by the next scan
        var added = false
        for ((c, type) in X3_COLUMNS) if (cols.none { it == c }) { db.exec("ALTER TABLE images ADD COLUMN $c $type"); added = true }
        if (added && cols.isNotEmpty()) db.exec("UPDATE images SET exif_read = 0, xmp_mtime = -1")
        db.exec("CREATE INDEX IF NOT EXISTS images_folder ON images(folder)")
        db.exec("CREATE TABLE IF NOT EXISTS folders (path TEXT PRIMARY KEY, added INTEGER NOT NULL)")
        // brief P9h: folders below an added folder that were removed from the library: the scan leaves them out
        db.exec("CREATE TABLE IF NOT EXISTS excluded (path TEXT PRIMARY KEY)")
        // brief P9i: folders whose non-raw files are not in the library ("ignore non-raw files", per folder; holds below too)
        db.exec("CREATE TABLE IF NOT EXISTS raw_only (path TEXT PRIMARY KEY)")
        // brief P9k: folders read without the folders below them (desktop's "recursive directory" off)
        db.exec("CREATE TABLE IF NOT EXISTS flat (path TEXT PRIMARY KEY)")
        // brief P10b: a photo grouped with another (desktop's grouping: a neural restore output with its source)
        db.exec("CREATE TABLE IF NOT EXISTS image_groups (path TEXT PRIMARY KEY, group_of TEXT NOT NULL)")
        db.exec("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)")
        // brief X4: the tag dictionary (darktable's data.tags): tags kept without photos, and every tag's flags and synonyms
        db.exec("CREATE TABLE IF NOT EXISTS tag_dict (name TEXT PRIMARY KEY, flags INTEGER NOT NULL DEFAULT 0, synonyms TEXT NOT NULL DEFAULT '')")
        db.exec("INSERT OR IGNORE INTO meta (key, value) VALUES ('schema', '$SCHEMA')")
    }

    // ------------------------------------------------------------------ folders

    fun folders(): List<String> = db.query("SELECT path FROM folders ORDER BY path") { it.string(0)!! }

    /** Add a folder; brief P9h: a folder added again is no longer left out, nor is anything below it. */
    fun addFolder(path: String, now: Long = System.currentTimeMillis()) = db.transaction {
        db.exec("INSERT OR IGNORE INTO folders (path, added) VALUES (?, ?)", listOf(path, now))
        db.exec("DELETE FROM excluded WHERE path = ? OR path LIKE ? ESCAPE '\\'", listOf(path, like(path) + "/%"))
    }

    /** Remove a folder and its photos from the index; the files are not touched. */
    fun removeFolder(path: String) = db.transaction {
        db.exec("DELETE FROM folders WHERE path = ?", listOf(path))
        db.exec("DELETE FROM images WHERE source = 'folder' AND (folder = ? OR folder LIKE ? ESCAPE '\\')", listOf(path, like(path) + "/%"))
    }

    /** Brief P9i: the folders set to "ignore non-raw files" (it holds for the folders below them too). */
    fun rawOnlyFolders(): Set<String> = db.query("SELECT path FROM raw_only") { it.string(0)!! }.toSet()

    /** Brief P9k: the folders read without the folders below them. */
    fun flatFolders(): Set<String> = db.query("SELECT path FROM flat") { it.string(0)!! }.toSet()

    fun setFlat(path: String, on: Boolean) {
        if (on) db.exec("INSERT OR IGNORE INTO flat (path) VALUES (?)", listOf(path)) else db.exec("DELETE FROM flat WHERE path = ?", listOf(path))
    }

    fun setRawOnly(path: String, on: Boolean) {
        if (on) db.exec("INSERT OR IGNORE INTO raw_only (path) VALUES (?)", listOf(path)) else db.exec("DELETE FROM raw_only WHERE path = ?", listOf(path))
    }

    /** Brief P9h: the folders the scan leaves out (removed from the library while a folder above them stays in it). */
    fun excluded(): Set<String> = db.query("SELECT path FROM excluded") { it.string(0)!! }.toSet()

    /**
     * Brief P9h: the folder tree's "remove": [path], every added folder at or below it and their photos leave the index;
     * the files are not touched. When an added folder above [path] stays, [path] is left out of its scans from now on
     * (until it is added again).
     */
    fun removeTree(path: String) = db.transaction {
        val under = listOf(path, like(path) + "/%")
        db.exec("DELETE FROM folders WHERE path = ? OR path LIKE ? ESCAPE '\\'", under)
        db.exec("DELETE FROM excluded WHERE path = ? OR path LIKE ? ESCAPE '\\'", under)
        db.exec("DELETE FROM raw_only WHERE path = ? OR path LIKE ? ESCAPE '\\'", under)
        db.exec("DELETE FROM flat WHERE path = ? OR path LIKE ? ESCAPE '\\'", under)
        db.exec("DELETE FROM images WHERE source = 'folder' AND (folder = ? OR folder LIKE ? ESCAPE '\\')", under)
        if (folders().any { path.startsWith("$it/") }) db.exec("INSERT OR IGNORE INTO excluded (path) VALUES (?)", listOf(path))
    }

    /**
     * Brief P9h: the folder [old] is now [new] on disk: the added folders, the left-out folders and the photos' rows
     * follow (ids, import times and everything read from the files stay). [sidecarDir]: where a photo folder's sidecars are.
     */
    fun renameFolder(old: String, new: String, sidecarDir: (String) -> String = { it }) = db.transaction {
        fun moved(p: String) = new + p.removePrefix(old)
        for (t in listOf("folders", "excluded", "raw_only", "flat")) {
            val paths = db.query("SELECT path FROM $t WHERE path = ? OR path LIKE ? ESCAPE '\\'", listOf(old, like(old) + "/%")) { it.string(0)!! }
            for (p in paths) db.exec("UPDATE OR REPLACE $t SET path = ? WHERE path = ?", listOf(moved(p), p))
        }
        for (r in under(old)) {
            if (r.source != PhotoSourceKind.Folder) continue
            val folder = moved(r.folder)
            db.exec("UPDATE images SET path = ?, folder = ?, xmp_path = ? WHERE id = ?",
                listOf(moved(r.path), folder, sidecarDir(folder) + "/" + r.xmpPath.substringAfterLast('/'), r.id))
        }
    }

    // ------------------------------------------------------------------ images

    fun count(): Int = db.query("SELECT COUNT(*) FROM images") { it.long(0)!!.toInt() }.first()

    fun all(): List<LibraryImage> = db.query("SELECT $COLUMNS FROM images ORDER BY folder, file_name, version", row = ::image)

    fun inFolder(folder: String): List<LibraryImage> =
        db.query("SELECT $COLUMNS FROM images WHERE folder = ? ORDER BY file_name, version", listOf(folder), ::image)

    /** Rows of [folder] and every folder below it. */
    fun under(folder: String): List<LibraryImage> =
        db.query("SELECT $COLUMNS FROM images WHERE folder = ? OR folder LIKE ? ESCAPE '\\' ORDER BY folder, file_name, version",
            listOf(folder, like(folder) + "/%"), ::image)

    fun get(path: String, version: Int): LibraryImage? =
        db.query("SELECT $COLUMNS FROM images WHERE path = ? AND version = ?", listOf(path, version), ::image).firstOrNull()

    fun bySource(source: PhotoSourceKind): List<LibraryImage> =
        db.query("SELECT $COLUMNS FROM images WHERE source = ? ORDER BY folder, file_name, version", listOf(source.key), ::image)

    /** Insert or replace the row of (path, version); the id and the time it was added are kept. */
    fun put(img: LibraryImage) {
        val old = get(img.path, img.version)
        val added = old?.added?.takeIf { it > 0 } ?: img.added
        // no "ON CONFLICT … DO UPDATE": Android 10 (the app's minimum) has SQLite 3.22, older than upserts (3.24)
        val values = listOf(img.xmpPath, img.folder, img.fileName, img.format, img.size, img.fileMtime, img.xmpMtime,
            img.dateTaken, img.camera, img.lens, img.focalLength, img.aperture, img.exposureTime, img.iso, img.width, img.height,
            img.rating, img.colorLabels, img.tags.joinToString(TAG_SEPARATOR), img.title, img.description, if (img.edited) 1 else 0,
            img.source.key, added, if (img.exifRead) 1 else 0, img.nasFolder,
            img.exposureBias, img.flash, img.whiteBalance, img.exposureProgram, img.meteringMode, img.latitude, img.longitude,
            img.creator, img.publisher, img.rights, img.notes, img.versionName, img.modules.joinToString(TAG_SEPARATOR), img.historyState,
            img.moduleOrder, img.exportTime, img.printTime)
        if (old != null) db.exec("UPDATE images SET ${SET_COLUMNS.joinToString(", ") { "$it = ?" }} WHERE id = ?", values + old.id)
        else db.exec("INSERT INTO images (path, version, ${SET_COLUMNS.joinToString(", ")}) VALUES (?, ?${", ?".repeat(SET_COLUMNS.size)})",
            listOf(img.path, img.version) + values)
    }

    fun delete(path: String, version: Int) = db.exec("DELETE FROM images WHERE path = ? AND version = ?", listOf(path, version))

    /** Remove every version of [path] from the index (the file is not touched): darktable's "remove". */
    fun deletePhoto(path: String) = db.exec("DELETE FROM images WHERE path = ?", listOf(path))

    fun <T> transaction(block: () -> T): T = db.transaction(block)

    /** Brief X3: desktop's custom sort positions (drag and drop in the grid), by row id. */
    fun setPositions(positions: Map<Long, Long>) = db.transaction {
        for ((id, pos) in positions) db.exec("UPDATE images SET position = ? WHERE id = ?", listOf(pos, id))
    }

    /** Brief P10b: [path] is grouped with the photo [groupOf] (its group's photo, as desktop's group id). */
    fun setGroup(path: String, groupOf: String) = db.exec("INSERT OR REPLACE INTO image_groups (path, group_of) VALUES (?, ?)", listOf(path, groupOf))

    /** Brief P10b: the photo [path] is grouped with, null when it is in no group. */
    fun groupOf(path: String): String? = db.query("SELECT group_of FROM image_groups WHERE path = ?", listOf(path)) { it.string(0) }.firstOrNull()

    /** Brief P10b: the photos grouped with [path]. */
    fun groupMembers(path: String): List<String> = db.query("SELECT path FROM image_groups WHERE group_of = ? ORDER BY path", listOf(path)) { it.string(0)!! }

    /** Brief X2: every group: a member's path to its leader's ([Grouping]'s map). */
    fun groups(): Map<String, String> = db.query("SELECT path, group_of FROM image_groups", emptyList()) { it.string(0)!! to it.string(1)!! }.toMap()

    /** Brief X2: the groups become [groups] (desktop's group / ungroup worked out by [Grouping]). */
    fun setGroups(groups: Map<String, String>) = db.transaction {
        db.exec("DELETE FROM image_groups")
        for ((p, g) in groups) if (p != g) db.exec("INSERT INTO image_groups (path, group_of) VALUES (?, ?)", listOf(p, g))
    }

    // ------------------------------------------------------------------ brief X4: the tag dictionary

    /** The dictionary's own tags (created, imported, attached once) with their properties, by name. */
    fun tagDictionary(): Map<String, TagProps> =
        db.query("SELECT name, flags, synonyms FROM tag_dict") { it.string(0)!! to TagProps.of(it.long(1)!!.toInt(), it.string(2)) }.toMap()

    /** Keep [names] in the dictionary (their properties stay when they are there already). */
    fun addTags(names: kotlin.collections.Collection<String>) = db.transaction {
        for (n in names) db.exec("INSERT OR IGNORE INTO tag_dict (name, flags, synonyms) VALUES (?, 0, '')", listOf(n))
    }

    fun setTagProps(name: String, p: TagProps) =
        db.exec("INSERT OR REPLACE INTO tag_dict (name, flags, synonyms) VALUES (?, ?, ?)", listOf(name, p.flags, p.synonymText))

    /** The dictionary becomes [all] (an import, a rename): every name of [all] with its properties, nothing else. */
    fun replaceTagDictionary(all: Map<String, TagProps>) = db.transaction {
        db.exec("DELETE FROM tag_dict")
        for ((n, p) in all) db.exec("INSERT INTO tag_dict (name, flags, synonyms) VALUES (?, ?, ?)", listOf(n, p.flags, p.synonymText))
    }

    fun removeTags(names: kotlin.collections.Collection<String>) = db.transaction {
        for (n in names) db.exec("DELETE FROM tag_dict WHERE name = ?", listOf(n))
    }

    /** A value of the index's own settings (brief X4: the dictionary page's toggles). */
    fun setting(key: String): String? = db.query("SELECT value FROM meta WHERE key = ?", listOf(key)) { it.string(0) }.firstOrNull()

    fun setSetting(key: String, value: String?) =
        if (value == null) db.exec("DELETE FROM meta WHERE key = ?", listOf(key))
        else db.exec("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", listOf(key, value))

    private fun image(r: SqlRow) = LibraryImage(
        id = r.long(0)!!, path = r.string(1)!!, version = r.long(2)!!.toInt(), xmpPath = r.string(3)!!, folder = r.string(4)!!,
        fileName = r.string(5)!!, format = r.string(6)!!, size = r.long(7)!!, fileMtime = r.long(8)!!, xmpMtime = r.long(9)!!,
        dateTaken = r.string(10), camera = r.string(11), lens = r.string(12), focalLength = r.double(13), aperture = r.double(14),
        exposureTime = r.double(15), iso = r.long(16)?.toInt(), width = r.long(17)?.toInt(), height = r.long(18)?.toInt(),
        rating = r.long(19)!!.toInt(), colorLabels = r.long(20)!!.toInt(),
        tags = r.string(21)!!.split(TAG_SEPARATOR).filter { it.isNotEmpty() }, title = r.string(22), description = r.string(23),
        edited = r.long(24) == 1L, source = PhotoSourceKind.of(r.string(25)!!), added = r.long(26)!!, exifRead = r.long(27) == 1L, nasFolder = r.string(28),
        exposureBias = r.double(29), flash = r.string(30), whiteBalance = r.string(31), exposureProgram = r.string(32), meteringMode = r.string(33),
        latitude = r.double(34), longitude = r.double(35), creator = r.string(36), publisher = r.string(37), rights = r.string(38),
        notes = r.string(39), versionName = r.string(40), modules = r.string(41).orEmpty().split(TAG_SEPARATOR).filter { it.isNotEmpty() },
        historyState = r.string(42), moduleOrder = r.long(43)?.toInt(), exportTime = r.long(44) ?: 0, printTime = r.long(45) ?: 0,
        position = r.long(46) ?: 0,
    )

    companion object {
        const val SCHEMA = "1"
        private const val TAG_SEPARATOR = "\n"
        private val SET_COLUMNS = listOf("xmp_path", "folder", "file_name", "format", "size", "file_mtime", "xmp_mtime", "date_taken",
            "camera", "lens", "focal_length", "aperture", "exposure_time", "iso", "width", "height", "rating", "color_labels", "tags",
            "title", "description", "edited", "source", "added", "exif_read", "nas_folder",
            "exposure_bias", "flash", "white_balance", "exposure_program", "metering_mode", "latitude", "longitude",
            "creator", "publisher", "rights", "notes", "version_name", "modules", "history_state", "module_order", "export_time", "print_time")
        /** brief X3: columns added to indexes made before them (position is written by [setPositions] only, never by [put]) */
        private val X3_COLUMNS = listOf("exposure_bias" to "REAL", "flash" to "TEXT", "white_balance" to "TEXT", "exposure_program" to "TEXT",
            "metering_mode" to "TEXT", "latitude" to "REAL", "longitude" to "REAL", "creator" to "TEXT", "publisher" to "TEXT", "rights" to "TEXT",
            "notes" to "TEXT", "version_name" to "TEXT", "modules" to "TEXT", "history_state" to "TEXT", "module_order" to "INTEGER",
            "export_time" to "INTEGER", "print_time" to "INTEGER", "position" to "INTEGER")
        private const val COLUMNS = "id, path, version, xmp_path, folder, file_name, format, size, file_mtime, xmp_mtime, date_taken, " +
            "camera, lens, focal_length, aperture, exposure_time, iso, width, height, rating, color_labels, tags, title, description, " +
            "edited, source, added, exif_read, nas_folder, exposure_bias, flash, white_balance, exposure_program, metering_mode, " +
            "latitude, longitude, creator, publisher, rights, notes, version_name, modules, history_state, module_order, export_time, print_time, position"

        private fun like(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }
}
