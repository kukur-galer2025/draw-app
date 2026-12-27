package com.drawpaint.app.data

import com.drawpaint.app.engine.BrushPresets
import com.drawpaint.app.engine.BrushSettings
import kotlin.math.abs
import kotlin.math.ln

/** Tiga tebal garis (mm) satu jenis pena dan yang sedang dipakai. Disimpan dalam mm supaya sama di halaman 200 dan 300 dpi. */
data class PenWidths(val mm: List<Float>, val slot: Int) {
    val current get() = mm[slot]
    fun use(i: Int) = copy(slot = i.coerceIn(mm.indices))
    /** Ubah tebal yang sedang dipakai. */
    fun set(v: Float) = copy(mm = mm.mapIndexed { i, o -> if (i == slot) v.coerceIn(MIN, MAX) else o })

    override fun toString() = mm.joinToString(",") + "|" + slot

    companion object {
        const val MIN = 0.1f
        const val MAX = 20f

        fun parse(s: String?): PenWidths? = runCatching {
            val (list, slot) = s!!.split("|")
            val mm = list.split(",").map { it.toFloat() }
            PenWidths(mm, slot.toInt()).takeIf { mm.size == QuickPen.SLOTS && it.slot in mm.indices && mm.all { v -> v in MIN..MAX } }
        }.getOrNull()

        /** Tiga tebal bawaan, dengan [mm] (pilihan pengguna sebelum ada tiga tebal) menggantikan yang paling mirip. */
        fun adopt(defaults: List<Float>, mm: Float): PenWidths {
            val v = mm.coerceIn(MIN, MAX)
            val i = defaults.indices.minBy { abs(ln(defaults[it] / v)) }
            val same = abs(defaults[i] - v) <= defaults[i] * 0.12f
            val out = (if (same) defaults else defaults.mapIndexed { k, o -> if (k == i) v else o }).sorted()
            return PenWidths(out, if (same) i else out.indexOf(v))
        }
    }
}

/** Sifat satu jenis pena yang diubah pengguna; null = bawaannya. */
data class PenTweak(
    /** Pengaruh tekanan 0..1: tebal pada pena, kepekatan pada pensil. */
    val pressure: Float? = null,
    /** Kepekatan satu goresan utuh. */
    val opacity: Float? = null,
) {
    fun apply(b: BrushSettings): BrushSettings {
        var out = b
        if (pressure != null) out = out.withPressure(pressure)
        if (opacity != null) out = out.copy(opacity = opacity.coerceIn(0.1f, 1f))
        return out
    }

    override fun toString() = "${pressure ?: ""}|${opacity ?: ""}"

    companion object {
        fun parse(s: String?): PenTweak {
            val p = s?.split("|") ?: return PenTweak()
            return PenTweak(p.getOrNull(0)?.toFloatOrNull()?.takeIf { it in 0f..1f }, p.getOrNull(1)?.toFloatOrNull()?.takeIf { it in 0f..1f })
        }
    }
}

/** Seberapa besar tekanan mengubah goresan: 0 = selalu sama. */
val BrushSettings.pressureInfluence: Float get() = if (pressureOpacity) 1f - minOpacity else if (sizePressure) 1f - minSizeRatio else 0f

fun BrushSettings.withPressure(v: Float): BrushSettings {
    val p = v.coerceIn(0f, 1f)
    return if (pressureOpacity) copy(minOpacity = 1f - p) else copy(sizePressure = p > 0.01f, minSizeRatio = 1f - p)
}

/** Pena favorit: jenis, tebal, dan warnanya dalam satu ketukan. [color] = [QuickPen.PAPER_INK] mengikuti kertas. */
data class FavPen(val brushId: String, val mm: Float, val color: Int)

/** Tebal dan warna yang dipilih dari bar alat, tanpa membuka panel. */
object QuickPen {
    const val SLOTS = 3
    /** Kunci tebal penghapus di buku catatan. */
    const val ERASER = "note_eraser"
    /** Warna "tinta kertas": hitam di kertas terang, putih di kertas gelap. */
    const val PAPER_INK = 0

    /** Tebal garis bawaan (mm). */
    fun widths(id: String): List<Float> = when (id) {
        ERASER -> listOf(1.5f, 4f, 9f)
        BrushPresets.highlighter.id -> listOf(3f, 5f, 8f)
        BrushPresets.noteBrushPen.id, BrushPresets.noteCalligraphy.id -> listOf(1f, 1.8f, 3f)
        BrushPresets.noteFountain.id -> listOf(0.5f, 0.85f, 1.4f)
        BrushPresets.noteMarker.id -> listOf(1.5f, 2.8f, 5f)
        BrushPresets.noteFineliner.id, BrushPresets.noteMechanical.id -> listOf(0.2f, 0.4f, 0.7f)
        BrushPresets.notePencil.id -> listOf(0.3f, 0.5f, 0.9f)
        else -> listOf(0.3f, 0.6f, 1f)
    }

    fun isQuick(brushId: String) = brushId == BrushPresets.highlighter.id || BrushPresets.notePens.any { it.id == brushId }

    val INKS = listOf(PAPER_INK) + listOf(0xFF1E88E5, 0xFFE53935, 0xFF43A047, 0xFFFB8C00, 0xFF8E24AA).map { it.toInt() }

    /** Warna di bar alat: palet aktif pengguna untuk pena, selain itu warna cepatnya sendiri. [ink] = warna tinta di kertas ini. */
    fun colors(brushId: String, ink: Int, palette: List<Int>, inks: List<Int> = INKS, highlights: List<Int> = BrushPresets.highlightColors): List<Int> = when {
        brushId == BrushPresets.highlighter.id -> highlights
        palette.isNotEmpty() -> palette.take(8)
        else -> inks.map { if (it == PAPER_INK) ink else it }
    }.distinct()
}
