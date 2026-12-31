package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.Pictures
import com.drawpaint.app.engine.VectorStroke
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pembaca tulisan cetak di dalam gambar (huruf Latin). Berjalan di perangkat; gambarnya tidak dikirim ke mana pun. */
class PictureReader : Closeable {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { opened = true } }
    @Volatile private var opened = false

    /** Baris yang terbaca, kotaknya dalam piksel [picture]. */
    suspend fun read(picture: Bitmap): List<TextLine> = client.process(InputImage.fromBitmap(picture, 0)).awaitTask().textBlocks
        .flatMap { it.lines }.mapNotNull { l ->
            val b = l.boundingBox ?: return@mapNotNull null
            l.text.trim().takeIf { it.isNotEmpty() }?.let { TextLine(listOf(it), floatArrayOf(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())) }
        }

    override fun close() { if (opened) client.close() }
}

/**
 * Tulisan di dalam gambar: foto, tangkapan layar, slide yang diimpor sebagai gambar, dan halaman hasil pindai. Tiap gambar dibaca
 * sekali, saat pertama kali dicari; hasilnya disimpan menurut isi gambarnya, jadi berlaku juga untuk salinannya di halaman lain.
 */
object PictureText {
    private const val FOLDER = "picture_text"
    /** Kotak baris disimpan dalam sepersepuluh ribu lebar dan tinggi gambarnya. */
    private const val UNIT = 10_000f
    /** Sisi terpanjang gambar yang dibaca. */
    private const val SIDE = 2400
    /** Lebih kecil dari ini hanya hiasan. */
    private const val TINY = 48

    private val prints = ConcurrentHashMap<String, Pair<Long, Long>>()

    private fun file(store: ArtworkStore, key: String): File? =
        key.takeIf { k -> k.isNotEmpty() && k.all { it.isLetterOrDigit() || it == '_' || it == '-' } }?.let { File(File(store.root.parentFile, FOLDER), "$it.json") }

    /** Null = gambarnya belum dibaca. */
    private fun load(store: ArtworkStore, key: String): List<TextLine>? =
        file(store, key)?.takeIf { it.exists() }?.let { f -> runCatching { PdfText.decode(f.readText()) }.getOrNull() }

    /** Simpan tulisan gambar [key] yang berukuran [w] x [h]; kotak [lines] dalam ukuran yang sama. */
    fun save(store: ArtworkStore, key: String, lines: List<TextLine>, w: Float, h: Float) {
        val to = file(store, key) ?: return
        to.parentFile!!.mkdirs()
        val tmp = File(to.parentFile, "${to.name}.tmp")
        tmp.writeText(PdfText.encode(lines.map { TextLine(listOf(it.text), scaled(it.bounds, UNIT / w, UNIT / h)) }))
        if (!tmp.renameTo(to)) { to.delete(); tmp.renameTo(to) }
    }

    private fun scaled(b: FloatArray, x: Float, y: Float) = floatArrayOf(b[0] * x, b[1] * y, b[2] * x, b[3] * y)

    /** Baris gambar (kotak dalam [UNIT]) di tempat gambarnya terpasang. Yang terpotong di luar bingkainya dilewati. */
    internal fun placed(lines: List<TextLine>, s: VectorStroke): List<TextLine> {
        val c = s.obj?.crop ?: return emptyList()
        val m = ObjectMath.matrix(s.quad, 1f, 1f)
        return lines.mapNotNull { line ->
            val b = line.bounds
            val u = floatArrayOf((b[0] / UNIT - c.l) / c.width, (b[2] / UNIT - c.l) / c.width)
            val v = floatArrayOf((b[1] / UNIT - c.t) / c.height, (b[3] / UNIT - c.t) / c.height)
            if ((u[0] + u[1]) / 2 !in 0f..1f || (v[0] + v[1]) / 2 !in 0f..1f) return@mapNotNull null
            val xs = u.flatMap { x -> v.map { y -> m[0] * x + m[2] * y + m[4] } }
            val ys = u.flatMap { x -> v.map { y -> m[1] * x + m[3] * y + m[5] } }
            TextLine(line.candidates, floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max()))
        }
    }

    private fun pictures(store: ArtworkStore, id: String, meta: DocMeta): List<VectorStroke> =
        meta.layers.filter { it.type == LayerType.OBJECT && it.visible }.flatMap { store.vectors(id, it.id) }.filter { it.obj?.image != null }

    /** Kunci kertas halaman yang mungkin berupa gambar; null = pasti pola biasa, atau teks PDF-nya sudah ada. */
    private fun paperKey(store: ArtworkStore, id: String, meta: DocMeta): String? {
        val dir = store.dir(id)
        if (OpenBoard.has(meta) || PagePaper.neverPicture(dir) || PdfText.load(dir).isNotEmpty()) return null
        val layer = meta.layers.firstOrNull { it.name == NotebookStore.PAPER_LAYER && it.type == LayerType.RASTER && it.visible } ?: return null
        // Sidiknya membaca seluruh isi layer: cukup sekali per perubahan halaman.
        val print = prints[id]?.takeIf { it.first == meta.updatedAt }?.second ?: PdfSource.print(dir, layer.id).also { prints[id] = meta.updatedAt to it }
        return "paper_${layer.id}_${print.toString(16)}"
    }

    /** Ada gambar di halaman [id] yang belum pernah dibaca. */
    fun unread(store: ArtworkStore, id: String): Boolean = runCatching {
        val meta = store.meta(id)
        fun missing(key: String) = file(store, key)?.exists() == false
        pictures(store, id, meta).any { missing(it.obj!!.image!!) } || paperKey(store, id, meta)?.let(::missing) == true
    }.getOrDefault(false)

    /**
     * Tulisan di semua gambar halaman [id], letaknya dalam piksel halaman. [reader] null = hanya yang sudah pernah dibaca.
     * [book] = kertas bukunya.
     */
    suspend fun of(store: ArtworkStore, id: String, book: PaperSpec, reader: PictureReader?): List<TextLine> {
        val meta = runCatching { store.meta(id) }.getOrNull() ?: return emptyList()
        val paper = paperKey(store, id, meta)?.let { key ->
            (load(store, key) ?: reader?.let { guarded { readPaper(store, id, meta, key, book, it) } }).orEmpty()
                .map { TextLine(it.candidates, scaled(it.bounds, meta.width / UNIT, meta.height / UNIT)) }
        }.orEmpty()
        return paper + pictures(store, id, meta).flatMap { s ->
            val key = s.obj!!.image!!
            placed((load(store, key) ?: reader?.let { guarded { readPicture(store, key, it) } }).orEmpty(), s)
        }
    }

    /** Tulisan cetak di dalam [area] halaman [id], urut baca: teks PDF, lalu yang ada di gambar. */
    suspend fun inside(store: ArtworkStore, id: String, book: PaperSpec, area: FloatArray, reader: PictureReader): List<TextLine> =
        (PdfText.load(store.dir(id)) + of(store, id, book, reader)).filter { l ->
            val x = (l.bounds[0] + l.bounds[2]) / 2; val y = (l.bounds[1] + l.bounds[3]) / 2
            x in area[0]..area[2] && y in area[1]..area[3]
        }

    /** Tulisan di foto [s] saja, kotaknya dalam piksel gambarnya (jadi tetap lurus walaupun fotonya diputar). Null = gambarnya tidak bisa dibaca. */
    suspend fun inside(store: ArtworkStore, s: VectorStroke, reader: PictureReader): List<TextLine>? {
        val o = s.obj ?: return null
        val key = o.image ?: return null
        val size = Pictures.size(key) ?: return null
        val c = o.crop
        return (load(store, key) ?: readPicture(store, key, reader))?.filter { l ->
            (l.bounds[0] + l.bounds[2]) / 2 / UNIT in c.l..c.l + c.width && (l.bounds[1] + l.bounds[3]) / 2 / UNIT in c.t..c.t + c.height
        }?.map { TextLine(it.candidates, scaled(it.bounds, size.width / UNIT, size.height / UNIT)) }
    }

    /** Gambar yang gagal dibaca tidak menggagalkan pencarian, dan dicoba lagi lain kali. */
    private inline fun guarded(read: () -> List<TextLine>?): List<TextLine>? = try { read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    private suspend fun readPicture(store: ArtworkStore, key: String, reader: PictureReader): List<TextLine>? {
        val size = Pictures.size(key) ?: return null // berkasnya belum terunduh
        if (min(size.width, size.height) < TINY) { save(store, key, emptyList(), 1f, 1f); return emptyList() }
        val k = min(1f, SIDE / max(size.width, size.height).toFloat())
        val b = Pictures.read(key, Pictures.sampleFor(size, size.width * k, size.height * k)) ?: return null
        save(store, key, reader.read(b), b.width.toFloat(), b.height.toFloat())
        return load(store, key)
    }

    private suspend fun readPaper(store: ArtworkStore, id: String, meta: DocMeta, key: String, book: PaperSpec, reader: PictureReader): List<TextLine>? {
        if (PagePaper.sheet(store, id, book) is PagePaper.Sheet.Drawn) { save(store, key, emptyList(), 1f, 1f); return emptyList() }
        val layer = meta.layers.first { it.name == NotebookStore.PAPER_LAYER && it.type == LayerType.RASTER }
        val k = min(1f, SIDE / max(meta.width, meta.height).toFloat())
        val b = Bitmap.createBitmap(max(1, (meta.width * k).roundToInt()), max(1, (meta.height * k).roundToInt()), Bitmap.Config.ARGB_8888)
        try {
            b.eraseColor(Color.WHITE)
            store.paintLayer(Canvas(b).apply { scale(k, k) }, id, meta, layer, Paint(Paint.FILTER_BITMAP_FLAG))
            save(store, key, reader.read(b), b.width.toFloat(), b.height.toFloat())
        } finally {
            b.recycle()
        }
        return load(store, key)
    }
}
