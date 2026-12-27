package com.drawpaint.app.data

import com.drawpaint.app.tr
import java.util.Locale

/** Motif sampul buku. PAGE menampilkan halaman pertama sebagai sampul. */
enum class CoverPattern(val label: String) {
    PLAIN(tr("Polos")), BAND(tr("Pita")), LABEL(tr("Label judul")), ARCS(tr("Lengkung")),
    LINES(tr("Garis")), DOTS(tr("Titik")), BLOCK(tr("Dua nada")), PAGE(tr("Halaman pertama")),
}

/** Sampul sebuah buku: [color] ARGB tanpa transparansi dan motifnya. */
data class Cover(val color: Int, val pattern: CoverPattern) {
    /** Bentuk yang disimpan di buku, mis. "4f4e9e:ARCS". */
    fun code() = "%06x:%s".format(Locale.US, color and 0xFFFFFF, pattern.name)
}

class CoverColor(val label: String, val argb: Int)

object Covers {
    /** Warna sampul yang ditawarkan. Sepuluh yang pertama juga dipakai web (LEATHER di public/viewer.js): ubah bersamaan. */
    val COLORS = listOf(
        CoverColor(tr("Nila"), 0xFF4F4E9E.toInt()), CoverColor(tr("Biru laut"), 0xFF2F5D86.toInt()),
        CoverColor(tr("Toska"), 0xFF2E6F6C.toInt()), CoverColor(tr("Hutan"), 0xFF36583F.toInt()),
        CoverColor(tr("Zaitun"), 0xFF6F7042.toInt()), CoverColor(tr("Oker"), 0xFFA97A30.toInt()),
        CoverColor(tr("Bata"), 0xFFA9573F.toInt()), CoverColor(tr("Mawar"), 0xFFAD5268.toInt()),
        CoverColor(tr("Anggur"), 0xFF6A4160.toInt()), CoverColor(tr("Arang"), 0xFF3A3E47.toInt()),
        CoverColor(tr("Pasir"), 0xFFD3C6AD.toInt()), CoverColor(tr("Kabut"), 0xFFC9D2DE.toInt()),
    )
    const val AUTO_COLORS = 10
    private val AUTO_PATTERNS = listOf(CoverPattern.PLAIN, CoverPattern.ARCS, CoverPattern.BAND, CoverPattern.LINES, CoverPattern.BLOCK, CoverPattern.DOTS)

    /** Angka judul, dihitung per code point supaya sama dengan [...title] di JavaScript. */
    private fun sum(title: String) = title.codePoints().asLongStream().sum()
    fun autoIndex(title: String) = (sum(title) % AUTO_COLORS).toInt()

    /** Sampul buku yang belum pernah diatur: tetap untuk judul yang sama. */
    fun auto(title: String) = Cover(COLORS[autoIndex(title)].argb, AUTO_PATTERNS[(sum(title) / AUTO_COLORS % AUTO_PATTERNS.size).toInt()])

    fun parse(code: String): Cover? {
        val rgb = code.substringBefore(':').takeIf { it.length == 6 }?.toIntOrNull(16) ?: return null
        val pattern = CoverPattern.entries.firstOrNull { it.name == code.substringAfter(':', "") } ?: CoverPattern.PLAIN
        return Cover(rgb or (0xFF shl 24), pattern)
    }

    fun of(nb: Notebook): Cover = parse(nb.cover) ?: if (nb.isDocument) Cover(auto(nb.name).color, CoverPattern.PAGE) else auto(nb.name)

    fun label(argb: Int) = COLORS.firstOrNull { it.argb == argb }?.label ?: tr("Warna sendiri")
}
