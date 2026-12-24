package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Color as AColor

private fun toHsv(color: Int): FloatArray = FloatArray(3).also { AColor.colorToHSV(color, it) }
private fun fromHsv(h: Float, s: Float, v: Float): Int = AColor.HSVToColor(floatArrayOf(h, s, v))

fun hexOf(color: Int) = String.format("%06X", color and 0xFFFFFF)

/**
 * CL-01: kotak saturasi/value + bilah hue, input hex.
 * CL-03: riwayat warna terakhir dan swatch bawaan.
 */
@Composable
fun ColorPicker(
    color: Int,
    recent: List<Int>,
    onColor: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val emit by rememberUpdatedState(onColor)
    // Hue disimpan terpisah supaya tidak hilang saat saturasi 0 (abu-abu).
    var hue by remember { mutableStateOf(toHsv(color)[0]) }
    val hsv = toHsv(color)
    LaunchedEffect(color) { if (hsv[1] > 0.02f && hsv[2] > 0.02f) hue = hsv[0] }
    val sat = hsv[1]
    val value = hsv[2]
    // Nilai terbaru untuk handler gestur yang dibuat sekali.
    val satNow by rememberUpdatedState(sat)
    val valueNow by rememberUpdatedState(value)

    // Mengikuti tinggi layar, supaya bilah hue di bawahnya langsung terlihat juga di HP.
    val squareHeight = (LocalConfiguration.current.screenHeightDp * 0.24f).coerceIn(84f, 234f).dp

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(squareHeight)
                .pointerInput(Unit) {
                    fun pick(o: Offset) {
                        val s = (o.x / size.width).coerceIn(0f, 1f)
                        val v = 1f - (o.y / size.height).coerceIn(0f, 1f)
                        emit(fromHsv(hue, s, v))
                    }
                    detectTapGestures { pick(it) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        val s = (change.position.x / size.width).coerceIn(0f, 1f)
                        val v = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                        emit(fromHsv(hue, s, v))
                    }
                },
        ) {
            val radius = CornerRadius(12.dp.toPx())
            drawRoundRect(Brush.horizontalGradient(listOf(Color.White, Color(fromHsv(hue, 1f, 1f)))), cornerRadius = radius)
            drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), cornerRadius = radius)
            val p = Offset(sat * size.width, (1f - value) * size.height)
            drawCircle(Color.White, 10.dp.toPx(), p, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.5f), 12.dp.toPx(), p, style = Stroke(1.dp.toPx()))
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(Unit) {
                    detectTapGestures { o ->
                        hue = (o.x / size.width).coerceIn(0f, 1f) * 360f
                        emit(fromHsv(hue, satNow.coerceAtLeast(0.05f), valueNow.coerceAtLeast(0.05f)))
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        hue = (change.position.x / size.width).coerceIn(0f, 1f) * 360f
                        emit(fromHsv(hue, satNow.coerceAtLeast(0.05f), valueNow.coerceAtLeast(0.05f)))
                    }
                },
        ) {
            val hues = (0..6).map { Color(fromHsv(it * 60f, 1f, 1f)) }
            drawRoundRect(Brush.horizontalGradient(hues), cornerRadius = CornerRadius(size.height / 2))
            val x = hue / 360f * size.width
            drawCircle(Color.White, size.height / 2f, Offset(x, size.height / 2f), style = Stroke(3.dp.toPx()))
        }

        HexField(color, onColor)

        if (recent.isNotEmpty()) {
            Text(tr("Terakhir dipakai"), color = TextSecondary, fontSize = 12.sp)
            SwatchGrid(recent, color, onColor)
        }
        Text(tr("Dasar"), color = TextSecondary, fontSize = 12.sp)
        SwatchGrid(DefaultSwatches, color, onColor)
    }
}

@Composable
private fun HexField(color: Int, onColor: (Int) -> Unit) {
    var text by remember(color) { mutableStateOf(hexOf(color)) }
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Canvas(Modifier.size(40.dp)) { drawRoundRect(Color(color), cornerRadius = CornerRadius(8.dp.toPx())) }
        OutlinedTextField(
            value = text,
            onValueChange = { v ->
                val clean = v.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                text = clean
                if (clean.length == 6) onColor((0xFF000000 or clean.toLong(16)).toInt())
            },
            prefix = { Text("#") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.padding(start = 12.dp).width(160.dp),
        )
    }
}

@Composable
private fun SwatchGrid(colors: List<Int>, selected: Int, onColor: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        colors.chunked(8).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { c -> Swatch(c, selected = c == selected, size = 28.dp) { onColor(c) } }
            }
        }
    }
}
