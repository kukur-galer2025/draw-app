package com.drawpaint.app.data

import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.THUMB_SIDE
import com.drawpaint.app.engine.shrunkTo
import com.drawpaint.app.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

open class PdfImportException(message: String) : IOException(message)
/** PDF butuh kata sandi untuk dibuka; [wrong] = kata sandi yang dicoba salah. */
class PdfLockedException(val wrong: Boolean) : PdfImportException(tr("PDF ini dikunci kata sandi"))

/**
 * Impor PDF ke buku catatan: tiap halaman PDF menjadi halaman catatan dengan isi PDF di layer Kertas (terkunci),
 * lalu layer Stabilo dan Tinta kosong di atasnya untuk dicoret. Penghapus tidak bisa merusak isi PDF.
 */
object PdfImport {
    /** Resolusi halaman: sama dengan halaman catatan biasa supaya ukuran pen dalam mm tetap benar. */
    const val DPI = 200
    /** Sisi terpanjang halaman (A4 300 dpi). Halaman PDF yang sangat besar diturunkan resolusinya. */
    const val MAX_SIDE = 3508
    const val MAX_PAGES = 500
    /** Sisi terpanjang halaman yang menjadi gambar di papan tulis. */
    private const val SHEET_SIDE = 2200

    class Info(val name: String, val pages: Int)

    /** Salin PDF ke cache dulu: PdfRenderer butuh file yang bisa di-seek, tidak semua penyedia memberi itu. */
    private inline fun <T> open(context: Context, uri: Uri, block: (PdfRenderer, File) -> T): T {
        val tmp = File(context.cacheDir, "import_${UUID.randomUUID()}.pdf")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw PdfImportException(tr("File PDF tidak bisa dibuka"))
            input.use { i -> FileOutputStream(tmp).use { i.copyTo(it) } }
            val head = tmp.inputStream().use { s -> ByteArray(5).also { s.read(it) } }
            if (String(head, Charsets.ISO_8859_1) != "%PDF-") throw PdfImportException(tr("File ini bukan PDF"))
            val fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(fd)
            } catch (e: SecurityException) {
                fd.close(); throw PdfLockedException(false)
            } catch (e: IOException) {
                fd.close(); throw PdfImportException(tr("PDF rusak atau formatnya tidak didukung"))
            }
            return renderer.use { block(it, tmp) }
        } finally {
            tmp.delete()
        }
    }

    /**
     * Jalankan [block] dengan PDF yang bisa dibaca. PDF terkunci dibuka dulu dengan kata sandi dari [password] ke salinan
     * sementara; salinannya dihapus begitu selesai.
     */
    suspend fun <T> unlocked(context: Context, uri: Uri, password: suspend (wrong: Boolean) -> String, block: suspend (Uri) -> T): T {
        val locked = try { info(context, uri); false } catch (e: PdfLockedException) { true }
        if (!locked) return block(uri)
        val src = File(context.cacheDir, "locked_${UUID.randomUUID()}.pdf"); val out = File(context.cacheDir, "unlocked_${UUID.randomUUID()}.pdf")
        try {
            (context.contentResolver.openInputStream(uri) ?: throw PdfImportException(tr("File PDF tidak bisa dibuka"))).use { i -> FileOutputStream(src).use { i.copyTo(it) } }
            var wrong = false
            while (true) {
                val word = password(wrong)
                try {
                    PdfFile.open(context, src, word).use { it.doc.isAllSecurityToBeRemoved = true; it.doc.save(out) }
                    break
                } catch (e: InvalidPasswordException) {
                    wrong = true
                } catch (e: IOException) {
                    throw PdfImportException(tr("PDF ini memakai kunci yang belum didukung"))
                }
            }
            return block(Uri.fromFile(out))
        } finally {
            src.delete(); out.delete()
        }
    }

    /** Daftar isi PDF (kosong kalau tidak ada, file terlalu besar, atau gagal dibaca). */
    private fun outlineOf(file: File): List<PdfOutline.Item> =
        if (file.length() > PdfOutline.MAX_BYTES) emptyList() else runCatching { PdfOutline.read(file.readBytes()) }.getOrDefault(emptyList())

    fun info(context: Context, uri: Uri): Info {
        val name = displayName(context, uri)?.substringBeforeLast('.')?.ifBlank { null } ?: "PDF"
        return Info(name, open(context, uri) { pdf, _ -> pdf.pageCount })
    }

    /** Nama file dari penyedia dokumen. */
    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    /** Kertas yang paling mendekati ukuran halaman PDF (untuk halaman kosong yang ditambah nanti). */
    fun paperFor(wPt: Int, hPt: Int, dpi: Int): PaperSpec {
        val wMm = wPt / 72f * 25.4f; val hMm = hPt / 72f * 25.4f
        val short = min(wMm, hMm); val long = max(wMm, hMm)
        val size = listOf(PaperSize.A5, PaperSize.A4, PaperSize.A3).minBy { abs(it.wMm - short) + abs(it.hMm - long) }
        return PaperSpec(size, landscape = wMm > hMm, pattern = PaperPattern.BLANK, color = PaperColor.WHITE, dpi = dpi)
    }

    /** dpi untuk halaman berukuran [wPt] x [hPt] point (1/72 inci). */
    fun dpiFor(wPt: Int, hPt: Int): Int {
        val longPt = max(1, max(wPt, hPt))
        return min(DPI, (MAX_SIDE * 72f / longPt).toInt()).coerceAtLeast(36)
    }

    /**
     * Buku catatan baru dari PDF. [onProgress] (selesai, total) dipanggil di thread pemanggil.
     * Bila dibatalkan atau gagal, halaman yang sudah dibuat dihapus lagi.
     */
    suspend fun createNotebook(
        context: Context, store: ArtworkStore, notebooks: NotebookStore, uri: Uri, name: String,
        onProgress: (Int, Int) -> Unit,
    ): Notebook {
        val now = System.currentTimeMillis()
        val created = ArrayList<String>()
        try {
            return open(context, uri) { pdf, file ->
                if (pdf.pageCount == 0) throw PdfImportException(tr("PDF tidak berisi halaman"))
                val first = pdf.openPage(0).use { paperFor(it.width, it.height, dpiFor(it.width, it.height)) }
                val shell = Notebook("nb_" + UUID.randomUUID(), name, first, emptyList(), now, now)
                renderPages(context, store, pdf, file, shell, 0, created, onProgress)
                // Bookmark PDF jadi daftar isi buku.
                val outline = PdfOutline.toOutline(outlineOf(file), created)
                shell.copy(pages = created.toList(), outline = outline, outlineUpdatedAt = if (outline.isEmpty()) 0 else now, source = Notebook.SOURCE_DOC).also(notebooks::save)
            }
        } catch (e: Throwable) {
            created.forEach { runCatching { store.delete(it) }.onFailure { /* sisa file dibersihkan nanti */ } }
            throw e
        }
    }

    /** Sisipkan semua halaman PDF setelah halaman [afterIndex]. Mengembalikan buku baru dan indeks halaman PDF pertama. */
    suspend fun insertPages(
        context: Context, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, afterIndex: Int, uri: Uri,
        onProgress: (Int, Int) -> Unit,
    ): Pair<Notebook, Int> {
        val created = ArrayList<String>()
        try {
            return open(context, uri) { pdf, file ->
                if (pdf.pageCount == 0) throw PdfImportException(tr("PDF tidak berisi halaman"))
                if (nb.pages.size + min(pdf.pageCount, MAX_PAGES) > 1000) throw PdfImportException(tr("Buku catatan maksimal 1.000 halaman"))
                renderPages(context, store, pdf, file, nb, nb.pages.size, created, onProgress)
                val at = (afterIndex + 1).coerceIn(0, nb.pages.size)
                val pages = nb.pages.toMutableList().apply { addAll(at, created) }
                // Bookmark PDF ditambahkan ke daftar isi, tanpa mengganti judul halaman yang sudah ada.
                val added = PdfOutline.toOutline(outlineOf(file), created).filter { e -> nb.outline.none { it.pageId == e.pageId } }
                val outline = nb.outline + added
                val next = notebooks.commit(nb, nb.copy(pages = pages, outline = outline, outlineUpdatedAt = if (added.isEmpty()) nb.outlineUpdatedAt else System.currentTimeMillis()))
                next to next.pages.indexOf(created.first())
            }
        } catch (e: Throwable) {
            created.forEach { runCatching { store.delete(it) }.onFailure { /* sisa file dibersihkan nanti */ } }
            throw e
        }
    }

    /**
     * Halaman PDF sebagai gambar, [per] lembar sekali [each]. Mengembalikan jumlah halaman yang dibaca. Gambarnya bergaris tepi
     * tipis, karena halaman putih di papan putih tidak terlihat batasnya.
     */
    suspend fun sheets(context: Context, store: ArtworkStore, uri: Uri, per: Int, onProgress: (Int, Int) -> Unit, each: (List<DocBoard.Sheet>) -> Unit): Int = open(context, uri) { pdf, file ->
        // Teksnya disimpan supaya gambarnya tetap bisa dicari; hasil pindai tidak punya teks dan dibaca saat dicari.
        val source = runCatching { PdfFile.open(context, file) }.getOrNull()
        try { sheets(store, pdf, source, per, onProgress, each) } finally { quietly { source?.close() } }
    }

    private suspend fun sheets(store: ArtworkStore, pdf: PdfRenderer, source: PdfFile?, per: Int, onProgress: (Int, Int) -> Unit, each: (List<DocBoard.Sheet>) -> Unit): Int {
        val total = min(pdf.pageCount, MAX_PAGES)
        if (total == 0) throw PdfImportException(tr("PDF tidak berisi halaman"))
        val part = ArrayList<DocBoard.Sheet>()
        val edge = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0xFFC9CBD2.toInt() }
        for (i in 0 until total) {
            currentCoroutineContext().ensureActive()
            part.add(pdf.openPage(i).use { page ->
                val k = SHEET_SIDE / max(1, max(page.width, page.height)).toFloat()
                val b = Bitmap.createBitmap(max(1, (page.width * k).roundToInt()), max(1, (page.height * k).roundToInt()), Bitmap.Config.ARGB_8888)
                try {
                    b.eraseColor(Color.WHITE) // halaman PDF bisa transparan
                    page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Canvas(b).drawRect(1.5f, 1.5f, b.width - 1.5f, b.height - 1.5f, edge)
                    val id = BookBoard.photo(b, SHEET_SIDE)
                    val lines = source?.let { s -> runCatching { s.lines(i, k) }.getOrNull() } ?: PdfText.extract(page, k)
                    if (lines.isNotEmpty()) runCatching { PictureText.save(store, id, lines, b.width.toFloat(), b.height.toFloat()) }
                    DocBoard.Sheet(id, page.width / 72f * 25.4f, page.height / 72f * 25.4f)
                } finally {
                    b.recycle()
                }
            })
            if (part.size == per || i == total - 1) { each(part.toList()); part.clear() }
            onProgress(i + 1, total)
        }
        return total
    }

    private suspend fun renderPages(
        context: Context, store: ArtworkStore, pdf: PdfRenderer, file: File, nb: Notebook, numberOffset: Int, created: MutableList<String>,
        onProgress: (Int, Int) -> Unit,
    ) {
        // PDF yang tidak terbaca PDFBox tetap diimpor: teksnya dari sistem kalau bisa, ekspornya memakai gambar halaman.
        val source = runCatching { PdfFile.open(context, file) }.getOrNull()
        try { renderPages(store, pdf, source, source?.let { PdfSource.keep(store, file) }, nb, numberOffset, created, onProgress) } finally { quietly { source?.close() } }
    }

    private suspend fun renderPages(
        store: ArtworkStore, pdf: PdfRenderer, source: PdfFile?, key: String?, nb: Notebook, numberOffset: Int, created: MutableList<String>,
        onProgress: (Int, Int) -> Unit,
    ) {
        val total = min(pdf.pageCount, MAX_PAGES)
        val form = source?.let { s -> runCatching { PdfForm.Reader(s.doc) }.getOrNull() }?.takeIf { it.any }
        for (i in 0 until total) {
            currentCoroutineContext().ensureActive()
            var text: List<TextLine> = emptyList(); var pt = 1f
            val bmp = pdf.openPage(i).use { page ->
                val dpi = dpiFor(page.width, page.height)
                val w = max(1, (page.width * dpi / 72f).roundToInt())
                val h = max(1, (page.height * dpi / 72f).roundToInt())
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE) // halaman PDF bisa transparan
                page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val scale = w / page.width.toFloat(); pt = scale
                text = source?.let { s -> runCatching { s.lines(i, scale) }.getOrNull() } ?: PdfText.extract(page, scale)
                b
            }
            try {
                val pageId = pageFromBitmap(store, nb, bmp, numberOffset + i + 1)
                created.add(pageId)
                runCatching { PdfText.save(store.dir(pageId), text) }.onFailure { /* halaman tetap ada, hanya tidak bisa dicari */ }
                form?.let { f -> runCatching {
                    val fields = f.all(i, bmp.width.toFloat())
                    fields.filter { !it.second }.map { it.first }.takeIf { it.isNotEmpty() }?.let { PdfForm.save(store.dir(pageId), it) }
                    val values = PdfForm.values(fields.map { it.first }, pt)
                    if (values.isNotEmpty()) { store.fill(pageId, mapOf(ObjectLayer.BACK.label to values)); Flatten.thumb(store, pageId) }
                }.onFailure { /* kolomnya tetap bisa ditulisi biasa */ } }
                if (key != null) runCatching {
                    val paper = store.meta(pageId).layers.first { it.name == NotebookStore.PAPER_LAYER }.id
                    PdfSource(key, i, bmp.width, bmp.height, PdfSource.print(store, pageId, paper)).save(store.dir(pageId))
                }.onFailure { /* halaman ini diekspor sebagai gambar */ }
            } finally {
                bmp.recycle()
            }
            onProgress(i + 1, total)
        }
    }

    /** Halaman catatan dengan [bmp] sebagai layer Kertas yang terkunci. */
    fun pageFromBitmap(store: ArtworkStore, nb: Notebook, bmp: Bitmap, number: Int, color: PaperColor = PaperColor.WHITE): String {
        val w = bmp.width; val h = bmp.height
        val layers = listOf(ImportedLayer(NotebookStore.PAPER_LAYER, NotebookStore.bitmapBytes(bmp), locked = true)) +
            NotebookStore.writingLayers(w, h, blackPaper = color.dark)
        val pageId = store.createFromLayers(tr("%1\$s – hal. %2\$s", nb.name, number), w, h, layers, background = color.argb)
        File(store.dir(pageId), ArtworkStore.PAGE_MARK).writeText(nb.id)
        // Thumbnail langsung, supaya galeri dan daftar halaman tidak kosong sebelum halaman dibuka.
        val thumb = bmp.shrunkTo(THUMB_SIDE).let { if (it === bmp) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        runCatching { store.writeThumb(pageId, thumb) }.onFailure { /* thumbnail dibuat ulang saat halaman disimpan */ }
        return pageId
    }

    fun message(e: Throwable): String = when (e) {
        is PdfImportException -> e.message ?: tr("Gagal mengimpor PDF")
        is OutOfMemoryError -> tr("Memori tidak cukup untuk halaman PDF ini")
        is CancellationException -> tr("Impor dibatalkan")
        else -> tr("Gagal mengimpor PDF: %1\$s", reasonOf(e))
    }
}
