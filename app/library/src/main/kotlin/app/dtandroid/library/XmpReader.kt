// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.library

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * Brief P8a: what the library shows from a darktable sidecar. [rating]: `xmp:Rating` (-1 = rejected, 0..5; null when the
 * sidecar has none). [colorLabels]: darktable's labels 0 red, 1 yellow, 2 green, 3 blue, 4 purple as a bit set. [tags]:
 * darktable's hierarchical tags (`lr:hierarchicalSubject`, `a|b|c`), else the flat `dc:subject` keywords; darktable's own
 * `darktable|…` tags are left out. [historyItems] / [historyEnd]: the history's length and `darktable:history_end`.
 */
data class XmpInfo(
    val rating: Int? = null,
    val colorLabels: Int = 0,
    val tags: List<String> = emptyList(),
    val title: String? = null,
    val description: String? = null,
    val creator: String? = null,
    val publisher: String? = null,
    val rights: String? = null,
    val notes: String? = null,
    val historyItems: Int = 0,
    val historyEnd: Int? = null,
    val dateTaken: String? = null,
    // brief X3
    val versionName: String? = null,
    /** operations of the history items that are enabled (desktop's module rule: any enabled history item) */
    val modules: List<String> = emptyList(),
    val basicHash: String? = null,
    val autoHash: String? = null,
    val currentHash: String? = null,
    val moduleOrder: Int? = null,
    /** ms since 1970, 0 = not set ([DtTimestamps]) */
    val exportTime: Long = 0,
    val printTime: Long = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** brief X4: darktable's own tags of the sidecar (`darktable|format|cr2`…), for the dictionary's "darktable tags" */
    val darktableTags: List<String> = emptyList(),
) {
    /**
     * brief X3: desktop's history state (src/common/collection.c, history rule, on the sidecar's history hashes): basic when
     * the history is what darktable gives every photo (or none), auto applied when it is what auto-applied presets give, else
     * altered. A sidecar without hashes (written before darktable 3.0) is altered when it has a history.
     */
    val historyState: String get() = when {
        !edited -> CollectionKind.HISTORY_BASIC
        currentHash == null -> CollectionKind.HISTORY_ALTERED
        basicHash != null && currentHash == basicHash -> CollectionKind.HISTORY_BASIC
        autoHash != null && currentHash == autoHash -> CollectionKind.HISTORY_AUTO
        else -> CollectionKind.HISTORY_ALTERED
    }

    /** darktable's "altered": the history is not empty (and not reset to nothing by history_end = 0) */
    val edited: Boolean get() = historyItems > 0 && (historyEnd ?: historyItems) > 0
}

/**
 * Brief P8a: a read-only reader of darktable's XMP sidecars, for the library index. It never writes (CLAUDE.md rule 4:
 * metadata is written by the engine, through darktable's own XMP writer). Reads both forms exiv2 writes a value in: an
 * attribute of `rdf:Description` (`xmp:Rating="3"`) or an element (`<xmp:Rating>3</xmp:Rating>`), and the containers
 * `rdf:Seq`, `rdf:Bag` and `rdf:Alt` (language alternatives: `x-default` first).
 */
object XmpReader {
    const val NS_XMP = "http://ns.adobe.com/xap/1.0/"
    const val NS_DT = "http://darktable.sf.net/"
    const val NS_DC = "http://purl.org/dc/elements/1.1/"
    const val NS_LR = "http://ns.adobe.com/lightroom/1.0/"
    const val NS_RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
    const val NS_EXIF = "http://ns.adobe.com/exif/1.0/"
    const val NS_XML = "http://www.w3.org/XML/1998/namespace"
    /** darktable keeps its "notes" metadata as `Xmp.acdsee.notes` (src/common/metadata.c) */
    const val NS_ACDSEE = "http://ns.acdsee.com/iptc/1.0/"

    /** Null when the file cannot be read or is not XML. */
    fun read(f: File): XmpInfo? = runCatching { read(f.readBytes()) }.getOrNull()

    fun read(bytes: ByteArray): XmpInfo? {
        val h = Handler()
        return try {
            val f = SAXParserFactory.newInstance()
            f.isNamespaceAware = true
            // sidecars never need a DTD or external entities
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            f.newSAXParser().parse(InputSource(ByteArrayInputStream(bytes)), h)
            h.result()
        } catch (e: Exception) {
            null
        }
    }

    private class Handler : DefaultHandler() {
        /** the property element we are inside (namespace to local name), with its list items or text */
        private var property: Pair<String, String>? = null
        private var depthInProperty = 0
        private var inHistory = false
        private var historyDepth = 0
        private val text = StringBuilder()
        private var inLi = false
        private var liLang: String? = null
        private val items = ArrayList<Pair<String?, String>>()
        private var depth = 0
        private var descDepth = -1

        var rating: Int? = null
        var labels = 0
        var labelsSeen = false
        val hierarchical = ArrayList<String>()
        val subject = ArrayList<String>()
        val alt = HashMap<String, String>()
        var historyItems = 0
        var historyEnd: Int? = null
        var dateTaken: String? = null
        // brief X3
        private var inHistoryLi = false
        private var liOperation: String? = null
        private var liEnabled: String? = null
        private var historyField: String? = null
        val modules = ArrayList<String>()
        val plain = HashMap<String, String>()

        override fun startElement(uri: String, localName: String, qName: String, a: Attributes) {
            depth++
            if (uri == NS_RDF && localName == "Description" && property == null) {
                descDepth = depth
                for (i in 0 until a.length) attribute(a.getURI(i), a.getLocalName(i), a.getValue(i))
                return
            }
            if (inHistory) {
                if (uri == NS_RDF && localName == "li" && depth == historyDepth + 2) {
                    historyItems++
                    liOperation = a.getValue(NS_DT, "operation"); liEnabled = a.getValue(NS_DT, "enabled")
                    inHistoryLi = true
                } else if (inHistoryLi && uri == NS_DT && (localName == "operation" || localName == "enabled")) {
                    historyField = localName; text.setLength(0)
                }
                return
            }
            if (property == null) {
                // only the properties of rdf:Description (not x:xmpmeta or rdf:RDF around it)
                if (descDepth < 0 || depth != descDepth + 1) return
                if (uri == NS_DT && localName == "history") { inHistory = true; historyDepth = depth; return }
                property = uri to localName
                depthInProperty = depth
                items.clear()
                text.setLength(0)
                return
            }
            if (uri == NS_RDF && localName == "li") {
                inLi = true
                liLang = a.getValue(NS_XML, "lang")
                text.setLength(0)
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (property != null || historyField != null) text.append(ch, start, length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            try {
                if (inHistory) {
                    if (historyField != null && uri == NS_DT && localName == historyField) {
                        if (localName == "operation") liOperation = text.toString().trim() else liEnabled = text.toString().trim()
                        historyField = null
                    } else if (inHistoryLi && uri == NS_RDF && localName == "li" && depth == historyDepth + 2) {
                        val op = liOperation
                        if (!op.isNullOrEmpty() && liEnabled?.trim() != "0" && op !in modules) modules += op
                        inHistoryLi = false; liOperation = null; liEnabled = null
                    }
                    if (depth == historyDepth) inHistory = false
                    return
                }
                if (property == null && depth == descDepth) descDepth = -1
                val p = property ?: return
                if (inLi && uri == NS_RDF && localName == "li") {
                    items += liLang to text.toString()
                    inLi = false
                    text.setLength(0)
                    return
                }
                if (depth == depthInProperty) {
                    if (items.isEmpty()) attribute(p.first, p.second, text.toString().trim())
                    else list(p.first, p.second, items.toList())
                    property = null
                }
            } finally {
                depth--
            }
        }

        private fun attribute(ns: String, name: String, value: String) {
            when {
                ns == NS_XMP && name == "Rating" -> rating = value.trim().toIntOrNull()?.coerceIn(-1, 5)
                ns == NS_DT && name == "history_end" -> historyEnd = value.trim().toIntOrNull()
                ns == NS_EXIF && name == "DateTimeOriginal" -> dateTaken = value.trim().ifEmpty { null }
                ns == NS_DT && name == "colorlabels" -> value.trim().toIntOrNull()?.let { if (it in 0..4) { labels = labels or (1 shl it); labelsSeen = true } }
                ns == NS_DC && name in ALT_NAMES -> if (value.isNotBlank()) alt[name] = value
                ns == NS_ACDSEE && name == "notes" -> if (value.isNotBlank()) alt["notes"] = value
                ns == NS_DT && name == "version_name" -> if (value.isNotBlank()) alt["version_name"] = value
                ns == NS_DT && name in PLAIN_DT -> plain[name] = value.trim()
                ns == NS_EXIF && (name == "GPSLatitude" || name == "GPSLongitude") -> plain[name] = value.trim()
            }
        }

        private fun list(ns: String, name: String, values: List<Pair<String?, String>>) {
            when {
                ns == NS_DT && name == "colorlabels" -> for ((_, v) in values) v.trim().toIntOrNull()?.let { if (it in 0..4) { labels = labels or (1 shl it); labelsSeen = true } }
                ns == NS_LR && name == "hierarchicalSubject" -> hierarchical += values.map { it.second.trim() }.filter { it.isNotEmpty() }
                ns == NS_DC && name == "subject" -> subject += values.map { it.second.trim() }.filter { it.isNotEmpty() }
                ns == NS_DC && name in ALT_NAMES -> {
                    val v = values.firstOrNull { it.first == "x-default" } ?: values.firstOrNull()
                    if (v != null && v.second.isNotBlank()) alt[name] = v.second
                }
                ns == NS_ACDSEE && name == "notes" -> (values.firstOrNull { it.first == "x-default" } ?: values.firstOrNull())?.second?.takeIf { it.isNotBlank() }?.let { alt["notes"] = it }
                ns == NS_XMP && name == "Rating" -> values.firstOrNull()?.let { attribute(ns, name, it.second) }
                ns == NS_DT && name == "version_name" -> (values.firstOrNull { it.first == "x-default" } ?: values.firstOrNull())?.second?.takeIf { it.isNotBlank() }?.let { alt["version_name"] = it }
            }
        }

        fun result(): XmpInfo {
            val tags = (if (hierarchical.isNotEmpty()) hierarchical else subject).filter { !isDarktableTag(it) }.distinct()
            return XmpInfo(
                rating = rating, colorLabels = labels, tags = tags,
                title = alt["title"], description = alt["description"], creator = alt["creator"], publisher = alt["publisher"],
                rights = alt["rights"], notes = alt["notes"],
                historyItems = historyItems, historyEnd = historyEnd, dateTaken = dateTaken,
                versionName = alt["version_name"], modules = modules.toList(),
                basicHash = plain["history_basic_hash"]?.ifEmpty { null }, autoHash = plain["history_auto_hash"]?.ifEmpty { null },
                currentHash = plain["history_current_hash"]?.ifEmpty { null }, moduleOrder = plain["iop_order_version"]?.toIntOrNull(),
                exportTime = timestamp("export_timestamp"), printTime = timestamp("print_timestamp"),
                latitude = plain["GPSLatitude"]?.let { gps(it) }, longitude = plain["GPSLongitude"]?.let { gps(it) },
                darktableTags = hierarchical.filter { isDarktableTag(it) }.distinct(),
            )
        }

        private fun timestamp(name: String): Long =
            plain[name]?.toLongOrNull()?.let { DtTimestamps.toMs(it, plain["xmp_version"]?.toIntOrNull()) } ?: 0
    }

    private val ALT_NAMES = setOf("title", "description", "creator", "publisher", "rights")

    /** brief X3: plain darktable properties read for the collections module */
    private val PLAIN_DT = setOf("history_basic_hash", "history_auto_hash", "history_current_hash", "iop_order_version",
        "export_timestamp", "print_timestamp", "xmp_version")

    /**
     * Brief X3: an XMP GPS coordinate (`DDD,MM.mmmmN`, `DDD,MM,SSN`, as exiv2 writes `exif:GPSLatitude`) in degrees, south and
     * west negative; null when unreadable.
     */
    fun gps(v: String): Double? {
        val t = v.trim()
        if (t.isEmpty()) return null
        val ref = t.last().uppercaseChar()
        val body = if (ref in "NSEW") t.dropLast(1) else t
        val parts = body.split(',').map { it.trim().toDoubleOrNull() ?: return null }
        if (parts.isEmpty() || parts.size > 3) return null
        val deg = parts[0] + (parts.getOrNull(1) ?: 0.0) / 60 + (parts.getOrNull(2) ?: 0.0) / 3600
        return if (ref == 'S' || ref == 'W') -deg else deg
    }

    /** darktable's internal tags (`darktable|format|cr2`, `darktable|changed`…) are not the user's. */
    fun isDarktableTag(t: String) = t == "darktable" || t.startsWith("darktable|")
}
