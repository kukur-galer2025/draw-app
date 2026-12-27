package com.drawpaint.app.notes

import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Repeat
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

class RemindersTest {
    private val now = LocalDateTime.of(2027, 1, 6, 9, 30)
    private fun r(id: String, at: LocalDateTime, repeat: Repeat = Repeat.NONE, done: Boolean = false) = Reminder(id, id, at, "p", 1f, 2f, 3.5f, 4f, repeat, done)

    @Test fun createdFromWhatWasWritten() {
        val r = Reminders.create("  Bayar\n listrik ", now.withSecond(41), Repeat.NONE, "p", floatArrayOf(1f, 2f, 3f, 4f))
        assertEquals("Bayar listrik", r.text)
        assertEquals(now, r.at)
        assertEquals(Reminders.MAX_TEXT, Reminders.create("a".repeat(500), now, Repeat.NONE, "p", r.box()).text.length)
    }

    @Test fun nextAlarmAndWhatIsDue() {
        val all = listOf(r("nanti", now.plusHours(3)), r("besok", now.plusDays(1)), r("tadi", now.minusHours(2)), r("pas", now), r("lama", now.minusDays(3)), r("beres", now.minusHours(1), done = true))
        assertEquals(now.plusHours(3), Reminders.nextAlarm(all, now))
        assertEquals(listOf("tadi", "pas"), Reminders.due(all, now).map { it.id })
        assertNull(Reminders.nextAlarm(listOf(r("tadi", now.minusHours(2))), now))
        assertEquals(listOf("lama", "tadi", "pas", "nanti", "besok"), Reminders.open(all).map { it.id })
    }

    @Test fun finishingARepeatingOneMovesIt() {
        assertTrue(Reminders.finish(r("a", now.minusHours(1)), now).done)
        val daily = r("a", now.minusMinutes(30), Repeat.DAILY)
        assertEquals(now.minusMinutes(30).plusDays(1), Reminders.finish(daily, now).at)
        // Dicentang sebelum jamnya: yang hari ini sudah beres, bukan berbunyi lagi nanti.
        assertEquals(now.plusHours(2).plusDays(1), Reminders.finish(r("a", now.plusHours(2), Repeat.DAILY), now).at)
        // Ditinggal tiga minggu: langsung ke yang akan datang.
        assertEquals(LocalDateTime.of(2027, 1, 12, 8, 0), Reminders.finish(r("a", LocalDateTime.of(2026, 12, 15, 8, 0), Repeat.WEEKLY), now).at)
    }

    @Test fun snoozingOnceDoesNotShiftTheSchedule() {
        val daily = r("a", LocalDateTime.of(2027, 1, 6, 9, 0), Repeat.DAILY)
        val later = Reminders.snooze(daily, 60, now)
        assertEquals(LocalDateTime.of(2027, 1, 6, 10, 30), later.at)
        assertEquals(LocalDateTime.of(2027, 1, 7, 9, 0), Reminders.finish(later, later.at.plusMinutes(5)).at)
        // "Tiap tanggal 31" kembali ke 31 setelah bulan yang pendek.
        var m = r("a", LocalDateTime.of(2027, 1, 31, 8, 0), Repeat.MONTHLY)
        val got = (1..3).map { m = Reminders.finish(m, m.at.plusHours(1)); m.at.toLocalDate() }
        assertEquals(listOf(LocalDate.of(2027, 2, 28), LocalDate.of(2027, 3, 31), LocalDate.of(2027, 4, 30)), got)
    }

    @Test fun survivesTheFileAndBadEntries() {
        val f = File.createTempFile("ingat", ".json").also { it.delete() }
        assertEquals(emptyList<Reminder>(), Reminders.load(f))
        val before = Reminders.version.value
        val a = r("a", now, Repeat.WEEKLY); val b = Reminders.snooze(r("b", now, Repeat.DAILY), 60, now)
        Reminders.update(f) { listOf(a, b) }
        assertEquals(before + 1, Reminders.version.value)
        assertEquals(listOf(a, b), Reminders.load(f))
        assertEquals(listOf(a.copy(done = true), b), Reminders.put(f, a.copy(done = true)))
        Reminders.update(f) { it }
        assertEquals("tidak ada yang berubah, tidak ada kabar", before + 2, Reminders.version.value)
        f.writeText("rusak")
        assertEquals(emptyList<Reminder>(), Reminders.load(f))
        f.delete()
        val mixed = JSONArray().put(Reminders.json(a)).put("x").put(Reminders.json(b).put("at", "kapan-kapan")).put(Reminders.json(b).put("text", " "))
        assertEquals(listOf(a), Reminders.fromJson(mixed))
    }

    @Test fun oldFinishedOnesAreTidied() {
        val all = listOf(r("lama", now.minusDays(20), done = true), r("baru", now.minusDays(2), done = true), r("lupa", now.minusDays(20)))
        assertEquals(listOf("baru", "lupa"), Reminders.tidy(all, now).map { it.id })
    }

    @Test fun labels() {
        val today = now.toLocalDate()
        assertEquals("Hari ini 09.30", Reminders.whenLabel(now, today))
        assertEquals("Besok 09.30", Reminders.whenLabel(now.plusDays(1), today))
        assertEquals("Kemarin 09.30", Reminders.whenLabel(now.minusDays(1), today))
        assertTrue(Reminders.whenLabel(now.plusDays(9), today).endsWith("15 Jan 09.30"))
        assertTrue(Reminders.whenLabel(now.plusYears(1), today).contains("2028"))
    }
}
