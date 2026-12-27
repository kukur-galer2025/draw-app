package com.drawpaint.app.data

import com.drawpaint.app.tr
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.drawpaint.app.data.cloud.StudySync

/** Satu sisi kartu: area di halaman buku (piksel halaman), atau [text] yang diketik. Kartu bertulisan tetap menempel di halaman asalnya. */
data class CardSide(val pageId: String, val l: Float, val t: Float, val r: Float, val b: Float, val text: String? = null) {
    val width get() = r - l
    val height get() = b - t

    companion object { fun written(pageId: String, text: String) = CardSide(pageId, 0f, 0f, 0f, 0f, text.trim().take(Flashcards.MAX_TEXT)) }
}

/**
 * Kartu hafalan: pertanyaan dan jawabannya (boleh di halaman berbeda) dari tulisan sendiri atau diketik, dengan jadwal
 * ulang ala SM-2. [intervalDays] 0 = masih tahap belajar (diulang dalam hitungan menit).
 */
data class Flashcard(
    val id: String,
    val front: CardSide,
    val back: CardSide,
    val created: Long,
    val due: Long = 0L,
    val intervalDays: Int = 0,
    val ease: Float = Flashcards.START_EASE,
    val reps: Int = 0,
    val lapses: Int = 0,
) {
    val isNew get() = reps == 0 && lapses == 0
    val written get() = front.text != null || back.text != null
}

enum class Grade { AGAIN, HARD, GOOD, EASY }

object Flashcards {
    const val START_EASE = 2.5f
    const val MIN_EASE = 1.3f
    const val MAX_INTERVAL_DAYS = 365
    const val MAX_PER_NOTEBOOK = 5000
    /** Huruf terbanyak di satu sisi kartu bertulisan (sama dengan server). */
    const val MAX_TEXT = 2000
    const val DAY_MS = 24L * 60 * 60 * 1000
    /** Kartu yang lupa muncul lagi setelah ini di sesi yang sama. */
    const val RELEARN_MS = 10L * 60 * 1000

    /** Satu penulis berurutan: buat-lalu-hapus kartu dengan cepat tidak boleh tertukar urutannya. */
    val writer = Dispatchers.IO.limitedParallelism(1)

    fun create(front: CardSide, back: CardSide, now: Long = System.currentTimeMillis()) =
        Flashcard(UUID.randomUUID().toString(), front.normalized(), back.normalized(), created = now, due = now)

    /** Kartu bertulisan (halaman, pertanyaan, jawaban) sesuai urutannya; yang salah satu sisinya kosong dilewati. */
    fun write(list: List<Triple<String, String, String>>, now: Long = System.currentTimeMillis()): List<Flashcard> =
        list.filter { it.second.isNotBlank() && it.third.isNotBlank() }.mapIndexed { i, (page, front, back) ->
            create(CardSide.written(page, front), CardSide.written(page, back), now + i).copy(due = now)
        }

    private fun CardSide.normalized() = copy(l = min(l, r), t = min(t, b), r = max(l, r), b = max(t, b))

    /** Jadwal berikutnya setelah dinilai [grade] pada waktu [now]. */
    fun review(card: Flashcard, grade: Grade, now: Long = System.currentTimeMillis()): Flashcard = when (grade) {
        Grade.AGAIN -> card.copy(
            due = now + RELEARN_MS, intervalDays = 0, reps = 0, lapses = card.lapses + 1,
            ease = max(MIN_EASE, card.ease - 0.2f),
        )
        else -> {
            val days = nextInterval(card, grade)
            val ease = when (grade) {
                Grade.HARD -> max(MIN_EASE, card.ease - 0.15f)
                Grade.EASY -> card.ease + 0.15f
                else -> card.ease
            }
            card.copy(due = now + days * DAY_MS, intervalDays = days, reps = card.reps + 1, ease = ease)
        }
    }

    /** Jarak hari berikutnya untuk [grade] (bukan AGAIN); dipakai juga untuk label tombol. */
    fun nextInterval(card: Flashcard, grade: Grade): Int {
        val good = when (card.reps) {
            0 -> 1
            1 -> 3
            else -> (card.intervalDays * card.ease).roundToInt()
        }
        val days = when (grade) {
            Grade.AGAIN -> 0
            Grade.HARD -> if (card.reps == 0) 1 else max(card.intervalDays + 1, (card.intervalDays * 1.2f).roundToInt())
            Grade.GOOD -> max(good, card.intervalDays + 1)
            Grade.EASY -> max(if (card.reps == 0) 4 else (good * 1.3f).roundToInt(), card.intervalDays + 2)
        }
        return days.coerceIn(0, MAX_INTERVAL_DAYS)
    }

    /** Kapan kartu terakhir dinilai (dihitung balik dari jadwalnya); kartu baru = waktu dibuat. */
    fun lastReview(c: Flashcard): Long = when {
        c.isNew -> c.created
        c.intervalDays == 0 -> c.due - RELEARN_MS
        else -> c.due - c.intervalDays * DAY_MS
    }

    /** Kartu yang perlu diulang sekarang: jatuh tempo paling lama dulu. */
    fun due(all: List<Flashcard>, now: Long = System.currentTimeMillis()) = all.filter { it.due <= now }.sortedBy { it.due }

    /** Kartu yang kedua sisinya masih ada di buku (halaman yang dihapus membuat kartunya tidak dipakai). */
    fun valid(all: List<Flashcard>, pages: Collection<String>): List<Flashcard> {
        val set = pages.toHashSet()
        return all.filter { it.front.pageId in set && it.back.pageId in set }
    }

    fun on(all: List<Flashcard>, pageId: String) = all.filter { it.front.pageId == pageId || it.back.pageId == pageId }

    /** Label jarak waktu singkat untuk tombol penilaian. */
    fun intervalLabel(days: Int): String = when {
        days <= 0 -> tr("<10 mnt")
        days < 30 -> tr("%1\$s hr", days)
        days < 365 -> tr("%1\$s bln", (days / 30f).roundToInt().coerceAtLeast(1))
        else -> tr("%1\$s thn", (days / 365f).roundToInt().coerceAtLeast(1))
    }

    // ---------------------------------------------------------------- penyimpanan

    private fun sideJson(s: CardSide) = if (s.text != null) JSONObject().put("page", s.pageId).put("text", s.text) else JSONObject().put("page", s.pageId)
        .put("l", s.l.toDouble()).put("t", s.t.toDouble()).put("r", s.r.toDouble()).put("b", s.b.toDouble())

    private fun sideFrom(o: JSONObject?): CardSide? {
        o ?: return null
        val text = o.opt("text") as? String
        if (text != null) return CardSide.written(o.optString("page"), text).takeIf { it.pageId.isNotEmpty() && !it.text.isNullOrEmpty() }
        val s = CardSide(o.optString("page"), o.optDouble("l").toFloat(), o.optDouble("t").toFloat(),
            o.optDouble("r").toFloat(), o.optDouble("b").toFloat())
        return s.takeIf { it.pageId.isNotEmpty() && it.r > it.l && it.b > it.t && listOf(it.l, it.t, it.r, it.b).none(Float::isNaN) }
    }

    fun toJson(all: List<Flashcard>): String = JSONArray().apply {
        all.forEach { c ->
            put(JSONObject().put("id", c.id).put("front", sideJson(c.front)).put("back", sideJson(c.back))
                .put("created", c.created).put("due", c.due).put("interval", c.intervalDays)
                .put("ease", c.ease.toDouble()).put("reps", c.reps).put("lapses", c.lapses))
        }
    }.toString()

    fun fromJson(text: String?): List<Flashcard> {
        val a = runCatching { JSONArray(text?.trim().orEmpty()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val front = sideFrom(o.optJSONObject("front")) ?: return@mapNotNull null
            val back = sideFrom(o.optJSONObject("back")) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Flashcard(id, front, back, created = o.optLong("created"), due = o.optLong("due"),
                intervalDays = o.optInt("interval").coerceIn(0, MAX_INTERVAL_DAYS),
                ease = o.optDouble("ease", START_EASE.toDouble()).toFloat().coerceAtLeast(MIN_EASE),
                reps = o.optInt("reps").coerceAtLeast(0), lapses = o.optInt("lapses").coerceAtLeast(0))
        }.take(MAX_PER_NOTEBOOK)
    }

    fun load(file: File): List<Flashcard> = if (!file.exists()) emptyList() else fromJson(runCatching { file.readText() }.getOrNull())

    /**
     * Simpan perubahan dari [before] ke [after] di atas isi [file] saat ini, supaya kartu yang baru datang dari
     * perangkat lain tidak tertimpa. Mengembalikan isi akhirnya.
     */
    @Synchronized
    fun commit(file: File, before: List<Flashcard>, after: List<Flashcard>): List<Flashcard> {
        val disk = load(file)
        val out = if (disk == before) after else StudySync.mergeCards(before, after, disk)
        save(file, out)
        return out
    }

    fun save(file: File, all: List<Flashcard>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(all))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
