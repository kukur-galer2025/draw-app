package com.drawpaint.app.notes

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import com.drawpaint.app.engine.InkClip
import com.drawpaint.app.engine.Mesh
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkClipTest {
    private fun stroke(size: Float, vararg xy: Float) = VectorStroke(
        BrushPresets.notePen.copy(size = size),
        FloatArray(xy.size / 2 * 5) { i -> when (i % 5) { 0 -> xy[i / 5 * 2]; 1 -> xy[i / 5 * 2 + 1]; 2 -> 1f; else -> 0f } }, 7L, false,
    )

    private fun clip(pxPerMm: Float?, vararg s: VectorStroke) = InkClip(mapOf("Tinta" to s.toList()), null, floatArrayOf(100f, 200f, 300f, 260f), pxPerMm)

    @Test fun keepsPhysicalSizeOnAPageWithAnotherResolution() {
        val placed = clip(6f, stroke(4f, 100f, 200f, 300f, 260f)).place(12f, 2480, 3508, 1000f, 1000f)
        // 200×60 px di 6 px/mm = 400×120 px di 12 px/mm, berpusat di (1000, 1000).
        assertEquals(listOf(800f, 940f, 1200f, 1060f), placed.bounds.toList())
        val s = placed.strokes.getValue("Tinta").single()
        assertEquals(8f, s.brush.size, 1e-3f)
        assertEquals(800f, s.points[0], 1e-3f); assertEquals(940f, s.points[1], 1e-3f)
        assertEquals(1200f, s.points[5], 1e-3f); assertEquals(1060f, s.points[6], 1e-3f)
        assertEquals(1f, s.points[2], 0f) // tekanan tidak ikut berubah
    }

    @Test fun staysInsideThePageAndShrinksWhenTooWide() {
        val near = clip(6f).place(6f, 1000, 1000, 0f, 990f)
        assertEquals(listOf(0f, 940f, 200f, 1000f), near.bounds.toList())
        val small = clip(6f).place(6f, 100, 400, 50f, 200f)
        assertEquals(95f, small.bounds[2] - small.bounds[0], 1e-3f)
        assertTrue(small.bounds[0] >= 0f && small.bounds[2] <= 100f)
        // Karya tidak punya ukuran kertas: ukuran piksel dipertahankan.
        assertEquals(1f, clip(null).scaleFor(6f, 5000, 5000), 0f)
    }

    @Test fun boundsCoverEveryStrokeIncludingItsWidth() {
        assertNull(InkClip.boundsOf(emptyList()))
        val b = InkClip.boundsOf(listOf(stroke(10f, 50f, 50f), stroke(10f, 90f, 20f)))!!
        assertTrue(b[0] <= 45f && b[1] <= 15f && b[2] >= 95f && b[3] >= 55f)
    }

    @Test fun flatTipsTurnWithTheirStrokes() {
        val box = floatArrayOf(0f, 0f, 200f, 100f)
        val quarter = Mesh.fromCorners(box, floatArrayOf(150f, -50f, 150f, 150f, 50f, 150f, 50f, -50f), 12)
        val mirror = Mesh.fromCorners(box, floatArrayOf(200f, 0f, 0f, 0f, 0f, 100f, 200f, 100f), 1)
        fun turned(b: BrushSettings, m: Mesh, expected: Float) {
            val off = kotlin.math.abs(b.turned(m::turn).angle - expected) % 180f
            assertTrue("sudut ${b.turned(m::turn).angle}, seharusnya $expected", off < 0.1f || off > 179.9f)
        }
        turned(BrushPresets.highlighter, quarter, 0f) // tegak menjadi mendatar: garisnya tetap tebal setelah diputar
        turned(BrushPresets.highlighter, mirror, 90f)
        turned(BrushPresets.highlighter.copy(angle = 45f), mirror, 135f)
        turned(BrushPresets.highlighter.copy(angle = 45f), Mesh.identity(box, 1), 45f)
        // Ujung bulat tidak punya arah.
        assertEquals(BrushPresets.notePen, BrushPresets.notePen.turned(quarter::turn))
    }

    @Test fun rotatingDoesNotThickenStrokes() {
        // Kotak 200×20 diputar 45°: kotak luarnya jauh lebih besar, tapi skala goresannya tetap 1.
        val c = kotlin.math.sqrt(0.5f)
        fun rot(x: Float, y: Float) = listOf((x - y) * c, (x + y) * c)
        val pts = (rot(0f, 0f) + rot(200f, 0f) + rot(0f, 20f) + rot(200f, 20f)).toFloatArray()
        assertEquals(1f, Mesh(1, 1, floatArrayOf(0f, 0f, 200f, 20f), pts).areaScale(), 1e-3f)
    }
}
