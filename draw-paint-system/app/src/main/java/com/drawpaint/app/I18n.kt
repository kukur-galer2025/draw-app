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
    /** Pemisah jam dan menit: "19.15" dalam bahasa Indonesia, "19:15" dalam bahasa Inggris. */
    val hourMark: String get() = if (english) ":" else "."
    /** Pola jam untuk tanggal yang tampil ke pengguna. */
    val clock: String get() = "HH${hourMark}mm"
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

    /** Angka, kata sifat bila ada, kata benda jamak, dan kata kerja yang ikut berubah. */
    private val PLURAL = Regex("""%(\d)\${'$'}s ((?:due |new |more |adjustment |key |palm |pen |small |complete )?)""" +
        """(people|replies|classes|touches|sketches|(?:page|card|comment|color|day|document|dot|field|folder|hour|image|item|layer|level|marker|""" +
        """member|minute|moment|notebook|object|picture|point|recording|result|sentence|stroke|tag|tape|task|time)s)\b( are| were)?""")

    /** "1 pages are" → "1 page is". Hanya mengubah teks terjemahan, bukan isi [args] (misalnya nama buku). */
    private fun singular(text: String, args: Array<out Any?>): String = PLURAL.replace(text) { m ->
        val (index, adjective, noun, verb) = m.destructured
        if (args.getOrNull(index.toInt() - 1)?.toString() != "1") return@replace m.value
        val one = when {
            noun == "people" -> "person"
            noun.endsWith("ies") -> noun.dropLast(3) + "y"
            noun.endsWith("sses") || noun.endsWith("ches") -> noun.dropLast(2)
            else -> noun.dropLast(1)
        }
        "%$index${'$'}s $adjective$one" + when (verb) { " are" -> " is"; " were" -> " was"; else -> "" }
    }
}

fun tr(key: String, vararg args: Any?): String = I18n.tr(key, *args)

/** Kata yang sama untuk satu dan banyak di bahasa Indonesia, tetapi di sini berarti banyak: nama tempat dan judul daftar. */
fun trMany(key: String): String = if (I18n.english) I18N_EN_MANY[key] ?: I18n.tr(key) else key

/** Bentuk jamak untuk [trMany]. */
internal val I18N_EN_MANY: Map<String, String> = mapOf(
    "Buku catatan" to "Notebooks",
    "Papan tulis" to "Whiteboards",
    "Favorit" to "Favorites",
    "Folder" to "Folders",
    "Kotak" to "Grid",
    "Sketsa" to "Sketches",
    "Template" to "Templates",
    "Tugas" to "Tasks",
)
