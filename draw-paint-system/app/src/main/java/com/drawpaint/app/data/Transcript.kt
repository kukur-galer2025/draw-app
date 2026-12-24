package com.drawpaint.app.data

import com.drawpaint.app.tr
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Satu potongan ucapan dalam rekaman: [startMs]–[endMs] dari awal rekaman. */
data class TranscriptSegment(val startMs: Long, val endMs: Long, val text: String)

/**
 * Transkrip rekaman kuliah, dibuat di perangkat oleh pengenal suara Android.
 * [doneMs] < durasi rekaman berarti belum selesai (bisa dilanjutkan).
 */
data class Transcript(
    val language: String,
    val updatedAt: Long,
    val segments: List<TranscriptSegment>,
    val doneMs: Long,
    val complete: Boolean,
) {
    val text get() = segments.joinToString(" ") { it.text }

    /** Potongan yang sedang diucapkan pada [posMs]; null bila di jeda. */
    fun at(posMs: Long): TranscriptSegment? = segments.lastOrNull { it.startMs <= posMs && posMs < it.endMs }

    /**
     * Teks biasa untuk dibagikan: judul, waktu rekam, lalu satu kalimat per baris dengan waktunya,
     * misal `[12:05] aturan rantai`. Kalimat di [important] (bagian penting) diberi ★. [recordedAt] sudah diformat oleh pemanggil (zona waktu perangkat).
     */
    fun toText(title: String, recordedAt: String?, important: Set<Int> = emptySet()): String = buildString {
        append(tr("Transkrip: ")).append(title).append('\n')
        if (!recordedAt.isNullOrBlank()) append(tr("Direkam: ")).append(recordedAt).append('\n')
        append(tr("Bahasa: ")).append(if (language.startsWith("en")) "English" else tr("Indonesia")).append('\n')
        append('\n')
        if (segments.isEmpty()) append(tr("(Tidak ada ucapan yang dikenali.)\n"))
        segments.forEachIndexed { i, s -> append('[').append(clock(s.startMs)).append("] ").append(if (i in important) "★ " else "").append(s.text).append('\n') }
    }

    /** Kalimat ke-[index] diganti [text] (kosong = dihapus); [now] jadi waktu ubah supaya menang saat sinkron. */
    fun edit(index: Int, text: String, now: Long): Transcript {
        val clean = text.trim().take(MAX_TEXT)
        val list = segments.toMutableList()
        if (index !in list.indices) return this
        if (clean.isEmpty()) list.removeAt(index) else list[index] = list[index].copy(text = clean)
        return copy(segments = list, updatedAt = maxOf(now, updatedAt + 1))
    }

    fun toJson(): JSONObject = JSONObject().put("v", 1).put("language", language).put("updated_at", updatedAt)
        .put("done_ms", doneMs).put("complete", complete)
        .put("segments", segmentsJson(segments))

    companion object {
        const val LANGUAGE_ID = "id-ID"
        const val LANGUAGE_EN = "en-US"
        /** 0:05, 12:05, atau 1:02:05. */
        fun clock(ms: Long): String {
            val s = ms / 1000
            val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }

        /** Batas panjang satu kalimat, sama dengan server. */
        const val MAX_TEXT = 2000

        fun segmentsJson(segments: List<TranscriptSegment>): JSONArray = JSONArray().apply {
            segments.forEach { put(JSONObject().put("start_ms", it.startMs).put("end_ms", it.endMs).put("text", it.text)) }
        }

        fun segmentsFrom(a: JSONArray?): List<TranscriptSegment> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val text = o.optString("text").trim()
            if (text.isEmpty()) null else TranscriptSegment(o.optLong("start_ms"), o.optLong("end_ms"), text)
        }

        fun fromJson(o: JSONObject): Transcript = Transcript(
            o.optString("language", LANGUAGE_ID), o.optLong("updated_at"), segmentsFrom(o.optJSONArray("segments")),
            o.optLong("done_ms"), o.optBoolean("complete", true),
        )

        /** Transkrip dari server (selalu dianggap selesai). */
        fun fromServer(o: JSONObject): Transcript? {
            if (!o.has("segments")) return null
            val segments = segmentsFrom(o.optJSONArray("segments"))
            return Transcript(o.optString("language", LANGUAGE_ID), o.optLong("updated_at"), segments, segments.maxOfOrNull { it.endMs } ?: 0, true)
        }

        fun file(notebooks: NotebookStore, nb: Notebook, recId: String): File =
            File(notebooks.audioFile(nb, recId).parentFile, "$recId.transcript.json")

        fun load(notebooks: NotebookStore, nb: Notebook, recId: String): Transcript? =
            file(notebooks, nb, recId).takeIf { it.exists() }?.let { f -> runCatching { fromJson(JSONObject(f.readText())) }.getOrNull() }

        fun save(notebooks: NotebookStore, nb: Notebook, recId: String, t: Transcript) {
            val f = file(notebooks, nb, recId)
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(t.toJson().toString())
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }
}

/** Potongan audio yang dikenali satu per satu. [silent] = tidak ada suara, dilewati. */
data class AudioChunk(val startMs: Long, val endMs: Long, val silent: Boolean)

object TranscriptChunker {
    const val FRAME_MS = 100
    const val MAX_MS = 25_000L
    const val MIN_MS = 8_000L
    /** RMS (0..1) di bawah ini dianggap hening. */
    const val SILENCE = 0.01f

    /**
     * Bagi audio menjadi potongan ≤ [MAX_MS], dipotong di bagian paling hening antara [MIN_MS] dan [MAX_MS]
     * supaya kata tidak terpotong. [rms] = kekerasan suara per [FRAME_MS].
     */
    fun split(rms: FloatArray, maxMs: Long = MAX_MS, minMs: Long = MIN_MS): List<AudioChunk> {
        val total = rms.size.toLong() * FRAME_MS
        val out = ArrayList<AudioChunk>()
        var start = 0L
        while (start < total) {
            val end = if (total - start <= maxMs) total else {
                val from = ((start + minMs) / FRAME_MS).toInt()
                val to = min(rms.size - 1, ((start + maxMs) / FRAME_MS).toInt())
                var best = to
                for (i in from..to) if (rms[i] < rms[best]) best = i
                best.toLong() * FRAME_MS
            }
            val a = (start / FRAME_MS).toInt(); val b = max(a + 1, (end / FRAME_MS).toInt())
            val loud = (a until min(b, rms.size)).any { rms[it] >= SILENCE }
            out.add(AudioChunk(start, end, !loud))
            start = end
        }
        return out
    }

    /**
     * Teks hasil satu potongan bisa terdiri dari beberapa kalimat (hasil per segmen pengenal suara).
     * Waktunya dibagi sebanding panjang teks supaya mengetuk kalimat kedua tidak mulai dari awal potongan.
     */
    fun spread(chunk: AudioChunk, texts: List<String>): List<TranscriptSegment> {
        val clean = texts.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return emptyList()
        val totalChars = clean.sumOf { it.length }.toFloat()
        val span = chunk.endMs - chunk.startMs
        var at = chunk.startMs
        return clean.mapIndexed { i, t ->
            val end = if (i == clean.lastIndex) chunk.endMs else at + (span * (t.length / totalChars)).toLong()
            TranscriptSegment(at, end, t).also { at = end }
        }
    }
}

/** Mencari di transkrip dan menyambungkan ucapan ke tulisan yang dibuat pada saat yang sama. */
object TranscriptSearch {
    /** Tanda tulisan rekaman [recId] yang paling dekat dengan waktu [ms] (sebelumnya didahulukan). */
    fun nearestMark(marks: List<AudioMark>, recId: String, ms: Long): AudioMark? {
        val own = marks.filter { it.recordingId == recId }
        return own.filter { it.timeMs <= ms }.maxByOrNull { it.timeMs } ?: own.minByOrNull { it.timeMs }
    }

    fun matches(t: Transcript, query: String): List<TranscriptSegment> {
        val q = TextMatch.normalize(query)
        if (q.length < 2) return emptyList()
        return t.segments.filter { TextMatch.normalize(it.text).contains(q) }
    }
}
