package com.drawpaint.app.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.AudioImportException
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.PdfImportException
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.data.cloud.DocImportException
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Impor yang sedang berjalan: kemajuan, pembatalan, dan kesalahannya tampil di [ImportDialog]. */
internal class ImportTask(private val scope: CoroutineScope) {
    var message by mutableStateOf<String?>(null)
        private set
    /** 0..1, atau null bila lamanya belum diketahui. */
    var progress by mutableStateOf<Float?>(null)
    var failure by mutableStateOf<Throwable?>(null)
    private var job: Job? = null

    /** Jalankan [work] di thread latar, lalu [done] di thread utama bila berhasil. */
    fun <T> start(first: String, work: suspend (say: (String) -> Unit) -> T, done: (T) -> Unit) {
        if (job?.isActive == true) return
        message = first; progress = null; failure = null
        val mine = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val me = coroutineContext[Job]
            try {
                val r = withContext(Dispatchers.IO) { work { if (job === me && me?.isActive == true) message = it } }
                message = null
                done(r)
            } catch (e: CancellationException) {
                if (job === me) message = null
                throw e
            } catch (e: Throwable) {
                message = null; failure = e
            }
        }
        job = mine
        mine.start()
    }

    fun cancel() { job?.cancel(); message = null }
}

/** Buku catatan baru dari PDF, PowerPoint, atau Word. [name] null = nama filenya. */
internal fun ImportTask.importBook(
    context: Context, cloud: Cloud?, store: ArtworkStore, notebooks: NotebookStore, uri: Uri, name: String?, done: (Notebook) -> Unit,
) = start(tr("Membaca dokumen…"), work = { say ->
    DocImport.open(context, cloud, uri, say).use { doc ->
        val pages = PdfImport.info(context, doc.uri).pages
        if (pages > PdfImport.MAX_PAGES) withContext(Dispatchers.Main) {
            Toast.makeText(context, tr("Dokumen berisi %1\$s halaman. Hanya %2\$s halaman pertama yang diimpor.", pages, PdfImport.MAX_PAGES), Toast.LENGTH_LONG).show()
        }
        PdfImport.createNotebook(context, store, notebooks, doc.uri, name ?: doc.name) { n, total ->
            progress = n.toFloat() / total
            say(tr("Mengimpor halaman %1\$s dari %2\$s…", n, total))
        }
    }
}, done = done)

@Composable
internal fun rememberImportTask(): ImportTask {
    val scope = rememberCoroutineScope()
    return remember { ImportTask(scope) }
}

@Composable
internal fun ImportDialog(task: ImportTask, onAccount: (() -> Unit)? = null) {
    task.failure?.let { e ->
        // Dialog, bukan toast: pesannya sering perlu dibaca dua kali dan toast terpotong di dua baris.
        val signIn = onAccount?.takeIf { (e as? DocImportException)?.needsAccount == true }
        AlertDialog(
            onDismissRequest = { task.failure = null },
            text = { Text(importError(e)) },
            confirmButton = {
                if (signIn != null) TextButton(onClick = { task.failure = null; signIn() }) { Text(tr("Masuk / daftar")) }
                else TextButton(onClick = { task.failure = null }) { Text(tr("Tutup")) }
            },
            dismissButton = if (signIn == null) null else ({ TextButton(onClick = { task.failure = null }) { Text(tr("Tutup")) } }),
        )
        return
    }
    val msg = task.message ?: return
    // Layar yang mati menghentikan aplikasi di latar belakang, dan impornya ikut berhenti.
    val view = LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    AlertDialog(
        onDismissRequest = {},
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(msg)
                val p = task.progress
                if (p == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ p }, Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { task.cancel() }) { Text(tr("Batal")) } },
    )
}

private fun importError(e: Throwable): String = when (e) {
    is DocImportException -> e.message ?: tr("Gagal mengimpor dokumen")
    is AudioImportException -> AudioImport.message(e)
    is PdfImportException, is OutOfMemoryError -> PdfImport.message(e)
    is ApiException, is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> cloudError(e)
    else -> tr("Gagal mengimpor dokumen: %1\$s", e.message)
}

/** Audio kiriman dari aplikasi lain (mis. WhatsApp): masuk ke buku yang mana. */
@Composable
internal fun AudioTargetDialog(fileName: String, openId: String?, store: ArtworkStore, notebooks: NotebookStore, onDismiss: () -> Unit, onPick: (PageTarget) -> Unit) {
    // Buku yang hanya boleh dilihat tidak ditawarkan; buku yang sedang dibuka paling atas.
    val books by produceState<List<Notebook>?>(null) {
        value = withContext(Dispatchers.IO) {
            notebooks.list().filter { CloudLink.load(store, it.id)?.role?.canEdit != false }.sortedByDescending { it.id == openId }
        }
    }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(AudioImport.label(fileName)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        scrollable = false,
        title = { Text(tr("Masukkan audio ke buku…")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item { Text(tr("\"%1\$s\" akan muncul di panel Rekam buku itu, dan bisa ditranskrip.", AudioImport.label(fileName)), color = TextSecondary, fontSize = 13.sp) }
                item {
                    if (!naming) ToolButton(tr("+ Buku baru"), Modifier.fillMaxWidth(), selected = books?.isEmpty() == true) { naming = true }
                    else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(name, { name = it.take(80) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Nama buku")) })
                        ToolButton(tr("Buat"), enabled = name.isNotBlank(), selected = name.isNotBlank()) { onPick(PageTarget(null, name.trim())) }
                    }
                }
                items(books.orEmpty(), key = { it.id }) { b ->
                    val label = tr("%1\$s · %2\$s halaman", (if (b.locked) "🔒 " else "") + b.name, b.pages.size)
                    ToolButton(if (b.id == openId) tr("%1\$s (sedang dibuka)", label) else label, Modifier.fillMaxWidth(), selected = b.id == openId) { onPick(PageTarget(b.id, null)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Batal")) } },
    )
}
