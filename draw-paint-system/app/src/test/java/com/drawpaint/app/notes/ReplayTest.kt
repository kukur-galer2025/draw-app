package com.drawpaint.app.notes

import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Replay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayTest {
    private fun mark(t: Long, page: String, rec: String = "r1") = AudioMark(rec, t, page, 0f, 0f, 10f, 10f)

    private val marks = listOf(
        mark(1_000, "p1"), mark(2_500, "p1"), mark(9_000, "p2"), mark(9_500, "p2"), mark(4_000, "p1", rec = "r2"),
    )

    @Test fun currentIsTheLatestWritingAlreadyReached() {
        assertNull(Replay.current(marks, "r1", 500))
        assertEquals(2_500L, Replay.current(marks, "r1", 5_000)?.timeMs)
        assertEquals("p2", Replay.current(marks, "r1", 9_200)?.pageId)
        assertEquals(4_000L, Replay.current(marks, "r2", 60_000)?.timeMs)
    }

    @Test fun activeIsRecentWritingOnThisPageOnly() {
        assertEquals(listOf(1_000L, 2_500L), Replay.active(marks, "r1", "p1", 3_000).map { it.timeMs })
        assertEquals(listOf(2_500L), Replay.active(marks, "r1", "p1", 4_200).map { it.timeMs })
        assertEquals(emptyList<Long>(), Replay.active(marks, "r1", "p1", 9_600).map { it.timeMs })
        assertEquals(listOf(9_000L, 9_500L), Replay.active(marks, "r1", "p2", 9_600).map { it.timeMs })
    }

    private fun words(vararg boxes: List<Int>) = Replay.words(boxes.map { b -> FloatArray(4) { b[it].toFloat() } }).map { w -> w.map { it.toInt() } }.sortedBy { it[1] * 1000 + it[0] }

    @Test fun lettersOnOneLineBecomeOneHighlight() {
        // Empat huruf, spasi antarkata, lalu dua huruf lagi di baris yang sama.
        assertEquals(listOf(listOf(0, 100, 190, 145)),
            words(listOf(0, 110, 20, 140), listOf(26, 100, 40, 140), listOf(46, 112, 70, 141), listOf(76, 110, 96, 140), listOf(125, 110, 150, 145), listOf(156, 111, 190, 140)))
    }

    @Test fun linesAndFarApartWordsStaySeparate() {
        assertEquals(listOf(listOf(0, 100, 60, 140), listOf(200, 100, 260, 140), listOf(0, 150, 60, 190)),
            words(listOf(0, 100, 60, 140), listOf(200, 100, 260, 140), listOf(0, 150, 60, 190)))
    }

    @Test fun dotsAndCommasFollowTheNearestWord() {
        // Titik huruf i di atas batangnya, dan koma di bawah garis yang lebih dekat ke barisnya sendiri daripada baris berikutnya.
        assertEquals(listOf(listOf(0, 92, 66, 148), listOf(0, 164, 60, 200)),
            words(listOf(0, 104, 60, 140), listOf(30, 92, 34, 96), listOf(62, 136, 66, 148), listOf(0, 164, 60, 200)))
    }

    @Test fun wordsLeavesTheInputUntouched() {
        val a = floatArrayOf(0f, 0f, 10f, 10f)
        Replay.words(listOf(a, floatArrayOf(12f, 0f, 20f, 10f)))
        assertEquals(10f, a[2], 0f)
        assertEquals(emptyList<FloatArray>(), Replay.words(emptyList()))
    }
}
