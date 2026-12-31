package com.drawpaint.app.ui

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.FormField
import com.drawpaint.app.engine.PaintEngine
import com.drawpaint.app.tr
import kotlin.math.max
import kotlin.math.min

/** Sorotan kolom isian di atas halaman. [current] = yang sedang dituju, -1 = tidak ada. Sentuhan tetap sampai ke kanvas. */
@Composable
internal fun FormOverlay(fields: List<FormField>, done: Set<Int>, current: Int, engine: PaintEngine, modifier: Modifier = Modifier) {
    var view by remember { mutableIntStateOf(0) }
    DisposableEffect(engine) { val stop = engine.watchView { view++ }; onDispose { stop() } }
    val m = remember(view, engine) { Matrix(engine.viewTransform()) }
    val tint = Accent
    Canvas(modifier.clipToBounds()) {
        for ((i, f) in fields.withIndex()) {
            val b = f.box
            val q = floatArrayOf(b[0], b[1], b[2], b[1], b[2], b[3], b[0], b[3]).also(m::mapPoints)
            if (max(max(q[0], q[2]), max(q[4], q[6])) < 0f || min(min(q[0], q[2]), min(q[4], q[6])) > size.width) continue
            val path = Path().apply { moveTo(q[0], q[1]); lineTo(q[2], q[3]); lineTo(q[4], q[5]); lineTo(q[6], q[7]); close() }
            if (i !in done) drawPath(path, tint.copy(alpha = 0.14f))
            drawPath(path, tint.copy(alpha = if (i == current) 1f else 0.45f), style = Stroke((if (i == current) 2.dp else 1.dp).toPx()))
        }
    }
}

/** Ajakan mengisi, lalu penunjuk kolom selama mengisi. [at] = kolom yang dituju, -1 = belum ada. */
@Composable
internal fun FormBar(count: Int, done: Int, filling: Boolean, at: Int, label: String, onStart: () -> Unit, onHide: () -> Unit, onStep: (Int) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.floating(Radii.button).solid().padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!filling) {
            Text(tr("Ada %1\$s kolom isian", count), color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
            AppButton(tr("Isi formulir"), onStart, kind = ButtonKind.TEXT, height = 44.dp)
            IconAction("close", tr("Sembunyikan"), onClick = onHide)
        } else {
            Text(label.ifEmpty { if (at >= 0) tr("Kolom %1\$s dari %2\$s", at + 1, count) else tr("%1\$s dari %2\$s terisi", done, count) }, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
            IconAction("prev", tr("Kolom sebelumnya")) { onStep(-1) }
            IconAction("next", tr("Kolom berikutnya")) { onStep(1) }
            AppButton(tr("Selesai"), onDone, kind = ButtonKind.TEXT, height = 44.dp)
        }
    }

/** Pilihan kolom [f]. */
@Composable
internal fun FieldChoiceSheet(f: FormField, now: String, onPick: (String?) -> Unit, onDismiss: () -> Unit) =
    AppSheet(f.label.ifEmpty { tr("Pilih isinya") }, onDismiss, width = 440.dp) {
        f.options.forEachIndexed { i, o -> if (i > 0) RowDivider(); LinkRow(o, { onPick(o) }, trailing = if (o == now) "check" else null) }
        if (now.isNotEmpty()) { RowDivider(); LinkRow(tr("Kosongkan"), { onPick(null) }, danger = true, trailing = null) }
    }
