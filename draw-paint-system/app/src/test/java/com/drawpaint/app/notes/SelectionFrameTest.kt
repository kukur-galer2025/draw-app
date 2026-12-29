package com.drawpaint.app.notes

import com.drawpaint.app.engine.FrameMath
import com.drawpaint.app.engine.Stacking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** Kotak di sekeliling yang terpilih: apa yang dipegang, dan seberapa jauh isinya ikut berubah. */
class SelectionFrameTest {
    private val box = FrameMath.corners(floatArrayOf(100f, 200f, 300f, 260f))

    private fun turned(q: FloatArray, deg: Float): FloatArray {
        val c = FrameMath.center(q); val a = Math.toRadians(deg.toDouble())
        return FloatArray(q.size) { i ->
            val x = q[i / 2 * 2] - c[0]; val y = q[i / 2 * 2 + 1] - c[1]
            if (i % 2 == 0) (c[0] + x * cos(a) - y * sin(a)).toFloat() else (c[1] + x * sin(a) + y * cos(a)).toFloat()
        }
    }

    @Test fun everyPartOfTheFrameCanBeGrabbed() {
        val knob = FrameMath.knob(box, 30f, below = false)
        assertArrayEquals(floatArrayOf(200f, 200f, 200f, 170f), knob, 0.01f)
        for (i in 0 until 4) assertEquals(i, FrameMath.grip(box[i * 2] + 3f, box[i * 2 + 1] - 3f, box, knob, 20f))
        assertEquals(FrameMath.KNOB, FrameMath.grip(203f, 168f, box, knob, 20f))
        assertEquals(FrameMath.INSIDE, FrameMath.grip(200f, 230f, box, knob, 20f))
        assertEquals(FrameMath.NONE, FrameMath.grip(400f, 230f, box, knob, 20f))
    }

    @Test fun aTinySelectionCanStillBeMoved() {
        val dot = FrameMath.corners(floatArrayOf(100f, 100f, 112f, 112f))
        assertEquals(FrameMath.INSIDE, FrameMath.grip(106f, 106f, dot, null, 24f))
        // Dari luar, sudutnya tetap mudah dipegang.
        assertEquals(2, FrameMath.grip(122f, 122f, dot, null, 24f))
    }

    @Test fun theMiddleOfALowBoxAlwaysMovesIt() {
        val low = FrameMath.corners(floatArrayOf(0f, 0f, 240f, 86f))
        // Titik tengah kotak berjarak 43 dari pegangan atasnya, dan pegangannya sendiri berjangkauan 48.
        assertEquals(86f / 3f, FrameMath.gripReach(120f, 43f, low, 48f), 0.01f)
        assertEquals(48f, FrameMath.gripReach(120f, -10f, low, 48f), 0.01f)
    }

    @Test fun insideFollowsATurnedOrMirroredFrame() {
        val q = turned(box, 90f)
        assertTrue(FrameMath.inside(200f, 310f, q))
        assertFalse(FrameMath.inside(290f, 230f, q))
        val mirrored = floatArrayOf(300f, 200f, 100f, 200f, 100f, 260f, 300f, 260f)
        assertTrue(FrameMath.inside(110f, 210f, mirrored))
    }

    @Test fun theKnobMovesToTheOtherSideOfATurnedFrame() {
        val q = turned(box, 180f)
        // Tepi "atas" kotak sekarang di bawah, tombolnya ikut.
        assertArrayEquals(floatArrayOf(200f, 260f, 200f, 290f), FrameMath.knob(q, 30f, below = false), 0.01f)
        assertArrayEquals(floatArrayOf(200f, 200f, 200f, 170f), FrameMath.knob(q, 30f, below = true), 0.01f)
    }

    @Test fun pullingACornerScalesAgainstTheOppositeOne() {
        // Sudut kanan bawah ditarik dua kali lebih jauh dari sudut kiri atas.
        assertEquals(2f, FrameMath.scale(box, 2, 300f, 260f, 500f, 320f, 10f, 5000f), 0.001f)
        assertEquals(0.5f, FrameMath.scale(box, 2, 300f, 260f, 200f, 230f, 10f, 5000f), 0.001f)
        // Ditarik melewati sudut seberang: berhenti di ukuran terkecil, tidak terbalik.
        assertEquals(10f / 200f, FrameMath.scale(box, 2, 300f, 260f, 0f, 100f, 10f, 5000f), 0.001f)
        assertEquals(5f, FrameMath.scale(box, 2, 300f, 260f, 9000f, 9000f, 10f, 1000f), 0.001f)
        // Yang sudah lebih kecil dari batas tidak dipaksa membesar.
        assertEquals(1f, FrameMath.scale(box, 0, 100f, 200f, 100f, 200f, 900f, 5000f), 0.001f)
    }

    @Test fun turningSnapsToStraightAngles() {
        val c = FrameMath.center(box)
        fun at(deg: Double) = floatArrayOf(c[0] + (60 * sin(Math.toRadians(deg))).toFloat(), c[1] - (60 * cos(Math.toRadians(deg))).toFloat())
        val top = at(0.0)
        fun turn(q: FloatArray, deg: Double) = at(deg).let { FrameMath.turn(q, top[0], top[1], it[0], it[1]) }
        assertEquals(20f, turn(box, 20.0), 0.01f)
        assertEquals(90f, turn(box, 88.0), 0.01f)
        assertEquals(0f, turn(box, 2.0), 0.01f)
        // Yang sudah miring 7 derajat bisa ditegakkan lagi persis.
        assertEquals(-7f, turn(turned(box, 7f), -6.0), 0.01f)
    }

    @Test fun whatIsMovedNeverLeavesThePage() {
        val away = FrameMath.corners(floatArrayOf(-400f, 1900f, -200f, 2100f))
        assertArrayEquals(floatArrayOf(300f, -200f), FrameMath.keepInside(away, 1000f, 1800f), 0.01f)
        assertArrayEquals(floatArrayOf(0f, 0f), FrameMath.keepInside(box, 1000f, 1800f), 0.01f)
    }

    /** Kertas, stabilo, gambar, tinta, gambar: satu langkah melewati gambar atau tinta, bukan stabilo. */
    @Test
    fun stackingStepsOverWhatIsVisible() {
        val counts = listOf(false, false, true, true, true)
        assertEquals(3, Stacking.UP.target(counts, 2, 1))
        assertEquals(4, Stacking.UP.target(counts, 4, 1))
        assertEquals(1, Stacking.DOWN.target(counts, 2, 1))
        assertEquals(3, Stacking.DOWN.target(counts, 4, 1))
        assertEquals(4, Stacking.TOP.target(counts, 1, 1))
        assertEquals(1, Stacking.BOTTOM.target(counts, 4, 1))
    }
}
