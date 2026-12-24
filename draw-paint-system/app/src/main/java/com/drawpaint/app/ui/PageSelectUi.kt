package com.drawpaint.app.ui

import com.drawpaint.app.tr
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.cloud.CloudLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tujuan salin/pindah: buku yang sudah ada, atau buku baru bernama [newName]. */
class PageTarget(val notebookId: String?, val newName: String?)

/** Aksi untuk beberapa halaman sekaligus. */
class PageSelection(
    /** False = hanya boleh menyalin dan mengekspor (anggota yang hanya melihat). */
    val canEdit: Boolean,
    /** Buku ini dipakai bersama: halaman yang dipindah atau dihapus juga hilang untuk anggota lain. */
    val shared: Boolean,
    val onDelete: (List<String>) -> Unit,
    val onSend: (List<String>, PageTarget, move: Boolean) -> Unit,
    val onPdf: (List<String>, share: Boolean) -> Unit,
)

/** Baris aksi mode pilih di panel Halaman. */
@Composable
fun PageSelectionBar(
    nb: Notebook, picked: Set<String>, store: ArtworkStore, notebooks: NotebookStore, actions: PageSelection,
    onPick: (Set<String>) -> Unit, onDone: () -> Unit,
) {
    var sending by remember { mutableStateOf<Boolean?>(null) } // true = pindah, false = salin
    var deleting by remember { mutableStateOf(false) }
    val ids = nb.pages.filter { it in picked }
    val any = ids.isNotEmpty()
    // Buku tidak boleh kosong: hapus dan pindah butuh minimal satu halaman yang tinggal.
    val canRemove = any && ids.size < nb.pages.size
    BackHandler { onDone() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (ids.size == nb.pages.size && actions.canEdit)
            Text(tr("Untuk menghapus atau memindahkan, sisakan minimal satu halaman."), color = TextSecondary, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val all = ids.size == nb.pages.size
            ToolButton(if (all) tr("Batal pilih semua") else tr("Pilih semua"), Modifier.weight(1f)) { onPick(if (all) emptySet() else nb.pages.toSet()) }
            ToolButton(tr("Selesai"), Modifier.weight(1f), selected = true, onClick = onDone)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Salin ke buku…"), Modifier.weight(1f), enabled = any) { sending = false }
            if (actions.canEdit) ToolButton(tr("Pindah ke buku…"), Modifier.weight(1f), enabled = canRemove) { sending = true }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToolButton(tr("Simpan PDF"), Modifier.weight(1f), enabled = any) { actions.onPdf(ids, false) }
            ToolButton(tr("Bagikan PDF"), Modifier.weight(1f), enabled = any) { actions.onPdf(ids, true) }
        }
        if (actions.canEdit) ToolButton(if (any) tr("Hapus %1\$s halaman", ids.size) else tr("Hapus"), Modifier.fillMaxWidth(), enabled = canRemove) { deleting = true }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(tr("Hapus %1\$s halaman?", ids.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Halaman dipindah ke Sampah dan bisa dipulihkan selama 30 hari."))
                if (actions.shared) Text(tr("Halaman ini juga hilang untuk anggota lain di buku bersama."), color = TextSecondary, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(onClick = { deleting = false; actions.onDelete(ids); onDone() }) { Text(tr("Hapus")) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(tr("Batal")) } },
    )
    sending?.let { move ->
        PageTargetDialog(nb, ids.size, move, actions.shared, store, notebooks, onDismiss = { sending = null }) { target ->
            sending = null
            actions.onSend(ids, target, move)
            onDone()
        }
    }
}

@Composable
private fun PageTargetDialog(
    from: Notebook, count: Int, move: Boolean, shared: Boolean, store: ArtworkStore, notebooks: NotebookStore,
    onDismiss: () -> Unit, onPick: (PageTarget) -> Unit,
) {
    // Buku terkunci dan buku yang hanya boleh dilihat tidak ditawarkan.
    val books by produceState<List<Notebook>?>(null) {
        value = withContext(Dispatchers.IO) {
            notebooks.list().filter { it.id != from.id && !it.locked && CloudLink.load(store, it.id)?.role?.canEdit != false }
        }
    }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        scrollable = false,
        title = { Text(if (move) tr("Pindahkan %1\$s halaman ke…", count) else tr("Salin %1\$s halaman ke…", count)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("Selotip, kartu hafalan, judul daftar isi, dan tautannya ikut. Rekaman suara tetap di buku ini."), color = TextSecondary, fontSize = 13.sp)
                        if (move && shared) Text(tr("Halaman ini juga hilang untuk anggota lain di buku bersama."), color = TextSecondary, fontSize = 13.sp)
                    }
                }
                item {
                    if (!naming) ToolButton(tr("+ Buku baru"), Modifier.fillMaxWidth(), selected = true) { naming = true }
                    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(name, { name = it.take(80) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Nama buku")) })
                        ToolButton(if (move) tr("Pindah") else tr("Salin"), enabled = name.isNotBlank(), selected = name.isNotBlank()) { onPick(PageTarget(null, name.trim())) }
                    }
                }
                items(books.orEmpty(), key = { it.id }) { b ->
                    ToolButton(tr("%1\$s · %2\$s halaman", b.name, b.pages.size), Modifier.fillMaxWidth()) { onPick(PageTarget(b.id, null)) }
                }
                if (books?.isEmpty() == true) item { Text(tr("Belum ada buku lain yang bisa ditulisi."), color = TextSecondary, fontSize = 13.sp) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}
