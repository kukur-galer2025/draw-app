package com.drawpaint.app.data

import com.drawpaint.app.I18n
import com.drawpaint.app.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Pengingat yang dibuat dari tulisan di halaman [pageId], di kotak [l], [t], [r], [b]. [at] = jam dinding: tetap jam 10 walau
 * perangkatnya pindah zona waktu. [from] = jadwal asalnya: yang berulang dihitung dari sana, jadi menunda satu kali tidak
 * menggeser yang berikutnya dan "tiap tanggal 31" tidak berubah jadi 28 sesudah Februari.
 */
data class Reminder(
    val id: String, val text: String, val at: LocalDateTime, val pageId: String,
    val l: Float, val t: Float, val r: Float, val b: Float,
    val repeat: Repeat = Repeat.NONE, val done: Boolean = false, val from: LocalDateTime = at,
) {
    fun box() = floatArrayOf(l, t, r, b)
}

/** Pengingat satu buku (nb_x/reminders.json). Milik satu pengguna: ikut ke perangkatnya yang lain, tidak ke anggota buku. */
object Reminders {
    const val MAX = 200
    const val MAX_TEXT = 160
    /** Yang terlewat selama perangkat mati masih ditampilkan selama ini. */
    const val LATE_HOURS = 24L
    /** Yang sudah selesai tetap terlihat di daftarnya selama ini. */
    const val KEEP_DAYS = 14L

    private val _version = MutableStateFlow(0)
    /** Naik setiap ada pengingat yang berubah, juga dari notifikasinya. */
    val version: StateFlow<Int> = _version

    fun create(text: String, at: LocalDateTime, repeat: Repeat, pageId: String, box: FloatArray) = Reminder(
        UUID.randomUUID().toString(), clean(text), at.truncatedTo(ChronoUnit.MINUTES), pageId, box[0], box[1], box[2], box[3], repeat)

    fun clean(text: String) = text.replace(Regex("\\s+"), " ").trim().take(MAX_TEXT)

    fun on(all: List<Reminder>, pageId: String) = all.filter { it.pageId == pageId }

    /** Belum selesai, yang paling dekat dulu. */
    fun open(all: List<Reminder>) = all.filterNot { it.done }.sortedBy { it.at }

    /** Selesai. Yang berulang pindah ke waktu berikutnya. */
    fun finish(r: Reminder, now: LocalDateTime): Reminder =
        if (r.repeat == Repeat.NONE) r.copy(done = true) else r.copy(at = WhenText.next(r.from, r.repeat, maxOf(now, r.at)))

    fun snooze(r: Reminder, minutes: Long, now: LocalDateTime): Reminder = r.copy(at = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(minutes), done = false)

    /** Alarm berikutnya setelah [now]; null = tidak ada. */
    fun nextAlarm(all: List<Reminder>, now: LocalDateTime): LocalDateTime? = all.filter { !it.done && it.at.isAfter(now) }.minOfOrNull { it.at }

    /** Yang jamnya sudah tiba. */
    fun due(all: List<Reminder>, now: LocalDateTime): List<Reminder> =
        all.filter { !it.done && !it.at.isAfter(now) && it.at.isAfter(now.minusHours(LATE_HOURS)) }.sortedBy { it.at }

    /** "Hari ini 10.00", "Besok 08.00", "Jum, 2 Jan 10.00". */
    fun whenLabel(at: LocalDateTime, today: LocalDate): String {
        val time = at.format(DateTimeFormatter.ofPattern(I18n.clock, I18n.locale))
        return when (ChronoUnit.DAYS.between(today, at.toLocalDate())) {
            0L -> tr("Hari ini %1\$s", time)
            1L -> tr("Besok %1\$s", time)
            -1L -> tr("Kemarin %1\$s", time)
            else -> at.format(DateTimeFormatter.ofPattern(if (at.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy", I18n.locale)) + " " + time
        }
    }

    fun repeatLabel(r: Repeat): String = when (r) {
        Repeat.NONE -> tr("Sekali")
        Repeat.DAILY -> tr("Tiap hari")
        Repeat.WEEKLY -> tr("Tiap minggu")
        Repeat.MONTHLY -> tr("Tiap bulan")
    }

    // ---------------------------------------------------------------- berkas

    fun json(r: Reminder): JSONObject = JSONObject().put("id", r.id).put("text", r.text).put("at", r.at.toString()).put("page", r.pageId)
        .put("l", r.l.toDouble()).put("t", r.t.toDouble()).put("r", r.r.toDouble()).put("b", r.b.toDouble())
        .put("repeat", r.repeat.code).put("done", r.done).apply { if (r.from != r.at) put("from", r.from.toString()) }

    fun toJson(all: List<Reminder>): JSONArray = JSONArray().apply { all.forEach { put(json(it)) } }

    fun fromJson(a: JSONArray?): List<Reminder> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        fun time(k: String) = runCatching { LocalDateTime.parse(o.optString(k)) }.getOrNull()
        val at = time("at") ?: return@mapNotNull null
        val id = o.optString("id"); val text = clean(o.optString("text"))
        if (id.isEmpty() || text.isEmpty()) return@mapNotNull null
        fun f(k: String) = o.optDouble(k, 0.0).toFloat()
        Reminder(id, text, at, o.optString("page"), f("l"), f("t"), f("r"), f("b"), Repeat.of(o.optString("repeat")), o.optBoolean("done"), time("from") ?: at)
    }.distinctBy { it.id }.take(MAX)

    fun load(file: File): List<Reminder> =
        if (!file.exists()) emptyList() else fromJson(runCatching { JSONArray(file.readText()) }.getOrNull())

    /** Ubah isi [file]; aman dipanggil dari notifikasi, editor, dan sinkron bersamaan. Mengembalikan isi akhirnya. */
    @Synchronized
    fun update(file: File, change: (List<Reminder>) -> List<Reminder>): List<Reminder> {
        val before = load(file)
        val after = change(before).distinctBy { it.id }.take(MAX)
        if (after == before) return before
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(after).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        _version.value++
        return after
    }

    fun put(file: File, r: Reminder) = update(file) { all -> if (all.any { it.id == r.id }) all.map { if (it.id == r.id) r else it } else all + r }

    /** Buang yang selesai lebih dari [KEEP_DAYS] hari lalu. */
    fun tidy(all: List<Reminder>, now: LocalDateTime) = all.filterNot { it.done && it.at.isBefore(now.minusDays(KEEP_DAYS)) }
}
