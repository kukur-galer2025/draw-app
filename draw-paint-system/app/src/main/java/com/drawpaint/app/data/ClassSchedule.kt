package com.drawpaint.app.data

import com.drawpaint.app.tr
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.ZonedDateTime

/**
 * Satu jadwal kuliah mingguan: [day] 1 = Senin … 7 = Minggu, [minute] = menit sejak tengah malam (08:30 = 510),
 * [remindBefore] = berapa menit sebelumnya pengingat muncul.
 */
data class ClassSlot(val day: Int, val minute: Int, val remindBefore: Int = 10) {
    val time get() = "%02d.%02d".format(minute / 60, minute % 60)
}

object ClassSchedule {
    val DAY_SHORT = listOf(tr("Sen"), tr("Sel"), tr("Rab"), tr("Kam"), tr("Jum"), tr("Sab"), tr("Min"))
    val DAY_LONG = listOf(tr("Senin"), tr("Selasa"), tr("Rabu"), tr("Kamis"), tr("Jumat"), tr("Sabtu"), tr("Minggu"))
    val REMIND_OPTIONS = listOf(0, 5, 10, 15, 30)
    const val MAX_SLOTS = 14

    fun valid(s: ClassSlot) = s.day in 1..7 && s.minute in 0 until 24 * 60 && s.remindBefore in 0..120

    fun toJson(slots: List<ClassSlot>): JSONArray = JSONArray().apply {
        slots.forEach { put(JSONObject().put("day", it.day).put("minute", it.minute).put("remind", it.remindBefore)) }
    }

    fun fromJson(a: JSONArray?): List<ClassSlot> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        ClassSlot(o.optInt("day"), o.optInt("minute"), o.optInt("remind", 10)).takeIf(::valid)
    }.distinct().sortedWith(compareBy({ it.day }, { it.minute })).take(MAX_SLOTS)

    /** Waktu mulai kuliah [slot] berikutnya yang pengingatnya masih di depan [now]. */
    fun nextStart(slot: ClassSlot, now: ZonedDateTime): ZonedDateTime {
        val today = now.toLocalDate()
        for (add in 0..7L) {
            val date = today.plusDays(add)
            if (date.dayOfWeek != DayOfWeek.of(slot.day)) continue
            // Jam dinding (bukan "tengah malam + N menit"), supaya tetap 09.00 di hari pergantian jam musim panas.
            val start = startOn(date, slot, now)
            if (start.minusMinutes(slot.remindBefore.toLong()).isAfter(now)) return start
        }
        return startOn(today.plusDays(7), slot, now)
    }

    private fun startOn(date: java.time.LocalDate, slot: ClassSlot, now: ZonedDateTime): ZonedDateTime =
        ZonedDateTime.of(date, java.time.LocalTime.of(slot.minute / 60, slot.minute % 60), now.zone)

    /** Pengingat terdekat dari semua [slots]: (slot, waktu mulai kuliah, waktu pengingat). */
    fun next(slots: List<ClassSlot>, now: ZonedDateTime): Triple<ClassSlot, ZonedDateTime, ZonedDateTime>? =
        slots.filter(::valid).map { s -> val start = nextStart(s, now); Triple(s, start, start.minusMinutes(s.remindBefore.toLong())) }
            .minByOrNull { it.third.toInstant() }

    /**
     * Slot yang pengingatnya jatuh tempo sekitar [now] (alarm boleh telat sampai [lateMinutes] atau datang sedikit
     * lebih awal). Null = tidak ada (misal alarm sangat telat karena perangkat mati): jangan tampilkan notifikasi basi.
     */
    fun due(slots: List<ClassSlot>, now: ZonedDateTime, lateMinutes: Long = 30): ClassSlot? =
        next(slots, now.minusMinutes(lateMinutes))?.takeIf { !it.third.isAfter(now.plusMinutes(5)) }?.first

    /**
     * Kuliah hari ini dari semua buku, urut jam: (id buku, slot). Kuliah yang mulai lebih dari [doneAfterMinutes]
     * yang lalu dianggap selesai dan tidak ditampilkan.
     */
    fun agenda(books: List<Pair<String, List<ClassSlot>>>, now: ZonedDateTime, doneAfterMinutes: Int = 120): List<Pair<String, ClassSlot>> {
        val day = now.dayOfWeek.value
        val minute = now.hour * 60 + now.minute
        return books.flatMap { (id, slots) -> slots.filter { valid(it) && it.day == day && it.minute > minute - doneAfterMinutes }.map { id to it } }
            .sortedBy { it.second.minute }
    }

    /** "Sen 08.30, Rab 10.00". */
    fun summary(slots: List<ClassSlot>): String = slots.joinToString(", ") { "${DAY_SHORT[it.day - 1]} ${it.time}" }

    /** Isi notifikasi, misal "Mulai 08.30 (10 menit lagi)". */
    fun message(slot: ClassSlot): String =
        if (slot.remindBefore == 0) tr("Kuliah dimulai sekarang (%1\$s)", slot.time) else tr("Mulai %1\$s (%2\$s menit lagi)", slot.time, slot.remindBefore)
}
