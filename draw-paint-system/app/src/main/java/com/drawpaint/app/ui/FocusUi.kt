package com.drawpaint.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.FocusTimer
import com.drawpaint.app.data.Focus
import com.drawpaint.app.data.FocusPhase
import com.drawpaint.app.data.FocusState
import com.drawpaint.app.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Jam yang berdetak sekali per detik selama [s] berjalan, tepat saat angkanya berganti. */
@Composable
private fun rememberNow(s: FocusState?): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(s) {
        now = System.currentTimeMillis()
        while (s != null && !s.paused) { delay((s.endsAt - now).mod(1000L) + 5); now = System.currentTimeMillis() }
    }
    return now
}

/** Pilih lama sesi lalu mulai; selama berjalan menampilkan sisa waktu. [framed] = kartu sendiri, bukan isi dialog. */
@Composable
internal fun FocusCard(modifier: Modifier = Modifier, framed: Boolean = true) {
    val context = LocalContext.current
    val s by FocusTimer.state.collectAsState()
    val now = rememberNow(s)
    var minutes by remember { mutableIntStateOf(FocusTimer.minutes(context)) }
    fun act(block: () -> Unit) { DrawPaintApp.ioScope.launch { block() } }
    // Ditolak pun timernya tetap jalan; hanya pemberitahuannya yang tidak muncul.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { act { FocusTimer.start(context, minutes) } }

    val frame = if (framed) Modifier.clip(RoundedCornerShape(12.dp)).background(ChromeColor).padding(16.dp) else Modifier.verticalScroll(rememberScrollState())
    Column(modifier.fillMaxWidth().then(frame), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val cur = s
        if (cur == null) {
            Text(tr("Belajar tanpa gangguan, lalu istirahat %1\$s menit. Menitnya masuk ke statistik belajar.", Focus.breakMinutes(minutes)), color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Focus.CHOICES.forEach { m -> ToolButton(tr("%1\$s mnt", m), Modifier.weight(1f), selected = m == minutes) { minutes = m } }
            }
            Button(onClick = {
                val ask = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (ask) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else act { FocusTimer.start(context, minutes) }
            }, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = AccentFill, contentColor = OnAccent)) {
                Text(tr("Mulai fokus %1\$s menit", minutes), fontSize = 15.sp)
            }
        } else {
            val left = cur.left(now)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (cur.phase == FocusPhase.FOCUS) tr("Sesi fokus") else tr("Istirahat"), color = TextSecondary, fontSize = 13.sp)
                Text(Focus.clock(left), color = TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Light, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
            }
            LinearProgressIndicator({ 1f - left.toFloat() / cur.lengthMs }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToolButton(if (cur.paused) tr("Lanjut") else tr("Jeda"), Modifier.weight(1f), selected = cur.paused) { act { FocusTimer.togglePause(context) } }
                ToolButton(if (cur.phase == FocusPhase.FOCUS) tr("Berhenti") else tr("Lewati istirahat"), Modifier.weight(1f)) { act { FocusTimer.stop(context) } }
            }
            // Tanpa izin ini Android boleh menunda alarm beberapa menit kalau aplikasinya ditutup.
            if (!ClassReminders.exactAllowed(context)) Column(Modifier.fillMaxWidth()) {
                Text(tr("Kalau aplikasi ditutup, tanda selesainya bisa terlambat."), color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                TextButton(modifier = Modifier.align(Alignment.End), onClick = {
                    if (Build.VERSION.SDK_INT >= 31) runCatching {
                        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:${context.packageName}")))
                    }
                }) { Text(tr("Izinkan tepat waktu")) }
            }
        }
    }
}

@Composable
internal fun FocusDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Timer fokus")) },
        text = { FocusCard(framed = false) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Tutup")) } },
    )
}

/** Sisa waktu kecil di kanvas; ketuk untuk membuka kendalinya. */
@Composable
internal fun FocusPill(s: FocusState, modifier: Modifier, onClick: () -> Unit) {
    val now = rememberNow(s)
    val label = tr("Timer fokus")
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(Overlay).clickable(onClick = onClick).semantics { contentDescription = label }
            .heightIn(min = 40.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(ToolIcons.of(if (s.paused) "pause" else "focus"), null, Modifier.size(16.dp), tint = if (s.phase == FocusPhase.FOCUS) Accent else TextSecondary)
        Text(Focus.clock(s.left(now)), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
    }
}
