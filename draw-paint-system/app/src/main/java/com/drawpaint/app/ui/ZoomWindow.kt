package com.drawpaint.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.I18n
import com.drawpaint.app.engine.Lens
import com.drawpaint.app.tr
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/** Perbesaran zoom tulis. */
internal val WRITE_ZOOM = 1.5f..6f
/** Bagian ruang kerja untuk bidang tulis; diubah dengan menarik bar kendalinya. */
internal val WRITE_SHARE = 0.25f..0.6f
/** Tinggi bar kendali zoom tulis. */
internal val ZOOM_BAR = 56.dp
/** Halaman di atas bidang tulis tidak lebih lebar dari ini, supaya di tablet cukup banyak baris yang terlihat. */
private val PAGE_MAX = 860.dp

internal interface ZoomActions {
    fun prev()
    fun next()
    fun newLine()
    fun auto(on: Boolean)
    fun zoom(v: Float)
    fun close()
}

/**
 * Halaman di atas bidang tulis dengan [box], yaitu bagian yang sedang diperbesar. Gambar halamannya dibuat mesin kanvas lewat
 * [onLens]; di sini kotak dan sentuhannya. Seret kotaknya untuk memindahkan, seret di luarnya untuk menggulir, atau ketuk
 * tempat yang mau ditulisi. [inset] = bagian yang tertutup bar alat, [origin] = letak komponen ini di kanvas (px).
 */
@Composable
internal fun ZoomPage(page: IntSize, box: FloatArray, inset: Edges, origin: Offset, onMove: (Float, Float) -> Unit, onLens: (Lens?) -> Unit, modifier: Modifier) {
    val name = tr("Halaman yang sedang ditulis. Ketuk atau seret untuk memindahkan area zoom.")
    val move by rememberUpdatedState(onMove)
    val lens by rememberUpdatedState(onLens)
    val now by rememberUpdatedState(box)
    DisposableEffect(Unit) { onDispose { lens(null) } }
    if (page.width <= 0 || page.height <= 0) return
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val edge = with(density) { 14.dp.toPx() }
        val l = with(density) { inset.start.toPx() }; val r = w - with(density) { inset.end.toPx() }; val top = with(density) { inset.top.toPx() }
        val scale = max(0.05f, min(r - l - 2 * edge, with(density) { PAGE_MAX.toPx() }) / page.width)
        val x = (l + r - page.width * scale) / 2f
        // Baris dokumen yang terlihat: [tall] tingginya, dan [low]..[high] batas gulirnya.
        val tall = (h - top) / scale
        val low = -edge / scale; val high = page.height - tall + edge / scale
        val scroll = remember { Animatable(0f) }
        fun clamp(v: Float) = if (high <= low) (page.height - tall) / 2f else v.coerceIn(low, high)
        val glide = soft<Float>(Motion.PANEL)
        LaunchedEffect(box, page, tall) {
            // Kotaknya selalu terlihat, dengan sedikit halaman di atas dan di bawahnya.
            val room = min((box[3] - box[1]) * 0.75f, (tall - (box[3] - box[1])) / 2f).coerceAtLeast(0f)
            val at = scroll.targetValue
            val to = clamp(if (box[1] - room < at) box[1] - room else if (box[3] + room > at + tall) box[3] + room - tall else at)
            if (to != at) scroll.animateTo(to, glide)
        }
        LaunchedEffect(origin, w, h, x, top, scale) {
            val area = floatArrayOf(origin.x, origin.y, origin.x + w, origin.y + h)
            snapshotFlow { scroll.value }.collect { lens(Lens(area, origin.x + x, origin.y + top - it * scale, scale)) }
        }
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = name }.pointerInput(page, scale, x, top, tall) {
            fun row(y: Float) = (y - top) / scale + scroll.value
            fun column(px: Float) = (px - x) / scale
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume()
                val from = now
                val slack = edge / scale
                val dx = column(down.position.x) - from[0]; val dy = row(down.position.y) - from[1]
                val holds = dx > -slack && dy > -slack && dx < from[2] - from[0] + slack && dy < from[3] - from[1] + slack
                val speed = VelocityTracker()
                var dragged = false
                var last = down.position
                scope.launch { scroll.stop() }
                while (true) {
                    val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    e.consume()
                    if (!e.pressed) {
                        if (!dragged) move(column(e.position.x) - (from[2] - from[0]) / 2f, row(e.position.y) - (from[3] - from[1]) / 2f)
                        else if (!holds && high > low) scope.launch {
                            scroll.updateBounds(low, high)
                            runCatching { scroll.animateDecay(-speed.calculateVelocity().y / scale, exponentialDecay()) }
                            scroll.updateBounds(null, null)
                        }
                        break
                    }
                    if (!dragged && (e.position - down.position).getDistance() < viewConfiguration.touchSlop) continue
                    dragged = true
                    if (holds) move(column(e.position.x) - dx, row(e.position.y) - dy)
                    else {
                        speed.addPosition(e.uptimeMillis, e.position)
                        val to = clamp(scroll.value - (e.position.y - last.y) / scale)
                        scope.launch { scroll.snapTo(to) }
                    }
                    last = e.position
                }
            }
        }) {
            val at = Offset(x + box[0] * scale, top + (box[1] - scroll.value) * scale)
            val area = Size((box[2] - box[0]) * scale, (box[3] - box[1]) * scale)
            val round = CornerRadius(5.dp.toPx())
            clipRect {
                drawRoundRect(Accent.copy(alpha = 0.10f), at, area, round)
                drawRoundRect(Accent, at, area, round, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

/**
 * Bar di antara halaman dan bidang tulis. Tarik ke atas atau ke bawah untuk mengubah tinggi bidang tulis.
 * [inset] = sisi yang tertutup bar alat; tombolnya tidak ditaruh di sana.
 */
@Composable
internal fun ZoomBar(zoom: Float, auto: Boolean, act: ZoomActions, inset: Edges, onDrag: (Dp) -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.height(ZOOM_BAR).background(ChromeColor).solid().draggable(rememberDraggableState { with(density) { onDrag(it.toDp()) } }, Orientation.Vertical)) {
        val wide = maxWidth - inset.start - inset.end >= 640.dp
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(1.dp).background(ChromeBorder))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(ChromeBorder))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp).size(36.dp, 4.dp).clip(CircleShape).background(ControlBorder))
        Row(Modifier.fillMaxSize().padding(start = 8.dp + inset.start, end = 8.dp + inset.end, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn("prev", tr("Geser ke kiri"), { act.prev() }, size = 44.dp)
            IconBtn("next", tr("Geser ke kanan"), { act.next() }, size = 44.dp)
            IconBtn("enter", tr("Baris baru"), { act.newLine() }, size = 44.dp)
            ToolDivider(false)
            if (wide) IconBtn("minus", tr("Perkecil"), { act.zoom((zoom - 0.5f).coerceIn(WRITE_ZOOM)) }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary)
            AppSlider(zoom, act::zoom, if (wide) Modifier.width(200.dp) else Modifier.weight(1f), WRITE_ZOOM, label = tr("Perbesaran"))
            if (wide) IconBtn("add", tr("Perbesar"), { act.zoom((zoom + 0.5f).coerceIn(WRITE_ZOOM)) }, size = 40.dp, iconSize = 20.dp, tint = TextSecondary)
            Text(String.format(I18n.locale, "%.1f×", zoom), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp))
            if (wide) {
                Spacer(Modifier.weight(1f))
                Row(Modifier.height(40.dp).choice(auto, { act.auto(!auto) }, role = Role.Switch).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Geser otomatis"), color = if (auto) AccentStrong else TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    CheckBadge(auto, size = 20.dp)
                }
                Spacer(Modifier.width(4.dp))
            } else IconBtn("advance", tr("Geser otomatis"), { act.auto(!auto) }, size = 44.dp, selected = auto)
            IconBtn("close", tr("Tutup zoom tulis"), { act.close() }, size = 44.dp, iconSize = 20.dp, tint = TextSecondary)
        }
    }
}

/** Bidang di sisi kanan bidang tulis: tulisan yang sampai ke sini membuat zoomnya bergeser. */
@Composable
internal fun AdvanceZone(modifier: Modifier) = Box(modifier.background(Accent.copy(alpha = 0.05f))) {
    Box(Modifier.align(Alignment.CenterStart).width(1.dp).height(1000.dp).background(Accent.copy(alpha = 0.22f)))
}
