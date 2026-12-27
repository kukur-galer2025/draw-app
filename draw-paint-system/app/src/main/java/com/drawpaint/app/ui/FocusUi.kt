package com.drawpaint.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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

/** Pilih lama sesi lalu mulai; selama berjalan menampilkan sisa waktunya. */
@Composable
internal fun FocusCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val s by FocusTimer.state.collectAsState()
    val now = rememberNow(s)
    var minutes by remember { mutableIntStateOf(FocusTimer.minutes(context)) }
    fun act(block: () -> Unit) { DrawPaintApp.ioScope.launch { block() } }
    // Ditolak pun timernya tetap jalan; hanya pemberitahuannya yang tidak muncul.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { act { FocusTimer.start(context, minutes) } }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val cur = s
        if (cur == null) {
            Text(tr("Menulis tanpa gangguan, lalu istirahat %1\$s menit.", Focus.breakMinutes(minutes)), color = TextSecondary, fontSize = 14.sp, lineHeight = 21.sp)
            Segmented(Focus.CHOICES.map { it to tr("%1\$s mnt", it) }, minutes, { minutes = it }, Modifier.fillMaxWidth())
            AppButton(tr("Mulai fokus %1\$s menit", minutes), {
                val ask = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (ask) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else act { FocusTimer.start(context, minutes) }
            }, Modifier.fillMaxWidth(), icon = "focus")
        } else {
            val left = cur.left(now)
            val focus = cur.phase == FocusPhase.FOCUS
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator({ left.toFloat() / cur.lengthMs }, Modifier.size(184.dp), color = if (focus) Accent else Success, strokeWidth = 8.dp, trackColor = ChromeRaised, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Focus.clock(left), color = TextPrimary, fontSize = 38.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                    Text(if (cur.paused) tr("Dijeda") else if (focus) tr("Sesi fokus") else tr("Istirahat"), color = TextSecondary, fontSize = 13.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(if (cur.paused) tr("Lanjut") else tr("Jeda"), { act { FocusTimer.togglePause(context) } }, Modifier.weight(1f), if (cur.paused) ButtonKind.FILL else ButtonKind.SOFT, if (cur.paused) "play" else "pause")
                AppButton(if (focus) tr("Berhenti") else tr("Lewati istirahat"), { act { FocusTimer.stop(context) } }, Modifier.weight(1f), ButtonKind.OUTLINE)
            }
            // Tanpa izin ini Android boleh menunda alarm beberapa menit kalau aplikasinya ditutup.
            if (!ClassReminders.exactAllowed(context)) {
                PanelNote(tr("Kalau aplikasi ditutup, tanda selesainya bisa terlambat."))
                AppButton(tr("Izinkan tepat waktu"), {
                    if (Build.VERSION.SDK_INT >= 31) runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) }
                }, kind = ButtonKind.TEXT, height = 40.dp)
            }
        }
    }
}

@Composable
internal fun FocusSheet(onDismiss: () -> Unit) = AppSheet(tr("Timer fokus"), onDismiss, width = 420.dp) { FocusCard() }

/** Baris timer di Beranda: ajakan memulai, atau sisa waktunya selama berjalan. */
@Composable
internal fun FocusRow(onClick: () -> Unit) {
    val s = FocusTimer.state.collectAsState().value
    val now = rememberNow(s)
    val minutes = FocusTimer.minutes(LocalContext.current)
    val left = s?.let { Focus.clock(it.left(now)) }
    InfoRow("focus", tr("Timer fokus"), when {
        s == null -> tr("Menulis tanpa terganggu selama %1\$s menit", minutes)
        s.paused -> tr("Dijeda, sisa %1\$s", left!!)
        s.phase == FocusPhase.FOCUS -> tr("Sedang fokus, sisa %1\$s", left!!)
        else -> tr("Istirahat, sisa %1\$s", left!!)
    }, onClick)
}

/** Sisa waktu kecil di kanvas; ketuk untuk membuka kendalinya. */
@Composable
internal fun FocusPill(s: FocusState, modifier: Modifier, onClick: () -> Unit) {
    val now = rememberNow(s)
    val label = tr("Timer fokus")
    Row(
        modifier.floating(Radii.pill, 6.dp).clip(Radii.pill).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.heightIn(min = 40.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(ToolIcons.of(if (s.paused) "pause" else "focus"), null, Modifier.size(16.dp), tint = if (s.phase == FocusPhase.FOCUS) Accent else Success)
        Text(Focus.clock(s.left(now)), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
    }
}
