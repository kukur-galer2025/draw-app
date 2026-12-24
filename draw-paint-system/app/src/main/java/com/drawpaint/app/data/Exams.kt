package com.drawpaint.app.data

import com.drawpaint.app.I18n
import com.drawpaint.app.tr
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Ujian satu mata kuliah: [title] (UTS, UAS, Kuis…) pada tanggal [date]. */
data class Exam(val title: String, val date: LocalDate)

/** Hitung mundur ujian dan pengingat H-7 dan H-1. */
object Exams {
    const val MAX = 12
    const val MAX_TITLE = 40
    /** Diingatkan sekian hari sebelum ujian, jam [REMIND_HOUR]. */
    val REMIND_DAYS = listOf(7L, 1L)
    const val REMIND_HOUR = 8

    fun daysLeft(e: Exam, today: LocalDate): Long = ChronoUnit.DAYS.between(today, e.date)

    /** Ujian yang belum lewat (termasuk hari ini), terdekat dulu. */
    fun upcoming(all: List<Exam>, today: LocalDate): List<Exam> = all.filter { !it.date.isBefore(today) }.sortedBy { it.date }

    /** "UTS 12 hari lagi", "UTS besok", "UTS hari ini". */
    fun countdown(e: Exam, today: LocalDate): String = when (val d = daysLeft(e, today)) {
        0L -> tr("%1\$s hari ini", e.title)
        1L -> tr("%1\$s besok", e.title)
        else -> if (d > 0) tr("%1\$s %2\$s hari lagi", e.title, d) else tr("%1\$s sudah lewat", e.title)
    }

    fun formatDate(d: LocalDate): String =
        d.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", com.drawpaint.app.I18n.locale))

    /** Pengingat berikutnya setelah [now] dari semua ujian; null = tidak ada. */
    fun nextReminder(all: List<Exam>, now: ZonedDateTime): ZonedDateTime? =
        all.flatMap { e -> REMIND_DAYS.map { e.date.minusDays(it).atTime(REMIND_HOUR, 0).atZone(now.zone) } }
            .filter { it.isAfter(now) }.minOrNull()

    /**
     * Pengingat hari ini yang jamnya sudah tiba: (ujian, sisa hari). Alarm yang telat (perangkat mati saat jam
     * [REMIND_HOUR]) tetap tampil sampai hari itu berakhir.
     */
    fun due(all: List<Exam>, now: ZonedDateTime): List<Pair<Exam, Long>> {
        if (now.hour < REMIND_HOUR) return emptyList()
        return all.map { it to daysLeft(it, now.toLocalDate()) }.filter { it.second in REMIND_DAYS }
    }

    fun add(all: List<Exam>, title: String, date: LocalDate): List<Exam> {
        val clean = title.trim().take(MAX_TITLE)
        if (clean.isEmpty() || all.size >= MAX) return all
        return (all + Exam(clean, date)).distinct().sortedBy { it.date }
    }

    fun toJson(all: List<Exam>): JSONArray = JSONArray().apply {
        all.forEach { put(JSONObject().put("title", it.title).put("date", it.date.toString())) }
    }

    fun fromJson(a: JSONArray?): List<Exam> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
        o.optString("title").trim().take(MAX_TITLE).takeIf { it.isNotEmpty() }?.let { Exam(it, date) }
    }.distinct().sortedBy { it.date }.take(MAX)
}
