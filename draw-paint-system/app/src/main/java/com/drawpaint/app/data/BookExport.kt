package com.drawpaint.app.data

import android.content.Context
import android.graphics.Bitmap
import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.min
import com.drawpaint.app.engine.LayerType
import java.io.OutputStream

enum class ExportFormat(val ext: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
    SVG("svg", "image/svg+xml"),
    WORD("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    TEXT("txt", "text/plain"),
    /** Semua isinya dan masih bisa disunting; dibuka lewat Impor. */
    BOOK("primanotes", "application/octet-stream"),
    PSD("psd", "image/vnd.adobe.photoshop"),
    ORA("ora", "image/openraster");

    val image get() = this == PNG || this == JPEG
    /** Satu berkas untuk tiap halaman. */
    val single get() = image || this == SVG
    /** Bisa hanya sebagian halaman. */
    val framed get() = single || this == PDF
    val layered get() = this == PSD || this == ORA
    val words get() = this == WORD || this == TEXT
}

/** Ukuran lembar PDF; isinya diperkecil atau diperbesar sampai pas, di tengah. */
enum class PrintSize(val label: String, val wMm: Float = 0f, val hMm: Float = 0f) {
    ORIGINAL(tr("Asli")), A4("A4", 210f, 297f), A5("A5", 148f, 210f), LETTER("Letter", 215.9f, 279.4f), F4("F4", 215f, 330f)
}

/** Pilihan di lembar ekspor. */
data class ExportPlan(
    val format: ExportFormat,
    val name: String,
    val pages: List<String>,
    val paper: Boolean = true,
    val writing: Boolean = true,
    val size: PrintSize = PrintSize.ORIGINAL,
    /** Kali ukuran asli halaman, untuk gambar. */
    val scale: Float = 1f,
    /** Kualitas JPEG. */
    val quality: Int = 90,
    /** Gambar halaman ikut di Word. */
    val pictures: Boolean = true,
    /** Hanya bagian halaman ini, bila formatnya [ExportFormat.framed]; lihat [PdfExport.Options.area]. */
    val area: FloatArray? = null,
)

/** Pesan yang langsung bisa ditampilkan. */
class ExportException(message: String) : Exception(message)

object BookExport {
    /**
     * Susun [plan] menjadi berkas di cache: satu berkas, atau satu gambar per halaman. [rec] mengubah tulisan tangan menjadi
     * teks; [canvas] = gambar sketsa dari kanvasnya (argumennya: tanpa latar), karena hanya kanvas yang menghitung semua
     * jenis layer. Membatalkan korutinnya menghentikan ekspor.
     */
    suspend fun run(
        context: Context, store: ArtworkStore, book: Notebook?, dpi: Int, plan: ExportPlan,
        rec: HandwritingRecognizer? = null, canvas: (suspend (Boolean) -> Bitmap?)? = null, onProgress: (Float) -> Unit = {},
    ): List<File> = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val step = { p: Float -> job.ensureActive(); onProgress(p) }
        Exporter.tidy(context)
        val f = Exporter.exportFile(context, plan.name, plan.format.ext)
        val look = PdfExport.Options(book, plan.paper, plan.writing, plan.size, plan.area.takeIf { plan.format.framed })
        suspend fun picture(clear: Boolean) = canvas?.invoke(clear)?.let { framed(it, look.area) } ?: throw ExportException(tr("Gambarnya belum siap. Coba lagi sebentar."))
        try {
            when (plan.format) {
                ExportFormat.PDF ->
                    if (canvas != null) picture(false).let { b -> f.outputStream().buffered().use { PdfExport.picture(b, dpi, plan.size, it) }; b.recycle() }
                    else f.outputStream().buffered().use { PdfExport.write(context, store, plan.pages, dpi, it, look, step) }
                ExportFormat.PNG, ExportFormat.JPEG -> return@withContext plan.pages.mapIndexed { i, id ->
                    step(i / plan.pages.size.toFloat())
                    val to = if (plan.pages.size == 1) f else Exporter.exportFile(context, numbered(plan.name, i, plan.pages.size), plan.format.ext)
                    // JPEG tidak punya tembus pandang.
                    val clear = !plan.paper && plan.format == ExportFormat.PNG
                    val bmp = if (canvas != null) picture(clear) else PdfExport.image(store, id, plan.scale * PdfExport.natural(store.meta(id)), look)
                    to.outputStream().buffered().use { Exporter.encode(bmp, plan.format == ExportFormat.JPEG, plan.quality, it) }
                    bmp.recycle()
                    to
                }
                ExportFormat.SVG -> return@withContext plan.pages.mapIndexed { i, id ->
                    step(i / plan.pages.size.toFloat())
                    val name = if (plan.pages.size == 1) plan.name else numbered(plan.name, i, plan.pages.size)
                    val to = if (plan.pages.size == 1) f else Exporter.exportFile(context, name, plan.format.ext)
                    to.outputStream().use { SvgExport.write(store, id, dpi, name, look, it) }
                    to
                }
                ExportFormat.TEXT -> f.writeText(text(store, book, plan, rec, step))
                ExportFormat.WORD -> f.outputStream().use { word(it, store, book, dpi, plan, rec, step) }
                ExportFormat.BOOK -> f.outputStream().use { Backup.writeItem(store, it, book, plan.pages) }
                ExportFormat.PSD, ExportFormat.ORA -> {
                    val id = plan.pages.first()
                    val merged = if (canvas != null) canvas(false) else Flatten.page(store, id)
                    val doc = LayeredExport.fromStore(store, id, merged) { i, n -> step(i / (n + 1f)) }
                    val scratch = File(f.path + ".tmp")
                    try {
                        f.outputStream().use { if (plan.format == ExportFormat.PSD) Psd.write(doc, it, scratch) else Ora.write(doc, it) }
                    } finally {
                        scratch.delete()
                        merged?.recycle()
                    }
                }
            }
        } catch (e: Throwable) {
            f.delete(); throw e
        }
        step(1f)
        listOf(f)
    }

    /** Bagian [area] gambar [b]. */
    internal fun framed(b: Bitmap, area: FloatArray?): Bitmap {
        val f = PdfExport.frame(area ?: return b, b.width, b.height)
        return Bitmap.createBitmap(b, f[0], f[1], f[2] - f[0], f[3] - f[1]).also { if (it !== b) b.recycle() }
    }

    /** Layer penyesuaian tidak punya padanan di PSD dan ORA. */
    fun skippedLayers(store: ArtworkStore, id: String): Int = runCatching { store.meta(id).layers.count { it.type == LayerType.ADJUST } }.getOrDefault(0)

    /** Beberapa berkas dalam satu zip, untuk disimpan sekaligus. */
    fun zip(context: Context, name: String, files: List<File>): File {
        val out = Exporter.exportFile(context, name, "zip")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            files.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        return out
    }

    internal fun numbered(name: String, index: Int, count: Int) = "$name - ${(index + 1).toString().padStart(count.toString().length, '0')}"

    /** Judul halaman: dari daftar isi, atau nomornya di buku. */
    private fun title(book: Notebook?, id: String): String {
        val n = tr("Halaman %1\$s", (book?.pages?.indexOf(id) ?: 0) + 1)
        return book?.outline?.firstOrNull { it.pageId == id }?.title?.takeIf { it.isNotBlank() } ?: n
    }

    private suspend fun words(store: ArtworkStore, id: String, rec: HandwritingRecognizer?) =
        PageWords.of(store, id, if (rec == null) emptyList() else HandwritingIndex.page(store, id, rec).lines)

    private suspend fun text(store: ArtworkStore, book: Notebook?, plan: ExportPlan, rec: HandwritingRecognizer?, step: (Float) -> Unit): String {
        val parts = plan.pages.mapIndexedNotNull { i, id ->
            step(i / plan.pages.size.toFloat())
            words(store, id, rec).takeIf { !it.isEmpty }?.let { id to it.plain() }
        }
        if (parts.isEmpty()) throw ExportException(
            if (rec == null) tr("Belum ada teks di halaman ini. Nyalakan \"Tulisan tangan jadi teks\" untuk menyertakan coretanmu.") else tr("Belum ada tulisan yang bisa dibaca di halaman ini."),
        )
        return if (plan.pages.size == 1) parts[0].second + "\n" else parts.joinToString("\n\n") { (id, t) -> title(book, id) + "\n\n" + t } + "\n"
    }

    private suspend fun word(out: OutputStream, store: ArtworkStore, book: Notebook?, dpi: Int, plan: ExportPlan, rec: HandwritingRecognizer?, step: (Float) -> Unit) {
        val doc = WordExport(out)
        var filled = false
        plan.pages.forEachIndexed { i, id ->
            step(i / plan.pages.size.toFloat())
            val words = words(store, id, rec)
            val picture = plan.pictures && !store.isBlank(id)
            if (words.isEmpty && !picture) return@forEachIndexed
            if (plan.pages.size > 1) doc.heading(title(book, id), fresh = filled && plan.pictures)
            for (b in words.blocks) when (b) {
                is PageWords.Typed -> doc.rich(b.spec, b.scale * 72f / dpi)
                is PageWords.Grid -> doc.table(b.table, b.scale * 72f / dpi)
                is PageWords.Plain -> b.text.split('\n').forEach(doc::paragraph)
            }
            if (picture) {
                val bmp = PdfExport.image(store, id, PdfExport.natural(store.meta(id)), PdfExport.Options(book))
                doc.picture(bmp, min(170f, 225f * bmp.width / bmp.height))
                bmp.recycle()
            }
            filled = true
        }
        if (!filled) throw ExportException(tr("Halaman yang dipilih masih kosong."))
        doc.finish()
    }
}

/** Rentang halaman yang diketik pengguna: "1-3, 5". */
object PageSpan {
    /** Nomor halaman (mulai 0) menurut [text], atau null bila tidak bisa dibaca atau di luar 1..[count]. "3-" = sampai akhir. */
    fun parse(text: String, count: Int): List<Int>? {
        val out = sortedSetOf<Int>()
        val parts = text.replace(Regex("\\s*[-\u2013\u2014]\\s*"), "-").split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        for (p in parts) {
            val m = Regex("(\\d{1,5})(-(\\d{0,5}))?").matchEntire(p) ?: return null
            val a = m.groupValues[1].toInt()
            val b = when { m.groupValues[2].isEmpty() -> a; m.groupValues[3].isEmpty() -> count; else -> m.groupValues[3].toInt() }
            if (a !in 1..count || b !in a..count) return null
            for (i in a..b) out.add(i - 1)
        }
        return out.toList().ifEmpty { null }
    }

    fun format(pages: Collection<Int>): String {
        val s = pages.toSortedSet().toList()
        val out = ArrayList<String>()
        var i = 0
        while (i < s.size) {
            var j = i
            while (j + 1 < s.size && s[j + 1] == s[j] + 1) j++
            out.add(if (j == i) "${s[i] + 1}" else "${s[i] + 1}-${s[j] + 1}")
            i = j + 1
        }
        return out.joinToString(", ")
    }
}
