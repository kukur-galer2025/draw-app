package com.drawpaint.app.cloud

import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Grade
import com.drawpaint.app.data.cloud.StudyData
import com.drawpaint.app.data.cloud.StudyFiles
import com.drawpaint.app.data.cloud.StudySync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Penyimpanan data belajar di memori, untuk dua "perangkat" di satu tes. */
class MemoryStudy(var data: StudyData = StudyData()) : StudyFiles {
    override val baseFile: File = File.createTempFile("study", ".json").also { it.delete(); it.deleteOnExit() }
    override fun read(recordings: Collection<String>) = data
    override fun update(recordings: Collection<String>, change: (StudyData) -> StudyData) { data = change(data) }
}

fun testCard(id: String, page: String, created: Long = 1_000): Flashcard {
    val s = CardSide(page, 1f, 2f, 30.5f, 40f)
    return Flashcard(id, s, s.copy(t = 50f, b = 60f), created = created, due = created)
}

class StudySyncTest {
    private val a = testCard("a", "p", 1); private val b = testCard("b", "p", 2); private val c = testCard("c", "p", 3)

    @Test fun reviewsOnTwoDevicesAreBothKept() {
        val a2 = Flashcards.review(a, Grade.GOOD, 10_000)
        val b2 = Flashcards.review(b, Grade.AGAIN, 20_000)
        val got = StudySync.mergeCards(listOf(a, b), local = listOf(a2, b), remote = listOf(a, b2, c))
        assertEquals(listOf(a2, b2, c), got)
    }

    @Test fun laterReviewOfTheSameCardWins() {
        val early = Flashcards.review(a, Grade.EASY, 10_000)
        val late = Flashcards.review(a, Grade.AGAIN, 50_000)
        assertEquals(10_000L, Flashcards.lastReview(early))
        assertEquals(50_000L, Flashcards.lastReview(late))
        assertEquals(listOf(late), StudySync.mergeCards(listOf(a), listOf(early), listOf(late)))
        assertEquals(listOf(late), StudySync.mergeCards(listOf(a), listOf(late), listOf(early)))
    }

    @Test fun deletedCardStaysDeletedAndFirstSyncUnitesBothDevices() {
        assertEquals(listOf(b), StudySync.mergeCards(listOf(a, b), local = listOf(b), remote = listOf(Flashcards.review(a, Grade.GOOD, 5), b)))
        assertEquals(listOf(a, b), StudySync.mergeCards(emptyList(), listOf(a), listOf(b)))
    }

    @Test fun examsAndMomentsMergePerItem() {
        val uts = Exam("UTS", LocalDate.of(2027, 1, 10)); val uas = Exam("UAS", LocalDate.of(2027, 3, 1)); val kuis = Exam("Kuis", LocalDate.of(2027, 1, 5))
        val got = StudySync.merge(
            StudyData(exams = listOf(uts), moments = mapOf("r" to listOf(5L, 9L))),
            StudyData(exams = listOf(uts, uas), moments = mapOf("r" to listOf(5L))),
            StudyData(exams = listOf(kuis), moments = mapOf("r" to listOf(5L, 9L, 20L), "s" to listOf(1L))),
        )
        assertEquals(listOf(kuis, uas), got.exams)
        assertEquals(mapOf("r" to listOf(5L, 20L), "s" to listOf(1L)), got.moments)
    }

    @Test fun savingFromTheEditorKeepsCardsThatArrivedMeanwhile() {
        val f = File.createTempFile("cards", ".json")
        Flashcards.save(f, listOf(a, b)) // b datang dari perangkat lain setelah editor memuat [a]
        val a2 = Flashcards.review(a, Grade.GOOD, 10_000)
        assertEquals(listOf(a2, b), Flashcards.commit(f, listOf(a), listOf(a2)))
        assertEquals(listOf(a2, b), Flashcards.load(f))
        f.delete()
    }

    @Test fun dataSurvivesJson() {
        val d = StudyData(listOf(Flashcards.review(a, Grade.HARD, 7)), listOf(Exam("UTS", LocalDate.of(2027, 1, 10))), mapOf("r" to listOf(1L, 2_000L)))
        assertTrue(d.sameAs(StudyData.fromJson(org.json.JSONObject(d.toJson().toString()))))
    }
}
