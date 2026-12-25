package com.drawpaint.app.notes

import com.drawpaint.app.data.Adts
import com.drawpaint.app.data.AudioImport
import com.drawpaint.app.data.Focus
import com.drawpaint.app.data.FocusPhase
import com.drawpaint.app.data.FocusState
import com.drawpaint.app.data.MonoResampler
import com.drawpaint.app.data.StudyDay
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.cloud.DocImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class FocusAndImportTest {
    private val t0 = 1_800_000_000_000L
    private val min = Focus.MINUTE

    @Test fun focusThenBreakThenDone() {
        val s = Focus.start(25, t0)
        assertEquals(25 * min, s.left(t0)); assertEquals("25:00", Focus.clock(s.left(t0))); assertEquals("24:59", Focus.clock(s.left(t0 + 1500)))
        Focus.advance(s, t0 + 25 * min - 1).let { assertEquals(s, it.state); assertEquals(0, it.focusMinutes); assertNull(it.finished) }
        val rest = Focus.advance(s, t0 + 25 * min + 2_000)
        assertEquals(25, rest.focusMinutes); assertEquals(FocusPhase.FOCUS, rest.finished)
        assertEquals(FocusPhase.BREAK, rest.state!!.phase); assertEquals(5 * min - 2_000, rest.state!!.left(t0 + 25 * min + 2_000))
        // Selesai istirahat tidak menambah menit lagi.
        Focus.advance(rest.state!!, t0 + 30 * min).let { assertNull(it.state); assertEquals(0, it.focusMinutes); assertEquals(FocusPhase.BREAK, it.finished) }
        assertEquals(10 * min, Focus.start(45, t0).breakMs)
    }

    @Test fun deviceThatWasOffStillCountsTheSessionOnce() {
        val late = Focus.advance(Focus.start(25, t0), t0 + 9 * 60 * min)
        assertNull(late.state); assertEquals(25, late.focusMinutes)
    }

    @Test fun pausingFreezesTheClock() {
        val p = Focus.pause(Focus.start(25, t0), t0 + 10 * min)
        assertEquals(15 * min, p.left(t0 + 99 * min)); assertEquals(p, Focus.advance(p, t0 + 99 * min).state); assertEquals(p, Focus.pause(p, t0 + 50 * min))
        assertEquals(10, Focus.stop(p, t0 + 99 * min).focusMinutes)
        val r = Focus.resume(p, t0 + 60 * min)
        assertEquals(t0 + 75 * min, r.endsAt); assertEquals(r, Focus.resume(r, t0 + 61 * min))
        assertEquals(25, Focus.advance(r, t0 + 75 * min).focusMinutes)
    }

    @Test fun stoppingEarlyKeepsWholeMinutes() {
        assertEquals(12, Focus.stop(Focus.start(25, t0), t0 + 12 * min + 40_000).focusMinutes)
        assertEquals(0, Focus.stop(Focus.start(25, t0), t0 + 50_000).focusMinutes)
        assertEquals(0, Focus.stop(Focus.advance(Focus.start(25, t0), t0 + 26 * min).state!!, t0 + 28 * min).focusMinutes)
        // Jam perangkat dimundurkan: tidak pernah negatif atau lebih dari satu sesi.
        assertEquals(0, Focus.stop(Focus.start(25, t0), t0 - 60 * min).focusMinutes)
    }

    @Test fun focusStateSurvivesRestart() {
        val s = Focus.start(45, t0)
        assertEquals(s, FocusState.parse(s.json())); assertEquals(Focus.pause(s, t0 + 5), FocusState.parse(Focus.pause(s, t0 + 5).json()))
        listOf(null, "", "rusak", "{}", """{"phase":"X","focus":1,"break":1,"ends":1}""", """{"phase":"FOCUS","focus":0,"break":1,"ends":1}""").forEach { assertNull(FocusState.parse(it)) }
    }

    @Test fun focusMinutesCountAsStudying() {
        val today = LocalDate.of(2026, 12, 25)
        val f = File.createTempFile("study", ".json").apply { delete() }
        try {
            StudyStats(f).recordFocus(25, today); StudyStats(f).recordFocus(20, today); StudyStats(f).record(true, today.minusDays(1))
            val s = StudyStats(f).summary(today)
            assertEquals(StudyDay(0, 0, 45), s.today); assertTrue(s.studiedToday); assertEquals(2, s.streak)
            assertEquals(1, s.total); assertEquals(45, s.month.focus)
            StudyStats(f).recordFocus(5000, today); assertEquals(1440, StudyStats(f).summary(today).today.focus) // batas server
        } finally { f.delete() }
    }

    /** Nilai dihitung tangan dari susunan bit ADTS untuk AAC-LC 44,1 kHz mono. */
    @Test fun adtsHeader() {
        val mono = Adts.parseConfig(byteArrayOf(0x12, 0x08))!!
        assertEquals(Adts.Config(2, 44100, 1), mono); assertEquals(Adts.Config(2, 48000, 2), Adts.parseConfig(byteArrayOf(0x11, 0x90.toByte())))
        val h = Adts.header(300, mono).map { it.toInt() and 0xFF }
        assertEquals(listOf(0xFF, 0xF1, 0x50, 0x40, 0x26, 0x7F, 0xFC), h)
        assertEquals("panjang frame termasuk header", 307, ((h[3] and 3) shl 11) or (h[4] shl 3) or (h[5] shr 5))
        // HE-AAC (tipe 5), 5.1, dan data rusak harus diubah ulang, bukan disalin.
        assertNull(Adts.parseConfig(byteArrayOf(0x2B, 0x92.toByte()))); assertNull(Adts.parseConfig(byteArrayOf(0x12, 0x30))); assertNull(Adts.parseConfig(byteArrayOf(0x12)))
    }

    @Test fun resamplingKeepsLengthAndPitch() {
        for (rate in listOf(8000, 11025, 16000, 44100, 48000, 96000)) {
            val to = MonoResampler.outRate(rate)
            assertTrue("$rate -> $to", Adts.rateIndex(to) >= 0)
            val out = ArrayList<Float>()
            val r = MonoResampler(rate, to) { out.add(it) }
            repeat(rate * 2) { r.push(.5f * sin(2 * PI * 440 * it / rate).toFloat()) }
            assertTrue("$rate: ${out.size}", abs(out.size - to * 2) <= 2)
            val crossings = (1 until out.size).count { out[it - 1] < 0 && out[it] >= 0 }
            assertTrue("$rate: $crossings", abs(crossings - 880) <= 2)
            assertTrue(out.max() in .46f.. .51f)
        }
        assertEquals(44100, MonoResampler.outRate(88200)); assertEquals(48000, MonoResampler.outRate(96000)); assertEquals(16000, MonoResampler.outRate(8000))
    }

    @Test fun onlyRealMp3IsKeptAsIs() {
        fun mime(vararg b: Int): String {
            val f = File.createTempFile("audio", ".aac")
            try { f.writeBytes(ByteArray(b.size) { b[it].toByte() }); return AudioImport.mime(f) } finally { f.delete() }
        }
        assertEquals("audio/mpeg", mime(0x49, 0x44, 0x33, 4)); assertEquals("audio/mpeg", mime(0xFF, 0xFB, 0x90, 0)); assertEquals("audio/mpeg", mime(0xFF, 0xF3, 0x40, 0))
        assertEquals("rekaman sendiri", "audio/aac", mime(0xFF, 0xF1, 0x50, 0x40)); assertEquals("audio/aac", mime(0xFF, 0xF9, 0x50, 0x40))
        assertEquals("Layer II", "audio/aac", mime(0xFF, 0xFD, 0x90, 0)); assertEquals("audio/aac", mime(0, 0, 0, 0x20)); assertEquals("audio/aac", mime()); assertEquals("audio/aac", mime(0xFF))
    }

    @Test fun namesFromFiles() {
        assertEquals("Kuliah Kalkulus 3", AudioImport.label("Kuliah_Kalkulus 3.m4a")); assertEquals("AUD-20261201-WA0004", AudioImport.label("AUD-20261201-WA0004.opus"))
        assertEquals("Bab 2.1 Limit", AudioImport.label("Bab 2.1 Limit.mp3")); assertTrue(AudioImport.label(null).isNotBlank()); assertTrue(AudioImport.label(".mp3").isNotBlank())
        assertEquals("pptx", DocImport.extension("Slide Dosen.PPTX", "application/octet-stream")); assertEquals("docx", DocImport.extension("tanpa nama", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertNull(DocImport.extension("buku.pdf", "application/msword")); assertNull(DocImport.extension(null, "application/pdf")); assertNull(DocImport.extension("foto.jpg", "image/jpeg"))
    }
}
