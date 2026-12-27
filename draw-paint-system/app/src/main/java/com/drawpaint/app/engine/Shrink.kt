package com.drawpaint.app.engine

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

/** Sisi terpanjang gambar mini sebuah halaman. */
const val THUMB_SIDE = 512

/**
 * Gambar ini dalam ukuran [w] × [h] yang lebih kecil. Pengecilan besar dilakukan setengah demi setengah: kalau sekali jalan,
 * garis tipis (garis buku, garis tepi, tulisan) hilang di sebagian tempat dan tebalnya tidak rata.
 */
fun Bitmap.shrunk(w: Int, h: Int): Bitmap {
    var now = this
    while (now.width >= 2 * w && now.height >= 2 * h) {
        val half = Bitmap.createScaledBitmap(now, max(w, now.width / 2), max(h, now.height / 2), true)
        if (now !== this) now.recycle()
        now = half
    }
    if (now.width == w && now.height == h) return now
    return Bitmap.createScaledBitmap(now, w, h, true).also { if (now !== this && now !== it) now.recycle() }
}

/** Gambar ini dengan sisi terpanjang paling besar [side] piksel; yang sudah cukup kecil dikembalikan apa adanya. */
fun Bitmap.shrunkTo(side: Int): Bitmap = shrunkBy(side.toFloat() / max(width, height))

/** Gambar ini dikali [scale]; skala 1 ke atas mengembalikan gambar yang sama. */
fun Bitmap.shrunkBy(scale: Float): Bitmap =
    if (scale >= 1f) this else shrunk(max(1, (width * scale).roundToInt()), max(1, (height * scale).roundToInt()))
