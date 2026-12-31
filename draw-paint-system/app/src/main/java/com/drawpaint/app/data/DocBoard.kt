package com.drawpaint.app.data

import android.content.Context
import android.net.Uri
import com.drawpaint.app.engine.BoardFrame
import com.drawpaint.app.engine.ObjectLayer
import com.drawpaint.app.engine.ObjectMath
import com.drawpaint.app.engine.PageObject
import com.drawpaint.app.engine.VectorStroke

/**
 * Dokumen (PDF, atau PowerPoint dan Word yang sudah diubah ke PDF) sebagai gambar di papan tulis: tiap halamannya menjadi satu
 * gambar yang bisa digeser dan diperbesar, berjajar dengan urutan baca.
 */
object DocBoard {
    /** Halaman dokumen per papan; dokumen yang lebih tebal menjadi beberapa papan. */
    const val PER_BOARD = BookBoard.PER_BOARD

    /** Satu halaman dokumen: id gambarnya, dan ukuran kertasnya (mm). */
    class Sheet(val picture: String, val w: Float, val h: Float)

    /** Gambar dan letaknya (kiri, atas; piksel papan). */
    class Placed(val x: Float, val y: Float, val thing: PageObject)

    /** [firstPage] = papan baru yang pertama, [onto] = gambar untuk papan yang sedang terbuka, [total] = halaman dokumennya. */
    class Inserted(val book: Notebook, val firstPage: String?, val onto: List<Placed>, val total: Int)

    /** Sisi terpanjang lembar di papan (mm), seukuran A3. */
    private const val LONGEST = 420f

    /**
     * Deretkan [sheets] di tengah papan yang satu milimeternya [mm] piksel. Halaman PDF buatan aplikasi desain sering berukuran
     * beberapa meter; dikecilkan bersama supaya papannya dilihat pada zoom yang wajar.
     */
    fun placed(sheets: List<Sheet>, mm: Float): List<Placed> {
        val k = minOf(1f, LONGEST / sheets.maxOf { maxOf(it.w, it.h) })
        val (cells, _) = BookBoard.cells(sheets.map { floatArrayOf(it.w * k, it.h * k) }, BoardFrame.SIDE / mm)
        return sheets.mapIndexed { i, s -> cells[i].let { c -> Placed(c.x * mm, c.y * mm, PageObject(c.w * mm, c.h * mm, image = s.picture)) } }
    }

    /** Buku baru berisi papan tulis dari dokumen [uri], dan jumlah halaman dokumennya. */
    suspend fun make(context: Context, store: ArtworkStore, notebooks: NotebookStore, uri: Uri, name: String, onProgress: (Int, Int) -> Unit): Pair<Notebook, Int> {
        val board = notebooks.createEmpty(name, PaperSpec.board())
        val made = ArrayList<String>()
        try {
            val total = PdfImport.sheets(context, store, uri, PER_BOARD, onProgress) { made.add(page(store, notebooks, board, it, made.size + 1)) }
            return board.copy(pages = made, cover = Covers.auto(name).code(), shelfUpdatedAt = System.currentTimeMillis()).also(notebooks::save) to total
        } catch (e: Throwable) {
            notebooks.discard(board.copy(pages = made)); throw e
        }
    }

    /**
     * Papan tulis dari dokumen [uri] setelah halaman [afterIndex] buku [nb]. [onto] = [PER_BOARD] halaman pertamanya untuk papan
     * yang sedang terbuka; hanya sisanya yang menjadi papan baru.
     */
    suspend fun insert(
        context: Context, store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, afterIndex: Int, uri: Uri, onto: Boolean, onProgress: (Int, Int) -> Unit,
    ): Inserted {
        val made = ArrayList<String>()
        var here = emptyList<Placed>()
        var parts = 0
        try {
            val total = PdfImport.sheets(context, store, uri, PER_BOARD, onProgress) { part ->
                if (onto && parts++ == 0) here = placed(part, nb.paper.forPage(true).pxPerMm) else made.add(page(store, notebooks, nb, part, nb.pages.size + made.size + 1))
            }
            if (made.isEmpty()) return Inserted(nb, null, here, total)
            val pages = nb.pages.toMutableList().apply { addAll((afterIndex + 1).coerceIn(0, size), made) }
            return Inserted(notebooks.commit(nb, nb.copy(pages = pages)), made.first(), here, total)
        } catch (e: Throwable) {
            made.forEach { runCatching { store.delete(it) }.onFailure { /* sisa berkas dibersihkan nanti */ } }
            throw e
        }
    }

    private fun page(store: ArtworkStore, notebooks: NotebookStore, nb: Notebook, sheets: List<Sheet>, number: Int): String {
        val paper = nb.paper.forPage(true)
        val id = notebooks.newPage(nb, paper, number)
        try {
            store.fill(id, mapOf(ObjectLayer.BACK.label to placed(sheets, paper.pxPerMm).map { p ->
                VectorStroke(ObjectCodec.holder, ObjectMath.points(ObjectMath.upright(p.x, p.y, p.thing.width, p.thing.height)), BoardFill.seed(), obj = p.thing)
            }))
            Flatten.thumb(store, id)
        } catch (e: Throwable) {
            store.delete(id); throw e
        }
        return id
    }
}
