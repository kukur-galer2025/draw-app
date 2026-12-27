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

    /**
     * Gabungkan kotak goresan [l, t, r, b] yang berdekatan di baris yang sama, supaya sorotannya per kata atau frasa,
     * bukan per huruf. Aturan yang sama dipakai penampil web (joinWords di public/viewer.js).
     */
    fun words(boxes: List<FloatArray>): List<FloatArray> {
        val out = boxes.mapTo(ArrayList()) { it.copyOf() }
        fun join(i: Int, j: Int) {
            val a = out[i]; val b = out[j]
            a[0] = minOf(a[0], b[0]); a[1] = minOf(a[1], b[1]); a[2] = maxOf(a[2], b[2]); a[3] = maxOf(a[3], b[3])
            out.removeAt(j)
        }
        // Huruf yang bersebelahan. Kotak yang membesar bisa menyentuh yang tadinya jauh, jadi diulang dari awal.
        var i = 0
        while (i < out.size) {
            val j = (i + 1 until out.size).firstOrNull { beside(out[i], out[it]) }
            if (j == null) i++ else { join(i, j); i = 0 }
        }
        // Titik, koma, dan tanda kecil lain ikut kata terdekatnya.
        i = 0
        while (i < out.size) {
            val a = out[i]
            val host = out.indices.filter { it != i && height(a) < height(out[it]) * SMALL }.minByOrNull { distance(a, out[it]) }
            if (host == null || distance(a, out[host]) > height(out[host]) * REACH) i++ else { join(minOf(i, host), maxOf(i, host)); i = 0 }
        }
        return out
    }

    private fun height(b: FloatArray) = b[3] - b[1]
    private fun gapX(a: FloatArray, b: FloatArray) = maxOf(a[0], b[0]) - minOf(a[2], b[2])
    private fun gapY(a: FloatArray, b: FloatArray) = maxOf(a[1], b[1]) - minOf(a[3], b[3])
    private fun distance(a: FloatArray, b: FloatArray) = kotlin.math.hypot(maxOf(0f, gapX(a, b)), maxOf(0f, gapY(a, b)))
    private fun beside(a: FloatArray, b: FloatArray) =
        -gapY(a, b) >= minOf(height(a), height(b)) * 0.5f && gapX(a, b) <= maxOf(height(a), height(b)) * REACH

    private const val REACH = 0.9f
    private const val SMALL = 0.45f
}
