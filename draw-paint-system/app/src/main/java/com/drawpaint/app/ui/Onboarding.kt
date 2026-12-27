package com.drawpaint.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.R
import com.drawpaint.app.tr
import kotlinx.coroutines.launch
import com.drawpaint.app.data.CoverPattern
import com.drawpaint.app.data.Covers

private class OnbPage(val title: Int, val body: Int, val art: DrawScope.() -> Unit)

/**
 * Panduan awal: tampil sekali untuk pengguna baru, atau dibuka lagi dari Pengaturan ([again]). [onDone] menerima true
 * kalau pengguna memilih "Buka buku contoh".
 */
@Composable
fun Onboarding(busy: Boolean = false, again: Boolean = false, onDone: (createBook: Boolean) -> Unit) {
    val pages = listOf(
        OnbPage(R.string.onb_t1, R.string.onb_b1) { artNotebook() },
        OnbPage(R.string.onb_t2, R.string.onb_b2) { artPen() },
        OnbPage(R.string.onb_t3, R.string.onb_b3) { artRecord() },
        OnbPage(R.string.onb_t4, R.string.onb_b4) { artShare() },
    )
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex
    val short = shortScreen()
    Column(Modifier.fillMaxSize().background(AppBackground).padding(horizontal = 24.dp, vertical = if (short) 8.dp else 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (!last) AppButton(stringResource(R.string.onb_skip), { onDone(false) }, kind = ButtonKind.TEXT)
            else Spacer(Modifier.height(48.dp))
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
            val p = pages[i]
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (short) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    // HP mendatar: gambar di samping teks.
                    Canvas(Modifier.size(minOf(this@BoxWithConstraints.maxHeight, 160.dp))) { p.art(this) }
                    Column(Modifier.widthIn(max = 420.dp).weight(1f, fill = false).verticalScroll(rememberScrollState())) { PageText(p, TextAlign.Start) }
                } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Gambar mengecil di layar pendek supaya teksnya tidak terpotong; sisanya bisa digulir.
                    Canvas(Modifier.size((this@BoxWithConstraints.maxHeight * 0.36f).coerceIn(88.dp, 200.dp))) { p.art(this) }
                    Spacer(Modifier.height(if (this@BoxWithConstraints.maxHeight < 440.dp) 16.dp else 32.dp))
                    PageText(p, TextAlign.Center)
                }
            }
        }
        val pageLabel = stringResource(R.string.onb_page, pager.currentPage + 1, pages.size)
        Row(Modifier.padding(vertical = if (short) 8.dp else 16.dp).semantics { contentDescription = pageLabel }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pages.indices.forEach { i ->
                val w by animateDpAsState(if (i == pager.currentPage) 24.dp else 8.dp, label = "dot")
                val c by animateColorAsState(if (i == pager.currentPage) Accent else ChromeBorder, label = "dotColor")
                Box(Modifier.size(w, 8.dp).clip(CircleShape).background(c))
            }
        }
        val main = Modifier.widthIn(min = 260.dp)
        if (last && !again) {
            val open = @Composable { AppButton(stringResource(if (busy) R.string.onb_preparing else R.string.onb_first_book), { onDone(true) }, main, loading = busy, height = 52.dp) }
            val start = @Composable { AppButton(stringResource(R.string.onb_start), { onDone(false) }, kind = ButtonKind.TEXT, enabled = !busy) }
            if (short) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { start(); open() }
            else { open(); start() }
        } else {
            if (last) AppButton(tr("Selesai"), { onDone(false) }, main, height = 52.dp)
            else AppButton(stringResource(R.string.onb_next), { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, main, height = 52.dp)
            if (!short) Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun PageText(p: OnbPage, align: TextAlign) {
    Text(stringResource(p.title), fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = TextPrimary,
        textAlign = align, modifier = Modifier.widthIn(max = 520.dp))
    Spacer(Modifier.height(10.dp))
    Text(stringResource(p.body), fontSize = 16.sp, color = TextSecondary, lineHeight = 23.sp,
        textAlign = align, modifier = Modifier.widthIn(max = 520.dp))
}

// ---------------------------------------------------------------- ilustrasi sederhana

/** Ukuran gambar ditulis dalam satuan 200 × 200, lalu diskalakan ke ukuran kanvasnya. */
private val DrawScope.u get() = size.minDimension / 200f

/** Selembar kertas bergaris di kiri atas ([x], [y]). */
private fun DrawScope.sheet(x: Float, y: Float, w: Float, h: Float) {
    val r = CornerRadius(6 * u); val o = Offset(x * u, y * u); val s = Size(w * u, h * u)
    drawRoundRect(Color.White, o, s, r)
    // Garis tepi: di mode terang latarnya hampir sama putihnya.
    drawRoundRect(Palette.Neutral300, o, s, r, style = Stroke(1.2f * u))
    var line = y + 30f
    while (line < y + h - 10f) { drawLine(Palette.Neutral200, Offset((x + 11) * u, line * u), Offset((x + w - 11) * u, line * u), u); line += 17f }
}

/** Tulisan sambung di garis dasar [y]; [tall] = huruf ke berapa saja yang tinggi (seperti l dan t). */
private fun DrawScope.scribble(x: Float, y: Float, letters: Int, color: Color, vararg tall: Int) {
    val step = 8.4f; val path = Path()
    for (i in 0..letters * 24) {
        val t = i / 24f; val n = t.toInt()
        val high = if (n in tall) 19f else 9.5f
        val turn = t * 2 * Math.PI.toFloat() - Math.PI.toFloat() / 2
        val px = x + t * step + 3.2f * kotlin.math.cos(turn); val py = y - high / 2 - high / 2 * kotlin.math.sin(turn)
        if (i == 0) path.moveTo(px * u, py * u) else path.lineTo(px * u, py * u)
    }
    drawPath(path, color, style = Stroke(2.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.artNotebook() {
    // Buku di belakang, halaman bergaris di depannya.
    val cover = Size(size.width * 0.66f, size.height * 0.86f)
    drawCover(com.drawpaint.app.data.Cover(Covers.COLORS[0].argb, CoverPattern.ARCS), Offset(size.width * 0.06f, size.height * 0.04f), cover)
    sheet(62f, 42f, 118f, 150f)
    scribble(78f, 106f, 9, Accent, 0, 5)
    scribble(78f, 140f, 6, Accent, 2)
}

private fun DrawScope.artPen() {
    sheet(34f, 12f, 122f, 172f)
    scribble(50f, 76f, 9, Accent, 0, 5)
    scribble(50f, 110f, 7, Accent, 3)
    // Pena yang ujungnya tepat di akhir tulisan.
    val tip = Offset(111 * u, 109 * u); val far = Offset(172 * u, 25 * u)
    val len = (far - tip).getDistance(); val dir = (far - tip) / len; val side = Offset(-dir.y, dir.x)
    fun at(along: Float, across: Float) = tip + dir * (along * u) + side * (across * u)
    fun shape(color: Color, points: List<Offset>) = drawPath(Path().apply { points.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }; close() }, color)
    drawLine(Palette.Neutral800, at(28f, 0f), at(100f, 0f), 13 * u, StrokeCap.Round)
    shape(Palette.Neutral300, listOf(at(9f, -2.6f), at(24f, -6.5f), at(24f, 6.5f), at(9f, 2.6f)))
    shape(Palette.Neutral800, listOf(at(0f, 0f), at(9f, -2.6f), at(9f, 2.6f)))
    drawLine(Accent, at(84f, -6.5f), at(84f, 6.5f), 4 * u)
}

private fun DrawScope.artRecord() {
    sheet(39f, 8f, 122f, 156f)
    scribble(55f, 72f, 10, Palette.Neutral800, 2, 7)
    // Kata yang sedang diputar ikut disorot.
    drawRoundRect(AccentSoftArt, Offset(50 * u, 85 * u), Size(74 * u, 26 * u), CornerRadius(7 * u))
    scribble(55f, 106f, 8, Accent, 1, 6)
    // Pemutar di bawah halaman.
    val o = Offset(22 * u, 132 * u); val s = Size(156 * u, 48 * u); val r = CornerRadius(24 * u)
    drawRoundRect(Color.White, o, s, r); drawRoundRect(Palette.Neutral300, o, s, r, style = Stroke(1.2f * u))
    drawCircle(Palette.Danger500, 14 * u, Offset(48 * u, 156 * u))
    drawPath(Path().apply { moveTo(44 * u, 149.5f * u); lineTo(54.5f * u, 156 * u); lineTo(44 * u, 162.5f * u); close() }, Color.White)
    listOf(7f, 13f, 22f, 15f, 26f, 18f, 9f, 16f, 24f, 14f, 20f, 11f, 6f).forEachIndexed { i, h ->
        val x = (76 + i * 7.4f) * u
        drawLine(if (i < 6) Accent else Palette.Neutral300, Offset(x, (156 - h / 2) * u), Offset(x, (156 + h / 2) * u), 3.2f * u, StrokeCap.Round)
    }
}

private fun DrawScope.artShare() {
    sheet(39f, 20f, 122f, 164f)
    scribble(55f, 84f, 8, Accent, 0, 4)
    scribble(75f, 118f, 7, Palette.Success700, 2, 5)
    // Dua orang, masing-masing dengan warna tulisannya sendiri.
    fun person(x: Float, y: Float, color: Color) {
        val c = Offset(x * u, y * u)
        drawCircle(Color.White, 19 * u, c); drawCircle(color, 16.5f * u, c)
        drawCircle(Color.White, 5 * u, c - Offset(0f, 4.2f * u))
        drawArc(Color.White, 180f, 180f, true, c + Offset(-9.5f * u, 3.2f * u), Size(19 * u, 15 * u))
    }
    person(152f, 34f, Accent); person(152f, 146f, Palette.Success700)
}

/** Sorotan di atas kertas putih, jadi tidak ikut tema gelap. */
private val AccentSoftArt = Color(0xFFECECFF)
