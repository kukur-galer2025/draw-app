package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Sticker
import com.drawpaint.app.data.StickerLine
import com.drawpaint.app.data.StickerText
import com.drawpaint.app.data.Stickers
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

/** Pilih stiker. Pratinjau memakai warna pena aktif di atas kertas putih. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StickerDialog(ink: Int, onDismiss: () -> Unit, onPick: (Sticker) -> Unit) {
    // Warna sangat terang tidak terlihat di pratinjau putih: pratinjau memakai hitam untuk warna seperti itu.
    val previewInk = remember(ink) {
        val r = (ink shr 16) and 0xFF; val g = (ink shr 8) and 0xFF; val b = ink and 0xFF
        if (0.299 * r + 0.587 * g + 0.114 * b > 200) 0xFF1B1B1F.toInt() else ink or 0xFF000000.toInt()
    }
    val previews = remember(previewInk) { Stickers.ALL.associate { it.id to renderSticker(it, 3f, previewInk).asImageBitmap() } }
    AlertDialog(
        scrollable = false,
        onDismissRequest = onDismiss,
        title = { Text(tr("Stiker & elemen")) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Ketuk untuk menempatkan, lalu geser atau ubah ukurannya. Garis memakai warna pena aktif."), color = TextSecondary, fontSize = 12.sp)
                Stickers.CATEGORIES.forEach { cat ->
                    val items = Stickers.ALL.filter { it.category == cat }
                    if (items.isEmpty()) return@forEach
                    Text(cat, color = TextPrimary, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items.forEach { s ->
                            Column(
                                Modifier.size(width = 88.dp, height = 84.dp).clip(RoundedCornerShape(8.dp))
                                    .background(Color.White).clickable { onPick(s) }.padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.fillMaxWidth().height(50.dp), contentAlignment = Alignment.Center) {
                                    previews[s.id]?.let { Image(it, s.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                                }
                                Text(s.name, color = Color(0xFF1B1B1F), fontSize = 10.sp, maxLines = 1, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}
