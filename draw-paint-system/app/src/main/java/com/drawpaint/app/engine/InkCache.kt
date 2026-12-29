package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Yang berubah di antara dua daftar goresan, supaya hanya bagian itu yang digambar ulang. */
class InkChanges private constructor(
    /** Hanya bertambah di ujung: goresan baru mulai dari indeks ini. -1 = ada perubahan lain. */
    val from: Int,
    /** Goresan yang hilang, datang, atau berpindah urutan. */
    val touched: List<VectorStroke>,
) {
    companion object {
        /** null = isinya sama. Goresan dikenali dari objeknya, karena goresan yang diubah selalu objek baru. */
        fun between(old: List<VectorStroke>, new: List<VectorStroke>): InkChanges? {
            var head = 0
            val least = min(old.size, new.size)
            while (head < least && old[head] === new[head]) head++
            if (head == old.size) return if (new.size == old.size) null else InkChanges(head, new.subList(head, new.size))
            var tail = 0
            while (tail < least - head && old[old.size - 1 - tail] === new[new.size - 1 - tail]) tail++
            val was = old.subList(head, old.size - tail); val now = new.subList(head, new.size - tail)
            val had = was.toHashSet(); val has = now.toHashSet()
            val stayed = was.filter { it in has }
            // Urutannya berubah: yang menumpuk bisa bertukar, jadi semuanya digambar ulang.
            if (stayed != now.filter { it in had }) return InkChanges(-1, was + now)
            return InkChanges(-1, was.filter { it !in has } + now.filter { it !in had })
        }
    }
}

/** Geseran layar dalam piksel utuh, supaya gambar yang sudah jadi bisa dipakai lagi tanpa dikaburkan. */
object ViewShift {
    /** Selisih yang masih dianggap sama besar, dalam piksel di tepi layar. */
    private const val SAME_PX = 0.35

    /**
     * Isi layar [w] x [h] bergeser sejauh (x, y) piksel dari tampilan [from] ke [to] (dokumen -> NDC); y ke arah baris yang makin
     * besar. null = besar atau kemiringannya juga berubah.
     */
    fun between(from: FloatArray, to: FloatArray, w: Int, h: Int): IntArray? {
        val a = from[0].toDouble(); val b = from[1].toDouble(); val c = from[4].toDouble(); val d = from[5].toDouble()
        val det = a * d - b * c
        if (abs(det) < 1e-18) return null
        // [to] sesudah kebalikan [from]: matriks satuan bila hanya digeser.
        val xx = (to[0] * d - to[4] * b) / det; val xy = (to[4] * a - to[0] * c) / det
        val yx = (to[1] * d - to[5] * b) / det; val yy = (to[5] * a - to[1] * c) / det
        if ((abs(xx - 1) + abs(xy)) * w / 2 > SAME_PX || (abs(yy - 1) + abs(yx)) * h / 2 > SAME_PX) return null
        val x = (to[12] - (xx * from[12] + xy * from[13])) * w / 2; val y = (to[13] - (yx * from[12] + yy * from[13])) * h / 2
        if (abs(x) > FAR || abs(y) > FAR) return null
        return intArrayOf(x.roundToInt(), y.roundToInt())
    }

    /** Pindahkan titik-titik [at] (NDC di tampilan [from]) ke tempatnya di tampilan [to]. */
    fun carry(from: FloatArray, to: FloatArray, at: FloatArray) {
        val a = from[0].toDouble(); val b = from[1].toDouble(); val c = from[4].toDouble(); val d = from[5].toDouble()
        val det = a * d - b * c
        if (abs(det) < 1e-18) return
        for (k in 0 until at.size / 2) {
            val u = at[k * 2] - from[12].toDouble(); val v = at[k * 2 + 1] - from[13].toDouble()
            val x = (d * u - c * v) / det; val y = (a * v - b * u) / det
            at[k * 2] = (to[0] * x + to[4] * y + to[12]).toFloat(); at[k * 2 + 1] = (to[1] * x + to[5] * y + to[13]).toFloat()
        }
    }

    /** Kotak piksel (x, y, lebar, tinggi) yang baru terlihat setelah isinya bergeser ([dx], [dy]). */
    fun revealed(dx: Int, dy: Int, w: Int, h: Int): List<IntArray> {
        if (abs(dx) >= w || abs(dy) >= h) return listOf(intArrayOf(0, 0, w, h))
        return listOfNotNull(
            if (dx == 0) null else intArrayOf(if (dx > 0) 0 else w + dx, 0, abs(dx), h),
            if (dy == 0) null else intArrayOf(max(dx, 0), if (dy > 0) 0 else h + dy, w - abs(dx), abs(dy)),
        )
    }

    private const val FAR = 1e8
}

/** Stamp goresan yang baru dipakai, supaya tidak dihitung ulang setiap digambar. Yang paling lama tidak dipakai dilepas. */
class StampCache(private val maxFloats: Int) {
    private class Kept(val stamps: StampList, val level: Int)

    private val kept = LinkedHashMap<VectorStroke, Kept>(256, 0.75f, true)
    private var floats = 0
    val size get() = kept.size

    /** Stamp [s] untuk kehalusan [level] (lihat [levelOf]); [FULL] = semuanya. */
    fun of(s: VectorStroke, level: Int = FULL): StampList {
        val want = if (s.brush.solid) level else FULL
        kept[s]?.let { if (it.level == want) return it.stamps; floats -= it.stamps.data.size; kept.remove(s) }
        val made = s.stamps()
        if (want != FULL) made.thin(scaleOf(want), s.brush.aspect.coerceIn(0.05f, 1f))
        made.pack()
        if (made.data.size > maxFloats / 8) return made
        kept[s] = Kept(made, want); floats += made.data.size
        val old = kept.entries.iterator()
        while (floats > maxFloats && old.hasNext()) { floats -= old.next().value.stamps.data.size; old.remove() }
        return made
    }

    /** Perkiraan beban menggambar [s]; yang stampnya belum ada harus dihitung dulu, jadi lebih berat. */
    fun guess(s: VectorStroke): Int = s.points.size / Stroke.POINT_STRIDE * (if (kept.containsKey(s)) 1 else NEW_COST)

    fun clear() { kept.clear(); floats = 0 }

    companion object {
        const val FULL = Int.MAX_VALUE
        private const val NEW_COST = 4

        /** Tingkat kehalusan untuk [scale] piksel layar per piksel dokumen. Bertingkat dua kali lipat, supaya tidak dihitung ulang di tiap zoom. */
        fun levelOf(scale: Float) = ceil(log2(scale.coerceIn(1e-4f, 1e4f)) - 1e-3f).toInt()

        private fun scaleOf(level: Int) = 2f.pow(level)
    }
}
