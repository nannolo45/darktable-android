// SPDX-License-Identifier: GPL-3.0-or-later
package app.dtandroid.real

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dtandroid.darkroom.ui.Divider
import app.dtandroid.darkroom.ui.DtText
import app.dtandroid.darkroom.ui.DtTextButton
import app.dtandroid.library.LibraryImage
import app.dtandroid.ui.theme.DtTheme

/**
 * Brief P8a-1: the plain grid of the library (every source), enough to open a photo and, for the tests, to reach every
 * row. The lighttable (direction B) replaces it in P8a-2. Tap opens the photo in the darkroom.
 */
@Composable
fun LibraryGridPage(vm: AppViewModel, onAddFolder: () -> Unit) = Page {
    val st by AppLibrary.state.collectAsState()
    val rows = st.images
    Column(Modifier.fillMaxSize()) {
        TopBar("library") {
            DtTextButton("add folder…", onAddFolder, compact = true)
            DtTextButton("rescan", { AppLibrary.rescan() }, enabled = !st.scanning, compact = true)
            DtTextButton("back", { vm.show(Screen.LIBRARY) }, compact = true)
        }
        Divider()
        if (!AppLibrary.allFilesAccess()) Paragraph("Folders are read in place only with \"all files access\" (Settings › library). " +
            "Without it the grid shows the photos copied into the app and those from LightPhotoLibrary.", muted = true)
        (if (st.scanning) "scanning…" else st.note)?.let { Paragraph(it, muted = true) }
        if (rows.isEmpty() && !st.scanning) Paragraph("No photos in the library yet. Add a folder, or open photos from the list.")
        LazyVerticalGrid(GridCells.Fixed(GRID_COLUMNS), Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DtTheme.space.xxs), verticalArrangement = Arrangement.spacedBy(DtTheme.space.xxs)) {
            itemsIndexed(rows, key = { _, r -> "${r.path}#${r.version}" }) { i, r -> Cell(r) { vm.openLibraryPhoto(rows, i) } }
        }
    }
}

@Composable
private fun Cell(r: LibraryImage, onOpen: () -> Unit) {
    val c = DtTheme.colors
    var bmp by remember(r.path, r.version, r.xmpMtime) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.path, r.version, r.xmpMtime) { bmp = AppLibrary.thumbnail(r) }
    Column(Modifier.clickable(onClick = onOpen).semantics { contentDescription = "photo ${r.fileName}" + if (r.version > 0) " version ${r.version}" else "" }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(c.panel), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), r.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = DtTheme.space.xxs), verticalAlignment = Alignment.CenterVertically) {
            DtText(stars(r.rating), DtTheme.type.tiny, c.text, Modifier.weight(1f).semantics { contentDescription = "rating ${r.rating} of ${r.fileName}" })
            if (r.edited) DtText("edited", DtTheme.type.tiny, c.textMuted)
            if (r.version > 0) DtText(" v${r.version}", DtTheme.type.tiny, c.textMuted)
        }
        DtText(r.fileName, DtTheme.type.tiny, c.textMuted, Modifier.padding(horizontal = DtTheme.space.xxs), middle = true)
    }
}

/** darktable's stars: ✕ for rejected, filled and empty stars for 0..5. */
internal fun stars(rating: Int): String = if (rating < 0) "✕" else "★".repeat(rating.coerceIn(0, 5)) + "☆".repeat(5 - rating.coerceIn(0, 5))

private const val GRID_COLUMNS = 4
