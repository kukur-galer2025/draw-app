package com.drawpaint.app.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Baris cetak yang terbaca dari gambar, disusun lagi menjadi paragraf supaya enak disalin dan disunting. */
object PrintedText {
    private val MARKED = Regex("""^(?:[•·●○▪◦‣*\-–—]|\(?\d{1,3}[.)]|\(?[A-Za-z][.)])\s+.*""")

    /**
     * Gabungkan [lines] (urut baca). Baris yang terpotong hanya karena kertasnya habis disambung; judul, butir daftar, pilihan
     * jawaban, dan baris yang memang pendek tetap di barisnya sendiri. Jarak yang lebar menjadi baris kosong.
     */
    fun join(lines: List<TextLine>): String {
        val all = lines.filter { it.text.isNotBlank() }
        val out = StringBuilder()
        var at = 0
        while (at < all.size) {
            var end = at + 1
            while (end < all.size && together(all[end - 1], all[end])) end++
            if (at > 0) out.append(if (apart(all[at - 1], all[at])) "\n\n" else "\n")
            block(all.subList(at, end), out)
            at = end
        }
        return out.toString()
    }

    private val TextLine.tall get() = bounds[3] - bounds[1]

    /** Dua baris yang berurutan di blok yang sama: hurufnya sama besar, rapat, dan sejajar. */
    private fun together(a: TextLine, b: TextLine): Boolean {
        val h = min(a.tall, b.tall); val big = max(a.tall, b.tall)
        val gap = b.bounds[1] - a.bounds[3]
        return big < h * 1.5f && gap < big * 0.9f && gap > -h * 0.6f && min(a.bounds[2], b.bounds[2]) > max(a.bounds[0], b.bounds[0])
    }

    private fun apart(a: TextLine, b: TextLine) = b.bounds[1] - a.bounds[3] > max(a.tall, b.tall) * 0.9f

    private fun block(lines: List<TextLine>, out: StringBuilder) {
        val right = lines.maxOf { it.bounds[2] }
        // Butir tanpa tanda (slide): hampir semua barisnya mulai dengan huruf besar atau angka. Di paragraf biasa hanya sebagian kecil.
        val points = lines.size >= 3 && lines.count { l -> l.text.trim().first().let { it.isUpperCase() || it.isDigit() } } >= lines.size * 0.8f
        for ((i, l) in lines.withIndex()) {
            val text = l.text.trim()
            val before = lines.getOrNull(i - 1)
            if (before != null) {
                if (points && !text.first().isLowerCase() || !wrapped(before, l, right)) out.append('\n')
                else if (out.endsWith('-') && out.length > 1 && out[out.length - 2].isLetter() && text.first().isLowerCase()) {
                    // "buku-" + "buku" kata ulang, "mem-" + "baca" penggalan.
                    val head = out.substring(0, out.length - 1).takeLastWhile { it.isLetter() }
                    if (!text.startsWith(head, ignoreCase = true)) out.setLength(out.length - 1)
                } else out.append(' ')
            }
            out.append(text)
        }
    }

    /** [b] sambungan [a]: kata pertamanya memang tidak muat lagi di ujung [a]. */
    private fun wrapped(a: TextLine, b: TextLine, right: Float): Boolean {
        val text = b.text.trim()
        if (MARKED.matches(text)) return false
        val letter = (b.bounds[2] - b.bounds[0]) / text.length
        val word = text.substringBefore(' ').length + 1
        // Baris menjorok sesudah butir daftar masih sambungannya; yang menjorok jauh ke kanan bukan.
        return a.bounds[2] + word * letter > right - letter && abs(b.bounds[0] - a.bounds[0]) < max(a.tall, b.tall) * 4
    }
}
