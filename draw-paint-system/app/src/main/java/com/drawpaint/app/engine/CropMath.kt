package com.drawpaint.app.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Kotak potong dalam koordinat gambar: kiri, atas, kanan, bawah.
 * Pegangan: 0–3 sudut (searah jarum jam dari kiri atas), 4 seluruh kotak, 5–8 sisi (atas, kanan, bawah, kiri).
 */
object CropMath {
    const val MOVE = 4
    const val MIN_SIDE = 16f

    /** Kotak terbesar di tengah gambar [w]×[h] dengan perbandingan [ratio] (lebar/tinggi); null = seluruh gambar. */
    fun fit(w: Float, h: Float, ratio: Float?): FloatArray {
        if (ratio == null) return floatArrayOf(0f, 0f, w, h)
        val cw = min(w, h * ratio); val ch = cw / ratio
        return floatArrayOf((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
    }

    /** Pegangan di titik ([x], [y]), atau -1. Sudut didahulukan; sisi hanya bila [edges]. */
    fun handleAt(r: FloatArray, x: Float, y: Float, grab: Float, edges: Boolean): Int {
        val corner = listOf(r[0] to r[1], r[2] to r[1], r[2] to r[3], r[0] to r[3]).indexOfFirst { (cx, cy) -> abs(cx - x) < grab && abs(cy - y) < grab }
        if (corner >= 0) return corner
        if (edges) {
            val alongX = x in r[0]..r[2]; val alongY = y in r[1]..r[3]
            if (alongX && abs(r[1] - y) < grab) return 5
            if (alongY && abs(r[2] - x) < grab) return 6
            if (alongX && abs(r[3] - y) < grab) return 7
            if (alongY && abs(r[0] - x) < grab) return 8
        }
        return if (x in r[0]..r[2] && y in r[1]..r[3]) MOVE else -1
    }

    /** Kotak setelah pegangan [handle] diseret sejauh ([dx], [dy]) dari [start], selalu di dalam gambar [w]×[h]. */
    fun drag(start: FloatArray, handle: Int, dx: Float, dy: Float, w: Float, h: Float, ratio: Float?): FloatArray {
        val r = start.copyOf()
        val left = handle == 0 || handle == 3 || handle == 8; val right = handle == 1 || handle == 2 || handle == 6
        val top = handle == 0 || handle == 1 || handle == 5; val bottom = handle == 2 || handle == 3 || handle == 7
        when {
            handle == MOVE -> {
                val mx = dx.coerceIn(-start[0], w - start[2]); val my = dy.coerceIn(-start[1], h - start[3])
                r[0] += mx; r[2] += mx; r[1] += my; r[3] += my
            }
            ratio != null && handle in 0..3 -> {
                // Sudut seberangnya diam; ukurannya mengikuti arah yang ditarik paling jauh.
                val ax = if (left) start[2] else start[0]; val ay = if (top) start[3] else start[1]
                val wantW = if (left) ax - (start[0] + dx) else start[2] + dx - ax
                val wantH = if (top) ay - (start[1] + dy) else start[3] + dy - ay
                val roomW = if (left) ax else w - ax; val roomH = if (top) ay else h - ay
                val most = min(roomW, roomH * ratio)
                val cw = max(wantW, wantH * ratio).coerceIn(min(max(MIN_SIDE, MIN_SIDE * ratio), most), most); val ch = cw / ratio
                r[0] = if (left) ax - cw else ax; r[2] = if (left) ax else ax + cw
                r[1] = if (top) ay - ch else ay; r[3] = if (top) ay else ay + ch
            }
            else -> {
                if (left) r[0] = (start[0] + dx).coerceIn(0f, max(0f, start[2] - MIN_SIDE))
                if (right) r[2] = (start[2] + dx).coerceIn(min(w, start[0] + MIN_SIDE), w)
                if (top) r[1] = (start[1] + dy).coerceIn(0f, max(0f, start[3] - MIN_SIDE))
                if (bottom) r[3] = (start[3] + dy).coerceIn(min(h, start[1] + MIN_SIDE), h)
            }
        }
        return r
    }
}
