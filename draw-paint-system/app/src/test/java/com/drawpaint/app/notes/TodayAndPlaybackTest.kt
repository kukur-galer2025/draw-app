package com.drawpaint.app.notes

import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.ClassSlot
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Notebook
import com.drawpaint.app.data.PaperSpec
import com.drawpaint.app.data.Playback
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Today
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class TodayAndPlaybackTest {
    // Senin, 4 Januari 2027, 09.00 WIB.
    private val now = ZonedDateTime.of(2027, 1, 4, 9, 0, 0, 0, ZoneId.of("Asia/Jakarta"))
    private val ms = now.toInstant().toEpochMilli()
    private fun nb(id: String, updated: Long = 0) = Notebook(id, id.uppercase(), PaperSpec(), listOf("$id-1", "$id-2"), 0, updated)
    private fun card(id: String, page: String, due: Long, back: String = page) =
        Flashcard(id, CardSide(page, 0f, 0f, 1f, 1f), CardSide(back, 0f, 0f, 1f, 1f), 0, due)

    @Test fun collectsClassesExamsAndDueCardsFromAllBooks() {
        val a = nb("a", 5).copy(schedule = listOf(ClassSlot(1, 13 * 60), ClassSlot(2, 600)), exams = listOf(Exam("UTS", LocalDate.of(2027, 1, 7)), Exam("Lewat", LocalDate.of(2027, 1, 3))))
        val b = nb("b", 9).copy(schedule = listOf(ClassSlot(1, 8 * 60 + 30)), exams = listOf(Exam("Kuis", LocalDate.of(2027, 1, 5))))
        val cards = mapOf(
            "a" to listOf(card("a1", "a-1", ms - 1), card("a2", "a-2", ms + 1)),
            "b" to listOf(card("b1", "b-1", ms - 9), card("b2", "b-1", ms), card("b3", "b-1", ms - 1, back = "terhapus")),
        )
        val t = Today.build(listOf(a, b), now) { cards.getValue(it.id) }
        assertEquals(listOf("b", "a"), t.classes.map { it.first.id })
        assertEquals(listOf("Kuis", "UTS"), t.exams.map { it.second.title })
        assertEquals(listOf("b" to 2, "a" to 1), t.decks.map { it.book.id to it.due.size })
        assertEquals(listOf("b1", "a1", "b2"), Today.queue(t.decks).map { it.id })
        assertEquals("b", t.last?.id); assertNull(t.nextClass)
    }

    @Test fun lockedBookKeepsItsCardsPrivateButShowsItsSchedule() {
        val a = nb("a").copy(locked = true, schedule = listOf(ClassSlot(1, 600)))
        val t = Today.build(listOf(a), now) { listOf(card("x", "a-1", 0)) }
        assertTrue(t.decks.isEmpty()); assertEquals(1, t.classes.size)
    }

    @Test fun showsTheNextClassWhenTodayIsDone() {
        val a = nb("a").copy(schedule = listOf(ClassSlot(1, 6 * 60), ClassSlot(5, 600)))
        val b = nb("b").copy(schedule = listOf(ClassSlot(3, 700)))
        val t = Today.build(listOf(a, b), now) { emptyList() }
        assertTrue(t.classes.isEmpty())
        assertEquals("b", t.nextClass!!.first.id); assertEquals(LocalDate.of(2027, 1, 6), t.nextClass!!.third)
        // Kuliah yang baru lewat hari ini berarti minggu depan, bukan hari ini lagi.
        val only = Today.build(listOf(a.copy(schedule = listOf(ClassSlot(1, 6 * 60)))), now) { emptyList() }
        assertEquals(LocalDate.of(2027, 1, 11), only.nextClass!!.third)
    }

    @Test fun remindersOfAllBooksComeNearestFirstWithoutTheDoneOnes() {
        fun ask(id: String, day: Int, done: Boolean = false) = Reminder(id, id, LocalDateTime.of(2027, 1, day, 10, 0), "p", 0f, 0f, 1f, 1f, done = done)
        val all = mapOf("a" to listOf(ask("a1", 9), ask("a2", 3), ask("a3", 4, done = true)), "b" to listOf(ask("b1", 5)))
        val t = Today.build(listOf(nb("a"), nb("b").copy(locked = true)), now, { all.getValue(it.id) }) { emptyList() }
        assertEquals(listOf("a2", "b1", "a1"), t.reminders.map { it.second.id })
    }

    @Test fun tellsHowSoonItStarts() {
        assertEquals("Sudah mulai", Today.startsIn(ClassSlot(1, 530), now))
        assertEquals("45 menit lagi", Today.startsIn(ClassSlot(1, 585), now))
        assertEquals("1 jam 5 menit lagi", Today.startsIn(ClassSlot(1, 605), now))
    }

    @Test fun skipStaysInsideTheRecording() {
        assertEquals(0L, Playback.skip(4_000, -Playback.SKIP_MS, 60_000))
        assertEquals(60_000L, Playback.skip(55_000, Playback.SKIP_MS, 60_000))
        assertEquals(30_000L, Playback.skip(20_000, Playback.SKIP_MS, 60_000))
        assertEquals(0L, Playback.skip(0, Playback.SKIP_MS, 0))
    }

    @Test fun speedLabelsAndStoredValues() {
        assertEquals(listOf("0,75×", "1×", "1,25×", "1,5×", "1,75×", "2×"), Playback.SPEEDS.map { Playback.label(it, Locale.forLanguageTag("id")) })
        assertEquals("1.5×", Playback.label(1.5f, Locale.US))
        assertEquals(2f, Playback.valid(9f)); assertEquals(1f, Playback.valid(Float.NaN)); assertEquals(1.25f, Playback.valid(1.25f))
        assertEquals(30_000L, Playback.remaining(0, 60_000, 2f))
    }
}
