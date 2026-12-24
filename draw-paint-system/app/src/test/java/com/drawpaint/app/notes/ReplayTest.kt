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
}
