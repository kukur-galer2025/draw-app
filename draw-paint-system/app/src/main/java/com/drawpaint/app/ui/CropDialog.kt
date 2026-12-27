package com.drawpaint.app.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.engine.Crop
import com.drawpaint.app.engine.CropMath
import com.drawpaint.app.tr
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Perbandingan sisi potongan; [ratio] null = bebas, 0 = seperti gambar aslinya. */
private enum class CropShape(val label: String, val ratio: Float?) {
    FREE(tr("Bebas"), null), ORIGINAL(tr("Asli"), 0f), SQUARE("1:1", 1f), WIDE("4:3", 4f / 3), TALL("3:4", 3f / 4), SCREEN("16:9", 16f / 9)
}

/** NT-03: potong, putar, atau cerminkan gambar sebelum ditempel ke halaman. */
@Composable
fun CropDialog(source: Bitmap, onDismiss: () -> Unit, onCrop: (Bitmap) -> Unit) = CropScreen(source, Crop.WHOLE, turns = true, onDismiss) { b, rect ->
    val x = rect[0].roundToInt().coerceIn(0, b.width - 1); val y = rect[1].roundToInt().coerceIn(0, b.height - 1)
    val w = max(1, min(b.width - x, (rect[2] - rect[0]).roundToInt())); val h = max(1, min(b.height - y, (rect[3] - rect[1]).roundToInt()))
    onCrop(Bitmap.createBitmap(b, x, y, w, h))
}

/** Atur bagian foto yang tampil di halaman. Gambarnya tetap utuh, jadi yang tersembunyi selalu bisa ditampilkan lagi. */
@Composable
fun TrimDialog(source: Bitmap, crop: Crop, onDismiss: () -> Unit, onCrop: (Crop) -> Unit) = CropScreen(source, crop, turns = false, onDismiss) { b, r ->
    onCrop(Crop((r[0] / b.width).coerceIn(0f, 1f), (r[1] / b.height).coerceIn(0f, 1f), (r[2] / b.width).coerceIn(0f, 1f), (r[3] / b.height).coerceIn(0f, 1f)))
}

@Composable
private fun CropScreen(source: Bitmap, crop: Crop, turns: Boolean, onDismiss: () -> Unit, onDone: (Bitmap, FloatArray) -> Unit) {
    var bitmap by remember { mutableStateOf(source) }
    var shape by remember { mutableStateOf(CropShape.FREE) }
    var rect by remember { mutableStateOf(floatArrayOf(crop.l * source.width, crop.t * source.height, crop.r * source.width, crop.b * source.height)) }
    fun ratio(s: CropShape = shape, b: Bitmap = bitmap) = if (s.ratio == 0f) b.width.toFloat() / b.height else s.ratio
    fun turn(m: Matrix) {
        bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        rect = CropMath.fit(bitmap.width.toFloat(), bitmap.height.toFloat(), ratio())
    }
    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconBtn("close", tr("Batal"), onDismiss)
                Text(if (turns) tr("Potong gambar") else tr("Pangkas foto"), color = TextPrimary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                AppButton(tr("Pakai"), { onDone(bitmap, rect) }, icon = "check")
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(CanvasSurround).padding(24.dp), contentAlignment = Alignment.Center) { CropArea(bitmap, rect, ratio()) { rect = it } }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                CropShape.entries.forEach { s ->
                    MiniChoice(s.label, s == shape) { shape = s; rect = CropMath.fit(bitmap.width.toFloat(), bitmap.height.toFloat(), ratio(s)) }
                }
                ToolDivider(false)
                if (turns) {
                    IconBtn("rotate", tr("Putar 90°"), { turn(Matrix().apply { postRotate(90f) }) })
                    IconBtn("flip", tr("Cerminkan"), { turn(Matrix().apply { postScale(-1f, 1f) }) })
                } else AppButton(tr("Tampilkan semua"), { shape = CropShape.FREE; rect = CropMath.fit(bitmap.width.toFloat(), bitmap.height.toFloat(), null) }, kind = ButtonKind.TEXT, height = 40.dp)
                if (turns) Text("${(rect[2] - rect[0]).roundToInt()} × ${(rect[3] - rect[1]).roundToInt()} px", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Gambar dengan kotak potongnya: seret sudut, sisi, atau bagian tengah. */
@Composable
private fun CropArea(bitmap: Bitmap, rect: FloatArray, ratio: Float?, onRect: (FloatArray) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val density = LocalDensity.current
    val scale = with(density) { min(maxWidth.toPx() / bitmap.width, maxHeight.toPx() / bitmap.height) }
    var held by remember { mutableIntStateOf(-1) }
    val now by rememberUpdatedState(rect); val change by rememberUpdatedState(onRect)
    Box(Modifier.size(with(density) { (bitmap.width * scale).toDp() }, with(density) { (bitmap.height * scale).toDp() })) {
        Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize().pointerInput(bitmap, scale, ratio) {
            val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
            awaitEachGesture {
                val down = awaitFirstDown()
                val start = now
                held = CropMath.handleAt(start, down.position.x / scale, down.position.y / scale, 28.dp.toPx() / scale, edges = ratio == null)
                if (held < 0) return@awaitEachGesture
                down.consume()
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    val d = c.position - down.position
                    change(CropMath.drag(start, held, d.x / scale, d.y / scale, w, h, ratio))
                    c.consume()
                }
                held = -1
            }
        }) {
            val l = rect[0] * scale; val t = rect[1] * scale; val r = rect[2] * scale; val b = rect[3] * scale
            val shade = Color(0x99000000)
            drawRect(shade, Offset.Zero, Size(size.width, t))
            drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(shade, Offset(0f, t), Size(l, b - t))
            drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
            // Garis sepertiga hanya selama diseret, supaya gambarnya terlihat bersih.
            if (held >= 0) for (i in 1..2) {
                val x = l + (r - l) * i / 3; val y = t + (b - t) * i / 3
                drawLine(Color.White.copy(alpha = 0.6f), Offset(x, t), Offset(x, b), 1.dp.toPx()); drawLine(Color.White.copy(alpha = 0.6f), Offset(l, y), Offset(r, y), 1.dp.toPx())
            }
            val arm = min(20.dp.toPx(), min(r - l, b - t) / 3)
            val bars = buildList {
                listOf(Triple(l, t, 1f to 1f), Triple(r, t, -1f to 1f), Triple(r, b, -1f to -1f), Triple(l, b, 1f to -1f)).forEach { (x, y, dir) ->
                    add(Offset(x, y) to Offset(x + arm * dir.first, y)); add(Offset(x, y) to Offset(x, y + arm * dir.second))
                }
                if (ratio == null) {
                    val half = arm / 2; val mx = (l + r) / 2; val my = (t + b) / 2
                    listOf(t, b).forEach { y -> add(Offset(mx - half, y) to Offset(mx + half, y)) }
                    listOf(l, r).forEach { x -> add(Offset(x, my - half) to Offset(x, my + half)) }
                }
            }
            // Putih di bawah, warna aksen di atasnya: terlihat di foto gelap, foto terang, dan latar di luar foto.
            for ((color, extra) in listOf(Color.White to 1.5.dp.toPx(), Accent to 0f)) {
                drawRect(color, Offset(l, t), Size(r - l, b - t), style = Stroke(1.5.dp.toPx() + extra))
                bars.forEach { (from, to) -> drawLine(color, from, to, 4.5.dp.toPx() + 2 * extra, StrokeCap.Round) }
            }
        }
    }
}
