package com.drawpaint.app.engine

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Contoh goresan sebuah brush untuk panel dan menu. Titiknya melewati [StrokeBuilder] yang sama dengan kanvas dan pikselnya
 * dihitung dengan rumus yang sama dengan shader stamp, jadi yang terlihat di kartu pena adalah hasil sebenarnya di kertas.
 */
object StrokeSample {
    enum class Path {
        /** Tiga lengkung bersambung seperti tulisan: tebal tipis dan sudut ujung pena terlihat. */
        LOOPS,
        /** Satu garis bergelombang untuk alat yang lebar. */
        WAVE,
    }

    private val grain by lazy { GlUtil.grainPixels(8) }
    private val fine by lazy { GlUtil.grainPixels(32) }
    private val dual by lazy { GlUtil.dualPixels() }

    /** Kepekatan 0..1 tiap piksel. [scale] = piksel gambar per piksel dokumen. */
    fun render(brush: BrushSettings, w: Int, h: Int, scale: Float, path: Path = Path.LOOPS): FloatArray {
        val stamps = StampList()
        val b = brush.copy(curve = true)
        val build = StrokeBuilder(b, 7L)
        val margin = max(3f * scale, b.size * scale * 0.55f + 2f)
        points(path, w.toFloat(), h.toFloat(), margin) { x, y, p -> build.addPoint(x / scale, y / scale, p, stamps) }
        build.finish(stamps)
        val out = FloatArray(w * h)
        val flat = b.opacity < 1f
        for (i in 0 until stamps.size) stamp(b, stamps, i, w, h, scale, flat, out)
        if (flat) for (i in out.indices) out[i] *= b.opacity
        return out
    }

    fun bitmap(brush: BrushSettings, color: Int, w: Int, h: Int, scale: Float, path: Path = Path.LOOPS): Bitmap {
        val a = render(brush, w, h, scale, path)
        val rgb = color and 0xFFFFFF
        return Bitmap.createBitmap(IntArray(a.size) { ((a[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or rgb }, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Titik contoh dengan tekanan yang naik lalu turun, seperti menulis satu kata pendek. */
    private inline fun points(path: Path, w: Float, h: Float, m: Float, add: (Float, Float, Float) -> Unit) {
        val n = 96
        for (i in 0..n) {
            val t = i / n.toFloat()
            if (path == Path.WAVE) {
                val amp = max(0f, h / 2f - m)
                add(m + (w - 2 * m) * t, h / 2f + sin(t * 2f * PI.toFloat()) * amp * 0.6f, 0.35f + 0.5f * sin(t * PI.toFloat()))
                continue
            }
            // Koil: maju sambil berputar; tekanan kuat saat turun, ringan saat naik.
            val turns = 3.25f
            val a = t * turns * 2f * PI.toFloat() + 0.75f * PI.toFloat()
            val ry = max(1f, h / 2f - m); val rx = min(ry * 0.72f, (w - 2 * m) / 5f)
            val x = m + rx + (w - 2 * m - 2 * rx) * t + cos(a) * rx
            val down = -cos(a)
            add(x, h / 2f + sin(a) * ry * (1f - 0.25f * t), (0.5f + 0.42f * down) * min(1f, 6f * t + 0.25f) * min(1f, 5f * (1f - t) + 0.15f))
        }
    }

    private fun stamp(b: BrushSettings, s: StampList, i: Int, w: Int, h: Int, scale: Float, flat: Boolean, out: FloatArray) {
        val cx = s.x(i); val cy = s.y(i); val hx = s.r(i); val hy = hx * b.aspect.coerceIn(0.05f, 1f)
        val co = cos(s.angle(i)); val si = sin(s.angle(i))
        val x0 = floor((cx - hx) * scale).toInt().coerceIn(0, w - 1); val x1 = floor((cx + hx) * scale).toInt().coerceIn(0, w - 1)
        val y0 = floor((cy - hx) * scale).toInt().coerceIn(0, h - 1); val y1 = floor((cy + hx) * scale).toInt().coerceIn(0, h - 1)
        val hard = b.hardness.coerceIn(0f, 0.99f)
        for (py in y0..y1) for (px in x0..x1) {
            val x = (px + 0.5f) / scale; val y = (py + 0.5f) / scale
            val dx = x - cx; val dy = y - cy
            val u = (dx * co + dy * si) / hx; val v = (-dx * si + dy * co) / hy
            val d = sqrt(u * u + v * v)
            // Satu piksel di tepi dihaluskan; di layar, pembesaran halaman yang melakukannya.
            val soft = 1f / (min(hx, hy) * scale).coerceAtLeast(0.5f)
            if (d > 1f + soft) continue
            var a = (1f - smooth(hard, 1f, d)).let { if (d > 1f - soft) min(it, (1f + soft - d) / (2f * soft)) else it } * s.a(i)
            if (b.grain > 0f) {
                val g = sample(if (b.fine) fine else grain, GlUtil.GRAIN_SIDE, x / b.grainScale.coerceAtLeast(0.05f), y / b.grainScale.coerceAtLeast(0.05f))
                val k = if (b.grainPressure > 0f) ((1f - s.p(i)) * 0.8f * b.grainPressure).let { smooth(it, it + 0.25f, g) } else g
                a *= 1f + (k - 1f) * b.grain
            }
            if (b.dual > 0f) a *= 1f + (sample(dual, GlUtil.DUAL_SIDE, x / b.dualScale.coerceAtLeast(0.05f), y / b.dualScale.coerceAtLeast(0.05f)) - 1f) * b.dual
            val at = py * w + px
            out[at] = if (flat) max(out[at], a) else a + out[at] * (1f - a)
        }
    }

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    private fun sample(tex: ByteArray, n: Int, x: Float, y: Float): Float = (tex[floor(abs(y)).toInt().mod(n) * n + floor(abs(x)).toInt().mod(n)].toInt() and 255) / 255f
}
