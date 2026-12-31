package com.drawpaint.app.ui

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.data.SharedText
import com.drawpaint.app.data.reasonOf
import com.drawpaint.app.tr
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.net.Uri
import com.drawpaint.app.I18n
import com.drawpaint.app.data.cloud.SyncSession

/** Yang harus dilakukan editor begitu buku [bookId] terbuka. */
sealed interface NoteRequest {
    val bookId: String
    /** Buka utas komentar (id server). */
    data class Thread(override val bookId: String, val threadId: String) : NoteRequest
    /** Siapkan halaman kosong untuk catatan cepat. */
    data class Blank(override val bookId: String) : NoteRequest
    /** Masukkan audio kiriman aplikasi lain sebagai rekaman. */
    data class Audio(override val bookId: String, val uri: Uri) : NoteRequest
    /** Taruh teks kiriman aplikasi lain sebagai ketikan di halaman yang terbuka. */
    class Text(override val bookId: String, val text: SharedText) : NoteRequest
    /** Buka satu halaman, sorot [box] di sana, dan putar [play] (id rekaman, milidetik). [pageId] kosong = halaman terakhir yang dibuka. */
    class Place(override val bookId: String, val pageId: String, val box: FloatArray?, val play: Pair<String, Long>? = null) : NoteRequest
}

/** Buku catatan yang sedang dibuka di editor. */
class NoteSession(
    val notebook: Notebook,
    val pageIndex: Int,
    val notebooks: NotebookStore,
    /** Pindah halaman (editor sudah menyimpan halaman saat ini). */
    val onPage: (Int) -> Unit,
    /** Buku berubah (halaman ditambah/dihapus, rekaman baru) dan sudah disimpan. Kedua: halaman yang dibuka; null = tetap. */
    val onNotebook: (Notebook, String?) -> Unit,
    /** Sinkron cloud bila buku ini tersambung dan pengguna sudah masuk. */
    val sync: SyncSession? = null,
    val signedIn: Boolean = false,
    /** Buka dialog bagikan/anggota (halaman sudah disimpan). */
    val onShare: (() -> Unit)? = null,
    /** Buka lembar masuk akun. */
    val onAccount: () -> Unit = {},
    /** Sorot area di halaman tertentu begitu dibuka (dari pencarian tulisan di galeri). */
    val focus: Pair<String, FloatArray>? = null,
    /** Permintaan dari luar editor (notifikasi, catatan cepat) saat buku ini terbuka. */
    val request: NoteRequest? = null,
    /** Buka tempat lain, di buku ini atau buku mana pun. */
    val onPlace: (NoteRequest.Place) -> Unit = {},
    val onRequestDone: () -> Unit = {},
    /** Halaman yang terbuka papan tulis. Satu buku bisa berisi keduanya. */
    val board: Boolean = notebook.paper.size.open,
) {
    /** Kertas halaman yang terbuka. */
    val paper = notebook.paper.forPage(board)
    val pxPerMm get() = paper.pxPerMm
    val pageId get() = notebook.pages[pageIndex.coerceIn(0, notebook.pages.lastIndex)]
}

fun formatMs(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

// ================================================================ print (NT-07)

/** Cetak file PDF yang sudah dibuat lewat layanan print Android. */
fun printPdf(context: Context, pdf: File, jobName: String, pageCount: Int) {
    val pm = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    pm.print(jobName, object : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel?.isCanceled == true) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(PrintDocumentInfo.Builder("$jobName.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(pageCount).build(), true)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
            runCatching {
                FileInputStream(pdf).use { input -> FileOutputStream(dest.fileDescriptor).use { input.copyTo(it) } }
            }.onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                .onFailure { cb.onWriteFailed(reasonOf(it)) }
        }
    }, null)
}

fun recordingLabel(time: Long): String = tr("Rekaman ") + SimpleDateFormat("d MMM ${I18n.clock}", I18n.locale).format(Date(time))
