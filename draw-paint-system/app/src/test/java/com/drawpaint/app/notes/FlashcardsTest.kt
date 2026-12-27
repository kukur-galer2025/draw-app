package com.drawpaint.app.notes

import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Grade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FlashcardsTest {
    private val day = Flashcards.DAY_MS
    private val q = CardSide("p1", 100f, 50f, 10f, 20f) // terbalik: dirapikan saat dibuat
    private val a = CardSide("p2", 0f, 0f, 30f, 40f)

    @Test fun newCardIsDueAndSidesAreNormalized() {
        val c = Flashcards.create(q, a, now = 1000L)
        assertEquals(CardSide("p1", 10f, 20f, 100f, 50f), c.front)
        assertTrue(c.isNew)
        assertEquals(listOf(c), Flashcards.due(listOf(c), now = 1000L))
    }

    @Test fun goodAnswersSpreadTheReviewsOut() {
        var c = Flashcards.create(q, a, now = 0L)
        c = Flashcards.review(c, Grade.GOOD, now = 0L)
        assertEquals(1, c.intervalDays); assertEquals(day, c.due)
        c = Flashcards.review(c, Grade.GOOD, now = c.due)
        assertEquals(3, c.intervalDays)
        c = Flashcards.review(c, Grade.GOOD, now = c.due)
        assertEquals(8, c.intervalDays) // 3 × 2,5 dibulatkan
        assertEquals(3, c.reps)
    }

    @Test fun forgettingResetsAndLowersEase() {
        var c = Flashcards.create(q, a, now = 0L)
        c = Flashcards.review(c, Grade.GOOD, now = 0L)
        c = Flashcards.review(c, Grade.AGAIN, now = 5 * day)
        assertEquals(0, c.intervalDays); assertEquals(0, c.reps); assertEquals(1, c.lapses)
        assertEquals(5 * day + Flashcards.RELEARN_MS, c.due)
        assertEquals(2.3f, c.ease, 0.001f)
        // Ease tidak turun di bawah batas.
        repeat(20) { c = Flashcards.review(c, Grade.AGAIN, now = 0L) }
        assertEquals(Flashcards.MIN_EASE, c.ease, 0.001f)
    }

    @Test fun buttonsAreOrderedAndCapped() {
        val c = Flashcards.review(Flashcards.review(Flashcards.create(q, a, 0L), Grade.GOOD, 0L), Grade.GOOD, 0L)
        val hard = Flashcards.nextInterval(c, Grade.HARD)
        val good = Flashcards.nextInterval(c, Grade.GOOD)
        val easy = Flashcards.nextInterval(c, Grade.EASY)
        assertTrue("$hard < $good < $easy", hard < good && good < easy)
        assertEquals(Flashcards.MAX_INTERVAL_DAYS, Flashcards.nextInterval(c.copy(intervalDays = 300), Grade.EASY))
        assertEquals(4, Flashcards.nextInterval(Flashcards.create(q, a, 0L), Grade.EASY))
    }

    @Test fun dueListIsOldestFirstAndDeletedPagesAreIgnored() {
        val c1 = Flashcards.create(q, a, 0L).copy(due = 50L)
        val c2 = Flashcards.create(q, a, 0L).copy(due = 10L)
        val later = Flashcards.create(q, a, 0L).copy(due = 999L)
        assertEquals(listOf(c2, c1), Flashcards.due(listOf(c1, c2, later), now = 100L))
        assertEquals(emptyList<Any>(), Flashcards.valid(listOf(c1), listOf("p1")))
        assertEquals(listOf(c1), Flashcards.valid(listOf(c1), listOf("p1", "p2")))
        assertEquals(listOf(c1), Flashcards.on(listOf(c1), "p2"))
    }

    @Test fun savedCardsRoundTripAndBadEntriesAreSkipped() {
        val dir = Files.createTempDirectory("cards").toFile()
        try {
            val f = File(dir, "cards.json")
            val c = Flashcards.review(Flashcards.create(q, a, 0L), Grade.HARD, now = 0L)
            Flashcards.save(f, listOf(c))
            assertEquals(listOf(c), Flashcards.load(f))
            val broken = """[{"id":"x","front":{"page":"p","l":5,"t":5,"r":1,"b":9},"back":{"page":"p","l":0,"t":0,"r":1,"b":1}}, 3, {"id":""}]"""
            assertEquals(emptyList<Any>(), Flashcards.fromJson(broken))
            assertEquals(emptyList<Any>(), Flashcards.fromJson("bukan json"))
            assertEquals(emptyList<Any>(), Flashcards.load(File(dir, "tidak-ada.json")))
        } finally { dir.deleteRecursively() }
    }

    @Test fun writtenCardsKeepTheirTextPageAndOrder() {
        val made = Flashcards.write(listOf(Triple("p1", " Rumus luas? ", "L = πr²\n(lingkaran)"), Triple("p1", "Tanpa jawaban", " "), Triple("p2", "Kedua", "x".repeat(5_000))), now = 1_000L)
        assertEquals(listOf("Rumus luas?", "Kedua"), made.map { it.front.text })
        assertEquals(Flashcards.MAX_TEXT, made[1].back.text!!.length)
        assertTrue(made.all { it.written && it.due == 1_000L }); assertTrue(made[0].created < made[1].created)
        assertEquals(made, Flashcards.fromJson(Flashcards.toJson(made)))
        assertEquals(listOf(made[0]), Flashcards.on(made, "p1"))
        // Satu sisi boleh diketik dan sisi lainnya dilingkari; sisi tanpa isi tidak berguna.
        val mixed = Flashcards.create(q, CardSide.written("p1", "Jawaban"), 5L)
        assertEquals(listOf(mixed), Flashcards.fromJson(Flashcards.toJson(listOf(mixed)))); assertTrue(mixed.written)
        assertEquals(emptyList<Any>(), Flashcards.fromJson("""[{"id":"x","front":{"page":"p","text":" "},"back":{"page":"p","text":"b"}}]"""))
    }

    @Test fun intervalLabels() {
        assertEquals("<10 mnt", Flashcards.intervalLabel(0))
        assertEquals("3 hr", Flashcards.intervalLabel(3))
        assertEquals("2 bln", Flashcards.intervalLabel(60))
        assertEquals("1 thn", Flashcards.intervalLabel(365))
    }
}
