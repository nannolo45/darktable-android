// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.File

/*
 * Brief X7 (the manual's "input color profile" and "output color profile" pages: "you can add your own ICC profiles
 * to $HOME/.config/darktable/color/in and color/out"): on the phone a file is chosen with Android's picker and copied
 * into those folders of the engine's configuration; the engine adds it to the profile lists as darktable does at
 * start (module action user_profiles), so the input and export profile lists show it at once.
 */

const val COLORIN_OP = "colorin"
const val COLOROUT_OP = "colorout"

/** One of the user's ICC files as the engine lists it. */
data class UserIcc(val kind: String, val file: String, val name: String, val loaded: Boolean, val working: Boolean, val reason: String)

data class IccUi(
    val files: List<UserIcc> = emptyList(),
    val folderIn: String? = null,
    val folderOut: String? = null,
    /** what the last import did, or why it failed */
    val note: String? = null,
)

class IccProfiles internal constructor(private val c: DarkroomController) {
    private val _ui = MutableStateFlow(IccUi())
    val ui: StateFlow<IccUi> = _ui.asStateFlow()

    /** Android's picker, set by the app: [kind] "in" or "out"; the app passes the picked files to [import]. */
    @Volatile var picker: ((String) -> Unit)? = null

    fun handles(op: String) = op == COLORIN_OP || op == COLOROUT_OP

    /** "add ICC profile…" in the panel of [op]. */
    fun pick(op: String) {
        picker?.invoke(if (op == COLOROUT_OP) "out" else "in")
    }

    /** The engine's list of the user's files (it adds the ones its profile lists lack); the panel's lists read again. */
    suspend fun refresh() {
        val answer = runCatching {
            c.engineRead { e -> e.moduleAction(COLORIN_OP, 0, "user_profiles") }
        }.getOrNull() as? JsonObject ?: return
        _ui.update { parse(answer).copy(note = it.note) }
        // a file the lists lacked was added: the input and export profile lists are read again
        if (((answer["added"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0) > 0) c.profileListsChanged { }
    }

    /**
     * The picked [files] (name, bytes) copied into the folder of [kind] ("in" / "out"): only ICC profiles (.icc or
     * .icm with an ICC header); a file of the same name is replaced, as a copy into darktable's folder would.
     */
    suspend fun import(files: List<Pair<String, ByteArray>>, kind: String) {
        if (_ui.value.folderIn == null) refresh()
        val folder = (if (kind == "out") _ui.value.folderOut else _ui.value.folderIn) ?: run {
            _ui.update { it.copy(note = AppText.or(R.string.x7_icc_no_folder, "the engine has no profile folder")) }
            return
        }
        val refused = ArrayList<String>()
        var copied = 0
        for ((name, bytes) in files) {
            val clean = fileName(name)
            if (clean == null || !isIcc(bytes)) { refused += name; continue }
            val ok = runCatching { File(folder).mkdirs(); File(folder, clean).writeBytes(bytes) }.isSuccess
            if (ok) copied++ else refused += name
        }
        refresh()
        val notLoaded = _ui.value.files.filter { !it.loaded && files.any { (n, _) -> fileName(n) == it.file } }
        val note = buildList {
            if (copied > 0) add(AppText.or(R.string.x7_icc_added, "%1\$d ICC profile(s) added", copied))
            if (refused.isNotEmpty()) add(AppText.or(R.string.x7_icc_refused, "not an ICC profile (.icc, .icm): %1\$s", refused.joinToString()))
            for (f in notLoaded) add("${f.file}: ${f.reason}")
        }.joinToString("\n")
        _ui.update { it.copy(note = note.ifEmpty { null }) }
    }

    fun clearNote() = _ui.update { it.copy(note = null) }

    companion object {
        /** the name kept for a picked file: its last path part, .icc or .icm, no folder separators */
        fun fileName(name: String): String? {
            val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
            if (base.isEmpty() || base.startsWith(".")) return null
            val ext = base.substringAfterLast('.', "").lowercase()
            return if (ext == "icc" || ext == "icm") base else null
        }

        /** an ICC profile: at least the 128-byte header, "acsp" at byte 36 (ICC.1 7.2.9) */
        fun isIcc(bytes: ByteArray): Boolean =
            bytes.size >= 132 && bytes[36] == 'a'.code.toByte() && bytes[37] == 'c'.code.toByte() &&
                bytes[38] == 's'.code.toByte() && bytes[39] == 'p'.code.toByte()

        fun parse(o: JsonObject): IccUi {
            fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content ?: ""
            fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
            val files = (o["files"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.map { f ->
                UserIcc(f.s("kind"), f.s("file"), f.s("name"), f.b("loaded"), f.b("working"), f.s("reason"))
            } ?: emptyList()
            return IccUi(files, o.s("folder_in").ifEmpty { null }, o.s("folder_out").ifEmpty { null })
        }
    }
}
