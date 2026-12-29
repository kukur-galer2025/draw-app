@file:Suppress("DEPRECATION")

package com.drawpaint.app.engine

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.Paint
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * GIF yang bergerak di layar. Dibuka di belakang layar lewat [background]; selain itu semua dipakai di thread GL.
 * [again] meminta satu gambar layar lagi sebentar kemudian, [ready] sekarang juga.
 */
internal class MovingPictures(private val background: (() -> Unit) -> Unit, private val again: () -> Unit, private val ready: () -> Unit) {
    private class Known(val moves: Boolean, val until: Long)

    // Movie (bukan ImageDecoder) karena bisa digambar pada waktu mana pun ke bitmap biasa.
    private class Clip(val movie: Movie, val cells: Long) {
        val k = min(1f, SIDE / max(movie.width(), movie.height()).toFloat())
        val bmp: Bitmap = Bitmap.createBitmap(max(1, (movie.width() * k).roundToInt()), max(1, (movie.height() * k).roundToInt()), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { scale(k, k) }
        val length = movie.duration()
        var image: GlImage? = null
        var shown = 0L
    }

    private val known = ConcurrentHashMap<String, Known>()
    private val opened = ConcurrentHashMap<String, Clip>()
    private val asked = ConcurrentHashMap<String, Boolean>()
    /** Yang paling lama tidak terlihat di depan. */
    private val clips = object : LinkedHashMap<String, Clip>(8, 0.75f, true) {}
    private var budget = 0

    fun begin() { budget = PER_FRAME }

    /** [id] adalah GIF bergerak dan animasi tidak dimatikan di pengaturan perangkat. */
    fun moves(id: String): Boolean {
        val now = SystemClock.uptimeMillis()
        val k = known[id]
        if (k == null || now > k.until) {
            if (asked.putIfAbsent(id, true) == null) background {
                val b = Pictures.bytes(id)
                val moves = b != null && Gif.read(b)?.moves == true
                // Gambar yang belum terunduh ditanyakan lagi nanti.
                known[id] = Known(moves, if (b == null) SystemClock.uptimeMillis() + RETRY_MS else Long.MAX_VALUE)
                asked.remove(id)
                if (moves) ready()
            }
            return false
        }
        return k.moves && ValueAnimator.areAnimatorsEnabled()
    }

    /** Tekstur [id] untuk saat ini; null = belum terbuka atau tidak bergerak. */
    fun texture(id: String): Int? {
        if (!moves(id)) return null
        val c = clips[id] ?: opened.remove(id)?.also { clips[id] = it; trim(id) } ?: run {
            if (asked.putIfAbsent("$id/", true) == null) background {
                val clip = runCatching { Pictures.bytes(id)?.let { b -> Movie.decodeByteArray(b, 0, b.size)?.takeIf { it.duration() > 0 }?.let { Clip(it, Gif.read(b)?.cells ?: 0L) } } }.getOrNull()
                if (clip == null) known[id] = Known(false, Long.MAX_VALUE) else opened[id] = clip
                asked.remove("$id/")
                ready()
            }
            return null
        }
        val now = SystemClock.uptimeMillis()
        val image = c.image
        if (image == null || now - c.shown >= STEP_MS - EARLY_MS && budget > 0) {
            budget--
            c.shown = now
            c.bmp.eraseColor(Color.TRANSPARENT)
            // Semua salinan GIF yang sama bergerak serempak.
            c.movie.setTime((now % c.length).toInt())
            c.movie.draw(c.canvas, 0f, 0f, SMOOTH)
            if (image == null) c.image = GlImage(c.bmp) else image.update(c.bmp)
        }
        again()
        return c.image!!.texture
    }

    private fun trim(keep: String) {
        var cells = clips.values.sumOf { it.cells }
        val it = clips.entries.iterator()
        while ((cells > MOST_CELLS || clips.size > MOST) && it.hasNext()) {
            val e = it.next()
            if (e.key == keep) continue
            cells -= e.value.cells
            e.value.image?.release()
            it.remove()
        }
    }

    fun clear() {
        clips.values.forEach { it.image?.release() }
        clips.clear(); opened.clear()
    }

    companion object {
        const val STEP_MS = 66L
        private const val EARLY_MS = 8L
        private const val RETRY_MS = 3000L
        private const val SIDE = 480
        /** GIF yang maju dalam satu gambar layar; sisanya menyusul di gambar berikutnya. */
        private const val PER_FRAME = 6
        private const val MOST = 12
        private const val MOST_CELLS = 96L * 1024 * 1024
        private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
    }
}
