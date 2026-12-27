package com.drawpaint.app.data

import java.util.Locale
import com.drawpaint.app.I18n
import java.text.DecimalFormatSymbols

/** Aturan pemutar rekaman: pilihan kecepatan dan lompat maju/mundur. */
object Playback {
    val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    const val SKIP_MS = 10_000L

    /** Kecepatan tersimpan yang tidak dikenal kembali ke pilihan terdekat. */
    fun valid(speed: Float): Float = if (speed.isNaN()) 1f else SPEEDS.minBy { kotlin.math.abs(it - speed) }

    /** Posisi setelah melompat [deltaMs], tetap di dalam rekaman. */
    fun skip(positionMs: Long, deltaMs: Long, durationMs: Long): Long = (positionMs + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))

    /** "1×", "1.25×" (koma desimal mengikuti bahasa). */
    fun label(speed: Float, locale: Locale = I18n.locale): String {
        val s = String.format(locale, "%.2f", speed)
        val sep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        return s.trimEnd('0').trimEnd(sep) + "×"
    }

    /** Waktu dengar yang tersisa pada kecepatan ini. */
    fun remaining(positionMs: Long, durationMs: Long, speed: Float): Long = ((durationMs - positionMs).coerceAtLeast(0L) / speed.coerceAtLeast(0.1f)).toLong()
}
