package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.CoverPattern
import com.drawpaint.app.data.Covers
import com.drawpaint.app.data.PageTemplate
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke

// ================================================================ kertas

/** Pola kertas pada resolusi kecil, digambar dengan kode yang sama seperti halaman aslinya. Disimpan sementara supaya gulir tidak menggambar ulang. */
@Composable
private fun rememberPattern(paper: PaperSpec, width: Int): Bitmap? {
    val key = remember(paper, width) { "kertas:$width:${paper.toJson()}" }
    val bmp by produceState(Thumbs.cached(key), key) {
        value = Thumbs.cached(key) ?: withContext(Dispatchers.Default) { runCatching { paper.renderPreview(width) }.getOrNull()?.also { Thumbs.keep(key, it) } }
    }
    return bmp
}

/** Selembar kertas kosong dengan polanya, digambar tepat di ukuran tampilnya. */
@Composable
fun PaperPreview(paper: PaperSpec, modifier: Modifier = Modifier, corner: Dp = 4.dp, lift: Dp = 0.dp) {
    var width by remember { mutableIntStateOf(0) }
    val image = rememberPattern(paper, width)?.asImageBitmap()
    Sheet(paper, modifier, corner, lift) { Box(Modifier.fillMaxSize().onSizeChanged { width = it.width }.drawBehind { image?.let { drawImage(it) } }) }
}

/** Gambar template seukuran halaman, jadi dibaca satu per satu supaya memorinya cukup. */
private val reading = Mutex()

/** Template buatan pengguna. */
@Composable
fun TemplatePreview(store: ArtworkStore, template: PageTemplate, paper: PaperSpec, modifier: Modifier = Modifier, corner: Dp = 4.dp, lift: Dp = 0.dp) {
    var width by remember { mutableIntStateOf(0) }
    val key = "template:${template.id}:$width"
    val bmp by produceState(Thumbs.cached(key), key) {
        if (width > 0) value = Thumbs.cached(key) ?: reading.withLock {
            withContext(Dispatchers.IO) { runCatching { PageTemplates(store).preview(template.id, width) }.getOrNull() }?.also { it.setHasMipMap(true); Thumbs.keep(key, it) }
        }
    }
    Sheet(paper, modifier, corner, lift) {
        Box(Modifier.fillMaxSize().onSizeChanged { width = it.width }) { bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
    }
}

@Composable
private fun Sheet(paper: PaperSpec, modifier: Modifier, corner: Dp, lift: Dp, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(corner)
    Box(modifier.aspectRatio(paper.widthMm / paper.heightMm).shadow(lift, shape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
        .clip(shape).background(Color(paper.color.argb)).border(1.dp, Color.Black.copy(alpha = 0.10f), shape)) { content() }
}

/** Kartu pilihan pola kertas: lembar aslinya diperkecil, nama di bawahnya, garis dan centang kalau dipilih. */
@Composable
fun PaperCard(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, sheet: @Composable () -> Unit) {
    SelectCard(selected, onClick, modifier, Radii.button, label = label, badge = 20.dp) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().aspectRatio(0.92f), contentAlignment = Alignment.Center) { sheet() }
            Text(label, color = if (selected) AccentStrong else TextPrimary, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center, maxLines = 2, minLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp).height(32.dp))
        }
    }
}

// ================================================================ warna sendiri

/** Titik pelangi: membuka pemilih warna. Setelah dipakai menampilkan warnanya sendiri. */
@Composable
internal fun CustomDot(color: Int?, onClick: () -> Unit, size: Dp = 36.dp) {
    if (color != null) { ColorDot(color, true, size = size, label = tr("Warna sendiri"), onClick = onClick); return }
    Box(Modifier.size(size + 12.dp).clip(CircleShape).choice(false, onClick, CircleShape, idle = Color.Transparent).semantics { contentDescription = tr("Warna sendiri") }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).clip(CircleShape).background(Brush.sweepGradient(RAINBOW)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(size * 0.52f).background(ChromeColor, CircleShape), contentAlignment = Alignment.Center) { Icon(ToolIcons.of("add"), null, Modifier.size(size * 0.36f), tint = TextPrimary) }
        }
    }
}

private val RAINBOW = listOf(0xFFE5484D, 0xFFF0A03C, 0xFFE9D24A, 0xFF4CB782, 0xFF3E8FD0, 0xFF8E6BD8, 0xFFE5484D).map { Color(it) }

/** Pilih warna bebas untuk sampul atau kertas. */
@Composable
internal fun ColorSheet(title: String, initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var color by remember { mutableIntStateOf(initial or (0xFF shl 24)) }
    AppSheet(title, onDismiss, width = 420.dp, footer = {
        AppButton(tr("Batal"), onDismiss, kind = ButtonKind.TEXT)
        AppButton(tr("Pakai warna ini"), { onPick(color) })
    }) { ColorPicker(color, emptyList(), { color = it or (0xFF shl 24) }) }
}

// ================================================================ sampul

/** Pemilih warna dan motif sampul, dipakai di "Buku baru" dan "Ganti sampul". [page] = lembar yang tampil di motif "Halaman pertama". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CoverPicker(cover: Cover, title: String, onChange: (Cover) -> Unit, modifier: Modifier = Modifier, page: ImageBitmap? = null, paper: Color = Color.White) {
    var custom by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Covers.COLORS.forEach { c -> ColorDot(c.argb, cover.color == c.argb, size = 36.dp, label = c.label) { onChange(cover.copy(color = c.argb)) } }
            CustomDot(cover.color.takeIf { c -> Covers.COLORS.none { it.argb == c } }, { custom = true })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CoverPattern.entries.forEach { p ->
                SelectCard(cover.pattern == p, { onChange(cover.copy(pattern = p)) }, Modifier.width(84.dp), Radii.button, label = p.label, badge = 20.dp) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        BookCover(Cover(cover.color, p), title, page = page, paper = paper)
                        Text(p.label, color = if (cover.pattern == p) AccentStrong else TextSecondary, fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2,
                            fontWeight = if (cover.pattern == p) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(top = 8.dp).height(28.dp))
                    }
                }
            }
        }
    }
    if (custom) ColorSheet(tr("Warna sampul"), cover.color, { custom = false }) { custom = false; onChange(cover.copy(color = it)) }
}

/** Contoh bentuk lembar (untuk ukuran dan orientasi): persegi panjang setinggi skalanya terhadap A3. */
@Composable
internal fun SheetShape(wMm: Float, hMm: Float, selected: Boolean, modifier: Modifier = Modifier) {
    val line = if (selected) Accent else TextSecondary; val fill = if (selected) AccentSelected else ChromeRaised
    Canvas(modifier.fillMaxSize()) {
        val s = minOf(size.height / 420f, size.width / 420f)
        val w = (wMm * s).coerceAtLeast(6f); val h = (hMm * s).coerceAtLeast(6f)
        val at = Offset((size.width - w) / 2f, size.height - h)
        val r = CornerRadius(2.dp.toPx())
        drawRoundRect(fill, at, Size(w, h), r)
        drawRoundRect(line, at, Size(w, h), r, style = Stroke(1.5.dp.toPx()))
    }
}

/** Judul kecil sebuah bagian di alur buku baru. */
@Composable
internal fun PartTitle(title: String, value: String? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (value != null) Text(value, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
