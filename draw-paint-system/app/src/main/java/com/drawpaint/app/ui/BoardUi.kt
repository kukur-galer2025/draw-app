package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.AppSettings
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.drawpaint.app.data.PaperSize
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.tr
import kotlinx.coroutines.flow.first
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

/**
 * Peta kecil papan tulis dan besar zoomnya. Petanya meliputi semua isi papan dan bagian yang sedang dilihat; ketuk atau geser untuk
 * pindah ke sana. [version] berganti setiap kali papannya tersimpan.
 */
@Composable
internal fun BoardNavigator(engine: PaintEngine, page: String, width: Int, height: Int, version: Any?, settings: AppSettings, modifier: Modifier = Modifier) {
    var seen by remember { mutableStateOf<FloatArray?>(null) }
    var zoom by remember { mutableIntStateOf(100) }
    DisposableEffect(engine) {
        fun look() { seen = engine.visiblePage(); zoom = engine.zoomPercent() }
        look()
        val stop = engine.watchView(::look)
        onDispose { stop() }
    }
    var open by remember { mutableStateOf(settings.boardMap) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    var content by remember { mutableStateOf<FloatArray?>(null) }
    LaunchedEffect(engine, page, version, open) {
        if (!open) return@LaunchedEffect
        // Papan yang baru dibuka: sampai kanvasnya siap, isinya masih milik halaman sebelumnya.
        engine.state.first { it.ready && it.page == page }
        content = engine.contentBounds()
        engine.snapshot(MAP_PIXELS) { picture = it.asImageBitmap() }
    }
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedVisibility(open, enter = fadeIn(soft(Motion.TOOLBAR)), exit = fadeOut(soft(Motion.TOOLBAR))) {
            val area = seen?.let { mapArea(it, content, width.toFloat(), height.toFloat()) }
            val now by rememberUpdatedState(area)
            Box(
                Modifier.floating(Radii.small, 6.dp).size(MAP_SIDE, MAP_SIDE * 0.66f).clip(Radii.small).solid().semantics { contentDescription = tr("Peta papan") }
                    .pointerInput(engine) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            // Selama jari menempel petanya ikut bergerak, jadi acuannya yang saat disentuh.
                            val a = now ?: return@awaitEachGesture
                            fun go(p: Offset) = engine.centerOn(a[0] + p.x / size.width * (a[2] - a[0]), a[1] + p.y / size.height * (a[3] - a[1]))
                            down.consume(); go(down.position)
                            drag(down.id) { it.consume(); go(it.position) }
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val a = area ?: return@Canvas; val s = seen ?: return@Canvas
                    val k = size.width / (a[2] - a[0])
                    picture?.let { drawImage(it, dstOffset = IntOffset((-a[0] * k).roundToInt(), (-a[1] * k).roundToInt()), dstSize = IntSize((width * k).roundToInt(), (height * k).roundToInt())) }
                    val at = Offset((s[0] - a[0]) * k, (s[1] - a[1]) * k); val span = Size((s[2] - s[0]) * k, (s[3] - s[1]) * k)
                    drawRect(Accent.copy(alpha = 0.10f), at, span)
                    drawRect(Accent, at, span, style = Stroke(2.dp.toPx()))
                }
            }
        }
        Row(Modifier.floating(Radii.button, 6.dp).clip(Radii.button).solid(), verticalAlignment = Alignment.CenterVertically) {
            IconBtn("map", if (open) tr("Sembunyikan peta") else tr("Tampilkan peta"), { open = !open; settings.boardMap = open }, tint = if (open) Accent else null, size = 40.dp, iconSize = 20.dp)
            var menu by remember { mutableStateOf(false) }
            Box {
                val label = tr("Zoom %1\$s persen", zoom)
                Box(Modifier.height(40.dp).widthIn(min = 56.dp).clickable { menu = true }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                    Text("$zoom%", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                IconMenu(menu, listOf(
                    ShelfOption("expand", tr("Tampilkan semua isi")) { engine.fitToView() },
                    ShelfOption("search", tr("Ukuran nyata (100%)")) { engine.zoomBy(100f / engine.zoomPercent()) },
                )) { menu = false }
            }
            IconBtn("minus", tr("Perkecil"), { engine.zoomBy(1 / 1.4f) }, size = 40.dp, iconSize = 20.dp)
            IconBtn("add", tr("Perbesar"), { engine.zoomBy(1.4f) }, size = 40.dp, iconSize = 20.dp)
        }
    }
}

/** Warna kertas tempel: semuanya terang, supaya tulisan gelapnya selalu terbaca. */
internal val STICKY_COLORS = listOf(
    0xFFFFF1A6 to tr("Kuning"), 0xFFFFD9B0 to tr("Oranye"), 0xFFFFCBD6 to tr("Merah muda"), 0xFFD3EFC4 to tr("Hijau"), 0xFFC6E2FF to tr("Biru"), 0xFFDDD3FF to tr("Ungu"),
).map { (c, name) -> c.toInt() to name }

/** Pilih warna untuk memasang kertas tempel; [onConnect] = panah yang menghubungkannya. */
@Composable
internal fun StickyPanel(last: Int, onPlace: (Int) -> Unit, onConnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PanelNote(tr("Ketuk warnanya, lalu langsung mengetik. Kertasnya bisa digeser, diputar, dan diperbesar."))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            STICKY_COLORS.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (c, name) ->
                        val label = tr("Kertas tempel %1\$s", name)
                        Box(
                            Modifier.weight(1f).height(72.dp).clip(Radii.button).background(Color(c)).border(if (c == last) 2.dp else 1.dp, if (c == last) Accent else Color(0x1F000000), Radii.button)
                                .clickable(role = Role.Button) { onPlace(c) }.semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) { Icon(ToolIcons.of("add"), null, Modifier.size(20.dp), tint = Color(0x99000000)) }
                    }
                }
            }
        }
        SettingGroup(tr("Hubungkan")) {
            LinkRow(tr("Panah penghubung"), onConnect, note = tr("Tarik dari satu kertas ke kertas lain. Panahnya ikut saat kertasnya digeser."), icon = "connector")
        }
    }
}

private const val MAP_PIXELS = 1200

/** Bagian papan di peta: isi dan yang sedang terlihat, dengan sedikit jarak, berbanding 3:2. */
internal fun mapArea(seen: FloatArray, content: FloatArray?, w: Float, h: Float): FloatArray {
    val c = content ?: seen
    val l = minOf(seen[0], c[0]); val t = minOf(seen[1], c[1]); val r = maxOf(seen[2], c[2]); val b = maxOf(seen[3], c[3])
    val tall = maxOf((b - t) * 1.12f, (r - l) * 1.12f * 0.66f); val wide = tall / 0.66f
    val x = ((l + r - wide) / 2f).coerceIn(minOf(0f, w - wide), maxOf(0f, w - wide)); val y = ((t + b - tall) / 2f).coerceIn(minOf(0f, h - tall), maxOf(0f, h - tall))
    return floatArrayOf(x, y, x + wide, y + tall)
}
