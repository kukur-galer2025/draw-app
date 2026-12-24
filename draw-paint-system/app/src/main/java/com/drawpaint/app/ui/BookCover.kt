package com.drawpaint.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.drawpaint.app.R
import com.drawpaint.app.tr

/** Huruf judul (Marcellus, lisensi OFL). Hanya punya satu ketebalan: jangan dipasangi FontWeight. Isi tetap huruf sistem. */
val DisplayFont = FontFamily(Font(R.font.marcellus))

/** Judul dialog dan layar memakai [DisplayFont]. */
val DrawPaintTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontFamily = DisplayFont),
        titleLarge = titleLarge.copy(fontFamily = DisplayFont),
        titleMedium = titleMedium.copy(fontFamily = DisplayFont),
    )
}

/** Nomor warna sampul dari judul. Rumusnya sama dengan leatherOf di public/viewer.js, jadi satu buku sama warnanya di HP dan web. */
internal fun leatherIndex(title: String): Int = (title.codePoints().asLongStream().sum() % Palette.Leather.size).toInt()

internal fun leatherOf(title: String): Color = Palette.Leather[leatherIndex(title)]

/** Kulit dengan lipatan punggung di kiri dan kilau halus di kanan atas; sudut kanan lebih bulat, seperti buku sungguhan. */
internal fun DrawScope.drawLeather(color: Color, topLeft: Offset = Offset.Zero, area: Size = size, spine: Float = 8.dp.toPx(), corner: Float = 9.dp.toPx()) {
    val left = CornerRadius(corner / 3); val right = CornerRadius(corner)
    val shape = Path().apply {
        addRoundRect(RoundRect(topLeft.x, topLeft.y, topLeft.x + area.width, topLeft.y + area.height, left, right, right, left))
    }
    clipPath(shape) {
        drawRect(color, topLeft, area)
        drawRect(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.13f), Color.Transparent), Offset(topLeft.x + area.width * 0.78f, topLeft.y + area.height * 0.08f), area.height * 0.7f),
            topLeft, area,
        )
        val fold = spine * 1.9f
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.30f), 0.50f to Color.Black.copy(alpha = 0.08f), 0.58f to Color.White.copy(alpha = 0.12f),
                0.66f to Color.Black.copy(alpha = 0.24f), 1f to Color.Transparent, startX = topLeft.x, endX = topLeft.x + fold,
            ),
            topLeft, Size(fold, area.height),
        )
    }
}

/**
 * Sampul buku di rak: judul foil kuningan di atas kulit, halaman pertama menyembul dari bawah.
 * [page] null = belum ada gambar halaman; [locked] = isinya tidak ditampilkan.
 */
@Composable
internal fun BookCover(title: String, page: ImageBitmap?, paper: Color, locked: Boolean, favorite: Boolean, modifier: Modifier = Modifier) {
    val leather = leatherOf(title)
    Box(
        modifier.fillMaxWidth().aspectRatio(0.76f).drawBehind {
            // Tepi kertas terlihat tipis di kanan dan bawah sampul.
            val edge = 2.5.dp.toPx()
            drawRoundRect(Palette.Ivory, Offset(edge, edge), Size(size.width - edge, size.height - edge), CornerRadius(9.dp.toPx()))
            drawLeather(leather, area = Size(size.width - edge, size.height - edge))
        }.padding(start = 24.dp, top = 14.dp, end = 14.dp, bottom = 2.5.dp),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Huruf sistem sangat besar: judul dibatasi supaya kata tidak terpotong di sampul yang sempit.
            val size = with(LocalDensity.current) { minOf(18.sp.toPx(), 22.dp.toPx()).toSp() }
            Text(title, color = Palette.Brass200, fontFamily = DisplayFont, fontSize = size, lineHeight = 1.2.em, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (locked) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Icon(ToolIcons.of("lock"), tr("Terkunci"), Modifier.size(36.dp), tint = Palette.Brass200)
            } else Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(paper)) {
                page?.let { Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop) }
            }
        }
        if (favorite) Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp).clip(CircleShape).background(leather).padding(6.dp)) {
            Icon(ToolIcons.of("star"), tr("Favorit"), Modifier.size(16.dp), tint = Palette.Brass200)
        }
    }
}
