package com.drawpaint.app.ui

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.TrashItem
import com.drawpaint.app.data.TrashKind
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.quietly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "12 MB", "340 KB". */
fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(com.drawpaint.app.I18n.locale, "%.1f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "${b shr 20} MB"
    else -> "${(b + 1023) / 1024} KB"
}

/** Layar Sampah: pulihkan atau hapus permanen. [onChanged] dipanggil setelah sesuatu kembali ke rak. */
@Composable
fun TrashScreen(store: ArtworkStore, cloud: Cloud?, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val trash = remember { Trash(store) }
    var version by remember { mutableIntStateOf(0) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<TrashItem?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val data by produceState<Pair<List<TrashItem>, Long>?>(null, version) {
        value = withContext(Dispatchers.IO) { quietly { trash.purge() }; trash.list() to trash.size() }
    }
    fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_LONG).show()

    fun restore(item: TrashItem) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { CloudSync.restoreTrash(cloud, store, item) } }
            busyId = null
            version++
            r.onSuccess {
                when (it) {
                    is Trash.Restored.Book -> {
                        toast(tr("\"%1\$s\" kembali ke rak", it.notebook.name)); onChanged()
                        launch(Dispatchers.IO) { quietly { ClassReminders.rescheduleAll(context) } }
                    }
                    is Trash.Restored.Art -> { toast(tr("\"%1\$s\" kembali ke galeri", item.name)); onChanged() }
                    is Trash.Restored.Page -> { toast(tr("Halaman kembali ke \"%1\$s\" di hal. %2\$s", it.notebook.name, it.notebook.pages.indexOf(it.pageId) + 1)); onChanged() }
                    is Trash.Restored.BookInTrash -> toast(tr("Buku \"%1\$s\" juga ada di Sampah. Pulihkan bukunya dulu.", it.name))
                    is Trash.Restored.AlreadyOnShelf -> toast(tr("Buku ini sudah ada di rak dengan nama \"%1\$s\"", it.name))
                }
            }.onFailure { toast(tr("Gagal memulihkan: %1\$s", cloudError(it))) }
        }
    }

    FullScreenDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxSize().background(AppBackground).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            val items = data?.first
            Row(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Sampah"), color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    if (!items.isNullOrEmpty()) Text(tr("%1\$s item · %2\$s", items.size, formatBytes(data!!.second)), color = TextSecondary, fontSize = 14.sp)
                }
                if (!items.isNullOrEmpty()) TextButton(onClick = { clearing = true }) { Text(tr("Kosongkan"), color = Danger) }
                IconAction("close", tr("Tutup"), onClick = onDismiss)
            }
            when {
                items == null -> Unit
                items.isEmpty() -> Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(ToolIcons.of("delete"), null, Modifier.size(44.dp), tint = TextSecondary)
                    Text(tr("Sampah kosong"), color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp))
                    Text(tr("Buku, karya, dan halaman yang dihapus disimpan di sini selama 30 hari."), color = TextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 6.dp).widthIn(max = 400.dp))
                }
                else -> LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(tr("Dihapus permanen setelah 30 hari. Isi Sampah hanya ada di perangkat ini."), color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp)) }
                    items(items, key = { it.id }) { item ->
                        TrashRow(item, trash, busy = busyId == item.id, onRestore = { restore(item) }, onRemove = { removing = item })
                    }
                    item { Box(Modifier.height(16.dp)) }
                }
            }
        }
        removing?.let { item ->
            AlertDialog(
                onDismissRequest = { removing = null },
                title = { Text(tr("Hapus \"%1\$s\" permanen?", item.name)) },
                text = { Text(tr("Ini tidak bisa dibatalkan.")) },
                confirmButton = { TextButton(onClick = {
                    removing = null
                    scope.launch { withContext(Dispatchers.IO) { trash.remove(item) }; version++ }
                }) { Text(tr("Hapus permanen"), color = Danger) } },
                dismissButton = { TextButton(onClick = { removing = null }) { Text(tr("Batal")) } },
            )
        }
        if (clearing) AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text(tr("Kosongkan Sampah?")) },
            text = { Text(tr("%1\$s item dihapus permanen. Ini tidak bisa dibatalkan.", data?.first?.size ?: 0)) },
            confirmButton = { TextButton(onClick = {
                clearing = false
                scope.launch { withContext(Dispatchers.IO) { trash.clear() }; version++ }
            }) { Text(tr("Hapus permanen"), color = Danger) } },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text(tr("Batal")) } },
        )
    }
}

@Composable
private fun TrashRow(item: TrashItem, trash: Trash, busy: Boolean, onRestore: () -> Unit, onRemove: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { trash.thumbnail(item)?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it.path) }.getOrNull() } }
    }
    val kind = when (item.kind) {
        TrashKind.BOOK -> tr("Buku · %1\$s halaman", item.pages.size)
        TrashKind.ART -> tr("Karya")
        TrashKind.PAGE -> tr("Halaman %1\$s", item.index + 1)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ChromeColor).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(48.dp).height(60.dp).clip(RoundedCornerShape(6.dp)).background(ChromeRaised), contentAlignment = Alignment.Center) {
                val t = thumb
                if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(ToolIcons.of(if (item.locked) "lock" else if (item.kind == TrashKind.ART) "palette" else "book"), null, Modifier.size(22.dp), tint = TextSecondary)
            }
            Column(Modifier.weight(1f)) {
                Text(item.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(kind, color = TextSecondary, fontSize = 13.sp, maxLines = 1)
                val left = item.daysLeft(System.currentTimeMillis())
                Text(tr("Sisa %1\$s hari", left), color = if (left <= 3) Warning else TextSecondary, fontSize = 13.sp, maxLines = 1)
            }
            IconAction("delete", tr("Hapus permanen"), tint = TextSecondary) { if (!busy) onRemove() }
        }
        ToolButton(if (busy) tr("Memulihkan…") else tr("Pulihkan"), Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !busy, selected = true, onClick = onRestore)
    }
}
