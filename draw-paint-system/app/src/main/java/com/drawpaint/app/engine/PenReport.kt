package com.drawpaint.app.engine

import com.drawpaint.app.tr
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Yang bisa diperiksa di halaman uji pena. */
enum class PenCheck(val label: String, val hint: String) {
    WRITE(tr("Tulisan"), tr("Tulis satu atau dua kata dengan gaya biasa.")),
    PRESSURE(tr("Tekanan"), tr("Gores pelan, lalu tekan makin kuat.")),
    PALM(tr("Telapak"), tr("Tempelkan telapak tangan di kotak, lalu tulis dengan pena.")),
    DOTS(tr("Titik kecil"), tr("Buat beberapa titik dan koma.")),
    FAST(tr("Gerakan cepat"), tr("Gores bolak-balik secepat mungkin.")),
    ERASER(tr("Penghapus"), tr("Balik penanya, atau tahan tombolnya sambil menggores.")),
}

/**
 * Mencatat apa yang benar-benar diterima aplikasi dari pena, lalu menilainya. Tidak menyentuh kelas Android supaya bisa
 * diuji, dan tidak menyimpan apa pun di luar memori.
 */
class PenReport(private val pxPerMm: Float) {
    enum class State { WAITING, GOOD, WARN }
    data class Verdict(val state: State, val text: String)

    private class Line(var x: Float, var y: Float, val from: Long) {
        var last = from
        var count = 1
        var length = 0f
        /** Jeda terlama antara dua titik selama pena bergerak (ms). */
        var pause = 0L
        /** Jarak terjauh antara dua titik (px). */
        var gap = 0f
        val ms get() = last - from
    }

    private val open = HashMap<Long, Line>()
    private val done = ArrayDeque<Line>()
    private val levels = HashSet<Int>()

    /** Tekanan pena terendah dan tertinggi sejak direset; null = belum ada. */
    var low: Float? = null; private set
    var high: Float? = null; private set
    var readings = 0; private set
    var strokes = 0; private set
    /** Sentuhan yang diabaikan sebagai telapak. */
    var ignored = 0; private set
    /** Goresan pena yang dibatalkan sistem. */
    var cancelled = 0; private set
    var eraser = false; private set
    val buttons = sortedSetOf<Int>()

    fun down(key: Long, x: Float, y: Float, pressure: Float, at: Long) { open[key] = Line(x, y, at); pressed(pressure) }

    fun move(key: Long, x: Float, y: Float, pressure: Float, at: Long) {
        val l = open[key] ?: return
        val d = hypot(x - l.x, y - l.y)
        if (d > MOVING_MM * pxPerMm) l.pause = maxOf(l.pause, at - l.last)
        l.gap = maxOf(l.gap, d); l.length += d
        l.x = x; l.y = y; l.last = at; l.count++
        pressed(pressure)
    }

    fun up(key: Long, broken: Boolean = false) {
        val l = open.remove(key) ?: return
        if (broken) { cancelled++; return }
        strokes++
        done.addLast(l)
        if (done.size > KEEP) done.removeFirst()
    }

    fun palm() { ignored++ }
    fun eraserSeen() { eraser = true }
    fun button(which: Int) { buttons.add(which) }

    private fun pressed(p: Float) {
        readings++
        low = minOf(low ?: p, p); high = maxOf(high ?: p, p)
        if (levels.size < MAX_LEVELS) levels.add((p * 8192).roundToInt())
    }

    /** Titik per detik yang diterima aplikasi (nilai tengah goresan terakhir). Bukan angka perangkat kerasnya. */
    val rate: Int
        get() {
            val r = done.filter { it.ms >= 120 && it.count > 4 }.takeLast(9).map { (it.count - 1) * 1000f / it.ms }.sorted()
            return if (r.isEmpty()) 0 else r[r.size / 2].roundToInt()
        }

    /** Tekanan yang dikirim selalu sama: pena ini tidak punya sensor tekanan, atau sistem tidak meneruskannya. */
    val constantPressure get() = readings >= ENOUGH && levels.size <= 2

    /** Rentang tekanan yang cukup lebar untuk dijadikan profil. */
    val usableRange: ClosedFloatingPointRange<Float>?
        get() { val a = low ?: return null; val b = high ?: return null; return if (readings >= ENOUGH && b - a >= 0.1f) a..b else null }

    fun verdict(check: PenCheck, palmActive: Boolean = true): Verdict {
        fun wait(text: String = check.hint) = Verdict(State.WAITING, text)
        fun good(text: String) = Verdict(State.GOOD, text)
        fun warn(text: String) = Verdict(State.WARN, text)
        return when (check) {
            PenCheck.WRITE -> {
                val pause = done.maxOfOrNull { it.pause } ?: 0L
                when {
                    strokes < 3 -> wait()
                    cancelled > 0 -> warn(tr("%1\$s goresan terputus oleh sistem. Pastikan tidak ada gestur layar yang bentrok.", cancelled))
                    pause > SLOW_MS -> warn(tr("Ada jeda %1\$s ms di tengah goresan. Coba tutup aplikasi lain atau matikan hemat baterai.", pause))
                    else -> good(tr("%1\$s goresan utuh, sekitar %2\$s titik per detik.", strokes, rate))
                }
            }
            PenCheck.PRESSURE -> when {
                readings < ENOUGH -> wait()
                constantPressure -> warn(tr("Tekanan selalu %1\$s. Pena ini tidak mengirim tekanan, jadi ketebalan garis dibuat tetap.", two(high ?: 0f)))
                usableRange == null || high!! - low!! < 0.3f -> warn(tr("Tekanan baru terbaca %1\$s–%2\$s. Tekan lebih kuat, atau kalibrasi supaya tebal-tipisnya terasa.", two(low!!), two(high!!)))
                else -> good(tr("Tekanan terbaca %1\$s–%2\$s dalam %3\$s tingkat.", two(low!!), two(high!!), if (levels.size >= MAX_LEVELS) "$MAX_LEVELS+" else levels.size))
            }
            PenCheck.PALM -> when {
                !palmActive -> warn(tr("Penolakan telapak tidak aktif di mode \"Jari saja\"."))
                strokes == 0 || ignored == 0 -> wait(if (strokes > 0) tr("Goresan terbaca. Sekarang tulis sambil telapak menempel di kotak.") else check.hint)
                cancelled > 0 -> warn(tr("%1\$s goresan terputus saat telapak menyentuh. Naikkan kepekaan telapak.", cancelled))
                else -> good(tr("%1\$s sentuhan telapak diabaikan dan %2\$s goresan pena tetap utuh.", ignored, strokes))
            }
            PenCheck.DOTS -> done.count { it.length < DOT_MM * pxPerMm }.let { if (it < 3) wait() else good(tr("%1\$s titik kecil terbaca.", it)) }
            PenCheck.FAST -> {
                val fast = done.filter { it.ms >= 60 && it.length / pxPerMm / it.ms * 1000 > FAST_MM_PER_S }
                if (fast.isEmpty()) wait() else {
                    val speed = fast.maxOf { it.length / pxPerMm / it.ms * 1000 }.roundToInt(); val gap = fast.maxOf { it.gap } / pxPerMm
                    if (fast.maxOf { it.pause } > SLOW_MS) warn(tr("Ada titik yang hilang pada %1\$s mm per detik (jarak %2\$s mm).", speed, one(gap)))
                    else good(tr("%1\$s mm per detik, jarak antartitik paling jauh %2\$s mm.", speed, one(gap)))
                }
            }
            PenCheck.ERASER -> when {
                eraser -> good(tr("Ujung penghapus terbaca."))
                buttons.isNotEmpty() -> good(tr("Tombol pena %1\$s terbaca.", buttons.joinToString(", ")))
                strokes >= 3 -> wait(tr("Belum ada tombol atau ujung penghapus yang terbaca. Sebagian pena mengirim tombolnya seperti keyboard; pakai \"Ajari tombol\"."))
                else -> wait()
            }
        }
    }

    private fun two(v: Float) = String.format(Locale.US, "%.2f", v)
    private fun one(v: Float) = String.format(Locale.US, "%.1f", v)

    private companion object {
        const val KEEP = 60
        const val ENOUGH = 30
        const val MAX_LEVELS = 1024
        const val MOVING_MM = 0.2f
        const val DOT_MM = 1.5f
        const val FAST_MM_PER_S = 150f
        const val SLOW_MS = 40L
    }
}
