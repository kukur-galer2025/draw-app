package com.drawpaint.app.engine

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import kotlin.concurrent.thread

/**
 * SurfaceView untuk [PaintEngine]. Mulai Android 14, laporan "selesai menggambar" ke SurfaceView bisa menunggu
 * transaksi sistem yang tidak pernah datang kalau ukuran berubah dua kali berdekatan (layar terbagi, rotasi cepat).
 * GLFrontBufferedRenderer melapor dari thread GL, sehingga thread itu macet: kanvas hitam dan semua perintah
 * berikutnya, termasuk menyimpan, tidak pernah jalan. Di sini laporannya dikirim dari thread lain.
 */
@SuppressLint("ViewConstructor")
class CanvasSurfaceView(context: Context) : SurfaceView(context) {
    init {
        // Memegang fokus keyboard supaya tombol pertama yang ditekan tidak menyorot tombol "Kembali".
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    /** Ambil fokus keyboard, kecuali sedang ada yang mengetik. */
    fun takeFocus() {
        if (!isFocused && rootView.findFocus()?.onCheckIsTextEditor() != true) requestFocus()
    }

    // null hanya selama konstruktor SurfaceView memanggil getHolder().
    private var safe: SurfaceHolder? = null

    override fun getHolder(): SurfaceHolder {
        val real = super.getHolder()
        return safe ?: DetachedRedrawHolder(real) { done -> thread(isDaemon = true, name = "RedrawDone") { report(done) } }.also { safe = it }
    }

    /**
     * Pada kondisi yang sama, transaksinya juga bisa datang kosong dan SurfaceView melempar NullPointerException.
     * Laporan ini hanya menyelaraskan animasi jendela (sistem lanjut sendiri setelah 1 detik), jadi cukup dicatat.
     */
    private fun report(done: Runnable) {
        try { done.run() } catch (e: RuntimeException) { Log.w("CanvasSurfaceView", "laporan selesai menggambar gagal", e) }
    }
}

/** Meneruskan semuanya ke [real], tapi `drawingFinished` dijalankan lewat [reporter]. */
internal class DetachedRedrawHolder(private val real: SurfaceHolder, private val reporter: Executor) : SurfaceHolder by real {
    private val wrapped = ConcurrentHashMap<SurfaceHolder.Callback, SurfaceHolder.Callback>()

    override fun addCallback(callback: SurfaceHolder.Callback) {
        val cb = if (callback is SurfaceHolder.Callback2) wrapped.getOrPut(callback) { Detached(callback) } else callback
        real.addCallback(cb)
    }

    override fun removeCallback(callback: SurfaceHolder.Callback) = real.removeCallback(wrapped.remove(callback) ?: callback)

    private inner class Detached(private val cb: SurfaceHolder.Callback2) : SurfaceHolder.Callback2 by cb {
        // Ditulis sendiri: delegasi Kotlin tidak meneruskan metode default Java.
        override fun surfaceRedrawNeededAsync(holder: SurfaceHolder, drawingFinished: Runnable) =
            cb.surfaceRedrawNeededAsync(holder) { reporter.execute(drawingFinished) }
    }
}
