package com.drawpaint.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import kotlin.math.max
import kotlin.math.min

/** Halaman selebar [w] x [h] piksel yang diputar [degrees] (kelipatan 90) searah jarum jam. */
class QuarterTurn(degrees: Int, val w: Int, val h: Int) {
    val degrees = Math.floorMod(degrees, 360)
    private val lying = this.degrees % 180 != 0

    /** Ukuran halaman setelah diputar. */
    val outW get() = if (lying) h else w
    val outH get() = if (lying) w else h

    init { require(this.degrees % 90 == 0) { "Hanya kelipatan 90 derajat" } }

    fun x(x: Float, y: Float) = when (degrees) { 90 -> h - y; 180 -> w - x; 270 -> y; else -> x }
    fun y(x: Float, y: Float) = when (degrees) { 90 -> x; 180 -> h - y; 270 -> w - x; else -> y }

    /** Kotak kiri, atas, kanan, bawah. */
    fun box(l: Float, t: Float, r: Float, b: Float): FloatArray {
        val x0 = x(l, t); val y0 = y(l, t); val x1 = x(r, b); val y1 = y(r, b)
        return floatArrayOf(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
    }

    fun box(b: FloatArray) = box(b[0], b[1], b[2], b[3])

    /** Titik goresan, atau keempat sudut sebuah benda. */
    fun points(p: FloatArray): FloatArray = p.copyOf().also { o ->
        for (i in 0..p.size - Stroke.POINT_STRIDE step Stroke.POINT_STRIDE) { o[i] = x(p[i], p[i + 1]); o[i + 1] = y(p[i], p[i + 1]) }
    }

    fun stroke(s: VectorStroke): VectorStroke = s.copy(
        brush = if (s.obj != null) s.brush else s.brush.turned { v -> val x = x(v[0], v[1]) - x(0f, 0f); v[1] = y(v[0], v[1]) - y(0f, 0f); v[0] = x },
        points = points(s.points),
    )

    /** Yang digambar sesudah ini memakai koordinat halaman sebelum diputar. */
    fun on(c: Canvas) {
        c.translate(x(0f, 0f), y(0f, 0f))
        c.rotate(degrees.toFloat())
    }

    /** Lanjutkan [m], yang hasilnya koordinat halaman sebelum diputar. */
    fun after(m: Matrix) {
        m.postRotate(degrees.toFloat())
        m.postTranslate(x(0f, 0f), y(0f, 0f))
    }

    /** Piksel (x, y) sebelum diputar yang pindah ke piksel ([ox], [oy]). */
    fun fromX(ox: Int, oy: Int) = when (degrees) { 90 -> oy; 180 -> w - 1 - ox; 270 -> w - 1 - oy; else -> ox }
    fun fromY(ox: Int, oy: Int) = when (degrees) { 90 -> h - 1 - ox; 180 -> h - 1 - oy; 270 -> ox; else -> oy }

    companion object {
        /** Salinan [b] yang diputar [degrees] searah jarum jam. */
        fun bitmap(b: Bitmap, degrees: Int): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { setRotate(degrees.toFloat()) }, false)
    }
}
