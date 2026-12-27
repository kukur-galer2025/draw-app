package com.drawpaint.app.cloud

import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Grade
import com.drawpaint.app.data.Reminder
import com.drawpaint.app.data.Reminders
import com.drawpaint.app.data.Repeat
import com.drawpaint.app.data.cloud.StudyData
import com.drawpaint.app.data.cloud.StudyFiles
import com.drawpaint.app.data.cloud.StudySync
import com.drawpaint.app.data.cloud.CloudApi
import com.drawpaint.app.data.cloud.CloudLink
import com.drawpaint.app.data.cloud.CloudRole
import com.drawpaint.app.data.cloud.CloudUser
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.time.LocalDate
import java.time.LocalDateTime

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

    @Test fun writtenCardsTravelApartFromTheOthers() {
        val typed = Flashcards.write(listOf(Triple("p", "Tanya", "Jawab"))).single()
        val o = org.json.JSONObject(StudyData(listOf(a, typed)).toJson().toString())
        // Aplikasi 0.10 hanya membaca "cards"; kartu yang tidak dikenalnya tidak boleh ada di sana.
        assertEquals("a", o.getJSONArray("cards").getJSONObject(0).getString("id")); assertEquals(1, o.getJSONArray("cards").length())
        assertEquals(listOf(a, typed), StudyData.fromJson(o).cards)
    }

    @Test fun correctingOnOneDeviceAndReviewingOnTheOtherKeepsBoth() {
        val typed = Flashcards.write(listOf(Triple("p", "Tanya", "Jwab"))).single()
        val fixed = typed.copy(back = CardSide.written("p", "Jawab"))
        val reviewed = Flashcards.review(typed, Grade.GOOD, typed.created + 1_000)
        val both = reviewed.copy(back = fixed.back)
        assertEquals(listOf(both), StudySync.mergeCards(listOf(typed), listOf(fixed), listOf(reviewed)))
        assertEquals(listOf(both), StudySync.mergeCards(listOf(typed), listOf(reviewed), listOf(fixed)))
    }

    @Test fun anOldServerDoesNotEraseWrittenCards() = runBlocking {
        val typed = Flashcards.write(listOf(Triple("lokal", "Tanya", "Jawab"))).single()
        val link = CloudLink("nb", CloudRole.OWNER).also { it.pages["lokal"] = "p" }
        val here = MemoryStudy(StudyData(listOf(testCard("a", "lokal"), typed)))
        var version = 0L; var stored = "[]"; var sent = 0; var knows = false; var written = "[]"
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            if (x.requestMethod == "PUT") {
                val o = org.json.JSONObject(body)
                sent++; version++; stored = o.getJSONArray("cards").toString()
                if (knows) written = o.getJSONArray("typed").toString()
            }
            val answer = """{"version":$version,"cards":$stored,"exams":[],"moments":{}${if (knows) ""","typed":$written""" else ""}}""".toByteArray()
            x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(200, answer.size.toLong()); x.responseBody.use { it.write(answer) }
        }
        server.start()
        try {
            val api = CloudApi(MemoryAccount("http://127.0.0.1:${server.address.port}").also { it.signIn("t", CloudUser(1, "R", "r@test.local", "#000000")) })
            repeat(3) { StudySync.sync(api, link, here, version) }
            assertEquals(setOf("a", typed.id), here.data.cards.map { it.id }.toSet())
            // Kartu dari perangkat lain datang lewat server lama: kartu ketikan di sini tetap ada.
            stored = Flashcards.toJson(listOf(testCard("a", "p"), testCard("b", "p"))); version++
            StudySync.sync(api, link, here, version)
            assertEquals(setOf("a", "b", typed.id), here.data.cards.map { it.id }.toSet())
            // Sesudah servernya diperbarui, kartunya terkirim, lalu tidak ada lagi yang perlu dikirim.
            knows = true
            StudySync.sync(api, link, here, version)
            assertTrue(written.contains("Tanya"))
            val before = sent
            StudySync.sync(api, link, here, version)
            assertEquals(before, sent)
            assertEquals(3, here.data.cards.size)
        } finally { server.stop(0) }
    }

    private val ten = LocalDateTime.of(2027, 1, 8, 10, 0)
    private fun ingat(id: String, page: String = "lokal", at: LocalDateTime = ten) = Reminder(id, "Bayar $id", at, page, 1f, 2f, 30.5f, 40f)

    @Test fun remindersChangedOnTwoDevices() {
        val a = ingat("a"); val b = ingat("b"); val c = ingat("c")
        val done = Reminders.finish(a, ten); val later = a.copy(at = ten.plusHours(1), from = ten)
        fun merged(local: List<Reminder>, remote: List<Reminder>) = StudySync.mergeReminders(listOf(a, b), local, remote)
        assertEquals("selesai menang atas ditunda", listOf(done, b), merged(listOf(later, b), listOf(done, b)))
        assertEquals(listOf(done, b), merged(listOf(done, b), listOf(later, b)))
        assertEquals("yang dihapus tidak kembali", listOf(b), merged(listOf(b), listOf(later, b)))
        assertEquals(setOf(a, b, c), merged(listOf(a, b, c), listOf(a, b)).toSet())
        assertEquals(listOf(later, b), merged(listOf(a, b), listOf(later, b)))
        val cleared = StudySync.merge(StudyData(cleared = listOf("x", "y")), StudyData(cleared = listOf("x", "y", "z")), StudyData(cleared = listOf("y"))).cleared
        assertEquals(setOf("y", "z"), cleared.toSet())
    }

    /** Server tiruan yang menyimpan seluruh data belajar; [keeps] = bagian yang dikenalnya. */
    private fun withServer(run: suspend (CloudApi, store: () -> JSONObject, version: () -> Long, keeps: MutableSet<String>, sent: () -> Int) -> Unit) = runBlocking {
        var version = 0L; var sent = 0; var saved = JSONObject()
        val keeps = mutableSetOf("cards", "typed", "exams", "moments")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            val body = x.requestBody.readBytes().decodeToString()
            if (x.requestMethod == "PUT") {
                val o = JSONObject(body); sent++; version++
                saved = JSONObject().apply { keeps.forEach { put(it, o.get(it)) } }
            }
            val empty = StudyData().toJson()
            val answer = JSONObject().put("version", version).apply { keeps.forEach { put(it, saved.opt(it) ?: empty.get(it)) } }.toString().toByteArray()
            x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(200, answer.size.toLong()); x.responseBody.use { it.write(answer) }
        }
        server.start()
        try {
            val api = CloudApi(MemoryAccount("http://127.0.0.1:${server.address.port}").also { it.signIn("t", CloudUser(1, "R", "r@test.local", "#000000")) })
            run(api, { saved }, { version }, keeps, { sent })
        } finally { server.stop(0) }
    }

    @Test fun anOldServerDoesNotEraseReminders() = withServer { api, saved, version, keeps, sent ->
        val link = CloudLink("nb", CloudRole.OWNER).also { it.pages["lokal"] = "p" }
        val here = MemoryStudy(StudyData(reminders = listOf(ingat("a")), cleared = listOf("s1-9")))
        repeat(3) { StudySync.sync(api, link, here, version()) }
        assertEquals(listOf(ingat("a")), here.data.reminders); assertEquals(listOf("s1-9"), here.data.cleared)
        // Servernya diperbarui: terkirim dengan id halaman server, lalu diam.
        keeps += listOf("reminders", "cleared")
        StudySync.sync(api, link, here, version())
        assertEquals("p", saved().getJSONArray("reminders").getJSONObject(0).getString("page"))
        assertEquals("s1-9", saved().getJSONArray("cleared").getString(0))
        val before = sent()
        repeat(2) { assertFalse(StudySync.sync(api, link, here, version()).alarmsChanged) }
        assertEquals(before, sent())
    }

    @Test fun remindersWaitForTheirPage() = withServer { api, saved, version, keeps, _ ->
        keeps += listOf("reminders", "cleared")
        val tablet = CloudLink("nb", CloudRole.OWNER).also { it.pages["lokal"] = "p" }
        val t = MemoryStudy(StudyData(reminders = listOf(ingat("a"), ingat("belum", "halaman-baru"), ingat("lepas", ""))))
        StudySync.sync(api, tablet, t, version())
        assertEquals("yang halamannya belum terunggah tetap di sini", 3, t.data.reminders.size)
        assertEquals(2, saved().getJSONArray("reminders").length())

        // Di HP halamannya belum diterima: pengingatnya menunggu, dan tidak dianggap dihapus.
        val phone = CloudLink("nb", CloudRole.OWNER)
        val p = MemoryStudy()
        assertTrue(StudySync.sync(api, phone, p, version()).alarmsChanged)
        assertEquals(listOf("lepas"), p.data.reminders.map { it.id })
        StudySync.sync(api, phone, p, version())
        assertEquals(2, saved().getJSONArray("reminders").length())
        phone.pages["q"] = "p"
        assertTrue(StudySync.sync(api, phone, p, version()).alarmsChanged)
        assertEquals("q", p.data.reminders.first { it.id == "a" }.pageId)

        // Selesai di HP, selesai juga di tablet.
        p.data = p.data.copy(reminders = p.data.reminders.map { if (it.id == "a") Reminders.finish(it, ten) else it })
        StudySync.sync(api, phone, p, version())
        assertTrue(StudySync.sync(api, tablet, t, version()).alarmsChanged)
        assertTrue(t.data.reminders.first { it.id == "a" }.done)
        assertEquals("lokal", t.data.reminders.first { it.id == "a" }.pageId)
        assertEquals(3, t.data.reminders.size)
    }

    @Test fun dataSurvivesJson() {
        val d = StudyData(listOf(Flashcards.review(a, Grade.HARD, 7)), listOf(Exam("UTS", LocalDate.of(2027, 1, 10))), mapOf("r" to listOf(1L, 2_000L)),
            listOf(ingat("a"), ingat("b", "").copy(repeat = Repeat.MONTHLY, from = ten.minusHours(1))), listOf("s1-9"))
        assertTrue(d.sameAs(StudyData.fromJson(org.json.JSONObject(d.toJson().toString()))))
    }
}
