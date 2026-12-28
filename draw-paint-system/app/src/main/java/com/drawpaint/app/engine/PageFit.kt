package com.drawpaint.app.engine

import kotlin.math.min

/** Letak halaman di layar tanpa putaran: [scale] px layar per px dokumen, ([x], [y]) = pojok kiri atas halaman di layar. */
data class Placement(val scale: Float, val x: Float, val y: Float)

/** Hitungan letak halaman di layar, terpisah dari Android supaya bisa dites. Semua ukuran dalam px layar kecuali [docW]/[docH]. */
object PageFit {
    /** Area kanvas yang tidak tertutup bar melayang atau gestur sistem. */
    data class Area(val l: Float, val t: Float, val r: Float, val b: Float) {
        val w get() = r - l
        val h get() = b - t
        val usable get() = w > 0f && h > 0f
    }

    /** Seluruh halaman terlihat, di tengah [area] dengan jarak tepi [margin]. */
    fun whole(docW: Float, docH: Float, area: Area, margin: Float): Placement? {
        if (docW <= 0f || docH <= 0f || !area.usable) return null
        val s = min((area.w - 2 * margin) / docW, (area.h - 2 * margin) / docH).coerceAtLeast(MIN)
        return Placement(s, area.l + (area.w - docW * s) / 2f, area.t + (area.h - docH * s) / 2f)
    }

    /** Selebar [area]; [top] = titik dokumen (px dokumen) yang diletakkan di tepi atas. Halaman yang lebih pendek dari areanya diletakkan di tengah. */
    fun width(docW: Float, docH: Float, area: Area, margin: Float, top: Float = 0f): Placement? {
        if (docW <= 0f || docH <= 0f || !area.usable) return null
        val s = ((area.w - 2 * margin) / docW).coerceAtLeast(MIN)
        val x = area.l + (area.w - docW * s) / 2f
        if (docH * s <= area.h - 2 * margin) return Placement(s, x, area.t + (area.h - docH * s) / 2f)
        val lowest = area.b - margin - docH * s
        return Placement(s, x, (area.t + margin - top * s).coerceIn(lowest, area.t + margin))
    }

    /** Halaman selebar [wide] px di tengah [area], dengan titik dokumen [top] di tepi atas; yang lebih pendek dari areanya di tengah. */
    fun column(docW: Float, docH: Float, area: Area, wide: Float, margin: Float, top: Float = 0f): Placement? {
        if (docW <= 0f || docH <= 0f || !area.usable) return null
        val s = (wide / docW).coerceAtLeast(MIN)
        val x = area.l + (area.w - docW * s) / 2f
        return Placement(s, x, if (docH * s <= area.h - 2 * margin) area.t + (area.h - docH * s) / 2f else area.t + margin - top * s)
    }

    /** Geseran satu sumbu supaya rentang halaman [a]..[b] tetap menutupi minimal [keep] px dari rentang layar [from]..[to]. */
    fun leash(a: Float, b: Float, from: Float, to: Float, keep: Float): Float {
        val k = min(keep, min(b - a, to - from))
        return when {
            b < from + k -> from + k - b
            a > to - k -> to - k - a
            else -> 0f
        }
    }

    /** Geseran satu sumbu supaya rentang halaman [a]..[b] menutupi seluruh rentang layar [from]..[to]; yang lebih pendek ditengahkan. */
    fun cover(a: Float, b: Float, from: Float, to: Float): Float = when {
        b - a < to - from -> (from + to - a - b) / 2f
        a > from -> from - a
        b < to -> to - b
        else -> 0f
    }

    private const val MIN = 0.01f
}
