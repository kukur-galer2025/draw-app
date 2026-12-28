package com.drawpaint.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Flatten
import com.drawpaint.app.data.OpenBoard
import com.drawpaint.app.engine.PageFlow
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.shrunkBy
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

internal val PageFlow.label get() = when (this) {
    PageFlow.DOWN -> tr("Gulir ke bawah")
    PageFlow.SIDE -> tr("Geser ke samping")
    PageFlow.SPREAD -> tr("Dua halaman")
    PageFlow.SINGLE -> tr("Satu halaman")
}
internal val PageFlow.icon get() = when (this) { PageFlow.DOWN -> "flow_down"; PageFlow.SIDE -> "flow_side"; PageFlow.SPREAD -> "flow_spread"; PageFlow.SINGLE -> "flow_single" }
private val PageFlow.note get() = when (this) {
    PageFlow.DOWN -> tr("Semua halaman bersambung. Pena bisa langsung menulis di halaman mana pun yang terlihat.")
    PageFlow.SIDE -> tr("Satu halaman utuh per layar, berganti dengan sapuan jari.")
    PageFlow.SPREAD -> tr("Berdampingan seperti buku terbuka, untuk layar lebar.")
    PageFlow.SINGLE -> tr("Hanya halaman ini. Pindah lewat tombol, dan kertasnya bisa diputar dengan dua jari.")
}

/** Pilihan cara berpindah halaman; berlaku untuk semua buku di perangkat ini. */
@Composable
internal fun PageFlowPanel(flow: PageFlow, onPick: (PageFlow) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PageFlow.entries.forEach { f ->
            SelectCard(f == flow, { onPick(f) }, Modifier.fillMaxWidth(), label = f.label) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 34.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ToolIcons.of(f.icon), null, Modifier.size(28.dp), tint = if (f == flow) Accent else TextSecondary)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(f.label, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(f.note, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }
        }
    }
}

/** Halaman biasa yang bersambung di sekitar halaman [at]. [boards] = halaman mana yang papan tulis; papan berdiri sendiri. */
internal fun pageRun(boards: List<Boolean>, at: Int): IntRange {
    if (at !in boards.indices || boards[at]) return at..at
    var a = at; var b = at
    while (a > 0 && !boards[a - 1]) a--
    while (b < boards.lastIndex && !boards[b + 1]) b++
    return a..b
}

/** Tombol di bawah halaman terakhir, ikut bergerak bersama halamannya. [drop] = turun lagi sejauh ini. */
@Composable
internal fun StripTail(engine: PaintEngine, modifier: Modifier, drop: Dp = 0.dp, board: Boolean = false, onAdd: () -> Unit) {
    var at by remember(engine) { mutableStateOf<Offset?>(null) }
    // Halaman ditarik cukup jauh: dilepas sekarang berarti menambah halaman.
    var ready by remember(engine) { mutableStateOf(false) }
    val tick = rememberTick()
    DisposableEffect(engine) {
        val stop = engine.watchView {
            at = engine.stripEnd()?.let { Offset(it[0], it[1]) }
            val now = engine.pulled >= 1f
            if (now && !ready) tick()
            ready = now
        }
        onDispose { stop() }
    }
    if (at == null) return
    Box(modifier) {
        AppButton(if (board) (if (ready) tr("Lepas untuk membuka papan") else tr("Buka papan tulis")) else if (ready) tr("Lepas untuk menambah") else tr("Tambah halaman"), onAdd, Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
            layout(p.width, p.height) { at?.let { p.place((it.x - p.width / 2f).roundToInt(), (it.y - p.height / 2f + drop.toPx()).roundToInt()) } }
        }, if (ready) ButtonKind.FILL else ButtonKind.SOFT, if (board) "whiteboard" else "add", height = 40.dp)
    }
}

/** Menyiapkan gambar halaman lain untuk kanvas, satu per satu di latar. Permintaan terbaru didahulukan. */
internal class PagePictures(private val store: ArtworkStore) {
    private val queue = LinkedHashMap<String, Int>()
    private val bell = Channel<Unit>(Channel.CONFLATED)

    fun want(id: String, width: Int) { queue.remove(id); queue[id] = width; bell.trySend(Unit) }

    suspend fun run(engine: PaintEngine) {
        for (ring in bell) while (queue.isNotEmpty()) {
            // Gambar kecil dulu: kertas kosong yang lewat saat menggulir lebih mengganggu daripada gambar yang kurang tajam.
            val next = queue.entries.firstOrNull { it.value == 0 } ?: queue.entries.last()
            val id = next.key; val width = next.value
            queue.remove(id)
            val bmp = withContext(Dispatchers.IO) { runCatching { draw(id, width) }.getOrNull() }
            if (bmp != null) engine.putPageImage(id, bmp)
        }
    }

    private fun draw(id: String, width: Int): Bitmap? {
        if (width == 0 && !OpenBoard.has(store.meta(id))) store.reading(id) { BitmapFactory.decodeFile(File(store.dir(id), "thumb.png").path) }?.let { return it }
        val whole = Flatten.page(store, id)
        val w = if (width == 0) minOf(QUICK, whole.width) else minOf(width, whole.width)
        return whole.shrunkBy(w.toFloat() / whole.width).also { if (it !== whole) whole.recycle() }
    }

    private companion object { const val QUICK = 480 }
}
