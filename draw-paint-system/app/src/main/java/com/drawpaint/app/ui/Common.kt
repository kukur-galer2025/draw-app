package com.drawpaint.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp


val DefaultSwatches = listOf(
    0xFF1B1B1F, 0xFFFFFFFF, 0xFF6B7280, 0xFFE53935, 0xFFFB8C00, 0xFFFDD835,
    0xFF43A047, 0xFF00897B, 0xFF1E88E5, 0xFF5E35B1, 0xFFD81B60, 0xFF6D4C41,
).map { it.toInt() }

@Composable
fun LabeledSlider(
    label: String,
    value: String,
    current: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(value, color = TextSecondary, fontSize = 13.sp)
        }
        AppSlider(current, onChange, range = range, label = label)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = TextPrimary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
}

/**
 * Slider vertikal untuk rail tablet (ukuran dan opacity brush).
 * Nilai 0..1, atas = maksimum.
 */
@Composable
fun VerticalSlider(
    value: Float,
    onChange: (Float) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(onChange)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(36.dp)
                .height(170.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(ChromeRaised)
                .pointerInput(Unit) {
                    detectTapGestures { o -> current(1f - (o.y / size.height).coerceIn(0f, 1f)) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ -> current(1f - (change.position.y / size.height).coerceIn(0f, 1f)) }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val fillH = size.height * value.coerceIn(0f, 1f)
                drawRoundRect(
                    color = Accent.copy(alpha = 0.55f),
                    topLeft = Offset(0f, size.height - fillH),
                    size = Size(size.width, fillH),
                    cornerRadius = CornerRadius(size.width / 2f),
                )
            }
        }
        Text(label, color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Latar kotak-kotak untuk thumbnail transparan. */
@Composable
fun Checker(modifier: Modifier) {
    Canvas(modifier) {
        val cell = 6.dp.toPx()
        drawRect(Color(0xFFEDEDED))
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else cell
            while (x < size.width) {
                drawRect(Color(0xFFCFCFCF), Offset(x, y), Size(cell, cell))
                x += cell * 2
            }
            y += cell; row++
        }
    }
}
