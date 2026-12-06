// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.darkroom.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.R
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.dtandroid.darkroom.DarkroomController
import app.dtandroid.darkroom.ObjectTool
import app.dtandroid.ui.theme.DtTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Brief P10b: an 8-bit PGM of the object mask (the bridge writes it) as a picture: [fill] where the mask is on,
 * transparent elsewhere. Null when the file cannot be read.
 */
fun readObjectMask(path: String, fill: Int): Bitmap? = runCatching {
    val data = File(path).readBytes()
    // "P5\n<w> <h>\n255\n" then w * h bytes
    var pos = 0
    val fields = ArrayList<String>()
    while (fields.size < 4 && pos < data.size) {
        while (pos < data.size && data[pos].toInt().toChar().isWhitespace()) pos++
        val start = pos
        while (pos < data.size && !data[pos].toInt().toChar().isWhitespace()) pos++
        fields += String(data, start, pos - start, Charsets.US_ASCII)
    }
    pos++
    if (fields.size < 4 || fields[0] != "P5") return null
    val w = fields[1].toInt()
    val h = fields[2].toInt()
    if (w <= 0 || h <= 0 || pos + w * h > data.size) return null
    val px = IntArray(w * h) { i -> if (data[pos + i].toInt() and 255 > 127) fill else 0 }
    Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
}.getOrNull()

/** Brief P10b: what the object tool's taps and buttons do. */
class ObjectToolActions(
    val onTap: (Double, Double, Boolean) -> Unit = { _, _, _ -> },
    val onToggleRemove: () -> Unit = {},
    val onUndoTap: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onDone: () -> Unit = {},
) {
    companion object {
        fun of(controller: DarkroomController) = controller.masks.let { m ->
            ObjectToolActions({ x, y, l -> m.objectTap(x, y, l) }, { m.toggleObjectRemove() }, { m.objectUndoTap() }, { m.cancelObject() },
                { controller.launch { m.finishObject() } })
        }
    }
}

/**
 * Brief P10b: the object tool over the photo (in [PhotoView]'s box, both skins): the selected object tinted as the
 * masks are shown, the taps as points, and the tool's bar (state, add / remove, undo tap, cancel, done). A tap adds a
 * point, a long press removes; while the tool is open the photo does not pan (taps belong to the tool). [scale] is
 * picture pixels to view pixels, ([cx], [cy]) the picture fraction at the view's centre, [iw] x [ih] the picture.
 */
@Composable
fun BoxScope.ObjectMaskOverlay(tool: ObjectTool?, scale: Float, cx: Float, cy: Float, iw: Int, ih: Int, a: ObjectToolActions) {
    if (tool == null) return
    val c = DtTheme.colors
    val look = maskLook()
    val fill = look.fill.copy(alpha = look.fillAlpha).toArgb()
    val pointAdd = c.accent
    val pointRemove = c.textStrong
    val pointSize = DtTheme.sizes.maskHandle
    val image by produceState<ImageBitmap?>(null, tool.maskVersion, tool.maskFile) {
        value = tool.maskFile?.let { f -> withContext(Dispatchers.IO) { readObjectMask(f, fill)?.asImageBitmap() } }
    }
    val s by rememberUpdatedState(scale)
    val x0 by rememberUpdatedState(cx)
    val y0 by rememberUpdatedState(cy)
    Canvas(
        Modifier.matchParentSize()
            .semantics { contentDescription = "object tool" }
            .pointerInput(iw, ih) {
                fun frac(p: Offset): Pair<Double, Double> {
                    val fx = ((p.x - size.width / 2f) / s + x0 * iw) / iw
                    val fy = ((p.y - size.height / 2f) / s + y0 * ih) / ih
                    return fx.toDouble() to fy.toDouble()
                }
                detectTapGestures(
                    onTap = { p -> val (fx, fy) = frac(p); if (fx in 0.0..1.0 && fy in 0.0..1.0) a.onTap(fx, fy, false) },
                    onLongPress = { p -> val (fx, fy) = frac(p); if (fx in 0.0..1.0 && fy in 0.0..1.0) a.onTap(fx, fy, true) },
                )
            },
    ) {
        val left = size.width / 2f - cx * iw * scale
        val top = size.height / 2f - cy * ih * scale
        image?.let { img ->
            drawImage(img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                dstOffset = IntOffset(left.toInt(), top.toInt()), dstSize = IntSize((iw * scale).toInt(), (ih * scale).toInt()))
        }
        val r = pointSize.toPx()
        for (p in tool.points) {
            val x = left + (p.x * iw * scale).toFloat()
            val y = top + (p.y * ih * scale).toFloat()
            drawRect(look.shadow, Offset(x - r / 2f - 1f, y - r / 2f - 1f), Size(r + 2f, r + 2f))
            drawRect(if (p.add) pointAdd else pointRemove, Offset(x - r / 2f, y - r / 2f), Size(r, r))
        }
    }
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(c.scrim)
            .padding(horizontal = DtTheme.space.s2, vertical = DtTheme.space.s1)
            .semantics { contentDescription = "object tool bar" },
    ) {
        val status = when (tool.phase) {
            "analysing" -> stringResource(R.string.obj_analysing) +
                (tool.progress?.takeIf { it > 0f }?.let { String.format(Locale.ROOT, " %.0f %%", it * 100f) } ?: "")
            "failed" -> stringResource(R.string.obj_failed, tool.error ?: "")
            "computing" -> stringResource(R.string.obj_computing)
            else -> if (tool.points.isEmpty()) stringResource(R.string.obj_hint)
            else stringResource(R.string.obj_counts, tool.points.count { it.add }, tool.points.count { !it.add }) +
                (tool.coverage?.let { " · " + stringResource(R.string.obj_coverage, String.format(Locale.ROOT, "%.1f", it * 100)) } ?: "")
        }
        DtText(status, DtTheme.type.small, c.textBright, maxLines = 2)
        if (tool.phase == "analysing") ProgressLine(tool.progress ?: 0f, Modifier.padding(vertical = DtTheme.space.hair))
        tool.error?.takeIf { tool.phase != "failed" }?.let { DtText(it, DtTheme.type.small, c.textStrong, maxLines = 2) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DtTheme.space.s1)) {
            DtTextButton(stringResource(if (tool.removeMode) R.string.obj_taps_remove else R.string.obj_taps_add), a.onToggleRemove, compact = true,
                selected = tool.removeMode, enabled = tool.phase == "ready" || tool.phase == "computing")
            DtTextButton(stringResource(R.string.obj_undo_tap), a.onUndoTap, compact = true, enabled = tool.points.isNotEmpty() && tool.phase != "analysing")
            Box(Modifier.weight(1f))
            DtTextButton(stringResource(R.string.obj_cancel), a.onCancel, compact = true)
            DtTextButton(stringResource(R.string.obj_done), a.onDone, compact = true,
                enabled = tool.phase == "ready" && tool.maskFile != null)
        }
    }
}
