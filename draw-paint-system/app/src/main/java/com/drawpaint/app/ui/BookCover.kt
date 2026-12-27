package com.drawpaint.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.drawpaint.app.data.Cover
import com.drawpaint.app.data.CoverPattern
import com.drawpaint.app.tr

/** Perbandingan lebar dan tinggi sampul di rak. */
internal const val COVER_RATIO = 0.75f

/** Bagian sampul yang ditempati punggung buku. */
private const val SPINE = 0.075f

/** Warna tulisan dan ikon di atas sampul. */
internal fun onCover(argb: Int): Color = if (Color(argb).luminance() > 0.4f) Color(0xFF23252B) else Color.White

/** Kontur sampul: sudut punggung hampir siku, sudut bukaan membulat, seperti buku bersampul keras. */
private fun coverPath(o: Offset, s: Size): Path {
    val inner = CornerRadius(s.width * 0.022f); val outer = CornerRadius(s.width * 0.062f)
    return Path().apply { addRoundRect(RoundRect(o.x, o.y, o.x + s.width, o.y + s.height, inner, outer, outer, inner)) }
}

/**
 * Sampul buku: warna rata, motif senada, lipatan punggung, dan tepi kertas yang menyembul di kanan bawah.
 * Semua ukuran mengikuti lebarnya, jadi sama rapinya di kartu besar maupun di daftar.
 */
internal fun DrawScope.drawCover(cover: Cover, topLeft: Offset = Offset.Zero, area: Size = size) {
    val edge = area.width * 0.018f
    val s = Size(area.width - edge, area.height - edge)
    // Blok kertas di belakang sampul.
    drawPath(coverPath(Offset(topLeft.x + edge, topLeft.y + edge), s), Color(0xFFD9DAE0))
    drawPath(coverPath(Offset(topLeft.x + edge / 2, topLeft.y + edge / 2), s), Color(0xFFFAFAFB))

    val base = Color(cover.color)
    val bright = base.luminance() > 0.4f
    val tint = if (bright) Color.Black else Color.White
    clipPath(coverPath(topLeft, s)) {
        drawRect(base, topLeft, s)
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent, Color.Black.copy(alpha = 0.07f)), topLeft.y, topLeft.y + s.height), topLeft, s)
        motif(cover.pattern, tint, topLeft, s)
        val spine = s.width * SPINE
        drawRect(Color.Black.copy(alpha = if (bright) 0.07f else 0.16f), topLeft, Size(spine, s.height))
        val hair = (s.width * 0.006f).coerceAtLeast(1f)
        drawRect(Color.Black.copy(alpha = if (bright) 0.14f else 0.24f), Offset(topLeft.x + spine, topLeft.y), Size(hair, s.height))
        drawRect(Color.White.copy(alpha = if (bright) 0.5f else 0.14f), Offset(topLeft.x + spine + hair, topLeft.y), Size(hair, s.height))
    }
}

private fun DrawScope.motif(p: CoverPattern, tint: Color, o: Offset, s: Size) {
    val w = s.width; val h = s.height
    val thin = Stroke((w * 0.008f).coerceAtLeast(1f))
    fun soft(a: Float) = tint.copy(alpha = a)
    // Karet penutup, seperti buku catatan saku.
    fun strap() {
        drawRect(Color.Black.copy(alpha = 0.22f), Offset(o.x + w * 0.865f, o.y), Size(w * 0.028f, h))
        drawRect(Color.White.copy(alpha = 0.10f), Offset(o.x + w * 0.865f, o.y), Size(w * 0.005f, h))
    }
    when (p) {
        CoverPattern.PLAIN -> strap()
        CoverPattern.LABEL -> strap()
        CoverPattern.BAND -> {
            drawRect(soft(0.13f), Offset(o.x, o.y + h * 0.60f), Size(w, h * 0.15f))
            drawRect(soft(0.32f), Offset(o.x, o.y + h * 0.60f), Size(w, thin.width))
            drawRect(soft(0.32f), Offset(o.x, o.y + h * 0.75f), Size(w, thin.width))
        }
        CoverPattern.ARCS -> for (i in 1..6) drawCircle(soft(0.30f - i * 0.03f), w * 0.15f * i, Offset(o.x + w, o.y + h), style = thin)
        CoverPattern.LINES -> for (i in 0..8) {
            val y = o.y + h * (0.93f - i * 0.055f)
            drawRect(soft(0.30f * (1f - i / 10f)), Offset(o.x + w * 0.16f, y), Size(w * (0.74f - i * 0.045f), thin.width))
        }
        CoverPattern.DOTS -> {
            val gap = w * 0.105f
            var y = h - gap * 0.8f; var row = 0
            while (row < 8) {
                var x = w - gap * 0.8f; var col = 0
                while (x > w * 0.14f) {
                    val fade = 1f - (row + col) / 11f
                    if (fade > 0.05f) drawCircle(soft(0.36f * fade), w * 0.016f, Offset(o.x + x, o.y + y))
                    x -= gap; col++
                }
                y -= gap; row++
            }
        }
        CoverPattern.BLOCK -> {
            drawRect(Color.Black.copy(alpha = 0.17f), Offset(o.x, o.y + h * 0.64f), Size(w, h * 0.36f))
            drawRect(soft(0.30f), Offset(o.x, o.y + h * 0.64f), Size(w, thin.width))
        }
        CoverPattern.PAGE -> Unit
    }
}

/**
 * Sampul buku di rak. [page] = gambar halaman pertama untuk motif "Halaman pertama"; [locked] = isinya tidak pernah ditampilkan.
 * Judulnya hanya tertulis di sampul berlabel, karena di rak nama buku sudah ada di bawahnya.
 */
@Composable
internal fun BookCover(
    cover: Cover, title: String, modifier: Modifier = Modifier, page: ImageBitmap? = null, paper: Color = Color.White,
    locked: Boolean = false, favorite: Boolean = false,
) {
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(COVER_RATIO)) {
        val w = maxWidth
        val shape = RoundedCornerShape(topStart = w * 0.022f, topEnd = w * 0.062f, bottomEnd = w * 0.062f, bottomStart = w * 0.022f)
        Canvas(Modifier.fillMaxSize().shadow(minOf(w * 0.03f, 5.dp), shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.35f))) { drawCover(cover) }
        val ink = onCover(cover.color)
        if (cover.pattern == CoverPattern.PAGE && !locked) Box(
            Modifier.fillMaxSize().padding(start = w * (SPINE + 0.014f), end = w * 0.018f, bottom = w * 0.018f)
                .clip(RoundedCornerShape(topEnd = w * 0.058f, bottomEnd = w * 0.058f)).background(paper),
        ) { page?.let { Image(it, null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop) } }
        if (cover.pattern == CoverPattern.LABEL) Box(
            Modifier.padding(start = w * 0.16f, top = w * 0.17f).width(w * 0.6f).height(w * 0.37f)
                .shadow(1.dp, RoundedCornerShape(w * 0.025f)).background(Color(0xFFFBFAF7), RoundedCornerShape(w * 0.025f)).padding(w * 0.04f),
        ) {
            // Huruf judul mengikuti lebar sampul, bukan ukuran huruf sistem: ini bagian dari gambar bukunya.
            val size = with(LocalDensity.current) { (w * 0.075f).toSp() }
            Text(title, color = lerp(Color(cover.color), Color.Black, 0.35f), fontWeight = FontWeight.Bold, fontSize = size, lineHeight = 1.25.em, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (locked) Icon(ToolIcons.of("lock"), tr("Terkunci"), Modifier.align(Alignment.Center).padding(start = w * SPINE).size(w * 0.2f), tint = ink.copy(alpha = 0.9f))
        if (favorite) Box(Modifier.align(Alignment.TopEnd).padding(top = w * 0.05f, end = w * 0.06f).size(24.dp).background(ChromeColor, CircleShape), contentAlignment = Alignment.Center) {
            Icon(ToolIcons.of("star_fill"), tr("Favorit"), Modifier.size(15.dp), tint = Favorite)
        }
    }
}
