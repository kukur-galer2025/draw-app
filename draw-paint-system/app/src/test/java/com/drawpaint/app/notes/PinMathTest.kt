package com.drawpaint.app.notes

import com.drawpaint.app.engine.PagePin
import com.drawpaint.app.engine.PinMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class PinMathTest {
    private fun view(zoom: Float, degrees: Float = 0f, mirror: Boolean = false): FloatArray {
        val r = Math.toRadians(degrees.toDouble()); val c = (cos(r) * zoom).toFloat(); val s = (sin(r) * zoom).toFloat()
        return if (mirror) floatArrayOf(-c, s, s, c) else floatArrayOf(c, s, -s, c)
    }

    private fun screen(m: FloatArray, dx: Float, dy: Float) = floatArrayOf(m[0] * dx + m[2] * dy, m[1] * dx + m[3] * dy)

    @Test
    fun bubbleKeepsItsPlaceOnScreenForAnyZoomTurnAndMirror() {
        for (zoom in listOf(0.2f, 1f, 4f)) for (turn in listOf(0f, 37f, 180f)) for (mirror in listOf(false, true)) {
            val m = view(zoom, turn, mirror)
            val at = PinMath.away(m, 500f, 900f, 15f, -15f)!!
            assertArrayEquals(floatArrayOf(15f, -15f), screen(m, at[0] - 500f, at[1] - 900f), 0.01f)
        }
        assertNull(PinMath.away(floatArrayOf(1f, 0f, 2f, 0f), 0f, 0f, 1f, 1f))
    }

    @Test
    fun tapFindsTheNearestBubbleNotTheAnchorPoint() {
        val m = view(0.5f)
        val pins = listOf(PagePin(100f, 100f), PagePin(200f, 100f), PagePin(1000f, 1000f, done = true))
        // Gelembung 30 px: tengahnya 15 px ke kanan atas dari titiknya, jadi 30 satuan dokumen pada zoom 50%.
        assertEquals(0, PinMath.hit(m, pins, 130f, 70f, 30f, 24f))
        assertEquals(1, PinMath.hit(m, pins, 225f, 75f, 30f, 24f))
        assertEquals(-1, PinMath.hit(m, pins, 600f, 600f, 30f, 24f))
        assertEquals(2, PinMath.hit(m, pins, 1030f, 970f, 30f, 24f))
        assertEquals(-1, PinMath.hit(m, emptyList(), 0f, 0f, 30f, 24f))
    }
}
