package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** Halaman yang ditampilkan di samping: buku [bookId], indeks halaman [index]. */
data class SideRef(val bookId: String, val index: Int)

object SplitView {
    /** Bagian ruang kerja untuk halaman samping. */
    val SHARE = 0.25f..0.65f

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
    /** Di sebelah kanvas (tablet), bukan di atasnya (HP). */
    beside: Boolean,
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
                OpenBoard.frame(store, pageId)?.let { f ->
                    val fit = minOf(pane.width / f.width().toFloat(), pane.height / f.height().toFloat())
                    return@runCatching OpenBoard.picture(store, pageId, (maxOf(f.width(), f.height()) * fit * 2f).toInt().coerceIn(1, 4096), f)
                }
                val full = Flatten.page(store, pageId)
                full.shrunkBy(SplitView.renderScale(full.width, full.height, pane.width, pane.height)).also { if (it !== full) full.recycle() }
            }.getOrNull()
        }
        if (bmp == null) failed = true
        bitmap = bmp
    }
    // Isi yang diperbarui teman tidak mengembalikan zoom-nya.
    LaunchedEffect(pageId, pane) { scale = 1f; offset = Offset.Zero }

    Column(modifier.background(AppBackground).solid()) {
        Row(
            Modifier.fillMaxWidth().background(ChromeColor).padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.clip(Radii.small).clickable(onClickLabel = tr("Pilih buku")) { menu = true }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(shown?.name.orEmpty(), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Icon(ToolIcons.of("down"), null, Modifier.size(16.dp), tint = TextSecondary)
                }
                LaunchedEffect(menu) {
                    if (menu) books = withContext(Dispatchers.IO) {
                        runCatching { notebooks.list() }.getOrDefault(emptyList())
                            .filter { it.id == current.id || !it.locked }.sortedByDescending { it.updatedAt }
                    }
                }
                IconMenu(menu, (listOf(current) + books.filter { it.id != current.id }).map { nb ->
                    ShelfOption("book", nb.name, selected = nb.id == ref.bookId, note = if (nb.id == current.id) tr("Buku ini") else null) {
                        onRef(SideRef(nb.id, if (nb.id == current.id) SplitView.initial(current, currentIndex).index else 0))
                    }
                }) { menu = false }
            }
            IconBtn("prev", tr("Halaman sebelumnya"), { onRef(ref.copy(index = index - 1)) }, enabled = index > 0, size = 44.dp, iconSize = 20.dp)
            Text(if (shown != null) "${index + 1} / ${shown.pages.size}" else "", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            IconBtn("next", tr("Halaman berikutnya"), { onRef(ref.copy(index = index + 1)) }, enabled = shown != null && index < shown.pages.lastIndex, size = 44.dp, iconSize = 20.dp)
            if (ref.bookId == current.id && index != currentIndex) IconBtn(if (beside) "swap_side" else "swap", tr("Tukar: tulis di halaman ini"), onSwap, size = 44.dp, iconSize = 20.dp)
            IconBtn("close", tr("Tutup"), onClose, size = 44.dp, iconSize = 20.dp)
        }
        HorizontalDivider(color = ChromeBorder)
        Box(
            Modifier.weight(1f).fillMaxWidth().background(CanvasSurround).clipToBounds().onSizeChanged { pane = it }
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
                    Modifier.fillMaxSize().padding(12.dp).graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                    },
                    contentScale = ContentScale.Fit,
                )
                failed -> Text(tr("Halaman tidak bisa ditampilkan"), color = TextSecondary, fontSize = 13.sp)
                else -> CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.dp)
            }
            if (ref.bookId == current.id && index == currentIndex) Text(
                tr("Halaman ini sedang kamu tulis"), color = TextPrimary, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).background(ChromeColor, Radii.pill).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** Pegangan di batas halaman samping, di sisi halaman itu supaya tidak mengurangi bidang tulis. Ukurannya baru berubah saat dilepas. */
@Composable
internal fun SplitHandle(beside: Boolean, onMove: (Float) -> Unit, modifier: Modifier = Modifier) {
    var drag by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onMove)
    val way = if (beside) Orientation.Horizontal else Orientation.Vertical
    Box(
        modifier.offset { if (beside) IntOffset(drag.roundToInt(), 0) else IntOffset(0, drag.roundToInt()) }
            .semantics { contentDescription = tr("Ubah lebar halaman samping") }
            .draggable(rememberDraggableState { drag += it }, way, onDragStarted = { held = true }, onDragStopped = { done(drag); drag = 0f; held = false }),
        contentAlignment = Alignment.Center,
    ) {
        if (held) Box((if (beside) Modifier.fillMaxHeight().width(2.dp) else Modifier.fillMaxWidth().height(2.dp)).align(if (beside) Alignment.CenterEnd else Alignment.BottomCenter).background(Accent))
        Box((if (beside) Modifier.size(5.dp, 44.dp) else Modifier.size(44.dp, 5.dp)).background(if (held) Accent else ControlBorder, Radii.pill))
    }
}
