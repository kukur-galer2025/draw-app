package com.drawpaint.app.data

import android.content.Context
import android.net.Uri
import com.drawpaint.app.engine.RichText
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Teks atau alamat web kiriman aplikasi lain. [title] = judul halaman atau berkasnya; [cut] = ujungnya terpotong karena terlalu panjang. */
class SharedText(val title: String?, val text: String, val cut: Boolean = false) {

    /** Judul (tebal) di baris pertama, lalu teksnya. */
    fun body(): RichText {
        val t = title ?: return RichText.plain(text)
        if (text.isEmpty()) return RichText.plain(t)
        return RichText.plain("$t\n$text").restyle(0, t.length) { it.copy(bold = true) }
    }

    /** Usul nama buku baru. */
    val label get() = (title ?: text.lineSequence().first { it.isNotBlank() }).trim().take(60).trim()

    companion object {
        /** Kira-kira 40 halaman A4. */
        const val MAX = 100_000
        private const val TITLE = 200

        /** Null = tidak ada isinya. Judul yang sudah ada di teksnya tidak diulang. */
        fun of(text: String?, subject: String?): SharedText? {
            val all = text.orEmpty().replace("\r\n", "\n").replace('\r', '\n').filter { it == '\n' || it == '\t' || !it.isISOControl() }.replace("\t", "    ").trim()
            val head = subject.orEmpty().replace(Regex("\\s+"), " ").trim().take(TITLE)
            if (all.isEmpty() && head.isEmpty()) return null
            return SharedText(head.takeIf { it.isNotEmpty() && !all.contains(it, ignoreCase = true) }, all.take(MAX).trimEnd(), all.length > MAX)
        }

        /** Berkas teks (.txt). Null = tidak bisa dibaca atau kosong. */
        fun read(context: Context, uri: Uri): SharedText? {
            // Satu huruf paling banyak empat bita; lebih dari itu pasti terpotong.
            val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { s -> s.readNBytesCompat(MAX * 4 + 4) } }.getOrNull() ?: return null
            return of(decode(bytes), PdfImport.displayName(context, uri)?.substringBeforeLast('.'))
        }

        internal fun decode(b: ByteArray): String {
            fun starts(vararg v: Int) = b.size >= v.size && v.indices.all { b[it].toInt() and 255 == v[it] }
            return when {
                starts(0xEF, 0xBB, 0xBF) -> String(b, 3, b.size - 3, Charsets.UTF_8)
                starts(0xFF, 0xFE) -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
                starts(0xFE, 0xFF) -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
                else -> {
                    // Potongan di ujungnya bisa membelah satu huruf; itu bukan tanda berkasnya bukan UTF-8.
                    val end = (b.size downTo maxOf(0, b.size - 3)).firstOrNull { n -> utf8(b, n) != null }
                    end?.let { utf8(b, it) } ?: String(b, Charset.forName("windows-1252"))
                }
            }
        }

        private fun utf8(b: ByteArray, n: Int): String? = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b, 0, n)).toString()
        } catch (_: CharacterCodingException) { null }

        private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(); val part = ByteArray(16_384)
            while (out.size() < max) { val n = read(part, 0, minOf(part.size, max - out.size())); if (n < 0) break; out.write(part, 0, n) }
            return out.toByteArray()
        }
    }
}

/** Menuang teks panjang ke beberapa kotak. */
object TextPour {
    /** Baris teks yang sudah ditata: letak huruf sesudah barisnya, dan tepi bawahnya. */
    class Row(val end: Int, val bottom: Float)

    /**
     * Potong [body] menjadi bagian yang masing-masing muat setinggi [room] (menurut urutannya), selalu di ujung baris. Bagian
     * pertama boleh kosong kalau tempatnya tidak cukup untuk satu baris pun. [rows] menata satu bagian teks.
     */
    fun split(body: RichText, room: (Int) -> Float, rows: (RichText) -> List<Row>): List<RichText> {
        val out = ArrayList<RichText>()
        var rest = body
        while (rest.length > 0) {
            // Cukup sepanjang satu kotak yang ditata; menata seluruh teks berulang kali lambat.
            val head = if (rest.length <= RichText.MAX_LENGTH) rest else rest.splice(RichText.MAX_LENGTH, rest.length - RichText.MAX_LENGTH, "")
            val laid = rows(head)
            val fits = laid.lastOrNull { it.bottom <= room(out.size) }?.end ?: 0
            if (fits == 0 && out.isEmpty()) { out.add(RichText.plain("")); continue }
            val end = if (fits > 0) fits else laid.first().end.coerceAtLeast(1)
            if (end >= rest.length) { out.add(rest); break }
            out.add(rest.splice(end, rest.length - end, "").clean())
            var from = end
            while (from < rest.length && rest.text[from].isWhitespace()) from++
            rest = rest.splice(0, from, "")
        }
        return out
    }
}
