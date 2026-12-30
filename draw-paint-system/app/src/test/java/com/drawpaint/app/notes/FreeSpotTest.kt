package com.drawpaint.app.notes

import com.drawpaint.app.data.FreeSpot
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class FreeSpotTest {
    private val page = floatArrayOf(0f, 0f, 1000f, 1000f)
    private fun box(l: Int, t: Int, r: Int, b: Int) = floatArrayOf(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
    private fun at(area: FloatArray, vararg taken: FloatArray) = FreeSpot.near(area, 200f, 50f, taken.toList() + area, page, 10f)

    @Test fun besideItWhenThereIsRoom() = assertArrayEquals(floatArrayOf(410f, 100f), at(box(100, 100, 400, 200)), 0f)

    @Test fun belowWhenTheRightIsTaken() = assertArrayEquals(floatArrayOf(100f, 210f), at(box(100, 100, 400, 200), box(420, 100, 800, 200)), 0f)

    @Test fun belowWhenThePageEnds() = assertArrayEquals(floatArrayOf(800f, 210f), at(box(850, 100, 990, 200)), 0f)

    @Test fun pastTheWholeRowInACrowdedBoard() =
        assertArrayEquals(floatArrayOf(710f, 300f), at(box(300, 300, 480, 400), box(100, 300, 290, 400), box(490, 300, 700, 400), box(300, 100, 480, 290), box(300, 410, 480, 500)), 0f)

    @Test fun neverOffThePage() = assertArrayEquals(floatArrayOf(0f, 950f), at(box(0, 0, 1000, 1000)), 0f)
}
