package com.drawpaint.app.data

import com.drawpaint.app.engine.Stroke
import com.drawpaint.app.engine.VectorStroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Halaman yang menulis dirinya sendiri lagi di browser, bersama suara penulisnya: kapan tiap goresan ditulis dan di halaman
 * mana. Dibuat jadi berkas di [StoryMaker], diputar di server oleh public/story.js.
 */
object Story {
    /** Satu goresan di halaman ke-[page] cerita; waktunya dalam milidetik sejak cerita dimulai. */
    class Step(val page: Int, val stroke: VectorStroke, val start: Long, val end: Long)

    /** [pages] = halaman buku menurut urutan tampilnya, [show] = saat berpindah ke halaman mana, [from] = awal suaranya di rekaman. */
    class Plan(val pages: List<String>, val steps: List<Step>, val show: List<Pair<Long, Int>>, val length: Long, val from: Long = 0)

    /** Halaman yang ditulisi selama rekaman, menurut urutan pertama kali ditulisi. */
    fun pagesOf(marks: List<AudioMark>): List<String> = marks.sortedBy { it.timeMs }.map { it.pageId }.distinct()

    /** Lama menulisnya, dari waktu yang tercatat di titik-titiknya. */
    internal fun lasting(s: VectorStroke): Long {
        val n = s.points.size / Stroke.POINT_STRIDE
        return if (n < 2) 0 else (s.points[n * Stroke.POINT_STRIDE - 1] - s.points[Stroke.POINT_STRIDE - 1]).toLong().coerceIn(0, LONGEST)
    }

    /**
     * Saat goresan selesai ditulis menurut rekamannya. Yang masih di tempatnya dikenali dari kotaknya. Yang sudah digeser atau
     * dipotong dikenali dari waktu mulainya ([VectorStroke.seed]) dibanding goresan yang sudah dikenali.
     */
    fun times(strokes: List<VectorStroke>, marks: List<AudioMark>, length: Long): Map<VectorStroke, Long> {
        val out = HashMap<VectorStroke, Long>()
        val left = marks.sortedBy { it.timeMs }.toMutableList()
        val rest = ArrayList<VectorStroke>()
        for (s in strokes) {
            val b = box(s) ?: continue
            val m = left.minByOrNull { off(it, b) }?.takeIf { off(it, b) < SAME }
            if (m == null) rest.add(s) else { left.remove(m); out[s] = m.timeMs }
        }
        // Selisih jam goresan dan jam rekaman; berubah setiap kali rekamannya dijeda.
        val known = out.entries.map { (s, at) -> s.seed to at - s.seed - lasting(s) }.sortedBy { it.first }
        for (s in rest) {
            val near = known.minByOrNull { abs(it.first - s.seed) } ?: break
            val at = s.seed + lasting(s) + near.second
            if (abs(near.first - s.seed) <= NEARBY && at in 1..length) out[s] = at
        }
        return out
    }

    /** Sama dengan kotak yang dicatat saat merekam: titik-titiknya ditambah setengah tebal pena. */
    private fun box(s: VectorStroke): FloatArray? {
        if (s.points.size < Stroke.POINT_STRIDE) return null
        val b = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (i in s.points.indices step Stroke.POINT_STRIDE) {
            b[0] = min(b[0], s.points[i]); b[1] = min(b[1], s.points[i + 1]); b[2] = max(b[2], s.points[i]); b[3] = max(b[3], s.points[i + 1])
        }
        val r = s.brush.size / 2
        return floatArrayOf(b[0] - r, b[1] - r, b[2] + r, b[3] + r)
    }
    private fun off(m: AudioMark, b: FloatArray) = maxOf(maxOf(abs(m.l - b[0]), abs(m.t - b[1])), maxOf(abs(m.r - b[2]), abs(m.b - b[3])))

    /**
     * Cerita dengan suara dari satu rekaman sepanjang [length]. [only] = hanya satu halaman: suaranya dipotong dari saat halaman
     * itu mulai ditulisi sampai penulisnya pindah. [pages] = yang masih ada di buku. null = tidak ada tulisan yang bisa diputar.
     */
    fun spoken(marks: List<AudioMark>, length: Long, only: String?, pages: List<String>, strokes: (String) -> List<VectorStroke>): Plan? {
        val sorted = marks.sortedBy { it.timeMs }
        val order = if (only != null) listOf(only) else pagesOf(sorted).filter { it in pages }.take(MAX_PAGES)
        val steps = order.flatMapIndexed { i, page ->
            times(strokes(page), sorted.filter { it.pageId == page }, length).map { (s, at) -> Step(i, s, max(0, at - max(lasting(s), SHORTEST)), at) }
        }.sortedBy { it.end }
        if (steps.isEmpty()) return null
        var from = 0L; var to = length
        if (only != null) {
            val first = steps.minOf { it.start }; val last = steps.last().end
            sorted.lastOrNull { it.pageId != only && it.timeMs <= first }?.let { from = max(it.timeMs, first - LEAD) }
            sorted.firstOrNull { it.pageId != only && it.timeMs > last }?.let { to = max(last + 1, it.timeMs - LEAD) }
        }
        val cut = steps.map { Step(it.page, it.stroke, max(0, it.start - from), it.end - from) }
        return Plan(order, cut, turns(cut), to - from, from)
    }

    /** Cerita tanpa suara: goresan tiap halaman menurut urutannya, dengan kecepatan orang menulis cepat. */
    fun silent(pages: List<String>, strokes: (String) -> List<VectorStroke>): Plan? {
        val all = pages.map { it to strokes(it) }.filter { it.second.isNotEmpty() }.take(MAX_PAGES)
        if (all.isEmpty()) return null
        val flat = all.flatMapIndexed { i, (_, list) -> list.map { i to it } }
        val beats = News.beats(flat.map { (_, s) -> path(s) * MM }, min(all.size * QUIET_PAGE, QUIET_ALL)) { i ->
            val a = flat[i - 1].second.points; val b = flat[i].second.points
            hypot(b[0] - a[a.size - Stroke.POINT_STRIDE], b[1] - a[a.size - Stroke.POINT_STRIDE + 1]) > FAR
        }
        val steps = flat.mapIndexed { i, (page, s) -> (FIRST + page * TURN).let { shift -> Step(page, s, beats[i].start + shift, beats[i].end + shift) } }
        return Plan(all.map { it.first }, steps, turns(steps), steps.last().end + FIRST)
    }

    /** Halamannya dibalik sedikit sebelum goresan pertamanya, tetapi tidak sebelum goresan terakhir di halaman lain selesai. */
    private fun turns(steps: List<Step>): List<Pair<Long, Int>> {
        val out = arrayListOf(0L to steps.first().page)
        for (i in 1 until steps.size) if (steps[i].page != steps[i - 1].page) out.add(max(steps[i - 1].end, steps[i].start - TURN) to steps[i].page)
        return out
    }

    private fun path(s: VectorStroke): Float {
        var sum = 0f
        for (i in Stroke.POINT_STRIDE until s.points.size step Stroke.POINT_STRIDE) sum += hypot(s.points[i] - s.points[i - Stroke.POINT_STRIDE], s.points[i + 1] - s.points[i + 1 - Stroke.POINT_STRIDE])
        return sum
    }

    /** Sama dengan batas server (config/collab.php). */
    const val MAX_PAGES = 20
    /** Halaman catatan berukuran 200 titik per inci. */
    private const val MM = 25.4f / 200
    private const val FAR = 60f
    /** Selisih kotak yang masih dianggap goresan yang sama (piksel halaman). */
    private const val SAME = 1.5f
    private const val NEARBY = 5 * 60_000L
    private const val LONGEST = 60_000L
    private const val SHORTEST = 60L
    /** Suara sebelum goresan pertama di halaman yang dipotong. */
    private const val LEAD = 1500L
    private const val TURN = 900L
    private const val FIRST = 700L
    private const val QUIET_PAGE = 40_000f
    private const val QUIET_ALL = 120_000f
}
