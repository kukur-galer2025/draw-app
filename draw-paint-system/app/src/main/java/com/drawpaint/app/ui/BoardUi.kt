package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.tr
import kotlin.math.roundToInt

private val KNOB = 40.dp

/**
 * Tombol + di tepi kanan dan bawah papan [width]×[height]: papannya bertambah ke sisi itu. Mengikuti tepinya saat papan digeser, dan
 * hanya tampil kalau tepinya terlihat. [room] = bagian layar yang tertutup bar.
 */
@Composable
internal fun BoardEdges(engine: PaintEngine, width: Int, height: Int, room: Edges, modifier: Modifier, onExtend: (right: Boolean) -> Unit) {
    var moved by remember { mutableIntStateOf(0) }
    DisposableEffect(engine) { val stop = engine.watchView { moved++ }; onDispose { stop() } }
    BoxWithConstraints(modifier) {
        val full = constraints
        for (right in listOf(true, false)) if (PaperSize.extendBoard(width, height, right) != null) {
            // Letaknya dibaca saat menata, bukan saat menyusun: menggeser papan tidak menyusun ulang apa pun.
            Box(Modifier.offset {
                moved
                boardKnob(engine, width, height, right, room.start.toPx(), room.top.toPx(), full.maxWidth - room.end.toPx(), full.maxHeight - room.bottom.toPx(), KNOB.toPx()) ?: IntOffset(-10_000, 0)
            }.size(KNOB).floating(CircleShape, 6.dp), contentAlignment = Alignment.Center) {
                IconBtn("add", if (right) tr("Lebarkan papan ke kanan") else tr("Panjangkan papan ke bawah"), { onExtend(right) }, tint = Accent, size = KNOB, iconSize = 20.dp)
            }
        }
    }
}

/** Sudut kiri atas tombol selebar [side] di tengah tepi papan yang terlihat di ([l], [t], [r], [b]); null = tepinya tidak terlihat. */
private fun boardKnob(engine: PaintEngine, width: Int, height: Int, right: Boolean, l: Float, t: Float, r: Float, b: Float, side: Float): IntOffset? {
    if (engine.visiblePage() == null) return null
    val p = floatArrayOf(0f, 0f, width.toFloat(), height.toFloat()).also { engine.viewTransform().mapPoints(it) }
    val edge = if (right) p[2] else p[3]
    val low = if (right) l else t; val high = if (right) r else b
    if (edge < low + side || edge > high + side / 2f) return null
    // Setengahnya di luar papan, supaya sedikit mungkin menutupi tempat menulis.
    val across = (edge - side / 2f).coerceAtMost(high - side)
    val from = maxOf(if (right) p[1] else p[0], if (right) t else l); val to = minOf(if (right) p[3] else p[2], if (right) b else r)
    if (to - from < side) return null
    val along = (from + to - side) / 2f
    return if (right) IntOffset(across.roundToInt(), along.roundToInt()) else IntOffset(along.roundToInt(), across.roundToInt())
}

/** Bagian papan yang terlihat di bawah ini dianggap terlalu sempit untuk tahu sedang ada di mana. */
private const val MAP_BELOW = 0.6f
private val MAP_SIDE = 168.dp

/**
 * Peta mini papan tulis, muncul saat papannya diperbesar. Kotaknya = bagian yang terlihat; ketuk atau geser untuk pindah ke
 * sana. [picture] = gambar mini halamannya.
 */
@Composable
internal fun BoardMap(engine: PaintEngine, width: Int, height: Int, picture: Bitmap?, modifier: Modifier = Modifier) {
    var seen by remember { mutableStateOf<FloatArray?>(null) }
    DisposableEffect(engine) {
        fun look() { seen = engine.visiblePage() }
        look()
        val stop = engine.watchView(::look)
        onDispose { stop() }
    }
    val near by remember(width, height) { derivedStateOf { seen?.let { (it[2] - it[0]) * (it[3] - it[1]) < MAP_BELOW * width * height } == true } }
    AnimatedVisibility(near, modifier, enter = fadeIn(soft(Motion.TOOLBAR)), exit = fadeOut(soft(Motion.TOOLBAR))) {
        val k = MAP_SIDE / maxOf(width, height)
        Box(
            Modifier.floating(Radii.small, 6.dp).size(k * width, k * height).clip(Radii.small).solid()
                .semantics { contentDescription = tr("Peta papan") }
                .pointerInput(engine, width, height) {
                    awaitEachGesture {
                        fun go(p: Offset) = engine.centerOn(p.x / size.width * width, p.y / size.height * height)
                        val down = awaitFirstDown()
                        down.consume(); go(down.position)
                        drag(down.id) { it.consume(); go(it.position) }
                    }
                },
        ) {
            if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.fillMaxSize()) {
                val s = seen ?: return@Canvas
                val x = size.width / width; val y = size.height / height
                val at = Offset(s[0] * x, s[1] * y); val span = Size((s[2] - s[0]) * x, (s[3] - s[1]) * y)
                drawRect(Accent.copy(alpha = 0.12f), at, span)
                drawRect(Accent, at, span, style = Stroke(2.dp.toPx()))
            }
        }
    }
}
