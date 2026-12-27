package com.drawpaint.app.data

import org.json.JSONObject
import java.util.Locale

enum class FocusPhase { FOCUS, BREAK }

/**
 * Sesi fokus yang sedang berjalan. Waktunya disimpan sebagai jam selesai, bukan hitungan, jadi tetap benar walau
 * aplikasi ditutup atau perangkat dinyalakan ulang di tengah sesi.
 */
data class FocusState(
    val phase: FocusPhase,
    /** Lama fokus; tetap disimpan saat istirahat supaya sesi berikutnya memakai lama yang sama. */
    val focusMs: Long,
    val breakMs: Long,
    val endsAt: Long,
    /** Sisa waktu saat dijeda; null = berjalan. */
    val pausedLeft: Long? = null,
) {
    val lengthMs get() = if (phase == FocusPhase.FOCUS) focusMs else breakMs
    fun left(now: Long) = (pausedLeft ?: (endsAt - now)).coerceIn(0L, lengthMs)
    val paused get() = pausedLeft != null

    fun json(): String = JSONObject().put("phase", phase.name).put("focus", focusMs).put("break", breakMs).put("ends", endsAt)
        .apply { pausedLeft?.let { put("left", it) } }.toString()

    companion object {
        fun parse(text: String?): FocusState? = runCatching {
            val o = JSONObject(text!!)
            FocusState(FocusPhase.valueOf(o.getString("phase")), o.getLong("focus"), o.getLong("break"), o.getLong("ends"), if (o.has("left")) o.getLong("left") else null)
        }.getOrNull()?.takeIf { it.focusMs > 0 && it.breakMs > 0 }
    }
}

/** Aturan timer fokus, tanpa Android supaya bisa dites. */
object Focus {
    const val MINUTE = 60_000L
    val CHOICES = listOf(15, 25, 45, 60)
    const val DEFAULT = 25

    fun breakMinutes(focus: Int) = if (focus >= 45) 10 else 5

    /** [focusMinutes] = menit fokus yang baru selesai dan harus dicatat; [finished] = tahap yang baru habis waktunya. */
    class Step(val state: FocusState?, val focusMinutes: Int = 0, val finished: FocusPhase? = null)

    fun start(minutes: Int, now: Long) = FocusState(FocusPhase.FOCUS, minutes * MINUTE, breakMinutes(minutes) * MINUTE, now + minutes * MINUTE)

    fun pause(s: FocusState, now: Long) = if (s.paused) s else s.copy(pausedLeft = s.left(now))
    fun resume(s: FocusState, now: Long) = s.pausedLeft?.let { s.copy(endsAt = now + it, pausedLeft = null) } ?: s

    /** Lanjutkan ke tahap yang seharusnya pada waktu [now]. Boleh terlambat: istirahat dihitung dari akhir fokus. */
    fun advance(s: FocusState, now: Long): Step {
        if (s.paused || now < s.endsAt) return Step(s)
        if (s.phase == FocusPhase.BREAK) return Step(null, finished = FocusPhase.BREAK)
        val rest = FocusState(FocusPhase.BREAK, s.focusMs, s.breakMs, s.endsAt + s.breakMs)
        return Step(rest.takeIf { now < it.endsAt }, (s.focusMs / MINUTE).toInt(), FocusPhase.FOCUS)
    }

    /** Berhenti sebelum waktunya: menit fokus yang sudah dijalani tetap dicatat. */
    fun stop(s: FocusState, now: Long): Step =
        Step(null, if (s.phase == FocusPhase.FOCUS) ((s.focusMs - s.left(now)) / MINUTE).toInt() else 0)

    /** "24:05"; dibulatkan ke atas supaya sesi dimulai dari angka penuh dan 00:00 berarti selesai. */
    fun clock(ms: Long): String { val s = (ms + 999) / 1000; return "%d:%02d".format(Locale.ROOT, s / 60, s % 60) }
}
