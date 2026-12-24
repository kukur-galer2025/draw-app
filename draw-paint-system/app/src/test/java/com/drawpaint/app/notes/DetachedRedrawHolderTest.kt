package com.drawpaint.app.notes

import android.view.SurfaceHolder
import com.drawpaint.app.engine.DetachedRedrawHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class DetachedRedrawHolderTest {
    private val added = mutableListOf<SurfaceHolder.Callback>()
    private val real = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SurfaceHolder::class.java)) { _, m, args ->
        when (m.name) {
            "addCallback" -> { added += args[0] as SurfaceHolder.Callback; null }
            "removeCallback" -> { added -= args[0] as SurfaceHolder.Callback; null }
            else -> null
        }
    } as SurfaceHolder

    /** Laporan selesai menggambar bisa menunggu selamanya, jadi tidak boleh jalan di thread yang menggambar. */
    @Test fun finishedReportNeverRunsOnTheDrawingThread() {
        val queued = mutableListOf<Runnable>()
        val holder = DetachedRedrawHolder(real) { queued += it }
        val log = mutableListOf<String>()
        val renderer = object : SurfaceHolder.Callback2 {
            override fun surfaceCreated(h: SurfaceHolder) { log += "created" }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) { log += "changed $w" }
            override fun surfaceDestroyed(h: SurfaceHolder) { log += "destroyed" }
            override fun surfaceRedrawNeeded(h: SurfaceHolder) { log += "sync" }
            override fun surfaceRedrawNeededAsync(h: SurfaceHolder, done: Runnable) { log += "draw"; done.run(); log += "next" }
        }
        holder.addCallback(renderer)
        val cb = added.single() as SurfaceHolder.Callback2
        cb.surfaceCreated(real); cb.surfaceChanged(real, 0, 5, 6)
        cb.surfaceRedrawNeededAsync(real) { log += "reported" }
        assertEquals(listOf("created", "changed 5", "draw", "next"), log)
        queued.single().run()
        assertEquals("reported", log.last())
        holder.removeCallback(renderer)
        assertTrue(added.isEmpty())
    }
}
