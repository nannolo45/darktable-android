// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import app.dtandroid.sidecars.VersionFiles
import java.io.File
import java.util.Locale

/** Brief P8a: what a photo's EXIF says, for the index (androidx ExifInterface in the app; the engine's image info later). */
data class ExifData(
    val dateTaken: String? = null,
    val camera: String? = null,
    val lens: String? = null,
    val focalLength: Double? = null,
    val aperture: Double? = null,
    val exposureTime: Double? = null,
    val iso: Int? = null,
    val width: Int? = null,
    val height: Int? = null,
    // brief X3: the EXIF numbers desktop's collections module uses (exiv2's words are made by [ExifWords])
    val exposureBias: Double? = null,
    val flash: Int? = null,
    val whiteBalance: Int? = null,
    val exposureProgram: Int? = null,
    val meteringMode: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    companion object {
        /** what a row already holds of its file's EXIF (the words of flash … metering are kept as they are in the row) */
        fun of(r: LibraryImage) = ExifData(r.dateTaken, r.camera, r.lens, r.focalLength, r.aperture, r.exposureTime, r.iso, r.width, r.height,
            r.exposureBias, latitude = r.latitude, longitude = r.longitude)
    }
}

/** Reads a photo's EXIF; null when it cannot (the engine's image info fills it when the photo is first opened). */
fun interface ExifReader {
    fun read(file: File): ExifData?
}

/**
 * Brief P8a: the scan of library folders. Every image file below a folder becomes one row per version (version 0
 * always; version n when darktable's sidecar `NAME_nn.EXT.xmp` is there, PLAN.md 3.9 and brief P3f). Unchanged files
 * are not read again: a row whose file size, file time and sidecar time are those in the index is left alone. Rows of
 * files that are gone are removed. Nothing is ever written to a photo or a sidecar.
 */
class LibraryScanner(
    private val index: LibraryIndex,
    private val exif: ExifReader,
    private val now: () -> Long = System::currentTimeMillis,
    /** where the sidecars of a photo folder are: the folder itself (darktable's way), or a folder of the app's (setting off) */
    private val sidecarFolder: (File) -> File = { it },
    /**
     * brief P8f item 6: "ignore non-raw files": non-raw files ([RawFormats]) not in the library yet are not added; those
     * already in it stay (and are kept up to date)
     */
    private val rawOnly: () -> Boolean = { false },
    /**
     * brief P9d: the NAS folder of the LightPhotoLibrary photo held in the directory (null = not known); only asked for LPL sources.
     * P9e: null never replaces a folder the row already has (the answer may come before the records are there).
     */
    private val nasFolderOf: (File) -> String? = { null },
    /**
     * brief P9l: the "initial rating" of the import module (desktop's `ui_last/import_initial_rating`), asked once per scan:
     * a photo that comes into the library now and has no sidecar gets it. Photos already in the index keep theirs, and
     * LightPhotoLibrary's photos keep the rating LightPhotoLibrary holds.
     */
    private val initialRating: () -> Int = { DEFAULT_RATING_WITHOUT_XMP },
    /**
     * brief P9l: called after a scan with the photos that came into the library in it and have no sidecar (version 0 of
     * the user's folders and the copies): the import module's "apply metadata" and the rating are written to them
     */
    private val onNewWithoutSidecar: (List<LibraryImage>) -> Unit = {},
) {
    data class Result(val files: Int, val added: Int, val updated: Int, val removed: Int, val unchanged: Int, val ms: Long,
                      /** brief P9l: the photos added without a sidecar (see the scanner's onNewWithoutSidecar) */
                      val newWithoutSidecar: List<LibraryImage> = emptyList()) {
        operator fun plus(o: Result) = Result(files + o.files, added + o.added, updated + o.updated, removed + o.removed, unchanged + o.unchanged, ms + o.ms,
            newWithoutSidecar + o.newWithoutSidecar)
        companion object { val NONE = Result(0, 0, 0, 0, 0, 0) }
    }

    /** Scan every folder the user added (source `folder`); [sidecars] and [addNew] as [scan]. */
    fun scanAll(sidecars: Boolean = true, addNew: Boolean = true): Result =
        index.folders().fold(Result.NONE) { acc, f -> acc + scan(File(f), PhotoSourceKind.Folder, sidecars, addNew) }

    /**
     * Scan [root] and every folder below it (hidden ones left out). Rows of [source] under [root] whose file is gone are
     * removed; other sources' rows are never touched.
     *
     * Brief X8b: [sidecars] false leaves a row alone whose photo did not change while its sidecar did (desktop's "look for
     * updated XMP files on startup" off: the library keeps what it had; the darkroom still reads the sidecar itself). [addNew]
     * false only brings rows already in the index up to date (no photo is added; gone files still leave).
     */
    fun scan(root: File, source: PhotoSourceKind, sidecars: Boolean = true, addNew: Boolean = true): Result {
        val t0 = System.nanoTime()
        val known = HashMap<Pair<String, Int>, LibraryImage>()
        for (r in index.under(root.path)) if (r.source == source) known[r.path to r.version] = r
        val seen = HashSet<Pair<String, Int>>()
        var files = 0; var added = 0; var updated = 0; var unchanged = 0
        val ignoreNonRaw = rawOnly()
        val initial = initialRating().coerceIn(0, 5)
        val fresh = ArrayList<LibraryImage>()
        // brief P9h: folders removed from the library below an added folder (their rows went when they were removed)
        val excluded = index.excluded()
        // brief P9i: "ignore non-raw files" of a folder (and those below it): its non-raw files are not in the library,
        // also those that were (their rows go, the files and their sidecars stay)
        val rawOnlyFolders = if (source == PhotoSourceKind.Folder) index.rawOnlyFolders() else emptySet()
        val removed = index.transaction {
            // brief P9k: a folder set to "without subfolders" (desktop's "recursive directory" off): nothing below it is read
            val flat = if (source == PhotoSourceKind.Folder) index.flatFolders() else emptySet()
            for (dir in folders(root, excluded, flat)) {
                val entries = dir.listFiles() ?: continue
                val images = HashMap<String, File>()
                val xmps = HashMap<String, File>()
                val sdir = sidecarFolder(dir)
                for (f in entries) {
                    if (!f.isFile || f.name.startsWith(".")) continue
                    val ext = f.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext == "xmp") { if (sdir == dir) xmps[f.name] = f } else if (ext in IMAGE_EXTENSIONS) images[f.name] = f
                }
                if (sdir != dir) for (f in sdir.listFiles().orEmpty()) if (f.isFile && f.name.endsWith(".xmp")) xmps[f.name] = f
                val versions = versionsOf(images.keys, xmps.keys)
                val nasFolder = if (source is PhotoSourceKind.Lpl) nasFolderOf(dir) else null
                val dirRawOnly = rawOnlyFolders.any { dir.path == it || dir.path.startsWith("$it/") }
                for ((name, file) in images) {
                    if (ignoreNonRaw && !RawFormats.isRaw(name) && (file.path to 0) !in known) continue
                    if (dirRawOnly && !RawFormats.isRaw(name)) continue
                    files++
                    val size = file.length()
                    val mtime = file.lastModified()
                    var exifData: ExifData? = null
                    var exifRead = false
                    for (n in (listOf(0) + versions[name].orEmpty()).distinct().sorted()) {
                        val xmp = File(sdir, VersionFiles.xmpName(name, n))
                        val xmpMtime = if (xmps.containsKey(xmp.name)) xmp.lastModified() else 0L
                        val key = file.path to n
                        seen += key
                        val old = known[key]
                        if (old != null && old.size == size && old.fileMtime == mtime && old.xmpMtime == xmpMtime && (nasFolder == null || old.nasFolder == nasFolder)) { unchanged++; continue }
                        if (old == null && !addNew) continue
                        if (!sidecars && old != null && old.size == size && old.fileMtime == mtime && (nasFolder == null || old.nasFolder == nasFolder)) { unchanged++; continue }
                        // EXIF: from the row when the file itself did not change, else read once per file
                        val sameBytes = old != null && old.size == size && old.fileMtime == mtime
                        val sameFile = sameBytes && old!!.exifRead
                        val read = when {
                            sameFile -> null
                            exifData != null || exifRead -> exifData
                            else -> runCatching { exif.read(file) }.getOrNull().also { exifData = it; exifRead = true }
                        }
                        // brief X3: a row read again (index upgrade) whose file the reader cannot read keeps what the engine filled in
                        val e = if (sameFile) ExifData.of(old!!) else read ?: if (sameBytes) ExifData.of(old!!) else null
                        // the words of flash … metering: from the reader when it read the file, else those of the row
                        val words = if (read != null) listOf(ExifWords.flash(read.flash), ExifWords.whiteBalance(read.whiteBalance),
                            ExifWords.exposureProgram(read.exposureProgram), ExifWords.meteringMode(read.meteringMode))
                            else listOf(old?.flash, old?.whiteBalance, old?.exposureProgram, old?.meteringMode)
                        val x = if (xmpMtime != 0L) XmpReader.read(xmp) else null
                        // brief P9l: a new photo without a sidecar gets the initial rating; one already in the index keeps its own
                        val rating = x?.rating ?: old?.rating ?: if (source is PhotoSourceKind.Lpl) DEFAULT_RATING_WITHOUT_XMP else initial
                        val row = LibraryImage(
                            path = file.path, version = n, xmpPath = xmp.path, folder = dir.path, fileName = name,
                            format = name.substringAfterLast('.', "").lowercase(Locale.ROOT), size = size, fileMtime = mtime, xmpMtime = xmpMtime,
                            dateTaken = darktableDate(x?.dateTaken) ?: e?.dateTaken ?: x?.dateTaken, camera = e?.camera, lens = e?.lens, focalLength = e?.focalLength,
                            aperture = e?.aperture, exposureTime = e?.exposureTime, iso = e?.iso, width = e?.width, height = e?.height,
                            rating = rating, colorLabels = x?.colorLabels ?: 0, tags = x?.tags.orEmpty(),
                            title = x?.title, description = x?.description, edited = x?.edited == true, source = source,
                            added = old?.added ?: now(), exifRead = read != null || (sameFile && old?.exifRead == true), nasFolder = nasFolder ?: old?.nasFolder,
                            exposureBias = e?.exposureBias, flash = words[0], whiteBalance = words[1], exposureProgram = words[2], meteringMode = words[3],
                            // desktop's geotagging writes the sidecar: it comes before the file's own GPS
                            latitude = x?.latitude ?: e?.latitude, longitude = x?.longitude ?: e?.longitude,
                            creator = x?.creator, publisher = x?.publisher, rights = x?.rights, notes = x?.notes, versionName = x?.versionName,
                            modules = x?.modules.orEmpty(), historyState = x?.historyState ?: CollectionKind.HISTORY_BASIC, moduleOrder = x?.moduleOrder,
                            exportTime = x?.exportTime ?: 0, printTime = x?.printTime ?: 0,
                        )
                        index.put(row)
                        if (old == null) added++ else updated++
                        if (old == null && n == 0 && xmpMtime == 0L && source !is PhotoSourceKind.Lpl) fresh += row
                    }
                }
            }
            var gone = 0
            for (k in known.keys) if (k !in seen) { index.delete(k.first, k.second); gone++ }
            gone
        }
        val r = Result(files, added, updated, removed, unchanged, (System.nanoTime() - t0) / 1_000_000, fresh)
        if (fresh.isNotEmpty()) runCatching { onNewWithoutSidecar(fresh) }
        return r
    }

    private fun folders(root: File, excluded: Set<String>, flat: Set<String>): Sequence<File> =
        root.walkTopDown().onEnter { it == root || (!it.name.startsWith(".") && it.path !in excluded && flat.none { f -> it.path.startsWith("$f/") }) }
            .filter { it.isDirectory }

    companion object {
        /**
         * darktable's rating of a photo that has no sidecar yet: 1 star on import (darktableconfig
         * `ui_last/import_initial_rating` = 1). 0 would be "unstarred".
         */
        const val DEFAULT_RATING_WITHOUT_XMP = 1

        /** RAW formats darktable reads (rawspeed and LibRaw) and the other image formats it imports. */
        val IMAGE_EXTENSIONS = setOf(
            "3fr", "ari", "arw", "bay", "cr2", "cr3", "crw", "dcr", "dcs", "dng", "erf", "fff", "iiq", "k25", "kdc", "mdc", "mef",
            "mos", "mrw", "nef", "nrw", "orf", "ori", "pef", "raf", "raw", "rw2", "rwl", "sr2", "srf", "srw", "x3f",
            "jpg", "jpeg", "png", "tif", "tiff", "webp", "heic", "heif", "avif", "jxl", "exr", "pfm", "hdr", "j2k", "jp2",
        )

        /**
         * The versions of each image of a folder from the sidecar names: `NAME.EXT.xmp` is version 0 of `NAME.EXT`,
         * `NAME_nn.EXT.xmp` version nn, unless `NAME_nn.EXT` is itself a photo of the folder (then it is that photo's).
         */
        fun versionsOf(images: Set<String>, xmps: Set<String>): Map<String, List<Int>> {
            val out = HashMap<String, MutableList<Int>>()
            for (x in xmps) {
                val base = x.removeSuffix(".xmp")
                if (base in images) { out.getOrPut(base) { ArrayList() } += 0; continue }
                val m = VERSIONED.matchEntire(base) ?: continue
                val raw = m.groupValues[1] + m.groupValues[3]
                if (raw !in images) continue
                val n = VersionFiles.numberOf(raw, x) ?: continue
                out.getOrPut(raw) { ArrayList() } += n
            }
            for (v in out.values) v.sort()
            return out
        }

        /** Brief P9h: why [name] cannot be a folder's new name (null = it can). */
        fun folderNameProblem(name: String): String? = when {
            name.isBlank() -> "type a name"
            name != name.trim() -> "no space at the start or the end"
            name.startsWith(".") -> "a name starting with a dot is a hidden folder: the library would not read it"
            name.any { it == '/' || it == '\\' || it == ':' || it == '*' || it == '?' || it == '"' || it == '<' || it == '>' || it == '|' || it < ' ' } ->
                "not in a folder name: / \\ : * ? \" < > |"
            else -> null
        }

        private val VERSIONED = Regex("""^(.*)_(\d{2,6})(\.[^.]*)$""")
    }
}

/**
 * Brief X9: the capture date/time darktable keeps in a sidecar (exif:DateTimeOriginal, "YYYY:MM:DD hh:mm:ss[.sss]"),
 * to the second; null when [s] is not in that form (another program's sidecar). Desktop's geotagging "apply offset" and
 * "apply date/time" change it there, so it comes before the file's own EXIF.
 */
fun darktableDate(s: String?): String? =
    s?.trim()?.takeIf { DARKTABLE_DATE.matches(it) }?.substring(0, 19)

private val DARKTABLE_DATE = Regex("""\d{4}:\d{2}:\d{2} \d{2}:\d{2}:\d{2}(\.\d{1,3})?""")
