package com.drawpaint.app.notes

import com.drawpaint.app.data.BookBoard
import com.drawpaint.app.data.DocBoard
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.engine.BoardFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocBoardTest {
    private val mm = PaperSpec.board().pxPerMm
    private fun slides(n: Int, w: Float = 254f, h: Float = 142.9f) = List(n) { DocBoard.Sheet("g$it", w, h) }

    @Test fun oneSlideKeepsItsRealSizeInTheMiddle() {
        val p = DocBoard.placed(slides(1), mm).single()
        assertEquals("g0", p.thing.image)
        assertEquals(254f * mm, p.thing.width, 0.5f)
        assertEquals(142.9f * mm, p.thing.height, 0.5f)
        assertEquals(BoardFrame.SIDE / 2f, p.x + p.thing.width / 2, 1f)
        assertEquals(BoardFrame.SIDE / 2f, p.y + p.thing.height / 2, 1f)
    }

    @Test fun picturesAreFreeToMove() = assertTrue(DocBoard.placed(slides(5), mm).none { it.thing.locked })

    @Test fun fullBoardFitsInReadingOrderWithoutOverlap() {
        for (all in listOf(slides(DocBoard.PER_BOARD), slides(DocBoard.PER_BOARD, 210f, 297f), slides(3) + slides(2, 210f, 297f) + slides(4))) {
            val p = DocBoard.placed(all, mm)
            assertEquals(all.map { it.picture }, p.map { it.thing.image })
            p.forEach { assertTrue(it.x >= 0 && it.y >= 0 && it.x + it.thing.width <= BoardFrame.SIDE && it.y + it.thing.height <= BoardFrame.SIDE) }
            for (i in p.indices) for (j in 0 until i) {
                val a = p[i]; val b = p[j]
                assertTrue("$i menimpa $j", a.x >= b.x + b.thing.width || b.x >= a.x + a.thing.width || a.y >= b.y + b.thing.height || b.y >= a.y + a.thing.height)
                assertTrue("$i sebelum $j", a.y > b.y + 0.5f || a.y >= b.y - 0.5f && a.x > b.x)
            }
        }
    }

    @Test fun slidesFillAWideScreen() {
        fun columns(n: Int) = DocBoard.placed(slides(n), mm).map { it.x }.distinct().size
        assertEquals(3, columns(7))
        assertEquals(2, columns(4))
    }

    @Test fun sheetsAreAsFarApartAsPromised() {
        val (a, b) = DocBoard.placed(slides(2), mm)
        assertEquals(BookBoard.SPACE * mm, b.y - a.y - a.thing.height, 0.5f)
    }
}
