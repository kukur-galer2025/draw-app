package com.drawpaint.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.drawpaint.app.data.DocText
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.engine.TextDrag
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.tr
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import android.app.SearchManager
import android.widget.Toast
import com.drawpaint.app.engine.Stroke

/** Teks dokumen satu halaman dan bagian yang sedang dipilih. [reach] = kelonggaran sentuhan dalam piksel halaman. */
internal class DocPick(val text: DocText, private val reach: Float) {
    var from by mutableIntStateOf(0)
        private set
    var to by mutableIntStateOf(0)
        private set
    /** Pena atau jari masih menarik: menunya menunggu. */
    var dragging by mutableStateOf(false)
    private var first = 0
    private var last = 0
    val active get() = to > from

    fun clear() { from = 0; to = 0; dragging = false }
    fun all() { from = 0; to = text.length }
    val chosen get() = text.text(from, to)
    val boxes get() = text.boxes(from, to)
    val turn get() = text.turn(from, to)

    private fun word(x: Float, y: Float): Boolean {
        val w = text.word(x, y, reach) ?: return false
        first = w.first; last = w.last + 1; from = first; to = last
        return true
    }

    fun on(phase: TextDrag, x: Float, y: Float): Boolean {
        when (phase) {
            TextDrag.START -> { first = text.caret(x, y); last = first; from = first; to = first; dragging = true }
            TextDrag.MOVE -> {
                dragging = true
                // Kata yang ditahan jari selalu ikut terpilih, ke arah mana pun ditarik.
                val c = text.caret(x, y)
                from = min(first, c); to = max(last, c)
            }
            TextDrag.END -> dragging = false
            TextDrag.TAP -> { dragging = false; if (!word(x, y)) clear() }
            TextDrag.HOLD -> return word(x, y)
        }
        return true
    }

    /** Ujung pilihan digeser; melewati ujung satunya tidak membalik pilihannya. */
    fun pull(end: Boolean, x: Float, y: Float) {
        val c = text.caret(x, y)
        if (end) to = max(c, from + 1) else from = min(c, to - 1)
    }
}

internal object DocMarks {
    private const val STRIDE = Stroke.POINT_STRIDE

    /** Garis bawah ([across] false) atau coretan tengah di tiap baris yang dibaca ke arah [turn]: x, y, x, y, tebal. */
    fun lines(boxes: List<FloatArray>, across: Boolean, pxPerMm: Float, turn: Int = 0): List<FloatArray> = boxes.map { b ->
        val h = if (turn % 180 == 0) b[3] - b[1] else b[2] - b[0]
        val w = max(0.35f * pxPerMm, h * 0.065f)
        val down = if (across) h * 0.56f else h * 0.93f
        when (turn) {
            90 -> floatArrayOf(b[0] + down, b[3], b[0] + down, b[1], w)
            180 -> floatArrayOf(b[2], b[3] - down, b[0], b[3] - down, w)
            270 -> floatArrayOf(b[2] - down, b[1], b[2] - down, b[3], w)
            else -> floatArrayOf(b[0], b[1] + down, b[2], b[1] + down, w)
        }
    }

    /** Tanda lurus (dari pilihan teks atau stabilo lurus) yang sebagian besar menutupi [boxes]. */
    fun under(strokes: List<VectorStroke>, boxes: List<FloatArray>): List<VectorStroke> = strokes.filter { s ->
        val p = s.points
        if (s.obj != null || p.size != STRIDE * 2) return@filter false
        // Sepanjang sumbu x (0) atau y (1).
        val along = if (abs(p[1] - p[STRIDE + 1]) <= 1f) 0 else if (abs(p[0] - p[STRIDE]) <= 1f) 1 else return@filter false
        val a = min(p[along], p[STRIDE + along]); val b = max(p[along], p[STRIDE + along]); val at = p[1 - along]
        val covered = boxes.filter { at > it[1 - along] && at < it[3 - along] }.sumOf { (min(b, it[2 + along]) - max(a, it[along])).coerceAtLeast(0f).toDouble() }
        covered >= (b - a) * 0.5f
    }
}

internal interface DocTextActions {
    fun copy()
    fun highlight(color: Int)
    fun line(across: Boolean)
    /** Null = tidak ada tanda di teks yang dipilih. */
    val unmark: (() -> Unit)?
    fun card()
    /** Null = pakai aplikasi penerjemah di perangkatnya. */
    val translate: (() -> Unit)?
}

/** Pilihan teks di atas halaman: sorotan, dua pegangan, dan menu di dekatnya. [top] dan [bottom] = tepi yang tertutup bar. */
@Composable
internal fun DocTextOverlay(pick: DocPick, engine: PaintEngine, colors: List<Int>, canMark: Boolean, actions: DocTextActions, top: Dp, bottom: Dp, modifier: Modifier = Modifier) {
    if (!pick.active) return
    val density = LocalDensity.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(engine) { val stop = engine.watchView { tick++ }; onDispose { stop() } }
    var area by remember { mutableStateOf(IntSize.Zero) }
    val m = remember(tick, engine) { engine.viewTransform() }
    val boxes = pick.boxes
    val quads = remember(m, boxes) { boxes.map { b -> floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3]).also(m::mapPoints) } }
    val tint = Accent.copy(alpha = 0.26f)
    Box(modifier.onSizeChanged { area = it }) {
        Canvas(Modifier.fillMaxSize()) {
            for (q in quads) drawPath(Path().apply { moveTo(q[0], q[1]); lineTo(q[2], q[3]); lineTo(q[4], q[5]); lineTo(q[6], q[7]); close() }, tint)
        }
        EndGrip(false, pick, engine, m)
        EndGrip(true, pick, engine, m)
        if (!pick.dragging && quads.isNotEmpty()) {
            var size by remember { mutableStateOf(IntSize.Zero) }
            val gap = with(density) { 14.dp.toPx() }; val edge = with(density) { 8.dp.toPx() }
            val upper = quads.minOf { q -> min(min(q[1], q[3]), min(q[5], q[7])) }; val lower = quads.maxOf { q -> max(max(q[1], q[3]), max(q[5], q[7])) }
            val mid = quads.first().let { (it[0] + it[2]) / 2 }
            val ceiling = with(density) { top.toPx() } + edge; val floor = area.height - with(density) { bottom.toPx() } - edge
            // Di atas baris pertama; kalau tidak muat, di bawah pegangan; kalau pilihannya setinggi layar, di tepi atas.
            val y = when {
                upper - gap - size.height >= ceiling -> upper - gap - size.height
                lower + gap * 2.6f + size.height <= floor -> lower + gap * 2.6f
                else -> ceiling
            }
            val x = (mid - size.width / 2).coerceIn(edge, max(edge, area.width - size.width - edge))
            Row(
                Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.alpha(if (size == IntSize.Zero) 0f else 1f).onSizeChanged { size = it }
                    .floating(Radii.button).solid().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                IconAction("copy", tr("Salin teks"), onClick = actions::copy)
                if (canMark) {
                    ToolDivider(false)
                    colors.forEach { c -> ColorDot(c, false, size = 24.dp, footprint = 38.dp, label = tr("Stabilo")) { actions.highlight(c) } }
                    IconAction("underline", tr("Garis bawah")) { actions.line(false) }
                    IconAction("strike", tr("Coret")) { actions.line(true) }
                    actions.unmark?.let { IconAction("eraser", tr("Hapus tanda"), onClick = it) }
                }
                More(pick, if (canMark) actions::card else null, actions.translate)
            }
        }
    }
}

@Composable
private fun More(pick: DocPick, onCard: (() -> Unit)?, onTranslate: (() -> Unit)?) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction("dots", tr("Lainnya"), selected = open) { open = true }
        AppMenu(open, { open = false }) {
            IconMenuItems(listOfNotNull(
                ShelfOption("select_many", tr("Pilih semua teks")) { pick.all() },
                onCard?.let { ShelfOption("cards", tr("Jadikan kartu"), onClick = it) },
                ShelfOption("language", tr("Terjemahkan")) { if (onTranslate != null) onTranslate() else send(context, Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, pick.chosen)) },
                ShelfOption("search", tr("Cari di web")) { send(context, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, pick.chosen.take(300))) },
                ShelfOption("share", tr("Bagikan")) { send(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, pick.chosen), null)) },
            )) { open = false }
        }
    }
}

private fun send(context: Context, intent: Intent) = try {
    context.startActivity(intent)
} catch (e: ActivityNotFoundException) {
    Toast.makeText(context, tr("Tidak ada aplikasi untuk ini di perangkatmu"), Toast.LENGTH_LONG).show()
}

/** Pegangan di ujung pilihan: garis setinggi baris dengan bulatan di bawahnya. */
@Composable
private fun EndGrip(end: Boolean, pick: DocPick, engine: PaintEngine, m: Matrix) {
    val e = pick.text.edge(if (end) pick.to else pick.from, end) ?: return
    val p = floatArrayOf(e[0], e[1], e[0], e[2]).also(m::mapPoints)
    val size = 44.dp; val half = with(LocalDensity.current) { size.toPx() / 2 }; val dot = with(LocalDensity.current) { 6.dp.toPx() }
    // Bulatannya menggantung ke luar pilihan supaya tidak menutupi hurufnya.
    val out = if (end) dot else -dot
    val at = remember { floatArrayOf(0f, 0f) }
    val color = Accent
    Canvas(Modifier.fillMaxSize()) { drawLine(color, Offset(p[0], p[1]), Offset(p[2], p[3]), 2.dp.toPx()) }
    Box(
        Modifier.offset { IntOffset((p[2] + out - half).roundToInt(), (p[3] + dot - half).roundToInt()) }.size(size)
            .semantics { contentDescription = if (end) tr("Ujung akhir pilihan teks") else tr("Ujung awal pilihan teks") }
            .pointerInput(engine) {
                detectDragGestures(
                    onDragStart = {
                        // Titik acuannya tengah baris, bukan bulatannya, supaya jari tidak memilih baris di bawahnya.
                        val now = pick.text.edge(if (end) pick.to else pick.from, end) ?: return@detectDragGestures
                        val c = floatArrayOf(now[0], (now[1] + now[2]) / 2).also { v -> engine.viewTransform().mapPoints(v) }
                        at[0] = c[0]; at[1] = c[1]; pick.dragging = true
                    },
                    onDragEnd = { pick.dragging = false }, onDragCancel = { pick.dragging = false },
                ) { change, by ->
                    change.consume()
                    at[0] += by.x; at[1] += by.y
                    val d = at.copyOf().also { v -> Matrix().apply { engine.viewTransform().invert(this) }.mapPoints(v) }
                    pick.pull(end, d[0], d[1])
                }
            },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(13.dp).background(color, CircleShape)) }
}
