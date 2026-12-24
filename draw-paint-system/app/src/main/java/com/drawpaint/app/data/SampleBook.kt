package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Buku contoh untuk pengguna baru: tiga halaman yang langsung bisa dicoba (menulis, stabilo, selotip, kartu hafalan,
 * tautan, daftar isi). Ukuran dalam mm di kertas A4 potret.
 */
object SampleBook {
    class Question(val ask: String, val answer: String)

    val QUESTIONS get() = listOf(
        Question(tr("Turunan dari x²"), "2x"),
        Question(tr("Luas lingkaran berjari-jari r"), "π r²"),
        Question(tr("Satuan gaya dalam SI"), "newton (N)"),
        Question(tr("Rumus kimia garam dapur"), "NaCl"),
    )

    private const val MARGIN = 18f
    private const val ROW_TOP = 92f
    private const val ROW_H = 32f
    private const val ANSWER_X = 122f

    /** Area pertanyaan ke-[i] dan jawabannya di halaman 3 (mm: l, t, r, b). */
    fun askBox(i: Int) = floatArrayOf(MARGIN, ROW_TOP + i * ROW_H, ANSWER_X - 4f, ROW_TOP + i * ROW_H + 18f)
    fun answerBox(i: Int) = floatArrayOf(ANSWER_X, ROW_TOP + i * ROW_H, 210f - MARGIN, ROW_TOP + i * ROW_H + 18f)
    /** Kotak tautan di halaman 1 yang membuka halaman 3. */
    val LINK_BOX = floatArrayOf(MARGIN, 236f, 210f - MARGIN, 252f)

    /** Buat bukunya (memblokir): halaman, daftar isi, tautan, selotip, dan kartu hafalan. */
    fun create(store: ArtworkStore, notebooks: NotebookStore, name: String): Notebook {
        val paper = PaperSpec(pattern = PaperPattern.DOT)
        val mm = paper.pxPerMm
        fun px(b: FloatArray) = FloatArray(4) { b[it] * mm }
        var nb = notebooks.createEmpty(name, paper)
        try {
            val pages = listOf(::welcome, ::tools, ::memory).mapIndexed { i, draw ->
                val bmp = Bitmap.createBitmap(paper.widthPx, paper.heightPx, Bitmap.Config.ARGB_8888)
                try {
                    val c = Canvas(bmp)
                    c.drawColor(Color.WHITE)
                    c.scale(mm, mm)
                    draw(c)
                    PdfImport.pageFromBitmap(store, nb, bmp, i + 1)
                } finally { bmp.recycle() }
            }
            nb = nb.copy(pages = pages)
            nb = Outline.set(nb, pages[0], tr("Selamat datang"))
            nb = Outline.set(nb, pages[1], tr("Coba alatnya"))
            nb = Outline.set(nb, pages[2], tr("Latihan mengingat"))
            nb = PageLinks.add(nb, pages[0], px(LINK_BOX), pages[2])
            notebooks.save(nb)
            Tapes.save(notebooks.tapesFile(nb.id), QUESTIONS.indices.map { Tapes.create(pages[2], px(answerBox(it)), Tapes.COLORS[it % Tapes.COLORS.size]) })
            Flashcards.save(notebooks.cardsFile(nb.id), QUESTIONS.indices.map { i ->
                val a = px(askBox(i)); val b = px(answerBox(i))
                Flashcards.create(CardSide(pages[2], a[0], a[1], a[2], a[3]), CardSide(pages[2], b[0], b[1], b[2], b[3]))
            })
            return nb
        } catch (e: Throwable) {
            notebooks.discard(nb); throw e
        }
    }

    // ---------------------------------------------------------------- gambar halaman (kanvas berskala mm)

    private const val INK = 0xFF1F1E25.toInt()
    private const val MUTED = 0xFF5D5D66.toInt()
    private const val BRAND = 0xFF4F46E5.toInt()
    private const val SOFT = 0xFFEEF0FF.toInt()

    private fun text(size: Float, color: Int = INK, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size; this.color = color; isLinearText = true
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun box(c: Canvas, b: FloatArray, fill: Int?, stroke: Int) {
        val r = RectF(b[0], b[1], b[2], b[3])
        if (fill != null) c.drawRoundRect(r, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.drawRoundRect(r, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; style = Paint.Style.STROKE; strokeWidth = 0.4f })
    }

    /** Tulis [s] terbungkus selebar [w]; mengembalikan y baris berikutnya. */
    private fun para(c: Canvas, s: String, x: Float, y: Float, w: Float, p: Paint): Float {
        var line = ""; var at = y
        for (word in s.split(' ')) {
            val next = if (line.isEmpty()) word else "$line $word"
            if (line.isNotEmpty() && p.measureText(next) > w) { c.drawText(line, x, at, p); at += p.textSize * 1.45f; line = word } else line = next
        }
        if (line.isNotEmpty()) { c.drawText(line, x, at, p); at += p.textSize * 1.45f }
        return at
    }

    private fun title(c: Canvas, s: String, sub: String) {
        c.drawText(s, MARGIN, 34f, text(11f, BRAND, bold = true))
        para(c, sub, MARGIN, 46f, 210f - 2 * MARGIN, text(5f, MUTED))
    }

    private fun welcome(c: Canvas) {
        title(c, tr("Selamat datang!"), tr("Ini buku contoh. Coret sesukamu, lalu hapus kapan saja dari rak buku (tahan bukunya)."))
        val items = listOf(
            tr("Tulis dengan pen atau jari") to tr("Pakai dua jari untuk menggeser dan zoom."),
            tr("Rekam kuliah") to tr("Tekan Rekam. Saat ada yang penting, tekan ★ supaya mudah dicari lagi."),
            tr("Cari tulisanmu") to tr("Tulisan tangan dan teks PDF bisa dicari dari rak buku."),
            tr("Belajar bareng") to tr("Bagikan buku lewat tautan; teman bisa menulis bersama atau membuka di browser."),
        )
        var y = 78f
        for ((head, body) in items) {
            c.drawCircle(MARGIN + 2.5f, y - 2f, 2.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BRAND })
            c.drawText(head, MARGIN + 10f, y, text(6.5f, bold = true))
            para(c, body, MARGIN + 10f, y + 9f, 210f - 2 * MARGIN - 10f, text(5f, MUTED))
            y += 36f
        }
        box(c, LINK_BOX, SOFT, BRAND)
        c.drawText(tr("Ketuk di sini dengan jari untuk ke hal. 3 →"), LINK_BOX[0] + 6f, LINK_BOX[1] + 10f, text(5.6f, BRAND, bold = true))
    }

    private fun tools(c: Canvas) {
        title(c, tr("Coba alatnya"), tr("Setiap kotak adalah latihan singkat."))
        val tasks = listOf(
            tr("1. Tulis namamu dengan Pulpen, lalu coba Pensil dan Brush pen."),
            tr("2. Beri Stabilo pada kalimat ini supaya menonjol."),
            tr("3. Gambar lingkaran, tahan pen di akhir goresan: bentuknya dirapikan otomatis."),
            tr("4. Pilih tulisanmu dengan Seleksi, lalu geser atau ubah ukurannya."),
        )
        tasks.forEachIndexed { i, s ->
            val t = 62f + i * 55f
            box(c, floatArrayOf(MARGIN, t, 210f - MARGIN, t + 50f), null, 0xFFB9B9C2.toInt())
            para(c, s, MARGIN + 5f, t + 9f, 210f - 2 * MARGIN - 10f, text(5.2f))
        }
    }

    private fun memory(c: Canvas) {
        title(c, tr("Latihan mengingat"), tr("Jawaban ditutup selotip: ketuk dengan jari untuk membukanya. Pertanyaan yang sama juga sudah jadi kartu hafalan: tekan Kartu → Latihan."))
        QUESTIONS.forEachIndexed { i, q ->
            val a = askBox(i); val b = answerBox(i)
            c.drawText(q.ask, a[0] + 2f, a[1] + 11f, text(5.8f))
            box(c, b, SOFT, 0xFFC7CBF5.toInt())
            c.drawText(q.answer, b[0] + 5f, b[1] + 11.5f, text(6.5f, bold = true))
        }
    }
}
