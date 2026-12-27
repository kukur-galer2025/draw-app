package com.drawpaint.app.ui

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import com.drawpaint.app.data.Tape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.math.min

/** Titik jejak laser dalam koordinat halaman 0..1 (sama di tablet dan proyektor), [at] = waktu (ms). */
class LaserPoint(val x: Float, val y: Float, val at: Long)

/** Jejak laser memudar dalam waktu ini. */
const val LASER_FADE_MS = 700L
/** Jeda lebih dari ini antara dua titik = pen diangkat: garis tidak disambung. */
const val LASER_GAP_MS = 120L

/** Posisi gambar [cw]×[ch] yang dipasang pas di tengah kotak [w]×[h] (seperti ContentScale.Fit). */
class FitRect(val left: Float, val top: Float, val width: Float, val height: Float) {
    /** Titik kotak -> koordinat halaman 0..1. */
    fun toPage(x: Float, y: Float) = floatArrayOf((x - left) / width, (y - top) / height)
    /** Koordinat halaman 0..1 -> titik kotak. */
    fun fromPage(nx: Float, ny: Float) = floatArrayOf(left + nx * width, top + ny * height)

    companion object {
        fun of(cw: Int, ch: Int, w: Float, h: Float): FitRect {
            if (cw <= 0 || ch <= 0 || w <= 0f || h <= 0f) return FitRect(0f, 0f, w.coerceAtLeast(1f), h.coerceAtLeast(1f))
            val s = min(w / cw, h / ch)
            val fw = cw * s; val fh = ch * s
            return FitRect((w - fw) / 2f, (h - fh) / 2f, fw, fh)
        }
    }
}

/** Kekuatan jejak laser (0..1) untuk titik yang dibuat pada [at]. */
fun laserAlpha(now: Long, at: Long): Float = (1f - (now - at).toFloat() / LASER_FADE_MS).coerceIn(0f, 1f)

/** Titik dan jejak laser. Dipakai bersama oleh kanvas, mode presentasi, dan proyektor supaya rupanya sama. */
class LaserTrail {
    // SRC di lapisan sendiri: potongan baru menggantikan ujung potongan sebelumnya, jadi sambungannya tidak terlihat dobel.
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC)
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    /** [width] = tebal jejak (px); [place] mengubah titik laser menjadi posisi di [canvas]. */
    fun draw(canvas: Canvas, points: List<LaserPoint>, now: Long, color: Int, width: Float, place: (LaserPoint) -> FloatArray) {
        val head = points.lastOrNull() ?: return
        val at = points.map(place)
        box.set(at[0][0], at[0][1], at[0][0], at[0][1])
        at.forEach { box.union(it[0], it[1]) }
        box.inset(-width, -width)
        val layer = canvas.saveLayer(box, null)
        for (i in 1 until points.size) {
            if (points[i].at - points[i - 1].at > LASER_GAP_MS) continue // pen diangkat: jangan sambung garis
            val a = laserAlpha(now, points[i].at)
            if (a <= 0f) continue
            line.color = withAlpha(color, a * 0.7f)
            line.strokeWidth = width * (0.35f + 0.65f * a)
            canvas.drawLine(at[i - 1][0], at[i - 1][1], at[i][0], at[i][1], line)
        }
        canvas.restoreToCount(layer)
        // Titiknya tetap jelas selama pen menunjuk, lalu cepat menghilang.
        val a = (laserAlpha(now, head.at) * 2.5f).coerceAtMost(1f)
        val (x, y) = at.last()
        dot.color = withAlpha(color, 0.25f * a); canvas.drawCircle(x, y, width * 2.6f, dot)
        dot.color = withAlpha(color, a); canvas.drawCircle(x, y, width * 1.15f, dot)
        dot.color = withAlpha(0xFFFFFFFF.toInt(), 0.9f * a); canvas.drawCircle(x, y, width * 0.42f, dot)
    }

    private fun withAlpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
}

/** Layar proyektor/HDMI: halaman penuh di atas latar hitam dan jejak laser dari tablet. */
class ProjectorView(context: Context) : View(context) {
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val trail = LaserTrail()
    private val cover = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private var laser: List<LaserPoint> = emptyList()
    private var now = 0L

    var page: Bitmap? = null
        set(v) { field = v; invalidate() }
    var blank = false
        set(v) { field = v; invalidate() }
    /** Selotip yang masih menutup (koordinat halaman 0..1). */
    var covers: List<Tape> = emptyList()
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Warna laser (ARGB). */
    var laserColor = 0xFFE85153.toInt()

    fun setLaser(points: List<LaserPoint>, now: Long) {
        if (points.isEmpty() && laser.isEmpty()) return
        laser = points; this.now = now
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF000000.toInt())
        if (blank) return
        val bmp = page?.takeIf { !it.isRecycled } ?: return
        val fit = FitRect.of(bmp.width, bmp.height, width.toFloat(), height.toFloat())
        dst.set(fit.left, fit.top, fit.left + fit.width, fit.top + fit.height)
        canvas.drawBitmap(bmp, null, dst, bmpPaint)
        for (c in covers) {
            val a = fit.fromPage(c.l, c.t); val b = fit.fromPage(c.r, c.b)
            cover.color = c.color or 0xFF000000.toInt()
            canvas.drawRect(a[0], a[1], b[0], b[1], cover)
        }
        trail.draw(canvas, laser, now, laserColor, min(width, height) / 90f) { fit.fromPage(it.x, it.y) }
    }
}

/** Jendela di layar kedua (HDMI, USB-C, atau layar nirkabel) yang menampilkan [view]. */
class ProjectorPresentation(context: Context, display: Display) : Presentation(context, display) {
    val view = ProjectorView(getContext())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(view)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Ukuran layar kedua (piksel), untuk menyiapkan gambar halaman setajam layarnya. */
    val size: Pair<Int, Int>
        get() = display.mode.let { it.physicalWidth to it.physicalHeight }
}

/** Layar kedua yang bisa dipakai presentasi (null = tidak ada); berubah saat kabel/cast disambung atau dilepas. */
@Composable
fun rememberPresentationDisplay(): Display? {
    val context = LocalContext.current
    val dm = remember { context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    var display by remember { mutableStateOf(dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()) }
    DisposableEffect(dm) {
        val listener = object : DisplayManager.DisplayListener {
            private fun refresh() { display = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull() }
            override fun onDisplayAdded(displayId: Int) = refresh()
            override fun onDisplayRemoved(displayId: Int) = refresh()
            override fun onDisplayChanged(displayId: Int) = refresh()
        }
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { dm.unregisterDisplayListener(listener) }
    }
    return display
}
