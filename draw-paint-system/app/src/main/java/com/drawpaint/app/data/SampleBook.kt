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
                    val sheet = Sheet(c)
                    draw(sheet)
                    PdfImport.pageFromBitmap(store, nb, bmp, i + 1).also { id ->
                        // Teks tercetaknya bisa dicari seperti teks PDF.
                        PdfText.save(store.dir(id), sheet.lines.map { l -> TextLine(l.candidates, px(l.bounds)) })
                    }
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

    private const val INK = 0xFF191A1E.toInt()
    private const val MUTED = 0xFF5B606B.toInt()
    private const val BRAND = 0xFF5856D6.toInt()
    private const val SOFT = 0xFFECECFF.toInt()

    /** Halaman yang sedang digambar beserta baris teksnya (mm). */
    private class Sheet(val c: Canvas) {
        val lines = ArrayList<TextLine>()

        fun line(s: String, x: Float, y: Float, p: Paint) {
            c.drawText(s, x, y, p)
            lines.add(TextLine(listOf(s), floatArrayOf(x, y - p.textSize, x + p.measureText(s), y + p.textSize * 0.3f)))
        }

        /** Tulis [s] terbungkus selebar [w]; mengembalikan y baris berikutnya. */
        fun para(s: String, x: Float, y: Float, w: Float, p: Paint): Float {
            var line = ""; var at = y
            for (word in s.split(' ')) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && p.measureText(next) > w) { line(line, x, at, p); at += p.textSize * 1.45f; line = word } else line = next
            }
            if (line.isNotEmpty()) { line(line, x, at, p); at += p.textSize * 1.45f }
            return at
        }
    }

    private fun text(size: Float, color: Int = INK, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size; this.color = color; isLinearText = true
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun box(c: Canvas, b: FloatArray, fill: Int?, stroke: Int) {
        val r = RectF(b[0], b[1], b[2], b[3])
        if (fill != null) c.drawRoundRect(r, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        c.drawRoundRect(r, 3f, 3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke; style = Paint.Style.STROKE; strokeWidth = 0.4f })
    }

    private fun title(o: Sheet, s: String, sub: String) {
        o.line(s, MARGIN, 34f, text(11f, BRAND, bold = true))
        o.para(sub, MARGIN, 46f, 210f - 2 * MARGIN, text(5f, MUTED))
    }

    private fun welcome(o: Sheet) {
        title(o, tr("Selamat datang!"), tr("Ini buku contoh. Coret sesukamu, lalu hapus kapan saja lewat menu bukunya di rak."))
        val items = listOf(
            tr("Tulis dengan pena atau jari") to tr("Pakai dua jari untuk menggeser dan memperbesar halaman."),
            tr("Rekam sambil menulis") to tr("Tekan ikon mikrofon. Saat ada yang penting, tekan bintang supaya mudah dicari lagi."),
            tr("Cari tulisanmu") to tr("Tulisan tangan dan teks PDF bisa dicari dari Beranda."),
            tr("Tulis bersama") to tr("Bagikan buku lewat link. Teman bisa ikut menulis atau melihatnya di browser."),
        )
        var y = 78f
        for ((head, body) in items) {
            o.c.drawCircle(MARGIN + 2.5f, y - 2f, 2.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BRAND })
            o.line(head, MARGIN + 10f, y, text(6.5f, bold = true))
            o.para(body, MARGIN + 10f, y + 9f, 210f - 2 * MARGIN - 10f, text(5f, MUTED))
            y += 36f
        }
        box(o.c, LINK_BOX, SOFT, BRAND)
        o.line(tr("Ketuk di sini dengan jari untuk ke hal. 3 →"), LINK_BOX[0] + 6f, LINK_BOX[1] + 10f, text(5.6f, BRAND, bold = true))
    }

    private fun tools(o: Sheet) {
        title(o, tr("Coba alatnya"), tr("Setiap kotak adalah latihan singkat."))
        val tasks = listOf(
            tr("1. Tulis namamu dengan Pena, lalu coba Pensil dan jenis pena lainnya."),
            tr("2. Beri Stabilo pada kalimat ini supaya menonjol."),
            tr("3. Gambar lingkaran, tahan pena di akhir goresan: bentuknya dirapikan otomatis."),
            tr("4. Lingkari tulisanmu dengan alat Pilih, lalu geser atau ubah ukurannya."),
        )
        tasks.forEachIndexed { i, s ->
            val t = 62f + i * 55f
            box(o.c, floatArrayOf(MARGIN, t, 210f - MARGIN, t + 50f), null, 0xFFB9B9C2.toInt())
            o.para(s, MARGIN + 5f, t + 9f, 210f - 2 * MARGIN - 10f, text(5.2f))
        }
    }

    private fun memory(o: Sheet) {
        title(o, tr("Latihan mengingat"), tr("Jawaban ditutup selotip: ketuk dengan jari untuk membukanya. Pertanyaan yang sama sudah jadi kartu hafalan: buka Lainnya, lalu Kartu hafalan."))
        QUESTIONS.forEachIndexed { i, q ->
            val a = askBox(i); val b = answerBox(i)
            o.line(q.ask, a[0] + 2f, a[1] + 11f, text(5.8f))
            box(o.c, b, SOFT, 0xFFC7CBF5.toInt())
            // Jawabannya sengaja tidak ikut dicari: tempatnya tertutup selotip.
            o.c.drawText(q.answer, b[0] + 5f, b[1] + 11.5f, text(6.5f, bold = true))
        }
    }
}
