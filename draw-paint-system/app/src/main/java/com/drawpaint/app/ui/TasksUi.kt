package com.drawpaint.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.DrawPaintApp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.Task
import com.drawpaint.app.data.Tasks
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.SyncWorker
import com.drawpaint.app.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Daftar tugas yang sedang tampil. Yang baru diketuk tetap di tempatnya sampai daftarnya ditutup, supaya salah ketuk bisa dibatalkan. */
@Stable
internal class TaskDesk(private val store: ArtworkStore, private val scope: CoroutineScope, private val context: android.content.Context) {
    /** Null = belum selesai dibaca. */
    var all by mutableStateOf<List<Task>?>(null)
    /** Keadaan baru dari yang diketuk di sini. */
    val ticked = mutableStateMapOf<String, Boolean>()

    fun done(t: Task) = ticked[t.key] ?: t.row.done

    fun toggle(t: Task) {
        val to = !done(t)
        ticked[t.key] = to
        // Tetap tertulis walaupun layarnya langsung ditutup.
        DrawPaintApp.ioScope.launch {
            val ok = runCatching { Tasks.mark(store, t, to) }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (ok) { if (Cloud.get(context).account.signedIn && CloudLink.load(store, t.book.id) != null) SyncWorker.enqueue(context) }
                else if (ticked[t.key] == to) {
                    ticked[t.key] = !to
                    Toast.makeText(context, tr("Belum bisa dicentang. Catatannya baru saja berubah atau sedang disinkronkan; coba lagi sebentar lagi."), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Buka halamannya dan sorot barisnya. */
    fun open(t: Task, go: (NoteRequest.Place) -> Unit) = scope.launch {
        val box = withContext(Dispatchers.IO) { Tasks.box(store, t.pageId, t.row) }
        go(NoteRequest.Place(t.book.id, t.pageId, box))
    }
}

@Composable
internal fun rememberTasks(store: ArtworkStore, books: List<Notebook>, links: Map<String, CloudLink>): TaskDesk {
    val scope = rememberCoroutineScope(); val context = LocalContext.current.applicationContext
    val desk = remember(store) { TaskDesk(store, scope, context) }
    LaunchedEffect(books, links) { desk.all = withContext(Dispatchers.IO) { Tasks.collect(store, Tasks.open(books, links)) { isActive } } }
    return desk
}

/** Satu tugas: centang di kiri, ketuk tulisannya untuk membuka halamannya. */
@Composable
internal fun TaskLine(desk: TaskDesk, t: Task, where: String, onPlace: (NoteRequest.Place) -> Unit) {
    val done = desk.done(t)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CheckCircle(done, (if (done) tr("Batalkan selesai") else tr("Tandai selesai")) + ": " + t.row.text.take(80)) { desk.toggle(t) }
        Column(Modifier.weight(1f).clip(Radii.button).clickable(role = Role.Button, onClickLabel = tr("Buka halamannya")) { desk.open(t, onPlace) }.padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
            Text(t.row.text, color = if (done) TextSecondary else TextPrimary, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 3, overflow = TextOverflow.Ellipsis, textDecoration = if (done) TextDecoration.LineThrough else null)
            Text(where, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Halaman "Tugas": kotak centang dari semua buku, dikelompokkan per buku. */
@Composable
internal fun TasksPane(store: ArtworkStore, books: List<Notebook>, links: Map<String, CloudLink>, side: Dp, onPlace: (NoteRequest.Place) -> Unit) {
    val desk = rememberTasks(store, books, links)
    var showDone by remember { mutableStateOf(false) }
    var wide by remember { mutableStateOf(emptySet<String>()) }
    val all = desk.all
    Column(Modifier.fillMaxSize().padding(horizontal = side)) {
        Text(Place.Tasks.title, color = TextPrimary, style = MaterialTheme.typography.headlineMedium)
        Text(tr("Kotak centang yang kamu ketik di semua buku. Mencentangnya di sini juga mencentangnya di halamannya."), color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
        if (all == null) { Working(tr("Mengumpulkan tugas…")); return@Column }
        if (all.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("tasks", tr("Belum ada tugas"), tr("Di halaman mana pun, ketuk alat Teks, pilih daftar centang, lalu ketik tugasnya. Semuanya terkumpul di sini. Centang yang ditulis tangan tidak ikut."))
            }
            return@Column
        }
        // Yang baru diketuk tidak langsung pindah ke tab satunya.
        val shown = all.filter { it.row.done == showDone }
        Segmented(listOf(false to tr("Belum selesai (%1\$s)", all.count { !desk.done(it) }), true to tr("Selesai (%1\$s)", all.count { desk.done(it) })), showDone, { showDone = it },
            Modifier.padding(vertical = 14.dp).widthIn(max = 420.dp).fillMaxWidth())
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (showDone) EmptyState("tasks", tr("Belum ada yang selesai"), tr("Tugas yang sudah dicentang pindah ke sini."))
                else EmptyState("tasks", tr("Semua tugas selesai"), tr("Tidak ada lagi yang menunggu."))
            }
            return@Column
        }
        val groups = remember(shown) { shown.groupBy { it.book.id }.values.toList() }
        LazyColumn(Modifier.widthIn(max = 860.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            items(groups, key = { it[0].book.id }) { list ->
                val nb = list[0].book; val open = nb.id in wide
                SettingGroup(nb.name) {
                    (if (open) list else list.take(FEW)).forEachIndexed { i, t -> if (i > 0) RowDivider(); TaskLine(desk, t, tr("Halaman %1\$s", t.page), onPlace) }
                    if (list.size > FEW) AppButton(if (open) tr("Lebih sedikit") else tr("%1\$s lainnya", list.size - FEW), { wide = if (open) wide - nb.id else wide + nb.id },
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp), ButtonKind.TEXT, height = 44.dp)
                }
            }
        }
    }
}

private const val FEW = 12
