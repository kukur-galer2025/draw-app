package com.drawpaint.app.data

import com.drawpaint.app.tr
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Kartu satu buku yang perlu diulang, urut dari yang paling lama jatuh tempo. */
data class DueDeck(val book: Notebook, val due: List<Flashcard>)

/** Isi layar "Hari ini". */
data class TodayInfo(
    /** Kuliah hari ini yang belum selesai, urut jam. */
    val classes: List<Pair<Notebook, ClassSlot>>,
    /** Kuliah terdekat setelah hari ini (hanya bila hari ini tidak ada lagi). */
    val nextClass: Triple<Notebook, ClassSlot, LocalDate>?,
    /** Ujian terdekat dulu. */
    val exams: List<Pair<Notebook, Exam>>,
    val decks: List<DueDeck>,
    /** Buku yang terakhir diubah. */
    val last: Notebook?,
) {
    val dueCount get() = decks.sumOf { it.due.size }
}

object Today {
    const val MAX_EXAMS = 6
    /** Ujian sedekat ini ikut memunculkan ringkasan di rak. */
    const val SOON_DAYS = 14L

    /** [cards] = kartu satu buku. Kartu buku terkunci tidak ditampilkan (isinya terlihat saat latihan). */
    fun build(books: List<Notebook>, now: ZonedDateTime, cards: (Notebook) -> List<Flashcard>): TodayInfo {
        val byId = books.associateBy { it.id }
        val today = now.toLocalDate()
        val classes = ClassSchedule.agenda(books.map { it.id to it.schedule }, now).map { (id, slot) -> byId.getValue(id) to slot }
        val next = if (classes.isNotEmpty()) null else books.flatMap { nb -> nb.schedule.filter(ClassSchedule::valid).map { nb to it } }
            .map { (nb, s) -> Triple(nb, s, nextDate(s, today)) }.minWithOrNull(compareBy({ it.third }, { it.second.minute }))
        val exams = books.flatMap { nb -> Exams.upcoming(nb.exams, today).map { nb to it } }.sortedBy { it.second.date }.take(MAX_EXAMS)
        val ms = now.toInstant().toEpochMilli()
        val decks = books.filterNot { it.locked }.map { DueDeck(it, Flashcards.due(Flashcards.valid(cards(it), it.pages), ms)) }
            .filter { it.due.isNotEmpty() }.sortedByDescending { it.due.size }
        return TodayInfo(classes, next, exams, decks, books.maxByOrNull { it.updatedAt })
    }

    /** Tanggal berikutnya setelah hari ini untuk jadwal [s]. */
    private fun nextDate(s: ClassSlot, today: LocalDate): LocalDate {
        val add = (s.day - today.dayOfWeek.value + 7) % 7
        return today.plusDays(if (add == 0) 7L else add.toLong())
    }

    /** Ringkasan satu baris untuk rak, misal "2 kuliah · UTS besok · 5 kartu"; null = tidak ada yang perlu ditampilkan. */
    fun summary(t: TodayInfo, today: LocalDate): String? = listOfNotNull(
        t.classes.firstOrNull()?.let { (nb, s) -> if (t.classes.size == 1) tr("Kuliah %1\$s %2\$s", s.time, nb.name) else tr("%1\$s kuliah, mulai %2\$s", t.classes.size, s.time) },
        t.exams.firstOrNull()?.takeIf { ChronoUnit.DAYS.between(today, it.second.date) <= SOON_DAYS }?.let { Exams.countdown(it.second, today) },
        t.dueCount.takeIf { it > 0 }?.let { tr("%1\$s kartu perlu diulang", it) },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")

    /** Antrean gabungan semua buku: jatuh tempo paling lama dulu. */
    fun queue(decks: List<DueDeck>): List<Flashcard> = decks.flatMap { it.due }.sortedBy { it.due }

    /** "Sedang berlangsung", "20 menit lagi", "2 jam lagi". */
    fun startsIn(slot: ClassSlot, now: ZonedDateTime): String {
        val left = slot.minute - (now.hour * 60 + now.minute)
        return when {
            left <= 0 -> tr("Sudah mulai")
            left < 60 -> tr("%1\$s menit lagi", left)
            left % 60 == 0 -> tr("%1\$s jam lagi", left / 60)
            else -> tr("%1\$s jam %2\$s menit lagi", left / 60, left % 60)
        }
    }
}
