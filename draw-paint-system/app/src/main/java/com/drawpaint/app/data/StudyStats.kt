package com.drawpaint.app.data

import com.drawpaint.app.data.cloud.CloudApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID
import android.content.Context

/** Kartu yang diulang pada satu hari, berapa yang masih diingat, dan menit fokus dari timer. */
data class StudyDay(val reviewed: Int, val remembered: Int, val focus: Int = 0) {
    operator fun plus(o: StudyDay) = StudyDay(reviewed + o.reviewed, remembered + o.remembered, focus + o.focus)
    val studied get() = reviewed > 0 || focus > 0
}

/** Ringkasan untuk layar "Hari ini". */
data class StudySummary(
    val today: StudyDay,
    /** Hari belajar berturut-turut. Hari ini belum belajar tidak memutusnya sampai hari berganti. */
    val streak: Int,
    val best: Int,
    /** Tujuh hari terakhir, berakhir hari ini. */
    val week: List<Pair<LocalDate, StudyDay>>,
    val month: StudyDay,
    val total: Int,
) {
    val studiedToday get() = today.studied
}

/**
 * Jumlah kartu hafalan yang diulang dan menit fokus per hari. Tiap perangkat hanya menambah hitungannya sendiri, dan hitungan semua
 * perangkat dijumlahkan saat ditampilkan, jadi belajar di HP dan tablet pada hari yang sama tidak saling menimpa.
 */
class StudyStats(private val file: File) {
    private class Data(val device: String, val own: Map<String, StudyDay>, val others: Map<String, Map<String, StudyDay>>, val user: Long)

    private fun load(): Data {
        val o = runCatching { JSONObject(file.readText()) }.getOrNull() ?: JSONObject()
        val others = o.optJSONObject("others") ?: JSONObject()
        return Data(
            o.optString("device").ifEmpty { UUID.randomUUID().toString() }, parseDays(o.optJSONObject("days")),
            others.keys().asSequence().associateWith { parseDays(others.optJSONObject(it)) }, o.optLong("user", -1L),
        )
    }

    private fun save(d: Data) {
        file.parentFile?.mkdirs()
        val o = JSONObject().put("device", d.device).put("days", daysJson(d.own)).put("user", d.user)
            .put("others", JSONObject().apply { d.others.forEach { (k, v) -> put(k, daysJson(v)) } })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Satu kartu selesai dinilai. */
    fun record(remembered: Boolean, day: LocalDate = LocalDate.now()) = add(StudyDay(1, if (remembered) 1 else 0), day)

    /** Menit dari sesi fokus yang selesai atau dihentikan. */
    fun recordFocus(minutes: Int, day: LocalDate = LocalDate.now()) = add(StudyDay(0, 0, minutes), day)

    private fun add(more: StudyDay, day: LocalDate) = synchronized(LOCK) {
        val d = load()
        val key = day.toString()
        val now = ((d.own[key] ?: StudyDay(0, 0)) + more).let { it.copy(focus = it.focus.coerceAtMost(MINUTES_PER_DAY)) }
        save(Data(d.device, (d.own + (key to now)).toSortedMap().entries.toList().takeLast(MAX_DAYS).associate { it.key to it.value }, d.others, d.user))
    }

    fun summary(today: LocalDate = LocalDate.now()): StudySummary = synchronized(LOCK) {
        val d = load()
        summarize(listOf(d.own) + d.others.values, today)
    }

    /** Kirim hitungan perangkat ini dan ambil hitungan perangkat lain milik akun yang sama. */
    suspend fun sync(api: CloudApi, userId: Long) {
        val d = synchronized(LOCK) { load().also(::save) } // id perangkat harus tetap sama mulai sekarang
        val res = if (d.own.isEmpty()) api.get(PATH) else api.put(PATH, JSONObject().put("device", d.device).put("days", daysJson(d.own)))
        val devices = res.optJSONObject("devices") ?: JSONObject()
        val others = devices.keys().asSequence().filter { it != d.device }.associateWith { parseDays(devices.optJSONObject(it)) }
        // Yang dibaca ulang hanya hitungan sendiri: kartu yang dinilai selama menunggu server tidak hilang.
        synchronized(LOCK) { load().let { save(Data(it.device, it.own, others, userId)) } }
    }

    /** Akun lain (atau keluar): hitungan perangkat lain bukan miliknya. */
    fun forgetOthers(userId: Long) = synchronized(LOCK) {
        val d = load()
        if (d.user != userId && d.others.isNotEmpty()) save(Data(d.device, d.own, emptyMap(), userId))
    }

    companion object {
        private val LOCK = Any()
        private const val PATH = "/api/v1/me/study-days"
        const val MAX_DAYS = 400
        private const val MINUTES_PER_DAY = 1440

        fun of(context: Context) = StudyStats(File(context.filesDir, "study_days.json"))

        private fun parseDays(o: JSONObject?): Map<String, StudyDay> {
            o ?: return emptyMap()
            return o.keys().asSequence().mapNotNull { k ->
                val a = o.optJSONArray(k) ?: return@mapNotNull null
                val cards = a.optInt(0).coerceAtLeast(0)
                StudyDay(cards, a.optInt(1).coerceIn(0, cards), a.optInt(2).coerceAtLeast(0))
                    .takeIf { it.studied && runCatching { LocalDate.parse(k) }.isSuccess }?.let { k to it }
            }.toMap()
        }

        private fun daysJson(days: Map<String, StudyDay>) = JSONObject().apply {
            // Angka ketiga hanya bila ada, supaya server lama tetap menerima hari tanpa sesi fokus.
            days.forEach { (k, v) -> put(k, JSONArray().put(v.reviewed).put(v.remembered).apply { if (v.focus > 0) put(v.focus) }) }
        }

        fun summarize(devices: List<Map<String, StudyDay>>, today: LocalDate): StudySummary {
            val all = HashMap<LocalDate, StudyDay>()
            for (d in devices) for ((k, v) in d) LocalDate.parse(k).let { all[it] = (all[it] ?: StudyDay(0, 0)) + v }
            val none = StudyDay(0, 0)
            var streak = 0
            var day = if (today in all) today else today.minusDays(1)
            while (day in all) { streak++; day = day.minusDays(1) }
            var best = 0; var run = 0; var prev: LocalDate? = null
            for (x in all.keys.sorted()) {
                run = if (prev?.plusDays(1) == x) run + 1 else 1
                best = maxOf(best, run); prev = x
            }
            return StudySummary(
                all[today] ?: none, streak, best,
                (6L downTo 0L).map { today.minusDays(it) }.map { it to (all[it] ?: none) },
                all.filterKeys { it > today.minusDays(30) && it <= today }.values.fold(none, StudyDay::plus),
                all.values.sumOf { it.reviewed },
            )
        }
    }
}
