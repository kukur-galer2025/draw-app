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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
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
import kotlinx.coroutines.launch

private class OnbPage(val title: Int, val body: Int, val art: DrawScope.() -> Unit)

/**
 * Panduan awal: tampil sekali untuk pengguna baru. [onDone] menerima true kalau pengguna
 * memilih "Buka buku contoh".
 */
@Composable
fun Onboarding(busy: Boolean = false, onDone: (createBook: Boolean) -> Unit) {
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
            if (!last) TextButton(onClick = { onDone(false) }) { Text(stringResource(R.string.onb_skip), color = TextSecondary) }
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
        val buttonColors = ButtonDefaults.buttonColors(containerColor = AccentFill, contentColor = OnAccent)
        if (last) {
            val open = @Composable { Button(onClick = { onDone(true) }, enabled = !busy, colors = buttonColors, modifier = Modifier.widthIn(min = 260.dp)) { Text(stringResource(if (busy) R.string.onb_preparing else R.string.onb_first_book)) } }
            val start = @Composable { TextButton(onClick = { onDone(false) }, enabled = !busy) { Text(stringResource(R.string.onb_start), color = TextSecondary) } }
            if (short) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { start(); open() }
            else { open(); start() }
        } else {
            Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, colors = buttonColors,
                modifier = Modifier.widthIn(min = 260.dp)) { Text(stringResource(R.string.onb_next)) }
            if (!short) Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun PageText(p: OnbPage, align: TextAlign) {
    Text(stringResource(p.title), fontSize = 28.sp, lineHeight = 34.sp, fontFamily = DisplayFont, color = TextPrimary,
        textAlign = align, modifier = Modifier.widthIn(max = 520.dp))
    Spacer(Modifier.height(10.dp))
    Text(stringResource(p.body), fontSize = 16.sp, color = TextSecondary, lineHeight = 23.sp,
        textAlign = align, modifier = Modifier.widthIn(max = 520.dp))
}

// ---------------------------------------------------------------- ilustrasi sederhana

private fun DrawScope.paper(): Pair<Offset, Size> {
    val w = size.width * 0.62f; val h = size.height * 0.82f
    val o = Offset((size.width - w) / 2, (size.height - h) / 2)
    val r = androidx.compose.ui.geometry.CornerRadius(12f)
    drawRoundRect(androidx.compose.ui.graphics.Color.White, o, Size(w, h), r)
    // Garis tepi: di mode terang latarnya hampir sama putihnya.
    drawRoundRect(Palette.Neutral300, o, Size(w, h), r, style = Stroke(2f))
    return o to Size(w, h)
}

private fun DrawScope.artNotebook() {
    // Buku kulit di belakang, halaman bergaris di depannya.
    val cover = Size(size.width * 0.66f, size.height * 0.86f)
    drawLeather(Palette.Leather[0], Offset(size.width * 0.06f, size.height * 0.04f), cover, spine = size.width * 0.06f)
    drawLine(Palette.Brass200, Offset(size.width * 0.2f, size.height * 0.11f), Offset(size.width * 0.42f, size.height * 0.11f), 4f, StrokeCap.Round)
    val o = Offset(size.width * 0.3f, size.height * 0.2f); val s = Size(size.width * 0.6f, size.height * 0.76f)
    drawRoundRect(androidx.compose.ui.graphics.Color.White, o, s, androidx.compose.ui.geometry.CornerRadius(8f))
    drawRoundRect(Palette.Neutral300, o, s, androidx.compose.ui.geometry.CornerRadius(8f), style = Stroke(2f))
    var y = o.y + s.height * 0.2f
    while (y < o.y + s.height - 16f) {
        drawLine(Palette.Neutral200, Offset(o.x + 14f, y), Offset(o.x + s.width - 14f, y), 2f); y += s.height * 0.1f
    }
    val ink = Path().apply {
        moveTo(o.x + 24f, o.y + s.height * 0.28f)
        cubicTo(o.x + s.width * 0.3f, o.y + s.height * 0.18f, o.x + s.width * 0.45f, o.y + s.height * 0.36f, o.x + s.width * 0.75f, o.y + s.height * 0.26f)
    }
    drawPath(ink, Palette.Green550, style = Stroke(5f, cap = StrokeCap.Round))
}

private fun DrawScope.artPen() {
    paper()
    val p = Path().apply {
        moveTo(size.width * 0.28f, size.height * 0.62f)
        cubicTo(size.width * 0.4f, size.height * 0.3f, size.width * 0.55f, size.height * 0.85f, size.width * 0.72f, size.height * 0.45f)
    }
    drawPath(p, Palette.Green550, style = Stroke(10f, cap = StrokeCap.Round))
    drawLine(Palette.Brass300, Offset(size.width * 0.62f, size.height * 0.2f), Offset(size.width * 0.86f, size.height * 0.5f), 18f, StrokeCap.Round)
}

private fun DrawScope.artRecord() {
    val c = Offset(size.width / 2, size.height / 2)
    drawCircle(Palette.Danger400.copy(alpha = 0.2f), size.minDimension * 0.46f, c)
    drawCircle(Palette.Danger400, size.minDimension * 0.22f, c)
    for (i in 0 until 9) {
        val x = size.width * (0.12f + i * 0.095f)
        val h = size.height * (0.06f + 0.05f * ((i * 7) % 4))
        drawLine(TextSecondary, Offset(x, size.height * 0.88f - h), Offset(x, size.height * 0.88f + h), 6f, StrokeCap.Round)
    }
}

private fun DrawScope.artShare() {
    val r = size.minDimension * 0.13f
    val a = Offset(size.width * 0.25f, size.height * 0.5f)
    val b = Offset(size.width * 0.75f, size.height * 0.28f)
    val d = Offset(size.width * 0.75f, size.height * 0.72f)
    drawLine(Palette.Neutral300, a, b, 6f); drawLine(Palette.Neutral300, a, d, 6f)
    drawCircle(Palette.Brass300, r, a); drawCircle(Palette.Success300, r, b); drawCircle(Palette.Neutral400, r, d)
}
