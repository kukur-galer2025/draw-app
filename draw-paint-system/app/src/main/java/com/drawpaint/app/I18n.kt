package com.drawpaint.app

import java.util.Locale

/**
 * Terjemahan teks antarmuka. Kunci = teks Indonesia di kode; bahasa Inggris diambil dari [I18N_EN].
 * Tanpa konteks Android (tes JVM) atau bahasa selain Inggris, teks Indonesia dipakai apa adanya.
 *
 * Bahasa dibaca saat aplikasi/activity dibuat ([I18n.update]). Daftar yang dibuat sekali (enum, stiker)
 * memakai bahasa saat itu, jadi aplikasi dimulai ulang kalau bahasanya berubah (lihat MainActivity).
 */
object I18n {
    @Volatile var english = false
        private set
    /** Untuk angka dan tanggal yang tampil ke pengguna. */
    val locale: Locale get() = if (english) Locale.ENGLISH else INDONESIAN
    private val INDONESIAN = Locale.forLanguageTag("id-ID")
    /** Bahasa yang dipakai sejak proses ini mulai (null = belum diatur). */
    @Volatile var started: String? = null
        private set

    /** True kalau bahasa berubah sejak proses mulai (teks yang sudah dibuat sekali perlu dimuat ulang). */
    fun update(locale: Locale): Boolean {
        val lang = locale.language
        english = lang == "en"
        val first = started
        if (first == null) { started = lang; return false }
        return first != lang
    }

    fun tr(key: String, vararg args: Any?): String {
        val s = if (english) I18N_EN[key] ?: key else key
        if (args.isEmpty()) return s
        return String.format(Locale.getDefault(), if (english) singular(s, args) else s, *args)
    }

    private val PLURAL = Regex("""%(\d)\${'$'}s ((?:due |new |more )?(?:page|card|class|comment|artwork|color|day|frame|image|item|layer|member|minute|point|recording|stroke|tag|tape|time))(?:es|s)\b""")

    /** "1 pages" → "1 page". Hanya mengubah teks terjemahan, bukan isi [args] (misalnya nama buku). */
    private fun singular(text: String, args: Array<out Any?>): String = PLURAL.replace(text) { m ->
        val n = args.getOrNull(m.groupValues[1].toInt() - 1)?.toString()
        if (n == "1") "%${m.groupValues[1]}${'$'}s ${m.groupValues[2]}" else m.value
    }
}

fun tr(key: String, vararg args: Any?): String = I18n.tr(key, *args)
