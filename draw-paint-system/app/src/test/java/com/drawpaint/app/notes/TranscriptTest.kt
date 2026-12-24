package com.drawpaint.app.notes

import com.drawpaint.app.data.AudioChunk
import com.drawpaint.app.data.AudioMark
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.data.TranscriptChunker
import com.drawpaint.app.data.TranscriptSearch
import com.drawpaint.app.data.TranscriptSegment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {
    @Test
    fun splitCutsAtTheQuietestFrameAndSkipsSilence() {
        // 40 detik: suara, hening di detik 12, suara lagi, lalu 10 detik hening total.
        val rms = FloatArray(400) { i -> if (i >= 300) 0f else if (i == 120) 0.001f else 0.2f }
        val chunks = TranscriptChunker.split(rms, maxMs = 25_000, minMs = 8_000)
        assertEquals(12_000L, chunks[0].endMs)
        assertTrue(chunks.all { it.endMs - it.startMs <= 25_000 })
        assertEquals(40_000L, chunks.last().endMs)
        assertTrue(chunks.last().silent)
        assertTrue(!chunks[0].silent)
        // Bersambung tanpa celah.
        chunks.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun spreadDividesTimeByTextLength() {
        val segs = TranscriptChunker.spread(AudioChunk(10_000, 20_000, false), listOf("aaaa", " ", "aaaaaaaaaaaaaaaa"))
        assertEquals(2, segs.size)
        assertEquals(10_000L, segs[0].startMs)
        assertEquals(12_000L, segs[0].endMs)
        assertEquals(12_000L, segs[1].startMs)
        assertEquals(20_000L, segs[1].endMs)
    }

    @Test
    fun jsonRoundTripKeepsProgressAndServerShapeIsComplete() {
        val t = Transcript("id-ID", 123L, listOf(TranscriptSegment(0, 4000, "Turunan fungsi"), TranscriptSegment(4000, 9000, "aturan rantai")), 9000, false)
        val back = Transcript.fromJson(JSONObject(t.toJson().toString()))
        assertEquals(t.segments, back.segments)
        assertEquals(false, back.complete)
        assertEquals(9000L, back.doneMs)
        assertEquals("aturan rantai", back.at(5000)?.text)
        assertNull(back.at(9500))

        val server = JSONObject().put("language", "en-US").put("updated_at", 77L)
            .put("segments", Transcript.segmentsJson(t.segments))
        val s = Transcript.fromServer(server)!!
        assertTrue(s.complete)
        assertEquals(9000L, s.doneMs)
        assertNull(Transcript.fromServer(JSONObject()))
    }

    @Test
    fun editFixesOrRemovesASentenceAndAlwaysMovesTimeForward() {
        val t = Transcript("id-ID", 5_000, listOf(TranscriptSegment(0, 4000, "integral parcial"), TranscriptSegment(4000, 9000, "eh"), TranscriptSegment(9000, 12000, "selesai")), 12000, true)
        val fixed = t.edit(0, "  integral parsial ", now = 9_000)
        assertEquals("integral parsial", fixed.segments[0].text)
        assertEquals(0L, fixed.segments[0].startMs)
        assertEquals(9_000L, fixed.updatedAt)
        val removed = fixed.edit(1, " ", now = 1_000)
        assertEquals(listOf("integral parsial", "selesai"), removed.segments.map { it.text })
        // Jam perangkat mundur: tetap lebih baru dari versi sebelumnya supaya terkirim saat sinkron.
        assertEquals(9_001L, removed.updatedAt)
        assertEquals(removed, removed.edit(7, "x", 20_000))
    }

    @Test
    fun plainTextExportListsEachSentenceWithItsTime() {
        val t = Transcript("id-ID", 1, listOf(TranscriptSegment(5_000, 9_000, "limit kiri"), TranscriptSegment(3_725_000, 3_730_000, "selesai")), 3_730_000, true)
        assertEquals(
            "Transkrip: Kuliah 1\nDirekam: 23 Desember 2026 08.00\nBahasa: Indonesia\n\n[0:05] limit kiri\n[1:02:05] selesai\n",
            t.toText("Kuliah 1", "23 Desember 2026 08.00"),
        )
        assertEquals("Transkrip: K\nBahasa: English\n\n(Tidak ada ucapan yang dikenali.)\n", t.copy(language = "en-US", segments = emptyList()).toText("K", null))
        assertEquals("12:05", Transcript.clock(725_000))
    }

    @Test
    fun searchFindsSegmentsAndTheInkWrittenAtThatMoment() {
        val t = Transcript("id-ID", 1, listOf(TranscriptSegment(0, 5000, "Limit tak hingga"), TranscriptSegment(5000, 9000, "Integral parsial")), 9000, true)
        assertEquals(listOf("Integral parsial"), TranscriptSearch.matches(t, "integral").map { it.text })
        assertTrue(TranscriptSearch.matches(t, "x").isEmpty())

        val marks = listOf(
            AudioMark("r1", 1000, "p1", 0f, 0f, 1f, 1f),
            AudioMark("r1", 6000, "p2", 0f, 0f, 1f, 1f),
            AudioMark("r2", 5500, "p3", 0f, 0f, 1f, 1f),
        )
        assertEquals("p2", TranscriptSearch.nearestMark(marks, "r1", 7000)?.pageId)
        assertEquals("p1", TranscriptSearch.nearestMark(marks, "r1", 5000)?.pageId)
        // Sebelum tulisan pertama: pakai tulisan paling awal.
        assertEquals("p3", TranscriptSearch.nearestMark(marks, "r2", 100)?.pageId)
        assertNull(TranscriptSearch.nearestMark(marks, "r9", 100))
    }
}
