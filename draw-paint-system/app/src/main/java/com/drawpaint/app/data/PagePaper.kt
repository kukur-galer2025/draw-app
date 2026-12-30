package com.drawpaint.app.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.drawpaint.app.engine.DocMeta
import com.drawpaint.app.engine.LayerMeta
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.PaintRenderer
import com.drawpaint.app.engine.QuarterTurn
import com.drawpaint.app.engine.SheetLook
import com.drawpaint.app.engine.TILE
import com.drawpaint.app.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.min

/**
 * Kertas halaman yang bisa digambar ulang sebesar apa pun: halaman PDF aslinya, atau pola kertasnya. Tidak aman dipakai dari
 * dua thread sekaligus.
 */
sealed interface PagePaper : Closeable {
    /** Zoom (piksel layar per piksel halaman) mulai dari mana gambar ulangnya dipakai. */
    val from: Float

    /** Pola papan tulis yang tidak bertepi; null = kertasnya hanya bisa dipakai sebagai gambar. */
    val look: SheetLook? get() = null

    /** Isi [out] dengan bagian halaman mulai dari ([l], [t]), [scale] piksel per piksel halaman. */
    fun draw(out: Bitmap, l: Float, t: Float, scale: Float)

    /**
     * Gambar kertasnya sebagai garis dan huruf di [c]; false = hanya ada sebagai gambar. [px] = satu piksel hasilnya dalam piksel
     * halaman, [area] = hanya bagian ini yang perlu.
     */
    fun paint(c: Canvas, px: Float = 1f, area: Rect? = null): Boolean = false

    override fun close() = Unit

    companion object {
        /** Kertas halamannya, yang bisa berbeda dari kertas bukunya; ikut di salinan dan di kiriman halaman. */
        const val FILE = "paper.json"
        /** Kertas-kertas sebelumnya yang masih dicatat: penggantiannya bisa diurungkan. */
        private const val KEPT = 6

        /** Catat kertas halaman, baru dibuat atau baru diganti. */
        fun note(dir: File, used: Used) = write(dir, used, noted(dir).filter { it != used }.take(KEPT), original(dir))

        /** Seperti [note], untuk halaman [id] yang kertasnya tadinya PDF atau gambar. Dipanggil sebelum isinya diganti. */
        fun noteReplaced(store: ArtworkStore, id: String, used: Used) {
            val dir = store.dir(id)
            val was = original(dir) ?: layer(store.meta(id))?.let { Original(it.id, PdfSource.print(dir, it.id)) }
            write(dir, used, noted(dir).filter { it != used }.take(KEPT), was)
        }

        /** Sidik layer kertas sebelum gambarnya diganti pola: kalau penggantiannya diurungkan, sidiknya cocok lagi. */
        private class Original(val layer: String, val crc: Long)

        private fun original(dir: File): Original? = runCatching {
            JSONObject(File(dir, FILE).readText()).optJSONObject("was")?.let { Original(it.getString("layer"), it.getLong("crc")) }
        }.getOrNull()

        /** Gambar atau isi PDF halaman di [dir] sudah diganti kertas biasa, jadi teks dokumennya tidak ada lagi di sana. */
        internal fun replaced(dir: File): Boolean = File(dir, FILE).exists() && original(dir)?.let { PdfSource.print(dir, it.layer) != it.crc } == true

        /** Kertas halaman di [dir] sejak awal digambar dari pola, jadi tidak mungkin berupa foto atau hasil pindai. */
        internal fun neverPicture(dir: File): Boolean = noted(dir).isNotEmpty() && original(dir) == null && !File(dir, PdfSource.MARK).exists()

        /** Catatan halaman [from] untuk salinannya yang diputar [degrees] di [to]. */
        internal fun turned(from: File, to: File, degrees: Int) {
            val all = noted(from).map { it.copy(turn = Math.floorMod(it.turn + degrees, 360)) }
            if (all.isNotEmpty()) write(to, all.first(), all.drop(1), null)
        }

        private fun write(dir: File, used: Used, before: List<Used>, was: Original?) {
            File(dir, FILE).writeText(used.toJson().apply {
                if (before.isNotEmpty()) put("before", JSONArray(before.map { it.toJson() }))
                if (was != null) put("was", JSONObject().put("layer", was.layer).put("crc", was.crc))
            }.toString())
        }

        /** Yang tercatat, terbaru dulu. */
        internal fun noted(dir: File): List<Used> = runCatching {
            val o = JSONObject(File(dir, FILE).readText())
            (listOf(o) + o.optJSONArray("before").let { a -> List(a?.length() ?: 0) { a!!.getJSONObject(it) } }).map(Used::fromJson)
        }.getOrDefault(emptyList())

        private fun layer(meta: DocMeta) = meta.layers.firstOrNull { it.name == NotebookStore.PAPER_LAYER && it.type == LayerType.RASTER }

        /**
         * Kertas halaman [id], atau null kalau kertasnya tidak ada, sudah berubah, atau hanya ada sebagai gambar. [paper] =
         * kertas bukunya, untuk halaman yang kertasnya belum tercatat. Membaca berkas: jangan dari thread utama.
         */
        fun of(store: ArtworkStore, id: String, paper: PaperSpec): PagePaper? {
            val meta = store.meta(id)
            val layer = layer(meta) ?: return null
            val paper = paper.forPage(OpenBoard.has(meta))
            PdfSource.of(store.dir(id))?.let { s ->
                if (PdfSource.print(store.dir(id), layer.id) == s.paper) return PdfSource.file(store, s.key)?.takeIf { it.exists() && s.fits(meta) }?.let { PdfPaper(it, s) }
                // Isinya sudah dilukisi, atau diganti kertas lain yang tercatat.
                if (noted(store.dir(id)).isEmpty()) return null
            }
            return made(store, id, meta, layer, paper)?.takeIf { it.used.template.isEmpty() && (!it.used.paper.plain || it.used.paper.size.open) }?.let { DrawnPaper(it.used, it.w, it.h) }
        }

        /** Dugaan cepat pola papan [id] sebelum [of] memastikannya. */
        fun guess(store: ArtworkStore, id: String, book: PaperSpec): SheetLook? = (noted(store.dir(id)).firstOrNull()?.takeIf { it.template.isEmpty() && it.turn == 0 }?.paper ?: book.forPage(true)).look

        /** Kertas halaman [id] sekarang. [book] = kertas bukunya. Membaca berkas: jangan dari thread utama. */
        fun sheet(store: ArtworkStore, id: String, book: PaperSpec): Sheet {
            val meta = store.meta(id)
            val color = PaperColor.custom(meta.background)
            val book = book.forPage(OpenBoard.has(meta))
            val layer = layer(meta)
            if (PdfSource.of(store.dir(id))?.let { s -> layer != null && PdfSource.print(store.dir(id), layer.id) == s.paper || noted(store.dir(id)).isEmpty() } == true) return Sheet.Pdf
            if (layer == null) return Sheet.Drawn(Used(book.copy(pattern = PaperPattern.BLANK, gap = 0f, texture = PaperTexture.SMOOTH, color = color)), true)
            val made = made(store, id, meta, layer, book, templates = true) ?: return Sheet.Picture
            return Sheet.Drawn(made.used.copy(paper = made.used.paper.copy(color = color)), made.w == meta.width && made.h == meta.height)
        }

        /** Kertas seukuran halaman [id] untuk menggantikan gambar atau isi PDF-nya. [book] = kertas bukunya. */
        fun blank(store: ArtworkStore, id: String, book: PaperSpec): PaperSpec {
            val meta = store.meta(id)
            return book.forPage(OpenBoard.has(meta)).copy(color = PaperColor.custom(meta.background)).covering(meta.width, meta.height)
        }

        /**
         * Kertas yang menghasilkan isi layer kertasnya; null = isinya gambar, atau sudah dilukisi. [templates] = periksa juga
         * semua template buatan pengguna.
         */
        private fun made(store: ArtworkStore, id: String, meta: DocMeta, layer: LayerMeta, book: PaperSpec, templates: Boolean = false): Made? {
            val dir = store.dir(id)
            val noted = noted(dir)
            // Halaman lama belum mencatat kertasnya: biasanya sama dengan bukunya, atau salah satu pola dasar.
            val guesses = if (noted.isNotEmpty() && !templates) emptyList()
                else (listOf(book) + PaperPattern.entries.filter { it.gapMm > 0f && it != book.pattern }.map { book.copy(pattern = it, gap = 0f) }).map { Used(it) }
            val own = PageTemplates(store)
            val kept = KeptPaper(store, id, meta, layer)
            fun fit(u: Used): Made? {
                if (u.template.isEmpty()) {
                    if (kept.madeBy(DrawnPaper(u, meta.width, meta.height))) return Made(u, meta.width, meta.height)
                    // Sampai versi 0.10, papan yang diperluas tetap polos di bagian barunya.
                    val w = u.paper.widthPx; val h = u.paper.heightPx
                    return if (w <= meta.width && h <= meta.height && kept.madeBy(DrawnPaper(u, w, h))) Made(u, w, h) else null
                }
                val image = (if (own.get(u.template) != null) u.image(store, meta.width, meta.height) else null) ?: return null
                return try { if (kept.madeBy(PicturePaper(image))) Made(u, meta.width, meta.height) else null } finally { image.recycle() }
            }
            val made = (noted + guesses).distinct().firstNotNullOfOrNull(::fit)
                ?: (if (templates) own.list() else emptyList()).map { Used(it.paper, template = it.id) }.firstNotNullOfOrNull(::fit) ?: return null
            if (noted.firstOrNull() != made.used) runCatching { store.writing(id) { note(dir, made.used) } }
            return made
        }
    }

    /** Kertas yang dikenali, digambar seluas [w]×[h] piksel dari sudut kiri atas halamannya. */
    private class Made(val used: Used, val w: Int, val h: Int)

    /** Kertas sebuah halaman: polanya untuk [month] (kalender), atau [template] buatan pengguna. [turn] = halamannya sudah diputar sekian derajat. */
    data class Used(val paper: PaperSpec, val month: YearMonth = YearMonth.now(), val template: String = "", val turn: Int = 0) {
        fun toJson(): JSONObject = JSONObject().put("paper", paper.toJson()).put("month", month.toString())
            .apply { if (template.isNotEmpty()) put("template", template); if (turn != 0) put("turn", turn) }

        /** Gambarnya seukuran [w]×[h] piksel. Null = polos. */
        fun image(store: ArtworkStore, w: Int, h: Int): Bitmap? {
            val lying = turn % 180 != 0
            val a = if (lying) h else w; val b = if (lying) w else h
            val upright = if (template.isEmpty()) paper.renderPattern(month, a, b) else PageTemplates(store).render(template, paper, a, b) ?: throw IOException(tr("Template ini sudah dihapus"))
            return if (turn == 0 || upright == null) upright else QuarterTurn.bitmap(upright, turn).also { if (it !== upright) upright.recycle() }
        }

        companion object {
            fun fromJson(o: JSONObject) = Used(PaperSpec.fromJson(o.getJSONObject("paper")), YearMonth.parse(o.getString("month")), o.optString("template"), o.optInt("turn"))
        }
    }

    sealed interface Sheet {
        /** [whole] = polanya memenuhi seluruh halaman. */
        class Drawn(val used: Used, val whole: Boolean) : Sheet
        /** Halaman aslinya dari PDF. */
        data object Pdf : Sheet
        /** Berupa gambar: hasil pindai, PDF dari perangkat lain, atau kertas yang sudah dilukisi. */
        data object Picture : Sheet
    }
}

/** Isi layer kertas yang tersimpan, dibandingkan sebaris tile demi sebaris dengan gambar ulangnya. */
private class KeptPaper(private val store: ArtworkStore, private val id: String, private val meta: DocMeta, private val layer: LayerMeta) {
    /** Dugaan yang salah hampir selalu ketahuan di baris pertama, jadi hanya itu yang disimpan untuk dugaan berikutnya. */
    private val first by lazy { kept(0) }

    fun madeBy(paper: PagePaper): Boolean = (0..(meta.height - 1) / TILE).all { row ->
        alike(if (row == 0) first else kept(row), band(row) { paper.draw(it, 0f, (row * TILE).toFloat(), 1f) })
    }

    private fun kept(row: Int) = band(row) { store.paintLayer(Canvas(it).apply { translate(0f, -(row * TILE).toFloat()) }, id, meta, layer, Paint(), row..row) }

    private fun band(row: Int, paint: (Bitmap) -> Unit): IntArray {
        val b = Bitmap.createBitmap(meta.width, min(TILE, meta.height - row * TILE), Bitmap.Config.ARGB_8888)
        try {
            paint(b)
            return IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        } finally {
            b.recycle()
        }
    }
}

private class PdfPaper(file: File, private val source: PdfSource) : PagePaper {
    private val pdf = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).let { fd -> try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e } }

    override val from = 1.02f

    override fun draw(out: Bitmap, l: Float, t: Float, scale: Float) {
        out.eraseColor(Color.WHITE)
        pdf.openPage(source.index).use { p ->
            val m = Matrix()
            m.setScale(source.width.toFloat() / p.width, source.height.toFloat() / p.height)
            source.turned.after(m)
            m.postTranslate(-l, -t)
            m.postScale(scale, scale)
            p.render(out, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
    }

    override fun close() = pdf.close()
}

/** Template buatan pengguna, hanya untuk dibandingkan dengan yang tersimpan. */
private class PicturePaper(private val image: Bitmap) : PagePaper {
    override val from = Float.MAX_VALUE

    override fun draw(out: Bitmap, l: Float, t: Float, scale: Float) {
        out.eraseColor(Color.TRANSPARENT)
        Canvas(out).drawBitmap(image, -l, -t, null)
    }
}

/** Pola kertas seluas [w]×[h] piksel halaman. */
private class DrawnPaper(private val used: PagePaper.Used, private val w: Int, private val h: Int) : PagePaper {
    private val spec = used.paper
    /** Halamannya sebelum diputar. */
    private val turn = if (used.turn % 180 == 0) QuarterTurn(used.turn, w, h) else QuarterTurn(used.turn, h, w)
    override val from = PaintRenderer.SHARP_MIN_SCALE
    override val look get() = if (used.turn == 0) spec.look else null

    override fun draw(out: Bitmap, l: Float, t: Float, scale: Float) {
        out.eraseColor(Color.TRANSPARENT)
        val c = Canvas(out)
        c.scale(scale, scale)
        c.translate(-l, -t)
        c.clipRect(0f, 0f, w.toFloat(), h.toFloat())
        turn.on(c)
        PaperTextures.draw(c, spec)
        PaperTemplates.draw(c, spec, turn.w.toFloat(), turn.h.toFloat(), used.month, px = if (spec.size.open) 1f / scale else 1f)
    }

    override fun paint(c: Canvas, px: Float, area: Rect?): Boolean {
        if (spec.texture != PaperTexture.SMOOTH) return false
        c.save()
        turn.on(c)
        PaperTemplates.draw(c, spec, turn.w.toFloat(), turn.h.toFloat(), used.month, px = px, area = area.takeIf { used.turn == 0 })
        c.restore()
        return true
    }
}

/** Dua gambar yang praktis sama: tepi garis boleh sedikit berbeda, coretan sekecil apa pun tidak. */
internal fun alike(a: IntArray, b: IntArray): Boolean {
    if (a.size != b.size) return false
    var off = 0
    for (i in a.indices) if (a[i] != b[i] && apart(a[i], b[i]) && ++off > 24) return false
    return true
}

private fun apart(a: Int, b: Int): Boolean {
    val x = a ushr 24; val y = b ushr 24
    if (abs(x - y) > TOLERANCE) return true
    // Warna piksel yang nyaris bening tidak berarti apa-apa.
    return min(x, y) > 64 && (0..16 step 8).any { abs((a shr it and 255) - (b shr it and 255)) > TOLERANCE }
}

private const val TOLERANCE = 48
