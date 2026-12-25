package com.drawpaint.app.notes

import com.drawpaint.app.data.AppUpdate
import com.drawpaint.app.data.Silence
import com.drawpaint.app.data.StudyDay
import com.drawpaint.app.data.StudyStats
import com.drawpaint.app.data.cloud.Mentions
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class StudyStatsAndSilenceTest {
    private val today = LocalDate.of(2026, 12, 25)
    private fun days(vararg back: Int) = back.associate { today.minusDays(it.toLong()).toString() to StudyDay(4, 3) }

    @Test fun streakSurvivesUntilTheDayIsOver() {
        assertEquals(3, StudyStats.summarize(listOf(days(0, 1, 2, 5)), today).streak)
        assertEquals(2, StudyStats.summarize(listOf(days(1, 2)), today).streak) // hari ini belum belajar
        val broken = StudyStats.summarize(listOf(days(2, 3, 4, 5, 9)), today)
        assertEquals(0, broken.streak); assertEquals(4, broken.best)
    }

    @Test fun devicesAreAddedTogether() {
        val s = StudyStats.summarize(listOf(days(0, 1), days(0, 2), days(40)), today)
        assertEquals(StudyDay(8, 6), s.today)
        assertEquals(3, s.streak)
        assertEquals(20, s.total); assertEquals(16, s.month.reviewed)
        assertEquals(7, s.week.size); assertEquals(today, s.week.last().first); assertEquals(0, s.week.first().second.reviewed)
    }

    @Test fun recordingIsStoredPerDay() {
        val f = File.createTempFile("study", ".json").apply { delete() }
        try {
            StudyStats(f).record(true, today); StudyStats(f).record(false, today); StudyStats(f).record(true, today.minusDays(1))
            val s = StudyStats(f).summary(today)
            assertEquals(StudyDay(2, 1), s.today); assertEquals(2, s.streak)
            f.writeText("rusak"); assertEquals(0, StudyStats(f).summary(today).total)
        } finally { f.delete() }
    }

    /** Satu nilai = 100 ms. */
    private fun audio(vararg parts: Pair<Float, Int>) = parts.flatMap { (v, n) -> List(n) { v } }.toFloatArray()

    @Test fun onlyLongPausesAreSkipped() {
        val r = Silence.ranges(audio(.1f to 50, .004f to 10, .1f to 50, .004f to 40, .1f to 50))
        assertEquals(listOf(11_300L..14_700L), r) // jeda 1 detik dibiarkan, jeda 4 detik dipotong ujungnya
        assertEquals(3_400L, Silence.total(r))
        assertEquals(14_700L, Silence.skipFrom(r, 11_300)); assertEquals(14_700L, Silence.skipFrom(r, 13_000))
        assertNull(Silence.skipFrom(r, 5_000)); assertNull(Silence.skipFrom(r, 14_600)); assertNull(Silence.skipFrom(r, 14_700))
    }

    @Test fun roomNoiseAndQuietVoicesAreHandled() {
        // Dengung AC lebih keras dari batas tetap, suara dosen jauh lebih keras lagi.
        assertEquals(1, Silence.ranges(audio(.2f to 80, .03f to 30, .2f to 80)).size)
        // Dosen jauh dari HP.
        assertEquals(1, Silence.ranges(audio(.012f to 80, .001f to 30, .012f to 80)).size)
        // Tanpa beda jelas (hanya dengung, atau senyap semua): jangan lewati apa pun.
        assertTrue(Silence.ranges(audio(.03f to 200)).isEmpty()); assertTrue(Silence.ranges(audio(.0001f to 200)).isEmpty())
        assertTrue(Silence.ranges(FloatArray(0)).isEmpty())
    }

    @Test fun mentionsWhileTyping() {
        assertEquals("sin", Mentions.query("Siap @sin", 9)); assertEquals("", Mentions.query("@", 1))
        assertNull(Mentions.query("email a@b", 9)); assertNull(Mentions.query("tanpa", 5)); assertNull(Mentions.query("@a\nb", 4))
        val names = listOf("Sinta Dewi", "Budi Santoso", "Sinta Teman")
        assertEquals(listOf("Sinta Dewi", "Sinta Teman"), Mentions.suggest(names, "sin"))
        assertEquals(listOf("Budi Santoso"), Mentions.suggest(names, "san"))
        assertTrue(Mentions.suggest(names, "Sinta Dewi ").isEmpty())
        assertEquals("Siap @Sinta Dewi  ya" .replace("  ", " ") to 17, Mentions.insert("Siap @sin ya", 9, "Sinta Dewi"))
    }

    @Test fun mentionHighlightPrefersTheLongestName() {
        val body = "Halo @Sinta Dewi dan @sinta"
        assertEquals(listOf(5..15, 21..26), Mentions.spans(body, listOf("Sinta", "Sinta Dewi")))
        assertTrue(Mentions.spans(body, emptyList()).isEmpty())
    }

    @Test fun releaseFromServer() {
        val o = JSONObject().put("version_code", 9).put("version_name", "0.9.1").put("notes", org.json.JSONArray(listOf("Catatan cepat", "Statistik"))).put("url", "https://jahat.example/x")
        val r = AppUpdate.parse(o, "https://draw.amania.id")!!
        assertEquals(9L, r.code); assertEquals("Catatan cepat, Statistik", r.notes); assertEquals("https://draw.amania.id/unduh", r.url)
        val now = 1_800_000_000_000L
        assertTrue(AppUpdate.due(0L, now)); assertTrue(AppUpdate.due(now - AppUpdate.EVERY_MS, now)); assertTrue(AppUpdate.due(now + 5, now))
        assertTrue(!AppUpdate.due(now - 60_000, now))
        assertNull(AppUpdate.parse(null, "x")); assertNull(AppUpdate.parse(JSONObject(), "x"))
    }
}
