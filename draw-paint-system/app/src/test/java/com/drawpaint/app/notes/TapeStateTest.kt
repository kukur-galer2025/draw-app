package com.drawpaint.app.notes

import com.drawpaint.app.data.Tape
import com.drawpaint.app.data.TapeState
import com.drawpaint.app.data.Tapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TapeStateTest {
    private val t1 = Tape("t1", "p1", 1f, 2f, 30f, 40f, -1)

    @Test fun oldArrayFilesStillLoadAndCountAsUnsent() {
        val legacy = Tapes.toJson(listOf(t1))
        val s = Tapes.stateFromJson(legacy, legacyTime = 500)
        assertEquals(listOf("t1"), s.tapes.map { it.id })
        assertEquals(500L, s.updatedAt); assertEquals(0L, s.sentAt)
        // Array kosong lama tidak perlu dikirim.
        assertEquals(0L, Tapes.stateFromJson("[]", 500).updatedAt)
        assertEquals(listOf("t1"), Tapes.fromJson(legacy).map { it.id })
    }

    @Test fun saveBumpsTimeButKeepsSentMarker() {
        val f = File.createTempFile("tapes", ".json").also { it.delete() }
        Tapes.saveState(f, TapeState(listOf(t1), updatedAt = 1000, sentAt = 1000))
        Tapes.save(f, emptyList(), now = 900) // jam perangkat mundur: waktu tetap naik
        val s = Tapes.loadState(f)
        assertTrue(s.tapes.isEmpty())
        assertEquals(1001L, s.updatedAt); assertEquals(1000L, s.sentAt)
        assertEquals(emptyList<Tape>(), Tapes.load(f))
    }

    @Test fun parseMapsPagesAndSkipsUnknownOnes() {
        val json = org.json.JSONArray().put(Tapes.tapeJson(t1, "server-1")).put(Tapes.tapeJson(t1.copy(id = "t2"), "server-x"))
        val got = Tapes.parse(json) { if (it == "server-1") "lokal-1" else null }
        assertEquals(listOf("t1"), got.map { it.id })
        assertEquals("lokal-1", got[0].pageId)
    }
}
