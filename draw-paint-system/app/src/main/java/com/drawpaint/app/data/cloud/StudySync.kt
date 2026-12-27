package com.drawpaint.app.data.cloud

import com.drawpaint.app.data.CardSide
import com.drawpaint.app.data.Exam
import com.drawpaint.app.data.Exams
import com.drawpaint.app.data.Flashcard
import com.drawpaint.app.data.Flashcards
import com.drawpaint.app.data.Moments
import com.drawpaint.app.data.NotebookStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Data belajar satu buku. Kunci [moments] = id rekaman; id halaman dan rekaman bisa lokal atau server, tergantung pemakaian. */
data class StudyData(
    val cards: List<Flashcard> = emptyList(),
    val exams: List<Exam> = emptyList(),
    val moments: Map<String, List<Long>> = emptyMap(),
) {
    /** Isi yang sama, tidak peduli urutannya. */
    fun sameAs(o: StudyData) = cards.associateBy { it.id } == o.cards.associateBy { it.id } &&
        exams.toSet() == o.exams.toSet() && moments.filterValues { it.isNotEmpty() } == o.moments.filterValues { it.isNotEmpty() }

    /** Kartu bertulisan dikirim terpisah: aplikasi 0.10 ke bawah tidak mengenalnya dan akan menghapusnya dari "cards". */
    fun toJson(): JSONObject = JSONObject()
        .put("cards", JSONArray(Flashcards.toJson(cards.filterNot { it.written })))
        .put(WRITTEN, JSONArray(Flashcards.toJson(cards.filter { it.written })))
        .put("exams", Exams.toJson(exams))
        .put("moments", JSONObject().apply { moments.forEach { (k, v) -> if (v.isNotEmpty()) put(k, JSONArray(v)) } })

    companion object {
        /** Server sebelum 0.11 tidak mengirim ini dan tidak menyimpannya. */
        const val WRITTEN = "typed"

        fun fromJson(o: JSONObject): StudyData = StudyData(
            Flashcards.fromJson(o.optJSONArray("cards")?.toString()) + Flashcards.fromJson(o.optJSONArray(WRITTEN)?.toString()),
            Exams.fromJson(o.optJSONArray("exams")),
            o.optJSONObject("moments")?.let { m -> m.keys().asSequence().associateWith { Moments.parse(m.optJSONArray(it)?.toString()) } }.orEmpty()
                .filterValues { it.isNotEmpty() },
        )
    }
}

/** Tempat data belajar satu buku di perangkat ini (id lokal). */
interface StudyFiles {
    /** Hasil sinkron terakhir: dasar untuk mengetahui apa yang berubah di sisi mana. */
    val baseFile: File
    /** [recordings] = id rekaman lokal yang tersambung ke server. */
    fun read(recordings: Collection<String>): StudyData
    /** Ganti isinya dengan hasil [change] (menerima isi saat itu, dijalankan tanpa bisa disela penyimpanan lain). */
    fun update(recordings: Collection<String>, change: (StudyData) -> StudyData)
}

class NotebookStudyFiles(private val notebooks: NotebookStore, private val nbId: String) : StudyFiles {
    override val baseFile get() = File(notebooks.cardsFile(nbId).parentFile, StudySync.BASE)

    override fun read(recordings: Collection<String>) = StudyData(
        synchronized(Flashcards) { Flashcards.load(notebooks.cardsFile(nbId)) },
        notebooks.load(nbId).exams,
        recordings.associateWith { Moments.load(notebooks.momentsFile(nbId, it)) }.filterValues { it.isNotEmpty() },
    )

    override fun update(recordings: Collection<String>, change: (StudyData) -> StudyData) {
        val before = read(recordings)
        val after = change(before)
        if (after.cards != before.cards) Flashcards.commit(notebooks.cardsFile(nbId), before.cards, after.cards)
        if (after.exams != before.exams) notebooks.updateLocal(notebooks.load(nbId)) { it.copy(exams = after.exams) }
        for (rec in before.moments.keys + after.moments.keys) {
            val list = after.moments[rec].orEmpty()
            if (list != before.moments[rec].orEmpty()) Moments.update(notebooks.momentsFile(nbId, rec)) { list }
        }
    }
}

/**
 * Sinkron kartu hafalan, tanggal ujian, dan tanda ★ rekaman antar perangkat pengguna yang sama (tidak ke kolaborator).
 *
 * Tiap isi digabung satu per satu terhadap hasil sinkron terakhir, jadi latihan di HP dan di tablet sama-sama tersimpan.
 * Server menolak (409) kalau perangkat lain menyimpan lebih dulu; hasilnya digabung ulang.
 */
object StudySync {
    internal const val BASE = "study_sync.json"

    /** Hasil sinkron terakhir (id server). [waiting] = kartu/rekaman yang belum bisa dipasang karena halaman/rekamannya belum ada di sini. */
    private data class Base(val version: Long, val data: StudyData, val waiting: Set<String>)

    data class Result(val examsChanged: Boolean)

    suspend fun sync(api: CloudApi, link: CloudLink, files: StudyFiles, remoteVersion: Long): Result {
        val base = loadBase(files.baseFile)
        val path = "/api/v1/notebooks/${link.remoteId}/study"
        val start = files.read(link.recordings.keys)
        val localView = withWaiting(toRemote(start, link), base, link)
        val arrived = base.data.cards.any { it.id in base.waiting && cardToLocal(it, link) != null } ||
            base.data.moments.keys.any { it in base.waiting && link.localRecording(it) != null }
        if (remoteVersion == base.version && !arrived && localView.sameAs(base.data)) return Result(false)

        var version = base.version
        var remote = base.data
        var written = true
        if (remoteVersion != base.version) {
            val res = api.get(path)
            version = res.optLong("version"); remote = StudyData.fromJson(res); written = res.has(StudyData.WRITTEN)
        }
        var merged = merge(base.data, localView, remote)
        var tries = 0
        while (!merged.sameAs(remote)) {
            try {
                val res = api.put(path, merged.toJson().put("base_version", version))
                version = res.optLong("version"); written = res.has(StudyData.WRITTEN)
                break
            } catch (e: ApiException) {
                val body = e.body
                if (e.status != 409 || body == null || !body.has("version") || ++tries > 3) throw e
                version = body.optLong("version"); remote = StudyData.fromJson(body)
                merged = merge(base.data, localView, remote)
            }
        }

        val result = toLocal(merged, start, link)
        var examsChanged = false
        // Yang berubah di perangkat selama menunggu server ikut dipertahankan.
        files.update(link.recordings.keys) { now -> merge(start, now, result).also { examsChanged = it.exams != now.exams } }
        val waiting = merged.cards.filter { cardToLocal(it, link) == null }.map { it.id } + merged.moments.keys.filter { link.localRecording(it) == null }
        // Server lama membuang kartu bertulisan: jangan dianggap sudah terkirim, supaya nanti tidak terbaca sebagai dihapus di sana.
        val saved = if (written) merged else merged.copy(cards = merged.cards.filterNot { it.written })
        saveBase(files.baseFile, Base(version, saved, waiting.toSet()))
        return Result(examsChanged)
    }

    // ---------------------------------------------------------------- gabungan

    /** Gabungan tiga arah: perubahan [local] dan [remote] sejak [base]. */
    fun merge(base: StudyData, local: StudyData, remote: StudyData) = StudyData(
        mergeCards(base.cards, local.cards, remote.cards),
        mergeSet(base.exams, local.exams, remote.exams).sortedBy { it.date }.take(Exams.MAX),
        (remote.moments.keys + local.moments.keys).associateWith {
            mergeSet(base.moments[it].orEmpty(), local.moments[it].orEmpty(), remote.moments[it].orEmpty()).sorted().take(Moments.MAX)
        }.filterValues { it.isNotEmpty() },
    )

    fun mergeCards(base: List<Flashcard>, local: List<Flashcard>, remote: List<Flashcard>): List<Flashcard> {
        val b = base.associateBy { it.id }; val l = local.associateBy { it.id }; val r = remote.associateBy { it.id }
        return (l.keys + r.keys).mapNotNull { id ->
            val bc = b[id]; val lc = l[id]; val rc = r[id]
            when {
                lc == rc || lc == bc -> rc
                rc == bc -> lc
                // Dihapus di satu sisi: tetap terhapus walau sempat dilatih di sisi lain.
                lc == null || rc == null -> if (bc == null) lc ?: rc else null
                else -> {
                    val (last, other) = if (Flashcards.lastReview(lc) >= Flashcards.lastReview(rc)) lc to rc else rc to lc
                    // Diperbaiki di satu perangkat dan dilatih di perangkat lain: dua-duanya dipakai.
                    if (bc != null && last.front == bc.front && last.back == bc.back) last.copy(front = other.front, back = other.back) else last
                }
            }
        }.sortedBy { it.created }.take(Flashcards.MAX_PER_NOTEBOOK)
    }

    private fun <T> mergeSet(base: List<T>, local: List<T>, remote: List<T>): List<T> {
        val b = base.toSet(); val l = local.toSet(); val r = remote.toSet()
        return (r + l).filter { if (it in b) it in l && it in r else true }
    }

    // ---------------------------------------------------------------- id lokal <-> server

    private fun mapCard(c: Flashcard, page: (String) -> String?): Flashcard? {
        fun side(s: CardSide) = page(s.pageId)?.let { s.copy(pageId = it) }
        return c.copy(front = side(c.front) ?: return null, back = side(c.back) ?: return null)
    }

    private fun cardToLocal(c: Flashcard, link: CloudLink) = mapCard(c, link::localPage)

    private fun toRemote(d: StudyData, link: CloudLink) = StudyData(
        d.cards.mapNotNull { mapCard(it, link::remotePage) }, d.exams,
        d.moments.mapNotNull { (rec, list) -> link.recordings[rec]?.let { it to list } }.toMap(),
    )

    /** Isi yang belum bisa dipasang di perangkat ini dianggap tidak berubah, bukan terhapus. */
    private fun withWaiting(d: StudyData, base: Base, link: CloudLink): StudyData {
        val have = d.cards.mapTo(HashSet()) { it.id }
        return d.copy(
            cards = d.cards + base.data.cards.filter { it.id !in have && (it.id in base.waiting || cardToLocal(it, link) == null) },
            moments = d.moments + base.data.moments.filter { (rec, _) -> rec !in d.moments && (rec in base.waiting || link.localRecording(rec) == null) },
        )
    }

    /** Hasil gabungan dengan id lokal, ditambah isi lokal yang halamannya/rekamannya belum terunggah. */
    private fun toLocal(d: StudyData, start: StudyData, link: CloudLink) = StudyData(
        d.cards.mapNotNull { cardToLocal(it, link) } + start.cards.filter { mapCard(it, link::remotePage) == null }, d.exams,
        d.moments.mapNotNull { (rec, list) -> link.localRecording(rec)?.let { it to list } }.toMap() +
            start.moments.filterKeys { it !in link.recordings },
    )

    // ---------------------------------------------------------------- hasil sinkron terakhir

    private fun loadBase(f: File): Base = runCatching {
        val o = JSONObject(f.readText())
        val w = o.getJSONArray("waiting")
        Base(o.getLong("version"), StudyData.fromJson(o), (0 until w.length()).mapTo(HashSet()) { w.getString(it) })
    }.getOrDefault(Base(0, StudyData(), emptySet()))

    private fun saveBase(f: File, base: Base) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(base.data.toJson().put("version", base.version).put("waiting", JSONArray(base.waiting.toList())).toString())
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
