package com.drawpaint.app.notes

import com.drawpaint.app.engine.CropMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropMathTest {
    private val w = 400f; private val h = 300f

    @Test fun fitsTheRatioInTheMiddle() {
        assertArrayEquals(floatArrayOf(0f, 0f, 400f, 300f), CropMath.fit(w, h, null), 0.01f)
        assertArrayEquals(floatArrayOf(50f, 0f, 350f, 300f), CropMath.fit(w, h, 1f), 0.01f)
        assertArrayEquals(floatArrayOf(0f, 37.5f, 400f, 262.5f), CropMath.fit(w, h, 16f / 9), 0.01f)
    }

    @Test fun findsCornersBeforeEdgesAndTheInside() {
        val r = floatArrayOf(100f, 100f, 300f, 200f)
        assertEquals(0, CropMath.handleAt(r, 105f, 96f, 20f, edges = true))
        assertEquals(2, CropMath.handleAt(r, 300f, 200f, 20f, edges = true))
        assertEquals(5, CropMath.handleAt(r, 200f, 104f, 20f, edges = true))
        assertEquals("tanpa pegangan sisi", CropMath.MOVE, CropMath.handleAt(r, 200f, 104f, 20f, edges = false))
        assertEquals(8, CropMath.handleAt(r, 96f, 150f, 20f, edges = true))
        assertEquals(-1, CropMath.handleAt(r, 20f, 20f, 20f, edges = true))
    }

    @Test fun staysInsideThePictureWhateverIsDragged() {
        for (ratio in listOf(null, 1f, 3f / 4, 16f / 9)) for (handle in 0..8) for (dx in listOf(-900f, -40f, 0f, 55f, 900f)) for (dy in listOf(-900f, -25f, 0f, 70f, 900f)) {
            val r = CropMath.drag(CropMath.fit(w, h, ratio).let { floatArrayOf(it[0] + 20, it[1] + 20 / (ratio ?: 1f), it[2] - 20, it[3] - 20 / (ratio ?: 1f)) }, handle, dx, dy, w, h, ratio)
            val name = "r=$ratio h=$handle d=$dx,$dy -> ${r.joinToString()}"
            assertTrue(name, r[0] >= -0.01f && r[1] >= -0.01f && r[2] <= w + 0.01f && r[3] <= h + 0.01f)
            assertTrue(name, r[2] - r[0] >= 8f && r[3] - r[1] >= 8f)
            if (ratio != null && handle in 0..4) assertEquals(name, ratio, (r[2] - r[0]) / (r[3] - r[1]), 0.02f)
        }
    }

    @Test fun theOppositeCornerStaysPut() {
        val start = floatArrayOf(100f, 100f, 200f, 200f)
        assertArrayEquals(floatArrayOf(100f, 100f, 250f, 250f), CropMath.drag(start, 2, 50f, 10f, w, h, 1f), 0.01f)
        assertArrayEquals(floatArrayOf(80f, 110f, 200f, 200f), CropMath.drag(start, 0, -20f, 10f, w, h, null), 0.01f)
        assertArrayEquals("sisi hanya satu arah", floatArrayOf(100f, 100f, 230f, 200f), CropMath.drag(start, 6, 30f, 99f, w, h, null), 0.01f)
    }
}
