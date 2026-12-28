package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.max

/** Tabel: bentuk [ShapeKind.TABLE] yang tiap selnya ([PageObject.cells]) bisa ditulisi. Tanpa Android supaya bisa dites. */
object Tables {
    /** Baris atau kolom terbanyak. */
    const val MAX = 20
    /** Huruf di seluruh tabel; satu tabel harus muat dalam satu catatan di berkas halamannya. */
    const val MAX_TEXT = 6_000

    /** Pegangan garis di antara dua kolom ([COL] + nomor garisnya) dan di bawah satu baris ([ROW] + nomor garisnya). */
    const val COL = 100
    const val ROW = 200

    fun of(o: PageObject?) = o?.shape?.kind == ShapeKind.TABLE

    /** Batas [n] jalur sepanjang [total], dari 0; [weights] yang tidak cocok berarti semuanya sama lebar. */
    fun edges(weights: List<Float>, n: Int, total: Float): FloatArray {
        val w = weights.takeIf { it.size == n && it.all { v -> v > 0f && v.isFinite() } }
        val sum = w?.sum() ?: n.toFloat()
        val out = FloatArray(n + 1)
        var at = 0f
        for (i in 0 until n) { at += w?.get(i) ?: 1f; out[i + 1] = total * at / sum }
        out[n] = total
        return out
    }

    fun xs(o: PageObject) = o.shape!!.let { edges(it.wide, it.cols, o.width) }
    fun ys(o: PageObject) = o.shape!!.let { edges(it.tall, it.rows, o.height) }
    private fun sizes(e: FloatArray) = List(e.size - 1) { e[it + 1] - e[it] }

    /** Kotak sel ke-[cell] (dihitung per baris): kiri, atas, kanan, bawah. */
    fun rect(o: PageObject, cell: Int): FloatArray {
        val c = o.shape!!.cols; val x = xs(o); val y = ys(o)
        return floatArrayOf(x[cell % c], y[cell / c], x[cell % c + 1], y[cell / c + 1])
    }

    /** Sel di ([x], [y]); di luar tabel = sel terdekat. */
    fun at(o: PageObject, x: Float, y: Float): Int {
        val xs = xs(o); val ys = ys(o)
        fun slot(e: FloatArray, v: Float) = (1 until e.size - 1).count { v >= e[it] }
        return slot(ys, y) * o.shape!!.cols + slot(xs, x)
    }

    fun count(o: PageObject) = o.shape!!.rows * o.shape.cols
    private fun all(o: PageObject): List<TextSpec?> = o.cells.takeIf { it.size == count(o) } ?: List(count(o)) { null }
    private fun PageObject.with(cells: List<TextSpec?>) = copy(cells = if (cells.all { it == null }) emptyList() else cells)

    fun text(o: PageObject, cell: Int): TextSpec? = all(o).getOrNull(cell)

    /** Isi sel ke-[cell] menjadi [text]; lebar barisnya selalu mengikuti kolomnya, jadi tidak disimpan. */
    fun put(o: PageObject, cell: Int, text: TextSpec?): PageObject =
        o.with(all(o).toMutableList().also { it[cell] = text?.copy(wrap = 1f, room = 0f, pad = 0f, fill = 0) })

    /** Semua tulisan di benda [o]: isi sel dari kiri atas, atau teks kotaknya. */
    fun words(o: PageObject): List<TextSpec> = if (of(o)) all(o).filterNotNull() else listOfNotNull(o.text)

    /** Huruf yang masih muat di sel ke-[cell]. */
    fun roomIn(o: PageObject, cell: Int): Int = max(0, MAX_TEXT - all(o).withIndex().sumOf { (i, t) -> if (i == cell) 0 else t?.body?.length ?: 0 })

    /** Tabel yang tiap barisnya cukup tinggi untuk isinya ([need]); baris tidak pernah mengecil. */
    fun fitted(o: PageObject, need: (Int) -> Float): PageObject {
        val s = o.shape!!; val now = sizes(ys(o))
        val next = now.mapIndexed { r, h -> max(h, (0 until s.cols).maxOf { need(r * s.cols + it) }) }
        if (next.indices.all { next[it] - now[it] < 0.05f }) return o
        return o.copy(height = next.sum(), shape = s.copy(tall = next))
    }

    // ---------------------------------------------------------------- baris dan kolom

    /** Baris kosong baru di urutan ke-[at], setinggi baris terpendek. Baris judul tetap paling atas. */
    fun insertRow(o: PageObject, at: Int): PageObject {
        val s = o.shape!!
        if (s.rows >= MAX) return o
        val i = at.coerceIn(if (s.head) 1 else 0, s.rows)
        val h = sizes(ys(o)).toMutableList().also { it.add(i, it.min()) }
        val cells = all(o).chunked(s.cols).toMutableList().also { it.add(i, List(s.cols) { null }) }
        return o.copy(height = h.sum(), shape = s.copy(rows = s.rows + 1, tall = tidy(h))).with(cells.flatten())
    }

    fun removeRow(o: PageObject, row: Int): PageObject {
        val s = o.shape!!
        if (s.rows <= 1) return o
        val h = sizes(ys(o)).toMutableList().also { it.removeAt(row) }
        val cells = all(o).chunked(s.cols).toMutableList().also { it.removeAt(row) }
        val next = o.copy(height = h.sum(), shape = s.copy(rows = s.rows - 1, tall = tidy(h))).with(cells.flatten())
        return if (s.head && row == 0) bold(next, true) else next
    }

    /** Kolom kosong baru di urutan ke-[at]; lebar tabelnya tetap, jadi kolom lain menyempit. */
    fun insertCol(o: PageObject, at: Int): PageObject {
        val s = o.shape!!
        if (s.cols >= MAX) return o
        val i = at.coerceIn(0, s.cols)
        val w = sizes(xs(o)).toMutableList().also { it.add(i, o.width / s.cols) }
        val cells = all(o).chunked(s.cols).map { row -> row.toMutableList().also { it.add(i, null) } }
        return o.copy(shape = s.copy(cols = s.cols + 1, wide = tidy(w))).with(cells.flatten())
    }

    fun removeCol(o: PageObject, col: Int): PageObject {
        val s = o.shape!!
        if (s.cols <= 1) return o
        val w = sizes(xs(o)).toMutableList().also { it.removeAt(col) }
        val cells = all(o).chunked(s.cols).map { row -> row.toMutableList().also { it.removeAt(col) } }
        return o.copy(shape = s.copy(cols = s.cols - 1, wide = tidy(w))).with(cells.flatten())
    }

    /** Yang semuanya sama tidak perlu disimpan. */
    private fun tidy(w: List<Float>) = if (w.all { abs(it - w[0]) < 0.01f }) emptyList() else w

    /** Baris pertama menjadi judul (tebal dan berlatar), atau biasa lagi. */
    fun headed(o: PageObject, on: Boolean): PageObject =
        if (o.shape!!.head == on) o else bold(o.copy(shape = o.shape.copy(head = on)), on)

    private fun bold(o: PageObject, on: Boolean): PageObject {
        val c = o.shape!!.cols
        return o.with(all(o).mapIndexed { i, t -> if (i >= c || t == null) t else t.copy(body = t.body.restyle(0, t.body.length) { it.copy(bold = on) }) })
    }

    /** [o] dengan gaya bentuk [next]: jumlah baris, kolom, atau jenisnya boleh berubah tanpa mengacak isi selnya. */
    fun reshaped(o: PageObject, next: ShapeSpec): PageObject {
        val s = o.shape ?: return o
        if (next.kind != ShapeKind.TABLE) return o.copy(shape = next)
        if (s.kind != ShapeKind.TABLE) return adopted(o.copy(shape = next))
        val plain = o.cells.isEmpty() && s.tall.isEmpty() && s.wide.isEmpty()
        var t = o
        if (plain) t = o.copy(shape = s.copy(rows = next.rows, cols = next.cols)) else {
            while (t.shape!!.rows < next.rows) t = insertRow(t, t.shape!!.rows)
            while (t.shape!!.rows > next.rows) t = removeRow(t, t.shape!!.rows - 1)
            while (t.shape!!.cols < next.cols) t = insertCol(t, t.shape!!.cols)
            while (t.shape!!.cols > next.cols) t = removeCol(t, t.shape!!.cols - 1)
        }
        t = headed(t, next.head)
        return t.copy(shape = next.copy(rows = t.shape!!.rows, cols = t.shape!!.cols, wide = t.shape!!.wide, tall = t.shape!!.tall))
    }

    /** Tulisan di bentuk yang menjadi tabel pindah ke sel pertamanya. */
    fun adopted(o: PageObject): PageObject = if (!of(o) || o.text == null || text(o, 0) != null) o else put(o, 0, o.text).copy(text = null)

    // ---------------------------------------------------------------- menarik garisnya

    /** Garis dalam yang kena di ([x], [y]) dengan jangkauan [rx] dan [ry]; [FrameMath.NONE] = tidak ada. */
    fun divider(o: PageObject, x: Float, y: Float, rx: Float, ry: Float): Int {
        if (x < 0f || y < 0f || x > o.width || y > o.height) return FrameMath.NONE
        fun near(e: FloatArray, v: Float, reach: Float): Int = (1 until e.size - 1).filter {
            // Di tabel yang rapat, sebagian besar selnya tetap untuk memindahkan tabelnya.
            abs(v - e[it]) <= minOf(reach, (e[it] - e[it - 1]) * 0.22f, (e[it + 1] - e[it]) * 0.22f)
        }.minByOrNull { abs(v - e[it]) } ?: 0
        near(xs(o), x, rx).let { if (it > 0) return COL + it }
        near(ys(o), y, ry).let { if (it > 0) return ROW + it }
        return FrameMath.NONE
    }

    /** Garis [grip] ditarik ke ([x], [y]). Garis kolom membagi ulang dua kolomnya; garis baris mengubah tinggi baris di atasnya. */
    fun moved(o: PageObject, grip: Int, x: Float, y: Float, least: Float): PageObject {
        val s = o.shape!!
        if (grip >= ROW) {
            val i = (grip - ROW).coerceIn(1, s.rows); val e = ys(o)
            val h = sizes(e).toMutableList().also { it[i - 1] = max(least, y - e[i - 1]) }
            return o.copy(height = h.sum(), shape = s.copy(tall = tidy(h)))
        }
        val i = (grip - COL).coerceIn(1, s.cols - 1); val e = xs(o)
        val small = minOf(least, (e[i + 1] - e[i - 1]) / 2)
        val at = x.coerceIn(e[i - 1] + small, e[i + 1] - small)
        val w = sizes(e).toMutableList().also { it[i - 1] = at - e[i - 1]; it[i] = e[i + 1] - at }
        return o.copy(shape = s.copy(wide = tidy(w)))
    }
}
