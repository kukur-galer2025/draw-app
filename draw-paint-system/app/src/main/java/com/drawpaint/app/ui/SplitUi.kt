package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Halaman yang ditampilkan di samping: buku [bookId], indeks halaman [index]. */
data class SideRef(val bookId: String, val index: Int)

object SplitView {
    /** Halaman samping awal: halaman sebelumnya (biasanya slide/soal), atau berikutnya kalau ini halaman pertama. */
    fun initial(book: Notebook, currentIndex: Int): SideRef =
        SideRef(book.id, if (currentIndex > 0) currentIndex - 1 else (currentIndex + 1).coerceAtMost(book.pages.lastIndex))

    /** Tukar: halaman samping dibuka di editor, halaman yang tadi ditulis pindah ke samping. */
    fun swap(ref: SideRef, currentBookId: String, currentIndex: Int): Pair<Int, SideRef>? =
        if (ref.bookId != currentBookId || ref.index == currentIndex) null else ref.index to SideRef(currentBookId, currentIndex)

    /** Skala gambar halaman: paling besar 2× lebar panel (tetap tajam saat di-zoom 2×) dan tidak melebihi aslinya. */
    fun renderScale(pageW: Int, pageH: Int, paneW: Int, paneH: Int): Float {
        if (pageW <= 0 || pageH <= 0 || paneW <= 0 || paneH <= 0) return 1f
        val fit = min(paneW.toFloat() / pageW, paneH.toFloat() / pageH)
        return min(1f, fit * 2f)
    }
}

/**
 * Panel halaman di samping kanvas: hanya dilihat (tidak bisa dicoret), untuk membaca slide/soal sambil menulis catatan.
 * Cubit untuk zoom, geser untuk menggeser, ketuk dua kali untuk kembali ke ukuran penuh.
 */
@Composable
fun SidePageViewer(
    store: ArtworkStore,
    notebooks: NotebookStore,
    current: Notebook,
    currentIndex: Int,
    ref: SideRef,
    refreshKey: Int,
    onRef: (SideRef) -> Unit,
    onSwap: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var book by remember { mutableStateOf<Notebook?>(null) }
    var books by remember { mutableStateOf<List<Notebook>>(emptyList()) }
    var menu by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var pane by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(ref.bookId, current) {
        book = if (ref.bookId == current.id) current
        else withContext(Dispatchers.IO) { runCatching { notebooks.load(ref.bookId) }.getOrNull() }
        if (book == null) onRef(SideRef(current.id, 0))
    }
    val shown = book
    val index = ref.index.coerceIn(0, max(0, (shown?.pages?.size ?: 1) - 1))
    val pageId = shown?.pages?.getOrNull(index)

    LaunchedEffect(pageId, refreshKey, pane) {
        if (pageId == null || pane.width == 0) return@LaunchedEffect
        failed = false
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val full = Flatten.page(store, pageId)
                val s = SplitView.renderScale(full.width, full.height, pane.width, pane.height)
                if (s >= 1f) full else Bitmap.createScaledBitmap(full, max(1, (full.width * s).roundToInt()), max(1, (full.height * s).roundToInt()), true)
                    .also { if (it !== full) full.recycle() }
            }.getOrNull()
        }
        if (bmp == null) failed = true
        bitmap = bmp
        scale = 1f; offset = Offset.Zero
    }

    Column(modifier.background(AppBackground)) {
        Row(
            Modifier.fillMaxWidth().background(ChromeColor).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.weight(1f)) {
                Text(
                    (shown?.name ?: "…") + " ▾", color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable {
                        menu = true
                    }.padding(6.dp),
                )
                LaunchedEffect(menu) {
                    if (menu) books = withContext(Dispatchers.IO) {
                        runCatching { notebooks.list() }.getOrDefault(emptyList())
                            .filter { it.id == current.id || !it.locked }.sortedByDescending { it.updatedAt }
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    (listOf(current) + books.filter { it.id != current.id }).forEach { nb ->
                        DropdownMenuItem(
                            text = { Text(if (nb.id == current.id) tr("%1\$s (buku ini)", nb.name) else nb.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = { menu = false; onRef(SideRef(nb.id, if (nb.id == current.id) SplitView.initial(current, currentIndex).index else 0)) },
                        )
                    }
                }
            }
            ToolButton("◀", enabled = index > 0) { onRef(ref.copy(index = index - 1)) }
            Text(if (shown != null) "${index + 1} / ${shown.pages.size}" else "", color = TextPrimary, fontSize = 13.sp)
            ToolButton("▶", enabled = shown != null && index < shown.pages.lastIndex) { onRef(ref.copy(index = index + 1)) }
            if (ref.bookId == current.id && index != currentIndex) ToolButton(tr("⇄ Tulis")) { onSwap() }
            ToolButton("✕") { onClose() }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { pane = it }
                .pointerInput(bitmap) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val next = (scale * zoom).coerceIn(1f, 6f)
                        // Zoom ke arah titik tengah cubitan, lalu geser; dibatasi supaya halaman tidak hilang dari panel.
                        val c = centroid - Offset(size.width / 2f, size.height / 2f)
                        val o = (offset - c) * (next / scale) + c + pan
                        val maxX = size.width * (next - 1f) / 2f; val maxY = size.height * (next - 1f) / 2f
                        scale = next
                        offset = Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
                    }
                }
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; offset = Offset.Zero }) },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = bitmap
            when {
                bmp != null -> Image(
                    bmp.asImageBitmap(), tr("Halaman %1\$s", index + 1),
                    Modifier.fillMaxSize().padding(6.dp).graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                    },
                    contentScale = ContentScale.Fit,
                )
                failed -> Text(tr("Halaman tidak bisa ditampilkan"), color = TextSecondary, fontSize = 13.sp)
                else -> Text(tr("Menyiapkan halaman…"), color = TextSecondary, fontSize = 13.sp)
            }
            if (ref.bookId == current.id && index == currentIndex) {
                Text(
                    tr("Halaman ini sedang kamu tulis"), color = TextPrimary, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).background(Overlay).padding(horizontal = 10.dp, vertical = 4.dp)
                        .widthIn(max = 320.dp),
                )
            }
        }
    }
}
