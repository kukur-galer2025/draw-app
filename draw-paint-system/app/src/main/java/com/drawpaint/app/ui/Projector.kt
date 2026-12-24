package com.drawpaint.app.ui

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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

/** Layar proyektor/HDMI: halaman penuh di atas latar hitam dan jejak laser dari tablet. */
class ProjectorView(context: Context) : View(context) {
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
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
            dot.color = c.color or 0xFF000000.toInt()
            canvas.drawRect(a[0], a[1], b[0], b[1], dot)
        }
        val pts = laser
        if (pts.isEmpty()) return
        val unit = min(width, height) / 400f
        line.strokeWidth = 4f * unit
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]
            if (b.at - a.at > LASER_GAP_MS) continue
            line.color = withAlpha(laserColor, laserAlpha(now, b.at) * 0.6f)
            val p = fit.fromPage(a.x, a.y); val q = fit.fromPage(b.x, b.y)
            canvas.drawLine(p[0], p[1], q[0], q[1], line)
        }
        val head = pts.last()
        if (now - head.at < LASER_FADE_MS) {
            val c = fit.fromPage(head.x, head.y)
            dot.color = withAlpha(laserColor, 0.25f); canvas.drawCircle(c[0], c[1], 12f * unit, dot)
            dot.color = laserColor; canvas.drawCircle(c[0], c[1], 5f * unit, dot)
            dot.color = withAlpha(0xFFFFFFFF.toInt(), 0.85f); canvas.drawCircle(c[0], c[1], 1.8f * unit, dot)
        }
    }

    private fun withAlpha(color: Int, a: Float) = (color and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)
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
