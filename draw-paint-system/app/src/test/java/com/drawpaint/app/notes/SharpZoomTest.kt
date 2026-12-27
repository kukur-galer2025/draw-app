package com.drawpaint.app.notes

import com.drawpaint.app.data.NotebookStore
import com.drawpaint.app.engine.BlendMode
import com.drawpaint.app.engine.LayerType
import com.drawpaint.app.engine.SharpZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharpZoomTest {
    /** Dokumen -> layar (zoom [s], geser [px], [py]) lalu layar -> NDC untuk layar [w] x [h] (y ke bawah). */
    private fun mvp(s: Float, px: Float, py: Float, w: Float, h: Float): FloatArray {
        val m = FloatArray(16)
        m[0] = 2f * s / w; m[5] = -2f * s / h
        m[12] = 2f * px / w - 1f; m[13] = 1f - 2f * py / h
        m[10] = 1f; m[15] = 1f
        return m
    }

    @Test fun visibleRectMatchesTheScreenWindow() {
        // Zoom 2x, halaman digeser (-1000, -500): layar 2000x1200 melihat dokumen x 500..1500, y 250..850.
        val m = mvp(2f, -1000f, -500f, 2000f, 1200f)
        val r = FloatArray(4)
        assertTrue(SharpZoom.visibleRect(m, r))
        assertEquals(500f, r[0], 0.01f); assertEquals(250f, r[1], 0.01f)
        assertEquals(1500f, r[2], 0.01f); assertEquals(850f, r[3], 0.01f)
        // Skala dihitung dari matriks dokumen -> piksel layar (zoom 2x).
        val docToScreen = FloatArray(16).also { it[0] = 2f; it[5] = 2f; it[12] = -1000f; it[13] = -500f; it[10] = 1f; it[15] = 1f }
        assertEquals(2f, SharpZoom.scale(docToScreen), 1e-4f)
    }

    @Test fun rotatedViewStillCoversTheScreenAndScaleIgnoresRotation() {
        val s = 3f; val c = kotlin.math.cos(0.5f) * s; val sn = kotlin.math.sin(0.5f) * s
        val m = FloatArray(16).also { it[0] = c / 500f; it[1] = sn / 500f; it[4] = -sn / 500f; it[5] = c / 500f; it[10] = 1f; it[15] = 1f }
        assertEquals(3f / 500f, SharpZoom.scale(m), 1e-6f)
        val r = FloatArray(4)
        assertTrue(SharpZoom.visibleRect(m, r))
        assertTrue(r[0] < 0f && r[2] > 0f && r[1] < 0f && r[3] > 0f)
    }

    @Test fun singularMatrixAndIntersections() {
        assertFalse(SharpZoom.visibleRect(FloatArray(16), FloatArray(4)))
        val view = floatArrayOf(100f, 100f, 200f, 200f)
        assertTrue(SharpZoom.intersects(floatArrayOf(190f, 50f, 300f, 120f), view))
        assertFalse(SharpZoom.intersects(floatArrayOf(201f, 100f, 300f, 200f), view))
    }

    @Test fun onlySimpleBlendsAreDrawnStraightToTheScreen() {
        assertTrue(SharpZoom.screenBlendable(LayerType.VECTOR, BlendMode.MULTIPLY, clip = false, masked = false))
        assertTrue(SharpZoom.screenBlendable(LayerType.IMAGE, BlendMode.NORMAL, clip = false, masked = false))
        assertTrue(SharpZoom.screenBlendable(LayerType.VECTOR, BlendMode.SCREEN, clip = false, masked = false))
        assertFalse(SharpZoom.screenBlendable(LayerType.RASTER, BlendMode.OVERLAY, clip = false, masked = false))
        assertFalse(SharpZoom.screenBlendable(LayerType.VECTOR, BlendMode.NORMAL, clip = true, masked = false))
        assertFalse(SharpZoom.screenBlendable(LayerType.VECTOR, BlendMode.NORMAL, clip = false, masked = true))
        assertFalse(SharpZoom.screenBlendable(LayerType.ADJUST, BlendMode.NORMAL, clip = false, masked = false))
    }

    @Test fun newNotePagesKeepHighlighterAndInkAsVectors() {
        val layers = NotebookStore.writingLayers(4, 4, blackPaper = false, vector = true)
        assertEquals(listOf(NotebookStore.HIGHLIGHT_LAYER, NotebookStore.INK_LAYER), layers.map { it.name })
        assertTrue(layers.all { it.type == LayerType.VECTOR })
        assertEquals(BlendMode.MULTIPLY, layers[0].blend)
        assertEquals(BlendMode.SCREEN, NotebookStore.writingLayers(4, 4, blackPaper = true, vector = true)[0].blend)
        assertTrue(NotebookStore.writingLayers(4, 4, blackPaper = false, vector = false).all { it.type == LayerType.RASTER })
    }

    @Test
    fun screenTopMapsToTheFirstBufferRow() {
        val m = FloatArray(16)
        SharpZoom.screenProjection(m, 200, 100)
        fun y(py: Float) = m[5] * py + m[13]
        fun x(px: Float) = m[0] * px + m[12]
        // Tepi atas layar = NDC -1 (baris 0 buffer); kalau tertukar, seluruh halaman tampil terbalik.
        assertEquals(-1f, y(0f), 1e-6f)
        assertEquals(1f, y(100f), 1e-6f)
        assertEquals(-1f, x(0f), 1e-6f)
        assertEquals(1f, x(200f), 1e-6f)
    }

    @Test fun redrawnPaperCoversMoreThanTheScreenWithinItsBudget() {
        // Terlihat 400×300 px halaman pada zoom 2 = 800×600 px layar; boleh sampai 1,44 juta px.
        val box = SharpZoom.spread(floatArrayOf(300f, 500f, 700f, 800f), 1000f, 1400f, 2f, 1_440_000f, 4096f)
        assertEquals("diperlebar sampai selebar halaman dulu", 0f, box[0], 0.01f); assertEquals(1000f, box[2], 0.01f)
        assertTrue("yang terlihat selalu tercakup", box[1] <= 500f && box[3] >= 800f)
        assertTrue((box[2] - box[0]) * 2f * (box[3] - box[1]) * 2f <= 1_440_000f + 1f)
        val corner = SharpZoom.spread(floatArrayOf(0f, 0f, 400f, 300f), 1000f, 1400f, 2f, 960_000f, 4096f)
        assertEquals("tidak keluar dari halaman", 0f, corner[1], 0.01f)
        val side = SharpZoom.spread(floatArrayOf(300f, 500f, 700f, 800f), 1000f, 1400f, 2f, 1e9f, 1500f)
        assertTrue((side[2] - side[0]) * 2f <= 1500.1f && (side[3] - side[1]) * 2f <= 1500.1f)
    }

    @Test fun redrawnPaperLandsOnWholePixels() {
        fun view(s: Float, x: Float, y: Float) = FloatArray(16).also { it[0] = s; it[5] = s; it[12] = x; it[13] = y; it[10] = 1f; it[15] = 1f }
        val m = view(2.5f, 10.3f, -7.8f)
        val d = SharpZoom.toPixel(m, 4f, 6f)!!
        val px = 2.5f * (4f + d[0]) + 10.3f; val py = 2.5f * (6f + d[1]) - 7.8f
        assertEquals(Math.round(px).toFloat(), px, 0.001f); assertEquals(Math.round(py).toFloat(), py, 0.001f)
        assertTrue("digeser paling banyak setengah piksel", kotlin.math.abs(d[0]) <= 0.2001f && kotlin.math.abs(d[1]) <= 0.2001f)
        // Diputar 90° tetap bisa; miring tidak.
        assertTrue(SharpZoom.toPixel(FloatArray(16).also { it[1] = 2f; it[4] = -2f; it[12] = 0.4f; it[13] = 0.4f }, 3f, 3f) != null)
        assertTrue(SharpZoom.toPixel(FloatArray(16).also { it[0] = 1.8f; it[1] = 0.6f; it[4] = -0.6f; it[5] = 1.8f }, 3f, 3f) == null)
    }
}
