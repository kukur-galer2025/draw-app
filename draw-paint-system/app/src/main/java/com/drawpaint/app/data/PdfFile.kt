package com.drawpaint.app.data

import android.content.Context
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.QuarterTurn
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlin.math.abs
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.Writer
import java.security.MessageDigest
import java.util.zip.CRC32

/** PDF yang dibuka dengan PDFBox: teks per huruf dan halaman aslinya. Tidak aman dipakai dari dua thread sekaligus. */
class PdfFile private constructor(val doc: PDDocument) : Closeable {
    val pages: Int get() = doc.numberOfPages

    /** Baris teks halaman [index], posisi dikali [scale] (point -> piksel halaman). */
    fun lines(index: Int, scale: Float): List<TextLine> {
        val c = PdfLines(scale)
        c.setStartPage(index + 1); c.setEndPage(index + 1)
        c.writeText(doc, Void)
        return c.done()
    }

    override fun close() = doc.close()

    private object Void : Writer() {
        override fun write(b: CharArray, off: Int, len: Int) = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    companion object {
        /** Isi PDF besar ditampung di berkas sementara, bukan di memori. */
        fun open(context: Context, file: File, password: String = ""): PdfFile {
            PDFBoxResourceLoader.init(context.applicationContext)
            val memory = MemoryUsageSetting.setupMixed(24L shl 20).setTempDir(context.cacheDir)
            return PdfFile(PDDocument.load(file, password, memory))
        }
    }
}

/** Mengumpulkan huruf dari PDFBox jadi baris. Kata yang jaraknya jauh (kolom, tabel) jadi baris sendiri. */
private class PdfLines(private val scale: Float) : PDFTextStripper() {
    private val out = ArrayList<TextLine>()
    private val row = PdfRow()
    /** Arah baca baris yang sedang disusun di halaman yang ditampilkan: 0 = mendatar, 90 = ke atas, 270 = ke bawah. */
    private var turn = 0
    private var width = 0f
    private var height = 0f
    private var placed = 0
    private var right = 0f
    private var base = 0f

    override fun writeString(text: String, positions: MutableList<TextPosition>) {
        for ((i, p) in positions.withIndex()) {
            val letters = p.unicode ?: continue
            // Halaman mendatar sering disimpan berputar: tulisan yang ikut berputar terbaca biasa di layar.
            val to = Math.floorMod((p.dir - p.rotation).toInt(), 360)
            if (to != turn) {
                flush()
                turn = to
                val lying = p.rotation.toInt() % 180 != 0
                width = (if (lying) p.pageHeight else p.pageWidth) * scale; height = (if (lying) p.pageWidth else p.pageHeight) * scale
            }
            // Tinggi huruf PDFBox hanya perkiraan; ukuran font dipakai selama masuk akal.
            val em = p.fontSizeInPt.let { if (it in p.heightDir..p.heightDir * 4f) it else p.heightDir * 1.45f }
            var word = i == 0
            if (turn != 0) {
                // PDFBox memotong tulisan yang tidak mendatar per huruf: kata dan barisnya dikenali dari jaraknya.
                if (abs(p.yDirAdj - base) > em * 0.6f) flush()
                word = p.xDirAdj - right > em * 0.18f
                right = p.xDirAdj + p.widthDirAdj; base = p.yDirAdj
            }
            row.add(letters, p.xDirAdj * scale, (p.xDirAdj + p.widthDirAdj) * scale, p.yDirAdj * scale, em * scale, word, out)
            settle()
        }
    }

    override fun writeLineSeparator() { if (turn == 0) flush() }
    override fun writePageEnd() { flush(); super.writePageEnd() }

    private fun flush() { row.flush(out); settle() }

    /** Baris yang baru selesai dipindahkan dari arah bacanya ke letaknya di halaman; batas hurufnya hanya ada di baris mendatar. */
    private fun settle() {
        if (turn != 0) for (i in placed until out.size) out[i] = TextLine(out[i].candidates, PdfRow.turned(out[i].bounds, turn, width, height), turn = turn)
        placed = out.size
    }

    fun done(): List<TextLine> { flush(); return out }
}

/** Satu baris yang sedang disusun. Dipisah dari PDFBox supaya bisa diuji. */
internal class PdfRow {
    private val text = StringBuilder()
    private val edges = ArrayList<Float>()
    private var right = 0f
    private var top = 0f
    private var bottom = 0f

    /** [letters] menempati [l]..[r] di garis dasar [base]; [em] = ukuran hurufnya. */
    fun add(letters: String, l: Float, r: Float, base: Float, em: Float, newWord: Boolean, out: MutableList<TextLine>) {
        if (letters.isEmpty() || em <= 0f) return
        // Mundur jauh berarti baris lain, atau tulisan dari kanan ke kiri: urutannya tidak bisa dijadikan batas huruf.
        if (text.isNotEmpty() && (l - right > em * GAP || l < right - em)) flush(out)
        if (text.isEmpty()) { edges.add(l); top = base - em * ASCENT; bottom = base + em * DESCENT }
        else {
            if (newWord && !text.last().isWhitespace() && !letters.first().isWhitespace()) { text.append(' '); edges.add(maxOf(l, edges.last())) }
            top = minOf(top, base - em * ASCENT); bottom = maxOf(bottom, base + em * DESCENT)
        }
        val start = maxOf(l, edges.last()); val end = maxOf(r, start)
        letters.forEachIndexed { i, c -> text.append(if (c == '\u00a0') ' ' else c); edges.add(start + (end - start) * (i + 1) / letters.length) }
        right = end
    }

    fun flush(out: MutableList<TextLine>) {
        val a = text.indexOfFirst { !it.isWhitespace() }
        if (a >= 0) {
            val b = text.indexOfLast { !it.isWhitespace() } + 1
            val e = FloatArray(b - a + 1) { edges[a + it] }
            out.add(TextLine(listOf(text.substring(a, b)), floatArrayOf(e.first(), top, e.last(), bottom), e))
        }
        text.setLength(0); edges.clear()
    }

    companion object {
        /** Jarak antarkata yang lebih lebar dari ini (dalam ukuran huruf) memisahkan kolom. */
        private const val GAP = 2.2f
        private const val ASCENT = 0.86f
        private const val DESCENT = 0.24f

        /** Kotak [b] dari arah bacanya sendiri ke halaman selebar [width] x [height] yang dibaca ke arah [turn]. */
        fun turned(b: FloatArray, turn: Int, width: Float, height: Float): FloatArray = when (turn) {
            90 -> floatArrayOf(b[1], height - b[2], b[3], height - b[0])
            180 -> floatArrayOf(width - b[2], height - b[3], width - b[0], height - b[1])
            270 -> floatArrayOf(width - b[3], b[0], width - b[1], b[2])
            else -> b
        }
    }
}

/**
 * PDF asli dari halaman yang diimpor. Berkasnya disimpan sekali per dokumen (artworks/pdf_<sidik>/source.pdf); tiap halaman
 * hanya mencatat halaman ke berapa. Dipakai saat ekspor supaya tulisan dokumen tetap tajam dan bisa dipilih.
 */
class PdfSource(val key: String, val index: Int, val width: Int, val height: Int, val paper: Long, val turn: Int = 0) {
    /** [width] x [height] = ukurannya sebelum halamannya diputar [turn] derajat. */
    val turned get() = QuarterTurn(turn, width, height)
    fun fits(m: DocMeta) = turned.let { it.outW == m.width && it.outH == m.height }

    // Versi aplikasi yang belum mengenal putaran tidak boleh memakai halaman aslinya: sidiknya dibuat tidak cocok.
    fun save(dir: File) = File(dir, MARK).writeText(JSONObject().put("pdf", key).put("page", index).put("w", width).put("h", height)
        .put("crc", paper xor (turn.toLong() shl 32)).apply { if (turn != 0) put("turn", turn) }.toString())

    companion object {
        const val MARK = "pdf_page.json"
        private const val PREFIX = "pdf_"
        private const val NAME = "source.pdf"
        /** Dokumen yang baru diimpor belum tentu sudah tercatat di bukunya. */
        private const val FRESH_MS = 24L * 60 * 60 * 1000

        fun of(dir: File): PdfSource? {
            val f = File(dir, MARK)
            if (!f.exists()) return null
            return runCatching { JSONObject(f.readText()).let { o -> o.optInt("turn").let { t -> PdfSource(o.getString("pdf"), o.getInt("page"), o.getInt("w"), o.getInt("h"), o.getLong("crc") xor (t.toLong() shl 32), t) } } }.getOrNull()
        }

        fun file(store: ArtworkStore, key: String): File? =
            key.takeIf { k -> k.isNotEmpty() && k.all { it.isLetterOrDigit() } }?.let { File(File(store.root, PREFIX + it), NAME) }

        /** Simpan salinan [pdf]; berkas yang sama tidak disimpan dua kali. Null = ruang penyimpanan tidak cukup. */
        fun keep(store: ArtworkStore, pdf: File): String? {
            val sha = MessageDigest.getInstance("SHA-256")
            pdf.inputStream().use { s -> val b = ByteArray(1 shl 16); while (true) { val n = s.read(b); if (n < 0) break; sha.update(b, 0, n) } }
            val key = sha.digest().take(12).joinToString("") { "%02x".format(it) }
            val to = file(store, key)!!
            if (to.length() == pdf.length()) return key
            if (store.root.usableSpace < pdf.length() + (64L shl 20)) return null
            to.parentFile!!.mkdirs()
            val tmp = File(to.parentFile, "$NAME.tmp")
            return try {
                pdf.copyTo(tmp, overwrite = true)
                if (tmp.renameTo(to)) key else null
            } catch (e: IOException) {
                null
            } finally {
                tmp.delete()
            }
        }

        /** Sidik isi layer di disk: berubah kalau halamannya pernah disunting. */
        fun print(store: ArtworkStore, pageId: String, layerId: String): Long = print(store.dir(pageId), layerId)

        fun print(page: File, layerId: String): Long {
            val crc = CRC32()
            val dir = File(File(page, "layers"), layerId)
            dir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }.forEach { crc.update(it.name.toByteArray()); crc.update(it.readBytes()) }
            return crc.value
        }

        /** Berkas PDF yang ikut dibawa bila halaman [pages] dicadangkan. */
        fun foldersOf(store: ArtworkStore, pages: Collection<String>): Set<String> = pages.mapNotNull { of(store.dir(it))?.key }.mapTo(HashSet()) { PREFIX + it }

        /** Hapus dokumen yang tidak dipakai halaman mana pun, termasuk yang ada di sampah. */
        fun sweep(store: ArtworkStore, now: Long = System.currentTimeMillis()) {
            val kept = store.root.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(PREFIX) && now - it.lastModified() > FRESH_MS }
            if (kept.isEmpty()) return
            val used = HashSet<String>()
            (store.root.listFiles().orEmpty().asSequence() + Trash(store).folders()).forEach { d -> of(d)?.let { used.add(PREFIX + it.key) } }
            kept.filter { it.name !in used }.forEach { it.deleteRecursively() }
        }
    }
}
