package com.drawpaint.app.engine

import kotlin.math.max
import kotlin.math.min

/** Cara halaman buku disusun di layar. */
enum class PageFlow {
    /** Halaman bersambung dari atas ke bawah. */
    DOWN,
    /** Satu halaman per layar, digeser ke samping. */
    SIDE,
    /** Dua halaman berdampingan seperti buku terbuka. */
    SPREAD,
    /** Hanya halaman yang dibuka; pindah lewat tombol. */
    SINGLE;

    val vertical get() = this == DOWN
}

/** Halaman di susunan: ukurannya dalam px dokumen, [paper] = warna kertasnya selama gambarnya belum siap. */
data class StripPage(val id: String, val w: Float, val h: Float, val paper: Int = -1)

/**
 * Letak semua halaman buku terhadap halaman yang sedang dibuka. Semua koordinat dalam px dokumen dengan titik nol di pojok
 * kiri atas halaman terbuka ([open] di tiap fungsi), jadi bisa langsung dipakai bersama transform kanvas.
 */
class PageStrip(val pages: List<StripPage>, val flow: PageFlow, private val gap: Float) {
    private val left = FloatArray(pages.size)
    private val top = FloatArray(pages.size)

    init {
        var at = 0f
        pages.forEachIndexed { i, p ->
            if (flow.vertical) { left[i] = -p.w / 2f; top[i] = at; at += p.h + gap }
            else {
                left[i] = at; top[i] = -p.h / 2f
                // Dua halaman sepasang hampir menempel, seperti lipatan buku.
                at += p.w + if (flow != PageFlow.SPREAD) gap else if (i % 2 == 0) gap * FOLD else gap * 2f
            }
        }
    }

    /** Susunan yang sama dengan halaman [i] berukuran [w]×[h]. */
    fun resized(i: Int, w: Float, h: Float): PageStrip {
        val p = pages.getOrNull(i) ?: return this
        return if (p.w == w && p.h == h) this else PageStrip(pages.toMutableList().also { it[i] = StripPage(p.id, w, h, p.paper) }, flow, gap)
    }

    val size get() = pages.size
    fun indexOf(id: String?) = pages.indexOfFirst { it.id == id }

    /** Kotak halaman [i]: kiri, atas, kanan, bawah. */
    fun box(i: Int, open: Int): FloatArray {
        val l = left[i] - left[open]; val t = top[i] - top[open]
        return floatArrayOf(l, t, l + pages[i].w, t + pages[i].h)
    }

    /** Halaman yang tampil bersama halaman [i]. */
    fun unit(i: Int): IntRange = if (flow != PageFlow.SPREAD) i..i else (i / 2 * 2).let { it..min(it + 1, pages.lastIndex) }

    fun unitBox(i: Int, open: Int) = union(unit(i), open)

    fun bounds(open: Int) = union(pages.indices, open)

    private fun union(r: IntRange, open: Int): FloatArray {
        val out = box(r.first, open)
        for (i in r) box(i, open).let { b -> out[0] = min(out[0], b[0]); out[1] = min(out[1], b[1]); out[2] = max(out[2], b[2]); out[3] = max(out[3], b[3]) }
        return out
    }

    /** Halaman di titik ini, atau -1 di sela-selanya. */
    fun at(x: Float, y: Float, open: Int): Int = pages.indices.firstOrNull { i -> box(i, open).let { x >= it[0] && x < it[2] && y >= it[1] && y < it[3] } } ?: -1

    /** Halaman yang menyentuh area [v] (kiri, atas, kanan, bawah), atau null. */
    fun visible(v: FloatArray, open: Int): IntRange? {
        var first = -1; var last = -1
        for (i in pages.indices) if (overlap(box(i, open), v) > 0f) { if (first < 0) first = i; last = i } else if (first >= 0) break
        return if (first < 0) null else first..last
    }

    /**
     * Halaman utama di area [v]. Menurun: yang paling banyak terlihat, dan halaman yang sedang dibuka dipertahankan sampai yang
     * lain jelas lebih banyak, supaya tidak bolak-balik berganti. Ke samping: yang paling tengah; di susunan dua halaman yang
     * sedang dibuka dipertahankan selama pasangannya yang di tengah.
     */
    fun center(v: FloatArray, open: Int): Int {
        if (!flow.vertical) {
            val mid = nearest(v, open)
            return if (open in unit(mid)) open else unit(mid).first
        }
        val seen = visible(v, open) ?: return nearest(v, open)
        val best = seen.maxBy { overlap(box(it, open), v) }
        if (best == open) return best
        if (open !in seen) return best
        val own = overlap(box(open, open), v)
        return if (own * STAY >= overlap(box(best, open), v)) open else best
    }

    private fun nearest(v: FloatArray, open: Int): Int {
        val cx = (v[0] + v[2]) / 2f; val cy = (v[1] + v[3]) / 2f
        return pages.indices.minByOrNull { i -> box(i, open).let { b -> val dx = cx - cx.coerceIn(b[0], b[2]); val dy = cy - cy.coerceIn(b[1], b[3]); dx * dx + dy * dy } } ?: open
    }

    private fun overlap(b: FloatArray, v: FloatArray) = max(0f, min(b[2], v[2]) - max(b[0], v[0])) * max(0f, min(b[3], v[3]) - max(b[1], v[1]))

    companion object {
        private const val FOLD = 0.08f
        private const val STAY = 1.2f

        /**
         * Geseran satu sumbu supaya isi [a]..[b] duduk rapi di layar [from]..[to]: di tengah bila muat, kalau tidak tepinya
         * tidak masuk lebih jauh dari [margin].
         */
        fun rest(a: Float, b: Float, from: Float, to: Float, margin: Float): Float = when {
            b - a <= to - from - 2 * margin -> (from + to) / 2f - (a + b) / 2f
            a > from + margin -> from + margin - a
            b < to - margin -> to - margin - b
            else -> 0f
        }
    }
}
