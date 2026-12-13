// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import java.io.File

/**
 * Brief X2: the logic of the lighttable's "actions on selection" that is not the engine's: desktop's metadata copy /
 * paste / clear (src/libs/image.c `_execute_metadata`), grouping (src/common/grouping.c) and copy / move of files
 * (src/common/image.c `dt_image_copy_rename`, `dt_image_move`). Pure functions, unit-tested without Android.
 */

/** Desktop's "what to copy" toggles of the metadata tab (plugins/lighttable/copy_metadata/…, all on by default). */
data class MetaWhat(
    val ratings: Boolean = true,
    val colors: Boolean = true,
    val tags: Boolean = true,
    val geo: Boolean = true,
    val metadata: Boolean = true,
) {
    val any: Boolean get() = ratings || colors || tags || geo || metadata
}

/** Desktop's metadata paste mode (merge is desktop's default). */
enum class MetaMode(val key: String) {
    MERGE("merge"), OVERWRITE("overwrite");

    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: MERGE }
}

/** A photo's place: latitude and longitude in degrees, elevation in metres (null: not known). */
data class Geo(val latitude: Double, val longitude: Double, val elevation: Double? = null)

/**
 * What darktable holds of a photo's metadata (dtb_metadata_get): rating (-1 rejected .. 5), colour labels (bits 0 red ..
 * 4 purple), the user's tags, the metadata editor's fields ([MetadataCopy.FIELDS] keys; null or blank = empty) and geo tags.
 */
data class PhotoMeta(
    val rating: Int = 0,
    val labels: Int = 0,
    val tags: List<String> = emptyList(),
    val fields: Map<String, String?> = emptyMap(),
    val geo: Geo? = null,
)

/**
 * What changes on one photo: each member that is not null is set (dtb_metadata_set). [fields]: the fields to set, null
 * = clear. [setGeo]: geo tags are set to [geo] (null clears them).
 */
data class MetaChange(
    val rating: Int? = null,
    val labels: Int? = null,
    val tags: List<String>? = null,
    val fields: Map<String, String?> = emptyMap(),
    val setGeo: Boolean = false,
    val geo: Geo? = null,
) {
    val isEmpty: Boolean get() = rating == null && labels == null && tags == null && fields.isEmpty() && !setGeo
}

object MetadataCopy {
    /** the metadata editor's fields, as dtb_metadata_set names them (desktop's order: data.meta_data display_order) */
    val FIELDS = listOf("title", "description", "creator", "publisher", "rights", "notes", "version_name", "preserved_filename")

    /** the darktable tag names of [FIELDS] (data.meta_data), for the editor's visible / private preferences */
    val TAGNAMES = mapOf(
        "title" to "Xmp.dc.title", "description" to "Xmp.dc.description", "creator" to "Xmp.dc.creator",
        "publisher" to "Xmp.dc.publisher", "rights" to "Xmp.dc.rights", "notes" to "Xmp.acdsee.notes",
        "version_name" to "Xmp.darktable.version_name", "preserved_filename" to "Xmp.xmpMM.PreservedFileName",
    )

    /**
     * Desktop's "paste" of [src] onto [target]: ratings become the source's; colour labels are added (merge) or replace
     * the target's (overwrite); tags likewise (the user's only); metadata: merge sets the source's non-empty fields,
     * overwrite clears the target's [visible] fields first; geo tags always become the source's (none clears them).
     * Hidden fields are never cleared, as desktop's `dt_metadata_clear`.
     */
    fun paste(src: PhotoMeta, target: PhotoMeta, what: MetaWhat, mode: MetaMode, visible: Set<String> = FIELDS.toSet()): MetaChange {
        val merge = mode == MetaMode.MERGE
        val fields = if (!what.metadata) emptyMap() else {
            val given = src.fields.filterKeys { it in FIELDS }.filterValues { !it.isNullOrBlank() }
            if (merge) given else FIELDS.filter { it in visible || it in given }.associateWith { given[it] }
        }
        return MetaChange(
            rating = if (what.ratings) src.rating else null,
            labels = if (what.colors) (if (merge) target.labels or src.labels else src.labels) else null,
            tags = if (what.tags) (if (merge) (target.tags + src.tags).distinct() else src.tags.distinct()) else null,
            fields = fields,
            setGeo = what.geo, geo = if (what.geo) src.geo else null,
        )
    }

    /** Desktop's "clear": rating 0, no labels, no tags of the user's, the [visible] fields emptied, no geo tags. */
    fun clear(what: MetaWhat, visible: Set<String> = FIELDS.toSet()): MetaChange = MetaChange(
        rating = if (what.ratings) 0 else null,
        labels = if (what.colors) 0 else null,
        tags = if (what.tags) emptyList() else null,
        fields = if (what.metadata) FIELDS.filter { it in visible }.associateWith { null } else emptyMap(),
        setGeo = what.geo, geo = null,
    )
}

/**
 * Desktop's grouping (src/common/grouping.c) on the library's photo files: [groups] maps a member's path to its group's
 * leader; a leader and a photo in no group are not in the map.
 */
object Grouping {
    fun leaderOf(path: String, groups: Map<String, String>): String = groups[path] ?: path

    /** the photos of [path]'s group, the leader first */
    fun members(path: String, groups: Map<String, String>): List<String> {
        val leader = leaderOf(path, groups)
        return listOf(leader) + groups.filterValues { it == leader }.keys.sorted()
    }

    /**
     * "group": [paths] (and the members of their groups) join one group; its leader is the first photo's leader, as
     * desktop takes the expanded group's or the first image's group.
     */
    fun group(paths: List<String>, groups: Map<String, String>): Map<String, String> {
        if (paths.size < 2 && paths.none { it in groups.values }) return groups
        val leader = leaderOf(paths.first(), groups)
        val joining = paths.flatMap { members(it, groups) }.toSet()
        val out = groups.toMutableMap()
        for (p in joining) if (p == leader) out.remove(p) else out[p] = leader
        return out
    }

    /**
     * "ungroup": each of [paths] leaves its group (desktop's `dt_grouping_remove_from_group`); a leader that leaves
     * hands its group to the first member that stays.
     */
    fun ungroup(paths: List<String>, groups: Map<String, String>): Map<String, String> {
        val out = groups.toMutableMap()
        for (p in paths) {
            out.remove(p)
            val rest = out.filterValues { it == p }.keys.sorted()
            if (rest.isNotEmpty()) {
                val next = rest.first()
                out.remove(next)
                for (m in rest.drop(1)) out[m] = next
            }
        }
        return out
    }
}

/**
 * Desktop's "copy…" and "move…" of the images tab on the phone's files: each photo's file and the sidecars of all its
 * versions (desktop moves "all duplicates along") go to the chosen folder under the same names. A file already there is
 * never overwritten (desktop's `g_file_copy` without overwrite refuses too): that photo is left out and named.
 */
object FileTransfer {
    data class Step(val from: File, val to: File)

    /** one photo's files; [problem] when it is left out ("already there", "same folder", …) */
    data class Item(val path: String, val steps: List<Step>, val problem: Problem? = null)

    enum class Problem { EXISTS, SAME_FOLDER, MISSING, NOT_MOVABLE }

    /**
     * [photos]: every version row of the photos to transfer; [dest] the folder the files go to; [destSidecars] where
     * their sidecars go (the folder itself, or the app's sidecar folder for it); [exists] says whether a file is there;
     * [move] leaves out photos that cannot be moved (LightPhotoLibrary's: their place is LightPhotoLibrary's).
     */
    fun plan(photos: List<LibraryImage>, dest: File, destSidecars: File, move: Boolean,
             exists: (File) -> Boolean = { it.exists() }): List<Item> =
        photos.groupBy { it.path }.map { (path, versions) ->
            val raw = File(path)
            val target = File(dest, raw.name)
            val sidecars = versions.sortedBy { it.version }.map { File(it.xmpPath) }.distinct()
            val steps = listOf(Step(raw, target)) + sidecars.filter { exists(it) }.map { Step(it, File(destSidecars, it.name)) }
            val problem = when {
                move && versions.any { it.source !is PhotoSourceKind.Folder && it.source !is PhotoSourceKind.Copied } -> Problem.NOT_MOVABLE
                raw.parentFile?.path == dest.path -> Problem.SAME_FOLDER
                !exists(raw) -> Problem.MISSING
                steps.any { exists(it.to) } -> Problem.EXISTS
                else -> null
            }
            Item(path, steps, problem)
        }
}
