package com.drawpaint.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.CommentAlerts
import com.drawpaint.app.CommentTarget
import com.drawpaint.app.data.cloud.AlertPage
import com.drawpaint.app.data.cloud.Alerts
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CommentAlert
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Baris pemberitahuan di atas rak (komentar baru, versi baru). */
@Composable
internal fun ShelfNotice(icon: String, title: String, detail: String, onClose: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AccentSelected).clickable(onClick = onClick)
            .padding(start = 14.dp, end = if (onClose == null) 14.dp else 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(ToolIcons.of(icon), null, Modifier.size(24.dp), tint = Accent)
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, color = TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClose == null) Icon(ToolIcons.of("next"), null, Modifier.size(20.dp), tint = TextSecondary)
        else IconAction("close", tr("Tutup"), tint = TextSecondary, onClick = onClose)
    }
}

/** Daftar pemberitahuan komentar dari semua buku bersama. */
@Composable
internal fun AlertsScreen(cloud: Cloud, onOpen: (CommentTarget) -> Unit, onLoaded: (AlertPage) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<AlertPage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var permitted by remember { mutableStateOf(CommentAlerts.permitted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        permitted = ok
        // Sudah pernah ditolak permanen: sistem tidak menampilkan pertanyaannya lagi.
        if (!ok) runCatching {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }
    fun show(p: AlertPage) { page = p; onLoaded(p) }
    LaunchedEffect(attempt) {
        error = null
        try { show(Alerts.load(cloud.api)) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = cloudError(e) }
    }
    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Notifikasi"), color = TextPrimary, fontSize = 26.sp, fontFamily = DisplayFont, modifier = Modifier.weight(1f))
                if ((page?.unread ?: 0) > 0) TextButton(onClick = {
                    scope.launch {
                        runCatching { Alerts.readAll(cloud.api); Alerts.load(cloud.api) }.onSuccess(::show).onFailure { error = cloudError(it) }
                    }
                }) { Text(tr("Tandai dibaca")) }
                IconAction("close", tr("Tutup"), onClick = onDismiss)
            }
            val p = page
            LazyColumn(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
            ) {
                if (!permitted) item {
                    ShelfNotice("bell", tr("Nyalakan notifikasi"), tr("Supaya komentar teman terlihat walau aplikasi ditutup")) {
                        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                error?.let { item { Column { Text(it, color = Danger, fontSize = 14.sp); TextButton(onClick = { attempt++ }) { Text(tr("Coba lagi")) } } } }
                if (p != null && p.alerts.isEmpty()) item {
                    Text(tr("Belum ada notifikasi. Komentar, balasan, dan saat nama Anda disebut akan muncul di sini."), color = TextSecondary, fontSize = 15.sp,
                        lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp))
                }
                if (p == null && error == null) item { Text(tr("Memuat…"), color = TextSecondary, fontSize = 14.sp) }
                items(p?.alerts.orEmpty(), key = { it.id }) { a -> AlertRow(a) { onOpen(CommentTarget(a.notebookId, a.pageId, a.threadId)) } }
                if (p != null) item {
                    Text(tr("Saat aplikasi ditutup, notifikasi bisa terlambat sekitar 15 menit atau lebih."), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun AlertRow(a: CommentAlert, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (a.read) ChromeColor else AccentSelected).clickable(onClick = onClick).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(a.userName, a.userColor, 36)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(CommentAlerts.title(a), color = TextPrimary, fontSize = 15.sp, fontWeight = if (a.read) FontWeight.Normal else FontWeight.SemiBold)
            Text(a.body, color = TextPrimary, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("${a.notebookTitle} · ${commentTime(a.createdAt)}", color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!a.read) Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(Accent))
    }
}
