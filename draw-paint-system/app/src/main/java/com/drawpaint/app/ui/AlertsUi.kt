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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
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

/** Pemberitahuan komentar dari semua buku bersama. */
@Composable
internal fun AlertsSheet(cloud: Cloud, onOpen: (CommentTarget) -> Unit, onLoaded: (AlertPage) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val task = rememberCloudTask()
    var page by remember { mutableStateOf<AlertPage?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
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
        task.error = null
        try { show(Alerts.load(cloud.api)) } catch (e: CancellationException) { throw e } catch (e: Exception) { task.error = cloudError(e) }
    }
    val p = page
    AppSheet(tr("Notifikasi"), onDismiss, footer = if ((p?.unread ?: 0) == 0) null else ({
        AppButton(tr("Tandai semua dibaca"), { task.run(tr("Menandai…")) { Alerts.readAll(cloud.api); show(Alerts.load(cloud.api)) } }, kind = ButtonKind.SOFT, icon = "check", loading = task.busy != null)
    })) {
        if (!permitted) SettingGroup(null) {
            LinkRow(tr("Nyalakan notifikasi"), { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }, note = tr("Supaya komentar teman terlihat walau aplikasi ditutup."), icon = "bell")
        }
        if (task.error != null) {
            StatusLine("warning", task.error.orEmpty(), Danger)
            if (p == null) AppButton(tr("Coba lagi"), { attempt++ }, kind = ButtonKind.OUTLINE, icon = "restore")
        }
        when {
            p == null -> if (task.error == null) BusyLine(tr("Memuat…"))
            p.alerts.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState("bell", tr("Belum ada notifikasi"), tr("Komentar, balasan, dan saat namamu disebut akan muncul di sini."))
            }
            else -> {
                SettingGroup(null) {
                    p.alerts.forEachIndexed { i, a ->
                        if (i > 0) RowDivider()
                        AlertRow(a) { onOpen(CommentTarget(a.notebookId, a.pageId, a.threadId)) }
                    }
                }
                PanelNote(tr("Saat aplikasi ditutup, notifikasi bisa terlambat sekitar 15 menit atau lebih."))
            }
        }
    }
}

@Composable
private fun AlertRow(a: CommentAlert, onClick: () -> Unit) {
    val state = if (a.read) tr("Sudah dibaca") else tr("Belum dibaca")
    Row(
        Modifier.fillMaxWidth().background(if (a.read) ChromeColor else AccentSelected).clickable(role = Role.Button, onClick = onClick).semantics { stateDescription = state }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(a.userName, a.userColor, 36)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(CommentAlerts.title(a), color = TextPrimary, fontSize = 14.sp, fontWeight = if (a.read) FontWeight.Medium else FontWeight.Bold)
            Text(a.body, color = TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("${a.notebookTitle} · ${commentTime(a.createdAt)}", color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!a.read) Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(Accent))
    }
}
