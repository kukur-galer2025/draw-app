package com.drawpaint.app.engine

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class SelectShape(val label: String) { RECT(tr("Kotak")), ELLIPSE(tr("Elips")), LASSO(tr("Laso")), WAND(tr("Tongkat ajaib")), BRUSH(tr("Sapuan")) }
/** Tahap memilih teks dokumen: tarikan alat Pilih, ketukan, atau jari yang ditahan. */
enum class TextDrag { START, MOVE, END, TAP, HOLD }
enum class SelectMode(val label: String) { NEW(tr("Baru")), ADD(tr("Tambah")), SUBTRACT(tr("Kurangi")), INTERSECT(tr("Irisan")) }

/** Hasil isi warna: mask terpotong ke [x, y, w, h]. */
class FillResult(val mask: ByteArray, val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * Operasi seleksi dan isi warna di CPU (SL-01..SL-06, TL-01, LY-10).
 * Mask = ByteArray w*h, 0..255, baris 0 = atas dokumen. Piksel = RGBA premultiplied baris atas dulu.
 */
object SelectionOps {

    /** Gambar [path] menjadi mask, opsional feather (blur tepi). */
    fun pathMask(w: Int, h: Int, path: Path, feather: Float): ByteArray {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
            if (feather > 0.5f) maskFilter = BlurMaskFilter(feather, BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(bmp).drawPath(path, paint)
        return toBytes(bmp).also { bmp.recycle() }
    }

    fun toBytes(bmp: Bitmap): ByteArray {
        val w = bmp.width; val h = bmp.height
        val buf = ByteBuffer.allocate(bmp.rowBytes * h)
        bmp.copyPixelsToBuffer(buf)
        val raw = buf.array()
        if (bmp.rowBytes == w) return raw
        val out = ByteArray(w * h)
        for (y in 0 until h) System.arraycopy(raw, y * bmp.rowBytes, out, y * w, w)
        return out
    }

    fun combine(current: ByteArray?, shape: ByteArray, mode: SelectMode): ByteArray {
        if (current == null || mode == SelectMode.NEW) return shape
        val out = ByteArray(shape.size)
        for (i in shape.indices) {
            val a = current[i].toInt() and 0xFF
            val b = shape[i].toInt() and 0xFF
            out[i] = when (mode) {
                SelectMode.ADD -> max(a, b)
                SelectMode.SUBTRACT -> a * (255 - b) / 255
                SelectMode.INTERSECT -> min(a, b)
                SelectMode.NEW -> b
            }.toByte()
        }
        return out
    }

    fun invert(data: ByteArray): ByteArray = ByteArray(data.size) { (255 - (data[it].toInt() and 0xFF)).toByte() }

    fun isEmpty(data: ByteArray): Boolean = data.all { it.toInt() == 0 }

    /** Bounding box area terpilih [l, t, r, b) atau null. */
    fun bounds(data: ByteArray, w: Int, h: Int): IntArray? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) if (data[row + x].toInt() != 0) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                b = y
            }
        }
        return if (r < 0) null else intArrayOf(l, t, r + 1, b + 1)
    }

    /** Seleksi dari isi layer (alpha). */
    fun fromAlpha(rgba: ByteArray, w: Int, h: Int): ByteArray = ByteArray(w * h) { rgba[it * 4 + 3] }

    /** Kuas seleksi: tambah atau kurangi lingkaran lembut pada [data]. */
    fun brush(data: ByteArray, w: Int, h: Int, cx: Float, cy: Float, r: Float, add: Boolean) {
        val x0 = max(0, (cx - r).toInt()); val x1 = min(w - 1, (cx + r).toInt())
        val y0 = max(0, (cy - r).toInt()); val y1 = min(h - 1, (cy + r).toInt())
        val r2 = r * r
        for (y in y0..y1) for (x in x0..x1) {
            val dx = x - cx; val dy = y - cy
            val d2 = dx * dx + dy * dy
            if (d2 > r2) continue
            val soft = (1f - d2 / r2).coerceIn(0f, 1f)
            val v = (soft * 2f).coerceAtMost(1f) * 255
            val i = y * w + x
            val cur = data[i].toInt() and 0xFF
            data[i] = (if (add) max(cur, v.toInt()) else (cur * (1f - v / 255f)).toInt()).toByte()
        }
    }

    private fun diff(px: ByteArray, i: Int, c: IntArray): Int {
        val o = i * 4
        return max(
            max(abs((px[o].toInt() and 0xFF) - c[0]), abs((px[o + 1].toInt() and 0xFF) - c[1])),
            max(abs((px[o + 2].toInt() and 0xFF) - c[2]), abs((px[o + 3].toInt() and 0xFF) - c[3])),
        )
    }

    private fun colorAt(px: ByteArray, i: Int) = IntArray(4) { px[i * 4 + it].toInt() and 0xFF }

    /** Tongkat ajaib: piksel dengan warna mirip titik [x, y]. */
    fun wand(px: ByteArray, w: Int, h: Int, x: Int, y: Int, tolerance: Int, contiguous: Boolean): ByteArray {
        val c = colorAt(px, y * w + x)
        val pass = BooleanArray(w * h) { diff(px, it, c) <= tolerance }
        val region = if (contiguous) flood(pass, w, h, x, y) else pass
        return ByteArray(w * h) { if (region[it]) -1 else 0 }
    }

    /**
     * TL-01 + LY-10: isi warna dengan penutup celah. [gapClose] = celah garis yang ditutup (px),
     * [expand] = perluasan di bawah garis antialias (px).
     */
    fun floodFill(px: ByteArray, w: Int, h: Int, x: Int, y: Int, tolerance: Int, gapClose: Int, expand: Int): FillResult? {
        if (x !in 0 until w || y !in 0 until h) return null
        val c = colorAt(px, y * w + x)
        val inside = BooleanArray(w * h) { diff(px, it, c) <= tolerance }
        var region: BooleanArray
        if (gapClose > 0) {
            val walls = BooleanArray(w * h) { !inside[it] }
            val thick = dilate(walls, w, h, gapClose)
            val seed = y * w + x
            if (thick[seed]) {
                region = flood(inside, w, h, x, y)
            } else {
                val pass = BooleanArray(w * h) { !thick[it] }
                region = flood(pass, w, h, x, y)
                // Kembalikan area yang termakan penebalan dinding, tapi tidak menembus garis.
                val grown = dilate(region, w, h, gapClose + 1)
                for (i in region.indices) region[i] = grown[i] && inside[i]
            }
        } else {
            region = flood(inside, w, h, x, y)
        }
        if (expand > 0) region = dilate(region, w, h, expand)
        var l = w; var t = h; var r = -1; var b = -1
        for (yy in 0 until h) {
            val row = yy * w
            for (xx in 0 until w) if (region[row + xx]) {
                if (xx < l) l = xx
                if (xx > r) r = xx
                if (yy < t) t = yy
                b = yy
            }
        }
        if (r < 0) return null
        val cw = r - l + 1; val ch = b - t + 1
        val mask = ByteArray(cw * ch)
        for (yy in 0 until ch) {
            val src = (t + yy) * w + l
            for (xx in 0 until cw) if (region[src + xx]) mask[yy * cw + xx] = -1
        }
        return FillResult(mask, l, t, cw, ch)
    }

    /** Scanline flood fill dari (x, y) melewati piksel [pass]. */
    fun flood(pass: BooleanArray, w: Int, h: Int, x: Int, y: Int): BooleanArray {
        val region = BooleanArray(w * h)
        if (!pass[y * w + x]) return region
        var stack = IntArray(1024)
        var sp = 0
        stack[sp++] = y * w + x
        while (sp > 0) {
            val i = stack[--sp]
            if (region[i] || !pass[i]) continue
            val yy = i / w
            val row = yy * w
            var lx = i - row
            var rx = lx
            while (lx > 0 && pass[row + lx - 1] && !region[row + lx - 1]) lx--
            while (rx < w - 1 && pass[row + rx + 1] && !region[row + rx + 1]) rx++
            for (xx in lx..rx) region[row + xx] = true
            for (ny in intArrayOf(yy - 1, yy + 1)) {
                if (ny < 0 || ny >= h) continue
                val nrow = ny * w
                var prevOpen = false
                for (xx in lx..rx) {
                    val j = nrow + xx
                    val open = pass[j] && !region[j]
                    if (open && !prevOpen) {
                        if (sp == stack.size) stack = stack.copyOf(stack.size * 2)
                        stack[sp++] = j
                    }
                    prevOpen = open
                }
            }
        }
        return region
    }

    /** Dilasi dengan jarak chamfer 3-4 (dua lintasan, O(n)). */
    fun dilate(src: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val inf: Short = 30000
        val d = ShortArray(w * h) { if (src[it]) 0 else inf }
        fun upd(i: Int, j: Int, cost: Int) {
            val v = d[j] + cost
            if (v < d[i]) d[i] = v.toShort()
        }
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (d[i].toInt() == 0) continue
            if (x > 0) upd(i, i - 1, 3)
            if (y > 0) {
                upd(i, i - w, 3)
                if (x > 0) upd(i, i - w - 1, 4)
                if (x < w - 1) upd(i, i - w + 1, 4)
            }
        }
        for (y in h - 1 downTo 0) for (x in w - 1 downTo 0) {
            val i = y * w + x
            if (d[i].toInt() == 0) continue
            if (x < w - 1) upd(i, i + 1, 3)
            if (y < h - 1) {
                upd(i, i + w, 3)
                if (x < w - 1) upd(i, i + w + 1, 4)
                if (x > 0) upd(i, i + w - 1, 4)
            }
        }
        val limit = radius * 3
        return BooleanArray(w * h) { d[it] <= limit }
    }
}
