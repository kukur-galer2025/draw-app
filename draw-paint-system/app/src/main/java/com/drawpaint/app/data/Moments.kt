package com.drawpaint.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.File
import kotlin.math.abs

/**
 * Bagian penting di rekaman ("ini keluar di ujian"): daftar waktu (ms dari awal rekaman) yang ditandai saat merekam
 * atau saat memutar ulang. Tersimpan di samping file audionya; ikut ke perangkat lain di akun yang sama.
 */
object Moments {
    /** Diputar dari sebelum tanda: ucapan yang penting biasanya terdengar tepat sebelum tombol ditekan. */
    const val LEAD_MS = 5000L
    /** Tekanan berulang dalam waktu ini dianggap satu tanda. */
    const val MERGE_MS = 2000L
    const val MAX = 500

    private val _version = MutableStateFlow(0)
    /** Naik setiap tanda berubah (bisa dari notifikasi), supaya tampilan memuat ulang. */
    val version: StateFlow<Int> = _version

    fun add(all: List<Long>, ms: Long): List<Long> =
        if (ms < 0 || all.size >= MAX || all.any { abs(it - ms) < MERGE_MS }) all else (all + ms).sorted()

    /** Mulai memutar dari sini untuk tanda [ms]. */
    fun playFrom(ms: Long) = (ms - LEAD_MS).coerceAtLeast(0L)

    /**
     * Indeks kalimat transkrip yang ditandai: yang diucapkan dalam [LEAD_MS] sebelum tanda; kalau saat itu hening,
     * kalimat terakhir sebelumnya.
     */
    fun segments(segments: List<TranscriptSegment>, moments: List<Long>): Set<Int> {
        val out = HashSet<Int>()
        for (m in moments) {
            val from = playFrom(m)
            val hit = segments.indices.filter { segments[it].startMs <= m && segments[it].endMs > from }
            if (hit.isNotEmpty()) out.addAll(hit)
            else segments.indexOfLast { it.startMs <= m }.takeIf { it >= 0 }?.let(out::add)
        }
        return out
    }

    fun parse(text: String?): List<Long> {
        val a = runCatching { JSONArray(text?.trim().orEmpty()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map { a.optLong(it, -1L) }.filter { it >= 0 }.distinct().sorted().take(MAX)
    }

    fun load(file: File): List<Long> = if (file.exists()) parse(runCatching { file.readText() }.getOrNull()) else emptyList()

    /** Ubah tanda di [file] (aman dipanggil dari notifikasi dan editor bersamaan). Mengembalikan daftar baru. */
    @Synchronized
    fun update(file: File, change: (List<Long>) -> List<Long>): List<Long> {
        val before = load(file)
        val after = change(before)
        if (after != before) {
            file.parentFile?.mkdirs()
            file.writeText(JSONArray(after).toString())
            _version.value++
        }
        return after
    }
}
