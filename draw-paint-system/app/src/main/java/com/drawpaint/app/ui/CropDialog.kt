package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** NT-03: potong (dan putar) gambar sebelum ditempel ke halaman. */
@Composable
fun CropDialog(source: Bitmap, onDismiss: () -> Unit, onCrop: (Bitmap) -> Unit) {
    var bitmap by remember { mutableStateOf(source) }
    // Kotak potong dalam koordinat gambar.
    var rect by remember(bitmap) { mutableStateOf(floatArrayOf(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())) }
    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground.copy(alpha = 0.94f)).safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Potong gambar: seret sudut atau bagian tengah kotak."), color = TextPrimary, fontSize = 14.sp)
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val density = LocalDensity.current
                val boxW = with(density) { maxWidth.toPx() }
                val boxH = with(density) { maxHeight.toPx() }
                val scale = min(boxW / bitmap.width, boxH / bitmap.height)
                val dispW = bitmap.width * scale; val dispH = bitmap.height * scale
                val wDp = with(density) { dispW.toDp() }; val hDp = with(density) { dispH.toDp() }
                Box(Modifier.size(wDp, hDp)) {
                    Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    var handle by remember { mutableStateOf(-1) }
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(bitmap, scale) {
                            val grab = 28.dp.toPx()
                            detectDragGestures(
                                onDragStart = { p ->
                                    val r = rect
                                    val corners = listOf(r[0] to r[1], r[2] to r[1], r[2] to r[3], r[0] to r[3])
                                    handle = corners.indexOfFirst { (x, y) -> abs(x * scale - p.x) < grab && abs(y * scale - p.y) < grab }
                                        .takeIf { it >= 0 } ?: if (p.x / scale in r[0]..r[2] && p.y / scale in r[1]..r[3]) 4 else -1
                                },
                                onDragEnd = { handle = -1 },
                                onDrag = { change, d ->
                                    change.consume()
                                    val dx = d.x / scale; val dy = d.y / scale
                                    val r = rect.copyOf()
                                    val minSide = 16f
                                    val bw = bitmap.width.toFloat(); val bh = bitmap.height.toFloat()
                                    when (handle) {
                                        0 -> { r[0] = (r[0] + dx).coerceIn(0f, r[2] - minSide); r[1] = (r[1] + dy).coerceIn(0f, r[3] - minSide) }
                                        1 -> { r[2] = (r[2] + dx).coerceIn(r[0] + minSide, bw); r[1] = (r[1] + dy).coerceIn(0f, r[3] - minSide) }
                                        2 -> { r[2] = (r[2] + dx).coerceIn(r[0] + minSide, bw); r[3] = (r[3] + dy).coerceIn(r[1] + minSide, bh) }
                                        3 -> { r[0] = (r[0] + dx).coerceIn(0f, r[2] - minSide); r[3] = (r[3] + dy).coerceIn(r[1] + minSide, bh) }
                                        4 -> {
                                            val w = r[2] - r[0]; val h = r[3] - r[1]
                                            r[0] = (r[0] + dx).coerceIn(0f, bw - w); r[1] = (r[1] + dy).coerceIn(0f, bh - h)
                                            r[2] = r[0] + w; r[3] = r[1] + h
                                        }
                                        else -> return@detectDragGestures
                                    }
                                    rect = r
                                },
                            )
                        },
                    ) {
                        val l = rect[0] * scale; val t = rect[1] * scale; val r = rect[2] * scale; val b = rect[3] * scale
                        val shade = Color(0x99000000)
                        drawRect(shade, Offset.Zero, Size(size.width, t))
                        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                        drawRect(shade, Offset(0f, t), Size(l, b - t))
                        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
                        val hs = 10.dp.toPx()
                        listOf(Offset(l, t), Offset(r, t), Offset(r, b), Offset(l, b)).forEach {
                            drawRect(Color.White, Offset(it.x - hs / 2, it.y - hs / 2), Size(hs, hs))
                        }
                    }
                }
            }
            Text("${(rect[2] - rect[0]).roundToInt()} × ${(rect[3] - rect[1]).roundToInt()} px", color = TextSecondary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(tr("Putar 90°"), Modifier.weight(1f)) {
                    val m = Matrix().apply { postRotate(90f) }
                    bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
                }
                ToolButton(tr("Seluruh gambar"), Modifier.weight(1f)) {
                    rect = floatArrayOf(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(tr("Batal"), Modifier.weight(1f), onClick = onDismiss)
                ToolButton(tr("Pakai"), Modifier.weight(1f), selected = true) {
                    val x = rect[0].roundToInt().coerceIn(0, bitmap.width - 1)
                    val y = rect[1].roundToInt().coerceIn(0, bitmap.height - 1)
                    val w = max(1, min(bitmap.width - x, (rect[2] - rect[0]).roundToInt()))
                    val h = max(1, min(bitmap.height - y, (rect[3] - rect[1]).roundToInt()))
                    onCrop(Bitmap.createBitmap(bitmap, x, y, w, h))
                }
            }
        }
    }
}
