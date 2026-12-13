// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.AppText
import app.dtandroid.darkroom.GeoTime
import app.dtandroid.darkroom.Gpx
import app.dtandroid.darkroom.GpxMatch
import app.dtandroid.darkroom.R
import app.dtandroid.darkroom.Slideshow
import app.dtandroid.library.Geo
import app.dtandroid.library.LibraryImage
import app.dtandroid.schema.Dt10n
import app.dtandroid.ui.theme.DtTheme
import java.time.Duration
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Brief X9: desktop's other views ("other ▾" of the view switch): map, print, slideshow (tethering is not offered). */
enum class OtherView(val label: String) { MAP("map"), PRINT("print"), SLIDESHOW("slideshow") }

/**
 * Brief X9: what the lighttable shows of the geotagging module: the camera's time zone (desktop's
 * plugins/lighttable/geotagging/tz, default UTC), the GPX file chosen (its name and track), the location copied.
 */
data class GeoUi(
    val zone: String = "UTC",
    val gpxName: String? = null,
    val gpx: Gpx? = null,
    val clipboard: Geo? = null,
)

/** Brief X9: the lighttable's part of the slideshow, the map, geotagging and print. */
data class X9Ui(val geo: GeoUi = GeoUi(), val slideshowDelay: Int = Slideshow.DEFAULT_DELAY)

/** Brief X9: what those controls do; the app fills them. */
class X9Actions(
    /** "other ▾" of the view switch, and the selection's "slideshow" / "print…" */
    val onOtherView: (OtherView) -> Unit = {},
    val onSlideshow: (Slideshow) -> Unit = {},
    val onPrint: (List<LibraryImage>) -> Unit = {},
    /** geotagging: camera time zone; GPX file chosen with Android's picker, closed */
    val onZone: (String) -> Unit = {},
    val onPickGpx: () -> Unit = {},
    val onCloseGpx: () -> Unit = {},
    /** the matched photos get their places; with an offset their date/time moves by it too (desktop: offset and geo-location) */
    val onApplyGpx: (List<Pair<LibraryImage, Geo>>, Duration) -> Unit = { _, _ -> },
    /** desktop's "apply offset" (each photo's date/time + offset) and "apply date/time" (one date/time for all) */
    val onApplyOffset: (List<LibraryImage>, Duration) -> Unit = { _, _ -> },
    val onApplyDatetime: (List<LibraryImage>, String) -> Unit = { _, _ -> },
    /** remove geo data; copy the location of one photo; paste it on the photos */
    val onRemoveGeo: (List<LibraryImage>) -> Unit = {},
    val onCopyGeo: (LibraryImage) -> Unit = {},
    val onPasteGeo: (List<LibraryImage>, Geo) -> Unit = { _, _ -> },
)

/**
 * Brief X9: the geotagging module's own state while the app runs (desktop keeps it in the module): the date/time typed
 * (null: the acted-on photo's), the offset and its lock (desktop's lock keeps the offset for another selection).
 */
@Stable
class GeoEdit {
    var datetime by mutableStateOf<String?>(null)
    var offset by mutableStateOf(Duration.ZERO)
    var locked by mutableStateOf(false)
    /** the photo whose date/time the fields were set from: another photo resets them unless the offset is locked */
    var basis by mutableStateOf<String?>(null)

    fun follow(photo: LibraryImage?) {
        val k = photo?.key
        if (k == basis) return
        basis = k
        if (locked) {
            datetime = GeoTime.shifted(photo?.dateTaken, offset)
        } else { datetime = null; offset = Duration.ZERO }
    }
}

/**
 * The geotagging module's state for the whole session (desktop keeps it in the module while darktable runs): the
 * right panel and its sheets share it.
 */
internal val GEO_EDIT = GeoEdit()

/** the date/time shown for a photo: darktable's form, or a dash */
internal fun shownDate(s: String?): String = GeoTime.parse(s)?.let { GeoTime.format(it) } ?: "—"

/**
 * Brief X9: desktop's geotagging module (libs/geotagging.c) in the lighttable's right panel: date/time of the acted-on
 * photo, its original date/time, the offset (with lock), apply offset / apply date/time, the camera's time zone, apply
 * GPX track file… (Android's file picker; the matches show in a sheet), and, as desktop's map and metadata actions do,
 * remove geo data, copy and paste a location. Writes go through darktable's XMP writer (the RAW is only read).
 */
@Composable
internal fun GeotaggingPanel(ui: LighttableUi, a: LighttableActions, edit: GeoEdit, openSheet: (GeoSheet) -> Unit) {
    val act = ui.actOn
    val photo = act.firstOrNull()
    androidx.compose.runtime.LaunchedEffect(photo?.key) { edit.follow(photo) }
    val x = a.x9
    val original = photo?.dateTaken
    val now = edit.datetime ?: original
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page).semantics { contentDescription = "geotagging" }) {
        PanelChoice(Dt10n.tr("date/time"), shownDate(now), photo != null, description = "geo date time") { openSheet(GeoSheet.DATE) }
        PanelChoice(Dt10n.tr("original date/time"), shownDate(original), false, description = "geo original date time") { }
        PanelChoice(Dt10n.tr("date/time offset"), GeoTime.formatOffset(edit.offset), photo != null, description = "geo offset") { openSheet(GeoSheet.OFFSET) }
        PanelToggle(stringResource(R.string.x9_lock_offset), edit.locked) { edit.locked = !edit.locked }
    }
    ButtonGrid(2, listOf(
        GridButton(Dt10n.tr("apply offset"), act.isNotEmpty() && !edit.offset.isZero, description = "apply offset") { x.onApplyOffset(act, edit.offset) },
        GridButton(Dt10n.tr("apply date/time"), act.isNotEmpty() && GeoTime.parse(now) != null, description = "apply date time") {
            now?.let { d -> GeoTime.parse(d)?.let { x.onApplyDatetime(act, GeoTime.format(it)) } }
        },
    ))
    Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
        PanelChoice(Dt10n.tr("camera time zone"), ui.x9.geo.zone, description = "camera time zone") { openSheet(GeoSheet.ZONE) }
    }
    ButtonGrid(1, listOf(GridButton(Dt10n.tr("apply GPX track file..."), act.isNotEmpty(), description = "apply GPX") { x.onPickGpx() }))
    ui.x9.geo.gpxName?.let { name ->
        Column(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.page)) {
            PanelChoice(stringResource(R.string.x9_gpx_file), name, description = "GPX matches") { openSheet(GeoSheet.GPX) }
        }
    }
    val geo = photo?.let { p -> if (p.latitude != null && p.longitude != null) Geo(p.latitude!!, p.longitude!!) else null }
    geo?.let { Line(stringResource(R.string.x9_location, formatGeo(it)), muted = true) }
    ButtonGrid(3, listOf(
        GridButton(Dt10n.tr("copy"), act.size == 1 && geo != null, description = "copy location") { photo?.let(x.onCopyGeo) },
        GridButton(Dt10n.tr("paste"), act.isNotEmpty() && ui.x9.geo.clipboard != null, description = "paste location") {
            ui.x9.geo.clipboard?.let { x.onPasteGeo(act, it) }
        },
        GridButton(Dt10n.tr("remove"), act.any { it.latitude != null }, destructive = true, description = "remove geo data") { x.onRemoveGeo(act) },
    ))
}

/** the geotagging module's sheets */
enum class GeoSheet { DATE, OFFSET, ZONE, GPX }

internal fun formatGeo(g: Geo): String = String.format(Locale.ROOT, "%.5f, %.5f", g.latitude, g.longitude) +
    (g.elevation?.let { String.format(Locale.ROOT, " · %.0f m", it) } ?: "")

/** Brief X9: the geotagging module's sheets: date/time and offset entry, the time zone list, the GPX matches. */
@Composable
internal fun BoxScope.GeoSheets(s: GeoSheet, ui: LighttableUi, a: LighttableActions, edit: GeoEdit, close: () -> Unit) {
    val act = ui.actOn
    val original = act.firstOrNull()?.dateTaken
    when (s) {
        GeoSheet.DATE -> TextEntrySheet(Dt10n.tr("date/time"), stringResource(R.string.x9_datetime_hint), edit.datetime ?: shownDate(original).takeIf { it != "—" }.orEmpty(),
            number = false, onClose = close) { t ->
            val d = GeoTime.parse(t) ?: return@TextEntrySheet AppText.get(R.string.x9_datetime_bad)
            edit.datetime = GeoTime.format(d)
            edit.offset = GeoTime.parse(original)?.let { Duration.between(it, d) } ?: Duration.ZERO
            close(); null
        }
        GeoSheet.OFFSET -> TextEntrySheet(Dt10n.tr("date/time offset"), stringResource(R.string.x9_offset_hint), GeoTime.formatOffset(edit.offset),
            number = false, onClose = close) { t ->
            val o = GeoTime.parseOffset(t) ?: return@TextEntrySheet AppText.get(R.string.x9_offset_bad)
            edit.offset = o
            edit.datetime = GeoTime.shifted(original, o)
            close(); null
        }
        GeoSheet.ZONE -> ZoneSheet(ui.x9.geo.zone, { a.x9.onZone(it); close() }, close)
        GeoSheet.GPX -> ui.x9.geo.gpx?.let { gpx -> GpxSheet(gpx, ui.x9.geo.gpxName.orEmpty(), act, ui.x9.geo.zone, edit.offset, a, close) } ?: close()
    }
}

/** Desktop's camera time zone entry ("start typing to show a list of permitted values"): a filter and the zone list. */
@Composable
private fun BoxScope.ZoneSheet(zone: String, onPick: (String) -> Unit, close: () -> Unit) {
    val c = DtTheme.colors
    var filter by remember { mutableStateOf("") }
    val zones = remember { listOf("UTC") + ZoneId.getAvailableZoneIds().filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted() }
    val shown = zones.filter { filter.isBlank() || it.contains(filter.trim().replace(' ', '_'), ignoreCase = true) }
    Sheet(Dt10n.tr("camera time zone"), close, DtTheme.sizes.formMaxWidth) {
        Box(Modifier.fillMaxWidth().height(DtTheme.sizes.sliderRow).background(c.sliderTrack).padding(horizontal = DtTheme.space.s3),
            contentAlignment = Alignment.CenterStart) {
            if (filter.isEmpty()) DtText(stringResource(R.string.x9_zone_filter), DtTheme.type.body, c.textMuted)
            BasicTextField(filter, { filter = it }, singleLine = true, textStyle = DtTheme.type.body.copy(color = c.textBright),
                cursorBrush = SolidColor(c.textBright), modifier = Modifier.fillMaxWidth().semantics { contentDescription = "zone filter" })
        }
        for (z in shown.take(MAX_ZONES_SHOWN)) SheetItem(z + zoneOffsetText(z), true, selected = z == zone) { onPick(z) }
    }
}

private const val MAX_ZONES_SHOWN = 80

private fun zoneOffsetText(z: String): String = runCatching {
    val o = ZoneId.of(z).rules.getOffset(java.time.Instant.now())
    if (o == ZoneOffset.UTC) "" else " ($o)"
}.getOrDefault("")

private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC)

/**
 * Desktop's GPX dialog and "preview images" of the map view in one sheet: the track segments (name, start and end time,
 * points, images) and each acted-on photo with where the track puts it at its date/time in the camera's zone plus the
 * offset; "apply geo-location" (or "apply offset and geo-location") writes the matched ones.
 */
@Composable
private fun BoxScope.GpxSheet(gpx: Gpx, name: String, act: List<LibraryImage>, zone: String, offset: Duration, a: LighttableActions, close: () -> Unit) {
    val c = DtTheme.colors
    val matches: List<GpxMatch> = remember(gpx, act, zone, offset) { GeoTime.match(gpx, act.map { it.key to it.dateTaken }, zone, offset) }
    val byKey = act.associateBy { it.key }
    val ok = matches.filter { it.matched }
    Sheet(Dt10n.tr("GPX file track segments"), close, DtTheme.sizes.formMaxWidth, footer = {
        DtText(stringResource(R.string.x9_gpx_matched, ok.size, act.size), DtTheme.type.label, c.text,
            Modifier.padding(vertical = DtTheme.space.s1).semantics { contentDescription = "gpx matched" })
        Row(horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s2)) {
            DtTextButton(Dt10n.tr(if (offset.isZero) "apply geo-location" else "apply offset and geo-location"), {
                a.x9.onApplyGpx(ok.mapNotNull { m -> byKey[m.key]?.let { r -> r to Geo(m.fix!!.latitude, m.fix.longitude, m.fix.elevation) } }, offset)
                close()
            }, Modifier.weight(1f), enabled = ok.isNotEmpty())
            DtTextButton(stringResource(R.string.x9_gpx_forget), { a.x9.onCloseGpx(); close() })
        }
    }) {
        DtText(name, DtTheme.type.label, c.textStrong, middle = true)
        DtText(stringResource(R.string.x9_gpx_zone, zone, GeoTime.formatOffset(offset)), DtTheme.type.small, c.textMuted, maxLines = 2)
        SheetSection(Dt10n.tr("GPX file track segments"))
        for (seg in gpx.segments) {
            Column(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.s1)) {
                DtText(seg.name ?: "—", DtTheme.type.label, c.text, middle = true)
                DtText("${Dt10n.tr("start time")} ${TIME.format(seg.start)} UTC · ${Dt10n.tr("end time")} ${TIME.format(seg.end)} UTC",
                    DtTheme.type.small, c.textMuted, maxLines = 2)
                DtText("${Dt10n.tr("points")} ${seg.points} · ${Dt10n.tr("images")} ${GeoTime.imagesIn(seg, matches)}", DtTheme.type.small, c.textMuted)
            }
        }
        SheetSection(Dt10n.tr("preview images"))
        for (m in matches) {
            val r = byKey[m.key] ?: continue
            Row(Modifier.fillMaxWidth().padding(vertical = DtTheme.space.hair).semantics(mergeDescendants = true) { contentDescription = "gpx photo ${r.fileName}" },
                verticalAlignment = Alignment.CenterVertically) {
                DtText(r.fileName, DtTheme.type.label, if (m.matched) c.textStrong else c.textMuted, Modifier.weight(1f), middle = true)
                DtText(when {
                    m.utc == null -> stringResource(R.string.x9_gpx_no_date)
                    m.matched -> formatGeo(Geo(m.fix!!.latitude, m.fix.longitude, m.fix.elevation))
                    else -> stringResource(R.string.x9_gpx_outside)
                }, DtTheme.type.small, if (m.matched) c.text else c.textMuted)
            }
        }
    }
}

/** Brief X9: the "other ▾" menu of the view switch: map, print, slideshow. */
@Composable
internal fun BoxScope.OtherViewsSheet(enabled: (OtherView) -> Boolean, onPick: (OtherView) -> Unit, close: () -> Unit) {
    Sheet(Dt10n.tr("other"), close, DtTheme.sizes.formMaxWidth) {
        for (v in OtherView.entries) SheetItem(Dt10n.tr(v.label), enabled(v), icon = v.icon()) { close(); onPick(v) }
    }
}

internal fun OtherView.icon(): app.dtandroid.ui.icons.DtIcon = when (this) {
    OtherView.MAP -> app.dtandroid.ui.icons.DtIcon.MapPin
    OtherView.PRINT -> app.dtandroid.ui.icons.DtIcon.Print
    OtherView.SLIDESHOW -> app.dtandroid.ui.icons.DtIcon.Play
}

/** a clickable row that is only text (used by the map and print screens) */
@Composable
internal fun X9Row(label: String, value: String?, description: String, onClick: () -> Unit) {
    val c = DtTheme.colors
    Row(Modifier.fillMaxWidth().height(DtTheme.sizes.panelRow).clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = description }, verticalAlignment = Alignment.CenterVertically) {
        DtText(label, DtTheme.type.label, c.text, Modifier.weight(1f))
        value?.let { DtText(it, DtTheme.type.label, c.textStrong) }
    }
}
