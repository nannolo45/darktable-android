// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.ui.TagDictionaryActions
import app.dtandroid.darkroom.ui.TagDictionaryPage
import app.dtandroid.darkroom.ui.TagDictionaryUi
import app.dtandroid.darkroom.ui.key
import app.dtandroid.library.LibraryImage
import app.dtandroid.library.TagDictionary
import app.dtandroid.library.TagFile
import app.dtandroid.library.TagProps
import app.dtandroid.library.XmpReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Brief X4: the tag dictionary of the app (desktop's tagging module dictionary, src/libs/tagging.c). The dictionary is
 * the library's photos' tags joined with the tags kept in the library index ([app.dtandroid.library.LibraryIndex.tagDictionary]:
 * created, imported or attached once, with category / private / synonyms). Tag changes on photos go through
 * [AppLibrary.rewriteTags] (dtb_metadata_set, darktable's XMP writer, the version guard); the properties are given to the
 * engine as a whole (dtb_tag_properties_set) whenever they change and when the engine starts, so darktable's export
 * honours them. The page opens over the lighttable or the darkroom for the photos it acts on.
 */
object AppTags {
    data class State(
        val open: Boolean = false,
        /** the keys ([LibraryImage.key]) of the photos the page acts on */
        val targets: List<String> = emptyList(),
        val dictionary: Map<String, TagProps> = emptyMap(),
        val darktableTags: Map<String, Int> = emptyMap(),
        val tree: Boolean = false,
        val byCount: Boolean = false,
        val showDarktable: Boolean = false,
        val hidePath: Boolean = false,
        val message: String? = null,
        val busy: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val index get() = AppLibrary.index
    private var started = false

    /** Load the dictionary and the page's toggles; give the properties to the engine each time it is ready. */
    fun start() {
        if (started) return
        started = true
        AppEngine.scope.launch {
            withContext(Dispatchers.IO) { reload(); loadPrefs() }
            AppEngine.status.collect { if (it is AppEngine.Status.Ready) syncProperties() }
        }
    }

    private fun reload() {
        val d = runCatching { index.tagDictionary() }.getOrDefault(emptyMap())
        _state.update { it.copy(dictionary = d) }
    }

    private fun loadPrefs() {
        fun b(k: String) = runCatching { index.setting("x4.$k") == "1" }.getOrDefault(false)
        _state.update { it.copy(tree = b("tree"), byCount = b("count"), showDarktable = b("dttags"), hidePath = b("hidepath")) }
    }

    private fun savePref(k: String, v: Boolean) = AppEngine.scope.launch(Dispatchers.IO) { runCatching { index.setSetting("x4.$k", if (v) "1" else null) } }

    /** The page for [list] (only photos of the library index: their tags are known, so nothing is lost by a write). */
    fun open(list: List<LibraryImage>) {
        start()
        _state.update { it.copy(open = true, targets = list.map { r -> r.key }, message = null) }
        AppEngine.scope.launch(Dispatchers.IO) { reload(); if (_state.value.showDarktable) loadDarktableTags() }
    }

    fun close() = _state.update { it.copy(open = false, message = null) }

    val isOpen: Boolean get() = _state.value.open

    // ------------------------------------------------------------------ the engine

    /** the dictionary's properties into darktable's data.tags (dtb_tag_properties_set); null when done */
    private suspend fun syncProperties(): String? {
        if (AppEngine.status.value !is AppEngine.Status.Ready) return null
        val props = _state.value.dictionary.filter { !it.value.isDefault && !TagDictionary.isDarktable(it.key) }
        val a = JsonArray(props.map { (n, p) ->
            buildJsonObject { put("name", n); put("category", p.category); put("private", p.private); put("synonyms", p.synonymText) }
        })
        return try { AppHost.controller.withEngine { e -> e.tagPropertiesSet(a) }; null } catch (e: Exception) {
            AppText.get(R.string.x4_props_not_given, e.message ?: e.javaClass.simpleName)
        }
    }

    // ------------------------------------------------------------------ darktable's own tags (read from the sidecars)

    private val dtCache = HashMap<String, Pair<Long, List<String>>>()

    private fun loadDarktableTags() {
        val counts = HashMap<String, Int>()
        for (r in AppLibrary.state.value.images) {
            if (r.xmpMtime == 0L) continue
            val k = r.key
            val tags = dtCache[k]?.takeIf { it.first == r.xmpMtime }?.second
                ?: (XmpReader.read(File(r.xmpPath))?.darktableTags.orEmpty()).also { dtCache[k] = r.xmpMtime to it }
            for (t in tags) counts[t] = (counts[t] ?: 0) + 1
        }
        _state.update { it.copy(darktableTags = counts) }
    }

    // ------------------------------------------------------------------ the page's actions

    private fun targets(all: List<LibraryImage>): List<LibraryImage> {
        val st = _state.value
        val keys = st.targets.toSet()
        return all.filter { it.key in keys }
    }

    private fun job(block: suspend () -> String?) {
        _state.update { it.copy(busy = true, message = AppText.get(R.string.x4_working)) }
        AppEngine.scope.launch {
            val m = try { block() } catch (e: Exception) { e.message }
            withContext(Dispatchers.IO) { reload() }
            val sync = syncProperties()
            _state.update { it.copy(busy = false, message = listOfNotNull(m, sync).joinToString(" · ").ifEmpty { null }) }
        }
    }

    private fun words(w: AppLibrary.TagWrite, done: Int): String? = listOfNotNull(
        if (w.written > 0) AppText.get(done, w.written) else null,
        if (w.guarded > 0) AppText.get(R.string.x4_guarded, w.guarded) else null,
        w.error,
    ).joinToString(" · ").ifEmpty { null }

    /** desktop's attach / detach: detach when every acted-on photo carries [path], else attach it to those that do not */
    fun toggle(path: String) = job {
        val list = targets(AppLibrary.state.value.images)
        val detach = list.isNotEmpty() && list.all { path in it.tags }
        withContext(Dispatchers.IO) { index.addTags(listOf(path)) }
        val w = AppLibrary.rewriteTags(list) { if (detach) it - path else (it + path).distinct() }
        words(w, if (detach) R.string.x4_detached else R.string.x4_attached)
    }

    fun create(name: String, attach: Boolean) = job {
        withContext(Dispatchers.IO) { index.addTags(listOf(name)) }
        if (!attach) return@job AppText.get(R.string.x4_created, name)
        val w = AppLibrary.rewriteTags(targets(AppLibrary.state.value.images)) { (it + name).distinct() }
        words(w, R.string.x4_attached)
    }

    /** desktop's "change path…": the tag and its sub-tags, in the dictionary and on every photo that carries them */
    fun rename(old: String, new: String) = job {
        val images = AppLibrary.state.value.images
        val w = AppLibrary.rewriteTags(TagDictionary.photosWith(images, old, withSub = true)) { TagDictionary.renamed(it, old, new) }
        withContext(Dispatchers.IO) {
            val d = index.tagDictionary()
            val moves = TagDictionary.renames(d.keys + images.flatMap { it.tags }.filter { TagDictionary.covers(it, old, true) }, old, new)
            val out = LinkedHashMap(d)
            for ((o, n) in moves) { val p = out.remove(o); out[n] = out[n] ?: p ?: TagProps() }
            // photos whose sidecar was refused keep the old tag: it stays in the dictionary through them
            index.replaceTagDictionary(out)
        }
        words(w, R.string.x4_renamed)
    }

    /** desktop's "delete tag" / "delete node": from the dictionary and from every photo that carries it */
    fun delete(path: String, withSub: Boolean) = job {
        val images = AppLibrary.state.value.images
        val w = AppLibrary.rewriteTags(TagDictionary.photosWith(images, path, withSub)) { TagDictionary.deleted(it, path, withSub) }
        withContext(Dispatchers.IO) { index.removeTags(index.tagDictionary().keys.filter { TagDictionary.covers(it, path, withSub) }) }
        words(w, R.string.x4_deleted) ?: AppText.get(R.string.x4_deleted_dictionary, path)
    }

    /** a tag attached elsewhere (the tagging module, the quick sheet) joins the dictionary */
    suspend fun keep(name: String) {
        if (TagDictionary.isDarktable(name)) return
        withContext(Dispatchers.IO) { runCatching { index.addTags(listOf(name)) }; reload() }
    }

    fun setProps(path: String, p: TagProps) = job {
        withContext(Dispatchers.IO) { index.setTagProps(path, p) }
        null
    }

    fun photosWith(path: String, withSub: Boolean): Int = TagDictionary.photosWith(AppLibrary.state.value.images, path, withSub).size

    fun setTree(v: Boolean) { _state.update { it.copy(tree = v) }; savePref("tree", v) }
    fun setByCount(v: Boolean) { _state.update { it.copy(byCount = v) }; savePref("count", v) }
    fun setHidePath(v: Boolean) { _state.update { it.copy(hidePath = v) }; savePref("hidepath", v) }
    fun setShowDarktable(v: Boolean) {
        _state.update { it.copy(showDarktable = v) }
        savePref("dttags", v)
        if (v) AppEngine.scope.launch(Dispatchers.IO) { loadDarktableTags() }
    }

    // ------------------------------------------------------------------ tag files

    /** desktop's "import…": [text] in darktable's tag file format into the dictionary */
    fun importText(text: String) = job {
        val n = withContext(Dispatchers.IO) {
            val d = LinkedHashMap(index.tagDictionary())
            val n = TagFile.import(text, d)
            index.replaceTagDictionary(d)
            n
        }
        AppText.get(R.string.x4_imported, n)
    }

    /** desktop's "export…": the dictionary in darktable's tag file format, and how many tags it holds */
    fun exportText(): Pair<String, Int> {
        val images = AppLibrary.state.value.images
        val d = TagDictionary.build(images, _state.value.dictionary).filter { !it.darktable }.associate { it.path to it.props }
        return TagFile.export(d) to d.size
    }

    fun note(text: String) = _state.update { it.copy(message = text) }

    /** desktop's default name of an exported tag file */
    fun exportName(): String = "darktable_tags_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.ROOT).format(java.util.Date()) + ".txt"
}

/** Brief X4: the tag dictionary page over the lighttable or the darkroom, on [AppTags]' state. */
@Composable
fun TagDictionaryHostPage(onImport: () -> Unit, onExport: () -> Unit) {
    val st by AppTags.state.collectAsState()
    val lib by AppLibrary.state.collectAsState()
    LaunchedEffect(Unit) { AppTags.start() }
    val images = lib.images
    val targets = remember(images, st.targets) {
        val keys = st.targets.toSet()
        images.filter { it.key in keys }
    }
    val tags = remember(images, st.dictionary, st.darktableTags, st.showDarktable) {
        TagDictionary.build(images, st.dictionary, if (st.showDarktable) st.darktableTags else emptyMap())
    }
    val attached = remember(targets) { targets.flatMap { it.tags.distinct() }.groupingBy { it }.eachCount() }
    TagDictionaryPage(
        TagDictionaryUi(tags = tags, targets = targets.size, attached = attached, tree = st.tree, byCount = st.byCount,
            showDarktable = st.showDarktable, hidePath = st.hidePath, message = st.message, busy = st.busy,
            askDelete = AppHost.settings.values.collectAsState().value.desktop.ask.deleteTag),
        TagDictionaryActions(
            onClose = { AppTags.close() },
            onTree = { AppTags.setTree(it) }, onByCount = { AppTags.setByCount(it) },
            onShowDarktable = { AppTags.setShowDarktable(it) }, onHidePath = { AppTags.setHidePath(it) },
            onToggle = { AppTags.toggle(it) }, onCreate = { n, attach -> AppTags.create(n, attach) },
            onRename = { o, n -> AppTags.rename(o, n) }, onDelete = { p, sub -> AppTags.delete(p, sub) },
            onProps = { p, props -> AppTags.setProps(p, props) },
            onImport = onImport, onExport = onExport,
            photosWith = { p, sub -> AppTags.photosWith(p, sub) },
        ),
    )
}
