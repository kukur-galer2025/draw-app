package com.drawpaint.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Element
import com.drawpaint.app.data.Elements
import com.drawpaint.app.data.Sticker
import com.drawpaint.app.data.StickerLine
import com.drawpaint.app.data.StickerText
import com.drawpaint.app.data.Stickers
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Gambar [sticker] seukuran aslinya di kertas ([pxPerMm] piksel per milimeter). Garis dan teks yang memakai warna pena
 * digambar dengan [ink]; stempel dan catatan tempel memakai warnanya sendiri.
 */
fun renderSticker(sticker: Sticker, pxPerMm: Float, ink: Int): Bitmap {
    val pad = 1.5f // mm, supaya ujung garis tebal tidak terpotong
    val w = ceil((sticker.width + pad * 2) * pxPerMm).toInt().coerceIn(1, 8192)
    val h = ceil((sticker.height + pad * 2) * pxPerMm).toInt().coerceIn(1, 8192)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.scale(pxPerMm, pxPerMm)
    c.translate(pad, pad)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    for (part in sticker.parts) {
        when (part) {
            is StickerLine -> {
                if (part.points.size < 4) continue
                val path = Path().apply {
                    moveTo(part.points[0], part.points[1])
                    var i = 2
                    while (i + 1 < part.points.size) { lineTo(part.points[i], part.points[i + 1]); i += 2 }
                    if (part.closed) close()
                }
                val fill = if (part.fillInk) ink else part.fill
                if (fill != null && part.closed) {
                    paint.style = Paint.Style.FILL; paint.color = fill
                    c.drawPath(path, paint)
                }
                if (part.stroke) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = part.width
                    paint.color = if (part.ink) ink else part.color
                    c.drawPath(path, paint)
                }
            }
            is StickerText -> {
                paint.style = Paint.Style.FILL
                paint.color = if (part.ink) ink else part.color
                paint.typeface = if (part.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                paint.textSize = part.size
                // Huruf tebal bisa lebih lebar dari perkiraan: kecilkan supaya tetap muat di dalam stiker.
                val room = if (part.center) minOf(part.x, sticker.width - part.x) * 2 - 1f else sticker.width - part.x - 1f
                val measured = paint.measureText(part.text)
                if (room > 0 && measured > room) paint.textSize = part.size * room / measured
                paint.textAlign = if (part.center) Paint.Align.CENTER else Paint.Align.LEFT
                c.drawText(part.text, part.x, part.y, paint)
            }
        }
    }
    return bmp
}

/** Terang gelapnya warna, 0..255. */
private fun light(c: Int) = 0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)

/**
 * Stiker bawaan dan simpanan pengguna. Pratinjaunya memakai warna pena di atas warna kertas halaman ini, jadi hasilnya
 * sudah terlihat sebelum dipasang.
 */
@Composable
internal fun StickerPanel(ink: Int, paper: Int, mine: List<Element>, elements: Elements, onPick: (Sticker) -> Unit, onUse: (Element) -> Unit, onRename: (Element, String) -> Unit, onDelete: (Element) -> Unit) {
    // Warna yang hampir sama dengan kertasnya tidak akan terlihat di pratinjau.
    val shown = if (abs(light(ink) - light(paper)) < 60) (if (light(paper) > 128) 0xFF1B1B1F.toInt() else 0xFFF5F5F7.toInt()) else ink or 0xFF000000.toInt()
    var renaming by remember { mutableStateOf<Element?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PartTitle(tr("Punyamu"))
            if (mine.isEmpty()) PanelNote(tr("Pilih tulisan atau gambar di halaman dengan alat Pilih, lalu Lainnya dan Simpan jadi stiker. Setelah itu bisa ditempel di halaman mana pun."))
            else Grid(mine) { e, m ->
                var menu by remember { mutableStateOf(false) }
                Box(m) {
                    val picture by produceState<Bitmap?>(null, e.id) { value = withContext(Dispatchers.IO) { runCatching { elements.preview(e.id) }.getOrNull() } }
                    Tile(e.name, picture, paper, { onUse(e) }, { menu = true })
                    IconMenu(menu, listOf(
                        ShelfOption("rename", tr("Ganti nama")) { renaming = e },
                        ShelfOption("delete", tr("Hapus"), danger = true) { onDelete(e) },
                    )) { menu = false }
                }
            }
            if (mine.isNotEmpty()) PanelNote(tr("Tekan lama untuk mengganti nama atau menghapus."))
        }
        Stickers.CATEGORIES.forEach { cat ->
            val items = Stickers.ALL.filter { it.category == cat }
            if (items.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PartTitle(cat)
                Grid(items) { s, m ->
                    val picture by produceState<Bitmap?>(null, s.id, shown) { value = withContext(Dispatchers.Default) { renderSticker(s, 3f, shown) } }
                    Tile(s.name, picture, paper, { onPick(s) }, null, m)
                }
            }
        }
    }
    renaming?.let { e -> NameSheet(tr("Ganti nama stiker"), e.name, tr("Simpan"), { renaming = null }, max = Elements.MAX_NAME) { renaming = null; onRename(e, it) } }
}

private const val COLUMNS = 3

@Composable
private fun <T> Grid(items: List<T>, item: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item(it, Modifier.weight(1f)) }
                repeat(COLUMNS - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(name: String, picture: Bitmap?, paper: Int, onClick: () -> Unit, onLong: (() -> Unit)?, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    Column(
        modifier.fillMaxWidth().pressScale(source).clip(Radii.button).combinedClickable(source, LocalIndication.current, role = Role.Button, onLongClick = onLong, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp).clip(Radii.button).background(Color(paper or 0xFF000000.toInt())).border(1.dp, ChromeBorder, Radii.button).padding(8.dp), contentAlignment = Alignment.Center) {
            picture?.let { FinePicture(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize()) }
        }
        Text(name, color = TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 4.dp))
    }
}
