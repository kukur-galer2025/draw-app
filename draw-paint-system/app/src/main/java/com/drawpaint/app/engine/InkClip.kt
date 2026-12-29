package com.drawpaint.app.engine

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Tulisan yang disalin dari seleksi, untuk ditempel di halaman atau buku lain. Tinta vektor disalin sebagai goresan
 * ([strokes], per nama layer) supaya tetap tajam dan bisa diedit; layer piksel (halaman lama) sebagai [image].
 */
class InkClip(
    val strokes: Map<String, List<VectorStroke>>,
    val image: Bitmap?,
    /** Kotak isi di halaman asal: kiri, atas, kanan, bawah. */
    val bounds: FloatArray,
    /** Resolusi halaman asal; null = karya, tanpa ukuran kertas. */
    val pxPerMm: Float?,
) {
    class Placed(val strokes: Map<String, List<VectorStroke>>, val bounds: FloatArray)

    val width get() = bounds[2] - bounds[0]
    val height get() = bounds[3] - bounds[1]

    /** Skala supaya ukurannya di kertas tetap sama dalam milimeter, dikecilkan bila tidak muat di halaman tujuan. [free] = tujuannya tanpa tepi. */
    fun scaleFor(targetPxPerMm: Float?, docW: Int, docH: Int, free: Boolean = false): Float {
        val same = if (pxPerMm != null && targetPxPerMm != null) targetPxPerMm / pxPerMm else 1f
        return if (free) same else min(same, min(docW * FIT / max(1f, width), docH * FIT / max(1f, height)))
    }

    /** Pojok kiri atas supaya isi berukuran [w] x [h] berpusat di ([cx], [cy]) tanpa keluar halaman. */
    fun topLeft(w: Float, h: Float, cx: Float, cy: Float, docW: Int, docH: Int, free: Boolean = false): FloatArray =
        if (free) floatArrayOf(cx - w / 2f, cy - h / 2f) else floatArrayOf((cx - w / 2f).coerceIn(0f, max(0f, docW - w)), (cy - h / 2f).coerceIn(0f, max(0f, docH - h)))

    /** Goresan dalam koordinat halaman tujuan berukuran [docW] x [docH], berpusat di ([cx], [cy]). */
    fun place(targetPxPerMm: Float?, docW: Int, docH: Int, cx: Float, cy: Float, free: Boolean = false): Placed {
        val s = scaleFor(targetPxPerMm, docW, docH, free)
        val (x, y) = topLeft(width * s, height * s, cx, cy, docW, docH, free)
        val moved = strokes.mapValues { (_, list) ->
            list.map { v ->
                v.mapPoints { p -> p[0] = x + (p[0] - bounds[0]) * s; p[1] = y + (p[1] - bounds[1]) * s }
                    .let { if (it.obj != null) it else it.copy(brush = it.brush.movedTo(targetPxPerMm, s)) }
            }
        }
        return Placed(moved, floatArrayOf(x, y, x + width * s, y + height * s))
    }

    companion object {
        private const val FIT = 0.95f

        /** Kotak yang memuat semua goresan; null bila tidak ada. */
        fun boundsOf(strokes: Collection<VectorStroke>): FloatArray? {
            val b = FloatArray(4); var out: FloatArray? = null
            for (s in strokes) {
                if (!s.bounds(b)) continue
                val o = out
                if (o == null) out = b.copyOf()
                else { o[0] = min(o[0], b[0]); o[1] = min(o[1], b[1]); o[2] = max(o[2], b[2]); o[3] = max(o[3], b[3]) }
            }
            return out
        }
    }
}
