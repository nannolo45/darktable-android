// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import app.dtandroid.darkroom.ui.LeftModule
import app.dtandroid.darkroom.ui.RightModule
import app.dtandroid.library.Collection
import app.dtandroid.library.CollectionKind
import app.dtandroid.library.CollectionRule
import app.dtandroid.library.FilterProp
import app.dtandroid.library.FilterRule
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
    // P10i (owner): every module starts folded, so the panels need little scrolling
    val leftModules: Set<LeftModule> = emptySet(),
    val rightModules: Set<RightModule> = emptySet(),
    val recent: List<RecentCollection> = emptyList(),
    /** the key of the photo of the last tap (image information, "act on") */
    val tapped: String? = null,
    /** scroll position (first visible index and offset) per collection description */
    val scroll: Map<String, Pair<Int, Int>> = emptyMap(),
    /** brief P8d item 3: the list view instead of the grid */
    val listView: Boolean = false,
    /** brief P8d item 5: the one-time "tap more photos" hint was shown */
    val hintSeen: Boolean = false,
    /** brief P8f item 4: multi-select is on (not kept between starts, as the selection) */
    val multi: Boolean = false,
    /** P12b: the full-screen preview (not kept between starts) */
    val preview: app.dtandroid.darkroom.ui.LtPreview? = null,
) {
    fun copy(
        collection: Collection = this.collection, filters: Filters = this.filters, sort: Sort = this.sort, columns: Int = this.columns,
        selection: Set<String> = this.selection, leftOpen: Boolean = this.leftOpen, rightOpen: Boolean = this.rightOpen,
        leftModules: Set<LeftModule> = this.leftModules, rightModules: Set<RightModule> = this.rightModules,
        recent: List<RecentCollection> = this.recent, tapped: String? = this.tapped, scroll: Map<String, Pair<Int, Int>> = this.scroll,
        listView: Boolean = this.listView, hintSeen: Boolean = this.hintSeen, multi: Boolean = this.multi,
        preview: app.dtandroid.darkroom.ui.LtPreview? = this.preview,
    ) = LighttableState(collection, filters, sort, columns, selection, leftOpen, rightOpen, leftModules, rightModules, recent, tapped, scroll, listView, hintSeen, multi, preview)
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
        it.copy(collection = c, selection = emptySet(), multi = false, recent = r.items)
    }

    fun restoreRecent(r: RecentCollection) = update {
        val rc = RecentCollections().apply { restore(it.recent); use(r) }
        it.copy(collection = r.collection, sort = r.sort, selection = emptySet(), multi = false, recent = rc.items)
    }

    // ------------------------------------------------------------------ file

    private fun save() {
        val f = file ?: return
        val s = _state.value
        val o = buildJsonObject {
            put("collection", collectionJson(s.collection))
            put("filters", filtersJson(s.filters))
            put("sort", sortJson(s.sort))
            put("columns", s.columns)
            put("list_view", s.listView)
            put("hint_seen", s.hintSeen)
            // P10i: new keys, so the modules opened before (open by default then) start folded once
            put("left_modules_v2", JsonArray(s.leftModules.map { JsonPrimitive(it.name) }))
            put("right_modules_v2", JsonArray(s.rightModules.map { JsonPrimitive(it.name) }))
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
                filters = fo?.let { parseFilters(it) } ?: Filters(),
                sort = o["sort"]?.let { parseSort(it) } ?: Sort(),
                columns = (o["columns"]?.jsonPrimitive?.intOrNull ?: 4).coerceIn(1, 8),
                listView = o["list_view"]?.jsonPrimitive?.booleanOrNull ?: false,
                hintSeen = o["hint_seen"]?.jsonPrimitive?.booleanOrNull ?: false,
                leftModules = o["left_modules_v2"]?.jsonArray?.mapNotNull { e -> LeftModule.entries.firstOrNull { it.name == e.jsonPrimitive.contentOrNull } }?.toSet()
                    ?: emptySet(),
                rightModules = o["right_modules_v2"]?.jsonArray?.mapNotNull { e -> RightModule.entries.firstOrNull { it.name == e.jsonPrimitive.contentOrNull } }?.toSet()
                    ?: emptySet(),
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
            is RatingFilter.Range -> "range_${r.min}_${r.max}"
        }

        fun parseRating(k: String): RatingFilter? = RatingFilter.CHOICES.firstOrNull { ratingKey(it) == k }
            ?: Regex("range_(-?\\d)_(-?\\d)").matchEntire(k)?.let { m -> runCatching { RatingFilter.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()) }.getOrNull() }

        /**
         * Brief P8f item 1: the filter rules; the P8a-2 fields (rating, labels, all_labels) are written too, so an older
         * app still opens on the same rating and labels.
         */
        fun filtersJson(f: Filters): JsonElement = buildJsonObject {
            put("rules", JsonArray(f.rules.map { r ->
                buildJsonObject {
                    put("prop", r.prop.key); put("on", r.on); put("value", r.value); put("min", r.min); put("max", r.max)
                    put("labels", r.labels); put("all_labels", r.allLabels)
                }
            }))
            put("rating", ratingKey(f.rating)); put("labels", f.labels); put("all_labels", f.allLabels)
        }

        /** the filters stored by [filtersJson], or by P8a-2 to P8e (rating, labels, all_labels only) */
        fun parseFilters(o: JsonObject): Filters {
            val rules = o["rules"] as? JsonArray
            if (rules != null) return Filters(rules.mapNotNull { e ->
                val r = e as? JsonObject ?: return@mapNotNull null
                fun int(k: String, d: Int) = r[k]?.jsonPrimitive?.intOrNull ?: d
                val p = FilterProp.of(r["prop"]?.jsonPrimitive?.contentOrNull) ?: return@mapNotNull null
                val min = int("min", -1).coerceIn(-1, 5)
                FilterRule(p, r["on"]?.jsonPrimitive?.booleanOrNull ?: true, r["value"]?.jsonPrimitive?.contentOrNull ?: "",
                    min, int("max", 5).coerceIn(min, 5), int("labels", 0) and 0b11111, r["all_labels"]?.jsonPrimitive?.booleanOrNull ?: false)
            }.take(Filters.MAX_RULES))
            return Filters(
                rating = o["rating"]?.jsonPrimitive?.contentOrNull?.let { parseRating(it) } ?: RatingFilter.AllExceptRejected,
                labels = o["labels"]?.jsonPrimitive?.intOrNull ?: 0,
                allLabels = o["all_labels"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }

        /** brief P8f item 2: each rule with its mode (and / or / except) */
        fun collectionJson(c: Collection): JsonElement = JsonArray(c.rules.map { r ->
            buildJsonObject { put("kind", r.kind.key); put("value", r.value); put("mode", r.mode.key) }
        })

        /** a stored collection; one saved before P8f has no modes: its rules narrow down (and), as then */
        fun parseCollection(e: JsonElement): Collection? {
            val list = e as? JsonArray ?: return null
            return Collection.fromSaved(list.mapNotNull { r ->
                val o = r as? JsonObject ?: return@mapNotNull null
                Triple(o["kind"]?.jsonPrimitive?.contentOrNull, o["value"]?.jsonPrimitive?.contentOrNull, o["mode"]?.jsonPrimitive?.contentOrNull)
            })
        }

        fun sortJson(s: Sort): JsonElement = buildJsonObject {
            put("levels", JsonArray(s.levels.map { l -> buildJsonObject { put("key", l.key.key); put("descending", l.descending) } }))
            put("group_duplicates", s.groupDuplicates)
            // brief X3: the order of "shuffle"
            if (s.seed != 0L) put("seed", s.seed)
        }

        fun parseSort(e: JsonElement): Sort? {
            val o = e as? JsonObject ?: return null
            val levels = o["levels"]?.jsonArray?.mapNotNull { l ->
                val lo = l.jsonObject
                val k = SortKey.of(lo["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null) ?: return@mapNotNull null
                SortLevel(k, lo["descending"]?.jsonPrimitive?.boolean ?: false)
            }.orEmpty().take(Sort.MAX_LEVELS)
            if (levels.isEmpty()) return null
            return Sort(levels, o["group_duplicates"]?.jsonPrimitive?.booleanOrNull ?: false, o["seed"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L)
        }
    }
}
