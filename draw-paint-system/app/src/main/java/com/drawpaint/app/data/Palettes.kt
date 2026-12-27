package com.drawpaint.app.data

import com.drawpaint.app.tr
import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SavedPalette(val id: String, val name: String, val colors: List<Int>)

/** Palet siap pakai; tidak disimpan dan tidak bisa diubah, tapi isinya bisa disalin ke palet sendiri. */
object BuiltInPalettes {
    private fun p(id: String, name: String, vararg colors: Long) = SavedPalette("bawaan-$id", name, colors.map { (0xFF000000 or it).toInt() })

    val all: List<SavedPalette> by lazy {
        listOf(
            p("klasik", tr("Tinta klasik"), 0x1B1B1F, 0x1F3A8A, 0x1E88E5, 0xB91C1C, 0x166534, 0x6B21A8, 0x78350F, 0x475569),
            p("akademik", tr("Akademik"), 0x0F172A, 0x1D4ED8, 0x0F766E, 0xB45309, 0xBE123C, 0x4338CA, 0x15803D, 0x64748B),
            p("stabilo", tr("Stabilo"), 0xFFF176, 0xE6EE9C, 0xB9F6CA, 0xB3E5FC, 0xD1C4E9, 0xF8BBD0, 0xFFCCBC, 0xFFCC80),
            p("pastel", tr("Pastel"), 0xF9A8D4, 0xFDBA74, 0xFDE68A, 0xBBF7D0, 0xA5F3FC, 0xBFDBFE, 0xDDD6FE, 0xE7E5E4),
            p("cerah", tr("Cerah"), 0xEF4444, 0xF97316, 0xFACC15, 0x22C55E, 0x06B6D4, 0x3B82F6, 0x8B5CF6, 0xEC4899),
            p("tanah", tr("Warna tanah"), 0x3E2723, 0x6D4C41, 0x9C6B30, 0xBC8F5F, 0xD7B98E, 0x6B705C, 0x8A9A5B, 0xA44A3F),
            p("kulit", tr("Warna kulit"), 0x3B2219, 0x5C3A2A, 0x8D5B3F, 0xB07A57, 0xCF9B73, 0xE3B893, 0xF1D0B2, 0xF9E4D2),
            p("monokrom", tr("Monokrom"), 0x000000, 0x27272A, 0x52525B, 0x71717A, 0xA1A1AA, 0xD4D4D8, 0xF4F4F5, 0xFFFFFF),
        )
    }

    fun byId(id: String?) = all.firstOrNull { it.id == id }
}

enum class Harmony(val label: String) {
    COMPLEMENT(tr("Komplementer")), ANALOGOUS(tr("Analog")), TRIADIC(tr("Triadik")), SPLIT(tr("Split komplementer")),
    TETRADIC(tr("Tetradik")), MONO(tr("Monokromatik")),
}

/** CL-04, CL-06, CL-08: harmoni, palet dari foto, impor palet. */
object PaletteTools {
    fun harmony(color: Int, kind: Harmony): List<Int> {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        fun rot(d: Float) = Color.HSVToColor(floatArrayOf((hsv[0] + d + 360f) % 360f, hsv[1], hsv[2]))
        return when (kind) {
            Harmony.COMPLEMENT -> listOf(color, rot(180f))
            Harmony.ANALOGOUS -> listOf(rot(-30f), color, rot(30f))
            Harmony.TRIADIC -> listOf(color, rot(120f), rot(240f))
            Harmony.SPLIT -> listOf(color, rot(150f), rot(210f))
            Harmony.TETRADIC -> listOf(color, rot(90f), rot(180f), rot(270f))
            Harmony.MONO -> listOf(0.25f, 0.45f, 0.65f, 0.85f, 1f).map { v ->
                Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], (hsv[2] * v).coerceIn(0.05f, 1f)))
            }
        }
    }

    /** CL-06: k-means warna dominan dari foto referensi, diurutkan dari gelap ke terang. */
    fun fromImage(src: Bitmap, k: Int = 8): List<Int> {
        val s = 96f / max(src.width, src.height)
        val small = Bitmap.createScaledBitmap(src, max(1, (src.width * s).roundToInt()), max(1, (src.height * s).roundToInt()), true)
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        if (small !== src) small.recycle()
        val pts = px.filter { Color.alpha(it) > 128 }
        if (pts.isEmpty()) return emptyList()
        val n = min(k, pts.size)
        // k-means++ sederhana: pusat awal tersebar.
        val centers = ArrayList<FloatArray>()
        centers.add(rgb(pts[pts.size / 2]))
        while (centers.size < n) {
            var best = pts[0]; var bestD = -1f
            for (p in pts) {
                val c = rgb(p)
                val d = centers.minOf { dist(it, c) }
                if (d > bestD) { bestD = d; best = p }
            }
            centers.add(rgb(best))
        }
        val assign = IntArray(pts.size)
        repeat(12) {
            for ((i, p) in pts.withIndex()) {
                val c = rgb(p)
                assign[i] = centers.indices.minBy { dist(centers[it], c) }
            }
            val sum = Array(n) { FloatArray(4) }
            for ((i, p) in pts.withIndex()) {
                val c = rgb(p); val a = sum[assign[i]]
                a[0] += c[0]; a[1] += c[1]; a[2] += c[2]; a[3] += 1f
            }
            for (j in 0 until n) if (sum[j][3] > 0) centers[j] = floatArrayOf(sum[j][0] / sum[j][3], sum[j][1] / sum[j][3], sum[j][2] / sum[j][3])
        }
        return centers.map { Color.rgb(it[0].roundToInt(), it[1].roundToInt(), it[2].roundToInt()) }
            .distinct().sortedBy { 0.299 * Color.red(it) + 0.587 * Color.green(it) + 0.114 * Color.blue(it) }
    }

    private fun rgb(c: Int) = floatArrayOf(Color.red(c).toFloat(), Color.green(c).toFloat(), Color.blue(c).toFloat())
    private fun dist(a: FloatArray, b: FloatArray): Float {
        val dr = a[0] - b[0]; val dg = a[1] - b[1]; val db = a[2] - b[2]
        return 2 * dr * dr + 4 * dg * dg + 3 * db * db
    }

    /** GIMP/Krita/Inkscape .gpl. */
    fun parseGpl(text: String): Pair<String?, List<Int>> {
        var name: String? = null
        val colors = ArrayList<Int>()
        for (line in text.lines()) {
            val t = line.trim()
            if (t.startsWith("Name:")) { name = t.removePrefix("Name:").trim(); continue }
            if (t.isEmpty() || t.startsWith("#") || t.startsWith("GIMP") || t.startsWith("Columns:")) continue
            val parts = t.split(Regex("\\s+"))
            if (parts.size >= 3) {
                val r = parts[0].toIntOrNull(); val g = parts[1].toIntOrNull(); val b = parts[2].toIntOrNull()
                if (r != null && g != null && b != null) colors.add(Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255)))
            }
        }
        return name to colors
    }

    fun toGpl(name: String, colors: List<Int>): String = buildString {
        append("GIMP Palette\nName: ").append(name).append("\nColumns: 8\n#\n")
        colors.forEach { append("${Color.red(it)} ${Color.green(it)} ${Color.blue(it)}\t#%06X\n".format(it and 0xFFFFFF)) }
    }

    /** Adobe .aco versi 1/2, hanya warna RGB. */
    fun parseAco(bytes: ByteArray): List<Int> {
        val d = DataInputStream(ByteArrayInputStream(bytes))
        val colors = ArrayList<Int>()
        quietly {
            d.readUnsignedShort()
            val n = d.readUnsignedShort()
            repeat(n) {
                val space = d.readUnsignedShort()
                val w = d.readUnsignedShort(); val x = d.readUnsignedShort(); val y = d.readUnsignedShort(); d.readUnsignedShort()
                if (space == 0) colors.add(Color.rgb(w shr 8, x shr 8, y shr 8))
            }
        }
        return colors
    }
}
