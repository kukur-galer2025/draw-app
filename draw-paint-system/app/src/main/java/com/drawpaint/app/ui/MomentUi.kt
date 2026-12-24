package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.quietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Bagian penting di satu rekaman, ikut berubah saat ditandai dari editor atau notifikasi. */
@Composable
fun rememberMoments(file: File): List<Long> {
    val version by Moments.version.collectAsState()
    val moments by produceState(emptyList<Long>(), file.path, version) { value = withContext(Dispatchers.IO) { Moments.load(file) } }
    return moments
}

/** Tombol melayang selama merekam: waktu berjalan dan "★ Penting" untuk menandai detik ini. */
@Composable
fun RecordingPill(elapsedMs: Long, count: Int, onStar: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, color = Overlay, shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(10.dp).background(RecordingDot, CircleShape))
            Text(formatMs(elapsedMs), color = TextPrimary, fontSize = 13.sp)
            TextButton(onClick = onStar) { Text(if (count > 0) tr("★ Penting (%1\$s)", count) else tr("★ Penting"), color = Favorite) }
        }
    }
}

/** Daftar tanda ★ satu rekaman: ketuk untuk memutar dari sana. Saat rekaman ini diputar, detiknya juga bisa ditandai. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MomentsRow(file: File, moments: List<Long>, playingAt: Long?, onPlayAt: (Long) -> Unit) {
    var removing by remember { mutableStateOf(false) }
    fun change(op: (List<Long>) -> List<Long>) { DrawPaintApp.ioScope.launch { quietly { Moments.update(file, op) } } }
    if (moments.isEmpty() && playingAt == null) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (moments.isNotEmpty()) Text(if (removing) tr("Ketuk tanda yang mau dihapus") else tr("Bagian penting"), color = TextSecondary, fontSize = 11.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            moments.forEach { ms ->
                ToolButton((if (removing) "✕ " else "★ ") + formatMs(ms)) {
                    if (removing) change { it - ms } else onPlayAt(Moments.playFrom(ms))
                }
            }
            if (playingAt != null && !removing) ToolButton(tr("＋ ★ detik ini")) { change { Moments.add(it, playingAt) } }
            if (moments.isNotEmpty()) TextButton(onClick = { removing = !removing }) { Text(if (removing) tr("Selesai") else tr("Hapus tanda"), fontSize = 12.sp) }
        }
    }
}
