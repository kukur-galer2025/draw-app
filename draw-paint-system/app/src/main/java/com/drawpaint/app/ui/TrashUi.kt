package com.drawpaint.app.ui

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.ClassReminders
import com.drawpaint.app.I18n
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Trash
import com.drawpaint.app.data.TrashItem
import com.drawpaint.app.data.TrashKind
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudSync
import com.drawpaint.app.data.quietly
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "12 MB", "340 KB". */
fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format(I18n.locale, "%.1f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "${b shr 20} MB"
    else -> "${(b + 1023) / 1024} KB"
}

/** Isi Sampah: pulihkan atau hapus permanen. [onChanged] dipanggil setelah sesuatu kembali ke rak. */
@Composable
internal fun TrashPane(store: ArtworkStore, cloud: Cloud?, modifier: Modifier = Modifier, onChanged: () -> Unit) {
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
                    is Trash.Restored.Art -> { toast(tr("\"%1\$s\" kembali ke Sketsa", item.name)); onChanged() }
                    is Trash.Restored.Page -> { toast(tr("Halaman kembali ke \"%1\$s\" di hal. %2\$s", it.notebook.name, it.notebook.pages.indexOf(it.pageId) + 1)); onChanged() }
                    is Trash.Restored.BookInTrash -> toast(tr("Buku \"%1\$s\" juga ada di Sampah. Pulihkan bukunya dulu.", it.name))
                    is Trash.Restored.AlreadyOnShelf -> toast(tr("Buku ini sudah ada di rak dengan nama \"%1\$s\"", it.name))
                }
            }.onFailure { toast(tr("Gagal memulihkan: %1\$s", cloudError(it))) }
        }
    }

    /** Hapus [list] permanen; [all] juga membuang sisa berkas yang tidak terbaca. */
    fun erase(list: List<TrashItem>, all: Boolean = false) {
        scope.launch {
            val done = withContext(Dispatchers.IO) { CloudSync.removeTrash(cloud, store, list).also { if (all) trash.clear() } }
            version++
            if (!done) toast(tr("Sudah dihapus dari perangkat ini. Salinan di cloud belum terjangkau dan terhapus sendiri setelah 30 hari."))
        }
    }

    val items = data?.first
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item("judul") {
            Row(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Sampah"), color = TextPrimary, style = MaterialTheme.typography.headlineMedium)
                    Text(if (items.isNullOrEmpty()) tr("Dihapus permanen setelah 30 hari") else tr("%1\$s item · %2\$s. Dihapus permanen setelah 30 hari, dan hanya ada di perangkat ini.", items.size, formatBytes(data!!.second)),
                        color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
                }
                if (!items.isNullOrEmpty()) AppButton(tr("Kosongkan"), { clearing = true }, kind = ButtonKind.OUTLINE, icon = "delete", height = 44.dp)
            }
        }
        if (items != null && items.isEmpty()) item("kosong") {
            Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                EmptyState("delete", tr("Sampah kosong"), tr("Buku, sketsa, dan halaman yang dihapus disimpan di sini selama 30 hari."))
            }
        }
        items(items.orEmpty(), key = { it.id }) { item ->
            TrashRow(item, trash, busyId == item.id, { restore(item) }, { removing = item }, Modifier.animateItem())
        }
    }
    removing?.let { item ->
        ConfirmSheet(tr("Hapus \"%1\$s\" permanen?", item.name), tr("Ini tidak bisa dibatalkan."), tr("Hapus permanen"), { removing = null }) {
            removing = null
            erase(listOf(item))
        }
    }
    if (clearing) ConfirmSheet(tr("Kosongkan Sampah?"), tr("%1\$s item dihapus permanen. Ini tidak bisa dibatalkan.", items?.size ?: 0), tr("Hapus permanen"), { clearing = false }) {
        clearing = false
        erase(items.orEmpty(), all = true)
    }
}

@Composable
private fun TrashRow(item: TrashItem, trash: Trash, busy: Boolean, onRestore: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
    val thumb by produceState<ImageBitmap?>(null, item.id) {
        value = withContext(Dispatchers.IO) { trash.thumbnail(item)?.let { runCatching { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }.getOrNull() } }
    }
    val kind = when (item.kind) {
        TrashKind.BOOK -> tr("Buku · %1\$s halaman", item.pages.size)
        TrashKind.ART -> tr("Sketsa")
        TrashKind.PAGE -> tr("Halaman %1\$s", item.index + 1)
    }
    val left = item.daysLeft(System.currentTimeMillis())
    Row(modifier.widthIn(max = 820.dp).fillMaxWidth().clip(Radii.card).background(ChromeColor).border(1.dp, ChromeBorder, Radii.card).padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(4.dp)).background(ChromeRaised).border(1.dp, ChromeBorder, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
            val t = thumb
            if (t != null) Image(t, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(ToolIcons.of(if (item.locked) "lock" else if (item.kind == TrashKind.ART) "sketchbook" else "book"), null, Modifier.size(20.dp), tint = TextSecondary)
        }
        Column(Modifier.weight(1f)) {
            Text(item.name, color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(kind, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
            Text(tr("Sisa %1\$s hari", left), color = if (left <= 3) Warning else TextSecondary, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = if (left <= 3) FontWeight.SemiBold else FontWeight.Normal)
        }
        AppButton(tr("Pulihkan"), onRestore, kind = ButtonKind.SOFT, loading = busy, height = 44.dp)
        IconBtn("delete", tr("Hapus \"%1\$s\" permanen", item.name), onRemove, enabled = !busy, tint = TextSecondary)
    }
}
