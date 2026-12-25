package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.Playback

@Composable
private fun SpeedMenu(open: Boolean, speed: Float, onSpeed: (Float) -> Unit, skipSilence: Boolean? = null, onSkipSilence: (Boolean) -> Unit = {}, onDismiss: () -> Unit) {
    DropdownMenu(open, onDismiss, containerColor = if (AppTheme.dark) ChromeRaised else ChromeColor, shape = RoundedCornerShape(14.dp)) {
        Playback.SPEEDS.forEach { s ->
            DropdownMenuItem(
                text = { Text(Playback.label(s), color = if (s == speed) Accent else TextPrimary, fontSize = 15.sp, fontWeight = if (s == speed) FontWeight.SemiBold else FontWeight.Normal) },
                onClick = { onDismiss(); onSpeed(s) },
            )
        }
        if (skipSilence != null) DropdownMenuItem(
            text = { Text((if (skipSilence) "✓ " else "") + tr("Lewati bagian hening"), color = if (skipSilence) Accent else TextPrimary, fontSize = 15.sp) },
            onClick = { onDismiss(); onSkipSilence(!skipSilence) },
        )
    }
}

/** Baris lompat 10 detik dan kecepatan di bawah garis waktu rekaman. */
@Composable
fun PlaybackControls(speed: Float, onSkip: (Long) -> Unit, onSpeed: (Float) -> Unit, skipSilence: Boolean = false, quietMs: Long? = null, onSkipSilence: (Boolean) -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    val speedText = tr("Kecepatan %1\$s", Playback.label(speed))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToolButton(tr("−10 dtk"), Modifier.weight(1f)) { onSkip(-Playback.SKIP_MS) }
        ToolButton(tr("+10 dtk"), Modifier.weight(1f)) { onSkip(Playback.SKIP_MS) }
        Box(Modifier.weight(1.3f)) {
            ToolButton(speedText, Modifier.fillMaxWidth(), selected = speed != 1f) { menu = true }
            SpeedMenu(menu, speed, onSpeed) { menu = false }
        }
    }
    SwitchRow(tr("Lewati bagian hening"), skipSilence, onSkipSilence)
    if (skipSilence) Text(
        when {
            quietMs == null -> tr("Mencari bagian hening…")
            quietMs < 1000 -> tr("Tidak ada bagian hening yang jelas di rekaman ini.")
            else -> tr("%1\$s hening dilewati", formatMs(quietMs))
        }, color = TextSecondary, fontSize = 11.sp)
}

/** Pemutar kecil di atas halaman saat panel Rekam ditutup: rekaman tetap bisa dijeda sambil membaca catatan. */
@Composable
fun MiniPlayer(
    playback: PlaybackState, speed: Float, onPlay: () -> Unit, onPause: () -> Unit, onSkip: (Long) -> Unit, onSpeed: (Float) -> Unit,
    onClose: () -> Unit, modifier: Modifier = Modifier, skipSilence: Boolean = false, onSkipSilence: (Boolean) -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    Surface(modifier, color = Overlay, shape = RoundedCornerShape(16.dp), border = androidx.compose.foundation.BorderStroke(1.dp, ChromeBorder)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val back = tr("Mundur 10 detik"); val ahead = tr("Maju 10 detik")
            TextButton(onClick = { onSkip(-Playback.SKIP_MS) }, Modifier.widthIn(min = 44.dp).semantics { contentDescription = back }) { Text("−10", color = TextPrimary) }
            if (playback.playing) IconAction("pause", tr("Jeda"), onClick = onPause) else IconAction("play", tr("Putar"), onClick = onPlay)
            TextButton(onClick = { onSkip(Playback.SKIP_MS) }, Modifier.widthIn(min = 44.dp).semantics { contentDescription = ahead }) { Text("+10", color = TextPrimary) }
            Text(formatMs(playback.positionMs), color = TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 2.dp))
            Box {
                val speedText = tr("Kecepatan %1\$s", Playback.label(speed))
                TextButton(onClick = { menu = true }, Modifier.widthIn(min = 44.dp).semantics { contentDescription = speedText }) { Text(Playback.label(speed), color = Accent) }
                SpeedMenu(menu, speed, onSpeed, skipSilence, onSkipSilence) { menu = false }
            }
            IconAction("close", tr("Tutup pemutar"), onClick = onClose)
        }
    }
}
