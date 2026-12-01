// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.Filters
import app.dtandroid.library.RatingFilter
import app.dtandroid.library.RecentCollection
import app.dtandroid.library.RecentCollections
import app.dtandroid.library.Sort
import app.dtandroid.library.SortKey
import app.dtandroid.library.SortLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * Brief P8a-2: the lighttable's own state: the collection, filters, sort, columns, the panels and their modules, the
 * recently used collections and the scroll position per collection. Kept in `settings/lighttable.json` (the selection
 * and the open drawers are not kept between starts), so the lighttable opens on the last collection.
 */
class LighttableState(
    val collection: Collection = Collection(),
    val filters: Filters = Filters(),
    val sort: Sort = Sort(),
    val columns: Int = 4,
    val selection: Set<String> = emptySet(),
    val leftOpen: Boolean = false,
    val rightOpen: Boolean = false,
    val leftModules: Set<LeftModule> = setOf(LeftModule.COLLECTIONS),
    val rightModules: Set<RightModule> = setOf(RightModule.SELECTED, RightModule.RATING),
    val recent: List<RecentCollection> = emptyList(),
    /** the key of the photo of the last tap (image information, "act on") */
    val tapped: String? = null,
    /** scroll position (first visible index and offset) per collection description */
    val scroll: Map<String, Pair<Int, Int>> = emptyMap(),
    /** brief P8d item 3: the list view instead of the grid */
    val listView: Boolean = false,
    /** brief P8d item 5: the one-time "tap more photos" hint was shown */
    val hintSeen: Boolean = false,
) {
    fun copy(
        collection: Collection = this.collection, filters: Filters = this.filters, sort: Sort = this.sort, columns: Int = this.columns,
        selection: Set<String> = this.selection, leftOpen: Boolean = this.leftOpen, rightOpen: Boolean = this.rightOpen,
        leftModules: Set<LeftModule> = this.leftModules, rightModules: Set<RightModule> = this.rightModules,
        recent: List<RecentCollection> = this.recent, tapped: String? = this.tapped, scroll: Map<String, Pair<Int, Int>> = this.scroll,
        listView: Boolean = this.listView, hintSeen: Boolean = this.hintSeen,
    ) = LighttableState(collection, filters, sort, columns, selection, leftOpen, rightOpen, leftModules, rightModules, recent, tapped, scroll, listView, hintSeen)
}

class LighttableHost(private val file: File?) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<LighttableState> = _state.asStateFlow()

    fun update(store: Boolean = true, change: (LighttableState) -> LighttableState) {
        _state.update(change)
        if (store) save()
    }

    /** A new collection: remembered in "recently used collections" (darktable's last 10) with the sort. */
    fun setCollection(c: Collection) = update {
        val r = RecentCollections().apply { restore(it.recent); use(RecentCollection(c, it.sort)) }
        it.copy(collection = c, selection = emptySet(), recent = r.items)
    }

    fun restoreRecent(r: RecentCollection) = update {
        val rc = RecentCollections().apply { restore(it.recent); use(r) }
        it.copy(collection = r.collection, sort = r.sort, selection = emptySet(), recent = rc.items)
    }

    // ------------------------------------------------------------------ file

    private fun save() {
        val f = file ?: return
        val s = _state.value
        val o = buildJsonObject {
            put("collection", collectionJson(s.collection))
            put("filters", buildJsonObject {
                put("rating", ratingKey(s.filters.rating)); put("labels", s.filters.labels); put("all_labels", s.filters.allLabels)
            })
            put("sort", sortJson(s.sort))
            put("columns", s.columns)
            put("list_view", s.listView)
            put("hint_seen", s.hintSeen)
            put("left_modules", JsonArray(s.leftModules.map { JsonPrimitive(it.name) }))
            put("right_modules", JsonArray(s.rightModules.map { JsonPrimitive(it.name) }))
            put("recent", JsonArray(s.recent.map { r -> buildJsonObject { put("collection", collectionJson(r.collection)); put("sort", sortJson(r.sort)) } }))
            put("scroll", buildJsonObject { for ((k, v) in s.scroll) put(k, JsonArray(listOf(JsonPrimitive(v.first), JsonPrimitive(v.second)))) })
        }
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }

    private fun load(): LighttableState {
        val f = file?.takeIf { it.isFile } ?: return LighttableState()
        return runCatching {
            val o = Json.parseToJsonElement(f.readText()).jsonObject
            val fo = o["filters"]?.jsonObject
            LighttableState(
                collection = o["collection"]?.let { parseCollection(it) } ?: Collection(),
                filters = Filters(
                    rating = fo?.get("rating")?.jsonPrimitive?.contentOrNull?.let { parseRating(it) } ?: RatingFilter.AllExceptRejected,
                    labels = fo?.get("labels")?.jsonPrimitive?.intOrNull ?: 0,
                    allLabels = fo?.get("all_labels")?.jsonPrimitive?.booleanOrNull ?: false,
                ),
                sort = o["sort"]?.let { parseSort(it) } ?: Sort(),
                columns = (o["columns"]?.jsonPrimitive?.intOrNull ?: 4).coerceIn(1, 8),
                listView = o["list_view"]?.jsonPrimitive?.booleanOrNull ?: false,
                hintSeen = o["hint_seen"]?.jsonPrimitive?.booleanOrNull ?: false,
                leftModules = o["left_modules"]?.jsonArray?.mapNotNull { e -> LeftModule.entries.firstOrNull { it.name == e.jsonPrimitive.contentOrNull } }?.toSet()
                    ?: setOf(LeftModule.COLLECTIONS),
                rightModules = o["right_modules"]?.jsonArray?.mapNotNull { e -> RightModule.entries.firstOrNull { it.name == e.jsonPrimitive.contentOrNull } }?.toSet()
                    ?: setOf(RightModule.SELECTED, RightModule.RATING),
                recent = o["recent"]?.jsonArray?.mapNotNull { e ->
                    val ro = e.jsonObject
                    val c = ro["collection"]?.let { parseCollection(it) } ?: return@mapNotNull null
                    RecentCollection(c, ro["sort"]?.let { parseSort(it) } ?: Sort())
                }.orEmpty().take(10),
                scroll = o["scroll"]?.jsonObject?.mapValues { (_, v) -> v.jsonArray.let { it[0].jsonPrimitive.int to it[1].jsonPrimitive.int } }.orEmpty(),
            )
        }.getOrElse { LighttableState() }
    }

    companion object {
        fun ratingKey(r: RatingFilter): String = when (r) {
            RatingFilter.All -> "all"; RatingFilter.AllExceptRejected -> "not_rejected"; RatingFilter.RejectedOnly -> "rejected"
            RatingFilter.UnstarredOnly -> "unstarred"; is RatingFilter.AtLeast -> "at_least_${r.stars}"
        }

        fun parseRating(k: String): RatingFilter? = RatingFilter.CHOICES.firstOrNull { ratingKey(it) == k }

        fun collectionJson(c: Collection): JsonElement = JsonArray((listOf(c.rule) + c.narrow).map { r ->
            buildJsonObject { put("kind", r.kind.key); put("value", r.value) }
        })

        fun parseCollection(e: JsonElement): Collection? {
            val rules = e.jsonArray.mapNotNull { r ->
                val o = r.jsonObject
                val k = CollectionKind.of(o["kind"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null) ?: return@mapNotNull null
                CollectionRule(k, o["value"]?.jsonPrimitive?.contentOrNull ?: "")
            }
            if (rules.isEmpty()) return null
            return Collection(rules[0], rules.drop(1).take(Collection.MAX_NARROW))
        }

        fun sortJson(s: Sort): JsonElement = buildJsonObject {
            put("levels", JsonArray(s.levels.map { l -> buildJsonObject { put("key", l.key.key); put("descending", l.descending) } }))
            put("group_duplicates", s.groupDuplicates)
        }

        fun parseSort(e: JsonElement): Sort? {
            val o = e as? JsonObject ?: return null
            val levels = o["levels"]?.jsonArray?.mapNotNull { l ->
                val lo = l.jsonObject
                val k = SortKey.of(lo["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null) ?: return@mapNotNull null
                SortLevel(k, lo["descending"]?.jsonPrimitive?.boolean ?: false)
            }.orEmpty().take(Sort.MAX_LEVELS)
            if (levels.isEmpty()) return null
            return Sort(levels, o["group_duplicates"]?.jsonPrimitive?.booleanOrNull ?: false)
        }
    }
}
