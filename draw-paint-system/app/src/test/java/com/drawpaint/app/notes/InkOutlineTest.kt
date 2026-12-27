package com.drawpaint.app.notes

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.InkOutline
import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Tinta sebagai bidang vektor, untuk ekspor PDF. */
class InkOutlineTest {
    @Test fun pensAreSolidAndPencilsAreNot() {
        assertTrue(InkOutline.solid(BrushPresets.notePen))
        assertTrue(InkOutline.solid(BrushPresets.noteFineliner))
        assertFalse(InkOutline.solid(BrushPresets.notePencil))
    }

    @Test fun straightLinesKeepTwoPoints() {
        val line = FloatArray(300) { i -> when (i % 3) { 0 -> i / 3f; 1 -> 5f; else -> 2f } }
        assertArrayEquals(floatArrayOf(0f, 5f, 2f, 99f, 5f, 2f), InkOutline.thin(line, 0.1f), 0f)
    }

    @Test fun curvesAndThicknessStayWithinTolerance() {
        val n = 200
        val raw = FloatArray(n * 3) { i -> val a = i / 3 * 0.008f; when (i % 3) { 0 -> 300 * cos(a); 1 -> 300 * sin(a); else -> 2f + sin(a * 4) } }
        val thin = InkOutline.thin(raw, 0.1f)
        assertTrue("${thin.size / 3} titik", thin.size < raw.size / 2)
        for (i in 0 until n) {
            var best = Float.MAX_VALUE
            for (j in 0 until thin.size / 3 - 1) {
                val ax = thin[j * 3]; val ay = thin[j * 3 + 1]; val dx = thin[j * 3 + 3] - ax; val dy = thin[j * 3 + 4] - ay
                val t = (((raw[i * 3] - ax) * dx + (raw[i * 3 + 1] - ay) * dy) / (dx * dx + dy * dy)).coerceIn(0f, 1f)
                best = minOf(best, hypot(raw[i * 3] - ax - dx * t, raw[i * 3 + 1] - ay - dy * t))
            }
            assertTrue("titik $i meleset $best", best <= 0.101f)
        }
    }

    @Test fun sidesTouchBothCircles() {
        val q = InkOutline.link(0f, 0f, 5f, 40f, 30f, 2f)!!
        assertEquals(5f, hypot(q[0], q[1]), 1e-3f); assertEquals(5f, hypot(q[6], q[7]), 1e-3f)
        assertEquals(2f, hypot(q[2] - 40f, q[3] - 30f), 1e-3f); assertEquals(2f, hypot(q[4] - 40f, q[5] - 30f), 1e-3f)
        // Garis singgung tegak lurus jari-jarinya.
        assertEquals(0f, q[0] * (q[2] - q[0]) + q[1] * (q[3] - q[1]), 1e-2f)
        assertNull("yang besar menelan yang kecil", InkOutline.link(0f, 0f, 10f, 2f, 0f, 3f))
    }

    @Test fun sharpCornersAreRounded() {
        assertTrue(InkOutline.joint(floatArrayOf(0f, 0f, 3f, 10f, 0f, 3f, 10f, 10f, 3f), 1))
        assertFalse(InkOutline.joint(floatArrayOf(0f, 0f, 3f, 10f, 0f, 3f, 20f, 0f, 3f), 1))
    }

    @Test fun aDotStillHasAShape() {
        val dot = VectorStroke(BrushPresets.notePen, FloatArray(Stroke.POINT_STRIDE).also { it[0] = 50f; it[1] = 60f; it[2] = 0.5f }, 1)
        assertNotNull(InkOutline.of(dot))
    }
}
