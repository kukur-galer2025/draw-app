package com.drawpaint.app.notes

import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.PageTemplates
import com.drawpaint.app.data.SampleBook
import com.drawpaint.app.data.Transcript
import com.drawpaint.app.data.TranscriptSegment
import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class ExamsAndMomentsTest {
    private val day = LocalDate.of(2027, 1, 10)
    private val zone = ZoneId.of("Asia/Jakarta")

    @Test
    fun countdownAndUpcoming() {
        val uts = Exam("UTS", day)
        assertEquals("UTS 12 hari lagi", Exams.countdown(uts, day.minusDays(12)))
        assertEquals("UTS besok", Exams.countdown(uts, day.minusDays(1)))
        assertEquals("UTS hari ini", Exams.countdown(uts, day))
        assertEquals("UTS sudah lewat", Exams.countdown(uts, day.plusDays(1)))
        val uas = Exam("UAS", day.plusMonths(2))
        assertEquals(listOf(uts, uas), Exams.upcoming(listOf(uas, uts), day))
        assertEquals(listOf(uas), Exams.upcoming(listOf(uas, uts), day.plusDays(1)))
    }

    @Test
    fun remindersComeSevenDaysAndOneDayBefore() {
        val all = listOf(Exam("UTS", day))
        fun at(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(zone)
        assertEquals(at(day.minusDays(7), 8), Exams.nextReminder(all, at(day.minusDays(20), 12)))
        assertEquals(at(day.minusDays(1), 8), Exams.nextReminder(all, at(day.minusDays(7), 8)))
        assertNull(Exams.nextReminder(all, at(day.minusDays(1), 9)))
        assertTrue(Exams.due(all, at(day.minusDays(7), 7)).isEmpty())
        // Alarm yang telat masih tampil di hari yang sama, tidak di hari lain.
        assertEquals(7L, Exams.due(all, at(day.minusDays(7), 21)).single().second)
        assertTrue(Exams.due(all, at(day.minusDays(6), 9)).isEmpty())
    }

    @Test
    fun examsSurviveJsonAndIgnoreBrokenEntries() {
        val all = Exams.add(Exams.add(emptyList(), " UAS ", day.plusDays(30)), "UTS", day)
        assertEquals(listOf("UTS", "UAS"), all.map { it.title })
        assertEquals(all, Exams.add(all, "   ", day))
        assertEquals(all, Exams.fromJson(JSONArray(Exams.toJson(all).toString())))
        assertEquals(1, Exams.fromJson(JSONArray("""[{"title":"A","date":"2027-01-10"},{"title":"B","date":"x"},{"date":"2027-01-10"},3]""")).size)
        assertTrue(Exams.fromJson(null).isEmpty())
    }

    @Test
    fun momentsMergeRepeatedTapsAndStaySorted() {
        var m = Moments.add(emptyList(), 60_000)
        m = Moments.add(m, 61_000)
        m = Moments.add(m, 10_000)
        assertEquals(listOf(10_000L, 60_000L), m)
        assertEquals(5_000L, Moments.playFrom(10_000))
        assertEquals(0L, Moments.playFrom(2_000))
        assertTrue(Moments.parse("rusak").isEmpty())
        assertEquals(listOf(1L, 5L), Moments.parse("[5,1,-3,5]"))
    }

    @Test
    fun momentsFileKeepsEveryChange() {
        val f = File(File(System.getProperty("java.io.tmpdir"), "moments-${System.nanoTime()}"), "a.moments.json")
        try {
            val v = Moments.version.value
            (0 until 8).map { i -> Thread { Moments.update(f) { Moments.add(it, i * 10_000L) } }.apply { start() } }.forEach { it.join() }
            assertEquals((0 until 8).map { it * 10_000L }, Moments.load(f))
            assertEquals(v + 8, Moments.version.value)
        } finally {
            f.parentFile!!.deleteRecursively()
        }
    }

    @Test
    fun markedSentencesGetAStar() {
        val segs = listOf(TranscriptSegment(0, 4_000, "pembuka"), TranscriptSegment(20_000, 24_000, "ini keluar di ujian"), TranscriptSegment(60_000, 64_000, "penutup"))
        assertEquals(setOf(1), Moments.segments(segs, listOf(25_000)))
        // Hening saat ditandai: kalimat terakhir sebelumnya.
        assertEquals(setOf(1), Moments.segments(segs, listOf(50_000)))
        assertTrue(Moments.segments(segs, emptyList()).isEmpty())
        val text = Transcript(language = "id-ID", segments = segs, doneMs = 70_000, complete = true, updatedAt = 1).toText("Fisika", null, setOf(1))
        assertTrue(text, text.contains("★ ini keluar di ujian"))
        assertEquals(1, text.count { it == '★' })
    }

    @Test
    fun templateKeepsItsShapeOnOtherPaper() {
        assertArrayEquals(floatArrayOf(0f, 0f, 200f, 300f), PageTemplates.fit(100, 150, 200, 300), 0.01f)
        val f = PageTemplates.fit(100, 100, 300, 200)
        assertArrayEquals(floatArrayOf(50f, 0f, 250f, 200f), f, 0.01f)
    }

    @Test
    fun sampleBookBoxesStayOnThePageWithoutOverlap() {
        val boxes = SampleBook.QUESTIONS.indices.flatMap { listOf(SampleBook.askBox(it), SampleBook.answerBox(it)) } 
        (boxes + listOf(SampleBook.LINK_BOX)).forEach { b ->
            assertTrue(b[0] >= 0 && b[1] >= 0 && b[2] <= 210f && b[3] <= 297f && b[0] < b[2] && b[1] < b[3])
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]; val b = boxes[j]
            assertTrue(a[2] <= b[0] || b[2] <= a[0] || a[3] <= b[1] || b[3] <= a[1])
        }
    }
}
