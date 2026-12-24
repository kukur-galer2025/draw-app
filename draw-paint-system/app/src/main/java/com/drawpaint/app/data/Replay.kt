package com.drawpaint.app.data

/**
 * Putar ulang tulisan bersama rekaman: saat rekaman diputar, tulisan yang ditulis pada detik itu
 * disorot, dan halaman ikut berpindah ke tempat tulisan terakhir.
 */
object Replay {
    /** Tulisan dianggap "sedang diucapkan" selama jeda ini setelah waktunya lewat. */
    const val WINDOW_MS = 3000L

    /** Tulisan terakhir di rekaman [recId] yang waktunya sudah lewat pada [posMs]; null bila belum ada. */
    fun current(marks: List<AudioMark>, recId: String, posMs: Long): AudioMark? =
        marks.filter { it.recordingId == recId && it.timeMs <= posMs }.maxByOrNull { it.timeMs }

    /** Tulisan di halaman [pageId] yang ditulis dalam [WINDOW_MS] terakhir sebelum [posMs]. */
    fun active(marks: List<AudioMark>, recId: String, pageId: String, posMs: Long): List<AudioMark> =
        marks.filter { it.recordingId == recId && it.pageId == pageId && it.timeMs <= posMs && it.timeMs > posMs - WINDOW_MS }
}
