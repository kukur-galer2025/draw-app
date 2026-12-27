package com.drawpaint.app.data

import java.io.File

/** Bagian hening di rekaman, untuk dilewati saat memutar. */
object Silence {
    /** Jeda lebih pendek dari ini tetap diputar supaya bicaranya terdengar wajar. */
    const val MIN_MS = 1_500L
    /** Sisa jeda di awal dan akhir bagian yang dilewati: ujung kata tidak terpotong. */
    const val PAD_MS = 300L

    /**
     * Bagian yang boleh dilewati dari kekerasan suara [rms] per [TranscriptChunker.FRAME_MS]. Batas hening dihitung dari
     * rekamannya sendiri, karena tiap ruangan punya dengung sendiri dan jarak pembicara ke HP berbeda-beda.
     */
    fun ranges(rms: FloatArray): List<LongRange> {
        if (rms.isEmpty()) return emptyList()
        val sorted = rms.sortedArray()
        fun at(p: Float) = sorted[((sorted.size - 1) * p).toInt()]
        val floor = at(0.1f); val loud = at(0.9f)
        // Tidak ada beda jelas antara suara dan jeda: lebih baik tidak melewati apa pun.
        if (loud < 0.002f || loud < floor * 2.5f) return emptyList()
        val limit = (floor + 0.12f * (loud - floor)).coerceIn(0.001f, 0.05f)
        val out = ArrayList<LongRange>()
        var start = -1
        for (i in 0..rms.size) {
            val quiet = i < rms.size && rms[i] <= limit
            if (quiet && start < 0) start = i
            if (!quiet && start >= 0) {
                val a = start.toLong() * TranscriptChunker.FRAME_MS; val b = i.toLong() * TranscriptChunker.FRAME_MS
                if (b - a >= MIN_MS) out.add(a + PAD_MS..b - PAD_MS)
                start = -1
            }
        }
        return out
    }

    /** Tujuan lompatan bila [ms] ada di bagian hening; null = putar terus. */
    fun skipFrom(ranges: List<LongRange>, ms: Long): Long? {
        val i = ranges.binarySearch { r -> if (r.last <= ms) -1 else if (r.first > ms) 1 else 0 }
        // Sisa yang sangat pendek tidak sepadan dengan lompatannya.
        return if (i >= 0) ranges[i].last.takeIf { it - ms > 200 } else null
    }

    fun total(ranges: List<LongRange>): Long = ranges.sumOf { it.last - it.first }

    /** Bagian hening file [audio]; hasilnya disimpan di [cacheDir] karena rekaman panjang perlu waktu. Memblokir. */
    fun load(cacheDir: File, audio: File, keepGoing: () -> Boolean = { true }): List<LongRange> {
        val dir = File(cacheDir, "silence").apply { mkdirs() }
        val name = audio.nameWithoutExtension
        val file = File(dir, "$name-${audio.length()}.txt")
        if (file.exists()) return parse(file.readText())
        val found = ranges(SpeechTranscriber.decode(audio, null, keepGoing))
        dir.listFiles().orEmpty().filter { it.name.startsWith("$name-") }.forEach { it.delete() } // rekaman yang sama saat masih lebih pendek
        file.writeText(found.joinToString("\n") { "${it.first},${it.last}" })
        return found
    }

    private fun parse(text: String): List<LongRange> = text.lines().mapNotNull { l ->
        val (a, b) = l.split(',').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return@mapNotNull null
        a..b
    }
}
