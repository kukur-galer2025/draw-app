package com.drawpaint.app.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drawpaint.app.data.ArtworkStore
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.AudioImportException
import com.drawpaint.app.data.DocBoard
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.PdfImport
import com.drawpaint.app.data.PdfImportException
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.data.cloud.ApiException
import com.drawpaint.app.data.cloud.Cloud
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.DocImport
import com.drawpaint.app.data.cloud.DocImportException
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CoroutineStart

/** Impor yang sedang berjalan: kemajuan, pembatalan, dan kesalahannya tampil di [ImportDialog]. */
internal class ImportTask(private val scope: CoroutineScope) {
    var message by mutableStateOf<String?>(null)
        private set
    /** 0..1, atau null bila lamanya belum diketahui. */
    var progress by mutableStateOf<Float?>(null)
    var failure by mutableStateOf<Throwable?>(null)
    private var job: Job? = null
    /** Dokumen terkunci: kata sandinya sedang ditanyakan. True = yang sebelumnya salah. */
    var asking by mutableStateOf<Boolean?>(null)
        private set
    private var answer: CompletableDeferred<String>? = null

    suspend fun password(wrong: Boolean): String {
        val a = CompletableDeferred<String>()
        withContext(Dispatchers.Main) { answer = a; asking = wrong }
        return try { a.await() } finally { asking = null }
    }

    fun unlock(word: String) { answer?.complete(word) }

    /** Jalankan [work] di thread latar, lalu [done] di thread utama bila berhasil. */
    fun <T> start(first: String, work: suspend (say: (String) -> Unit) -> T, done: (T) -> Unit) {
        if (job?.isActive == true) return
        message = first; progress = null; failure = null
        val mine = scope.launch(start = CoroutineStart.LAZY) {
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

/** Dokumen yang diimpor dari rak. [name] null = nama filenya, [board] = menjadi gambar di papan tulis. */
internal data class DocWaiting(val uri: Uri, val name: String?, val folder: String, val board: Boolean = false)

internal fun sheetsSaid(n: Int) = tr("%1\$s halaman menjadi gambar. Pilih gambarnya untuk menggeser atau memperbesar.", n)

/**
 * Dokumen [uri] mau menjadi halaman atau gambar di papan tulis. [onto] = dari dalam buku: true bila papan tulis sedang terbuka,
 * false bila halaman biasa; null = dari rak.
 */
@Composable
internal fun DocChoiceSheet(uri: Uri, onto: Boolean?, onDismiss: () -> Unit, onPick: (board: Boolean) -> Unit) {
    val context = LocalContext.current
    val name = remember(uri) { PdfImport.displayName(context, uri).orEmpty() }
    AppSheet(tr("Impor dokumen"), onDismiss, width = 480.dp, note = name.ifEmpty { null }) {
        LinkRow(tr("Sebagai halaman"), { onPick(false) }, icon = "pages", note = when (onto) {
            null -> tr("Tiap halamannya menjadi satu halaman buku yang bisa langsung ditulisi.")
            else -> tr("Halamannya masuk ke buku ini, setelah halaman yang sedang terbuka.")
        })
        RowDivider()
        LinkRow(tr("Sebagai gambar di papan tulis"), { onPick(true) }, icon = "whiteboard", note = when (onto) {
            null -> tr("Semua halamannya berjajar di papan yang luas. Tiap gambarnya bisa digeser dan diperbesar.")
            true -> tr("Semua halamannya berjajar di papan ini. Tiap gambarnya bisa digeser dan diperbesar.")
            false -> tr("Semua halamannya berjajar di papan tulis baru sesudah halaman ini.")
        })
    }
}

/** Buku catatan baru dari PDF, PowerPoint, atau Word, dan jumlah halaman dokumennya. [name] null = nama filenya. */
internal fun ImportTask.importBook(
    context: Context, cloud: Cloud?, store: ArtworkStore, notebooks: NotebookStore, uri: Uri, name: String?, board: Boolean, done: (Pair<Notebook, Int>) -> Unit,
) = start(tr("Membaca dokumen…"), work = { say ->
    DocImport.open(context, cloud, uri, say).use { doc ->
        PdfImport.unlocked(context, doc.uri, ::password) { file ->
            val pages = PdfImport.info(context, file).pages
            if (pages > PdfImport.MAX_PAGES) withContext(Dispatchers.Main) {
                Toast.makeText(context, tr("Dokumen berisi %1\$s halaman. Hanya %2\$s halaman pertama yang diimpor.", pages, PdfImport.MAX_PAGES), Toast.LENGTH_LONG).show()
            }
            val said = { n: Int, total: Int ->
                progress = n.toFloat() / total
                say(tr("Mengimpor halaman %1\$s dari %2\$s…", n, total))
            }
            if (board) DocBoard.make(context, store, notebooks, file, name ?: doc.name, said)
            else PdfImport.createNotebook(context, store, notebooks, file, name ?: doc.name, said).let { it to it.pages.size }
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
        // Lembar, bukan toast: pesannya sering perlu dibaca dua kali dan toast terpotong di dua baris.
        val signIn = onAccount?.takeIf { (e as? DocImportException)?.needsAccount == true }
        AppSheet(if (signIn != null) tr("Perlu masuk dulu") else tr("Belum bisa diimpor"), { task.failure = null }, width = 440.dp, footer = {
            AppButton(tr("Tutup"), { task.failure = null }, kind = if (signIn == null) ButtonKind.FILL else ButtonKind.TEXT)
            if (signIn != null) AppButton(tr("Masuk atau daftar"), { task.failure = null; signIn() })
        }) { Text(importError(e), color = TextPrimary, fontSize = 14.sp, lineHeight = 21.sp) }
        return
    }
    val msg = task.message ?: return
    task.asking?.let { wrong ->
        var word by remember(wrong) { mutableStateOf("") }
        AppSheet(tr("Dokumen ini dikunci"), { task.cancel() }, width = 440.dp, note = tr("Masukkan kata sandinya untuk membuka. Kata sandi tidak disimpan."), footer = {
            AppButton(tr("Batal"), { task.cancel() }, kind = ButtonKind.TEXT)
            AppButton(tr("Buka"), { task.unlock(word) }, enabled = word.isNotEmpty())
        }) {
            PasswordField(word, { word = it }, tr("Kata sandi"), onDone = { if (word.isNotEmpty()) task.unlock(word) })
            if (wrong) Text(tr("Kata sandinya belum cocok. Coba lagi."), color = Danger, fontSize = 13.sp, lineHeight = 18.sp)
        }
        return
    }
    WorkSheet(tr("Mengimpor"), msg, task.progress) { task.cancel() }
}

private fun importError(e: Throwable): String = when (e) {
    is DocImportException -> e.message ?: tr("Gagal mengimpor dokumen")
    is AudioImportException -> AudioImport.message(e)
    is PdfImportException, is OutOfMemoryError -> PdfImport.message(e)
    is ApiException, is UnknownHostException, is ConnectException, is SocketTimeoutException -> cloudError(e)
    else -> tr("Gagal mengimpor dokumen: %1\$s", reasonOf(e))
}

/** Audio kiriman dari aplikasi lain (mis. WhatsApp): masuk ke buku yang mana. */
@Composable
internal fun AudioTargetDialog(fileName: String, openId: String?, store: ArtworkStore, notebooks: NotebookStore, onDismiss: () -> Unit, onPick: (PageTarget) -> Unit) {
    val label = AudioImport.label(fileName)
    BookTargetSheet(tr("Simpan audio ke buku"), tr("\"%1\$s\" akan ada di panel Rekaman buku itu, dan bisa ditranskrip.", label), label, openId, store, notebooks, onDismiss, onPick)
}

/** Teks atau alamat web kiriman aplikasi lain: masuk ke buku yang mana. */
@Composable
internal fun TextTargetDialog(text: SharedText, openId: String?, store: ArtworkStore, notebooks: NotebookStore, onDismiss: () -> Unit, onPick: (PageTarget) -> Unit) =
    BookTargetSheet(tr("Simpan teks ke buku"), tr("Ditaruh sebagai ketikan di halaman terakhir buku itu, atau di halaman yang sedang terbuka."), text.label, openId, store, notebooks, onDismiss, onPick) {
        Quoted(listOfNotNull(text.title, text.text.take(600).ifEmpty { null }).joinToString("\n"), lines = 4)
        if (text.cut) PanelNote(tr("Teksnya sangat panjang, jadi hanya bagian awalnya yang masuk."))
    }

/** Pilih buku tujuan kiriman aplikasi lain. [label] = usul nama buku barunya. */
@Composable
private fun BookTargetSheet(
    title: String, note: String, label: String, openId: String?, store: ArtworkStore, notebooks: NotebookStore, onDismiss: () -> Unit, onPick: (PageTarget) -> Unit,
    head: (@Composable () -> Unit)? = null,
) {
    // Buku yang hanya boleh dilihat tidak ditawarkan; buku yang sedang dibuka paling atas.
    val books by produceState<List<Notebook>?>(null) {
        value = withContext(Dispatchers.IO) {
            notebooks.list().filter { CloudLink.load(store, it.id)?.role?.canEdit != false }.sortedByDescending { it.id == openId }
        }
    }
    var naming by remember { mutableStateOf(false) }
    AppSheet(title, onDismiss, note = note, scroll = false) {
        head?.invoke()
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item { LinkRow(tr("Buku baru"), { naming = true }, icon = "add") }
            items(books.orEmpty(), key = { it.id }) { b ->
                RowDivider()
                LinkRow(b.name, { onPick(PageTarget(b.id, null)) }, note = tr("%1\$s halaman", b.pages.size), value = if (b.id == openId) tr("Sedang dibuka") else null, icon = if (b.locked) "lock" else "book")
            }
        }
    }
    if (naming) NameSheet(tr("Buku baru"), label, tr("Buat"), { naming = false }, tr("Nama buku"), 80) { onPick(PageTarget(null, it.trim())) }
}
