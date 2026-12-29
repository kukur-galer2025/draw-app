package com.drawpaint.app.engine

/** Alamat web di dalam teks ketikan: https://..., http://..., dan www.... */
object WebLinks {
    /** Huruf ke-[from] sampai sebelum [to] adalah alamat; [url] = alamat lengkap untuk dibuka. */
    class Found(val from: Int, val to: Int, val url: String)

    fun find(text: String): List<Found> {
        // Hampir semua teks tidak berisi alamat, dan ini dijalankan di setiap ketikan.
        if (!text.contains("://") && !text.contains("www.", ignoreCase = true)) return emptyList()
        return ADDRESS.findAll(text).mapNotNull { m ->
            val end = trimmed(m.value)
            val shown = m.value.substring(0, end)
            val bare = shown.startsWith("www.", ignoreCase = true)
            val host = (if (bare) shown else shown.substringAfter("://")).takeWhile { it != '/' && it != '?' && it != '#' }.substringAfterLast('@').substringBefore(':')
            val parts = host.split('.')
            if (parts.size < (if (bare) 3 else 2) || parts.any { it.isEmpty() }) return@mapNotNull null
            Found(m.range.first, m.range.first + end, if (bare) "https://$shown" else shown.substringBefore("://").lowercase() + "://" + shown.substringAfter("://"))
        }.toList()
    }

    /** Panjang alamat tanpa tanda baca kalimat di ujungnya. Kurung tutup ikut hanya bila pembukanya juga di dalam alamat. */
    private fun trimmed(s: String): Int {
        var end = s.length
        while (end > 0) {
            val c = s[end - 1]
            val open = PAIRS[c]
            val drop = if (open != null) s.count(end) { it == c } > s.count(end) { it == open } else c in TAIL
            if (!drop) break
            end--
        }
        return end
    }

    private inline fun String.count(until: Int, test: (Char) -> Boolean): Int { var n = 0; for (i in 0 until until) if (test(this[i])) n++; return n }

    private val ADDRESS = Regex("""(?<![\p{L}\p{N}@/.])(?:https?://|www\.)[^\s<>"“”«»]+""", RegexOption.IGNORE_CASE)
    private val PAIRS = mapOf(')' to '(', ']' to '[', '}' to '{')
    private const val TAIL = ".,;:!?'’…*_~|"
}
