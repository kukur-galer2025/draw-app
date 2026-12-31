package com.drawpaint.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.BoardFill
import com.drawpaint.app.data.Element
import com.drawpaint.app.data.Elements
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.VectorStroke
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

/** Tanda tangan sebagai tinta. */
internal object Signature {
    /** Lebar tanda tangan di kertas (mm) kalau tidak dipasang di kolom formulir. */
    private const val WIDE_MM = 45f
    /** Bidang gambarnya dianggap selebar ini (mm); menentukan tebal garisnya. */
    private const val PAD_MM = 90f
    private const val LINE_MM = 0.65f

    /** [lines] = titik x, y, tekanan, 0, waktu; bidang gambarnya selebar [width] piksel. Null = belum ada goresan. */
    fun clip(lines: List<FloatArray>, width: Float, color: Int, seed: () -> Long = BoardFill::seed): InkClip? {
        val mm = width / PAD_MM
        val pen = BrushPresets.notePen.copy(size = LINE_MM * mm, color = color, opacity = 1f)
        val ink = lines.filter { it.size >= 5 }.map { VectorStroke(pen, it, seed()) }
        val b = InkClip.boundsOf(ink) ?: return null
        return InkClip(mapOf(NotebookStore.INK_LAYER to ink), null, b, mm)
    }

    /** [c] dengan ukuran yang diinginkan di halaman: selebar [WIDE_MM], atau muat di [box] yang satu milimeternya [mm] piksel. */
    fun sized(c: InkClip, box: FloatArray?, mm: Float, far: Float = 1f): InkClip {
        val wide = if (box == null) WIDE_MM * mm * far else minOf((box[2] - box[0]) * 0.92f, (box[3] - box[1]) * 0.92f * c.width / max(1f, c.height))
        // Tanda tangan yang sangat tinggi dan sempit tidak menjadi raksasa.
        val fair = if (box == null) minOf(wide, WIDE_MM * 0.7f * mm * far * c.width / max(1f, c.height)) else wide
        return InkClip(c.strokes, null, c.bounds, mm * max(1f, c.width) / fair)
    }
}

/** Pilih tanda tangan yang tersimpan, atau tulis yang baru. Simpanannya hanya di perangkat ini dan di cadangannya. */
@Composable
internal fun SignatureSheet(store: ArtworkStore, onUse: (InkClip) -> Unit, onDismiss: () -> Unit) {
    val shelf = remember(store) { Elements(store, Elements.SIGNATURE) }
    val scope = rememberCoroutineScope(); val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val saved by produceState<List<Element>?>(null, version) { value = withContext(Dispatchers.IO) { runCatching { shelf.list() }.getOrDefault(emptyList()) } }
    var drawing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Element?>(null) }
    val list = saved ?: return
    if (drawing || list.isEmpty()) { SignaturePad(onBack = { if (list.isEmpty()) onDismiss() else drawing = false }) { clip, keep ->
        if (keep) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { shelf.save(clip, "") }.isSuccess }
            if (!ok) toastShort(context, tr("Tanda tangannya tidak bisa disimpan"))
            onUse(clip)
        } else onUse(clip)
    }; return }
    AppSheet(tr("Tanda tangan"), onDismiss, width = 480.dp, note = tr("Disimpan di perangkat ini dan di cadanganmu. Yang ditempel ikut bersama halamannya."), footer = {
        AppButton(tr("Tulis yang baru"), { drawing = true }, kind = ButtonKind.SOFT, icon = "sign")
    }) {
        list.forEach { e ->
            val picture by produceState<Bitmap?>(null, e.id) { value = withContext(Dispatchers.IO) { runCatching { shelf.preview(e.id) }.getOrNull() } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Selalu di atas putih: tintanya gelap di kedua tema.
                Box(Modifier.weight(1f).height(92.dp).clip(Radii.button).background(Color.White).border(1.dp, ControlBorder, Radii.button)
                    .clickable(role = Role.Button) { scope.launch { withContext(Dispatchers.IO) { shelf.load(e.id) }?.let(onUse) ?: toastShort(context, tr("Tanda tangannya tidak bisa dibuka")) } }
                    .semantics { contentDescription = tr("Pakai tanda tangan ini") }.padding(12.dp), contentAlignment = Alignment.Center) {
                    picture?.let { FinePicture(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize()) }
                }
                IconBtn("delete", tr("Hapus tanda tangan"), { removing = e }, tint = TextSecondary)
            }
        }
    }
    removing?.let { e ->
        ConfirmSheet(tr("Hapus tanda tangan?"), tr("Yang sudah ditempel di halaman tetap ada."), tr("Hapus"), { removing = null }) {
            removing = null
            scope.launch { withContext(Dispatchers.IO) { shelf.delete(e.id) }; version++ }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SignaturePad(onBack: () -> Unit, onDone: (InkClip, Boolean) -> Unit) {
    val lines = remember { mutableStateListOf<FloatArray>() }
    var now by remember { mutableStateOf<FloatArray?>(null) }
    var width by remember { mutableIntStateOf(0) }
    var blue by remember { mutableStateOf(false) }
    var keep by remember { mutableStateOf(true) }
    val color = if (blue) 0xFF1B3FA0.toInt() else 0xFF17171A.toInt()
    AppSheet(tr("Tulis tanda tangan"), onBack, width = 640.dp, scroll = false, footer = {
        AppButton(tr("Tulis ulang"), { lines.clear(); now = null }, kind = ButtonKind.TEXT, enabled = lines.isNotEmpty())
        AppButton(tr("Pakai"), { Signature.clip(lines, width.toFloat(), color)?.let { onDone(it, keep) } }, enabled = lines.isNotEmpty())
    }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2.2f).clip(Radii.card).background(Color.White).border(1.dp, ControlBorder, Radii.card).onSizeChanged { width = it.width }
            .semantics { contentDescription = tr("Bidang tanda tangan") }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val from = down.uptimeMillis
                    // Tekanan jari tidak bermakna; hanya pena yang menentukan tebal tipisnya.
                    fun press(v: Float) = if (down.type == PointerType.Stylus) v.coerceIn(0f, 1f) else 0.75f
                    var pts = floatArrayOf(down.position.x, down.position.y, press(down.pressure), 0f, 0f)
                    now = pts
                    while (true) {
                        val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        val add = ArrayList<Float>()
                        for (h in c.historical) add += listOf(h.position.x, h.position.y, press(c.pressure), 0f, (h.uptimeMillis - from).toFloat())
                        add += listOf(c.position.x, c.position.y, press(c.pressure), 0f, (c.uptimeMillis - from).toFloat())
                        c.consume()
                        if (!c.pressed) break
                        pts += add.toFloatArray(); now = pts
                    }
                    lines.add(pts); now = null
                }
            }, contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxSize()) {
                val y = size.height * 0.78f
                drawLine(Color(0xFFD5D6DC), Offset(size.width * 0.08f, y), Offset(size.width * 0.92f, y), 1.dp.toPx())
                val w = size.width / 90f * 0.65f
                for (p in lines + listOfNotNull(now)) {
                    if (p.size == 5) drawCircle(Color(color), w / 2, Offset(p[0], p[1]))
                    for (i in 5 until p.size step 5) drawLine(Color(color), Offset(p[i - 5], p[i - 4]), Offset(p[i], p[i + 1]), w * (0.7f + 0.3f * p[i + 2]), StrokeCap.Round)
                }
            }
            if (lines.isEmpty() && now == null) Text(tr("Tulis di sini dengan pena atau jari"), color = Color(0xFF6B6C76), fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ColorDot(0xFF17171A.toInt(), !blue, size = 28.dp, footprint = 44.dp, label = tr("Tinta hitam")) { blue = false }
            ColorDot(0xFF1B3FA0.toInt(), blue, size = 28.dp, footprint = 44.dp, label = tr("Tinta biru")) { blue = true }
            Spacer(Modifier.weight(1f))
        }
        ToggleRow(tr("Simpan untuk dipakai lagi"), keep, { keep = it }, inset = 0.dp)
    }
}
