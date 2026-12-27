package com.drawpaint.app.engine

import kotlin.math.ceil
import kotlin.math.max

/**
 * Langkah kotak zoom tulis di halaman [pageW] × [pageH] (px dokumen): kotak yang isinya diperbesar memenuhi bidang tulis.
 * [zoom] = lebar halaman dibagi lebar kotak, [aspect] = tinggi dibagi lebar bidang tulis, [margin] = awal baris.
 * [first] dan [gap] = garis pertama dan jarak garis kertas bergaris; tanpa garis, [gap] = 0.
 */
class WriteBox(private val pageW: Float, private val pageH: Float, aspect: Float, zoom: Float, private val margin: Float, private val first: Float = 0f, private val gap: Float = 0f) {
    private val w = pageW / zoom
    private val h = w * aspect

    fun at(left: Float, top: Float): FloatArray {
        val l = left.coerceIn(0f, max(0f, pageW - w)); val t = top.coerceIn(0f, max(0f, pageH - h))
        return floatArrayOf(l, t, l + w, t + h)
    }

    fun around(x: Float, y: Float) = at(x - w / 2f, y - h / 2f)

    /** Awal baris yang memuat [y]. Garisnya agak di bawah tengah kotak, jadi kaki huruf di bawah garis juga terlihat. */
    fun line(y: Float): FloatArray {
        if (gap <= 0f) return at(margin, y - h / 2f)
        val n = ceil((y - first) / gap).coerceAtLeast(0f)
        return at(margin, first + n * gap - h * BASELINE)
    }

    /** Melanjutkan tulisan yang berakhir di [right], di baris yang memuat [y]. */
    fun after(right: Float, y: Float): FloatArray = line(y).let { if (right > pageW - w * 0.25f) newLine(it) ?: it else at(max(margin, right - w * 0.3f), it[1]) }

    /** Geser ke kanan; di ujung kanan halaman turun ke baris berikutnya. Null = baris terakhir halaman sudah penuh. */
    fun next(box: FloatArray): FloatArray? = if (atEnd(box)) newLine(box) else at(box[0] + w * STEP, box[1])

    fun prev(box: FloatArray) = at(box[0] - w * STEP, box[1])

    /** Awal baris berikutnya, atau null bila kotaknya sudah di dasar halaman. */
    fun newLine(box: FloatArray): FloatArray? = if (box[3] >= pageH - 1f) null else at(margin, box[1] + if (gap > 0f) gap else h / 2f)

    /** Lebar bidang geser di sisi kanan (0..1). Di ujung kanan halaman lebih sempit supaya barisnya terisi penuh. */
    fun zone(box: FloatArray) = if (atEnd(box)) LAST_ZONE else ZONE

    /** Tulisan yang berakhir di [right] sudah sampai bidang geser. */
    fun full(box: FloatArray, right: Float) = right > box[2] - w * zone(box)

    private fun atEnd(box: FloatArray) = box[2] >= pageW - 1f

    private companion object {
        const val STEP = 0.6f
        const val ZONE = 0.2f
        const val LAST_ZONE = 0.08f
        const val BASELINE = 0.68f
    }
}

/**
 * Halaman dalam ukuran baca di atas bidang zoom tulis: memenuhi [box] (px kanvas), digambar [scale] kali dengan pojok kiri
 * atasnya di ([x], [y]).
 */
class Lens(val box: FloatArray, val x: Float, val y: Float, val scale: Float)
