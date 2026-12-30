package com.drawpaint.app.data

import kotlin.math.max
import kotlin.math.min

/** Tempat untuk catatan tambahan di dekat bagian halaman yang sudah ada isinya. */
object FreeSpot {
    /**
     * Pojok kiri atas untuk kotak [w] x [h] di dekat [area]: kanan, bawah, kiri, lalu atasnya, yang pertama tidak menimpa [taken]
     * dan masih di dalam [page] (kiri, atas, kanan, bawah). Kalau semuanya terisi: di kanan semua yang sebaris dengannya bila
     * [page] masih cukup lebar, atau tepat di bawahnya. [gap] = jaraknya.
     */
    fun near(area: FloatArray, w: Float, h: Float, taken: List<FloatArray>, page: FloatArray, gap: Float): FloatArray {
        fun fits(x: Float, y: Float) = x >= page[0] && y >= page[1] && x + w <= page[2] && y + h <= page[3]
        fun free(x: Float, y: Float) = taken.none { x < it[2] && x + w > it[0] && y < it[3] && y + h > it[1] }
        val left = area[0].coerceIn(page[0], max(page[0], page[2] - w)); val top = max(page[1], area[1])
        val spots = listOf(floatArrayOf(area[2] + gap, top), floatArrayOf(left, area[3] + gap), floatArrayOf(area[0] - gap - w, top), floatArrayOf(left, area[1] - gap - h))
        spots.firstOrNull { fits(it[0], it[1]) && free(it[0], it[1]) }?.let { return it }
        val row = taken.filter { it[1] < top + h && it[3] > top }.maxOfOrNull { it[2] }
        if (row != null && fits(max(row, area[2]) + gap, top)) return floatArrayOf(max(row, area[2]) + gap, top)
        return floatArrayOf(left, max(page[1], min(area[3] + gap, page[3] - h)))
    }
}
