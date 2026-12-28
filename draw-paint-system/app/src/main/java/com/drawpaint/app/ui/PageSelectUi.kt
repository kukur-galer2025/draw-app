package com.drawpaint.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.tr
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
    val onExport: (List<String>) -> Unit,
)

/** Baris aksi mode pilih di panel halaman. */
@Composable
internal fun PageSelectionBar(
    nb: Notebook, picked: Set<String>, store: ArtworkStore, notebooks: NotebookStore, actions: PageSelection,
    onTurn: (List<String>, Int) -> Unit, onPick: (Set<String>) -> Unit, onDone: () -> Unit,
) {
    var sending by remember { mutableStateOf<Boolean?>(null) } // true = pindah, false = salin
    var deleting by remember { mutableStateOf(false) }
    var sendMenu by remember { mutableStateOf(false) }
    val ids = nb.pages.filter { it in picked }
    val any = ids.isNotEmpty()
    // Buku tidak boleh kosong: hapus dan pindah butuh minimal satu halaman yang tinggal.
    val canRemove = any && ids.size < nb.pages.size
    val all = ids.size == nb.pages.size
    BackHandler { onDone() }
    Column {
        RowDividerFull()
        if (all && actions.canEdit) Text(tr("Untuk menghapus atau memindahkan, sisakan minimal satu halaman."), color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconBtn(if (all) "close" else "select_many", if (all) tr("Batal pilih semua") else tr("Pilih semua"), { onPick(if (all) emptySet() else nb.pages.toSet()) })
            Box {
                IconBtn("copy", tr("Salin atau pindah ke buku lain"), { if (actions.canEdit) sendMenu = true else sending = false }, enabled = any)
                IconMenu(sendMenu, listOfNotNull(
                    ShelfOption("copy", tr("Salin ke buku…")) { sending = false },
                    if (canRemove) ShelfOption("swap", tr("Pindah ke buku…")) { sending = true } else null,
                )) { sendMenu = false }
            }
            if (actions.canEdit) IconBtn("rotate", tr("Putar ke kanan"), { onTurn(ids, 90); onDone() }, enabled = any)
            IconBtn("export", tr("Ekspor"), { actions.onExport(ids) }, enabled = any)
            if (actions.canEdit) IconBtn("delete", tr("Hapus %1\$s halaman", ids.size), { deleting = true }, enabled = canRemove, tint = if (canRemove) Danger else null)
        }
    }
    if (deleting) DeletePagesSheet(nb, ids, actions.shared, { deleting = false }) { deleting = false; actions.onDelete(ids); onDone() }
    sending?.let { move ->
        PageTargetSheet(nb, ids.size, move, actions.shared, store, notebooks, onDismiss = { sending = null }) { target ->
            sending = null
            actions.onSend(ids, target, move)
            onDone()
        }
    }
}

@Composable
internal fun DeletePagesSheet(nb: Notebook, ids: List<String>, shared: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit) = ConfirmSheet(
    if (ids.size == 1) tr("Hapus halaman %1\$s?", nb.pages.indexOf(ids[0]) + 1) else tr("Hapus %1\$s halaman?", ids.size),
    tr("Halaman dipindah ke Sampah dan bisa dipulihkan selama 30 hari.") + if (shared) "\n\n" + tr("Halaman ini juga hilang untuk anggota lain di buku bersama.") else "",
    tr("Hapus"), onDismiss, onConfirm = onDelete,
)

/** Pilih buku tujuan untuk [count] halaman. */
@Composable
internal fun PageTargetSheet(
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
    var query by remember { mutableStateOf("") }
    AppSheet(
        if (move) tr("Pindahkan %1\$s halaman ke…", count) else tr("Salin %1\$s halaman ke…", count), onDismiss, width = 460.dp, scroll = false,
        note = tr("Selotip, kartu hafalan, judul daftar isi, dan tautannya ikut. Rekaman suara tetap di buku ini."),
    ) {
        if (move && shared) Text(tr("Halaman ini juga hilang untuk anggota lain di buku bersama."), color = Warning, fontSize = 13.sp, lineHeight = 18.sp)
        val list = books.orEmpty().filter { it.name.contains(query.trim(), ignoreCase = true) }
        if (books.orEmpty().size > 8) SearchField(query, { query = it }, tr("Cari buku"))
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item { PickRow(tr("Buku baru…"), false, { naming = true }, icon = "add") }
            items(list, key = { it.id }) { b ->
                PickRow(b.name, false, { onPick(PageTarget(b.id, null)) }, icon = "book", note = tr("%1\$s halaman", b.pages.size) + if (b.folder.isNotEmpty()) " · " + b.folder else "")
            }
            if (books?.isEmpty() == true) item { Text(tr("Belum ada buku lain yang bisa ditulisi."), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Normal, modifier = Modifier.padding(12.dp)) }
        }
    }
    if (naming) NameSheet(tr("Buku baru"), "", if (move) tr("Pindah") else tr("Salin"), { naming = false }, tr("Nama buku"), max = 80) { onPick(PageTarget(null, it)) }
}
