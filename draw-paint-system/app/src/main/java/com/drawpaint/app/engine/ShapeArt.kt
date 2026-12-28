package com.drawpaint.app.engine

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.hypot
import kotlin.math.max

/** Gambar satu bentuk; bisa digambar berulang kali, pojok kiri atas kotaknya di titik nol kanvas. */
class ShapeArt(private val s: ShapeSpec, private val w: Float, h: Float) {
    /** Tinggi baris judul tabel; 0 = tidak ada. */
    private val head = if (s.kind == ShapeKind.TABLE && s.head) Tables.edges(s.tall, s.rows, h)[1] else 0f
    private val lines = ShapeLines.of(s, w, h)
    private val tip = if (s.kind == ShapeKind.AXES) minOf(ShapeLines.tip(s.line, w, s.px), w * 0.2f, h * 0.2f) else ShapeLines.tip(s.line, w, s.px)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = s.color
        strokeWidth = s.line
        strokeJoin = Paint.Join.ROUND
        strokeCap = if (s.style == LineStyle.DASHED) Paint.Cap.BUTT else Paint.Cap.ROUND
        pathEffect = when (s.style) {
            LineStyle.SOLID -> null
            LineStyle.DASHED -> DashPathEffect(floatArrayOf(s.line * 2.5f + 5f * s.px, s.line * 1.6f + 4f * s.px), 0f)
            LineStyle.DOTTED -> DashPathEffect(floatArrayOf(0.01f * s.px, s.line * 1.9f + 2.5f * s.px), 0f)
        }
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color }

    fun draw(c: Canvas) {
        if (s.filled) c.drawPath(path(lines[0], true), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.fill })
        if (head > 0f) c.drawPath(
            Path().apply { addRect(0f, 0f, w, head, Path.Direction.CW); op(path(lines[0], true), Path.Op.INTERSECT) },
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; alpha = (alpha * HEAD).toInt() },
        )
        lines.forEachIndexed { i, p ->
            val start = if (s.straight) s.start else Tip.NONE
            val end = if (s.straight) s.end else if (s.kind == ShapeKind.AXES) Tip.SOLID else Tip.NONE
            // Garisnya berhenti di dalam ujung yang padat, supaya tidak menyembul dari ujung runcingnya.
            val body = if (s.kind.closed || (start != Tip.SOLID && end != Tip.SOLID)) p else trimmed(p, if (start == Tip.SOLID) tip * 0.7f else 0f, if (end == Tip.SOLID) tip * 0.7f else 0f)
            c.drawPath(path(body, i == 0 && s.kind.closed), stroke)
            if (start != Tip.NONE) end(c, start, p.reversedPoints())
            if (end != Tip.NONE) end(c, end, p)
        }
    }

    /** Bentuk ini menyentuh kotak ([l], [t], [r], [b]); potongan yang kosong tidak perlu dibuat. */
    fun touches(l: Float, t: Float, r: Float, b: Float): Boolean {
        if (s.filled || t < head) return true
        val m = s.line / 2 + 1.5f + if (s.kind.closed) 0f else tip
        for (p in lines) for (i in 0 until p.size / 2 - 1) {
            val x0 = p[i * 2]; val y0 = p[i * 2 + 1]; val x1 = p[i * 2 + 2]; val y1 = p[i * 2 + 3]
            if (max(x0, x1) >= l - m && minOf(x0, x1) <= r + m && max(y0, y1) >= t - m && minOf(y0, y1) <= b + m) return true
        }
        return false
    }

    /** Ujung [kind] di titik terakhir [p], searah garisnya di sana. */
    private fun end(c: Canvas, kind: Tip, p: FloatArray) {
        val x = p[p.size - 2]; val y = p[p.size - 1]
        // Arahnya dari titik sejauh panjang ujungnya, supaya pas di garis yang melengkung.
        var fx = p[0]; var fy = p[1]
        for (i in p.size / 2 - 2 downTo 0) { fx = p[i * 2]; fy = p[i * 2 + 1]; if (hypot(x - fx, y - fy) >= tip * 0.8f) break }
        val len = max(1e-4f, hypot(x - fx, y - fy))
        val ux = (x - fx) / len; val uy = (y - fy) / len
        val wide = tip * 0.42f
        val plain = Paint(stroke).apply { pathEffect = null; strokeCap = Paint.Cap.ROUND }
        fun at(back: Float, side: Float) = floatArrayOf(x - ux * back - uy * side, y - uy * back + ux * side)
        when (kind) {
            Tip.NONE -> Unit
            Tip.ARROW -> c.drawPath(path(at(tip * 0.85f, wide) + floatArrayOf(x, y) + at(tip * 0.85f, -wide), false), plain)
            Tip.SOLID -> c.drawPath(path(at(tip, wide) + floatArrayOf(x, y) + at(tip, -wide) + at(tip * 0.82f, 0f), true), solid)
            Tip.DOT -> c.drawCircle(x, y, tip * 0.32f, solid)
            Tip.BAR -> c.drawPath(path(at(0f, wide) + at(0f, -wide), false), plain)
        }
    }

    private fun path(p: FloatArray, close: Boolean) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 1 until p.size / 2) lineTo(p[i * 2], p[i * 2 + 1])
        if (close) close()
    }

    private fun FloatArray.reversedPoints() = FloatArray(size) { this[size - 2 - it / 2 * 2 + it % 2] }

    /** [p] tanpa [head] di awalnya dan [tail] di akhirnya. */
    private fun trimmed(p: FloatArray, head: Float, tail: Float): FloatArray {
        val a = cut(p, head)
        return cut(a.reversedPoints(), tail).reversedPoints()
    }

    private fun cut(p: FloatArray, by: Float): FloatArray {
        var left = by
        for (i in 0 until p.size / 2 - 1) {
            val dx = p[i * 2 + 2] - p[i * 2]; val dy = p[i * 2 + 3] - p[i * 2 + 1]
            val len = hypot(dx, dy)
            if (len > left) return floatArrayOf(p[i * 2] + dx * left / len, p[i * 2 + 1] + dy * left / len) + p.copyOfRange(i * 2 + 2, p.size)
            left -= len
        }
        return p.copyOfRange(p.size - 4, p.size)
    }

    private companion object {
        /** Kepekatan latar baris judul terhadap warna garisnya. */
        const val HEAD = 0.12f
    }
}
